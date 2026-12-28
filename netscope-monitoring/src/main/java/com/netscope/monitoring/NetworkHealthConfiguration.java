package com.netscope.monitoring;

import java.time.Duration;
import java.util.List;
import java.util.Objects;

public record NetworkHealthConfiguration(
        Duration gatewayProbeTimeout,
        Duration internetProbeTimeout,
        int latencySamples,
        List<String> externalTargets,
        Duration dnsTimeout,
        List<String> dnsTestHostnames,
        int dnsQueriesPerHostname,
        int packetLossProbeCount,
        Duration packetLossProbeTimeout,
        NetworkQualityThresholds qualityThresholds
) {

    private static final int MAX_TIMEOUT_MILLIS = 10_000;
    private static final int MAX_LATENCY_SAMPLES = 5;
    private static final int MAX_EXTERNAL_TARGETS = 8;
    private static final int MAX_DNS_HOSTNAMES = 8;
    private static final int MAX_DNS_QUERIES_PER_HOST = 5;
    private static final int MAX_PACKET_LOSS_PROBES = 10;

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
        validateTimeout(dnsTimeout, "dnsTimeout");
        Objects.requireNonNull(dnsTestHostnames, "dnsTestHostnames");
        dnsTestHostnames = dnsTestHostnames.stream()
                .map(hostname -> Objects.requireNonNull(hostname, "DNS hostname").trim())
                .toList();
        if (dnsTestHostnames.size() < 2 || dnsTestHostnames.size() > MAX_DNS_HOSTNAMES
                || dnsTestHostnames.stream().anyMatch(String::isBlank)
                || dnsTestHostnames.stream().distinct().count() != dnsTestHostnames.size()) {
            throw new IllegalArgumentException("dnsTestHostnames must contain 2 to "
                    + MAX_DNS_HOSTNAMES + " distinct nonblank hostnames");
        }
        if (dnsQueriesPerHostname < 1 || dnsQueriesPerHostname > MAX_DNS_QUERIES_PER_HOST) {
            throw new IllegalArgumentException("dnsQueriesPerHostname must be between 1 and "
                    + MAX_DNS_QUERIES_PER_HOST);
        }
        if (packetLossProbeCount < 1 || packetLossProbeCount > MAX_PACKET_LOSS_PROBES) {
            throw new IllegalArgumentException("packetLossProbeCount must be between 1 and "
                    + MAX_PACKET_LOSS_PROBES);
        }
        validateTimeout(packetLossProbeTimeout, "packetLossProbeTimeout");
        Objects.requireNonNull(qualityThresholds, "qualityThresholds");
    }

    /** Backward-compatible constructor retaining the Batch 1 configuration shape. */
    public NetworkHealthConfiguration(
            Duration gatewayProbeTimeout,
            Duration internetProbeTimeout,
            int latencySamples,
            List<String> externalTargets) {
        this(gatewayProbeTimeout, internetProbeTimeout, latencySamples, externalTargets,
                Duration.ofMillis(1_500), List.of("example.com", "iana.org"), 2,
                5, Duration.ofSeconds(1), NetworkQualityThresholds.defaults());
    }

    public static NetworkHealthConfiguration defaults() {
        return new NetworkHealthConfiguration(Duration.ofSeconds(1), Duration.ofSeconds(1),
                3, List.of("1.1.1.1", "8.8.8.8"), Duration.ofMillis(1_500),
                List.of("example.com", "iana.org"), 2, 5, Duration.ofSeconds(1),
                NetworkQualityThresholds.defaults());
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
        Duration dnsTimeout = Duration.ofMillis(
                Long.getLong("netscope.health.dns.timeout-ms", 1_500L));
        List<String> dnsHostnames = List.of(System.getProperty(
                        "netscope.health.dns.hostnames", "example.com,iana.org")
                .split(",")).stream().map(String::trim).toList();
        int dnsQueries = Integer.getInteger("netscope.health.dns.queries-per-hostname", 2);
        int packetLossProbes = Integer.getInteger("netscope.health.packet-loss.probes", 5);
        Duration packetLossTimeout = Duration.ofMillis(
                Long.getLong("netscope.health.packet-loss.timeout-ms", 1_000L));
        NetworkQualityThresholds qualityThresholds = new NetworkQualityThresholds(
                Double.parseDouble(System.getProperty(
                        "netscope.health.quality.latency-good-max-ms", "50")),
                Double.parseDouble(System.getProperty(
                        "netscope.health.quality.latency-elevated-max-ms", "150")),
                Double.parseDouble(System.getProperty(
                        "netscope.health.quality.packet-loss-good-max-percent", "1")),
                Double.parseDouble(System.getProperty(
                        "netscope.health.quality.packet-loss-degraded-max-percent", "5")));
        return new NetworkHealthConfiguration(
                gatewayTimeout, internetTimeout, samples, targets, dnsTimeout, dnsHostnames,
                dnsQueries, packetLossProbes, packetLossTimeout, qualityThresholds);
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
