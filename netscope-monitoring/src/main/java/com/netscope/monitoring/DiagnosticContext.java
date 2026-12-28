package com.netscope.monitoring;

import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

record DiagnosticContext(
        Optional<NetworkHealthSnapshot> snapshot,
        Optional<NetworkHealthAssessment> assessment,
        Map<UUID, DeviceMonitoringSnapshot> deviceSnapshots,
        Instant detectedAt,
        SentinelConfiguration configuration
) {
    DiagnosticContext {
        Objects.requireNonNull(snapshot, "snapshot");
        Objects.requireNonNull(assessment, "assessment");
        Objects.requireNonNull(deviceSnapshots, "deviceSnapshots");
        Objects.requireNonNull(detectedAt, "detectedAt");
        Objects.requireNonNull(configuration, "configuration");
        if (snapshot.isPresent() && assessment.isPresent()) {
            throw new IllegalArgumentException("provide a snapshot or an assessment, not both");
        }
        for (Map.Entry<UUID, DeviceMonitoringSnapshot> entry : deviceSnapshots.entrySet()) {
            Objects.requireNonNull(entry.getKey(), "device id");
            DeviceMonitoringSnapshot device = Objects.requireNonNull(entry.getValue(), "device snapshot");
            if (!entry.getKey().equals(device.deviceId())) {
                throw new IllegalArgumentException("device snapshot key must match deviceId");
            }
        }
        deviceSnapshots = Map.copyOf(deviceSnapshots);
    }

    boolean isFresh(Instant observedAt) {
        if (observedAt == null || observedAt.isAfter(detectedAt)) return false;
        return !observedAt.isBefore(detectedAt.minus(configuration.maximumEvidenceAge()));
    }

    boolean hasCurrentDeviceEvaluation(DeviceMonitoringSnapshot device) {
        return device.lastEvaluatedAt().filter(this::isFresh).isPresent();
    }

    boolean hasFreshSnapshot() {
        return snapshot.filter(value -> isFresh(value.measuredAt())).isPresent();
    }

    boolean hasFreshAssessment() {
        return assessment.filter(value -> isFresh(value.assessedAt())).isPresent();
    }

    boolean gatewayUnavailable() {
        return hasFreshSnapshot()
                && snapshot.orElseThrow().gatewayStatus() == HealthStatus.UNAVAILABLE
                && !hasConflict("gateway");
    }

    boolean hasConflict(String component) {
        if (!hasFreshSnapshot()) return false;
        NetworkHealthSnapshot value = snapshot.orElseThrow();
        return switch (component) {
            case "gateway" -> value.gatewayStatus() == HealthStatus.UNAVAILABLE
                    && value.gatewayLatency().filter(latency -> isFresh(latency.measuredAt())
                        && latency.sampleCount() > 0).isPresent();
            case "internet" -> value.internetStatus() == HealthStatus.UNAVAILABLE
                    && value.internetLatency().filter(latency -> isFresh(latency.measuredAt())
                        && latency.sampleCount() > 0).isPresent();
            case "dns" -> value.dnsMeasurement().filter(dns -> isFresh(dns.measuredAt())
                    && dns.status() == HealthStatus.UNAVAILABLE && dns.successfulQueries() > 0).isPresent();
            default -> false;
        };
    }

    java.util.List<DeviceMonitoringSnapshot> currentDeviceSnapshots() {
        return deviceSnapshots.values().stream().filter(this::hasCurrentDeviceEvaluation)
                .sorted(java.util.Comparator.comparing(value -> value.deviceId().toString()))
                .toList();
    }
}
