package com.netscope.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.netscope.traffic.TrafficPeriod;
import com.netscope.traffic.TrafficValueKind;

import java.time.Instant;
import java.util.List;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record TrafficUnattributedResponse(
        Instant generatedAt,
        TrafficPeriod period,
        TrafficTimeWindowResponse window,
        TrafficValueKind valueKind,
        Long uploadBytes,
        Long downloadBytes,
        int measurementCount,
        Instant lastMeasuredAt,
        boolean stale,
        String detail,
        List<TrafficUnattributedBreakdownResponse> byReason,
        List<TrafficUnattributedBreakdownResponse> bySource
) {}
