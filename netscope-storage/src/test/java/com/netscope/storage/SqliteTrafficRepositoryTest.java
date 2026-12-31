package com.netscope.storage;

import com.netscope.traffic.AccountingCommit;
import com.netscope.traffic.AttributionMethod;
import com.netscope.traffic.CounterWidth;
import com.netscope.traffic.TrafficAddressBinding;
import com.netscope.traffic.TrafficBindingService;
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
import com.netscope.traffic.TrafficConfidenceBucket;
import com.netscope.traffic.TrafficUnattributedMeasurement;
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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
        var persistedSelection = repository.findSourceSelectionHistory("domain-1", 10).getFirst();
        assertEquals(1L, persistedSelection.decisionId());
        assertEquals(selection.domainId(), persistedSelection.domainId());
        assertEquals(selection.selectedSourceId(), persistedSelection.selectedSourceId());
        assertEquals(1L, repository.findSourceSelectionDecision(1).orElseThrow().decisionId());
        assertTrue(repository.findSourceSelectionDecision(99).isEmpty());
    }

    @Test
    void auditHistoryPagesHaveStableTieBreakingAndSnapshotBoundaries() throws Exception {
        DatabaseInitializer initializer = new DatabaseInitializer(tempDir.resolve("audit-pages.db"));
        SqliteTrafficRepository repository = new SqliteTrafficRepository(initializer);
        Instant at = Instant.parse("2026-01-01T00:00:00Z");
        for (String key : List.of("a", "c", "b")) {
            repository.saveAttributionDecision(new TrafficAttributionDecision(key, "router", null, null,
                    TrafficAttributionConfidence.VERIFIED, null, "controlled evidence", at, "home", "lan", at));
        }
        assertEquals(List.of("c", "b"), repository.findAttributionDecisions(1, 2, at).stream()
                .map(TrafficAttributionDecision::measurementKey).toList());
        assertEquals(List.of("a"), repository.findAttributionDecisions(2, 2, at).stream()
                .map(TrafficAttributionDecision::measurementKey).toList());
        assertTrue(repository.findAttributionDecisions(3, 2, at).isEmpty());
        assertTrue(repository.findAttributionDecisions(1, 2, at.minusSeconds(1)).isEmpty());
    }

    @Test
    void auditPaginationUsesNumericNanosecondOrderingAndSnapshotBoundaries() throws Exception {
        DatabaseInitializer initializer = new DatabaseInitializer(tempDir.resolve("audit-nanos.db"));
        SqliteTrafficRepository repository = new SqliteTrafficRepository(initializer);
        Instant wholeSecond = Instant.parse("2026-01-01T00:00:00Z");
        Instant oneNano = Instant.parse("2026-01-01T00:00:00.000000001Z");
        Instant nineNanos = Instant.parse("2026-01-01T00:00:00.000000009Z");
        for (var entry : List.of(List.of("whole", wholeSecond), List.of("one", oneNano), List.of("nine", nineNanos))) {
            repository.saveAttributionDecision(new TrafficAttributionDecision((String) entry.get(0), "router", null, null,
                    TrafficAttributionConfidence.VERIFIED, null, "controlled evidence", (Instant) entry.get(1),
                    "home", "lan", (Instant) entry.get(1)));
        }
        assertEquals(List.of("nine", "one", "whole"), repository.findAttributionDecisions(1, 3, nineNanos)
                .stream().map(TrafficAttributionDecision::measurementKey).toList());
        assertEquals(List.of("one", "whole"), repository.findAttributionDecisions(1, 2, oneNano)
                .stream().map(TrafficAttributionDecision::measurementKey).toList());

        Instant snapshot = Instant.parse("2026-01-01T00:00:00.000000001Z");
        for (String id : List.of("first", "second")) {
            repository.saveSourceSelection(new TrafficSourceSelectionDecision(
                    "domain-nanos", TrafficCounterDirection.BOTH, "router", "controlled reason",
                    snapshot, snapshot, List.of(), snapshot));
        }
        assertEquals(2, repository.findSourceSelectionHistory("domain-nanos", 1, 10, snapshot).size());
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

    @Test
    void confidenceDistributionCountsEachPersistedMeasurementOnceAndKeepsUnattributedSeparate() throws Exception {
        DatabaseInitializer initializer = new DatabaseInitializer(tempDir.resolve("confidence.db"));
        SqliteTrafficRepository repository = new SqliteTrafficRepository(initializer);
        Instant start = Instant.parse("2026-01-01T00:00:00Z");
        Instant end = start.plusSeconds(10);
        UUID device = UUID.fromString("00000000-0000-0000-0000-000000000020");
        TrafficCounterCheckpoint checkpoint = new TrafficCounterCheckpoint("router", "client", end,
                10_000_000_000L, 100L, 50L, TrafficCounterDirection.BOTH, CounterWidth.BITS_64,
                null, null, device, "client");
        TrafficIntervalMeasurement measurement = new TrafficIntervalMeasurement(
                "device-measurement", "router", "client", TrafficMeasurementScope.DEVICE, device,
                TrafficValueKind.MEASURED, com.netscope.traffic.AttributionMethod.ROUTER_CLIENT,
                MeasurementConfidence.HIGH, 40L, 20L, start, end, 10_000_000_000L, end, "client");
        TrafficUnattributedMeasurement unattributed = new TrafficUnattributedMeasurement(
                "unattributed-measurement", "router", "unknown", "unknown",
                TrafficUnattributedReason.NO_BINDING, MeasurementConfidence.UNKNOWN,
                5L, 2L, start, end, 10_000_000_000L, end);
        repository.applyAccounting(AccountingCommit.measurement(checkpoint, measurement));
        repository.applyAccounting(AccountingCommit.unattributed(checkpoint, unattributed));
        repository.applyAccounting(AccountingCommit.measurement(checkpoint, measurement));
        repository.saveAttributionDecision(new TrafficAttributionDecision(
                "router|client|ATTRIBUTION|" + end.getEpochSecond() + "." + end.getNano(),
                "router", "client", device, TrafficAttributionConfidence.VERIFIED, null,
                "fixture", end, "home", "lan", end));

        List<TrafficConfidenceBucket> buckets = repository.findAttributionConfidenceBuckets(start, end);

        assertEquals(2, buckets.size());
        assertEquals(1, buckets.stream().filter(bucket -> bucket.category().equals("VERIFIED"))
                .findFirst().orElseThrow().measurementCount());
        assertEquals(40L, buckets.stream().filter(bucket -> bucket.category().equals("VERIFIED"))
                .findFirst().orElseThrow().uploadBytes());
        assertEquals(1, buckets.stream().filter(bucket -> bucket.unattributed()).findFirst()
                .orElseThrow().measurementCount());
        assertEquals(5L, buckets.stream().filter(bucket -> bucket.unattributed()).findFirst()
                .orElseThrow().uploadBytes());
    }

    @Test
    void beginningSessionClosesOpenBindingsAtSessionInstantAndLeavesFutureBindingsOpen() throws Exception {
        DatabaseInitializer initializer = new DatabaseInitializer(tempDir.resolve("bindings-session.db"));
        SqliteTrafficRepository repository = new SqliteTrafficRepository(initializer);
        Instant session = Instant.parse("2026-01-01T00:00:01.100000000Z");
        UUID device = UUID.fromString("00000000-0000-0000-0000-000000000030");
        repository.saveBinding(new TrafficAddressBinding(device, "192.0.2.10", "aa:bb:cc:dd:ee:10",
                AttributionMethod.DEVICE_REGISTRY, MeasurementConfidence.HIGH, "test", "due",
                Instant.parse("2026-01-01T00:00:01.099999999Z"), null));
        repository.saveBinding(new TrafficAddressBinding(device, "192.0.2.11", "aa:bb:cc:dd:ee:11",
                AttributionMethod.DEVICE_REGISTRY, MeasurementConfidence.HIGH, "test", "future",
                Instant.parse("2026-01-01T00:00:01.200000000Z"), null));

        new TrafficBindingService(repository).beginSession(session);

        var bindings = repository.findBindings();
        assertEquals(2, bindings.size());
        assertEquals(session, bindings.get(0).validUntil());
        assertNull(bindings.get(1).validUntil());
    }

    @Test
    void beginningSessionSucceedsWhenNoOpenBindingsExist() throws Exception {
        DatabaseInitializer initializer = new DatabaseInitializer(tempDir.resolve("bindings-empty.db"));
        SqliteTrafficRepository repository = new SqliteTrafficRepository(initializer);

        new TrafficBindingService(repository).beginSession(Instant.parse("2026-01-01T00:00:00Z"));

        assertTrue(repository.findBindings().isEmpty());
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
