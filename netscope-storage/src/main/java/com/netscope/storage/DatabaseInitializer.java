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
                    ")",
            "CREATE TABLE IF NOT EXISTS network_health_snapshots (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    "measured_at TEXT NOT NULL, measured_epoch_second INTEGER NOT NULL, measured_nano INTEGER NOT NULL, " +
                    "overall_status TEXT NOT NULL, gateway_status TEXT NOT NULL, internet_status TEXT NOT NULL, " +
                    "dns_status TEXT NOT NULL, network_quality_status TEXT NOT NULL, " +
                    "gateway_latency_target TEXT, gateway_latency_min REAL, gateway_latency_avg REAL, gateway_latency_max REAL, gateway_latency_samples INTEGER, gateway_latency_measured_at TEXT, " +
                    "internet_latency_target TEXT, internet_latency_min REAL, internet_latency_avg REAL, internet_latency_max REAL, internet_latency_samples INTEGER, internet_latency_measured_at TEXT, " +
                    "dns_latency_target TEXT, dns_latency_min REAL, dns_latency_avg REAL, dns_latency_max REAL, dns_latency_samples INTEGER, dns_latency_measured_at TEXT, " +
                    "gateway_loss_target TEXT, gateway_loss_total INTEGER, gateway_loss_successful INTEGER, gateway_loss_failed INTEGER, gateway_loss_percent REAL, gateway_loss_measured_at TEXT, " +
                    "internet_loss_target TEXT, internet_loss_total INTEGER, internet_loss_successful INTEGER, internet_loss_failed INTEGER, internet_loss_percent REAL, internet_loss_measured_at TEXT, " +
                    "dns_measurement_present INTEGER NOT NULL, dns_measured_at TEXT, dns_total_queries INTEGER NOT NULL, dns_successful_queries INTEGER NOT NULL, dns_failed_queries INTEGER NOT NULL, " +
                    "assessment_summary TEXT NOT NULL, assessed_at TEXT NOT NULL, assessed_epoch_second INTEGER NOT NULL, assessed_nano INTEGER NOT NULL" +
                    ")",
            "CREATE INDEX IF NOT EXISTS idx_network_health_measured " +
                    "ON network_health_snapshots(measured_epoch_second DESC, measured_nano DESC, id DESC)",
            "CREATE TABLE IF NOT EXISTS network_health_dns_failures (" +
                    "snapshot_id INTEGER NOT NULL, ordinal INTEGER NOT NULL, hostname TEXT NOT NULL, " +
                    "PRIMARY KEY (snapshot_id, ordinal), " +
                    "FOREIGN KEY (snapshot_id) REFERENCES network_health_snapshots(id) ON DELETE CASCADE" +
                    ")",
            "CREATE TABLE IF NOT EXISTS network_health_assessment_items (" +
                    "snapshot_id INTEGER NOT NULL, item_type TEXT NOT NULL, ordinal INTEGER NOT NULL, item_text TEXT NOT NULL, " +
                    "PRIMARY KEY (snapshot_id, item_type, ordinal), " +
                    "FOREIGN KEY (snapshot_id) REFERENCES network_health_snapshots(id) ON DELETE CASCADE" +
                    ")",
            "CREATE TABLE IF NOT EXISTS diagnostic_reports (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT, summary TEXT NOT NULL, generated_at TEXT NOT NULL, " +
                    "generated_epoch_second INTEGER NOT NULL, generated_nano INTEGER NOT NULL" +
                    ")",
            "CREATE INDEX IF NOT EXISTS idx_diagnostic_reports_generated " +
                    "ON diagnostic_reports(generated_epoch_second DESC, generated_nano DESC, id DESC)",
            "CREATE TABLE IF NOT EXISTS diagnostic_findings (" +
                    "report_id INTEGER NOT NULL, ordinal INTEGER NOT NULL, finding_id TEXT NOT NULL, " +
                    "category TEXT NOT NULL, severity TEXT NOT NULL, confidence TEXT NOT NULL, " +
                    "title TEXT NOT NULL, explanation TEXT NOT NULL, recommended_next_action TEXT NOT NULL, " +
                    "detected_at TEXT NOT NULL, detected_epoch_second INTEGER NOT NULL, detected_nano INTEGER NOT NULL, " +
                    "PRIMARY KEY (report_id, ordinal), UNIQUE (report_id, finding_id), " +
                    "FOREIGN KEY (report_id) REFERENCES diagnostic_reports(id) ON DELETE CASCADE" +
                    ")",
            "CREATE TABLE IF NOT EXISTS diagnostic_evidence (" +
                    "report_id INTEGER NOT NULL, finding_ordinal INTEGER NOT NULL, ordinal INTEGER NOT NULL, " +
                    "source TEXT NOT NULL, observation TEXT NOT NULL, observed_at TEXT, " +
                    "observed_epoch_second INTEGER, observed_nano INTEGER, " +
                    "PRIMARY KEY (report_id, finding_ordinal, ordinal), " +
                    "FOREIGN KEY (report_id, finding_ordinal) " +
                    "REFERENCES diagnostic_findings(report_id, ordinal) ON DELETE CASCADE" +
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
