package com.netscope.monitoring;

import java.time.Duration;
import java.util.List;
import java.util.Objects;

public record NetworkHealthConfiguration(
        Duration gatewayProbeTimeout,
        Duration internetProbeTimeout,
        int latencySamples,
        List<String> externalTargets
) {

    private static final int MAX_TIMEOUT_MILLIS = 10_000;
    private static final int MAX_LATENCY_SAMPLES = 5;
    private static final int MAX_EXTERNAL_TARGETS = 8;

    public NetworkHealthConfiguration {
        validateTimeout(gatewayProbeTimeout, "gatewayProbeTimeout");
        validateTimeout(internetProbeTimeout, "internetProbeTimeout");
        if (latencySamples < 1 || latencySamples > MAX_LATENCY_SAMPLES) {
            throw new IllegalArgumentException(
                    "latencySamples must be between 1 and " + MAX_LATENCY_SAMPLES);
        }
        Objects.requireNonNull(externalTargets, "externalTargets");
        externalTargets = externalTargets.stream()
                .map(target -> Objects.requireNonNull(target, "external target").trim())
                .toList();
        if (externalTargets.size() < 2 || externalTargets.size() > MAX_EXTERNAL_TARGETS
                || externalTargets.stream().anyMatch(String::isBlank)
                || externalTargets.stream().distinct().count() != externalTargets.size()) {
            throw new IllegalArgumentException("externalTargets must contain 2 to "
                    + MAX_EXTERNAL_TARGETS + " distinct nonblank targets");
        }
    }

    public static NetworkHealthConfiguration defaults() {
        return new NetworkHealthConfiguration(Duration.ofSeconds(1), Duration.ofSeconds(1),
                3, List.of("1.1.1.1", "8.8.8.8"));
    }

    public static NetworkHealthConfiguration fromSystemProperties() {
        Duration gatewayTimeout = Duration.ofMillis(
                Long.getLong("netscope.health.gateway.timeout-ms", 1_000L));
        Duration internetTimeout = Duration.ofMillis(
                Long.getLong("netscope.health.internet.timeout-ms", 1_000L));
        int samples = Integer.getInteger("netscope.health.latency-samples", 3);
        List<String> targets = List.of(System.getProperty(
                        "netscope.health.internet.targets", "1.1.1.1,8.8.8.8")
                .split(",")).stream().map(String::trim).toList();
        return new NetworkHealthConfiguration(
                gatewayTimeout, internetTimeout, samples, targets);
    }

    private static void validateTimeout(Duration timeout, String name) {
        Objects.requireNonNull(timeout, name);
        if (timeout.isZero() || timeout.isNegative()
                || timeout.toMillis() < 1 || timeout.toMillis() > MAX_TIMEOUT_MILLIS) {
            throw new IllegalArgumentException(name + " must be between 1 and "
                    + MAX_TIMEOUT_MILLIS + " milliseconds");
        }
    }
}
