package com.netscope.traffic;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Read-only query facade for traffic summaries, current rates, device rankings, history, and
 * unattributed accounting. Scopes are reported separately and never combined into one total.
 */
public final class TrafficQueryService {
    public static final int MAX_DEVICE_LIMIT = 100;
    public static final Duration MAX_HOUR_HISTORY_RANGE = Duration.ofDays(31);
    public static final Duration MAX_DAY_HISTORY_RANGE = Duration.ofDays(366);
    private static final String PER_DEVICE_DEFAULT_DETAIL =
            "Whole-network per-device accounting requires a configured per-device source such as "
                    + "Linux nftables named counters. Host interface counters cannot identify devices.";
    private static final String NETWORK_TOTAL_DEFAULT_DETAIL =
            "No network-total accounting source is configured. Host interface rates describe only "
                    + "the collector machine.";
    private static final String HOST_DEFAULT_DETAIL =
            "No host interface counter source is available on this platform.";

    private final TrafficQueryRepository repository;
    private final TrafficRateCalculator rateCalculator;
    private final TrafficComparisonService comparisonService;
    private final Clock clock;

    public TrafficQueryService(TrafficQueryRepository repository,
                               TrafficAccountingConfiguration configuration,
                               Clock clock) {
        this.repository = Objects.requireNonNull(repository, "repository");
        Objects.requireNonNull(configuration, "configuration");
        this.rateCalculator = new TrafficRateCalculator(configuration.staleAfter());
        this.clock = Objects.requireNonNull(clock, "clock");
        this.comparisonService = new TrafficComparisonService(repository, clock);
    }

    public TrafficUsageSummary summary(TrafficPeriod period) {
        Objects.requireNonNull(period, "period");
        Instant now = clock.instant();
        TrafficTimeWindow window = TrafficUsageAggregator.window(period, now);
        List<TrafficSourceState> sources = repository.findSourceStates();

        TrafficUsageTotals host = scopeTotals(
                sources, TrafficSourceScope.HOST_TRAFFIC, TrafficMeasurementScope.HOST_TRAFFIC,
                window, now, HOST_DEFAULT_DETAIL);
        TrafficUsageTotals networkTotal = scopeTotals(
                sources, TrafficSourceScope.NETWORK_TOTAL, TrafficMeasurementScope.NETWORK_TOTAL,
                window, now, NETWORK_TOTAL_DEFAULT_DETAIL);

        TrafficAggregate deviceAggregate = repository.aggregateScope(
                TrafficMeasurementScope.DEVICE, window.fromInclusive(), window.toInclusive());
        boolean perDeviceActive = hasActiveSource(sources, TrafficSourceScope.DEVICE_ACCOUNTING);
        String perDeviceDetail = scopeDetail(sources, TrafficSourceScope.DEVICE_ACCOUNTING,
                PER_DEVICE_DEFAULT_DETAIL);
        TrafficUsageTotals perDevice;
        if (deviceAggregate.hasMeasurements()) {
            perDevice = new TrafficUsageTotals(TrafficValueKind.MEASURED,
                    deviceAggregate.uploadBytes(), deviceAggregate.downloadBytes(),
                    deviceAggregate.measurementCount(), deviceAggregate.lastMeasuredAt(),
                    rateCalculator.isStale(deviceAggregate.lastMeasuredAt(), now),
                    perDeviceActive ? null : "Per-device source is not currently active; showing last measured usage.");
        } else if (perDeviceActive) {
            perDevice = new TrafficUsageTotals(TrafficValueKind.MEASURED, null, null, 0, null, false,
                    "No completed per-device measurement interval in this period yet.");
        } else {
            perDevice = TrafficUsageTotals.unsupported(perDeviceDetail);
        }

        TrafficAggregate unattributedAggregate = repository.aggregateUnattributed(
                window.fromInclusive(), window.toInclusive());
        TrafficUsageTotals unattributed;
        if (unattributedAggregate.hasMeasurements()) {
            unattributed = new TrafficUsageTotals(TrafficValueKind.UNATTRIBUTED,
                    unattributedAggregate.uploadBytes(), unattributedAggregate.downloadBytes(),
                    unattributedAggregate.measurementCount(), unattributedAggregate.lastMeasuredAt(),
                    rateCalculator.isStale(unattributedAggregate.lastMeasuredAt(), now), null);
        } else {
            unattributed = new TrafficUsageTotals(TrafficValueKind.UNATTRIBUTED, null, null, 0, null,
                    false, "No unattributed traffic was recorded in this period.");
        }

        return new TrafficUsageSummary(now, period, window, host, networkTotal, perDevice, unattributed);
    }

