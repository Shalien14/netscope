package com.netscope.traffic;

import java.time.Instant;
import java.util.Objects;

/** Persisted source metadata paired with its latest health. */
public record TrafficSourceState(
        TrafficSource source,
        TrafficSourceHealth health,
        Instant firstSeenAt,
        Instant lastSeenAt
) {
    public TrafficSourceState {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(health, "health");
        Objects.requireNonNull(firstSeenAt, "firstSeenAt");
        Objects.requireNonNull(lastSeenAt, "lastSeenAt");
    }
}
