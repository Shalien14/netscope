package com.netscope.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.netscope.traffic.TrafficValueKind;

import java.time.Instant;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record TrafficUsageTotalsResponse(
        TrafficValueKind valueKind,
        Long uploadBytes,
        Long downloadBytes,
        int measurementCount,
        Instant lastMeasuredAt,
        boolean stale,
        String detail
) {}
