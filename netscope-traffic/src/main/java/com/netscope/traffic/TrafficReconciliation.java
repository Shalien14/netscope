package com.netscope.traffic;

import java.time.Instant;
import java.util.List;

/** Conservative comparison of compatible aggregate and per-device observations. */
public record TrafficReconciliation(
        Instant generatedAt,
        Instant fromInclusive,
        Instant toInclusive,
        boolean comparable,
        TrafficAggregate aggregate,
        TrafficAggregate attributed,
        TrafficAggregate unattributed,
        Long uploadDifference,
        Long downloadDifference,
        Double measuredCoverage,
        List<String> sourceIds,
        String detail
) {
    public TrafficReconciliation {
        sourceIds = List.copyOf(sourceIds == null ? List.of() : sourceIds);
    }
}
