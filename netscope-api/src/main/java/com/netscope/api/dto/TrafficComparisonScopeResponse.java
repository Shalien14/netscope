package com.netscope.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.netscope.traffic.TrafficMeasurementScope;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record TrafficComparisonScopeResponse(
        TrafficMeasurementScope scope,
        boolean currentAvailable,
        boolean previousAvailable,
        Long currentUploadBytes,
        Long currentDownloadBytes,
        int currentMeasurementCount,
        Long previousUploadBytes,
        Long previousDownloadBytes,
        int previousMeasurementCount,
        Long uploadDifference,
        Long downloadDifference,
        Double uploadPercentageChange,
        Double downloadPercentageChange,
        String detail
) {}
