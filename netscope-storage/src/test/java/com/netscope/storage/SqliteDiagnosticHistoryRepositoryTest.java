package com.netscope.storage;

import com.netscope.core.model.DeviceObservation;
import com.netscope.core.model.DeviceRecord;
import com.netscope.core.model.DiscoverySource;
import com.netscope.core.discovery.DeviceRegistry;
import com.netscope.monitoring.DeviceMonitoringSnapshot;
import com.netscope.monitoring.MonitoringConfiguration;
import com.netscope.monitoring.NetworkHealthSnapshot;
import com.netscope.monitoring.NetworkMonitoringService;
import com.netscope.monitoring.NetworkQualityAssessment;
import com.netscope.monitoring.HealthStatus;
import com.netscope.monitoring.SentinelDiagnosticEngine;
import com.netscope.monitoring.SentinelDiagnosticRunner;
import com.netscope.monitoring.DiagnosticCategory;
import com.netscope.monitoring.DiagnosticConfidence;
import com.netscope.monitoring.DiagnosticEvidence;
import com.netscope.monitoring.DiagnosticFinding;
import com.netscope.monitoring.DiagnosticReport;
import com.netscope.monitoring.DiagnosticSeverity;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SqliteDiagnosticHistoryRepositoryTest {
    @TempDir Path tempDir;

    @Test
    void persistsAndRestoresReportFindingsAndEvidenceAfterRepositoryRestart() throws Exception {
        DatabaseInitializer initializer = initializer();
        SqliteDiagnosticHistoryRepository repository = new SqliteDiagnosticHistoryRepository(initializer);
        DiagnosticReport report = report(Instant.parse("2026-01-02T03:04:05.123456789Z"));

        long id = repository.save(report);
        SqliteDiagnosticHistoryRepository reopened = new SqliteDiagnosticHistoryRepository(initializer);
        var stored = reopened.findById(id).orElseThrow();

        assertEquals(id, stored.id());
        assertEquals(report, stored.report());
        assertEquals(stored, reopened.findLatest().orElseThrow());
    }

    @Test
    void supportsEmptyReportsAndPreservesEvidenceWithoutTimestamp() throws Exception {
        SqliteDiagnosticHistoryRepository repository = new SqliteDiagnosticHistoryRepository(initializer());
        Instant at = Instant.parse("2026-01-02T03:04:05Z");
        DiagnosticReport empty = new DiagnosticReport("No supported fault detected.", List.of(), at);
        DiagnosticReport missingOptional = new DiagnosticReport("Informational finding.", List.of(
                new DiagnosticFinding("SNTL-INFO", DiagnosticCategory.UNKNOWN,
                        DiagnosticSeverity.INFO, DiagnosticConfidence.LOW, "Insufficient evidence",
                        "No current evidence was available.", List.of(new DiagnosticEvidence(
                        "Sentinel", "No actionable evidence", Optional.empty())),
                        "Run probes and try again.", at)), at.plusSeconds(1));

        long emptyId = repository.save(empty);
        long infoId = repository.save(missingOptional);

        assertEquals(empty, repository.findById(emptyId).orElseThrow().report());
        assertEquals(missingOptional, repository.findById(infoId).orElseThrow().report());
        assertTrue(repository.findById(infoId).orElseThrow().report().findings().getFirst()
                .supportingEvidence().getFirst().observedAt().isEmpty());
    }

    @Test
    void recentReportsAreNewestFirstAndStableForEqualTimestamps() throws Exception {
        SqliteDiagnosticHistoryRepository repository = new SqliteDiagnosticHistoryRepository(initializer());
        Instant at = Instant.parse("2026-01-02T03:04:05Z");
        long first = repository.save(new DiagnosticReport("first", List.of(), at));
        long second = repository.save(new DiagnosticReport("second", List.of(), at));
        long third = repository.save(new DiagnosticReport("third", List.of(), at.plusSeconds(1)));

        assertEquals(List.of(third, second, first), repository.findRecent(3).stream()
                .map(record -> record.id()).toList());
        assertEquals(third, repository.findLatest().orElseThrow().id());
        assertThrows(IllegalArgumentException.class, () -> repository.findRecent(0));
        assertThrows(IllegalArgumentException.class, () -> repository.findById(0));
    }

    @Test
    void rollsBackReportWhenAChildEvidenceInsertFails() throws Exception {
        DatabaseInitializer initializer = initializer();
        SqliteDiagnosticHistoryRepository repository = new SqliteDiagnosticHistoryRepository(initializer);
        try (Connection connection = initializer.getConnection(); Statement statement = connection.createStatement()) {
            statement.execute("CREATE TRIGGER reject_diagnostic_evidence BEFORE INSERT ON diagnostic_evidence "
                    + "BEGIN SELECT RAISE(ABORT, 'forced evidence insert failure'); END");
        }

        assertThrows(IllegalStateException.class,
                () -> repository.save(report(Instant.parse("2026-01-02T03:04:05Z"))));
        assertTrue(repository.findRecent(10).isEmpty());
    }

    @Test
    void addsDiagnosticTablesWithoutChangingExistingDeviceAndHealthHistory() throws Exception {
        DatabaseInitializer initializer = initializer();
        SqliteDeviceRegistry devices = new SqliteDeviceRegistry(initializer);
        var device = devices.register(new DeviceObservation("192.0.2.40", "AA:BB:CC:DD:EE:40",
                "existing-device", "en0", DiscoverySource.ARP_CACHE,
                Instant.parse("2026-01-02T03:04:05Z")));
        try (Connection connection = initializer.getConnection(); Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO network_health_snapshots (measured_at, measured_epoch_second, "
                    + "measured_nano, overall_status, gateway_status, internet_status, dns_status, "
                    + "network_quality_status, dns_measurement_present, dns_total_queries, "
                    + "dns_successful_queries, dns_failed_queries, assessment_summary, assessed_at, "
                    + "assessed_epoch_second, assessed_nano) VALUES ('2026-01-02T03:04:05Z', 1767323045, "
                    + "0, 'UNKNOWN', 'UNKNOWN', 'UNKNOWN', 'UNKNOWN', 'UNKNOWN', 0, 0, 0, 0, "
                    + "'existing health', '2026-01-02T03:04:05Z', 1767323045, 0)");
        }
        SqliteDiagnosticHistoryRepository diagnostics = new SqliteDiagnosticHistoryRepository(initializer);
        diagnostics.save(new DiagnosticReport("new diagnostic", List.of(),
                Instant.parse("2026-01-02T03:04:06Z")));

        assertEquals(device, devices.getAllDevices().getFirst());
        assertEquals(1, count(initializer, "network_health_snapshots"));
        assertEquals(1, diagnostics.findRecent(10).size());
        assertFalse(devices.getAllDevices().isEmpty());
    }

    @Test
    void firstMonitoringCycleCanAnalyzeAndPersistOneDiagnosticReport() throws Exception {
        DatabaseInitializer initializer = initializer();
        SqliteDiagnosticHistoryRepository history = new SqliteDiagnosticHistoryRepository(initializer);
        UUID deviceId = UUID.randomUUID();
        DeviceRecord device = new DeviceRecord(deviceId, null, "test-device", "test0",
                Set.of("192.0.2.55"), Set.of(DiscoverySource.ACTIVE_PROBE),
                Instant.EPOCH, Instant.EPOCH);
        DeviceRegistry registry = new DeviceRegistry() {
            @Override
            public DeviceRecord register(DeviceObservation observation) {
                throw new UnsupportedOperationException("Not used in this test");
            }

            @Override
            public List<DeviceRecord> getAllDevices() {
                return List.of(device);
            }
        };
        NetworkMonitoringService monitoring = new NetworkMonitoringService(
                registry, ignored -> true, new MonitoringConfiguration(
                java.time.Duration.ofMillis(20), 3));
        CountDownLatch diagnosticSaved = new CountDownLatch(1);
        NetworkHealthSnapshot health = new NetworkHealthSnapshot(
                HealthStatus.UNKNOWN, HealthStatus.UNKNOWN, Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), NetworkQualityAssessment.unknown(),
                Instant.now());
        SentinelDiagnosticRunner runner = new SentinelDiagnosticRunner(
                new SentinelDiagnosticEngine(), history);
        try {
            monitoring.start(() -> {
                List<DeviceMonitoringSnapshot> currentDevices = monitoring.getMonitoringSnapshot();
                runner.run(health, currentDevices);
                diagnosticSaved.countDown();
            });

            assertTrue(diagnosticSaved.await(2, TimeUnit.SECONDS));
            var stored = new SqliteDiagnosticHistoryRepository(initializer).findLatest().orElseThrow();
            assertEquals(deviceId, monitoring.getMonitoringSnapshot().getFirst().deviceId());
            assertEquals(1, history.findRecent(10).size());
            assertTrue(stored.report().findings().stream().allMatch(finding ->
                    finding.severity() == DiagnosticSeverity.INFO));
        } finally {
            monitoring.close();
        }
    }

    private DatabaseInitializer initializer() {
        return new DatabaseInitializer(tempDir.resolve("diagnostics-test.db"));
    }

    private static long count(DatabaseInitializer initializer, String table) throws Exception {
        try (Connection connection = initializer.getConnection(); Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery("SELECT COUNT(*) FROM " + table)) {
            rows.next();
            return rows.getLong(1);
        }
    }

    private static DiagnosticReport report(Instant at) {
        DiagnosticFinding first = new DiagnosticFinding("SNTL-GATEWAY-001",
                DiagnosticCategory.LOCAL_GATEWAY, DiagnosticSeverity.CRITICAL,
                DiagnosticConfidence.HIGH, "Gateway unavailable", "The gateway did not respond.",
                List.of(new DiagnosticEvidence("gateway probe", "No response", at),
                        new DiagnosticEvidence("route", "Default route present", Optional.empty())),
                "Check the router and local interface.", at.plusNanos(25));
        DiagnosticFinding second = new DiagnosticFinding("SNTL-DNS-001", DiagnosticCategory.DNS,
                DiagnosticSeverity.WARNING, DiagnosticConfidence.MEDIUM, "DNS resolution failed",
                "Configured DNS queries failed.", List.of(new DiagnosticEvidence(
                "DNS probe", "2 queries failed", at.plusSeconds(2))),
                "Check the configured DNS resolver.", at.plusSeconds(2));
        return new DiagnosticReport("Two diagnostic findings.", List.of(first, second), at);
    }
}
