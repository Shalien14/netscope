package com.netscope.core.model;

import java.time.Instant;

public record DeviceObservation(
        String ipAddress,
        String macAddress,
        String hostname,
        String interfaceName,
        DiscoverySource source,
        Instant observedAt
) {}

