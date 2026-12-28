package com.netscope.monitoring;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

public record NetworkHealthSnapshot(
        HealthStatus gatewayStatus,
        HealthStatus internetStatus,
        Optional<LatencyMeasurement> gatewayLatency,
        Optional<LatencyMeasurement> internetLatency,
        Instant measuredAt
) {

    public NetworkHealthSnapshot {
        Objects.requireNonNull(gatewayStatus, "gatewayStatus");
        Objects.requireNonNull(internetStatus, "internetStatus");
        Objects.requireNonNull(gatewayLatency, "gatewayLatency");
        Objects.requireNonNull(internetLatency, "internetLatency");
        Objects.requireNonNull(measuredAt, "measuredAt");
    }
}
