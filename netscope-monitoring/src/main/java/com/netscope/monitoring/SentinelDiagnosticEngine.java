package com.netscope.monitoring;

import java.time.Clock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.logging.Logger;

/** Deterministic rule engine over supplied health and device-monitoring evidence. */
public final class SentinelDiagnosticEngine {

    private static final Logger LOGGER = Logger.getLogger(SentinelDiagnosticEngine.class.getName());
    private final Clock clock;
    private final List<SentinelRule> rules;

    public SentinelDiagnosticEngine() {
        this(Clock.systemUTC(), List.of(
                new GatewayUnavailableRule(),
                new UpstreamConnectivityRule(),
                new DnsResolutionFailureRule(),
                new NetworkQualityDegradationRule(),
                new DeviceOfflineRule(),
                new MultipleDevicesOfflineRule(),
                new HealthAssessmentRule()));
    }

    SentinelDiagnosticEngine(Clock clock, List<SentinelRule> rules) {
        this.clock = Objects.requireNonNull(clock, "clock");
        this.rules = List.copyOf(Objects.requireNonNull(rules, "rules"));
        if (this.rules.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException("rules must not contain null");
        }
    }

    public DiagnosticReport analyze(
            NetworkHealthSnapshot snapshot,
            Map<UUID, DeviceMonitoringStatus> deviceStatuses) {
        Objects.requireNonNull(snapshot, "snapshot");
        return analyze(new DiagnosticContext(java.util.Optional.of(snapshot), java.util.Optional.empty(),
                deviceStatuses, clock.instant()));
    }

    public DiagnosticReport analyze(
            NetworkHealthAssessment assessment,
            Map<UUID, DeviceMonitoringStatus> deviceStatuses) {
        Objects.requireNonNull(assessment, "assessment");
        return analyze(new DiagnosticContext(java.util.Optional.empty(), java.util.Optional.of(assessment),
                deviceStatuses, clock.instant()));
    }

    public DiagnosticReport analyzeDevices(Map<UUID, DeviceMonitoringStatus> deviceStatuses) {
        return analyze(new DiagnosticContext(java.util.Optional.empty(), java.util.Optional.empty(),
                deviceStatuses, clock.instant()));
    }

    private DiagnosticReport analyze(DiagnosticContext context) {
        List<DiagnosticFinding> findings = new ArrayList<>();
        for (SentinelRule rule : rules) findings.addAll(rule.evaluate(context));
        findings.sort(Comparator
                .comparingInt((DiagnosticFinding finding) -> severityRank(finding.severity()))
                .thenComparingInt(finding -> categoryRank(finding.category()))
                .thenComparing(DiagnosticFinding::id));

        if (findings.isEmpty() && !hasMeaningfulEvidence(context)) {
            findings.add(DiagnosticFindingFactory.finding(
                    "SNTL-INSUFFICIENT-EVIDENCE", DiagnosticCategory.UNKNOWN,
                    DiagnosticSeverity.INFO, DiagnosticConfidence.LOW,
                    "Insufficient diagnostic evidence",
                    "No non-unknown health or device-monitoring evidence was supplied; Sentinel made no fault diagnosis.",
                    List.of(DiagnosticFindingFactory.evidence(context, "Sentinel input",
                            "No actionable health or offline-device evidence was available")),
                    "Run the health probes and provide current device-monitoring states.", context));
        }
        String summary = summarize(findings);
        DiagnosticReport report = new DiagnosticReport(summary, findings, context.detectedAt());
        LOGGER.info(() -> "Sentinel analysis completed: findings=" + report.findings().size()
                + ", summary=" + report.summary());
        return report;
    }

    private boolean hasMeaningfulEvidence(DiagnosticContext context) {
        if (context.snapshot().isPresent()) {
            NetworkHealthSnapshot snapshot = context.snapshot().orElseThrow();
            return snapshot.gatewayStatus() != HealthStatus.UNKNOWN
                    || snapshot.internetStatus() != HealthStatus.UNKNOWN
                    || snapshot.dnsStatus() != HealthStatus.UNKNOWN
                    || snapshot.networkQuality().quality() != NetworkQuality.UNKNOWN
                    || snapshot.gatewayLatency().isPresent()
                    || snapshot.internetLatency().isPresent()
                    || snapshot.dnsLatency().isPresent()
                    || snapshot.gatewayPacketLoss().isPresent()
                    || snapshot.internetPacketLoss().isPresent();
        }
        if (context.assessment().isPresent()) {
            return context.assessment().orElseThrow().status() != HealthStatus.UNKNOWN;
        }
        return context.deviceStatuses().values().stream()
                .anyMatch(value -> value.status() != DeviceStatus.UNKNOWN);
    }

    private String summarize(List<DiagnosticFinding> findings) {
        if (findings.isEmpty()) return "No supported diagnostic issue was detected from the supplied evidence.";
        if (findings.size() == 1 && findings.getFirst().id().equals("SNTL-INSUFFICIENT-EVIDENCE")) {
            return "Sentinel has insufficient evidence for a diagnosis.";
        }
        return findings.size() + " diagnostic finding(s) detected; highest severity is "
                + findings.getFirst().severity() + ".";
    }

    private int severityRank(DiagnosticSeverity severity) {
        return switch (severity) {
            case CRITICAL -> 0;
            case WARNING -> 1;
            case INFO -> 2;
        };
    }

    private int categoryRank(DiagnosticCategory category) {
        return switch (category) {
            case LOCAL_GATEWAY -> 0;
            case INTERNET_CONNECTIVITY -> 1;
            case LAN_CONNECTIVITY -> 2;
            case DEVICE_CONNECTIVITY -> 3;
            case DNS -> 4;
            case NETWORK_QUALITY -> 5;
            case UNKNOWN -> 6;
        };
    }
}
