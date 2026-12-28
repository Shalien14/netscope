package com.netscope.storage;

import com.netscope.core.discovery.DeviceRegistry;
import com.netscope.core.model.DeviceObservation;
import com.netscope.core.model.DeviceRecord;
import com.netscope.core.model.DiscoverySource;

import java.io.IOException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** SQLite-backed implementation of the device registry. */
public final class SqliteDeviceRegistry implements DeviceRegistry {

    private final DatabaseInitializer databaseInitializer;

    public SqliteDeviceRegistry() throws IOException, SQLException {
        this(new DatabaseInitializer());
    }

    public SqliteDeviceRegistry(DatabaseInitializer databaseInitializer)
            throws IOException, SQLException {
        this.databaseInitializer = Objects.requireNonNull(
                databaseInitializer, "databaseInitializer");
        this.databaseInitializer.initialize();
    }

    @Override
    public synchronized DeviceRecord register(DeviceObservation observation) {
        Objects.requireNonNull(observation, "observation");
        Objects.requireNonNull(observation.source(), "observation.source");
        Objects.requireNonNull(observation.observedAt(), "observation.observedAt");

        String macAddress = normalizeMac(observation.macAddress());
        try (Connection connection = databaseInitializer.getConnection()) {
            connection.setAutoCommit(false);
            try {
                DeviceRecord existing = findExistingDevice(
                        connection, observation.ipAddress(), macAddress);
                DeviceRecord updated = existing == null
                        ? insertDevice(connection, observation, macAddress)
                        : updateDevice(connection, existing, observation, macAddress);

                insertObservation(connection, updated.id(), observation, macAddress);
                connection.commit();
                return loadDevice(connection, updated.id());
            } catch (SQLException | RuntimeException exception) {
                rollback(connection, exception);
                throw exception;
            }
        } catch (SQLException exception) {
            throw new IllegalStateException("Unable to register device observation", exception);
        }
    }

    @Override
    public synchronized List<DeviceRecord> getAllDevices() {
        try (Connection connection = databaseInitializer.getConnection()) {
            Map<UUID, DeviceData> devices = new LinkedHashMap<>();
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT id, mac_address, hostname, interface_name, first_seen, last_observed " +
                            "FROM devices ORDER BY first_seen, id");
                 ResultSet results = statement.executeQuery()) {
                while (results.next()) {
                    UUID id = UUID.fromString(results.getString("id"));
                    devices.put(id, new DeviceData(
                            id, results.getString("mac_address"),
                            results.getString("hostname"),
                            results.getString("interface_name"),
                            Instant.parse(results.getString("first_seen")),
                            Instant.parse(results.getString("last_observed"))));
                }
            }

