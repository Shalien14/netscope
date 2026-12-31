package com.netscope.storage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DatabasePathResolverTest {

    @TempDir
    Path tempDir;

    @Test
    void resolvesDefaultPathWhenNoConfigurationIsPresent() {
        Path resolved = DatabasePathResolver.resolve(Map.<String, String>of()::get, Map.<String, String>of()::get);

        assertEquals(DatabaseInitializer.DEFAULT_DATABASE_PATH, resolved);
    }

    @Test
    void systemPropertyTakesPrecedenceOverEnvironmentVariable() {
        Path propertyPath = tempDir.resolve("property.db");
        Path environmentPath = tempDir.resolve("environment.db");

        Path resolved = DatabasePathResolver.resolve(
                Map.of(DatabasePathResolver.SYSTEM_PROPERTY, propertyPath.toString())::get,
                Map.of(DatabasePathResolver.ENVIRONMENT_VARIABLE, environmentPath.toString())::get);

        assertEquals(propertyPath, resolved);
    }

    @Test
    void resolvesEnvironmentVariableWhenSystemPropertyIsAbsentOrBlank() {
        Path environmentPath = tempDir.resolve("environment.db");

        Path absentProperty = DatabasePathResolver.resolve(
                Map.<String, String>of()::get,
                Map.of(DatabasePathResolver.ENVIRONMENT_VARIABLE, environmentPath.toString())::get);
        Path blankProperty = DatabasePathResolver.resolve(
                Map.of(DatabasePathResolver.SYSTEM_PROPERTY, "  ")::get,
                Map.of(DatabasePathResolver.ENVIRONMENT_VARIABLE, environmentPath.toString())::get);

        assertEquals(environmentPath, absentProperty);
        assertEquals(environmentPath, blankProperty);
    }

    @Test
    void fallsBackToDefaultForBlankEnvironmentVariable() {
        Path resolved = DatabasePathResolver.resolve(
                Map.of(DatabasePathResolver.SYSTEM_PROPERTY, "")::get,
                Map.of(DatabasePathResolver.ENVIRONMENT_VARIABLE, " ")::get);

        assertEquals(DatabaseInitializer.DEFAULT_DATABASE_PATH, resolved);
    }

    @Test
    void publicResolutionReadsSystemProperty() {
        Path configured = tempDir.resolve("configured.db");
        String previous = System.getProperty(DatabasePathResolver.SYSTEM_PROPERTY);
        try {
            System.setProperty(DatabasePathResolver.SYSTEM_PROPERTY, " " + configured + " ");
            assertEquals(configured, DatabasePathResolver.resolve());
        } finally {
            if (previous == null) {
                System.clearProperty(DatabasePathResolver.SYSTEM_PROPERTY);
            } else {
                System.setProperty(DatabasePathResolver.SYSTEM_PROPERTY, previous);
            }
        }
    }

    @Test
    void customTemporaryDatabasePathInitializesAndPreservesExistingData() throws Exception {
        Path customDatabase = tempDir.resolve("nested").resolve("custom.db");
        Path resolved = DatabasePathResolver.resolve(
                Map.of(DatabasePathResolver.SYSTEM_PROPERTY, customDatabase.toString())::get,
                Map.<String, String>of()::get);

        DatabaseInitializer initializer = new DatabaseInitializer(resolved);
        initializer.initialize();

        assertEquals(customDatabase.toAbsolutePath().normalize(), initializer.getDatabasePath());
        assertTrue(Files.exists(customDatabase));
        assertEquals(DatabaseInitializer.TRAFFIC_SCHEMA_VERSION, initializer.schemaVersion());
        try (var connection = initializer.getConnection();
             var statement = connection.prepareStatement(
                     "INSERT INTO devices(id, first_seen, last_observed) VALUES(?, ?, ?)")) {
            statement.setString(1, "existing-device");
            statement.setString(2, "2026-01-01T00:00:00Z");
            statement.setString(3, "2026-01-01T00:00:00Z");
            statement.executeUpdate();
        }

        new DatabaseInitializer(resolved).initialize();

        assertEquals(DatabaseInitializer.TRAFFIC_SCHEMA_VERSION, initializer.schemaVersion());
        try (var connection = initializer.getConnection();
             var statement = connection.prepareStatement(
                     "SELECT count(*) FROM devices WHERE id = 'existing-device'");
             var rows = statement.executeQuery()) {
            assertTrue(rows.next());
            assertEquals(1, rows.getInt(1));
        }
        try (var connection = initializer.getConnection();
             var statement = connection.prepareStatement(
                     "SELECT count(*) FROM sqlite_master WHERE type = 'table' AND name = ?")) {
            for (String table : new String[] {
                    "traffic_sources", "traffic_interval_measurements",
                    "traffic_unattributed_measurements", "traffic_hourly_rollups"}) {
                statement.setString(1, table);
                try (var rows = statement.executeQuery()) {
                    assertTrue(rows.next());
                    assertEquals(1, rows.getInt(1), "missing table " + table);
                }
            }
        }
    }
}
