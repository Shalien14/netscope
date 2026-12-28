package com.netscope.storage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.List;
import java.util.Objects;

/** Creates the SQLite database and its initial schema. */
public final class DatabaseInitializer {

    public static final Path DEFAULT_DATABASE_PATH = Path.of("data", "netscope.db");

    private static final List<String> SCHEMA = List.of(
            "CREATE TABLE IF NOT EXISTS devices (" +
                    "id TEXT PRIMARY KEY NOT NULL, " +
                    "mac_address TEXT, hostname TEXT, interface_name TEXT, " +
                    "first_seen TEXT NOT NULL, last_observed TEXT NOT NULL" +
                    ")",
            "CREATE TABLE IF NOT EXISTS device_ips (" +
                    "device_id TEXT NOT NULL, ip_address TEXT NOT NULL, " +
                    "PRIMARY KEY (device_id, ip_address), " +
                    "FOREIGN KEY (device_id) REFERENCES devices(id) ON DELETE CASCADE" +
                    ")",
            "CREATE TABLE IF NOT EXISTS device_observations (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT, device_id TEXT NOT NULL, " +
                    "ip_address TEXT, mac_address TEXT, hostname TEXT, interface_name TEXT, " +
                    "discovery_source TEXT NOT NULL, observed_at TEXT NOT NULL, " +
                    "FOREIGN KEY (device_id) REFERENCES devices(id) ON DELETE CASCADE" +
                    ")"
    );

    private final Path databasePath;

    public DatabaseInitializer() {
        this(DEFAULT_DATABASE_PATH);
    }

    public DatabaseInitializer(Path databasePath) {
        this.databasePath = Objects.requireNonNull(databasePath, "databasePath")
                .toAbsolutePath().normalize();
    }

    /** Creates the parent directory and schema when they do not already exist. */
    public void initialize() throws IOException, SQLException {
        Path parent = databasePath.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }

        try (Connection connection = getConnection()) {
            for (String sql : SCHEMA) {
                try (PreparedStatement statement = connection.prepareStatement(sql)) {
                    statement.execute();
                }
            }
        }
    }

    /** Opens a connection with SQLite foreign-key enforcement enabled. */
    public Connection getConnection() throws SQLException {
        Connection connection = DriverManager.getConnection(
                "jdbc:sqlite:" + databasePath);
        try (PreparedStatement statement = connection.prepareStatement("PRAGMA foreign_keys = ON")) {
            statement.execute();
            return connection;
        } catch (SQLException exception) {
            connection.close();
            throw exception;
        }
    }

    public Path getDatabasePath() {
        return databasePath;
    }
}
