package com.netscope.traffic;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Per-device measured usage over a period. Only devices with actual measurements are returned. */
public record TrafficDeviceUsage(
        UUID deviceId,
        Long uploadBytes,
        Long downloadBytes,
        int measurementCount,
        Instant lastMeasuredAt,
        AttributionMethod attributionMethod,
        MeasurementConfidence confidence,
        String sourceId
) {
    public TrafficDeviceUsage {
        Objects.requireNonNull(deviceId, "deviceId");
        if (measurementCount < 1) throw new IllegalArgumentException("device usage requires measurements");
    }
}
