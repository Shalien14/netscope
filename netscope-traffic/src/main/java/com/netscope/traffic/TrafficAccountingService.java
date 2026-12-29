package com.netscope.traffic;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.LinkedHashSet;
import java.util.Comparator;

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
    private final TrafficMeasurementDomainRepository domainRepository;
    private final TrafficIdentityCorrelationService identityCorrelationService = new TrafficIdentityCorrelationService();
    private final TrafficSourceSelectionService sourceSelectionService = new TrafficSourceSelectionService();

    public TrafficAccountingService(TrafficAccountingRepository repository,
                                    TrafficAccountingConfiguration configuration) {
        this(repository, configuration, Clock.systemUTC());
    }

    public TrafficAccountingService(TrafficAccountingRepository repository,
                                    TrafficAccountingConfiguration configuration,
                                    Clock clock) {
        this(repository, configuration, clock, null);
    }

    public TrafficAccountingService(TrafficAccountingRepository repository,
                                    TrafficAccountingConfiguration configuration,
                                    Clock clock,
                                    TrafficMeasurementDomainRepository domainRepository) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.configuration = Objects.requireNonNull(configuration, "configuration");
        this.deltaCalculator = new TrafficDeltaCalculator(configuration);
        this.clock = Objects.requireNonNull(clock, "clock");
        this.domainRepository = domainRepository;
    }

    public TrafficAccountingConfiguration configuration() {
        return configuration;
    }

    public synchronized void recordBatch(TrafficCollectionBatch batch) {
        Objects.requireNonNull(batch, "batch");
        Set<UUID> knownDevices = repository.findKnownDeviceIds();
        List<TrafficMeasurementDomain> domains = domainRepository == null
                ? List.of() : List.copyOf(domainRepository.findAll());
        Set<String> selectedSources = selectSources(batch, domains);
        for (TrafficSourceBatch sourceBatch : batch.sources()) {
            repository.saveSourceState(sourceBatch.source(), sourceBatch.health(), sourceBatch.collectedAt());
            if (!domains.isEmpty() && !selectedSources.contains(sourceBatch.source().sourceId())) continue;
            for (TrafficCounterSnapshot snapshot : sourceBatch.snapshots()) {
                accountSnapshot(sourceBatch.source(), snapshot, knownDevices, domains);
            }
        }
        Instant cutoff = batch.completedAt().minus(configuration.rawIntervalRetention());
        repository.pruneRawMeasurements(cutoff);
    }

    private void accountSnapshot(TrafficSource source, TrafficCounterSnapshot snapshot,
                                 Set<UUID> knownDevices, List<TrafficMeasurementDomain> domains) {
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
                    nextCheckpoint, knownDevices, domains);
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
            Instant recordedAt, TrafficCounterCheckpoint nextCheckpoint, Set<UUID> knownDevices,
            List<TrafficMeasurementDomain> domains) {
        List<TrafficAddressBinding> bindings = repository.findBindingsCovering(
                delta.intervalStart(), delta.intervalEnd());
        TrafficAttributionResult attribution = legacyAttribution(source, snapshot, delta, bindings, knownDevices);
        TrafficIdentityCorrelationResult correlated = null;
        TrafficMeasurementDomain deviceDomain = domains.stream()
                .filter(domain -> domain.sourceId().equals(source.sourceId())
                        && domain.measurementScope() == TrafficSourceScope.DEVICE_ACCOUNTING)
                .findFirst().orElse(null);
        if (deviceDomain != null) {
            correlated = correlate(source, snapshot, delta, bindings, knownDevices, deviceDomain, recordedAt);
            attribution = toAttribution(correlated);
        }
        persistAttributionDecision(source, snapshot, delta, correlated, attribution, deviceDomain, recordedAt);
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

    private Set<String> selectSources(TrafficCollectionBatch batch, List<TrafficMeasurementDomain> domains) {
        if (domains.isEmpty()) return Set.of();
        Set<String> selected = new LinkedHashSet<>();
        for (TrafficMeasurementDomain domain : domains) {
            List<TrafficSourceSelectionCandidate> candidates = batch.sources().stream()
                    .filter(sourceBatch -> sameObservationContext(sourceBatch.source(), domain))
                    .map(sourceBatch -> new TrafficSourceSelectionCandidate(
                            new TrafficSourceState(sourceBatch.source(), sourceBatch.health(),
                                    sourceBatch.collectedAt(), sourceBatch.collectedAt()),
                            domainForSource(domain, sourceBatch.source().sourceId()),
                            latestMeasurementAt(sourceBatch),
                            sourceBatch.source().scope() == TrafficSourceScope.DEVICE_ACCOUNTING
                                    && sourceBatch.source().capabilities().perDevice()))
                    .toList();
            TrafficSourceSelectionDecision decision = sourceSelectionService.select(domain, candidates,
                    batch.completedAt(), configuration.staleAfter(),
                    batch.completedAt().plus(configuration.staleAfter()));
            repository.saveSourceSelection(decision);
            if (decision.selectedSourceId() != null) selected.add(decision.selectedSourceId());
        }
        return Set.copyOf(selected);
    }

    private static boolean sameObservationContext(TrafficSource source, TrafficMeasurementDomain domain) {
        return source.scope() == domain.measurementScope();
    }

    private static TrafficMeasurementDomain domainForSource(TrafficMeasurementDomain domain, String sourceId) {
        return new TrafficMeasurementDomain(domain.domainId(), domain.networkId(), domain.segmentId(), sourceId,
                domain.observationPoint(), domain.addressScopes(), domain.direction(), domain.measurementScope(),
                domain.downstreamBehindNat(), domain.identityCorrelatable());
    }

    private static Instant latestMeasurementAt(TrafficSourceBatch sourceBatch) {
        return sourceBatch.snapshots().stream().map(TrafficCounterSnapshot::observedAt)
                .max(Comparator.naturalOrder()).orElse(sourceBatch.collectedAt());
    }

    private TrafficIdentityCorrelationResult correlate(TrafficSource source, TrafficCounterSnapshot snapshot,
            TrafficDeltaResult delta, List<TrafficAddressBinding> bindings, Set<UUID> knownDevices,
            TrafficMeasurementDomain domain, Instant decidedAt) {
        String reportedId = snapshot.configuredDeviceId() == null
                ? snapshot.rawIdentity() : snapshot.configuredDeviceId().toString();
        TrafficIdentityEvidence observed = new TrafficIdentityEvidence(null, source.sourceId(), reportedId,
                snapshot.ipAddress(), snapshot.macAddress(), domain.networkId(), domain.segmentId(),
                snapshot.observedAt(), delta.intervalStart(), delta.intervalEnd(),
                source.sourceId(), "collector:" + source.sourceId(), COUNTER_CONFIDENCE, false);
        List<TrafficIdentityEvidence> candidates = new java.util.ArrayList<>();
        for (TrafficAddressBinding binding : bindings) {
            if (!binding.sourceId().equals(source.sourceId())) continue;
            candidates.add(new TrafficIdentityEvidence(binding.deviceId(), source.sourceId(),
                    binding.rawIdentity(), binding.ipAddress(), binding.macAddress(), domain.networkId(),
                    domain.segmentId(), delta.intervalStart(), binding.validFrom(), binding.validUntil(),
                    binding.method().name(), "binding:" + binding.sourceId(), binding.confidence(),
                    binding.method() == AttributionMethod.STATIC_CONFIG && binding.rawIdentity() != null));
        }
        if (snapshot.configuredDeviceId() != null && knownDevices.contains(snapshot.configuredDeviceId())) {
            candidates.add(new TrafficIdentityEvidence(snapshot.configuredDeviceId(), source.sourceId(),
                    snapshot.configuredDeviceId().toString(), snapshot.ipAddress(), snapshot.macAddress(),
                    domain.networkId(), domain.segmentId(), delta.intervalStart(), delta.intervalStart(),
                    delta.intervalEnd(), "configured-device", "collector-config", COUNTER_CONFIDENCE, true));
        }
        return identityCorrelationService.correlate(observed, candidates, knownDevices,
                delta.intervalStart(), delta.intervalEnd(), decidedAt);
    }

    private static TrafficAttributionResult toAttribution(TrafficIdentityCorrelationResult result) {
        MeasurementConfidence confidence = switch (result.confidence()) {
            case VERIFIED, HIGH_CONFIDENCE -> MeasurementConfidence.HIGH;
            case LOW_CONFIDENCE -> MeasurementConfidence.LOW;
            case AMBIGUOUS, UNATTRIBUTED -> MeasurementConfidence.UNKNOWN;
        };
        if (result.resolved()) return TrafficAttributionResult.attributed(result.deviceId(), result.method(), confidence);
        return TrafficAttributionResult.unattributed(
                result.unattributedReason() == null ? TrafficUnattributedReason.NO_BINDING : result.unattributedReason(),
                confidence, result.detail());
    }

    private void persistAttributionDecision(TrafficSource source, TrafficCounterSnapshot snapshot,
            TrafficDeltaResult delta, TrafficIdentityCorrelationResult correlated,
            TrafficAttributionResult attribution, TrafficMeasurementDomain domain, Instant decidedAt) {
        TrafficAttributionConfidence confidence = correlated == null
                ? (attribution.attributed() ? TrafficAttributionConfidence.HIGH_CONFIDENCE
                : attribution.confidence() == MeasurementConfidence.LOW
                ? TrafficAttributionConfidence.LOW_CONFIDENCE : TrafficAttributionConfidence.UNATTRIBUTED)
                : correlated.confidence();
        String detail = correlated == null ? attribution.detail() : correlated.detail();
        repository.saveAttributionDecision(new TrafficAttributionDecision(
                source.sourceId() + "|" + snapshot.entityId() + "|ATTRIBUTION|"
                        + delta.intervalEnd().getEpochSecond() + "." + delta.intervalEnd().getNano(),
                source.sourceId(), snapshot.rawIdentity(), attribution.attributed() ? attribution.deviceId() : null,
                confidence, attribution.reason(), detail == null ? "legacy time-bounded binding resolution" : detail,
                snapshot.observedAt(), domain == null ? "unconfigured" : domain.networkId(),
                domain == null ? "unconfigured" : domain.segmentId(), decidedAt));
    }

    private TrafficAttributionResult legacyAttribution(TrafficSource source, TrafficCounterSnapshot snapshot,
            TrafficDeltaResult delta, List<TrafficAddressBinding> bindings, Set<UUID> knownDevices) {
        return attributionResolver.resolve(source, snapshot, delta.intervalStart(), delta.intervalEnd(), bindings, knownDevices);
    }
}
