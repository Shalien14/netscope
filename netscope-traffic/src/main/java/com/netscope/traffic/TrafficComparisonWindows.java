package com.netscope.traffic;

/** Current and immediately preceding elapsed windows, anchored to UTC calendar boundaries. */
public record TrafficComparisonWindows(
        TrafficTimeWindow current,
        TrafficTimeWindow previous,
        String timezone
) {}
