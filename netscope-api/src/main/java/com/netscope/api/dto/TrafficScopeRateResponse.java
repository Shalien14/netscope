package com.netscope.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.netscope.traffic.TrafficSourceScope;
import com.netscope.traffic.TrafficValueKind;

import java.util.List;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record TrafficScopeRateResponse(
        TrafficSourceScope scope,
        TrafficValueKind valueKind,
        Double uploadBytesPerSecond,
        Double downloadBytesPerSecond,
        boolean stale,
        String detail,
        List<String> sourceIds
) {}
