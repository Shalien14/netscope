package com.netscope.storage;

import com.netscope.monitoring.DiagnosticCategory;
import com.netscope.monitoring.DiagnosticConfidence;
import com.netscope.monitoring.DiagnosticEvidence;
import com.netscope.monitoring.DiagnosticFinding;
import com.netscope.monitoring.DiagnosticHistoryRepository;
import com.netscope.monitoring.DiagnosticReport;
import com.netscope.monitoring.DiagnosticSeverity;
import com.netscope.monitoring.StoredDiagnosticReport;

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

/** SQLite-backed Sentinel report history. Each report and all of its details commit atomically. */
public final class SqliteDiagnosticHistoryRepository implements DiagnosticHistoryRepository {
    private static final int MAX_HISTORY_LIMIT = 1_000;
    private final DatabaseInitializer databaseInitializer;

    public SqliteDiagnosticHistoryRepository() throws IOException, SQLException {
        this(new DatabaseInitializer());
    }

    public SqliteDiagnosticHistoryRepository(DatabaseInitializer databaseInitializer)
            throws IOException, SQLException {
        this.databaseInitializer = Objects.requireNonNull(databaseInitializer, "databaseInitializer");
        this.databaseInitializer.initialize();
    }

    @Override
    public synchronized long save(DiagnosticReport report) {
        Objects.requireNonNull(report, "report");
        try (Connection connection = databaseInitializer.getConnection()) {
            connection.setAutoCommit(false);
            try {
                long reportId = insertReport(connection, report);
                for (int i = 0; i < report.findings().size(); i++) {
                    DiagnosticFinding finding = report.findings().get(i);
                    insertFinding(connection, reportId, i, finding);
                    insertEvidence(connection, reportId, i, finding.supportingEvidence());
                }
                connection.commit();
                return reportId;
            } catch (SQLException | RuntimeException exception) {
                rollback(connection, exception);
                throw exception;
            }
        } catch (SQLException exception) {
            throw new IllegalStateException("Unable to save Sentinel diagnostic report", exception);
        }
    }

    @Override
    public synchronized Optional<StoredDiagnosticReport> findLatest() {
        return queryReports("SELECT id, summary, generated_at FROM diagnostic_reports "
                + "ORDER BY generated_epoch_second DESC, generated_nano DESC, id DESC LIMIT 1", 0)
                .stream().findFirst();
    }

    @Override
    public synchronized List<StoredDiagnosticReport> findRecent(int limit) {
        validateLimit(limit);
        return queryReports("SELECT id, summary, generated_at FROM diagnostic_reports "
                + "ORDER BY generated_epoch_second DESC, generated_nano DESC, id DESC LIMIT ?", limit);
    }

    @Override
    public synchronized Optional<StoredDiagnosticReport> findById(long id) {
        if (id <= 0) throw new IllegalArgumentException("id must be positive");
        return queryReports("SELECT id, summary, generated_at FROM diagnostic_reports WHERE id = ?", id)
                .stream().findFirst();
    }

