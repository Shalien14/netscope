package com.netscope.traffic;

import java.time.Instant;
import java.util.Objects;

/** Health of a source after its most recent collection attempt. */
public record TrafficSourceHealth(
        String sourceId,
        TrafficSourceStatus status,
        String detail,
        Instant lastAttemptAt,
        Instant lastSuccessAt
) {
    public TrafficSourceHealth {
        if (sourceId == null || sourceId.isBlank()) {
            throw new IllegalArgumentException("sourceId must not be blank");
        }
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(lastAttemptAt, "lastAttemptAt");
    }

    public static TrafficSourceHealth active(String sourceId, Instant at, Instant previousSuccess, String detail) {
        return new TrafficSourceHealth(sourceId, TrafficSourceStatus.ACTIVE, detail, at, at);
    }

    public static TrafficSourceHealth unavailable(String sourceId, Instant at, Instant previousSuccess, String detail) {
        return new TrafficSourceHealth(sourceId, TrafficSourceStatus.UNAVAILABLE, detail, at,
                previousSuccess != null && !at.isBefore(previousSuccess) ? previousSuccess : null);
    }

    public static TrafficSourceHealth unsupported(String sourceId, Instant at, String detail) {
        return new TrafficSourceHealth(sourceId, TrafficSourceStatus.UNSUPPORTED, detail, at, null);
    }
}
