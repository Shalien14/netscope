package com.netscope.traffic;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/** Read-only comparison of equivalent elapsed UTC periods. */
public record TrafficPeriodComparison(
        Instant generatedAt,
        TrafficPeriod period,
        TrafficComparisonWindows windows,
        List<TrafficComparisonScope> scopes
) {
    public TrafficPeriodComparison {
        Objects.requireNonNull(generatedAt, "generatedAt");
        Objects.requireNonNull(period, "period");
        Objects.requireNonNull(windows, "windows");
        scopes = List.copyOf(Objects.requireNonNull(scopes, "scopes"));
    }
}
