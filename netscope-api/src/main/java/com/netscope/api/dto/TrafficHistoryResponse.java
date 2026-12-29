package com.netscope.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.netscope.traffic.TrafficHistoryResolution;
import com.netscope.traffic.TrafficMeasurementScope;
import com.netscope.traffic.TrafficValueKind;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record TrafficHistoryResponse(
        Instant generatedAt,
        TrafficHistoryResolution resolution,
        TrafficTimeWindowResponse window,
        TrafficMeasurementScope scope,
        UUID deviceId,
        TrafficValueKind valueKind,
        String detail,
        int bucketCount,
        List<TrafficHistoryBucketResponse> buckets
) {}
