package com.netscope.traffic;

/** Unattributed bytes grouped by reason or source. */
public record TrafficUnattributedBreakdown(
        String key,
        Long uploadBytes,
        Long downloadBytes,
        int measurementCount
) {}
