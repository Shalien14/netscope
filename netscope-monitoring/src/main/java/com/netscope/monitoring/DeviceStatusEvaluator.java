package com.netscope.monitoring;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** Tracks probe outcomes without changing the core DeviceRecord model. */
public final class DeviceStatusEvaluator {

    private final int consecutiveFailureThreshold;
    private final Map<UUID, DeviceMonitoringStatus> statuses = new HashMap<>();

    public DeviceStatusEvaluator(int consecutiveFailureThreshold) {
        if (consecutiveFailureThreshold < 1) {
            throw new IllegalArgumentException("consecutiveFailureThreshold must be at least 1");
        }
        this.consecutiveFailureThreshold = consecutiveFailureThreshold;
    }

    public synchronized DeviceMonitoringStatus getStatus(UUID deviceId) {
        Objects.requireNonNull(deviceId, "deviceId");
        return statuses.getOrDefault(deviceId,
                new DeviceMonitoringStatus(DeviceStatus.UNKNOWN, 0));
    }

    public synchronized DeviceMonitoringStatus recordSuccess(UUID deviceId) {
        Objects.requireNonNull(deviceId, "deviceId");
        DeviceMonitoringStatus status = new DeviceMonitoringStatus(DeviceStatus.ONLINE, 0);
        statuses.put(deviceId, status);
        return status;
    }

    public synchronized DeviceMonitoringStatus recordFailure(UUID deviceId) {
        Objects.requireNonNull(deviceId, "deviceId");
        int consecutiveFailures = getStatus(deviceId).consecutiveFailures() + 1;
        DeviceStatus status = consecutiveFailures >= consecutiveFailureThreshold
                ? DeviceStatus.OFFLINE
                : DeviceStatus.SUSPECTED_OFFLINE;
        DeviceMonitoringStatus updated = new DeviceMonitoringStatus(status, consecutiveFailures);
        statuses.put(deviceId, updated);
        return updated;
    }
}
