package com.netscope.traffic;

import java.time.Instant;
import java.util.Objects;

/** Instantaneous rate derived from one measured interval. Missing directions remain null. */
public record TrafficRate(
        String sourceId,
        String entityId,
        TrafficMeasurementScope scope,
        java.util.UUID deviceId,
        TrafficValueKind valueKind,
        MeasurementConfidence confidence,
        Double uploadBytesPerSecond,
        Double downloadBytesPerSecond,
        Instant intervalStart,
        Instant intervalEnd,
        long durationNanos,
        Instant computedAt,
        boolean stale
) {
    public TrafficRate {
        if (sourceId == null || sourceId.isBlank()) throw new IllegalArgumentException("sourceId must not be blank");
        if (entityId == null || entityId.isBlank()) throw new IllegalArgumentException("entityId must not be blank");
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(valueKind, "valueKind");
        Objects.requireNonNull(confidence, "confidence");
        Objects.requireNonNull(intervalStart, "intervalStart");
        Objects.requireNonNull(intervalEnd, "intervalEnd");
        Objects.requireNonNull(computedAt, "computedAt");
        if (durationNanos <= 0) throw new IllegalArgumentException("durationNanos must be positive");
    }
}
