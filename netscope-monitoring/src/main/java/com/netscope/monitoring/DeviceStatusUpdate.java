package com.netscope.monitoring;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Structured result of one device status evaluation, including whether the status changed. */
public record DeviceStatusUpdate(
        UUID deviceId,
        DeviceStatus previousStatus,
        DeviceStatus currentStatus,
        int consecutiveFailures,
        Instant evaluatedAt,
        Instant statusChangedAt
) {

    public DeviceStatusUpdate {
        Objects.requireNonNull(deviceId, "deviceId");
        Objects.requireNonNull(previousStatus, "previousStatus");
        Objects.requireNonNull(currentStatus, "currentStatus");
        Objects.requireNonNull(evaluatedAt, "evaluatedAt");
        Objects.requireNonNull(statusChangedAt, "statusChangedAt");
        if (consecutiveFailures < 0) {
            throw new IllegalArgumentException("consecutiveFailures must not be negative");
        }
        if (statusChangedAt.isAfter(evaluatedAt)) {
            throw new IllegalArgumentException("statusChangedAt cannot be after evaluatedAt");
        }
    }

    public boolean changed() {
        return previousStatus != currentStatus;
    }

    public DeviceMonitoringStatus current() {
        return new DeviceMonitoringStatus(currentStatus, consecutiveFailures);
    }
}
