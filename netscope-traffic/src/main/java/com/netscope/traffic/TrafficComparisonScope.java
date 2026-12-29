package com.netscope.traffic;

import java.util.Objects;

/** Comparison result for one accounting scope. */
public record TrafficComparisonScope(
        TrafficMeasurementScope scope,
        boolean currentAvailable,
        boolean previousAvailable,
        TrafficAggregate current,
        TrafficAggregate previous,
        Long uploadDifference,
        Long downloadDifference,
        Double uploadPercentageChange,
        Double downloadPercentageChange,
        String detail
) {
    public TrafficComparisonScope {
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(current, "current");
        Objects.requireNonNull(previous, "previous");
        Objects.requireNonNull(detail, "detail");
    }
}
