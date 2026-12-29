package com.netscope.traffic;

import java.time.Instant;
import java.util.Objects;

/** Measured bytes that could not be reliably assigned to a NetScope device. */
public record TrafficUnattributedMeasurement(
        String measurementKey,
        String sourceId,
        String entityId,
        String rawIdentity,
        TrafficUnattributedReason reason,
        MeasurementConfidence confidence,
        Long uploadBytes,
        Long downloadBytes,
        Instant intervalStart,
        Instant intervalEnd,
        long durationNanos,
        Instant recordedAt
) {
    public TrafficUnattributedMeasurement {
        if (measurementKey == null || measurementKey.isBlank()) throw new IllegalArgumentException("measurementKey must not be blank");
        if (sourceId == null || sourceId.isBlank()) throw new IllegalArgumentException("sourceId must not be blank");
        if (entityId == null || entityId.isBlank()) throw new IllegalArgumentException("entityId must not be blank");
        Objects.requireNonNull(reason, "reason");
        Objects.requireNonNull(confidence, "confidence");
        Objects.requireNonNull(intervalStart, "intervalStart");
        Objects.requireNonNull(intervalEnd, "intervalEnd");
        Objects.requireNonNull(recordedAt, "recordedAt");
        if (uploadBytes == null && downloadBytes == null) {
            throw new IllegalArgumentException("unattributed measurement requires at least one direction");
        }
        if ((uploadBytes != null && uploadBytes < 0) || (downloadBytes != null && downloadBytes < 0)) {
            throw new IllegalArgumentException("bytes must not be negative");
        }
        if (durationNanos <= 0) throw new IllegalArgumentException("durationNanos must be positive");
        if (intervalEnd.isBefore(intervalStart)) throw new IllegalArgumentException("intervalEnd precedes intervalStart");
    }

    public static String key(String sourceId, String entityId, TrafficUnattributedReason reason, Instant intervalEnd) {
        return sourceId + "|" + entityId + "|UNATTRIBUTED|" + reason + "|"
                + intervalEnd.getEpochSecond() + "." + intervalEnd.getNano();
    }
}
