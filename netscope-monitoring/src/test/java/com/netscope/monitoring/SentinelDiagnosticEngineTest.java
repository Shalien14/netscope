package com.netscope.monitoring;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SentinelDiagnosticEngineTest {

    private static final Instant AT = Instant.parse("2026-01-01T12:00:00Z");
    private final SentinelDiagnosticEngine engine = new SentinelDiagnosticEngine(
            Clock.fixed(AT, ZoneOffset.UTC), List.of(
                    new GatewayUnavailableRule(), new UpstreamConnectivityRule(),
                    new DnsResolutionFailureRule(), new NetworkQualityDegradationRule(),
                    new DeviceOfflineRule(), new MultipleDevicesOfflineRule(),
                    new HealthAssessmentRule()));

    @Test
    void gatewayUnavailableProducesLocalGatewayDiagnosisWithoutClaimingHardwareFault() {
        DiagnosticFinding finding = engine.analyze(snapshot(
                HealthStatus.UNAVAILABLE, HealthStatus.HEALTHY, HealthStatus.HEALTHY,
                NetworkQuality.GOOD, Optional.empty(), Optional.empty()), Map.of())
                .findings().getFirst();

        assertEquals(DiagnosticCategory.LOCAL_GATEWAY, finding.category());
        assertEquals(DiagnosticSeverity.CRITICAL, finding.severity());
        assertEquals(DiagnosticConfidence.HIGH, finding.confidence());
        assertTrue(finding.explanation().contains("does not establish that router hardware is faulty"));
        assertEquals(AT, finding.detectedAt());
    }

    @Test
    void healthyGatewayAndUnavailableExternalTargetsAreCautiouslyReportedUpstream() {
        DiagnosticFinding finding = byId(engine.analyze(snapshot(
                HealthStatus.HEALTHY, HealthStatus.UNAVAILABLE, HealthStatus.HEALTHY,
                NetworkQuality.UNKNOWN, Optional.empty(), Optional.empty()), Map.of()),
                "SNTL-POSSIBLE-UPSTREAM-ISSUE");

        assertEquals(DiagnosticSeverity.WARNING, finding.severity());
        assertEquals(DiagnosticConfidence.MEDIUM, finding.confidence());
        assertTrue(finding.explanation().contains("do not prove"));
    }

    @Test
    void dnsFailureWithHealthyExternalTargetsIsReportedAsIsolatedDns() {
        DiagnosticFinding finding = byId(engine.analyze(snapshot(
                HealthStatus.HEALTHY, HealthStatus.HEALTHY, HealthStatus.UNAVAILABLE,
                NetworkQuality.GOOD, Optional.empty(), Optional.empty()), Map.of()),
                "SNTL-DNS-RESOLUTION-UNAVAILABLE");

        assertEquals(DiagnosticCategory.DNS, finding.category());
        assertEquals(DiagnosticConfidence.HIGH, finding.confidence());
        assertTrue(finding.explanation().contains("appears isolated to DNS"));
    }

    @Test
    void poorQualityWithoutSupportingMeasurementsDoesNotCreateQualityFinding() {
        DiagnosticReport report = engine.analyze(snapshot(
                HealthStatus.HEALTHY, HealthStatus.HEALTHY, HealthStatus.HEALTHY,
                NetworkQuality.POOR, Optional.empty(), Optional.empty()), Map.of());

        assertFalse(report.findings().stream()
                .anyMatch(finding -> finding.category() == DiagnosticCategory.NETWORK_QUALITY));
        assertEquals("No supported diagnostic issue was detected from the supplied evidence.",
                report.summary());
    }

    @Test
    void elevatedQualityUsesOnlyAvailableDegradedMeasurements() {
        LatencyMeasurement gatewayLatency = new LatencyMeasurement(
                "gateway", 10, 75, 110, 3, AT);
        NetworkHealthSnapshot snapshot = snapshot(HealthStatus.HEALTHY,
                HealthStatus.HEALTHY, HealthStatus.HEALTHY, NetworkQuality.ELEVATED,
                Optional.of(gatewayLatency), Optional.empty());

        DiagnosticFinding finding = byId(engine.analyze(snapshot, Map.of()),
                "SNTL-NETWORK-QUALITY-DEGRADED");

        assertEquals(DiagnosticConfidence.MEDIUM, finding.confidence());
        assertEquals(1, finding.supportingEvidence().size());
        assertTrue(finding.supportingEvidence().getFirst().observation().contains("avg=75.00 ms"));
    }

    @Test
    void oneOfflineDeviceProducesOnlyIndividualDeviceFinding() {
        UUID id = UUID.fromString("00000000-0000-0000-0000-000000000001");

        DiagnosticReport report = engine.analyzeDevices(Map.of(
                id, new DeviceMonitoringStatus(DeviceStatus.OFFLINE, 3)));

        assertEquals(1, report.findings().size());
        assertEquals(DiagnosticCategory.DEVICE_CONNECTIVITY, report.findings().getFirst().category());
        assertEquals(DiagnosticConfidence.HIGH, report.findings().getFirst().confidence());
        assertFalse(report.findings().stream()
                .anyMatch(finding -> finding.category() == DiagnosticCategory.LAN_CONNECTIVITY));
    }

    @Test
    void multipleOfflineDevicesProduceIndividualAndPossibleLanFinding() {
        UUID first = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID second = UUID.fromString("00000000-0000-0000-0000-000000000002");

        DiagnosticReport report = engine.analyzeDevices(Map.of(
                second, new DeviceMonitoringStatus(DeviceStatus.OFFLINE, 3),
                first, new DeviceMonitoringStatus(DeviceStatus.OFFLINE, 4)));

        assertEquals(3, report.findings().size());
        DiagnosticFinding lan = byId(report, "SNTL-MULTIPLE-DEVICES-OFFLINE");
        assertEquals(DiagnosticCategory.LAN_CONNECTIVITY, lan.category());
        assertEquals(DiagnosticConfidence.MEDIUM, lan.confidence());
        assertTrue(lan.explanation().contains("may indicate"));
    }

    @Test
    void unknownOrSuspectedOfflineStatesDoNotTriggerDeviceOutageRules() {
        DiagnosticReport report = engine.analyzeDevices(Map.of(
                UUID.randomUUID(), new DeviceMonitoringStatus(DeviceStatus.UNKNOWN, 0),
                UUID.randomUUID(), new DeviceMonitoringStatus(DeviceStatus.SUSPECTED_OFFLINE, 2)));

        assertTrue(report.findings().isEmpty());
        assertTrue(report.summary().contains("No supported diagnostic issue"));
    }

    @Test
    void noInputEvidenceReturnsInformationalInsufficientReport() {
        DiagnosticReport report = engine.analyzeDevices(Map.of());

        assertEquals(1, report.findings().size());
        assertEquals(DiagnosticConfidence.LOW, report.findings().getFirst().confidence());
        assertTrue(report.summary().contains("insufficient evidence"));
    }

    @Test
    void multipleRulesCanReportAtOnceAndSortBySeverityThenRelevance() {
        UUID first = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID second = UUID.fromString("00000000-0000-0000-0000-000000000002");
        PacketLossMeasurement loss = new PacketLossMeasurement("internet targets", 4, 0, 4, 100, AT);
        NetworkHealthSnapshot snapshot = new NetworkHealthSnapshot(
                HealthStatus.UNAVAILABLE, HealthStatus.UNAVAILABLE, Optional.of(dns(HealthStatus.UNAVAILABLE)),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.of(loss),
                new NetworkQualityAssessment(NetworkQuality.POOR,
                        List.of("internet packet loss 100.0%: POOR")), AT);

        DiagnosticReport report = engine.analyze(snapshot, Map.of(
                first, new DeviceMonitoringStatus(DeviceStatus.OFFLINE, 3),
                second, new DeviceMonitoringStatus(DeviceStatus.OFFLINE, 3)));

        assertTrue(report.findings().size() >= 5);
        assertEquals(DiagnosticSeverity.CRITICAL, report.findings().getFirst().severity());
        assertEquals(DiagnosticCategory.LOCAL_GATEWAY, report.findings().getFirst().category());
        assertTrue(report.findings().stream().anyMatch(f -> f.id().equals("SNTL-DNS-RESOLUTION-UNAVAILABLE")));
        assertTrue(report.findings().stream().anyMatch(f -> f.id().equals("SNTL-MULTIPLE-DEVICES-OFFLINE")));
        assertTrue(report.findings().stream().anyMatch(f -> f.id().equals("SNTL-NETWORK-QUALITY-DEGRADED")));
    }

    @Test
    void coarseHealthAssessmentCanBeAnalyzedWithoutSnapshot() {
        NetworkHealthAssessment assessment = new NetworkHealthAssessment(
                HealthStatus.DEGRADED, "Connectivity is impaired.",
                List.of("Some external target probes failed."),
                List.of("gateway healthy", "internet degraded"), AT);

        DiagnosticFinding finding = engine.analyze(assessment, Map.of()).findings().getFirst();

        assertEquals(DiagnosticCategory.UNKNOWN, finding.category());
        assertEquals(DiagnosticConfidence.MEDIUM, finding.confidence());
        assertTrue(finding.explanation().contains("no granular component snapshot"));
    }

    @Test
    void sentinelAnalysisDoesNotChangeExistingHealthAssessmentSemantics() {
        NetworkHealthSnapshot snapshot = snapshot(HealthStatus.HEALTHY,
                HealthStatus.HEALTHY, HealthStatus.HEALTHY, NetworkQuality.GOOD,
                Optional.of(new LatencyMeasurement("gateway", 1, 2, 3, 3, AT)),
                Optional.empty());
        NetworkHealthAssessor assessor = new NetworkHealthAssessor();

        NetworkHealthAssessment before = assessor.assess(snapshot);
        engine.analyze(snapshot, Map.of());
        NetworkHealthAssessment after = assessor.assess(snapshot);

        assertEquals(before, after);
        assertEquals(HealthStatus.HEALTHY, after.status());
    }

    @Test
    void incompleteRequiredInputsAndInvalidModelsAreRejected() {
        assertThrows(NullPointerException.class, () -> engine.analyze((NetworkHealthSnapshot) null, Map.of()));
        assertThrows(NullPointerException.class, () -> engine.analyzeDevices(null));
        assertThrows(IllegalArgumentException.class, () -> engine.analyzeDevices(Map.of(
                UUID.randomUUID(), new DeviceMonitoringStatus(DeviceStatus.OFFLINE, -1))));
        assertThrows(IllegalArgumentException.class, () -> engine.analyzeDevices(Map.of(
                UUID.randomUUID(), new DeviceMonitoringStatus(null, 0))));
        assertThrows(IllegalArgumentException.class, () -> new DiagnosticFinding(
                "", DiagnosticCategory.UNKNOWN, DiagnosticSeverity.INFO, DiagnosticConfidence.LOW,
                "title", "explanation", List.of(new DiagnosticEvidence("source", "fact", AT)),
                "next", AT));
        assertThrows(IllegalArgumentException.class, () -> new DiagnosticFinding(
                "SNTL-EMPTY-EVIDENCE", DiagnosticCategory.UNKNOWN, DiagnosticSeverity.INFO,
                DiagnosticConfidence.LOW, "title", "explanation", List.of(), "next", AT));
        DiagnosticFinding finding = new DiagnosticFinding("SNTL-UNIQUE",
                DiagnosticCategory.UNKNOWN, DiagnosticSeverity.INFO, DiagnosticConfidence.LOW,
                "title", "explanation", List.of(new DiagnosticEvidence("source", "fact", AT)),
                "next", AT);
        assertThrows(IllegalArgumentException.class,
                () -> new DiagnosticReport("summary", List.of(finding, finding), AT));
    }

    private NetworkHealthSnapshot snapshot(
            HealthStatus gateway,
            HealthStatus internet,
            HealthStatus dnsStatus,
            NetworkQuality quality,
            Optional<LatencyMeasurement> gatewayLatency,
            Optional<PacketLossMeasurement> internetLoss) {
        Optional<DnsHealthMeasurement> dns = dnsStatus == HealthStatus.UNKNOWN
                ? Optional.empty() : Optional.of(dns(dnsStatus));
        List<String> qualityFindings = List.of();
        if (quality == NetworkQuality.ELEVATED && gatewayLatency.isPresent()) {
            qualityFindings = List.of("gateway average latency "
                    + gatewayLatency.orElseThrow().averageMillis() + " ms: ELEVATED");
        } else if (quality == NetworkQuality.POOR && internetLoss.isPresent()) {
            qualityFindings = List.of("internet packet loss "
                    + internetLoss.orElseThrow().lossPercentage() + "%: POOR");
        }
        return new NetworkHealthSnapshot(gateway, internet, dns, gatewayLatency,
                Optional.empty(), Optional.empty(), internetLoss,
                new NetworkQualityAssessment(quality, qualityFindings), AT);
    }

    private DnsHealthMeasurement dns(HealthStatus status) {
        return new DnsHealthMeasurement(status, 2,
                status == HealthStatus.HEALTHY ? 2 : 0,
                status == HealthStatus.HEALTHY ? 0 : 2,
                status == HealthStatus.HEALTHY ? List.of() : List.of("a.example", "b.example"),
                Optional.empty(), AT);
    }

    private DiagnosticFinding byId(DiagnosticReport report, String id) {
        return report.findings().stream().filter(finding -> finding.id().equals(id))
                .findFirst().orElseThrow();
    }
}
