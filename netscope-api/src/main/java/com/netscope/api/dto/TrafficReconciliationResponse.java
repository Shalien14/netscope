package com.netscope.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.List;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record TrafficReconciliationResponse(
        Instant generatedAt, Instant fromInclusive, Instant toInclusive, boolean comparable,
        TrafficUsageTotalsResponse aggregate, TrafficUsageTotalsResponse attributed,
        TrafficUsageTotalsResponse unattributed, Long uploadDifference, Long downloadDifference,
        Double measuredCoverage, List<String> sourceIds, String detail) {}
