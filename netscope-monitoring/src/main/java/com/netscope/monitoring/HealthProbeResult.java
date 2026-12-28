package com.netscope.monitoring;

import java.util.Objects;
import java.util.Optional;

public record HealthProbeResult(
        HealthStatus status,
        Optional<LatencyMeasurement> latency,
        Optional<PacketLossMeasurement> packetLoss
) {

    public HealthProbeResult {
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(latency, "latency");
        Objects.requireNonNull(packetLoss, "packetLoss");
    }

    public HealthProbeResult(HealthStatus status, Optional<LatencyMeasurement> latency) {
        this(status, latency, Optional.empty());
    }

    public static HealthProbeResult unknown() {
        return new HealthProbeResult(HealthStatus.UNKNOWN, Optional.empty(), Optional.empty());
    }
}
