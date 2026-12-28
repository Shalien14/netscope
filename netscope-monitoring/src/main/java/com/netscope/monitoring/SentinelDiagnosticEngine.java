package com.netscope.monitoring;

import java.time.Clock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Logger;

/** Deterministic rule engine over supplied health and device-monitoring evidence. */
public final class SentinelDiagnosticEngine {

    private static final Logger LOGGER = Logger.getLogger(SentinelDiagnosticEngine.class.getName());
    private final Clock clock;
    private final SentinelConfiguration configuration;
    private final List<SentinelRule> rules;

    public SentinelDiagnosticEngine() {
        this(Clock.systemUTC(), SentinelConfiguration.defaults());
    }

    public SentinelDiagnosticEngine(SentinelConfiguration configuration) {
        this(Clock.systemUTC(), configuration);
    }

    public SentinelDiagnosticEngine(Clock clock, SentinelConfiguration configuration) {
        this(clock, configuration, List.of(
                new GatewayUnavailableRule(),
                new UpstreamConnectivityRule(),
                new DnsResolutionFailureRule(),
                new NetworkQualityDegradationRule(),
                new DeviceOfflineRule(),
                new MultipleDevicesOfflineRule(),
                new ConflictingEvidenceRule(),
                new StaleEvidenceRule(),
                new HealthAssessmentRule()));
    }

    SentinelDiagnosticEngine(Clock clock, List<SentinelRule> rules) {
        this(clock, SentinelConfiguration.defaults(), rules);
    }

    SentinelDiagnosticEngine(Clock clock, SentinelConfiguration configuration,
                             List<SentinelRule> rules) {
        this.clock = Objects.requireNonNull(clock, "clock");
        this.configuration = Objects.requireNonNull(configuration, "configuration");
        this.rules = List.copyOf(Objects.requireNonNull(rules, "rules"));
        if (this.rules.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException("rules must not contain null");
        }
    }

    public DiagnosticReport analyze(
            NetworkHealthSnapshot snapshot,
            Map<UUID, DeviceMonitoringStatus> deviceStatuses) {
        return analyze(snapshot, fromLegacyStatuses(deviceStatuses));
    }

    public DiagnosticReport analyze(
            NetworkHealthSnapshot snapshot,
            List<DeviceMonitoringSnapshot> deviceSnapshots) {
        Objects.requireNonNull(snapshot, "snapshot");
        return analyze(context(Optional.of(snapshot), Optional.empty(), deviceSnapshots));
    }

    public DiagnosticReport analyze(
            NetworkHealthAssessment assessment,
            Map<UUID, DeviceMonitoringStatus> deviceStatuses) {
        return analyze(assessment, fromLegacyStatuses(deviceStatuses));
    }

    public DiagnosticReport analyze(
            NetworkHealthAssessment assessment,
            List<DeviceMonitoringSnapshot> deviceSnapshots) {
        Objects.requireNonNull(assessment, "assessment");
        return analyze(context(Optional.empty(), Optional.of(assessment), deviceSnapshots));
    }

    public DiagnosticReport analyzeDevices(Map<UUID, DeviceMonitoringStatus> deviceStatuses) {
        return analyzeDevices(fromLegacyStatuses(deviceStatuses));
    }

    public DiagnosticReport analyzeDevices(List<DeviceMonitoringSnapshot> deviceSnapshots) {
        return analyze(context(Optional.empty(), Optional.empty(), deviceSnapshots));
    }

    private DiagnosticContext context(Optional<NetworkHealthSnapshot> snapshot,
                                      Optional<NetworkHealthAssessment> assessment,
                                      List<DeviceMonitoringSnapshot> deviceSnapshots) {
        Objects.requireNonNull(deviceSnapshots, "deviceSnapshots");
        Map<UUID, DeviceMonitoringSnapshot> keyed = new HashMap<>();
        for (DeviceMonitoringSnapshot device : deviceSnapshots) {
            Objects.requireNonNull(device, "deviceSnapshot");
            if (keyed.putIfAbsent(device.deviceId(), device) != null) {
                throw new IllegalArgumentException("device snapshot ids must be unique");
            }
        }
        return new DiagnosticContext(snapshot, assessment, keyed, clock.instant(), configuration);
    }

    private List<DeviceMonitoringSnapshot> fromLegacyStatuses(
            Map<UUID, DeviceMonitoringStatus> deviceStatuses) {
        Objects.requireNonNull(deviceStatuses, "deviceStatuses");
        return deviceStatuses.entrySet().stream().map(entry -> new DeviceMonitoringSnapshot(
                Objects.requireNonNull(entry.getKey(), "deviceId"), Optional.empty(), Set.of(),
                Objects.requireNonNull(entry.getValue(), "deviceStatus"), Optional.empty(), Optional.empty()))
                .toList();
    }

    private DiagnosticReport analyze(DiagnosticContext context) {
        List<DiagnosticFinding> findings = new ArrayList<>();
        for (SentinelRule rule : rules) findings.addAll(rule.evaluate(context));
        findings.sort(Comparator
                .comparingInt((DiagnosticFinding finding) -> severityRank(finding.severity()))
                .thenComparingInt(finding -> confidenceRank(finding.confidence()))
                .thenComparingInt(finding -> categoryRank(finding.category()))
                .thenComparing(Comparator.comparingInt(
                        (DiagnosticFinding finding) -> finding.supportingEvidence().size()).reversed())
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
        if (context.snapshot().isPresent() && context.hasFreshSnapshot()) {
            NetworkHealthSnapshot snapshot = context.snapshot().orElseThrow();
            if (snapshot.gatewayStatus() != HealthStatus.UNKNOWN
                    || snapshot.internetStatus() != HealthStatus.UNKNOWN
                    || snapshot.dnsStatus() != HealthStatus.UNKNOWN
                    || snapshot.networkQuality().quality() != NetworkQuality.UNKNOWN
                    || snapshot.gatewayLatency().isPresent()
                    || snapshot.internetLatency().isPresent()
                    || snapshot.dnsLatency().isPresent()
                    || snapshot.gatewayPacketLoss().isPresent()
                    || snapshot.internetPacketLoss().isPresent()) {
                return true;
            }
        }
        if (context.assessment().isPresent() && context.hasFreshAssessment()) {
            if (context.assessment().orElseThrow().status() != HealthStatus.UNKNOWN) return true;
        }
        return context.currentDeviceSnapshots().stream()
                .anyMatch(value -> value.status().status() != DeviceStatus.UNKNOWN);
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

    private int confidenceRank(DiagnosticConfidence confidence) {
        return switch (confidence) {
            case HIGH -> 0;
            case MEDIUM -> 1;
            case LOW -> 2;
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
