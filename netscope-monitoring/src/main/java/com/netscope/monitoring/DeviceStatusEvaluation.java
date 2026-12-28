package com.netscope.monitoring;

import java.time.Instant;
import java.util.Objects;

record DeviceStatusEvaluation(
        DeviceMonitoringStatus status,
        Instant lastEvaluatedAt,
        Instant statusChangedAt
) {
    DeviceStatusEvaluation {
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(lastEvaluatedAt, "lastEvaluatedAt");
        Objects.requireNonNull(statusChangedAt, "statusChangedAt");
    }
}
