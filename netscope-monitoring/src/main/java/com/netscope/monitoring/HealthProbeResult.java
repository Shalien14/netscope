package com.netscope.monitoring;

import java.util.Objects;
import java.util.Optional;

public record HealthProbeResult(
        HealthStatus status,
        Optional<LatencyMeasurement> latency
) {

    public HealthProbeResult {
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(latency, "latency");
    }

    public static HealthProbeResult unknown() {
        return new HealthProbeResult(HealthStatus.UNKNOWN, Optional.empty());
    }
}
