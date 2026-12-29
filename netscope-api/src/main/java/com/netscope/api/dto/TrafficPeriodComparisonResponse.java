package com.netscope.api.dto;

import com.netscope.traffic.TrafficPeriod;

import java.time.Instant;
import java.util.List;

public record TrafficPeriodComparisonResponse(
        Instant generatedAt,
        TrafficPeriod period,
        String timezone,
        TrafficTimeWindowResponse currentWindow,
        TrafficTimeWindowResponse previousWindow,
        List<TrafficComparisonScopeResponse> scopes
) {}
