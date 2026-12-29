package com.netscope.collector;

import com.netscope.traffic.TrafficSource;
import com.netscope.traffic.TrafficSourceBatch;

import java.time.Instant;

/** Collects raw cumulative counter snapshots for one traffic source. */
public interface TrafficSourceAdapter {
    TrafficSource source();

    /** Must not throw for expected platform/privilege/data problems; report them in health instead. */
    TrafficSourceBatch collect(Instant attemptedAt);
}
