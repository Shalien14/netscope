package com.netscope.monitoring;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Immutable device identity and monitoring state captured together by the monitoring service. */
public record DeviceMonitoringSnapshot(
        UUID deviceId,
        Optional<String> hostname,
        Set<String> ipAddresses,
        DeviceMonitoringStatus status,
        Optional<Instant> lastEvaluatedAt,
        Optional<Instant> statusChangedAt
) {
    public DeviceMonitoringSnapshot {
        Objects.requireNonNull(deviceId, "deviceId");
        Objects.requireNonNull(hostname, "hostname");
        hostname = hostname.map(String::trim);
        if (hostname.filter(String::isBlank).isPresent()) {
            throw new IllegalArgumentException("hostname must not be blank when present");
        }
        ipAddresses = Set.copyOf(Objects.requireNonNull(ipAddresses, "ipAddresses"));
        if (ipAddresses.stream().anyMatch(ip -> ip == null || ip.isBlank())) {
            throw new IllegalArgumentException("ipAddresses must not contain blank values");
        }
        Objects.requireNonNull(status, "status");
        if (status.status() == null || status.consecutiveFailures() < 0) {
            throw new IllegalArgumentException("status must contain a valid state and failure count");
        }
        Objects.requireNonNull(lastEvaluatedAt, "lastEvaluatedAt");
        Objects.requireNonNull(statusChangedAt, "statusChangedAt");
        if (statusChangedAt.isPresent() && lastEvaluatedAt.isEmpty()) {
            throw new IllegalArgumentException("statusChangedAt requires lastEvaluatedAt");
        }
        if (statusChangedAt.isPresent()
                && statusChangedAt.orElseThrow().isAfter(lastEvaluatedAt.orElseThrow())) {
            throw new IllegalArgumentException("statusChangedAt cannot be after lastEvaluatedAt");
        }
    }
}
