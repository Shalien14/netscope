package com.netscope.traffic;

import java.time.Instant;
import java.util.Objects;

/**
 * Outcome of applying {@link TrafficDeltaCalculator} to one sample. {@code uploadBytes} and
 * {@code downloadBytes} are non-null only for {@link TrafficDeltaOutcome#MEASURED}, and a
 * direction can be null when the source exposes only one direction.
 */
public record TrafficDeltaResult(
        TrafficDeltaOutcome outcome,
        String sourceId,
        String entityId,
        Long uploadBytes,
        Long downloadBytes,
        long durationNanos,
        Instant intervalStart,
        Instant intervalEnd,
        boolean clockAdjusted,
        boolean updateCheckpoint,
        String detail
) {
    public TrafficDeltaResult {
        Objects.requireNonNull(outcome, "outcome");
        if (sourceId == null || sourceId.isBlank()) throw new IllegalArgumentException("sourceId must not be blank");
        if (entityId == null || entityId.isBlank()) throw new IllegalArgumentException("entityId must not be blank");
        if (outcome == TrafficDeltaOutcome.MEASURED) {
            if (uploadBytes == null && downloadBytes == null) {
                throw new IllegalArgumentException("MEASURED delta requires at least one direction");
            }
            if (durationNanos <= 0) throw new IllegalArgumentException("MEASURED delta requires positive duration");
            Objects.requireNonNull(intervalStart, "intervalStart");
            Objects.requireNonNull(intervalEnd, "intervalEnd");
        } else if (uploadBytes != null || downloadBytes != null) {
            throw new IllegalArgumentException("non-measured delta must not carry bytes");
        }
    }

    public boolean measured() {
        return outcome == TrafficDeltaOutcome.MEASURED;
    }
}
