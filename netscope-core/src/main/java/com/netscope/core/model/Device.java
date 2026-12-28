package com.netscope.core.model;

import java.time.Instant;

public record Device(
        String id,
        String ipAddress,
        String macAddress,
        String hostname,
        Instant lastSeen
) {}

