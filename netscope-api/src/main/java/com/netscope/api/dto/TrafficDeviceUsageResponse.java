package com.netscope.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.netscope.traffic.AttributionMethod;
import com.netscope.traffic.MeasurementConfidence;

import java.time.Instant;
import java.util.UUID;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record TrafficDeviceUsageResponse(
        UUID deviceId,
        Long uploadBytes,
        Long downloadBytes,
        int measurementCount,
        Instant lastMeasuredAt,
        AttributionMethod attributionMethod,
        MeasurementConfidence confidence,
        String sourceId
) {}
