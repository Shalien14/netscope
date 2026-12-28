package com.netscope.monitoring;

import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

record DiagnosticContext(
        Optional<NetworkHealthSnapshot> snapshot,
        Optional<NetworkHealthAssessment> assessment,
        Map<UUID, DeviceMonitoringStatus> deviceStatuses,
        Instant detectedAt
) {
    DiagnosticContext {
        Objects.requireNonNull(snapshot, "snapshot");
        Objects.requireNonNull(assessment, "assessment");
        Objects.requireNonNull(deviceStatuses, "deviceStatuses");
        Objects.requireNonNull(detectedAt, "detectedAt");
        if (snapshot.isPresent() && assessment.isPresent()) {
            throw new IllegalArgumentException("provide a snapshot or an assessment, not both");
        }
        for (Map.Entry<UUID, DeviceMonitoringStatus> entry : deviceStatuses.entrySet()) {
            Objects.requireNonNull(entry.getKey(), "device id");
            DeviceMonitoringStatus status = Objects.requireNonNull(entry.getValue(), "device status");
            if (status.status() == null) {
                throw new IllegalArgumentException("device status value must not be null");
            }
            if (status.consecutiveFailures() < 0) {
                throw new IllegalArgumentException("device consecutiveFailures must not be negative");
            }
        }
        deviceStatuses = Map.copyOf(deviceStatuses);
    }
}
