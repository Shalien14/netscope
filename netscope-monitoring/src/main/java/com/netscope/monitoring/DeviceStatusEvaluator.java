package com.netscope.monitoring;

import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** Tracks probe outcomes without changing the core DeviceRecord model. */
public final class DeviceStatusEvaluator {

    private final int consecutiveFailureThreshold;
    private final Clock clock;
    private final Map<UUID, DeviceStatusEvaluation> statuses = new HashMap<>();

    public DeviceStatusEvaluator(int consecutiveFailureThreshold) {
        this(consecutiveFailureThreshold, Clock.systemUTC());
    }

    DeviceStatusEvaluator(int consecutiveFailureThreshold, Clock clock) {
        if (consecutiveFailureThreshold < 1) {
            throw new IllegalArgumentException("consecutiveFailureThreshold must be at least 1");
        }
        this.consecutiveFailureThreshold = consecutiveFailureThreshold;
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public synchronized DeviceMonitoringStatus getStatus(UUID deviceId) {
        Objects.requireNonNull(deviceId, "deviceId");
        DeviceStatusEvaluation evaluation = statuses.get(deviceId);
        return evaluation == null ? new DeviceMonitoringStatus(DeviceStatus.UNKNOWN, 0)
                : evaluation.status();
    }

    public synchronized DeviceStatusUpdate recordSuccess(UUID deviceId) {
        Objects.requireNonNull(deviceId, "deviceId");
        DeviceMonitoringStatus status = new DeviceMonitoringStatus(DeviceStatus.ONLINE, 0);
        return record(deviceId, status);
    }

    public synchronized DeviceStatusUpdate recordFailure(UUID deviceId) {
        Objects.requireNonNull(deviceId, "deviceId");
        int consecutiveFailures = getStatus(deviceId).consecutiveFailures() + 1;
        DeviceStatus status = consecutiveFailures >= consecutiveFailureThreshold
                ? DeviceStatus.OFFLINE
                : DeviceStatus.SUSPECTED_OFFLINE;
        DeviceMonitoringStatus updated = new DeviceMonitoringStatus(status, consecutiveFailures);
        return record(deviceId, updated);
    }

    /** Returns an immutable copy of timestamped evaluations for all devices seen by this evaluator. */
    synchronized Map<UUID, DeviceStatusEvaluation> getEvaluationSnapshot() {
        return Map.copyOf(statuses);
    }

    private DeviceStatusUpdate record(UUID deviceId, DeviceMonitoringStatus updated) {
        Instant now = clock.instant();
        DeviceStatusEvaluation previous = statuses.get(deviceId);
        DeviceStatus previousStatus = previous == null
                ? DeviceStatus.UNKNOWN : previous.status().status();
        Instant changedAt = previous == null || previous.status().status() != updated.status()
                ? now : previous.statusChangedAt();
        statuses.put(deviceId, new DeviceStatusEvaluation(updated, now, changedAt));
        return new DeviceStatusUpdate(deviceId, previousStatus, updated.status(),
                updated.consecutiveFailures(), now, changedAt);
    }
}
