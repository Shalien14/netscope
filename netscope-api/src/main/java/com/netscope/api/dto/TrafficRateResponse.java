package com.netscope.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.netscope.traffic.MeasurementConfidence;
import com.netscope.traffic.TrafficMeasurementScope;
import com.netscope.traffic.TrafficValueKind;

import java.time.Instant;
import java.util.UUID;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record TrafficRateResponse(
        String sourceId,
        String entityId,
        TrafficMeasurementScope scope,
        UUID deviceId,
        TrafficValueKind valueKind,
        MeasurementConfidence confidence,
        Double uploadBytesPerSecond,
        Double downloadBytesPerSecond,
        Instant intervalStart,
        Instant intervalEnd,
        long durationNanos,
        Instant computedAt,
        boolean stale
) {}
