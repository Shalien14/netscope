package com.netscope.monitoring;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** Identifies stale or timestamp-missing observations and leaves them out of active diagnoses. */
final class StaleEvidenceRule implements SentinelRule {
    @Override
    public List<DiagnosticFinding> evaluate(DiagnosticContext context) {
        List<DiagnosticEvidence> stale = new ArrayList<>();
        context.snapshot().ifPresent(snapshot -> {
            addIfNotFresh(context, stale, "Network health snapshot", "snapshot measurement",
                    snapshot.measuredAt());
            snapshot.gatewayLatency().ifPresent(value -> addIfNotFresh(context, stale,
                    "Gateway latency", "latency measurement", value.measuredAt()));
            snapshot.internetLatency().ifPresent(value -> addIfNotFresh(context, stale,
                    "Internet latency", "latency measurement", value.measuredAt()));
            snapshot.gatewayPacketLoss().ifPresent(value -> addIfNotFresh(context, stale,
                    "Gateway packet-loss measurement", "packet-loss measurement", value.measuredAt()));
            snapshot.internetPacketLoss().ifPresent(value -> addIfNotFresh(context, stale,
                    "Internet packet-loss measurement", "packet-loss measurement", value.measuredAt()));
            snapshot.dnsMeasurement().ifPresent(dns -> {
                addIfNotFresh(context, stale, "DNS health measurement", "DNS query measurement", dns.measuredAt());
                dns.resolutionLatency().ifPresent(value -> addIfNotFresh(context, stale,
                        "DNS resolution latency", "latency measurement", value.measuredAt()));
            });
        });
        context.assessment().ifPresent(assessment -> addIfNotFresh(context, stale,
                "Network health assessment", "combined health assessment", assessment.assessedAt()));
        for (DeviceMonitoringSnapshot device : context.deviceSnapshots().values().stream()
                .sorted(java.util.Comparator.comparing(value -> value.deviceId().toString())).toList()) {
            if (device.status().status() == DeviceStatus.UNKNOWN) continue;
            if (device.lastEvaluatedAt().isEmpty()) {
                stale.add(new DiagnosticEvidence("Device monitoring state",
                        "device=" + device.deviceId() + ", state=" + device.status().status()
                                + "; evaluation timestamp is missing, so currentness cannot be verified",
                        java.util.Optional.empty()));
            } else {
                addIfNotFresh(context, stale, "Device monitoring state",
                        "device=" + device.deviceId() + ", state=" + device.status().status(),
                        device.lastEvaluatedAt().orElseThrow());
            }
        }
        if (stale.isEmpty()) return List.of();
        return List.of(DiagnosticFindingFactory.finding(
                "SNTL-EVIDENCE-FRESHNESS", DiagnosticCategory.UNKNOWN,
                DiagnosticSeverity.INFO, DiagnosticConfidence.HIGH,
                "Some supplied evidence is stale or cannot be verified as current",
                "Sentinel excluded stale and untimestamped observations from current-failure diagnoses. "
                        + "A stale observation describes an earlier measurement window, not the present network state.",
                stale,
                "Collect fresh health measurements and run a monitoring cycle before relying on current-state diagnoses.",
                context));
    }

    private void addIfNotFresh(
            DiagnosticContext context,
            List<DiagnosticEvidence> evidence,
            String source,
            String detail,
            Instant observedAt) {
        if (context.isFresh(observedAt)) return;
        String reason;
        if (observedAt.isAfter(context.detectedAt())) {
            reason = "timestamp is in the future relative to analysis; freshness cannot be verified";
        } else {
            Duration age = Duration.between(observedAt, context.detectedAt());
            reason = "age=" + age + " exceeds maximumEvidenceAge="
                    + context.configuration().maximumEvidenceAge();
        }
        evidence.add(new DiagnosticEvidence(source, detail + "; " + reason,
                java.util.Optional.of(observedAt)));
    }
}
