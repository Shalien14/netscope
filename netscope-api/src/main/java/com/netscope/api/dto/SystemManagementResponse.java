package com.netscope.api.dto;

import java.time.Instant;

public record SystemManagementResponse(String state, String backendStatus, String collectorStatus,
                                       Instant startedAt, Instant lastSuccessfulStartupAt,
                                       String detail) {
}
