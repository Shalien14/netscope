package com.netscope.storage;

import com.netscope.core.model.DeviceObservation;
import com.netscope.core.model.DeviceRecord;
import com.netscope.core.model.DiscoverySource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Instant;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SqliteDeviceRegistryTest {

    @TempDir
    Path tempDir;

    @Test
    void registersNewDeviceWithOptionalValuesAndObservation() throws Exception {
        SqliteDeviceRegistry registry = registry();
        Instant observedAt = Instant.parse("2026-01-01T10:00:00Z");

        DeviceRecord registered = registry.register(observation(
                "192.168.1.20", null, null, DiscoverySource.ARP_CACHE, observedAt));

        assertNull(registered.macAddress());
        assertNull(registered.hostname());
        assertEquals(Set.of("192.168.1.20"), registered.ipAddresses());
        assertEquals(Set.of(DiscoverySource.ARP_CACHE), registered.discoverySources());
        assertEquals(observedAt, registered.firstSeen());
        assertEquals(1, observationCount());
    }

    @Test
    void updatesExistingDeviceAndPreservesUuidAndFirstSeen() throws Exception {
        SqliteDeviceRegistry registry = registry();
        Instant first = Instant.parse("2026-01-01T10:00:00Z");
        Instant later = Instant.parse("2026-01-01T10:05:00Z");
        DeviceRecord original = registry.register(observation(
                "192.168.1.20", "AA:BB:CC:DD:EE:FF", "router", DiscoverySource.ARP_CACHE, first));

        DeviceRecord updated = registry.register(observation(
                "192.168.1.21", "aa:bb:cc:dd:ee:ff", null, DiscoverySource.ACTIVE_PROBE, later));

        assertEquals(original.id(), updated.id());
        assertEquals(original.firstSeen(), updated.firstSeen());
        assertEquals(later, updated.lastObserved());
        assertEquals("router", updated.hostname());
        assertEquals(Set.of("192.168.1.20", "192.168.1.21"), updated.ipAddresses());
        assertEquals(Set.of(DiscoverySource.ARP_CACHE, DiscoverySource.ACTIVE_PROBE),
                updated.discoverySources());
        assertEquals(2, observationCount());
    }

    @Test
    void lastObservedNeverMovesBackward() throws Exception {
        SqliteDeviceRegistry registry = registry();
        Instant latest = Instant.parse("2026-01-01T10:05:00Z");
        DeviceRecord original = registry.register(observation(
                "192.168.1.20", "AA:BB:CC:DD:EE:FF", "router", DiscoverySource.ARP_CACHE, latest));

        DeviceRecord updated = registry.register(observation(
                "192.168.1.20", "AA:BB:CC:DD:EE:FF", null, DiscoverySource.ACTIVE_PROBE,
                Instant.parse("2026-01-01T10:01:00Z")));

        assertEquals(original.id(), updated.id());
        assertEquals(original.firstSeen(), updated.firstSeen());
        assertEquals(latest, updated.lastObserved());
    }

    @Test
    void recordsEachObservation() throws Exception {
        SqliteDeviceRegistry registry = registry();
        registry.register(observation("192.168.1.20", "AA:BB:CC:DD:EE:FF", null,
                DiscoverySource.ARP_CACHE, Instant.parse("2026-01-01T10:00:00Z")));
        registry.register(observation("192.168.1.20", "AA:BB:CC:DD:EE:FF", null,
                DiscoverySource.ACTIVE_PROBE, Instant.parse("2026-01-01T10:01:00Z")));

        assertEquals(2, observationCount());
    }

    @Test
    void loadsDevicesFromExistingDatabaseAfterRegistryRestart() throws Exception {
        DatabaseInitializer initializer = initializer();
        SqliteDeviceRegistry firstRegistry = new SqliteDeviceRegistry(initializer);
        DeviceRecord saved = firstRegistry.register(observation(
                "192.168.1.20", "AA:BB:CC:DD:EE:FF", "router", DiscoverySource.ARP_CACHE,
                Instant.parse("2026-01-01T10:00:00Z")));

        SqliteDeviceRegistry restartedRegistry = new SqliteDeviceRegistry(initializer);
        List<DeviceRecord> loaded = restartedRegistry.getAllDevices();

        assertEquals(1, loaded.size());
        assertEquals(saved, loaded.getFirst());
    }

    @Test
    void ambiguousIpMatchCreatesSeparateDevice() throws Exception {
        SqliteDeviceRegistry registry = registry();
        Instant time = Instant.parse("2026-01-01T10:00:00Z");
        DeviceRecord first = registry.register(observation(
                "192.168.1.20", "AA:BB:CC:DD:EE:01", null, DiscoverySource.ARP_CACHE, time));
        DeviceRecord second = registry.register(observation(
                "192.168.1.20", "AA:BB:CC:DD:EE:02", null, DiscoverySource.ARP_CACHE, time));

        DeviceRecord noMac = registry.register(observation(
                "192.168.1.20", null, null, DiscoverySource.ACTIVE_PROBE, time.plusSeconds(1)));

        assertNotEquals(first.id(), second.id());
        assertNotEquals(first.id(), noMac.id());
        assertNotEquals(second.id(), noMac.id());
        assertEquals(3, registry.getAllDevices().size());
        assertTrue(registry.getAllDevices().stream()
                .anyMatch(device -> device.id().equals(noMac.id())
                        && device.discoverySources().equals(Set.of(DiscoverySource.ACTIVE_PROBE))));
        assertEquals(3, observationCount());
    }

    private SqliteDeviceRegistry registry() throws Exception {
        return new SqliteDeviceRegistry(initializer());
    }

    private DatabaseInitializer initializer() {
        return new DatabaseInitializer(tempDir.resolve("netscope-test.db"));
    }

    private DeviceObservation observation(
            String ip, String mac, String hostname, DiscoverySource source, Instant observedAt) {
        return new DeviceObservation(ip, mac, hostname, "en0", source, observedAt);
    }

    private long observationCount() throws Exception {
        try (Connection connection = initializer().getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT COUNT(*) FROM device_observations");
             ResultSet results = statement.executeQuery()) {
            results.next();
            return results.getLong(1);
        }
    }
}
