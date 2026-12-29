package com.netscope.api.dto;

import com.netscope.traffic.DeviceUsageSort;
import com.netscope.traffic.TrafficPeriod;

import java.time.Instant;
import java.util.List;

public record TrafficDeviceUsageListResponse(
        Instant generatedAt,
        TrafficPeriod period,
        TrafficTimeWindowResponse window,
        DeviceUsageSort sort,
        int limit,
        int count,
        List<TrafficDeviceUsageResponse> devices
) {}
