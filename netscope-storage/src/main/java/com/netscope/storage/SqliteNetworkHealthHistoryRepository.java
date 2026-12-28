package com.netscope.storage;

import com.netscope.monitoring.DnsHealthMeasurement;
import com.netscope.monitoring.HealthStatus;
import com.netscope.monitoring.LatencyMeasurement;
import com.netscope.monitoring.NetworkHealthAssessment;
import com.netscope.monitoring.NetworkHealthHistoryRepository;
import com.netscope.monitoring.NetworkHealthSnapshot;
import com.netscope.monitoring.NetworkQuality;
import com.netscope.monitoring.NetworkQualityAssessment;
import com.netscope.monitoring.PacketLossMeasurement;
import com.netscope.monitoring.StoredNetworkHealthSnapshot;

import java.io.IOException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** SQLite history repository for combined network health snapshots. */
public final class SqliteNetworkHealthHistoryRepository
        implements NetworkHealthHistoryRepository {

    private static final int MAX_HISTORY_LIMIT = 1_000;
    private final DatabaseInitializer databaseInitializer;

    public SqliteNetworkHealthHistoryRepository() throws IOException, SQLException {
        this(new DatabaseInitializer());
    }

    public SqliteNetworkHealthHistoryRepository(DatabaseInitializer databaseInitializer)
            throws IOException, SQLException {
        this.databaseInitializer = Objects.requireNonNull(
                databaseInitializer, "databaseInitializer");
        this.databaseInitializer.initialize();
    }

    @Override
    public synchronized long save(
            NetworkHealthSnapshot snapshot, NetworkHealthAssessment assessment) {
        Objects.requireNonNull(snapshot, "snapshot");
        Objects.requireNonNull(assessment, "assessment");
        if (!snapshot.measuredAt().equals(assessment.assessedAt())) {
            throw new IllegalArgumentException("assessment timestamp must match snapshot timestamp");
        }

        try (Connection connection = databaseInitializer.getConnection()) {
            connection.setAutoCommit(false);
            try {
                long id = insertSnapshot(connection, snapshot, assessment);
                insertDnsFailures(connection, id, snapshot.dnsMeasurement());
                insertAssessmentItems(connection, id, "CONDITION", assessment.conditions());
                insertAssessmentItems(connection, id, "CONTRIBUTION",
                        assessment.contributingMeasurements());
                insertAssessmentItems(connection, id, "QUALITY_FINDING",
                        snapshot.networkQuality().findings());
                connection.commit();
                return id;
            } catch (SQLException | RuntimeException exception) {
                rollback(connection, exception);
                throw exception;
            }
        } catch (SQLException exception) {
            throw new IllegalStateException("Unable to save network health snapshot", exception);
        }
    }

    @Override
    public synchronized Optional<StoredNetworkHealthSnapshot> findLatest() {
        List<StoredNetworkHealthSnapshot> found = query(
                "SELECT * FROM network_health_snapshots "
                        + "ORDER BY measured_epoch_second DESC, measured_nano DESC, id DESC LIMIT 1",
                statement -> { });
        return found.stream().findFirst();
    }

    @Override
    public synchronized List<StoredNetworkHealthSnapshot> findRecent(int limit) {
        validateLimit(limit);
        return query("SELECT * FROM network_health_snapshots "
                        + "ORDER BY measured_epoch_second DESC, measured_nano DESC, id DESC LIMIT ?",
                statement -> statement.setInt(1, limit));
    }

    @Override
    public synchronized List<StoredNetworkHealthSnapshot> findBetween(
            Instant fromInclusive, Instant toExclusive, int limit) {
        Objects.requireNonNull(fromInclusive, "fromInclusive");
        Objects.requireNonNull(toExclusive, "toExclusive");
        validateLimit(limit);
        if (!fromInclusive.isBefore(toExclusive)) {
            throw new IllegalArgumentException("fromInclusive must be earlier than toExclusive");
        }
        return query("SELECT * FROM network_health_snapshots WHERE "
                        + "(measured_epoch_second > ? OR (measured_epoch_second = ? AND measured_nano >= ?)) "
                        + "AND (measured_epoch_second < ? OR (measured_epoch_second = ? AND measured_nano < ?)) "
                        + "ORDER BY measured_epoch_second DESC, measured_nano DESC, id DESC LIMIT ?",
                statement -> {
                    statement.setLong(1, fromInclusive.getEpochSecond());
                    statement.setLong(2, fromInclusive.getEpochSecond());
                    statement.setInt(3, fromInclusive.getNano());
                    statement.setLong(4, toExclusive.getEpochSecond());
                    statement.setLong(5, toExclusive.getEpochSecond());
                    statement.setInt(6, toExclusive.getNano());
                    statement.setInt(7, limit);
                });
    }

    private long insertSnapshot(
            Connection connection, NetworkHealthSnapshot snapshot,
            NetworkHealthAssessment assessment) throws SQLException {
        List<Object> values = new ArrayList<>();
        Instant measuredAt = snapshot.measuredAt();
        values.add(measuredAt.toString());
        values.add(measuredAt.getEpochSecond());
        values.add(measuredAt.getNano());
        values.add(assessment.status().name());
        values.add(snapshot.gatewayStatus().name());
        values.add(snapshot.internetStatus().name());
        values.add(snapshot.dnsStatus().name());
        values.add(snapshot.networkQuality().quality().name());
        appendLatency(values, snapshot.gatewayLatency());
        appendLatency(values, snapshot.internetLatency());
        appendLatency(values, snapshot.dnsLatency());
        appendLoss(values, snapshot.gatewayPacketLoss());
        appendLoss(values, snapshot.internetPacketLoss());
        DnsHealthMeasurement dns = snapshot.dnsMeasurement().orElse(null);
        values.add(dns == null ? 0 : 1);
        values.add(dns == null ? null : dns.measuredAt().toString());
        values.add(dns == null ? 0 : dns.totalQueries());
        values.add(dns == null ? 0 : dns.successfulQueries());
        values.add(dns == null ? 0 : dns.failedQueries());
        values.add(assessment.summary());
        values.add(assessment.assessedAt().toString());
        values.add(assessment.assessedAt().getEpochSecond());
        values.add(assessment.assessedAt().getNano());

        String sql = "INSERT INTO network_health_snapshots ("
                + "measured_at, measured_epoch_second, measured_nano, overall_status, gateway_status, "
                + "internet_status, dns_status, network_quality_status, "
                + "gateway_latency_target, gateway_latency_min, gateway_latency_avg, gateway_latency_max, gateway_latency_samples, gateway_latency_measured_at, "
                + "internet_latency_target, internet_latency_min, internet_latency_avg, internet_latency_max, internet_latency_samples, internet_latency_measured_at, "
                + "dns_latency_target, dns_latency_min, dns_latency_avg, dns_latency_max, dns_latency_samples, dns_latency_measured_at, "
                + "gateway_loss_target, gateway_loss_total, gateway_loss_successful, gateway_loss_failed, gateway_loss_percent, gateway_loss_measured_at, "
                + "internet_loss_target, internet_loss_total, internet_loss_successful, internet_loss_failed, internet_loss_percent, internet_loss_measured_at, "
                + "dns_measurement_present, dns_measured_at, dns_total_queries, dns_successful_queries, dns_failed_queries, assessment_summary, assessed_at, assessed_epoch_second, assessed_nano"
                + ") VALUES (" + "?,".repeat(values.size() - 1) + "?)";
        try (PreparedStatement statement = connection.prepareStatement(
                sql, Statement.RETURN_GENERATED_KEYS)) {
            for (int i = 0; i < values.size(); i++) {
                Object value = values.get(i);
                if (value == null) {
                    statement.setNull(i + 1, Types.NULL);
                } else {
                    statement.setObject(i + 1, value);
                }
            }
            statement.executeUpdate();
            try (ResultSet keys = statement.getGeneratedKeys()) {
                if (!keys.next()) {
                    throw new SQLException("SQLite did not return health snapshot id");
                }
                return keys.getLong(1);
            }
        }
    }

    private void appendLatency(List<Object> values, Optional<LatencyMeasurement> optional) {
        if (optional.isEmpty()) {
            for (int i = 0; i < 6; i++) values.add(null);
            return;
        }
        LatencyMeasurement value = optional.orElseThrow();
        values.add(value.target());
        values.add(value.minimumMillis());
        values.add(value.averageMillis());
        values.add(value.maximumMillis());
        values.add(value.sampleCount());
        values.add(value.measuredAt().toString());
    }

    private void appendLoss(List<Object> values, Optional<PacketLossMeasurement> optional) {
        if (optional.isEmpty()) {
            for (int i = 0; i < 6; i++) values.add(null);
            return;
        }
        PacketLossMeasurement value = optional.orElseThrow();
        values.add(value.target());
        values.add(value.totalProbes());
        values.add(value.successfulProbes());
        values.add(value.failedProbes());
        values.add(value.lossPercentage());
        values.add(value.measuredAt().toString());
    }

    private void insertDnsFailures(
            Connection connection, long id, Optional<DnsHealthMeasurement> measurement)
            throws SQLException {
        if (measurement.isEmpty()) return;
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO network_health_dns_failures(snapshot_id, ordinal, hostname) VALUES (?, ?, ?)")) {
            List<String> hostnames = measurement.orElseThrow().failedHostnames();
            for (int i = 0; i < hostnames.size(); i++) {
                statement.setLong(1, id);
                statement.setInt(2, i);
                statement.setString(3, hostnames.get(i));
                statement.addBatch();
            }
            statement.executeBatch();
        }
    }

    private void insertAssessmentItems(
            Connection connection, long id, String type, List<String> items) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO network_health_assessment_items(snapshot_id, item_type, ordinal, item_text) "
                        + "VALUES (?, ?, ?, ?)")) {
            for (int i = 0; i < items.size(); i++) {
                statement.setLong(1, id);
                statement.setString(2, type);
                statement.setInt(3, i);
                statement.setString(4, items.get(i));
                statement.addBatch();
            }
            statement.executeBatch();
        }
    }

    private List<StoredNetworkHealthSnapshot> query(String sql, Binder binder) {
        try (Connection connection = databaseInitializer.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            binder.bind(statement);
            try (ResultSet results = statement.executeQuery()) {
                List<StoredNetworkHealthSnapshot> snapshots = new ArrayList<>();
                while (results.next()) snapshots.add(readSnapshot(connection, results));
                return List.copyOf(snapshots);
            }
        } catch (SQLException exception) {
            throw new IllegalStateException("Unable to retrieve network health history", exception);
        }
    }

    private StoredNetworkHealthSnapshot readSnapshot(Connection connection, ResultSet row)
            throws SQLException {
        long id = row.getLong("id");
        Instant measuredAt = Instant.parse(row.getString("measured_at"));
        Optional<LatencyMeasurement> gatewayLatency = readLatency(row, "gateway_latency");
        Optional<LatencyMeasurement> internetLatency = readLatency(row, "internet_latency");
        Optional<LatencyMeasurement> dnsLatency = readLatency(row, "dns_latency");
        Optional<PacketLossMeasurement> gatewayLoss = readLoss(row, "gateway_loss");
        Optional<PacketLossMeasurement> internetLoss = readLoss(row, "internet_loss");
        Optional<DnsHealthMeasurement> dns = readDns(connection, id, row, dnsLatency);
        NetworkHealthSnapshot snapshot = new NetworkHealthSnapshot(
                HealthStatus.valueOf(row.getString("gateway_status")),
                HealthStatus.valueOf(row.getString("internet_status")), dns,
                gatewayLatency, internetLatency, gatewayLoss, internetLoss,
                new NetworkQualityAssessment(NetworkQuality.valueOf(
                        row.getString("network_quality_status")),
                        readItems(connection, id, "QUALITY_FINDING")), measuredAt);
        NetworkHealthAssessment assessment = new NetworkHealthAssessment(
                HealthStatus.valueOf(row.getString("overall_status")),
                row.getString("assessment_summary"), readItems(connection, id, "CONDITION"),
                readItems(connection, id, "CONTRIBUTION"), Instant.parse(row.getString("assessed_at")));
        return new StoredNetworkHealthSnapshot(id, snapshot, assessment);
    }

    private Optional<LatencyMeasurement> readLatency(ResultSet row, String prefix)
            throws SQLException {
        String target = row.getString(prefix + "_target");
        if (target == null) return Optional.empty();
        return Optional.of(new LatencyMeasurement(target, row.getDouble(prefix + "_min"),
                row.getDouble(prefix + "_avg"), row.getDouble(prefix + "_max"),
                row.getInt(prefix + "_samples"), Instant.parse(row.getString(prefix + "_measured_at"))));
    }

    private Optional<PacketLossMeasurement> readLoss(ResultSet row, String prefix)
            throws SQLException {
        String target = row.getString(prefix + "_target");
        if (target == null) return Optional.empty();
        return Optional.of(new PacketLossMeasurement(target, row.getInt(prefix + "_total"),
                row.getInt(prefix + "_successful"), row.getInt(prefix + "_failed"),
                row.getDouble(prefix + "_percent"), Instant.parse(row.getString(prefix + "_measured_at"))));
    }

    private Optional<DnsHealthMeasurement> readDns(
            Connection connection, long id, ResultSet row,
            Optional<LatencyMeasurement> latency) throws SQLException {
        int total = row.getInt("dns_total_queries");
        int success = row.getInt("dns_successful_queries");
        int failed = row.getInt("dns_failed_queries");
        String status = row.getString("dns_status");
        if (status == null || row.getInt("dns_measurement_present") == 0) return Optional.empty();
        Instant at = Instant.parse(row.getString("dns_measured_at"));
        List<String> failedHostnames = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT hostname FROM network_health_dns_failures WHERE snapshot_id = ? ORDER BY ordinal")) {
            statement.setLong(1, id);
            try (ResultSet names = statement.executeQuery()) {
                while (names.next()) failedHostnames.add(names.getString(1));
            }
        }
        return Optional.of(new DnsHealthMeasurement(HealthStatus.valueOf(status), total,
                success, failed, failedHostnames, latency, at));
    }

    private List<String> readItems(Connection connection, long id, String type) throws SQLException {
        List<String> items = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT item_text FROM network_health_assessment_items "
                        + "WHERE snapshot_id = ? AND item_type = ? ORDER BY ordinal")) {
            statement.setLong(1, id);
            statement.setString(2, type);
            try (ResultSet results = statement.executeQuery()) {
                while (results.next()) items.add(results.getString(1));
            }
        }
        return List.copyOf(items);
    }

    private void validateLimit(int limit) {
        if (limit < 1 || limit > MAX_HISTORY_LIMIT) {
            throw new IllegalArgumentException("limit must be between 1 and " + MAX_HISTORY_LIMIT);
        }
    }

    private void rollback(Connection connection, Exception original) {
        try {
            connection.rollback();
        } catch (SQLException rollbackFailure) {
            original.addSuppressed(rollbackFailure);
        }
    }

    @FunctionalInterface
    private interface Binder {
        void bind(PreparedStatement statement) throws SQLException;
    }
}
