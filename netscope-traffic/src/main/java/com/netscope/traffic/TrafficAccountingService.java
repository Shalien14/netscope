package com.netscope.traffic;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Central deterministic accounting pipeline. Raw snapshots are compared with persisted
 * checkpoints, attributed with time-bounded bindings, and committed atomically through the
 * repository. Missing data is never converted to zero and replaying a batch is idempotent.
 */
public final class TrafficAccountingService {
    private static final MeasurementConfidence COUNTER_CONFIDENCE = MeasurementConfidence.HIGH;

    private final TrafficAccountingRepository repository;
    private final TrafficDeltaCalculator deltaCalculator;
    private final TrafficAttributionResolver attributionResolver = new TrafficAttributionResolver();
    private final TrafficAccountingConfiguration configuration;
    private final Clock clock;

    public TrafficAccountingService(TrafficAccountingRepository repository,
                                    TrafficAccountingConfiguration configuration) {
        this(repository, configuration, Clock.systemUTC());
    }

    public TrafficAccountingService(TrafficAccountingRepository repository,
                                    TrafficAccountingConfiguration configuration,
                                    Clock clock) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.configuration = Objects.requireNonNull(configuration, "configuration");
        this.deltaCalculator = new TrafficDeltaCalculator(configuration);
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public TrafficAccountingConfiguration configuration() {
        return configuration;
    }

    public synchronized void recordBatch(TrafficCollectionBatch batch) {
        Objects.requireNonNull(batch, "batch");
        Set<UUID> knownDevices = repository.findKnownDeviceIds();
        for (TrafficSourceBatch sourceBatch : batch.sources()) {
            repository.saveSourceState(sourceBatch.source(), sourceBatch.health(), sourceBatch.collectedAt());
            for (TrafficCounterSnapshot snapshot : sourceBatch.snapshots()) {
                accountSnapshot(sourceBatch.source(), snapshot, knownDevices);
            }
        }
        Instant cutoff = batch.completedAt().minus(configuration.rawIntervalRetention());
        repository.pruneRawMeasurements(cutoff);
    }

    private void accountSnapshot(TrafficSource source, TrafficCounterSnapshot snapshot,
                                 Set<UUID> knownDevices) {
        TrafficCounterCheckpoint previous = repository.findCheckpoint(
                snapshot.sourceId(), snapshot.entityId()).orElse(null);
        if (previous == null) {
            repository.applyAccounting(AccountingCommit.checkpointOnly(
                    TrafficCounterCheckpoint.from(snapshot)));
            return;
        }

        TrafficDeltaResult delta = deltaCalculator.calculate(previous, snapshot);
        if (!delta.measured()) {
            if (delta.updateCheckpoint()) {
                repository.applyAccounting(AccountingCommit.checkpointOnly(
                        TrafficCounterCheckpoint.from(snapshot)));
            }
            return;
        }

        TrafficCounterCheckpoint nextCheckpoint = TrafficCounterCheckpoint.from(snapshot);
        Instant recordedAt = snapshot.observedAt();
        switch (source.scope()) {
            case HOST_TRAFFIC -> repository.applyAccounting(AccountingCommit.measurement(
                    nextCheckpoint, totalMeasurement(source, snapshot, delta, recordedAt,
                            TrafficMeasurementScope.HOST_TRAFFIC)));
            case NETWORK_TOTAL -> repository.applyAccounting(AccountingCommit.measurement(
                    nextCheckpoint, totalMeasurement(source, snapshot, delta, recordedAt,
                            TrafficMeasurementScope.NETWORK_TOTAL)));
            case DEVICE_ACCOUNTING -> accountDeviceSnapshot(source, snapshot, delta, recordedAt,
                    nextCheckpoint, knownDevices);
        }
    }

    private TrafficIntervalMeasurement totalMeasurement(
            TrafficSource source, TrafficCounterSnapshot snapshot, TrafficDeltaResult delta,
            Instant recordedAt, TrafficMeasurementScope scope) {
        return new TrafficIntervalMeasurement(
                TrafficIntervalMeasurement.key(source.sourceId(), snapshot.entityId(), scope, null,
                        delta.intervalEnd()),
                source.sourceId(), snapshot.entityId(), scope, null, TrafficValueKind.MEASURED,
                null, COUNTER_CONFIDENCE, delta.uploadBytes(), delta.downloadBytes(),
                delta.intervalStart(), delta.intervalEnd(), delta.durationNanos(), recordedAt,
                snapshot.rawIdentity());
    }

    private void accountDeviceSnapshot(
            TrafficSource source, TrafficCounterSnapshot snapshot, TrafficDeltaResult delta,
            Instant recordedAt, TrafficCounterCheckpoint nextCheckpoint, Set<UUID> knownDevices) {
        List<TrafficAddressBinding> bindings = repository.findBindingsCovering(
                delta.intervalStart(), delta.intervalEnd());
        TrafficAttributionResult attribution = attributionResolver.resolve(
                source, snapshot, delta.intervalStart(), delta.intervalEnd(), bindings, knownDevices);
        if (attribution.attributed()) {
            TrafficIntervalMeasurement measurement = new TrafficIntervalMeasurement(
                    TrafficIntervalMeasurement.key(source.sourceId(), snapshot.entityId(),
                            TrafficMeasurementScope.DEVICE, attribution.deviceId(), delta.intervalEnd()),
                    source.sourceId(), snapshot.entityId(), TrafficMeasurementScope.DEVICE,
                    attribution.deviceId(), TrafficValueKind.MEASURED, attribution.method(),
                    attribution.confidence(), delta.uploadBytes(), delta.downloadBytes(),
                    delta.intervalStart(), delta.intervalEnd(), delta.durationNanos(), recordedAt,
                    snapshot.rawIdentity());
            repository.applyAccounting(AccountingCommit.measurement(nextCheckpoint, measurement));
            return;
        }
        TrafficUnattributedMeasurement unattributed = new TrafficUnattributedMeasurement(
                TrafficUnattributedMeasurement.key(source.sourceId(), snapshot.entityId(),
                        attribution.reason(), delta.intervalEnd()),
                source.sourceId(), snapshot.entityId(), snapshot.rawIdentity(), attribution.reason(),
                attribution.confidence() == null ? MeasurementConfidence.UNKNOWN : attribution.confidence(),
                delta.uploadBytes(), delta.downloadBytes(), delta.intervalStart(), delta.intervalEnd(),
                delta.durationNanos(), recordedAt);
        repository.applyAccounting(AccountingCommit.unattributed(nextCheckpoint, unattributed));
    }
}
