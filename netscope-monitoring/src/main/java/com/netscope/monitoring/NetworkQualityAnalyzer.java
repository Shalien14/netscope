package com.netscope.monitoring;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Classifies measured latency and loss with explicit thresholds and no combined score. */
public final class NetworkQualityAnalyzer {

    private static final Logger LOGGER =
            Logger.getLogger(NetworkQualityAnalyzer.class.getName());

    private final NetworkQualityThresholds thresholds;

    public NetworkQualityAnalyzer(NetworkQualityThresholds thresholds) {
        this.thresholds = Objects.requireNonNull(thresholds, "thresholds");
    }

    public NetworkQualityAssessment analyze(
            Optional<LatencyMeasurement> gatewayLatency,
            Optional<LatencyMeasurement> internetLatency,
            Optional<PacketLossMeasurement> gatewayPacketLoss,
            Optional<PacketLossMeasurement> internetPacketLoss) {
        Objects.requireNonNull(gatewayLatency, "gatewayLatency");
        Objects.requireNonNull(internetLatency, "internetLatency");
        Objects.requireNonNull(gatewayPacketLoss, "gatewayPacketLoss");
        Objects.requireNonNull(internetPacketLoss, "internetPacketLoss");

        List<NetworkQuality> results = new ArrayList<>();
        List<String> findings = new ArrayList<>();
        inspectLatency("gateway", gatewayLatency, results, findings);
        inspectLatency("internet", internetLatency, results, findings);
        inspectLoss("gateway", gatewayPacketLoss, results, findings);
        inspectLoss("internet", internetPacketLoss, results, findings);

        NetworkQuality quality;
        if (results.isEmpty()) {
            quality = NetworkQuality.UNKNOWN;
            findings.add("insufficient successful measurements");
        } else if (results.contains(NetworkQuality.POOR)) {
            quality = NetworkQuality.POOR;
        } else if (results.contains(NetworkQuality.ELEVATED)) {
            quality = NetworkQuality.ELEVATED;
        } else {
            quality = NetworkQuality.GOOD;
        }

        NetworkQualityAssessment assessment = new NetworkQualityAssessment(quality, findings);
        LOGGER.log(Level.INFO, "Network quality: {0}; findings={1}",
                new Object[]{assessment.quality(), assessment.findings()});
        return assessment;
    }

    private void inspectLatency(String name, Optional<LatencyMeasurement> optional,
                                List<NetworkQuality> results, List<String> findings) {
        if (optional.isEmpty() || optional.orElseThrow().sampleCount() < 2) {
            return;
        }
        double average = optional.orElseThrow().averageMillis();
        NetworkQuality quality = average < thresholds.goodLatencyMaximumMillis()
                ? NetworkQuality.GOOD
                : average <= thresholds.elevatedLatencyMaximumMillis()
                ? NetworkQuality.ELEVATED : NetworkQuality.POOR;
        results.add(quality);
        findings.add(name + " average latency " + average + " ms: " + quality);
    }

    private void inspectLoss(String name, Optional<PacketLossMeasurement> optional,
                             List<NetworkQuality> results, List<String> findings) {
        if (optional.isEmpty() || optional.orElseThrow().totalProbes() < 2) {
            return;
        }
        double loss = optional.orElseThrow().lossPercentage();
        NetworkQuality quality = loss < thresholds.goodPacketLossMaximumPercent()
                ? NetworkQuality.GOOD
                : loss <= thresholds.degradedPacketLossMaximumPercent()
                ? NetworkQuality.ELEVATED : NetworkQuality.POOR;
        results.add(quality);
        findings.add(name + " packet loss " + loss + "%: " + quality);
    }
}