    private TrafficUsageTotals scopeTotals(
            List<TrafficSourceState> sources,
            TrafficSourceScope sourceScope,
            TrafficMeasurementScope measurementScope,
            TrafficTimeWindow window,
            Instant now,
            String defaultDetail) {
        TrafficAggregate aggregate = repository.aggregateScope(
                measurementScope, window.fromInclusive(), window.toInclusive());
        boolean active = hasActiveSource(sources, sourceScope);
        if (aggregate.hasMeasurements()) {
            return new TrafficUsageTotals(TrafficValueKind.MEASURED,
                    aggregate.uploadBytes(), aggregate.downloadBytes(), aggregate.measurementCount(),
                    aggregate.lastMeasuredAt(), rateCalculator.isStale(aggregate.lastMeasuredAt(), now),
                    active ? null : "Source is not currently active; showing last measured traffic.");
        }
        if (active) {
            return new TrafficUsageTotals(TrafficValueKind.MEASURED, null, null, 0, null, false,
                    "No completed measurement interval in this period yet.");
        }
        return TrafficUsageTotals.unsupported(scopeDetail(sources, sourceScope, defaultDetail));
    }

    public TrafficRates rates() {
        Instant now = clock.instant();
        List<TrafficSourceState> sources = repository.findSourceStates();
        Map<String, Boolean> activeSources = new LinkedHashMap<>();
        for (TrafficSourceState state : sources) {
            activeSources.put(state.source().sourceId(),
                    state.health().status() == TrafficSourceStatus.ACTIVE);
        }
        List<TrafficRate> entities = new ArrayList<>();
        for (TrafficIntervalMeasurement measurement : repository.findLatestMeasurements()) {
            if (measurement.valueKind() != TrafficValueKind.MEASURED) continue;
            TrafficRate base = rateCalculator.fromMeasurement(measurement, now);
            boolean sourceActive = activeSources.getOrDefault(measurement.sourceId(), false);
            boolean stale = base.stale() || !sourceActive;
            entities.add(new TrafficRate(base.sourceId(), base.entityId(), base.scope(), base.deviceId(),
                    base.valueKind(), base.confidence(), base.uploadBytesPerSecond(),
                    base.downloadBytesPerSecond(), base.intervalStart(), base.intervalEnd(),
                    base.durationNanos(), base.computedAt(), stale));
        }
        entities.sort(Comparator.comparing((TrafficRate r) -> r.scope().name())
                .thenComparing(TrafficRate::sourceId).thenComparing(TrafficRate::entityId)
                .thenComparing(r -> r.deviceId() == null ? "" : r.deviceId().toString()));

        List<TrafficScopeRate> scopes = List.of(
                scopeRate(TrafficSourceScope.HOST_TRAFFIC, entities, sources, HOST_DEFAULT_DETAIL),
                scopeRate(TrafficSourceScope.NETWORK_TOTAL, entities, sources,
                        NETWORK_TOTAL_DEFAULT_DETAIL),
                scopeRate(TrafficSourceScope.DEVICE_ACCOUNTING, entities, sources,
                        PER_DEVICE_DEFAULT_DETAIL));
        return new TrafficRates(now, rateCalculator.staleAfter().toSeconds(), scopes, entities);
    }

