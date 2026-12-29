package com.netscope.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.netscope.traffic.TrafficSourceScope;
import com.netscope.traffic.TrafficSourceType;

import java.time.Instant;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record TrafficSourceResponse(
        String sourceId,
        TrafficSourceType type,
        TrafficSourceScope scope,
        String displayName,
        String platform,
        String description,
        TrafficSourceCapabilitiesResponse capabilities,
        TrafficSourceHealthResponse health,
        Instant firstSeenAt,
        Instant lastSeenAt
) {}
