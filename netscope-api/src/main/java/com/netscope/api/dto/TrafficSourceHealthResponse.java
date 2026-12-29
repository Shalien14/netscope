package com.netscope.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.netscope.traffic.TrafficSourceStatus;

import java.time.Instant;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record TrafficSourceHealthResponse(
        TrafficSourceStatus status,
        String detail,
        Instant lastAttemptAt,
        Instant lastSuccessAt
) {}
