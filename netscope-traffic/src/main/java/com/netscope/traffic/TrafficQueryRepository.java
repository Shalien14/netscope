package com.netscope.traffic;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Read-only query boundary for traffic summaries, rates, history, and device usage. */
public interface TrafficQueryRepository {
    List<TrafficSourceState> findSourceStates();

    Set<UUID> findKnownDeviceIds();

    TrafficAggregate aggregateScope(TrafficMeasurementScope scope, Instant fromInclusive, Instant toInclusive);

    TrafficAggregate aggregateDevice(UUID deviceId, Instant fromInclusive, Instant toInclusive);

    TrafficAggregate aggregateUnattributed(Instant fromInclusive, Instant toInclusive);

    List<TrafficDeviceUsage> findDeviceUsage(Instant fromInclusive, Instant toInclusive,
                                            DeviceUsageSort sort, int limit);

    Optional<TrafficDeviceUsage> findDeviceUsageForDevice(
            UUID deviceId, Instant fromInclusive, Instant toInclusive);

    List<TrafficUnattributedBreakdown> findUnattributedBreakdown(
            Instant fromInclusive, Instant toInclusive, UnattributedBreakdownDimension dimension);

    List<TrafficRollupBucket> findHourlyRollups(
            TrafficMeasurementScope scope, UUID deviceId,
            Instant fromInclusive, Instant toExclusive);

    /** Most recent raw interval per (sourceId, entityId, scope, deviceId, valueKind). */
    List<TrafficIntervalMeasurement> findLatestMeasurements();
}
