package com.netscope.traffic;

import java.time.Instant;

/** Aggregated byte totals. Null byte totals mean no measurement for that direction. */
public record TrafficAggregate(
        Long uploadBytes,
        Long downloadBytes,
        int measurementCount,
        Instant lastMeasuredAt
) {
    public static TrafficAggregate empty() {
        return new TrafficAggregate(null, null, 0, null);
    }

    public boolean hasMeasurements() {
        return measurementCount > 0;
    }
}
