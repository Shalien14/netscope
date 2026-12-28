package com.netscope.monitoring;

public record DeviceMonitoringStatus(
        DeviceStatus status,
        int consecutiveFailures
) {}
