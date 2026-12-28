package com.netscope.storage;

import com.netscope.core.model.DeviceObservation;
import com.netscope.core.model.DiscoverySource;
import com.netscope.monitoring.DnsHealthMeasurement;
import com.netscope.monitoring.DnsHealthProbe;
import com.netscope.monitoring.HealthProbeResult;
import com.netscope.monitoring.HealthStatus;
import com.netscope.monitoring.LatencyMeasurement;
import com.netscope.monitoring.LocalNetworkHealthProbe;
import com.netscope.monitoring.NetworkHealthAssessment;
import com.netscope.monitoring.NetworkHealthAssessor;
import com.netscope.monitoring.NetworkHealthConfiguration;
import com.netscope.monitoring.NetworkHealthService;
import com.netscope.monitoring.NetworkHealthSnapshot;
import com.netscope.monitoring.NetworkQuality;
import com.netscope.monitoring.NetworkQualityAnalyzer;
import com.netscope.monitoring.NetworkQualityAssessment;
import com.netscope.monitoring.PacketLossMeasurement;
import com.netscope.monitoring.InternetHealthProbe;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SqliteNetworkHealthHistoryRepositoryTest {

    @TempDir
    Path tempDir;

    @Test
    void savesCompleteSnapshotAndRestoresOptionalMeasurementsAfterRepositoryRestart()
            throws Exception {
        DatabaseInitializer initializer = initializer();
        SqliteNetworkHealthHistoryRepository repository = repository(initializer);
        NetworkHealthSnapshot snapshot = completeSnapshot(Instant.parse("2026-01-01T00:00:00.123456789Z"));
        NetworkHealthAssessment assessment = new NetworkHealthAssessor().assess(snapshot);

        long id = repository.save(snapshot, assessment);
        SqliteNetworkHealthHistoryRepository restarted = repository(initializer);
        var stored = restarted.findLatest().orElseThrow();

        assertEquals(id, stored.id());
        assertEquals(snapshot, stored.snapshot());
        assertEquals(assessment, stored.assessment());
    }

    @Test
    void retainsNullAndUnavailableMeasurementsWithoutInventingValues() throws Exception {
        SqliteNetworkHealthHistoryRepository repository = repository(initializer());
        Instant at = Instant.parse("2026-01-01T00:00:00Z");
        NetworkHealthSnapshot snapshot = new NetworkHealthSnapshot(
                HealthStatus.UNKNOWN, HealthStatus.UNAVAILABLE, Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                NetworkQualityAssessment.unknown(), at);
        NetworkHealthAssessment assessment = new NetworkHealthAssessor().assess(snapshot);

        repository.save(snapshot, assessment);
        var restored = repository.findLatest().orElseThrow().snapshot();

        assertTrue(restored.gatewayLatency().isEmpty());
        assertTrue(restored.internetLatency().isEmpty());
        assertTrue(restored.gatewayPacketLoss().isEmpty());
        assertTrue(restored.internetPacketLoss().isEmpty());
        assertTrue(restored.dnsMeasurement().isEmpty());
        assertEquals(HealthStatus.UNAVAILABLE, restored.internetStatus());
        assertEquals(NetworkQuality.UNKNOWN, restored.networkQuality().quality());
    }

    @Test
    void latestRecentAndTimeRangeQueriesAreBoundedAndOrderedNewestFirst() throws Exception {
        SqliteNetworkHealthHistoryRepository repository = repository(initializer());
        Instant first = Instant.parse("2026-01-01T00:00:00Z");
        Instant second = first.plusSeconds(10);
        Instant third = first.plusSeconds(20);
        save(repository, first);
        save(repository, second);
        save(repository, third);

        assertEquals(third, repository.findLatest().orElseThrow().snapshot().measuredAt());
        assertEquals(List.of(third, second), repository.findRecent(2).stream()
                .map(record -> record.snapshot().measuredAt()).toList());
        assertEquals(List.of(second), repository.findBetween(first.plusSeconds(1), third, 10).stream()
                .map(record -> record.snapshot().measuredAt()).toList());
        assertThrows(IllegalArgumentException.class, () -> repository.findRecent(0));
    }

    @Test
    void preservesHistoryInsteadOfReplacingPreviousSnapshots() throws Exception {
        SqliteNetworkHealthHistoryRepository repository = repository(initializer());
        save(repository, Instant.parse("2026-01-01T00:00:00Z"));
        save(repository, Instant.parse("2026-01-01T00:00:01Z"));

        assertEquals(2, repository.findRecent(10).size());
    }

    @Test
    void rollsBackSnapshotWhenAChildInsertFails() throws Exception {
        DatabaseInitializer initializer = initializer();
        SqliteNetworkHealthHistoryRepository repository = repository(initializer);
        try (Connection connection = initializer.getConnection(); Statement statement = connection.createStatement()) {
            statement.execute("CREATE TRIGGER reject_health_item BEFORE INSERT ON network_health_assessment_items "
                    + "BEGIN SELECT RAISE(ABORT, 'forced child insert failure'); END");
        }

        NetworkHealthSnapshot snapshot = completeSnapshot(Instant.parse("2026-01-01T00:00:00Z"));
        NetworkHealthAssessment assessment = new NetworkHealthAssessor().assess(snapshot);
        assertThrows(IllegalStateException.class, () -> repository.save(snapshot, assessment));
        assertTrue(repository.findRecent(10).isEmpty());
    }

    @Test
    void healthHistoryLeavesDeviceRecordsAccessible() throws Exception {
        DatabaseInitializer initializer = initializer();
        SqliteDeviceRegistry devices = new SqliteDeviceRegistry(initializer);
        var device = devices.register(new DeviceObservation("192.0.2.10", "AA:BB:CC:DD:EE:FF",
                "test-device", "en0", DiscoverySource.ARP_CACHE,
                Instant.parse("2026-01-01T00:00:00Z")));
        SqliteNetworkHealthHistoryRepository history = repository(initializer);
        save(history, Instant.parse("2026-01-01T00:00:01Z"));

        assertEquals(device, devices.getAllDevices().getFirst());
        assertEquals(1, history.findRecent(10).size());
        assertFalse(devices.getAllDevices().isEmpty());
    }

    @Test
    void healthServiceReportCanBePersistedAndRetrievedAfterRestart() throws Exception {
        DatabaseInitializer initializer = initializer();
        NetworkHealthConfiguration configuration = NetworkHealthConfiguration.defaults();
        Instant probeTime = Instant.now();
        LatencyMeasurement latency = new LatencyMeasurement("target", 1, 2, 3, 2, probeTime);
        PacketLossMeasurement loss = new PacketLossMeasurement("target", 2, 2, 0, 0, probeTime);
        LocalNetworkHealthProbe gateway = () -> new HealthProbeResult(
                HealthStatus.HEALTHY, Optional.of(latency), Optional.of(loss));
        InternetHealthProbe internet = () -> new HealthProbeResult(
                HealthStatus.HEALTHY, Optional.of(latency), Optional.of(loss));
        DnsHealthProbe dns = () -> new DnsHealthMeasurement(HealthStatus.HEALTHY,
                2, 2, 0, List.of(), Optional.of(new LatencyMeasurement(
                        "DNS", 1, 2, 3, 2, probeTime)), probeTime);
        NetworkHealthService service = new NetworkHealthService(gateway, internet, dns,
                new NetworkQualityAnalyzer(configuration.qualityThresholds()));
        var report = service.checkHealthReport();
        SqliteNetworkHealthHistoryRepository repository = repository(initializer);

        repository.save(report.snapshot(), report.assessment());
        var loaded = repository(initializer).findLatest().orElseThrow();

        assertEquals(HealthStatus.HEALTHY, report.assessment().status());
        assertEquals(report.snapshot(), loaded.snapshot());
        assertEquals(report.assessment(), loaded.assessment());
    }

    private SqliteNetworkHealthHistoryRepository repository(DatabaseInitializer initializer)
            throws Exception {
        return new SqliteNetworkHealthHistoryRepository(initializer);
    }

    private DatabaseInitializer initializer() {
        return new DatabaseInitializer(tempDir.resolve("health-test.db"));
    }

    private void save(SqliteNetworkHealthHistoryRepository repository, Instant at) {
        NetworkHealthSnapshot snapshot = completeSnapshot(at);
        repository.save(snapshot, new NetworkHealthAssessor().assess(snapshot));
    }

    private NetworkHealthSnapshot completeSnapshot(Instant at) {
        LatencyMeasurement gatewayLatency = new LatencyMeasurement("192.0.2.1", 1.1, 1.5, 2.0, 3, at);
        LatencyMeasurement internetLatency = new LatencyMeasurement("1.1.1.1", 10.0, 12.0, 14.0, 3, at);
        LatencyMeasurement dnsLatency = new LatencyMeasurement("DNS resolution", 3.0, 4.0, 5.0, 2, at);
        PacketLossMeasurement gatewayLoss = new PacketLossMeasurement("192.0.2.1", 5, 5, 0, 0.0, at);
        PacketLossMeasurement internetLoss = new PacketLossMeasurement("external targets", 10, 9, 1, 10.0, at);
        DnsHealthMeasurement dns = new DnsHealthMeasurement(HealthStatus.DEGRADED,
                3, 2, 1, List.of("broken.example"), Optional.of(dnsLatency), at);
        return new NetworkHealthSnapshot(HealthStatus.HEALTHY, HealthStatus.DEGRADED,
                Optional.of(dns), Optional.of(gatewayLatency), Optional.of(internetLatency),
                Optional.of(gatewayLoss), Optional.of(internetLoss),
                new NetworkQualityAssessment(NetworkQuality.ELEVATED,
                        List.of("internet loss elevated")), at);
    }
}
