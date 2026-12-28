package com.netscope.monitoring;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.logging.Logger;

/** Combines component status and quality evidence without inventing a numeric score. */
public final class NetworkHealthAssessor {

    private static final Logger LOGGER = Logger.getLogger(NetworkHealthAssessor.class.getName());

    public NetworkHealthAssessment assess(NetworkHealthSnapshot snapshot) {
        Objects.requireNonNull(snapshot, "snapshot");
        List<String> conditions = new ArrayList<>();
        List<String> evidence = new ArrayList<>();
        evidence.add("Gateway status: " + snapshot.gatewayStatus());
        evidence.add("Internet status: " + snapshot.internetStatus());
        evidence.add("DNS status: " + snapshot.dnsStatus());
        evidence.add("Network quality: " + snapshot.networkQuality().quality());
        snapshot.gatewayLatency().ifPresent(value -> evidence.add("Gateway latency: " + value));
        snapshot.internetLatency().ifPresent(value -> evidence.add("Internet latency: " + value));
        snapshot.gatewayPacketLoss().ifPresent(value -> evidence.add("Gateway packet loss: " + value));
        snapshot.internetPacketLoss().ifPresent(value -> evidence.add("Internet packet loss: " + value));
        snapshot.dnsMeasurement().ifPresent(value -> evidence.add("DNS queries: "
                + value.successfulQueries() + " successful, " + value.failedQueries() + " failed"));
        HealthStatus status;
        if (snapshot.gatewayStatus() == HealthStatus.UNAVAILABLE) {
            status = HealthStatus.UNAVAILABLE;
            conditions.add("Local gateway connectivity is unavailable.");
        } else if (snapshot.internetStatus() == HealthStatus.UNAVAILABLE
                && snapshot.gatewayStatus() == HealthStatus.HEALTHY) {
            status = HealthStatus.UNAVAILABLE;
            conditions.add("External connectivity is unavailable while the gateway is reachable.");
        } else if (snapshot.gatewayStatus() == HealthStatus.UNAVAILABLE
                || snapshot.internetStatus() == HealthStatus.UNAVAILABLE) {
            status = HealthStatus.UNKNOWN;
            conditions.add("Connectivity failure lacks enough independent evidence to classify the whole network.");
        } else if (hasImpairmentEvidence(snapshot)) {
            status = HealthStatus.DEGRADED;
            if (snapshot.gatewayStatus() == HealthStatus.DEGRADED) {
                conditions.add("Gateway reachability is inconsistent across probe samples.");
            }
            if (snapshot.internetStatus() == HealthStatus.DEGRADED) {
                conditions.add("External reachability is inconsistent across probe samples.");
            }
            if (snapshot.dnsStatus() == HealthStatus.DEGRADED) {
                conditions.add("DNS queries had partial failures.");
            }
            if (snapshot.dnsStatus() == HealthStatus.UNAVAILABLE) {
                conditions.add("DNS resolution is unavailable; gateway and internet connectivity remain assessed independently.");
            }
            if (snapshot.networkQuality().quality() == NetworkQuality.ELEVATED
                    || snapshot.networkQuality().quality() == NetworkQuality.POOR) {
                conditions.add("Network quality measurements show degradation.");
                conditions.addAll(snapshot.networkQuality().findings());
            }
        } else if (hasInsufficientCoreEvidence(snapshot)) {
            status = HealthStatus.UNKNOWN;
            conditions.add("Required gateway, internet, DNS, or quality measurements are incomplete.");
        } else {
            status = HealthStatus.HEALTHY;
            conditions.add("Gateway, internet, and DNS checks are healthy with no detected quality degradation.");
        }

        String summary = summarize(status, snapshot);
        NetworkHealthAssessment assessment = new NetworkHealthAssessment(
                status, summary, conditions, evidence, snapshot.measuredAt());
        LOGGER.info(() -> "Combined network health assessment: " + status
                + "; " + summary + "; conditions=" + conditions.size());
        return assessment;
    }

    private boolean hasInsufficientCoreEvidence(NetworkHealthSnapshot snapshot) {
        return snapshot.gatewayStatus() == HealthStatus.UNKNOWN
                || snapshot.internetStatus() == HealthStatus.UNKNOWN
                || snapshot.dnsStatus() == HealthStatus.UNKNOWN
                || snapshot.networkQuality().quality() == NetworkQuality.UNKNOWN;
    }

    private boolean hasImpairmentEvidence(NetworkHealthSnapshot snapshot) {
        boolean internetPathAvailable = snapshot.gatewayStatus() == HealthStatus.HEALTHY
                && snapshot.internetStatus() == HealthStatus.HEALTHY;
        return snapshot.gatewayStatus() == HealthStatus.DEGRADED
                || snapshot.internetStatus() == HealthStatus.DEGRADED
                || (internetPathAvailable && (snapshot.dnsStatus() == HealthStatus.DEGRADED
                    || snapshot.dnsStatus() == HealthStatus.UNAVAILABLE
                    || snapshot.networkQuality().quality() == NetworkQuality.ELEVATED
                    || snapshot.networkQuality().quality() == NetworkQuality.POOR));
    }

    private String summarize(HealthStatus status, NetworkHealthSnapshot snapshot) {
        return switch (status) {
            case HEALTHY -> "Gateway, internet, and DNS are healthy.";
            case DEGRADED -> "Connectivity is available, with one or more health impairments.";
            case UNAVAILABLE -> snapshot.gatewayStatus() == HealthStatus.UNAVAILABLE
                    ? "The local gateway is unavailable."
                    : "The gateway is reachable, but external connectivity is unavailable.";
            case UNKNOWN -> "There is not enough complete evidence for a reliable overall classification.";
        };
    }
}
