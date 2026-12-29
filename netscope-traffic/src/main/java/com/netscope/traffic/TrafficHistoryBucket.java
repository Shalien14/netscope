package com.netscope.traffic;

import java.time.Instant;
import java.util.Objects;

/** One non-empty hourly or daily history bucket. Missing buckets are never filled with zero. */
public record TrafficHistoryBucket(
        Instant bucketStart,
        TrafficValueKind valueKind,
        Long uploadBytes,
        Long downloadBytes,
        int measurementCount
) {
    public TrafficHistoryBucket {
        Objects.requireNonNull(bucketStart, "bucketStart");
        Objects.requireNonNull(valueKind, "valueKind");
        if (measurementCount < 1) throw new IllegalArgumentException("bucket requires measurements");
    }
}
