package com.netscope.monitoring;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

public record NetworkHealthSnapshot(
        HealthStatus gatewayStatus,
        HealthStatus internetStatus,
        Optional<DnsHealthMeasurement> dnsMeasurement,
        Optional<LatencyMeasurement> gatewayLatency,
        Optional<LatencyMeasurement> internetLatency,
        Optional<PacketLossMeasurement> gatewayPacketLoss,
        Optional<PacketLossMeasurement> internetPacketLoss,
        NetworkQualityAssessment networkQuality,
        Instant measuredAt
) {

    public NetworkHealthSnapshot {
        Objects.requireNonNull(gatewayStatus, "gatewayStatus");
        Objects.requireNonNull(internetStatus, "internetStatus");
        Objects.requireNonNull(dnsMeasurement, "dnsMeasurement");
        Objects.requireNonNull(gatewayLatency, "gatewayLatency");
        Objects.requireNonNull(internetLatency, "internetLatency");
        Objects.requireNonNull(gatewayPacketLoss, "gatewayPacketLoss");
        Objects.requireNonNull(internetPacketLoss, "internetPacketLoss");
        Objects.requireNonNull(networkQuality, "networkQuality");
        Objects.requireNonNull(measuredAt, "measuredAt");
    }

    /** Backward-compatible constructor for Batch 1 callers. */
    public NetworkHealthSnapshot(
            HealthStatus gatewayStatus,
            HealthStatus internetStatus,
            Optional<LatencyMeasurement> gatewayLatency,
            Optional<LatencyMeasurement> internetLatency,
            Instant measuredAt) {
        this(gatewayStatus, internetStatus, Optional.empty(), gatewayLatency, internetLatency,
                Optional.empty(), Optional.empty(), NetworkQualityAssessment.unknown(), measuredAt);
    }

    public HealthStatus dnsStatus() {
        return dnsMeasurement.map(DnsHealthMeasurement::status).orElse(HealthStatus.UNKNOWN);
    }

    public Optional<LatencyMeasurement> dnsLatency() {
        return dnsMeasurement.flatMap(DnsHealthMeasurement::resolutionLatency);
    }
}
