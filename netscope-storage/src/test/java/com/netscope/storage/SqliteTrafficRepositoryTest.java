package com.netscope.storage;

import com.netscope.traffic.AccountingCommit;
import com.netscope.traffic.CounterWidth;
import com.netscope.traffic.MeasurementConfidence;
import com.netscope.traffic.TrafficCounterCheckpoint;
import com.netscope.traffic.TrafficCounterDirection;
import com.netscope.traffic.TrafficCounterSnapshot;
import com.netscope.traffic.TrafficIntervalMeasurement;
import com.netscope.traffic.TrafficMeasurementScope;
import com.netscope.traffic.TrafficSource;
import com.netscope.traffic.TrafficSourceCapabilities;
import com.netscope.traffic.TrafficSourceHealth;
import com.netscope.traffic.TrafficSourceScope;
import com.netscope.traffic.TrafficSourceStatus;
import com.netscope.traffic.TrafficSourceType;
import com.netscope.traffic.TrafficValueKind;
import com.netscope.traffic.TrafficAttributionConfidence;
import com.netscope.traffic.TrafficAttributionDecision;
import com.netscope.traffic.TrafficSourceSelectionDecision;
import com.netscope.traffic.TrafficSourceSelectionRejection;
import com.netscope.traffic.TrafficUnattributedReason;
import com.netscope.traffic.TrafficAccountingConfiguration;
import com.netscope.traffic.TrafficAccountingService;
import com.netscope.traffic.TrafficCollectionBatch;
import com.netscope.traffic.TrafficMeasurementDomain;
import com.netscope.traffic.TrafficSourceBatch;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SqliteTrafficRepositoryTest {
    @TempDir
    Path tempDir;

    @Test
    void migrationIsAdditiveAndAccountingCommitIsIdempotent() throws Exception {
        DatabaseInitializer initializer = new DatabaseInitializer(tempDir.resolve("traffic.db"));
        initializer.initialize();
        assertEquals(DatabaseInitializer.TRAFFIC_SCHEMA_VERSION, initializer.schemaVersion());

        SqliteTrafficRepository repository = new SqliteTrafficRepository(initializer);
        Instant start = Instant.parse("2026-01-01T00:00:00Z");
        Instant end = start.plusSeconds(10);
        TrafficSource source = new TrafficSource("test-interface", TrafficSourceType.MACOS_INTERFACE,
                TrafficSourceScope.HOST_TRAFFIC, "Test interface", "test", "fixture",
                TrafficSourceCapabilities.hostInterface());
        repository.saveSourceState(source, new TrafficSourceHealth(
                source.sourceId(), TrafficSourceStatus.ACTIVE, null, end, end), end);
        TrafficCounterCheckpoint checkpoint = new TrafficCounterCheckpoint(
                source.sourceId(), "en0", end, 10_000_000_000L, 120L, 240L,
                TrafficCounterDirection.BOTH, CounterWidth.BITS_64, null, null, null, "fixture");
        TrafficIntervalMeasurement measurement = new TrafficIntervalMeasurement(
                "measurement-1", source.sourceId(), "en0", TrafficMeasurementScope.HOST_TRAFFIC,
                null, TrafficValueKind.MEASURED, null, MeasurementConfidence.HIGH,
                40L, 20L, start, end, 10_000_000_000L, end, "fixture");
        AccountingCommit commit = AccountingCommit.measurement(checkpoint, measurement);
        repository.applyAccounting(commit);
        repository.applyAccounting(commit);

        var aggregate = repository.aggregateScope(TrafficMeasurementScope.HOST_TRAFFIC, start, end);
        assertEquals(40L, aggregate.uploadBytes());
        assertEquals(20L, aggregate.downloadBytes());
        assertEquals(1, aggregate.measurementCount());
        assertEquals(checkpoint, repository.findCheckpoint(source.sourceId(), "en0").orElseThrow());
    }

    @Test
    void attributionAndSourceSelectionHistoryArePersistedAdditively() throws Exception {
        DatabaseInitializer initializer = new DatabaseInitializer(tempDir.resolve("audit.db"));
        SqliteTrafficRepository repository = new SqliteTrafficRepository(initializer);
        Instant at = Instant.parse("2026-01-01T00:00:00Z");
        UUID device = UUID.fromString("00000000-0000-0000-0000-000000000001");
        TrafficAttributionDecision attribution = new TrafficAttributionDecision(
                "measurement-1", "router", "client-1", device, TrafficAttributionConfidence.VERIFIED,
                null, "trusted source-reported identity", at, "home", "lan", at);
        repository.saveAttributionDecision(attribution);
        repository.saveAttributionDecision(attribution);
        assertEquals(attribution, repository.findAttributionDecision("measurement-1").orElseThrow());
        assertEquals(1, repository.findRecentAttributionDecisions(10).size());

        TrafficSourceSelectionDecision selection = new TrafficSourceSelectionDecision(
                "domain-1", TrafficCounterDirection.BOTH, "router", "selected authoritative source",
                at, at.plusSeconds(60), List.of(new TrafficSourceSelectionRejection("interface-1", "overlap")), at);
        repository.saveSourceSelection(selection);
        assertEquals(selection, repository.findSourceSelectionHistory("domain-1", 10).getFirst());
    }

    @Test
    void runtimeAttributesDeviceSnapshotsAndPersistsDecision() throws Exception {
        DatabaseInitializer initializer = new DatabaseInitializer(tempDir.resolve("runtime-device.db"));
        SqliteTrafficRepository repository = new SqliteTrafficRepository(initializer);
        SqliteTrafficMeasurementDomainRepository domains = new SqliteTrafficMeasurementDomainRepository(initializer);
        UUID device = UUID.fromString("00000000-0000-0000-0000-000000000010");
        try (var connection = initializer.getConnection(); var statement = connection.createStatement()) {
            statement.executeUpdate("INSERT INTO devices(id,first_seen,last_observed) VALUES('" + device
                    + "','2026-01-01T00:00:00Z','2026-01-01T00:00:00Z')");
        }
        TrafficSource source = deviceSource("router-device");
        domains.replaceAll(List.of(new TrafficMeasurementDomain("device-domain", "home", "lan",
                source.sourceId(), "gateway", List.of("192.0.2.0/24"), TrafficCounterDirection.BOTH,
                TrafficSourceScope.DEVICE_ACCOUNTING)));
        TrafficAccountingService accounting = new TrafficAccountingService(repository,
                TrafficAccountingConfiguration.defaults(java.time.Duration.ofSeconds(10)),
                java.time.Clock.systemUTC(), domains);
        Instant first = Instant.parse("2026-01-01T00:00:00Z");
        Instant second = first.plusSeconds(10);
        accounting.recordBatch(batch(source, snapshot(source, first, 0, 0, device), first));
        accounting.recordBatch(batch(source, snapshot(source, second, 200, 100, device), second));

        var usage = repository.aggregateDevice(device, first, second);
        assertEquals(100L, usage.uploadBytes());
        assertEquals(200L, usage.downloadBytes());
        assertEquals(1, usage.measurementCount());
        assertEquals(device, repository.findRecentAttributionDecisions(10).getFirst().resolvedDeviceId());
    }

    @Test
    void runtimeSelectionRejectsOverlappingSourceWithoutDoubleCounting() throws Exception {
        DatabaseInitializer initializer = new DatabaseInitializer(tempDir.resolve("runtime-selection.db"));
        SqliteTrafficRepository repository = new SqliteTrafficRepository(initializer);
        SqliteTrafficMeasurementDomainRepository domains = new SqliteTrafficMeasurementDomainRepository(initializer);
        TrafficSource firstSource = aggregateSource("first-source");
        TrafficSource secondSource = aggregateSource("second-source");
        domains.replaceAll(List.of(new TrafficMeasurementDomain("network-domain", "home", "lan",
                firstSource.sourceId(), "gateway", List.of("192.0.2.0/24"), TrafficCounterDirection.BOTH,
                TrafficSourceScope.NETWORK_TOTAL)));
        TrafficAccountingService accounting = new TrafficAccountingService(repository,
                TrafficAccountingConfiguration.defaults(java.time.Duration.ofSeconds(10)),
                java.time.Clock.systemUTC(), domains);
        Instant first = Instant.parse("2026-01-01T00:00:00Z");
        Instant second = first.plusSeconds(10);
        accounting.recordBatch(new TrafficCollectionBatch(List.of(
                new TrafficSourceBatch(firstSource, TrafficSourceHealth.active(firstSource.sourceId(), first, null, null),
                        List.of(snapshot(firstSource, first, 0, 0, null)), first),
                new TrafficSourceBatch(secondSource, TrafficSourceHealth.active(secondSource.sourceId(), first, null, null),
                        List.of(snapshot(secondSource, first, 0, 0, null)), first)), first));
        accounting.recordBatch(new TrafficCollectionBatch(List.of(
                new TrafficSourceBatch(firstSource, TrafficSourceHealth.active(firstSource.sourceId(), second, first, null),
                        List.of(snapshot(firstSource, second, 200, 100, null)), second),
                new TrafficSourceBatch(secondSource, TrafficSourceHealth.active(secondSource.sourceId(), second, first, null),
                        List.of(snapshot(secondSource, second, 400, 300, null)), second)), second));

        var total = repository.aggregateScope(TrafficMeasurementScope.NETWORK_TOTAL, first, second);
        assertEquals(100L, total.uploadBytes());
        assertEquals(200L, total.downloadBytes());
        assertEquals(1, total.measurementCount());
        assertEquals(1, repository.findSourceSelectionHistory("network-domain", 10).getFirst().rejectedSources().size());
    }

    @Test
    void runtimeKeepsUnresolvedDeviceTrafficUnattributed() throws Exception {
        DatabaseInitializer initializer = new DatabaseInitializer(tempDir.resolve("runtime-unattributed.db"));
        SqliteTrafficRepository repository = new SqliteTrafficRepository(initializer);
        SqliteTrafficMeasurementDomainRepository domains = new SqliteTrafficMeasurementDomainRepository(initializer);
        TrafficSource source = deviceSource("router-unresolved");
        domains.replaceAll(List.of(new TrafficMeasurementDomain("device-domain", "home", "lan",
                source.sourceId(), "gateway", List.of("192.0.2.0/24"), TrafficCounterDirection.BOTH,
                TrafficSourceScope.DEVICE_ACCOUNTING)));
        TrafficAccountingService accounting = new TrafficAccountingService(repository,
                TrafficAccountingConfiguration.defaults(java.time.Duration.ofSeconds(10)),
                java.time.Clock.systemUTC(), domains);
        Instant first = Instant.parse("2026-01-01T00:00:00Z");
        Instant second = first.plusSeconds(10);
        accounting.recordBatch(batch(source, snapshotWithIp(source, first, 0, 0, "192.0.2.44"), first));
        accounting.recordBatch(batch(source, snapshotWithIp(source, second, 200, 100, "192.0.2.44"), second));

        var unattributed = repository.aggregateUnattributed(first, second);
        assertEquals(100L, unattributed.uploadBytes());
        assertEquals(200L, unattributed.downloadBytes());
        assertEquals(1, unattributed.measurementCount());
        assertEquals(TrafficAttributionConfidence.UNATTRIBUTED,
                repository.findRecentAttributionDecisions(10).getFirst().confidence());
    }

    private static TrafficSource deviceSource(String id) {
        return new TrafficSource(id, TrafficSourceType.ROUTER_API, TrafficSourceScope.DEVICE_ACCOUNTING,
                id, "test", "fixture", new TrafficSourceCapabilities(true, true, true, true, false));
    }

    private static TrafficSource aggregateSource(String id) {
        return new TrafficSource(id, TrafficSourceType.ROUTER_API, TrafficSourceScope.NETWORK_TOTAL,
                id, "test", "fixture", new TrafficSourceCapabilities(false, true, true, true, false));
    }

    private static TrafficCounterSnapshot snapshot(TrafficSource source, Instant at, long rx, long tx, UUID device) {
        return new TrafficCounterSnapshot(source.sourceId(), "entity", at, at.getEpochSecond() * 1_000_000_000L,
                rx, tx, TrafficCounterDirection.BOTH, CounterWidth.BITS_64, null, null, device,
                device == null ? null : device.toString());
    }

    private static TrafficCollectionBatch batch(TrafficSource source, TrafficCounterSnapshot snapshot, Instant at) {
        return new TrafficCollectionBatch(List.of(new TrafficSourceBatch(source,
                TrafficSourceHealth.active(source.sourceId(), at, null, null), List.of(snapshot), at)), at);
    }

    private static TrafficCounterSnapshot snapshotWithIp(TrafficSource source, Instant at, long rx, long tx, String ip) {
        return new TrafficCounterSnapshot(source.sourceId(), "entity", at, at.getEpochSecond() * 1_000_000_000L,
                rx, tx, TrafficCounterDirection.BOTH, CounterWidth.BITS_64, ip, null, null, "router-client");
    }
}
