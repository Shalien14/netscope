package com.netscope.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record TrafficUnattributedBreakdownResponse(
        String key,
        Long uploadBytes,
        Long downloadBytes,
        int measurementCount
) {}
