package com.netscope.traffic;

/** Explicit decision quality for identity correlation. */
public enum TrafficAttributionConfidence {
    VERIFIED,
    HIGH_CONFIDENCE,
    LOW_CONFIDENCE,
    AMBIGUOUS,
    UNATTRIBUTED
}
