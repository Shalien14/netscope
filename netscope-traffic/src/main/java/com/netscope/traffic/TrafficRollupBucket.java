package com.netscope.traffic;

import java.time.Instant;
import java.util.Objects;

/** Summed hourly rollup row for one UTC hour and one accounting scope. */
public record TrafficRollupBucket(
        Instant bucketStart,
        Long uploadBytes,
        Long downloadBytes,
        int measurementCount
) {
    public TrafficRollupBucket {
        Objects.requireNonNull(bucketStart, "bucketStart");
        if (measurementCount < 1) throw new IllegalArgumentException("bucket requires measurements");
    }
}
