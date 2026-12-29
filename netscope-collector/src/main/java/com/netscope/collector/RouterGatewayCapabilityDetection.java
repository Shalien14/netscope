package com.netscope.collector;

import java.time.Instant;
import java.util.Objects;

/** Runtime capability result, kept separate from an adapter's declared capabilities. */
public record RouterGatewayCapabilityDetection(
        RouterGatewayCapabilities capabilities,
        Instant detectedAt,
        String detail
) {
    public RouterGatewayCapabilityDetection {
        Objects.requireNonNull(capabilities, "capabilities");
        Objects.requireNonNull(detectedAt, "detectedAt");
    }
}
