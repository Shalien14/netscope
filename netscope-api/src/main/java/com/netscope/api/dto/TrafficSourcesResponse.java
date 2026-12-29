package com.netscope.api.dto;

import java.time.Instant;
import java.util.List;

public record TrafficSourcesResponse(
        Instant generatedAt,
        int count,
        List<TrafficSourceResponse> sources
) {}
