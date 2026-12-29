package com.netscope.traffic;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/** One source's result for one collection cycle. */
public record TrafficSourceBatch(
        TrafficSource source,
        TrafficSourceHealth health,
        List<TrafficCounterSnapshot> snapshots,
        Instant collectedAt
) {
    public TrafficSourceBatch {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(health, "health");
        snapshots = List.copyOf(Objects.requireNonNull(snapshots, "snapshots"));
        Objects.requireNonNull(collectedAt, "collectedAt");
        if (!source.sourceId().equals(health.sourceId())) {
            throw new IllegalArgumentException("health sourceId must match source");
        }
        for (TrafficCounterSnapshot snapshot : snapshots) {
            if (!source.sourceId().equals(snapshot.sourceId())) {
                throw new IllegalArgumentException("snapshot sourceId must match source");
            }
        }
    }
}
