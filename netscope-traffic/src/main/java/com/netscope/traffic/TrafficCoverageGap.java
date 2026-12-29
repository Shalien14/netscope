package com.netscope.traffic;

import java.util.Objects;

public record TrafficCoverageGap(
        TrafficCoverageGapReason reason,
        String segmentId,
        String sourceId,
        String detail
) {
    public TrafficCoverageGap {
        Objects.requireNonNull(reason, "reason");
        detail = detail == null || detail.isBlank() ? reason.name().replace('_', ' ').toLowerCase() : detail;
    }
}
