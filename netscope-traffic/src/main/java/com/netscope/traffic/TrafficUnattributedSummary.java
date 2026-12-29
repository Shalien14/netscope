package com.netscope.traffic;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/** Period summary of measured bytes that could not be attributed to devices. */
public record TrafficUnattributedSummary(
        Instant generatedAt,
        TrafficPeriod period,
        TrafficTimeWindow window,
        TrafficValueKind valueKind,
        Long uploadBytes,
        Long downloadBytes,
        int measurementCount,
        Instant lastMeasuredAt,
        boolean stale,
        String detail,
        List<TrafficUnattributedBreakdown> byReason,
        List<TrafficUnattributedBreakdown> bySource
) {
    public TrafficUnattributedSummary {
        Objects.requireNonNull(generatedAt, "generatedAt");
        Objects.requireNonNull(period, "period");
        Objects.requireNonNull(window, "window");
        Objects.requireNonNull(valueKind, "valueKind");
        byReason = List.copyOf(Objects.requireNonNull(byReason, "byReason"));
        bySource = List.copyOf(Objects.requireNonNull(bySource, "bySource"));
    }
}
