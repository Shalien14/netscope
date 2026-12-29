package com.netscope.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.netscope.traffic.TrafficAttributionConfidence;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record TrafficConfidenceBucketResponse(
        String category,
        TrafficAttributionConfidence confidence,
        boolean unattributed,
        Long uploadBytes,
        Long downloadBytes,
        int measurementCount
) {}
