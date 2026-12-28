package com.netscope.monitoring;

import java.util.ArrayList;
import java.util.List;

final class NetworkQualityDegradationRule implements SentinelRule {
    @Override
    public List<DiagnosticFinding> evaluate(DiagnosticContext context) {
        if (!context.hasFreshSnapshot()) return List.of();
        NetworkHealthSnapshot snapshot = context.snapshot().orElseThrow();
        NetworkQuality quality = snapshot.networkQuality().quality();
        if (quality != NetworkQuality.ELEVATED && quality != NetworkQuality.POOR) return List.of();

        List<DiagnosticEvidence> evidence = new ArrayList<>();
        addLatencyEvidence(evidence, context, snapshot, snapshot.gatewayLatency(), "gateway", "Gateway latency");
        addLatencyEvidence(evidence, context, snapshot, snapshot.internetLatency(), "internet", "Internet latency");
        addLossEvidence(evidence, context, snapshot, snapshot.gatewayPacketLoss(), "gateway", "Gateway reachability");
        addLossEvidence(evidence, context, snapshot, snapshot.internetPacketLoss(), "internet", "Internet reachability");
        if (evidence.isEmpty()) return List.of();

        DiagnosticConfidence confidence = evidence.size() > 1
                ? DiagnosticConfidence.HIGH : DiagnosticConfidence.MEDIUM;
        String explanation = quality == NetworkQuality.POOR
                ? "The quality analyzer classified available latency or packet-loss measurements as poor."
                : "The quality analyzer classified available latency or packet-loss measurements as elevated.";
        return List.of(DiagnosticFindingFactory.finding(
                "SNTL-NETWORK-QUALITY-DEGRADED", DiagnosticCategory.NETWORK_QUALITY,
                DiagnosticSeverity.WARNING, confidence,
                quality == NetworkQuality.POOR ? "Poor network quality detected" : "Elevated network quality indicators",
                explanation, evidence,
                "Repeat the measurements and compare the affected path before changing network configuration.",
                context));
    }

    private void addLatencyEvidence(
            List<DiagnosticEvidence> evidence,
            DiagnosticContext context,
            NetworkHealthSnapshot snapshot,
            java.util.Optional<LatencyMeasurement> optional,
            String findingPrefix,
            String source) {
        if (!supportsDegradation(snapshot, findingPrefix, "latency")) return;
        optional.filter(value -> value.sampleCount() >= 2 && context.isFresh(value.measuredAt())).ifPresent(value -> evidence.add(
                DiagnosticFindingFactory.evidenceAt(value.measuredAt(), source,
                        String.format("min=%.2f ms, avg=%.2f ms, max=%.2f ms, samples=%d",
                                value.minimumMillis(), value.averageMillis(),
                                value.maximumMillis(), value.sampleCount()))));
    }

    private void addLossEvidence(
            List<DiagnosticEvidence> evidence,
            DiagnosticContext context,
            NetworkHealthSnapshot snapshot,
            java.util.Optional<PacketLossMeasurement> optional,
            String findingPrefix,
            String source) {
        if (!supportsDegradation(snapshot, findingPrefix, "packet loss")) return;
        optional.filter(value -> value.totalProbes() >= 2 && context.isFresh(value.measuredAt())).ifPresent(value -> evidence.add(
                DiagnosticFindingFactory.evidenceAt(value.measuredAt(), source,
                        String.format("packet loss=%.2f%% (%d/%d failed)", value.lossPercentage(),
                                value.failedProbes(), value.totalProbes()))));
    }

    private boolean supportsDegradation(
            NetworkHealthSnapshot snapshot, String target, String measure) {
        String prefix = target + " ";
        return snapshot.networkQuality().findings().stream()
                .anyMatch(finding -> finding.startsWith(prefix)
                        && finding.contains(measure)
                        && (finding.endsWith(": ELEVATED") || finding.endsWith(": POOR")));
    }
}
