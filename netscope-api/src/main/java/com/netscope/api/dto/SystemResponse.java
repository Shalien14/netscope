package com.netscope.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record SystemResponse(String applicationName, String version, String apiStatus,
                             Instant startedAt, Instant serverTime) {}
