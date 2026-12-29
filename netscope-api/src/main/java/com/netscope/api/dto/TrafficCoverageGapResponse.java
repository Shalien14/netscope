package com.netscope.api.dto;

import com.netscope.traffic.TrafficCoverageGapReason;

public record TrafficCoverageGapResponse(TrafficCoverageGapReason reason, String segmentId,
        String sourceId, String detail) {}
