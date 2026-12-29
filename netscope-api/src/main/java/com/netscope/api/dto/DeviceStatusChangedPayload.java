package com.netscope.api.dto;

import java.time.Instant;
import java.util.UUID;

/** Payload of a {@code device.status.changed} server-sent event. */
public record DeviceStatusChangedPayload(
        UUID deviceId,
        String previousStatus,
        String currentStatus,
        int consecutiveFailures,
        Instant evaluatedAt
) {}