    private long insertReport(Connection connection, DiagnosticReport report) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO diagnostic_reports(summary, generated_at, generated_epoch_second, generated_nano) "
                        + "VALUES (?, ?, ?, ?)", Statement.RETURN_GENERATED_KEYS)) {
            statement.setString(1, report.summary());
            statement.setString(2, report.generatedAt().toString());
            statement.setLong(3, report.generatedAt().getEpochSecond());
            statement.setInt(4, report.generatedAt().getNano());
            statement.executeUpdate();
            try (ResultSet keys = statement.getGeneratedKeys()) {
                if (!keys.next()) throw new SQLException("SQLite did not return diagnostic report id");
                return keys.getLong(1);
            }
        }
    }

    private void insertFinding(Connection connection, long reportId, int ordinal,
                               DiagnosticFinding finding) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO diagnostic_findings(report_id, ordinal, finding_id, category, severity, "
                        + "confidence, title, explanation, recommended_next_action, detected_at, "
                        + "detected_epoch_second, detected_nano) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
            statement.setLong(1, reportId);
            statement.setInt(2, ordinal);
            statement.setString(3, finding.id());
            statement.setString(4, finding.category().name());
            statement.setString(5, finding.severity().name());
            statement.setString(6, finding.confidence().name());
            statement.setString(7, finding.title());
            statement.setString(8, finding.explanation());
            statement.setString(9, finding.recommendedNextAction());
            statement.setString(10, finding.detectedAt().toString());
            statement.setLong(11, finding.detectedAt().getEpochSecond());
            statement.setInt(12, finding.detectedAt().getNano());
            statement.executeUpdate();
        }
    }

    private void insertEvidence(Connection connection, long reportId, int findingOrdinal,
                                List<DiagnosticEvidence> evidence) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO diagnostic_evidence(report_id, finding_ordinal, ordinal, source, "
                        + "observation, observed_at, observed_epoch_second, observed_nano) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?)")) {
            for (int i = 0; i < evidence.size(); i++) {
                DiagnosticEvidence item = evidence.get(i);
                statement.setLong(1, reportId);
                statement.setInt(2, findingOrdinal);
                statement.setInt(3, i);
                statement.setString(4, item.source());
                statement.setString(5, item.observation());
                if (item.observedAt().isPresent()) {
                    Instant observedAt = item.observedAt().orElseThrow();
                    statement.setString(6, observedAt.toString());
                    statement.setLong(7, observedAt.getEpochSecond());
                    statement.setInt(8, observedAt.getNano());
                } else {
                    statement.setNull(6, Types.VARCHAR);
                    statement.setNull(7, Types.BIGINT);
                    statement.setNull(8, Types.INTEGER);
                }
                statement.addBatch();
            }
            statement.executeBatch();
        }
    }

    private List<StoredDiagnosticReport> queryReports(String sql, long parameter) {
        List<StoredDiagnosticReport> results = new ArrayList<>();
        try (Connection connection = databaseInitializer.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            if (sql.contains("LIMIT ?")) statement.setInt(1, Math.toIntExact(parameter));
            else if (sql.contains("WHERE id = ?")) statement.setLong(1, parameter);
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    long id = rows.getLong("id");
                    Instant generatedAt = parseInstant(rows.getString("generated_at"));
                    List<DiagnosticFinding> findings = loadFindings(connection, id);
                    results.add(new StoredDiagnosticReport(id,
                            new DiagnosticReport(rows.getString("summary"), findings, generatedAt)));
                }
            }
            return List.copyOf(results);
        } catch (SQLException | RuntimeException exception) {
            if (exception instanceof IllegalStateException stateException) throw stateException;
            throw new IllegalStateException("Unable to load Sentinel diagnostic history", exception);
        }
    }

    private List<DiagnosticFinding> loadFindings(Connection connection, long reportId)
            throws SQLException {
        List<DiagnosticFinding> findings = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT ordinal, finding_id, category, severity, confidence, title, explanation, "
                        + "recommended_next_action, detected_at FROM diagnostic_findings "
                        + "WHERE report_id = ? ORDER BY ordinal ASC")) {
            statement.setLong(1, reportId);
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    int ordinal = rows.getInt("ordinal");
                    findings.add(new DiagnosticFinding(
                            rows.getString("finding_id"), enumValue(DiagnosticCategory.class, rows.getString("category")),
                            enumValue(DiagnosticSeverity.class, rows.getString("severity")),
                            enumValue(DiagnosticConfidence.class, rows.getString("confidence")),
                            rows.getString("title"), rows.getString("explanation"),
                            loadEvidence(connection, reportId, ordinal),
                            rows.getString("recommended_next_action"), parseInstant(rows.getString("detected_at"))));
                }
            }
        }
        return List.copyOf(findings);
    }

    private List<DiagnosticEvidence> loadEvidence(Connection connection, long reportId,
                                                  int findingOrdinal) throws SQLException {
        List<DiagnosticEvidence> evidence = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT source, observation, observed_at FROM diagnostic_evidence "
                        + "WHERE report_id = ? AND finding_ordinal = ? ORDER BY ordinal ASC")) {
            statement.setLong(1, reportId);
            statement.setInt(2, findingOrdinal);
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    String observedAt = rows.getString("observed_at");
                    evidence.add(new DiagnosticEvidence(rows.getString("source"),
                            rows.getString("observation"), Optional.ofNullable(observedAt)
                            .map(SqliteDiagnosticHistoryRepository::parseInstant)));
                }
            }
        }
        return List.copyOf(evidence);
    }

    private static Instant parseInstant(String value) {
        try {
            return Instant.parse(value);
        } catch (RuntimeException exception) {
            throw new IllegalStateException("Malformed timestamp in Sentinel history", exception);
        }
    }

    private static <E extends Enum<E>> E enumValue(Class<E> type, String value) {
        try {
            return Enum.valueOf(type, value);
        } catch (RuntimeException exception) {
            throw new IllegalStateException("Malformed " + type.getSimpleName()
                    + " value in Sentinel history: " + value, exception);
        }
    }

    private static void validateLimit(int limit) {
        if (limit < 1 || limit > MAX_HISTORY_LIMIT) {
            throw new IllegalArgumentException("limit must be between 1 and " + MAX_HISTORY_LIMIT);
        }
    }

    private static void rollback(Connection connection, Exception original) {
        try {
            connection.rollback();
        } catch (SQLException rollbackException) {
            original.addSuppressed(rollbackException);
        }
    }
}
