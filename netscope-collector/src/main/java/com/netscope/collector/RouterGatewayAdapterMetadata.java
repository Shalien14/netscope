package com.netscope.collector;

import java.util.Set;

/** Vendor-neutral identity and descriptive metadata for an adapter. */
public record RouterGatewayAdapterMetadata(
        String adapterId,
        String displayName,
        String description,
        Set<RouterGatewayProtocol> protocols,
        boolean readOnly
) {
    public RouterGatewayAdapterMetadata {
        if (adapterId == null || adapterId.isBlank()) throw new IllegalArgumentException("adapterId must not be blank");
        if (displayName == null || displayName.isBlank()) throw new IllegalArgumentException("displayName must not be blank");
        protocols = Set.copyOf(protocols == null ? Set.of() : protocols);
        if (!readOnly) throw new IllegalArgumentException("router adapters must be read-only");
    }
}
