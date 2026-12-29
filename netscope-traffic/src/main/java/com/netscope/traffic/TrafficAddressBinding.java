package com.netscope.traffic;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Time-bounded ownership of an IP/MAC identity by a persistent NetScope device.
 * {@code validUntil == null} means the binding is still open. Binding intervals are
 * conservative: traffic is attributed only when a reliable binding covers the whole
 * measured interval.
 */
public record TrafficAddressBinding(
        UUID deviceId,
        String ipAddress,
        String macAddress,
        AttributionMethod method,
        MeasurementConfidence confidence,
        String sourceId,
        String rawIdentity,
        Instant validFrom,
        Instant validUntil
) {
    public TrafficAddressBinding {
        Objects.requireNonNull(deviceId, "deviceId");
        ipAddress = TrafficCounterSnapshot.normalizeIp(ipAddress);
        macAddress = TrafficCounterSnapshot.normalizeMac(macAddress);
        if (ipAddress == null && macAddress == null) {
            throw new IllegalArgumentException("binding requires an IP address or MAC address");
        }
        Objects.requireNonNull(method, "method");
        Objects.requireNonNull(confidence, "confidence");
        if (sourceId == null || sourceId.isBlank()) throw new IllegalArgumentException("sourceId must not be blank");
        Objects.requireNonNull(validFrom, "validFrom");
        if (validUntil != null && validUntil.isBefore(validFrom)) {
            throw new IllegalArgumentException("validUntil must not precede validFrom");
        }
    }

    /** True when this binding covers the closed interval {@code [from, to]}. */
    public boolean covers(Instant from, Instant to) {
        if (validFrom.isAfter(from)) return false;
        return validUntil == null || !validUntil.isBefore(to);
    }

    /** True when the binding is valid at the instant {@code at}. */
    public boolean isActiveAt(Instant at) {
        return !validFrom.isAfter(at) && (validUntil == null || validUntil.isAfter(at));
    }
}
