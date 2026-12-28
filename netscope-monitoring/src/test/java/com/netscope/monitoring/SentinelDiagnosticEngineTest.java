package com.netscope.monitoring;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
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
                    new ConflictingEvidenceRule(), new StaleEvidenceRule(), new HealthAssessmentRule()));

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
    void findingPreservesMeasurementTimestampInsteadOfUsingReportTime() {
        Instant measurementAt = AT.minusSeconds(20);
        LatencyMeasurement latency = new LatencyMeasurement("gateway", 60, 80, 90, 3, measurementAt);
        NetworkHealthSnapshot snapshot = new NetworkHealthSnapshot(
                HealthStatus.HEALTHY, HealthStatus.HEALTHY, Optional.of(dns(HealthStatus.HEALTHY)),
                Optional.of(latency), Optional.empty(), Optional.empty(), Optional.empty(),
                new NetworkQualityAssessment(NetworkQuality.ELEVATED,
                        List.of("gateway average latency 80.0 ms: ELEVATED")), AT);

        DiagnosticFinding finding = byId(engine.analyze(snapshot, List.of()),
                "SNTL-NETWORK-QUALITY-DEGRADED");

        assertEquals(AT, finding.detectedAt());
        assertEquals(Optional.of(measurementAt), finding.supportingEvidence().getFirst().observedAt());
    }

    @Test
    void oneOfflineDeviceProducesOnlyIndividualDeviceFinding() {
        UUID id = UUID.fromString("00000000-0000-0000-0000-000000000001");

        DiagnosticReport report = engine.analyzeDevices(List.of(
                device(id, DeviceStatus.OFFLINE, 3, AT, Set.of("192.0.2.10"))));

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

        NetworkHealthSnapshot healthyGateway = snapshot(HealthStatus.HEALTHY,
                HealthStatus.HEALTHY, HealthStatus.HEALTHY, NetworkQuality.GOOD,
                Optional.empty(), Optional.empty());
        DiagnosticReport report = engine.analyze(healthyGateway, List.of(
                device(second, DeviceStatus.OFFLINE, 3, AT, Set.of("192.0.2.12")),
                device(first, DeviceStatus.OFFLINE, 4, AT, Set.of("192.0.2.11"))));

        assertEquals(3, report.findings().size());
        DiagnosticFinding lan = byId(report, "SNTL-MULTIPLE-DEVICES-OFFLINE");
        assertEquals(DiagnosticCategory.LAN_CONNECTIVITY, lan.category());
        assertEquals(DiagnosticConfidence.MEDIUM, lan.confidence());
        assertTrue(lan.explanation().contains("may indicate"));
    }

    @Test
    void gatewayFailureCorrelatesMultipleOfflineDevicesUnderPrimaryGatewayFinding() {
        NetworkHealthSnapshot snapshot = snapshotAt(AT, HealthStatus.UNAVAILABLE,
                HealthStatus.UNKNOWN, HealthStatus.UNKNOWN, NetworkQuality.UNKNOWN,
                Optional.empty(), Optional.empty());
        List<DeviceMonitoringSnapshot> devices = List.of(
                device(UUID.fromString("00000000-0000-0000-0000-000000000001"),
                        DeviceStatus.OFFLINE, 3, AT, Set.of("192.0.2.10")),
                device(UUID.fromString("00000000-0000-0000-0000-000000000002"),
                        DeviceStatus.OFFLINE, 3, AT, Set.of("192.0.2.11")));

        DiagnosticReport report = engine.analyze(snapshot, devices);

        assertEquals(1, report.findings().size());
        DiagnosticFinding primary = report.findings().getFirst();
        assertEquals("SNTL-GATEWAY-UNAVAILABLE", primary.id());
        assertTrue(primary.explanation().contains("may be associated"));
        assertEquals(3, primary.supportingEvidence().size());
    }

    @Test
    void upstreamAndDnsFailuresRemainSeparateFindings() {
        NetworkHealthSnapshot snapshot = snapshotAt(AT, HealthStatus.HEALTHY,
                HealthStatus.UNAVAILABLE, HealthStatus.UNAVAILABLE, NetworkQuality.UNKNOWN,
                Optional.empty(), Optional.empty());

        DiagnosticReport report = engine.analyze(snapshot, List.of());

        assertTrue(report.findings().stream()
                .anyMatch(finding -> finding.id().equals("SNTL-POSSIBLE-UPSTREAM-ISSUE")));
        DiagnosticFinding dns = byId(report, "SNTL-DNS-RESOLUTION-UNAVAILABLE");
        assertTrue(dns.explanation().contains("does not establish that DNS is the only affected component"));
    }

    @Test
    void latencyAndPacketLossAreCorrelatedIntoOneQualityFinding() {
        LatencyMeasurement latency = new LatencyMeasurement("gateway", 100, 180, 240, 3, AT);
        PacketLossMeasurement loss = new PacketLossMeasurement("internet", 4, 2, 2, 50, AT);
        NetworkHealthSnapshot snapshot = new NetworkHealthSnapshot(
                HealthStatus.HEALTHY, HealthStatus.HEALTHY, Optional.of(dns(HealthStatus.HEALTHY)),
                Optional.of(latency), Optional.empty(), Optional.empty(), Optional.of(loss),
                new NetworkQualityAssessment(NetworkQuality.POOR, List.of(
                        "gateway average latency 180.0 ms: POOR", "internet packet loss 50.0%: POOR")), AT);

        DiagnosticReport report = engine.analyze(snapshot, List.of());

        List<DiagnosticFinding> qualityFindings = report.findings().stream()
                .filter(finding -> finding.category() == DiagnosticCategory.NETWORK_QUALITY).toList();
        assertEquals(1, qualityFindings.size());
        assertEquals(2, qualityFindings.getFirst().supportingEvidence().size());
        assertEquals(DiagnosticConfidence.HIGH, qualityFindings.getFirst().confidence());
    }

    @Test
    void staleSnapshotIsFlaggedAndCannotTriggerCurrentGatewayFailure() {
        Instant staleAt = AT.minus(Duration.ofMinutes(5)).minusNanos(1);
        NetworkHealthSnapshot snapshot = snapshotAt(staleAt, HealthStatus.UNAVAILABLE,
                HealthStatus.UNKNOWN, HealthStatus.UNKNOWN, NetworkQuality.UNKNOWN,
                Optional.empty(), Optional.empty());

        DiagnosticReport report = engine.analyze(snapshot, List.of());

        assertFalse(report.findings().stream().anyMatch(
                finding -> finding.id().equals("SNTL-GATEWAY-UNAVAILABLE")));
        DiagnosticFinding stale = byId(report, "SNTL-EVIDENCE-FRESHNESS");
        assertEquals(Optional.of(staleAt), stale.supportingEvidence().getFirst().observedAt());
        assertTrue(stale.explanation().contains("not the present network state"));
    }

    @Test
    void exactFreshnessBoundaryIsStillCurrent() {
        Instant boundary = AT.minus(Duration.ofMinutes(5));
        DiagnosticReport report = engine.analyze(snapshotAt(boundary,
                HealthStatus.UNAVAILABLE, HealthStatus.UNKNOWN, HealthStatus.UNKNOWN,
                NetworkQuality.UNKNOWN, Optional.empty(), Optional.empty()), List.of());

        assertTrue(report.findings().stream()
                .anyMatch(finding -> finding.id().equals("SNTL-GATEWAY-UNAVAILABLE")));
        assertFalse(report.findings().stream()
                .anyMatch(finding -> finding.id().equals("SNTL-EVIDENCE-FRESHNESS")));
    }

    @Test
    void freshnessWindowCanBeConfiguredAndFutureEvidenceIsNotCurrent() {
        SentinelDiagnosticEngine strictEngine = new SentinelDiagnosticEngine(
                Clock.fixed(AT, ZoneOffset.UTC), new SentinelConfiguration(Duration.ofSeconds(10)));
        Instant tooOld = AT.minusSeconds(11);
        DiagnosticReport staleReport = strictEngine.analyze(snapshotAt(tooOld,
                HealthStatus.UNAVAILABLE, HealthStatus.UNKNOWN, HealthStatus.UNKNOWN,
                NetworkQuality.UNKNOWN, Optional.empty(), Optional.empty()), List.of());
        DiagnosticReport futureReport = strictEngine.analyze(snapshotAt(AT.plusSeconds(1),
                HealthStatus.UNAVAILABLE, HealthStatus.UNKNOWN, HealthStatus.UNKNOWN,
                NetworkQuality.UNKNOWN, Optional.empty(), Optional.empty()), List.of());

        assertFalse(staleReport.findings().stream()
                .anyMatch(finding -> finding.id().equals("SNTL-GATEWAY-UNAVAILABLE")));
        assertTrue(byId(futureReport, "SNTL-EVIDENCE-FRESHNESS").supportingEvidence().getFirst()
                .observation().contains("in the future"));
    }

    @Test
    void oldLatencyIsPreservedAsStaleAndDoesNotSupportQualityDiagnosis() {
        Instant oldMeasurement = AT.minus(Duration.ofMinutes(6));
        LatencyMeasurement latency = new LatencyMeasurement("gateway", 80, 100, 120, 3, oldMeasurement);
        NetworkHealthSnapshot snapshot = new NetworkHealthSnapshot(
                HealthStatus.HEALTHY, HealthStatus.HEALTHY, Optional.of(dns(HealthStatus.HEALTHY)),
                Optional.of(latency), Optional.empty(), Optional.empty(), Optional.empty(),
                new NetworkQualityAssessment(NetworkQuality.ELEVATED,
                        List.of("gateway average latency 100.0 ms: ELEVATED")), AT);

        DiagnosticReport report = engine.analyze(snapshot, List.of());

        assertFalse(report.findings().stream().anyMatch(
                finding -> finding.id().equals("SNTL-NETWORK-QUALITY-DEGRADED")));
        DiagnosticFinding stale = byId(report, "SNTL-EVIDENCE-FRESHNESS");
        assertTrue(stale.supportingEvidence().stream()
                .anyMatch(evidence -> evidence.observedAt().equals(Optional.of(oldMeasurement))));
    }

    @Test
    void staleAndUntimestampedOfflineDeviceStatesAreNotReportedAsCurrentFailures() {
        UUID staleId = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID missingId = UUID.fromString("00000000-0000-0000-0000-000000000002");
        DiagnosticReport staleReport = engine.analyzeDevices(List.of(
                device(staleId, DeviceStatus.OFFLINE, 3,
                        AT.minus(Duration.ofMinutes(6)), Set.of("192.0.2.10")),
                new DeviceMonitoringSnapshot(missingId, Optional.empty(), Set.of(),
                        new DeviceMonitoringStatus(DeviceStatus.OFFLINE, 3), Optional.empty(), Optional.empty())));

        assertFalse(staleReport.findings().stream().anyMatch(
                finding -> finding.category() == DiagnosticCategory.DEVICE_CONNECTIVITY));
        DiagnosticFinding stale = byId(staleReport, "SNTL-EVIDENCE-FRESHNESS");
        assertTrue(stale.supportingEvidence().stream().anyMatch(e -> e.observedAt().isEmpty()));
        assertTrue(stale.supportingEvidence().stream().anyMatch(e -> e.observedAt().equals(
                Optional.of(AT.minus(Duration.ofMinutes(6))))));
    }

    @Test
    void conflictingGatewayEvidenceSuppressesOutageDiagnosis() {
        LatencyMeasurement successfulLatency = new LatencyMeasurement("gateway", 1, 2, 3, 2, AT);
        NetworkHealthSnapshot snapshot = snapshotAt(AT, HealthStatus.UNAVAILABLE,
                HealthStatus.UNKNOWN, HealthStatus.UNKNOWN, NetworkQuality.UNKNOWN,
                Optional.of(successfulLatency), Optional.empty());

        DiagnosticReport report = engine.analyze(snapshot, List.of());

        assertFalse(report.findings().stream()
                .anyMatch(finding -> finding.id().equals("SNTL-GATEWAY-UNAVAILABLE")));
        DiagnosticFinding conflict = byId(report, "SNTL-CONFLICTING-GATEWAY-EVIDENCE");
        assertEquals(DiagnosticConfidence.LOW, conflict.confidence());
        assertTrue(conflict.explanation().contains("preserving the conflict"));
    }

    @Test
    void missingLegacyDeviceTimestampsAreReportedAsUnverified() {
        UUID id = UUID.fromString("00000000-0000-0000-0000-000000000001");

        DiagnosticReport report = engine.analyzeDevices(Map.of(
                id, new DeviceMonitoringStatus(DeviceStatus.OFFLINE, 3)));

        assertFalse(report.findings().stream()
                .anyMatch(finding -> finding.category() == DiagnosticCategory.DEVICE_CONNECTIVITY));
        assertTrue(byId(report, "SNTL-EVIDENCE-FRESHNESS").supportingEvidence().getFirst()
                .observedAt().isEmpty());
    }

    @Test
    void findingOrderingIsDeterministicAcrossInputDeviceOrder() {
        DeviceMonitoringSnapshot first = device(
                UUID.fromString("00000000-0000-0000-0000-000000000001"),
                DeviceStatus.OFFLINE, 3, AT, Set.of("192.0.2.10"));
        DeviceMonitoringSnapshot second = device(
                UUID.fromString("00000000-0000-0000-0000-000000000002"),
                DeviceStatus.OFFLINE, 3, AT, Set.of("192.0.2.11"));

        DiagnosticReport left = engine.analyzeDevices(List.of(first, second));
        DiagnosticReport right = engine.analyzeDevices(List.of(second, first));

        assertEquals(left.findings(), right.findings());
    }

    @Test
    void unknownOrSuspectedOfflineStatesDoNotTriggerDeviceOutageRules() {
        DiagnosticReport report = engine.analyzeDevices(List.of(
                device(UUID.randomUUID(), DeviceStatus.UNKNOWN, 0, AT, Set.of()),
                device(UUID.randomUUID(), DeviceStatus.SUSPECTED_OFFLINE, 2, AT, Set.of())));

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
    void freshUnknownHealthDoesNotHideCurrentDeviceEvidence() {
        NetworkHealthSnapshot unknownHealth = new NetworkHealthSnapshot(
                HealthStatus.UNKNOWN, HealthStatus.UNKNOWN, Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(),
                NetworkQualityAssessment.unknown(), AT);
        DeviceMonitoringSnapshot online = device(UUID.randomUUID(), DeviceStatus.ONLINE,
                0, AT, Set.of("192.0.2.22"));

        DiagnosticReport report = engine.analyze(unknownHealth, List.of(online));

        assertTrue(report.findings().isEmpty());
        assertTrue(report.summary().contains("No supported diagnostic issue"));
    }

    @Test
    void multipleRulesCanReportAtOnceAndSortBySeverityThenRelevance() {
        UUID first = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID second = UUID.fromString("00000000-0000-0000-0000-000000000002");
        PacketLossMeasurement loss = new PacketLossMeasurement("internet targets", 4, 0, 4, 100, AT);
        NetworkHealthSnapshot snapshot = new NetworkHealthSnapshot(
                HealthStatus.HEALTHY, HealthStatus.UNAVAILABLE, Optional.of(dns(HealthStatus.UNAVAILABLE)),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.of(loss),
                new NetworkQualityAssessment(NetworkQuality.POOR,
                        List.of("internet packet loss 100.0%: POOR")), AT);

        DiagnosticReport report = engine.analyze(snapshot, List.of(
                device(first, DeviceStatus.OFFLINE, 3, AT, Set.of("192.0.2.10")),
                device(second, DeviceStatus.OFFLINE, 3, AT, Set.of("192.0.2.11"))));

        assertTrue(report.findings().size() >= 6);
        assertEquals(DiagnosticSeverity.WARNING, report.findings().getFirst().severity());
        assertEquals(DiagnosticConfidence.HIGH, report.findings().getFirst().confidence());
        assertTrue(report.findings().stream().anyMatch(f -> f.id().equals("SNTL-DNS-RESOLUTION-UNAVAILABLE")));
        assertTrue(report.findings().stream().anyMatch(f -> f.id().equals("SNTL-MULTIPLE-DEVICES-OFFLINE")));
        assertTrue(report.findings().stream().anyMatch(f -> f.id().equals("SNTL-NETWORK-QUALITY-DEGRADED")));
    }

    @Test
    void criticalFindingSortsAheadOfInformationalStaleEvidence() {
        DeviceMonitoringSnapshot staleDevice = device(
                UUID.fromString("00000000-0000-0000-0000-000000000010"),
                DeviceStatus.OFFLINE, 3, AT.minus(Duration.ofMinutes(6)), Set.of("192.0.2.10"));
        NetworkHealthSnapshot snapshot = snapshot(HealthStatus.UNAVAILABLE,
                HealthStatus.UNKNOWN, HealthStatus.UNKNOWN, NetworkQuality.UNKNOWN,
                Optional.empty(), Optional.empty());

        DiagnosticReport report = engine.analyze(snapshot, List.of(staleDevice));

        assertEquals(DiagnosticSeverity.CRITICAL, report.findings().getFirst().severity());
        assertEquals("SNTL-GATEWAY-UNAVAILABLE", report.findings().getFirst().id());
        assertTrue(report.findings().stream().anyMatch(
                finding -> finding.id().equals("SNTL-EVIDENCE-FRESHNESS")));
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
        assertThrows(NullPointerException.class,
                () -> engine.analyzeDevices((Map<UUID, DeviceMonitoringStatus>) null));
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
        return snapshotAt(AT, gateway, internet, dnsStatus, quality, gatewayLatency, internetLoss);
    }

    private NetworkHealthSnapshot snapshotAt(
            Instant measuredAt,
            HealthStatus gateway,
            HealthStatus internet,
            HealthStatus dnsStatus,
            NetworkQuality quality,
            Optional<LatencyMeasurement> gatewayLatency,
            Optional<PacketLossMeasurement> internetLoss) {
        Optional<DnsHealthMeasurement> dns = dnsStatus == HealthStatus.UNKNOWN
                ? Optional.empty() : Optional.of(dns(dnsStatus, measuredAt));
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
                new NetworkQualityAssessment(quality, qualityFindings), measuredAt);
    }

    private DnsHealthMeasurement dns(HealthStatus status) {
        return dns(status, AT);
    }

    private DnsHealthMeasurement dns(HealthStatus status, Instant at) {
        return new DnsHealthMeasurement(status, 2,
                status == HealthStatus.HEALTHY ? 2 : 0,
                status == HealthStatus.HEALTHY ? 0 : 2,
                status == HealthStatus.HEALTHY ? List.of() : List.of("a.example", "b.example"),
                Optional.empty(), at);
    }

    private DeviceMonitoringSnapshot device(
            UUID id, DeviceStatus status, int failures, Instant evaluatedAt, Set<String> ipAddresses) {
        return new DeviceMonitoringSnapshot(id, Optional.of("device-" + id.toString().substring(0, 8)),
                ipAddresses, new DeviceMonitoringStatus(status, failures), Optional.of(evaluatedAt),
                Optional.of(evaluatedAt));
    }

    private DiagnosticFinding byId(DiagnosticReport report, String id) {
        return report.findings().stream().filter(finding -> finding.id().equals(id))
                .findFirst().orElseThrow();
    }
}