    private TrafficScopeRate scopeRate(
            TrafficSourceScope sourceScope,
            List<TrafficRate> entities,
            List<TrafficSourceState> sources,
            String defaultDetail) {
        List<String> sourceIds = sources.stream()
                .filter(state -> state.source().scope() == sourceScope)
                .map(state -> state.source().sourceId()).distinct().sorted().toList();
        boolean active = hasActiveSource(sources, sourceScope);
        TrafficMeasurementScope measurementScope = switch (sourceScope) {
            case HOST_TRAFFIC -> TrafficMeasurementScope.HOST_TRAFFIC;
            case NETWORK_TOTAL -> TrafficMeasurementScope.NETWORK_TOTAL;
            case DEVICE_ACCOUNTING -> TrafficMeasurementScope.DEVICE;
        };
        List<TrafficRate> matching = entities.stream()
                .filter(rate -> rate.scope() == measurementScope)
                .toList();
        if (!matching.isEmpty()) {
            Double upload = null;
            Double download = null;
            boolean stale = false;
            for (TrafficRate rate : matching) {
                if (rate.uploadBytesPerSecond() != null) {
                    upload = upload == null ? rate.uploadBytesPerSecond() : upload + rate.uploadBytesPerSecond();
                }
                if (rate.downloadBytesPerSecond() != null) {
                    download = download == null ? rate.downloadBytesPerSecond()
                            : download + rate.downloadBytesPerSecond();
                }
                stale = stale || rate.stale();
            }
            String detail = active ? null : "Source is not currently active; showing last measured rate.";
            return new TrafficScopeRate(sourceScope, TrafficValueKind.MEASURED, upload, download, stale,
                    detail, sourceIds);
        }
        if (active) {
            return new TrafficScopeRate(sourceScope, TrafficValueKind.MEASURED, null, null, false,
                    "Waiting for a completed measurement interval.", sourceIds);
        }
        return new TrafficScopeRate(sourceScope, TrafficValueKind.UNSUPPORTED, null, null, false,
                scopeDetail(sources, sourceScope, defaultDetail), sourceIds);
    }

    public List<TrafficDeviceUsage> deviceUsage(TrafficPeriod period, int limit, DeviceUsageSort sort) {
        Objects.requireNonNull(period, "period");
        Objects.requireNonNull(sort, "sort");
        if (limit < 1 || limit > MAX_DEVICE_LIMIT) {
            throw new IllegalArgumentException("limit must be between 1 and " + MAX_DEVICE_LIMIT);
        }
        TrafficTimeWindow window = TrafficUsageAggregator.window(period, clock.instant());
        return repository.findDeviceUsage(window.fromInclusive(), window.toInclusive(), sort, limit);
    }

    public TrafficDeviceUsageDetail deviceUsage(UUID deviceId, TrafficPeriod period) {
        Objects.requireNonNull(deviceId, "deviceId");
        Objects.requireNonNull(period, "period");
        Instant now = clock.instant();
        TrafficTimeWindow window = TrafficUsageAggregator.window(period, now);
        List<TrafficSourceState> sources = repository.findSourceStates();
        boolean active = hasActiveSource(sources, TrafficSourceScope.DEVICE_ACCOUNTING);
        Optional<TrafficDeviceUsage> usage = repository.findDeviceUsageForDevice(
                deviceId, window.fromInclusive(), window.toInclusive());
        if (usage.isPresent()) {
            TrafficDeviceUsage value = usage.orElseThrow();
            return new TrafficDeviceUsageDetail(deviceId, period, window, TrafficValueKind.MEASURED,
                    value.uploadBytes(), value.downloadBytes(), value.measurementCount(),
                    value.lastMeasuredAt(), rateCalculator.isStale(value.lastMeasuredAt(), now),
                    value.attributionMethod(), value.confidence(),
                    active ? null : "Per-device source is not currently active; showing last measured usage.");
        }
        if (active) {
            return new TrafficDeviceUsageDetail(deviceId, period, window, TrafficValueKind.MEASURED,
                    null, null, 0, null, false, null, null,
                    "No measured traffic for this device in this period yet.");
        }
        return new TrafficDeviceUsageDetail(deviceId, period, window, TrafficValueKind.UNSUPPORTED,
                null, null, 0, null, false, null, null,
                scopeDetail(sources, TrafficSourceScope.DEVICE_ACCOUNTING, PER_DEVICE_DEFAULT_DETAIL));
    }

