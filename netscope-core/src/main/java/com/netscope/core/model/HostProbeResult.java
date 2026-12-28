package com.netscope.core.model;

import java.time.Instant;

public record HostProbeResult(
        String ipAddress,
        String interfaceName,
        String probeMethod,
        Instant observedAt
) {}
