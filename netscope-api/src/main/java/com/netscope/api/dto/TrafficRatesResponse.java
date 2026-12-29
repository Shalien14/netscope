package com.netscope.api.dto;

import java.time.Instant;
import java.util.List;

public record TrafficRatesResponse(
        Instant generatedAt,
        long staleAfterSeconds,
        List<TrafficScopeRateResponse> scopes,
        List<TrafficRateResponse> entities
) {}
