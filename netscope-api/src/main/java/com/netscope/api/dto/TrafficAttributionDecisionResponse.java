package com.netscope.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.netscope.traffic.TrafficAttributionConfidence;
import com.netscope.traffic.TrafficUnattributedReason;
import java.time.Instant;
import java.util.UUID;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record TrafficAttributionDecisionResponse(
        String measurementKey, String sourceId, String sourceReportedDeviceId, UUID resolvedDeviceId,
        TrafficAttributionConfidence confidence, TrafficUnattributedReason reason, String evidence,
        Instant evidenceAt, String networkId, String segmentId, Instant decidedAt) {}
