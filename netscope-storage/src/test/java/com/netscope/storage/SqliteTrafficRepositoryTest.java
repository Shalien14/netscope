package com.netscope.storage;

import com.netscope.traffic.AccountingCommit;
import com.netscope.traffic.CounterWidth;
import com.netscope.traffic.MeasurementConfidence;
import com.netscope.traffic.TrafficCounterCheckpoint;
import com.netscope.traffic.TrafficCounterDirection;
import com.netscope.traffic.TrafficIntervalMeasurement;
import com.netscope.traffic.TrafficMeasurementScope;
import com.netscope.traffic.TrafficSource;
import com.netscope.traffic.TrafficSourceCapabilities;
import com.netscope.traffic.TrafficSourceHealth;
import com.netscope.traffic.TrafficSourceScope;
import com.netscope.traffic.TrafficSourceStatus;
import com.netscope.traffic.TrafficSourceType;
import com.netscope.traffic.TrafficValueKind;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Instant;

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
}
