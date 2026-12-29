package com.netscope.storage;

import static org.junit.jupiter.api.Assertions.*;
import com.netscope.traffic.TrafficCounterDirection;
import com.netscope.traffic.TrafficMeasurementDomain;
import com.netscope.traffic.TrafficSourceScope;
import java.nio.file.Files;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SqliteTrafficMeasurementDomainRepositoryTest {
    @TempDir java.nio.file.Path temp;

    @Test void migrationPreservesExistingDatabaseAndRoundTripsDomainsAcrossRestart() throws Exception {
        var path = temp.resolve("netscope.db");
        var database = new DatabaseInitializer(path);
        database.initialize();
        try (var connection = database.getConnection(); var statement = connection.createStatement()) {
            statement.executeUpdate("INSERT INTO devices(id,first_seen,last_observed) VALUES('existing','2026-01-01T00:00:00Z','2026-01-01T00:00:00Z')");
        }
        var repository = new SqliteTrafficMeasurementDomainRepository(database);
        var domain = new TrafficMeasurementDomain("lan", "home", "private", "router", "lan-bridge",
                List.of("192.168.1.0/24", "fd00::/64"), TrafficCounterDirection.BOTH,
                TrafficSourceScope.DEVICE_ACCOUNTING, true, false);
        repository.replaceAll(List.of(domain));
        new DatabaseInitializer(path).initialize();
        var restored = new SqliteTrafficMeasurementDomainRepository(new DatabaseInitializer(path)).findAll();
        assertEquals(List.of(domain), restored);
        assertEquals(DatabaseInitializer.TRAFFIC_SCHEMA_VERSION, database.schemaVersion());
        try (var connection = database.getConnection(); var statement = connection.createStatement();
             var rows = statement.executeQuery("SELECT count(*) FROM devices WHERE id='existing'")) {
            assertTrue(rows.next()); assertEquals(1, rows.getInt(1));
        }
        assertTrue(Files.exists(path));
    }
}
