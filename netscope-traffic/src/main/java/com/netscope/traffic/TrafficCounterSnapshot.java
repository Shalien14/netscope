package com.netscope.traffic;

import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

/**
 * Raw cumulative counter sample for one source entity.
 *
 * <p>Counters that a source does not expose are {@code null}. A missing counter is never
 * represented as zero. {@code metadata} fields are raw evidence only; attribution happens
 * in the accounting layer using time-bounded bindings.</p>
 */
public record TrafficCounterSnapshot(
        String sourceId,
        String entityId,
        Instant observedAt,
        Long monotonicNanos,
        Long rxBytes,
        Long txBytes,
        TrafficCounterDirection direction,
        CounterWidth counterWidth,
        String ipAddress,
        String macAddress,
        UUID configuredDeviceId,
        String rawIdentity
) {
    public TrafficCounterSnapshot {
        if (sourceId == null || sourceId.isBlank()) {
            throw new IllegalArgumentException("sourceId must not be blank");
        }
        if (entityId == null || entityId.isBlank()) {
            throw new IllegalArgumentException("entityId must not be blank");
        }
        Objects.requireNonNull(observedAt, "observedAt");
        Objects.requireNonNull(direction, "direction");
        counterWidth = counterWidth == null ? CounterWidth.UNKNOWN : counterWidth;
        if (rxBytes != null && rxBytes < 0) throw new IllegalArgumentException("rxBytes must not be negative");
        if (txBytes != null && txBytes < 0) throw new IllegalArgumentException("txBytes must not be negative");
        if (direction == TrafficCounterDirection.BOTH && (rxBytes == null || txBytes == null)) {
            throw new IllegalArgumentException("BOTH direction requires rxBytes and txBytes");
        }
        if (direction == TrafficCounterDirection.UPLOAD && txBytes == null) {
            throw new IllegalArgumentException("UPLOAD direction requires txBytes");
        }
        if (direction == TrafficCounterDirection.DOWNLOAD && rxBytes == null) {
            throw new IllegalArgumentException("DOWNLOAD direction requires rxBytes");
        }
        ipAddress = normalizeIp(ipAddress);
        macAddress = normalizeMac(macAddress);
    }

    public static String normalizeMac(String mac) {
        if (mac == null) return null;
        String normalized = mac.trim().toLowerCase(Locale.ROOT).replace('-', ':');
        return normalized.isEmpty() ? null : normalized;
    }

    public static String normalizeIp(String ip) {
        if (ip == null) return null;
        String normalized = ip.trim();
        return normalized.isEmpty() ? null : normalized;
    }
}
