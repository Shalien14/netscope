package com.netscope.monitoring;

import java.time.Instant;
import java.util.Objects;

public record LatencyMeasurement(
        String target,
        double minimumMillis,
        double averageMillis,
        double maximumMillis,
        int sampleCount,
        Instant measuredAt
) {

    public LatencyMeasurement {
        if (target == null || target.isBlank()) {
            throw new IllegalArgumentException("target must not be blank");
        }
        if (!isValidLatency(minimumMillis) || !isValidLatency(averageMillis)
                || !isValidLatency(maximumMillis)) {
            throw new IllegalArgumentException("latency values must be finite and nonnegative");
        }
        if (sampleCount < 1) {
            throw new IllegalArgumentException("sampleCount must be positive");
        }
        if (minimumMillis > averageMillis || averageMillis > maximumMillis) {
            throw new IllegalArgumentException("latency values must satisfy min <= average <= max");
        }
        Objects.requireNonNull(measuredAt, "measuredAt");
    }

    private static boolean isValidLatency(double value) {
        return Double.isFinite(value) && value >= 0;
    }
}
