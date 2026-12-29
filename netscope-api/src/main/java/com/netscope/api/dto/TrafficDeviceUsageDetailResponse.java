package com.netscope.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.netscope.traffic.AttributionMethod;
import com.netscope.traffic.MeasurementConfidence;
import com.netscope.traffic.TrafficPeriod;
import com.netscope.traffic.TrafficValueKind;

import java.time.Instant;
import java.util.UUID;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record TrafficDeviceUsageDetailResponse(
        UUID deviceId,
        TrafficPeriod period,
        TrafficTimeWindowResponse window,
        TrafficValueKind valueKind,
        Long uploadBytes,
        Long downloadBytes,
        int measurementCount,
        Instant lastMeasuredAt,
        boolean stale,
        AttributionMethod attributionMethod,
        MeasurementConfidence confidence,
        String detail
) {}
