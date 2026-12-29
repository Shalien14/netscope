package com.netscope.traffic;

import java.time.Instant;

/**
 * Totals for one accounting scope. When {@code measurementCount == 0}, byte totals are null
 * rather than zero. {@link TrafficValueKind#UNSUPPORTED} explains why no accounting exists.
 */
public record TrafficUsageTotals(
        TrafficValueKind valueKind,
        Long uploadBytes,
        Long downloadBytes,
        int measurementCount,
        Instant lastMeasuredAt,
        boolean stale,
        String detail
) {
    public static TrafficUsageTotals unsupported(String detail) {
        return new TrafficUsageTotals(TrafficValueKind.UNSUPPORTED, null, null, 0, null, false, detail);
    }
}
