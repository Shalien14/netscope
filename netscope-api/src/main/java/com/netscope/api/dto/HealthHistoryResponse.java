package com.netscope.api.dto;

import java.util.List;

public record HealthHistoryResponse(int limit, int count, List<HealthResponse> snapshots) {}
