package com.netscope.monitoring;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Immutable event describing a device transition between two distinct monitoring states. */
public record DeviceStatusChangedEvent(
        UUID eventId,
        Instant occurredAt,
        UUID deviceId,
        DeviceStatus previousStatus,
        DeviceStatus currentStatus,
        int consecutiveFailures,
        Instant evaluatedAt
) implements NetScopeEvent {

    public DeviceStatusChangedEvent {
        Objects.requireNonNull(eventId, "eventId");
        Objects.requireNonNull(occurredAt, "occurredAt");
        Objects.requireNonNull(deviceId, "deviceId");
        Objects.requireNonNull(previousStatus, "previousStatus");
        Objects.requireNonNull(currentStatus, "currentStatus");
        Objects.requireNonNull(evaluatedAt, "evaluatedAt");
        if (previousStatus == currentStatus) {
            throw new IllegalArgumentException(
                    "previousStatus and currentStatus must differ for a status change");
        }
        if (consecutiveFailures < 0) {
            throw new IllegalArgumentException("consecutiveFailures must not be negative");
        }
        if (occurredAt.isAfter(evaluatedAt)) {
            throw new IllegalArgumentException("occurredAt cannot be after evaluatedAt");
        }
    }
}
