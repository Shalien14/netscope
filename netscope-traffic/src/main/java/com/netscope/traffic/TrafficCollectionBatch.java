package com.netscope.traffic;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/** All source results produced by one collector cycle. */
public record TrafficCollectionBatch(List<TrafficSourceBatch> sources, Instant completedAt) {
    public TrafficCollectionBatch {
        sources = List.copyOf(Objects.requireNonNull(sources, "sources"));
        Objects.requireNonNull(completedAt, "completedAt");
    }
}
