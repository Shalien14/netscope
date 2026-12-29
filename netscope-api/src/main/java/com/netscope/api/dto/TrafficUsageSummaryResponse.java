package com.netscope.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.netscope.traffic.TrafficPeriod;

import java.time.Instant;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record TrafficUsageSummaryResponse(
        Instant generatedAt,
        TrafficPeriod period,
        TrafficTimeWindowResponse window,
        TrafficUsageTotalsResponse hostTraffic,
        TrafficUsageTotalsResponse networkTotal,
        TrafficUsageTotalsResponse perDevice,
        TrafficUsageTotalsResponse unattributed
) {}
