package com.netscope.core.model;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

public record DeviceRecord(
        UUID id,
        String macAddress,
        String hostname,
        String interfaceName,
        Set<String> ipAddresses,
        Set<DiscoverySource> discoverySources,
        Instant firstSeen,
        Instant lastObserved
) {

    public DeviceRecord {
        ipAddresses = Set.copyOf(ipAddresses);
        discoverySources = Set.copyOf(discoverySources);
    }
}