    public TrafficHistory history(Instant from, Instant to, TrafficHistoryResolution resolution,
                                  UUID deviceId) {
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        Objects.requireNonNull(resolution, "resolution");
        if (!from.isBefore(to)) {
            throw new IllegalArgumentException("from must be earlier than to");
        }
        Duration span = Duration.between(from, to);
        Duration max = resolution == TrafficHistoryResolution.HOUR
                ? MAX_HOUR_HISTORY_RANGE : MAX_DAY_HISTORY_RANGE;
        if (span.compareTo(max) > 0) {
            throw new IllegalArgumentException("requested history range exceeds the maximum for " + resolution);
        }
        Instant now = clock.instant();
        Instant effectiveFrom = TrafficUsageAggregator.floorToBucket(from, resolution);
        Instant effectiveToExclusive = TrafficUsageAggregator.nextBucketStart(
                TrafficUsageAggregator.floorToBucket(to, resolution), resolution);
        TrafficTimeWindow effectiveWindow = new TrafficTimeWindow(
                effectiveFrom, effectiveToExclusive.minusNanos(1));
        List<TrafficSourceState> sources = repository.findSourceStates();

        TrafficMeasurementScope scope;
        TraitScope traitScope;
        if (deviceId != null) {
            scope = TrafficMeasurementScope.DEVICE;
            traitScope = TraitScope.DEVICE;
        } else if (sources.stream().anyMatch(s -> s.source().scope() == TrafficSourceScope.NETWORK_TOTAL)) {
            scope = TrafficMeasurementScope.NETWORK_TOTAL;
            traitScope = TraitScope.NETWORK_TOTAL;
        } else {
            scope = TrafficMeasurementScope.HOST_TRAFFIC;
            traitScope = TraitScope.HOST_TRAFFIC;
        }

        List<TrafficRollupBucket> hourly = repository.findHourlyRollups(
                scope, deviceId, effectiveFrom, effectiveToExclusive);
        List<TrafficHistoryBucket> buckets;
        if (resolution == TrafficHistoryResolution.HOUR) {
            buckets = hourly.stream()
                    .map(row -> new TrafficHistoryBucket(row.bucketStart(), TrafficValueKind.MEASURED,
                            row.uploadBytes(), row.downloadBytes(), row.measurementCount()))
                    .toList();
        } else {
            Map<Instant, DailyAccumulator> byDay = new TreeMap<>();
            for (TrafficRollupBucket row : hourly) {
                Instant day = TrafficUsageAggregator.dayBucketStart(row.bucketStart());
                byDay.computeIfAbsent(day, ignored -> new DailyAccumulator())
                        .add(row.uploadBytes(), row.downloadBytes(), row.measurementCount());
            }
            buckets = byDay.entrySet().stream()
                    .map(entry -> new TrafficHistoryBucket(entry.getKey(), TrafficValueKind.MEASURED,
                            entry.getValue().upload(), entry.getValue().download(), entry.getValue().count()))
                    .toList();
        }

        boolean active = traitScope == TraitScope.DEVICE
                ? hasActiveSource(sources, TrafficSourceScope.DEVICE_ACCOUNTING)
                : hasActiveSource(sources, traitScope == TraitScope.NETWORK_TOTAL
                ? TrafficSourceScope.NETWORK_TOTAL : TrafficSourceScope.HOST_TRAFFIC);
        TrafficValueKind kind;
        String detail;
        if (!buckets.isEmpty()) {
            kind = TrafficValueKind.MEASURED;
            detail = active ? null : "Source is not currently active; showing last measured history.";
        } else if (active) {
            kind = TrafficValueKind.MEASURED;
            detail = "No measured traffic in this range.";
        } else {
            kind = TrafficValueKind.UNSUPPORTED;
            detail = scopeDetail(sources, traitScope.sourceScope, traitScope == TraitScope.DEVICE
                    ? PER_DEVICE_DEFAULT_DETAIL : traitScope == TraitScope.NETWORK_TOTAL
                    ? NETWORK_TOTAL_DEFAULT_DETAIL : HOST_DEFAULT_DETAIL);
        }
        return new TrafficHistory(now, resolution, effectiveWindow, scope, deviceId, kind, detail, buckets);
    }

    public TrafficUnattributedSummary unattributed(TrafficPeriod period) {
        Objects.requireNonNull(period, "period");
        Instant now = clock.instant();
        TrafficTimeWindow window = TrafficUsageAggregator.window(period, now);
        TrafficAggregate aggregate = repository.aggregateUnattributed(
                window.fromInclusive(), window.toInclusive());
        if (!aggregate.hasMeasurements()) {
            return new TrafficUnattributedSummary(now, period, window, TrafficValueKind.UNATTRIBUTED,
                    null, null, 0, null, false, "No unattributed traffic was recorded in this period.",
                    List.of(), List.of());
        }
        return new TrafficUnattributedSummary(now, period, window, TrafficValueKind.UNATTRIBUTED,
                aggregate.uploadBytes(), aggregate.downloadBytes(), aggregate.measurementCount(),
                aggregate.lastMeasuredAt(), rateCalculator.isStale(aggregate.lastMeasuredAt(), now),
                null,
                repository.findUnattributedBreakdown(window.fromInclusive(), window.toInclusive(),
                        UnattributedBreakdownDimension.REASON),
                repository.findUnattributedBreakdown(window.fromInclusive(), window.toInclusive(),
                        UnattributedBreakdownDimension.SOURCE));
    }

