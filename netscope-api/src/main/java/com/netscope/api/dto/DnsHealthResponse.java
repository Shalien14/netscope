package com.netscope.api.dto;

import com.netscope.monitoring.HealthStatus;
import java.time.Instant;
import java.util.List;

public record DnsHealthResponse(HealthStatus status, int totalQueries, int successfulQueries,
                                int failedQueries, List<String> failedHostnames,
                                LatencyResponse resolutionLatency, Instant measuredAt) {}
