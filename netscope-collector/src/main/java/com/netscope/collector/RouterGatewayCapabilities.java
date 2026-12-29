package com.netscope.collector;

import com.netscope.traffic.TrafficSourceScope;
import java.util.Set;

/** Capabilities declared or detected by an adapter; declaration is not proof of runtime support. */
public record RouterGatewayCapabilities(
        Set<TrafficSourceScope> scopes,
        boolean directional,
        boolean ipv6,
        boolean cumulativeCounters,
        boolean identityAttribution,
        boolean readOnly
) {
    public RouterGatewayCapabilities {
        scopes = Set.copyOf(scopes == null ? Set.of() : scopes);
        if (!readOnly) throw new IllegalArgumentException("router capabilities must be read-only");
        if (scopes.contains(TrafficSourceScope.DEVICE_ACCOUNTING) && !identityAttribution) {
            throw new IllegalArgumentException("device accounting requires identity attribution");
        }
    }

    public static RouterGatewayCapabilities unsupported() {
        return new RouterGatewayCapabilities(Set.of(), false, false, false, false, true);
    }
}
