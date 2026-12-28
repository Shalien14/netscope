package com.netscope.monitoring;

import java.time.Duration;
import java.util.Objects;

public record MonitoringConfiguration(
        Duration interval,
        int consecutiveFailureThreshold
) {

    public MonitoringConfiguration {
        Objects.requireNonNull(interval, "interval");
        if (interval.isZero() || interval.isNegative()) {
            throw new IllegalArgumentException("interval must be positive");
        }
        if (consecutiveFailureThreshold < 1) {
            throw new IllegalArgumentException("consecutiveFailureThreshold must be at least 1");
        }
    }

    public static MonitoringConfiguration defaults() {
        return new MonitoringConfiguration(Duration.ofSeconds(30), 3);
    }

    public static MonitoringConfiguration fromSystemProperties() {
        long intervalSeconds = Long.getLong("netscope.monitoring.interval-seconds", 30L);
        int failureThreshold = Integer.getInteger(
                "netscope.monitoring.consecutive-failure-threshold", 3);
        return new MonitoringConfiguration(
                Duration.ofSeconds(intervalSeconds), failureThreshold);
    }
}
