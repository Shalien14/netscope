package com.netscope.api.dto;

import com.netscope.traffic.TrafficPeriod;

import java.time.Instant;
import java.util.List;

public record TrafficConfidenceDistributionResponse(
        Instant generatedAt,
        TrafficPeriod period,
        TrafficTimeWindowResponse window,
        boolean available,
        String availability,
        String detail,
        List<TrafficConfidenceBucketResponse> buckets
) {}
