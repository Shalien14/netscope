package com.netscope.traffic;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** One measured interval for a host/network total or an attributed device. */
public record TrafficIntervalMeasurement(
        String measurementKey,
        String sourceId,
        String entityId,
        TrafficMeasurementScope scope,
        UUID deviceId,
        TrafficValueKind valueKind,
        AttributionMethod attributionMethod,
        MeasurementConfidence confidence,
        Long uploadBytes,
        Long downloadBytes,
        Instant intervalStart,
        Instant intervalEnd,
        long durationNanos,
        Instant recordedAt,
        String rawIdentity
) {
    public TrafficIntervalMeasurement {
        if (measurementKey == null || measurementKey.isBlank()) throw new IllegalArgumentException("measurementKey must not be blank");
        if (sourceId == null || sourceId.isBlank()) throw new IllegalArgumentException("sourceId must not be blank");
        if (entityId == null || entityId.isBlank()) throw new IllegalArgumentException("entityId must not be blank");
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(valueKind, "valueKind");
        Objects.requireNonNull(confidence, "confidence");
        Objects.requireNonNull(intervalStart, "intervalStart");
        Objects.requireNonNull(intervalEnd, "intervalEnd");
        Objects.requireNonNull(recordedAt, "recordedAt");
        if (scope == TrafficMeasurementScope.DEVICE && deviceId == null) {
            throw new IllegalArgumentException("DEVICE measurement requires deviceId");
        }
        if (scope != TrafficMeasurementScope.DEVICE && deviceId != null) {
            throw new IllegalArgumentException("only DEVICE measurements carry a deviceId");
        }
        if (scope == TrafficMeasurementScope.UNATTRIBUTED) {
            throw new IllegalArgumentException("unattributed bytes use TrafficUnattributedMeasurement");
        }
        if (uploadBytes == null && downloadBytes == null) {
            throw new IllegalArgumentException("measurement requires at least one direction");
        }
        if ((uploadBytes != null && uploadBytes < 0) || (downloadBytes != null && downloadBytes < 0)) {
            throw new IllegalArgumentException("bytes must not be negative");
        }
        if (durationNanos <= 0) throw new IllegalArgumentException("durationNanos must be positive");
        if (intervalEnd.isBefore(intervalStart)) throw new IllegalArgumentException("intervalEnd precedes intervalStart");
        if (scope == TrafficMeasurementScope.DEVICE) {
            Objects.requireNonNull(attributionMethod, "attributionMethod");
        }
    }

    public static String key(String sourceId, String entityId, TrafficMeasurementScope scope,
                             UUID deviceId, Instant intervalEnd) {
        return sourceId + "|" + entityId + "|" + scope + "|" + (deviceId == null ? "" : deviceId)
                + "|" + intervalEnd.getEpochSecond() + "." + intervalEnd.getNano();
    }
}
