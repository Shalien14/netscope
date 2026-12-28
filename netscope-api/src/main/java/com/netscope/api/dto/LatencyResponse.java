package com.netscope.api.dto;

import java.time.Instant;

public record LatencyResponse(String target, double minimumMillis, double averageMillis,
                              double maximumMillis, int sampleCount, Instant measuredAt) {}