    public List<TrafficSourceState> sources() {
        return repository.findSourceStates();
    }

    public TrafficConfidenceDistribution confidenceDistribution(TrafficPeriod period) {
        Objects.requireNonNull(period, "period");
        Instant now = clock.instant();
        TrafficTimeWindow window = TrafficUsageAggregator.window(period, now);
        List<TrafficConfidenceBucket> buckets = repository.findAttributionConfidenceBuckets(
                window.fromInclusive(), window.toInclusive());
        TrafficConfidenceAvailability availability;
        String detail;
        if (buckets.isEmpty()) {
            boolean activeDeviceSource = repository.findSourceStates().stream().anyMatch(state ->
                    state.source().scope() == TrafficSourceScope.DEVICE_ACCOUNTING
                            && state.source().capabilities().perDevice()
                            && state.health().status() == TrafficSourceStatus.ACTIVE);
            availability = activeDeviceSource ? TrafficConfidenceAvailability.NO_MEASUREMENTS
                    : TrafficConfidenceAvailability.ATTRIBUTION_UNAVAILABLE;
            detail = activeDeviceSource
                    ? "No device-attributed or unattributed measurements were recorded in this period."
                    : "No active per-device measurement capability is available for this period.";
        } else {
            boolean zeroBytes = buckets.stream().allMatch(bucket ->
                    (bucket.uploadBytes() == null || bucket.uploadBytes() == 0)
                            && (bucket.downloadBytes() == null || bucket.downloadBytes() == 0));
            boolean allUnclassified = buckets.stream().allMatch(bucket ->
                    bucket.unattributed() || bucket.confidence() == null);
            availability = zeroBytes ? TrafficConfidenceAvailability.MEASURED_ZERO_BYTES
                    : allUnclassified ? TrafficConfidenceAvailability.ATTRIBUTION_UNAVAILABLE
                    : TrafficConfidenceAvailability.VALID;
            detail = switch (availability) {
                case MEASURED_ZERO_BYTES -> "Measured records are present, but their byte totals are zero. Confidence is not upgraded.";
                case ATTRIBUTION_UNAVAILABLE -> "Measurements are present, but persisted confidence evidence is unavailable. Unattributed records remain explicit.";
                default -> "Each persisted device or unattributed measurement is counted once; confidence is not upgraded.";
            };
        }
        return new TrafficConfidenceDistribution(now, period, window,
                availability == TrafficConfidenceAvailability.VALID
                        || availability == TrafficConfidenceAvailability.MEASURED_ZERO_BYTES,
                availability, detail, buckets);
    }

    public TrafficPeriodComparison comparison(TrafficPeriod period) {
        return comparisonService.compare(period);
    }

    private boolean hasActiveSource(List<TrafficSourceState> sources, TrafficSourceScope scope) {
        return sources.stream().anyMatch(state -> state.source().scope() == scope
                && state.health().status() == TrafficSourceStatus.ACTIVE
                && (scope != TrafficSourceScope.DEVICE_ACCOUNTING
                || state.source().capabilities().perDevice()));
    }

    private String scopeDetail(List<TrafficSourceState> sources, TrafficSourceScope scope,
                               String defaultDetail) {
        return sources.stream()
                .filter(state -> state.source().scope() == scope)
                .map(state -> state.health().detail())
                .filter(detail -> detail != null && !detail.isBlank())
                .findFirst()
                .orElse(defaultDetail);
    }

    private enum TraitScope {
        HOST_TRAFFIC(TrafficSourceScope.HOST_TRAFFIC),
        NETWORK_TOTAL(TrafficSourceScope.NETWORK_TOTAL),
        DEVICE(TrafficSourceScope.DEVICE_ACCOUNTING);

        private final TrafficSourceScope sourceScope;

        TraitScope(TrafficSourceScope sourceScope) {
            this.sourceScope = sourceScope;
        }
    }

    private static final class DailyAccumulator {
        private Long upload;
        private Long download;
        private int count;

        void add(Long uploadBytes, Long downloadBytes, int measurements) {
            upload = TrafficUsageAggregator.sumNullable(upload, uploadBytes);
            download = TrafficUsageAggregator.sumNullable(download, downloadBytes);
            count = Math.addExact(count, measurements);
        }

        Long upload() { return upload; }
        Long download() { return download; }
        int count() { return count; }
    }
}
