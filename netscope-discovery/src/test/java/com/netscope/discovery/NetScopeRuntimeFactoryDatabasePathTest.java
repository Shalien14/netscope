package com.netscope.discovery;

import com.netscope.storage.DatabaseInitializer;
import com.netscope.storage.DatabasePathResolver;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NetScopeRuntimeFactoryDatabasePathTest {

    @TempDir
    Path tempDir;

    @Test
    void runtimeFactoryUsesConfiguredTemporaryDatabasePath() throws Exception {
        Path customDatabase = tempDir.resolve("runtime").resolve("netscope.db");
        String previous = System.getProperty(DatabasePathResolver.SYSTEM_PROPERTY);
        try {
            System.setProperty(DatabasePathResolver.SYSTEM_PROPERTY, customDatabase.toString());

            DatabaseInitializer initializer = NetScopeRuntimeFactory.createDatabaseInitializer();
            assertEquals(customDatabase.toAbsolutePath().normalize(), initializer.getDatabasePath());

            initializer.initialize();
            assertTrue(Files.exists(customDatabase));
            assertEquals(DatabaseInitializer.TRAFFIC_SCHEMA_VERSION, initializer.schemaVersion());
        } finally {
            if (previous == null) {
                System.clearProperty(DatabasePathResolver.SYSTEM_PROPERTY);
            } else {
                System.setProperty(DatabasePathResolver.SYSTEM_PROPERTY, previous);
            }
        }
    }
}
