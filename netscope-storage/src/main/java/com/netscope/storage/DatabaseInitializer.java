package com.netscope.storage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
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

    /** Versioned, additive traffic schema. Never alters pre-existing device/health/Sentinel tables. */
    public static final int TRAFFIC_SCHEMA_VERSION = 4;

    private static final List<String> TRAFFIC_SCHEMA_V1 = List.of(
            "CREATE TABLE IF NOT EXISTS traffic_sources (" +
                    "source_id TEXT PRIMARY KEY NOT NULL, source_type TEXT NOT NULL, source_scope TEXT NOT NULL, " +
                    "display_name TEXT NOT NULL, platform TEXT, description TEXT, " +
                    "per_device INTEGER NOT NULL, directional INTEGER NOT NULL, ipv6 INTEGER NOT NULL, " +
                    "cumulative_counters INTEGER NOT NULL, requires_elevated_privileges INTEGER NOT NULL, " +
                    "status TEXT NOT NULL, detail TEXT, " +
                    "last_attempt_at TEXT NOT NULL, last_attempt_epoch_second INTEGER NOT NULL, last_attempt_nano INTEGER NOT NULL, " +
                    "last_success_at TEXT, last_success_epoch_second INTEGER, last_success_nano INTEGER, " +
                    "first_seen_at TEXT NOT NULL, last_seen_at TEXT NOT NULL" +
                    ")",
            "CREATE TABLE IF NOT EXISTS traffic_address_bindings (" +
                    "binding_id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    "device_id TEXT NOT NULL, ip_address TEXT, mac_address TEXT, " +
                    "attribution_method TEXT NOT NULL, confidence TEXT NOT NULL, " +
                    "source_id TEXT NOT NULL, raw_identity TEXT, " +
                    "valid_from TEXT NOT NULL, valid_from_epoch_second INTEGER NOT NULL, valid_from_nano INTEGER NOT NULL, " +
                    "valid_until TEXT, valid_until_epoch_second INTEGER, valid_until_nano INTEGER" +
                    ")",
            "CREATE INDEX IF NOT EXISTS idx_traffic_bindings_ip ON traffic_address_bindings(ip_address)",
            "CREATE INDEX IF NOT EXISTS idx_traffic_bindings_mac ON traffic_address_bindings(mac_address)",
            "CREATE UNIQUE INDEX IF NOT EXISTS ux_traffic_bindings_identity ON traffic_address_bindings(" +
                    "device_id, COALESCE(ip_address, ''), COALESCE(mac_address, ''), valid_from_epoch_second, valid_from_nano)",
            "CREATE TABLE IF NOT EXISTS traffic_counter_checkpoints (" +
                    "source_id TEXT NOT NULL, entity_id TEXT NOT NULL, " +
                    "observed_at TEXT NOT NULL, observed_epoch_second INTEGER NOT NULL, observed_nano INTEGER NOT NULL, " +
                    "monotonic_nanos INTEGER, rx_bytes INTEGER, tx_bytes INTEGER, " +
                    "direction TEXT NOT NULL, counter_width TEXT NOT NULL, " +
                    "ip_address TEXT, mac_address TEXT, configured_device_id TEXT, raw_identity TEXT, " +
                    "updated_at TEXT NOT NULL, " +
                    "PRIMARY KEY (source_id, entity_id)" +
                    ")",
            "CREATE TABLE IF NOT EXISTS traffic_interval_measurements (" +
                    "measurement_key TEXT PRIMARY KEY NOT NULL, source_id TEXT NOT NULL, entity_id TEXT NOT NULL, " +
                    "scope TEXT NOT NULL, device_id TEXT, value_kind TEXT NOT NULL, " +
                    "attribution_method TEXT, confidence TEXT NOT NULL, " +
                    "upload_bytes INTEGER, download_bytes INTEGER, " +
                    "interval_start TEXT NOT NULL, interval_start_epoch_second INTEGER NOT NULL, interval_start_nano INTEGER NOT NULL, " +
                    "interval_end TEXT NOT NULL, interval_end_epoch_second INTEGER NOT NULL, interval_end_nano INTEGER NOT NULL, " +
                    "duration_nanos INTEGER NOT NULL, recorded_at TEXT NOT NULL, raw_identity TEXT" +
                    ")",
            "CREATE INDEX IF NOT EXISTS idx_traffic_intervals_end ON traffic_interval_measurements(" +
                    "interval_end_epoch_second DESC, interval_end_nano DESC)",
            "CREATE INDEX IF NOT EXISTS idx_traffic_intervals_scope_end ON traffic_interval_measurements(" +
                    "scope, interval_end_epoch_second, interval_end_nano)",
            "CREATE TABLE IF NOT EXISTS traffic_unattributed_measurements (" +
                    "measurement_key TEXT PRIMARY KEY NOT NULL, source_id TEXT NOT NULL, entity_id TEXT NOT NULL, " +
                    "raw_identity TEXT, reason TEXT NOT NULL, confidence TEXT NOT NULL, " +
                    "upload_bytes INTEGER, download_bytes INTEGER, " +
                    "interval_start TEXT NOT NULL, interval_start_epoch_second INTEGER NOT NULL, interval_start_nano INTEGER NOT NULL, " +
                    "interval_end TEXT NOT NULL, interval_end_epoch_second INTEGER NOT NULL, interval_end_nano INTEGER NOT NULL, " +
                    "duration_nanos INTEGER NOT NULL, recorded_at TEXT NOT NULL" +
                    ")",
            "CREATE INDEX IF NOT EXISTS idx_traffic_unattributed_end ON traffic_unattributed_measurements(" +
                    "interval_end_epoch_second, interval_end_nano)",
            "CREATE TABLE IF NOT EXISTS traffic_hourly_rollups (" +
                    "scope TEXT NOT NULL, device_id TEXT NOT NULL DEFAULT '', value_kind TEXT NOT NULL, " +
                    "bucket_start TEXT NOT NULL, bucket_start_epoch_second INTEGER NOT NULL, " +
                    "upload_bytes INTEGER, download_bytes INTEGER, measurement_count INTEGER NOT NULL, " +
                    "last_measured_at TEXT NOT NULL, last_measured_epoch_second INTEGER NOT NULL, last_measured_nano INTEGER NOT NULL, " +
                    "last_attribution_method TEXT, last_confidence TEXT, last_source_id TEXT, " +
                    "PRIMARY KEY (scope, device_id, value_kind, bucket_start_epoch_second)" +
                    ")",
            "CREATE INDEX IF NOT EXISTS idx_traffic_rollups_bucket ON traffic_hourly_rollups(" +
                    "scope, bucket_start_epoch_second)"
    );

    private static final List<String> TRAFFIC_SCHEMA_V2 = List.of(
            "CREATE TABLE IF NOT EXISTS traffic_measurement_domains (" +
                    "domain_id TEXT PRIMARY KEY NOT NULL, network_id TEXT NOT NULL, segment_id TEXT NOT NULL, " +
                    "source_id TEXT NOT NULL, observation_point TEXT NOT NULL, address_scopes TEXT NOT NULL, " +
                    "direction TEXT NOT NULL, measurement_scope TEXT NOT NULL, " +
                    "downstream_behind_nat INTEGER NOT NULL DEFAULT 0, identity_correlatable INTEGER NOT NULL DEFAULT 1" +
                    ")",
            "CREATE INDEX IF NOT EXISTS idx_traffic_domains_segment ON traffic_measurement_domains(network_id, segment_id)"
    );

    private static final List<String> TRAFFIC_SCHEMA_V3 = List.of(
            "CREATE TABLE IF NOT EXISTS traffic_attribution_decisions (" +
                    "measurement_key TEXT PRIMARY KEY NOT NULL, source_id TEXT NOT NULL, " +
                    "source_reported_device_id TEXT, resolved_device_id TEXT, confidence TEXT NOT NULL, " +
                    "reason TEXT, evidence TEXT NOT NULL, evidence_at TEXT NOT NULL, " +
                    "network_id TEXT NOT NULL, segment_id TEXT NOT NULL, decided_at TEXT NOT NULL" +
                    ")",
            "CREATE INDEX IF NOT EXISTS idx_traffic_attribution_decisions_decided " +
                    "ON traffic_attribution_decisions(decided_at DESC)",
            "CREATE TABLE IF NOT EXISTS traffic_source_selection_history (" +
                    "selection_id INTEGER PRIMARY KEY AUTOINCREMENT, domain_id TEXT NOT NULL, direction TEXT NOT NULL, " +
                    "selected_source_id TEXT, selection_reason TEXT NOT NULL, valid_from TEXT NOT NULL, " +
                    "valid_until TEXT NOT NULL, rejected_sources TEXT NOT NULL, decided_at TEXT NOT NULL" +
                    ")",
            "CREATE INDEX IF NOT EXISTS idx_traffic_source_selection_domain " +
                    "ON traffic_source_selection_history(domain_id, decided_at DESC)"
    );

    private static final List<String> TRAFFIC_SCHEMA_V4 = List.of(
            "ALTER TABLE traffic_attribution_decisions ADD COLUMN decided_epoch_second INTEGER",
            "ALTER TABLE traffic_attribution_decisions ADD COLUMN decided_nano INTEGER",
            "ALTER TABLE traffic_source_selection_history ADD COLUMN decided_epoch_second INTEGER",
            "ALTER TABLE traffic_source_selection_history ADD COLUMN decided_nano INTEGER"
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
            migrateTrafficSchema(connection);
        }
    }

    /** Applies additive traffic migrations tracked by {@code PRAGMA user_version}. */
    private void migrateTrafficSchema(Connection connection) throws SQLException {
        int version = schemaVersion(connection);
        if (version >= TRAFFIC_SCHEMA_VERSION) {
            return;
        }
        boolean previousAutoCommit = connection.getAutoCommit();
        connection.setAutoCommit(false);
        try {
            if (version < 1) for (String sql : TRAFFIC_SCHEMA_V1) {
                try (PreparedStatement statement = connection.prepareStatement(sql)) {
                    statement.execute();
                }
            }
            if (version < 2) for (String sql : TRAFFIC_SCHEMA_V2) {
                try (PreparedStatement statement = connection.prepareStatement(sql)) { statement.execute(); }
            }
            if (version < 3) for (String sql : TRAFFIC_SCHEMA_V3) {
                try (PreparedStatement statement = connection.prepareStatement(sql)) { statement.execute(); }
            }
            if (version < 4) {
                for (String sql : TRAFFIC_SCHEMA_V4) {
                    try (PreparedStatement statement = connection.prepareStatement(sql)) { statement.execute(); }
                }
                backfillAuditTimestamps(connection);
                try (PreparedStatement statement = connection.prepareStatement(
                        "CREATE INDEX IF NOT EXISTS idx_traffic_attribution_decisions_decided_numeric " +
                                "ON traffic_attribution_decisions(decided_epoch_second DESC, decided_nano DESC, measurement_key DESC)")) {
                    statement.execute();
                }
                try (PreparedStatement statement = connection.prepareStatement(
                        "CREATE INDEX IF NOT EXISTS idx_traffic_source_selection_decided_numeric " +
                                "ON traffic_source_selection_history(domain_id, decided_epoch_second DESC, decided_nano DESC, selection_id DESC)")) {
                    statement.execute();
                }
            }
            try (PreparedStatement statement = connection.prepareStatement(
                    "PRAGMA user_version = " + TRAFFIC_SCHEMA_VERSION)) {
                statement.execute();
            }
            connection.commit();
        } catch (SQLException exception) {
            connection.rollback();
            throw exception;
        } finally {
            connection.setAutoCommit(previousAutoCommit);
        }
    }

    private static void backfillAuditTimestamps(Connection connection) throws SQLException {
        try (PreparedStatement read = connection.prepareStatement(
                "SELECT measurement_key, decided_at FROM traffic_attribution_decisions");
             ResultSet rows = read.executeQuery();
             PreparedStatement update = connection.prepareStatement(
                     "UPDATE traffic_attribution_decisions SET decided_epoch_second = ?, decided_nano = ? " +
                             "WHERE measurement_key = ?")) {
            while (rows.next()) {
                Instant timestamp = Instant.parse(rows.getString("decided_at"));
                update.setLong(1, timestamp.getEpochSecond());
                update.setInt(2, timestamp.getNano());
                update.setString(3, rows.getString("measurement_key"));
                update.addBatch();
            }
            update.executeBatch();
        }
        try (PreparedStatement read = connection.prepareStatement(
                "SELECT selection_id, decided_at FROM traffic_source_selection_history");
             ResultSet rows = read.executeQuery();
             PreparedStatement update = connection.prepareStatement(
                     "UPDATE traffic_source_selection_history SET decided_epoch_second = ?, decided_nano = ? " +
                             "WHERE selection_id = ?")) {
            while (rows.next()) {
                Instant timestamp = Instant.parse(rows.getString("decided_at"));
                update.setLong(1, timestamp.getEpochSecond());
                update.setInt(2, timestamp.getNano());
                update.setLong(3, rows.getLong("selection_id"));
                update.addBatch();
            }
            update.executeBatch();
        }
    }

    /** Current schema version stored in the SQLite database header. */
    public int schemaVersion() throws SQLException {
        try (Connection connection = getConnection()) {
            return schemaVersion(connection);
        }
    }

    private static int schemaVersion(Connection connection) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("PRAGMA user_version");
             java.sql.ResultSet resultSet = statement.executeQuery()) {
            return resultSet.next() ? resultSet.getInt(1) : 0;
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
