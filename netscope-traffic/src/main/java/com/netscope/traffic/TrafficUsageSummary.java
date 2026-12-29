package com.netscope.traffic;

import java.time.Instant;
import java.util.Objects;

/** Traffic summary for one period. Scopes are never added together. */
public record TrafficUsageSummary(
        Instant generatedAt,
        TrafficPeriod period,
        TrafficTimeWindow window,
        TrafficUsageTotals hostTraffic,
        TrafficUsageTotals networkTotal,
        TrafficUsageTotals perDevice,
        TrafficUsageTotals unattributed
) {
    public TrafficUsageSummary {
        Objects.requireNonNull(generatedAt, "generatedAt");
        Objects.requireNonNull(period, "period");
        Objects.requireNonNull(window, "window");
        Objects.requireNonNull(hostTraffic, "hostTraffic");
        Objects.requireNonNull(networkTotal, "networkTotal");
        Objects.requireNonNull(perDevice, "perDevice");
        Objects.requireNonNull(unattributed, "unattributed");
    }
}
