package com.netscope.traffic;

import java.time.Instant;
import java.util.Objects;

/** Inclusive time range {@code [fromInclusive, toInclusive]}. */
public record TrafficTimeWindow(Instant fromInclusive, Instant toInclusive) {
    public TrafficTimeWindow {
        Objects.requireNonNull(fromInclusive, "fromInclusive");
        Objects.requireNonNull(toInclusive, "toInclusive");
        if (toInclusive.isBefore(fromInclusive)) {
            throw new IllegalArgumentException("window end must not precede start");
        }
    }
}