            Map<UUID, Set<String>> ips = new HashMap<>();
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT device_id, ip_address FROM device_ips ORDER BY device_id, ip_address");
                 ResultSet results = statement.executeQuery()) {
                while (results.next()) {
                    UUID id = UUID.fromString(results.getString("device_id"));
                    ips.computeIfAbsent(id, ignored -> new HashSet<>())
                            .add(results.getString("ip_address"));
                }
            }

            Map<UUID, Set<DiscoverySource>> sources = new HashMap<>();
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT device_id, discovery_source FROM device_observations " +
                            "ORDER BY id");
                 ResultSet results = statement.executeQuery()) {
                while (results.next()) {
                    UUID id = UUID.fromString(results.getString("device_id"));
                    sources.computeIfAbsent(id, ignored -> new HashSet<>())
                            .add(DiscoverySource.valueOf(results.getString("discovery_source")));
                }
            }

            List<DeviceRecord> records = new ArrayList<>(devices.size());
            for (DeviceData device : devices.values()) {
                records.add(new DeviceRecord(
                        device.id(), device.macAddress(), device.hostname(),
                        device.interfaceName(), ips.getOrDefault(device.id(), Set.of()),
                        sources.getOrDefault(device.id(), Set.of()),
                        device.firstSeen(), device.lastObserved()));
            }
            return List.copyOf(records);
        } catch (SQLException exception) {
            throw new IllegalStateException("Unable to load devices from SQLite", exception);
        }
    }

    private DeviceRecord findExistingDevice(
            Connection connection, String ipAddress, String macAddress) throws SQLException {
        if (macAddress != null) {
            List<DeviceRecord> matches = queryDevices(connection,
                    "SELECT id, mac_address, hostname, interface_name, first_seen, last_observed " +
                            "FROM devices WHERE lower(mac_address) = ?", macAddress);
            return matches.size() == 1 ? matches.getFirst() : null;
        }

        if (ipAddress == null) {
            return null;
        }
        List<DeviceRecord> matches = queryDevices(connection,
                "SELECT d.id, d.mac_address, d.hostname, d.interface_name, " +
                        "d.first_seen, d.last_observed FROM devices d " +
                        "JOIN device_ips i ON i.device_id = d.id WHERE i.ip_address = ?",
                ipAddress);
        return matches.size() == 1 ? matches.getFirst() : null;
    }

    private List<DeviceRecord> queryDevices(
            Connection connection, String sql, String value) throws SQLException {
        List<DeviceRecord> matches = new ArrayList<>(2);
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, value);
            try (ResultSet results = statement.executeQuery()) {
                while (results.next()) {
                    matches.add(readDevice(results));
                    if (matches.size() == 2) {
                        break;
                    }
                }
            }
        }
        return matches;
    }

    private DeviceRecord insertDevice(
            Connection connection, DeviceObservation observation, String macAddress)
            throws SQLException {
        UUID id = UUID.randomUUID();
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO devices (id, mac_address, hostname, interface_name, first_seen, last_observed) " +
                        "VALUES (?, ?, ?, ?, ?, ?)")) {
            statement.setString(1, id.toString());
            setNullableString(statement, 2, macAddress);
            setNullableString(statement, 3, observation.hostname());
            setNullableString(statement, 4, observation.interfaceName());
            statement.setString(5, observation.observedAt().toString());
            statement.setString(6, observation.observedAt().toString());
            statement.executeUpdate();
        }
        insertIp(connection, id, observation.ipAddress());
        return new DeviceRecord(id, macAddress, observation.hostname(),
                observation.interfaceName(), observation.ipAddress() == null
                ? Set.of() : Set.of(observation.ipAddress()), Set.of(observation.source()),
                observation.observedAt(), observation.observedAt());
    }

    private DeviceRecord updateDevice(
            Connection connection, DeviceRecord existing,
            DeviceObservation observation, String macAddress) throws SQLException {
        String updatedMac = existing.macAddress() == null ? macAddress : existing.macAddress();
        String hostname = observation.hostname() == null
                ? existing.hostname() : observation.hostname();
        String interfaceName = observation.interfaceName() == null
                || "Unknown".equals(observation.interfaceName())
                ? existing.interfaceName() : observation.interfaceName();
        Instant lastObserved = observation.observedAt().isAfter(existing.lastObserved())
                ? observation.observedAt() : existing.lastObserved();

        try (PreparedStatement statement = connection.prepareStatement(
                "UPDATE devices SET mac_address = ?, hostname = ?, interface_name = ?, " +
                        "last_observed = ? WHERE id = ?")) {
            setNullableString(statement, 1, updatedMac);
            setNullableString(statement, 2, hostname);
            setNullableString(statement, 3, interfaceName);
            statement.setString(4, lastObserved.toString());
            statement.setString(5, existing.id().toString());
            statement.executeUpdate();
        }
        insertIp(connection, existing.id(), observation.ipAddress());

        Set<String> ipAddresses = new HashSet<>(existing.ipAddresses());
        if (observation.ipAddress() != null) {
            ipAddresses.add(observation.ipAddress());
        }
        return new DeviceRecord(existing.id(), updatedMac, hostname, interfaceName,
                ipAddresses, existing.discoverySources(), existing.firstSeen(), lastObserved);
    }

    private void insertIp(Connection connection, UUID deviceId, String ipAddress)
            throws SQLException {
        if (ipAddress == null) {
            return;
        }
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT OR IGNORE INTO device_ips (device_id, ip_address) VALUES (?, ?)")) {
            statement.setString(1, deviceId.toString());
            statement.setString(2, ipAddress);
            statement.executeUpdate();
        }
    }

    private void insertObservation(
            Connection connection, UUID deviceId, DeviceObservation observation, String macAddress)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO device_observations " +
                        "(device_id, ip_address, mac_address, hostname, interface_name, discovery_source, observed_at) " +
                        "VALUES (?, ?, ?, ?, ?, ?, ?)")) {
            statement.setString(1, deviceId.toString());
            setNullableString(statement, 2, observation.ipAddress());
            setNullableString(statement, 3, macAddress);
            setNullableString(statement, 4, observation.hostname());
            setNullableString(statement, 5, observation.interfaceName());
            statement.setString(6, observation.source().name());
            statement.setString(7, observation.observedAt().toString());
            statement.executeUpdate();
        }
    }

    private DeviceRecord loadDevice(Connection connection, UUID id) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT id, mac_address, hostname, interface_name, first_seen, last_observed " +
                        "FROM devices WHERE id = ?")) {
            statement.setString(1, id.toString());
            try (ResultSet results = statement.executeQuery()) {
                if (!results.next()) {
                    throw new SQLException("Device disappeared during registration: " + id);
                }
                DeviceRecord row = readDevice(results);
                Set<String> ips = new HashSet<>();
                try (PreparedStatement ipStatement = connection.prepareStatement(
                        "SELECT ip_address FROM device_ips WHERE device_id = ?")) {
                    ipStatement.setString(1, id.toString());
                    try (ResultSet ipResults = ipStatement.executeQuery()) {
                        while (ipResults.next()) {
                            ips.add(ipResults.getString(1));
                        }
                    }
                }
                Set<DiscoverySource> sources = new HashSet<>();
                try (PreparedStatement sourceStatement = connection.prepareStatement(
                        "SELECT DISTINCT discovery_source FROM device_observations WHERE device_id = ?")) {
                    sourceStatement.setString(1, id.toString());
                    try (ResultSet sourceResults = sourceStatement.executeQuery()) {
                        while (sourceResults.next()) {
                            sources.add(DiscoverySource.valueOf(sourceResults.getString(1)));
                        }
                    }
                }
                return new DeviceRecord(row.id(), row.macAddress(), row.hostname(),
                        row.interfaceName(), ips, sources, row.firstSeen(), row.lastObserved());
            }
        }
    }

    private DeviceRecord readDevice(ResultSet results) throws SQLException {
        return new DeviceRecord(
                UUID.fromString(results.getString("id")),
                results.getString("mac_address"),
                results.getString("hostname"),
                results.getString("interface_name"),
                Set.of(), Set.of(),
                Instant.parse(results.getString("first_seen")),
                Instant.parse(results.getString("last_observed")));
    }

    private void setNullableString(PreparedStatement statement, int index, String value)
            throws SQLException {
        if (value == null) {
            statement.setNull(index, Types.VARCHAR);
        } else {
            statement.setString(index, value);
        }
    }

    private String normalizeMac(String macAddress) {
        if (macAddress == null || macAddress.isBlank()
                || macAddress.equalsIgnoreCase("Unknown")
                || macAddress.equalsIgnoreCase("Unavailable")) {
            return null;
        }
        return macAddress.toLowerCase(Locale.ROOT);
    }

    private void rollback(Connection connection, Exception original) {
        try {
            connection.rollback();
        } catch (SQLException rollbackException) {
            original.addSuppressed(rollbackException);
        }
    }

    private record DeviceData(
            UUID id, String macAddress, String hostname, String interfaceName,
            Instant firstSeen, Instant lastObserved) {}
}
