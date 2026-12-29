package com.netscope.storage;

import com.netscope.traffic.AccountingCommit;
import com.netscope.traffic.AttributionMethod;
import com.netscope.traffic.CounterWidth;
import com.netscope.traffic.TrafficAttributionConfidence;
import com.netscope.traffic.TrafficAttributionDecision;
import com.netscope.traffic.TrafficAttributionDecisionRepository;
import com.netscope.traffic.DeviceUsageSort;
import com.netscope.traffic.MeasurementConfidence;
import com.netscope.traffic.TrafficAccountingRepository;
import com.netscope.traffic.TrafficAddressBinding;
import com.netscope.traffic.TrafficAggregate;
import com.netscope.traffic.TrafficCounterCheckpoint;
import com.netscope.traffic.TrafficCounterDirection;
import com.netscope.traffic.TrafficConfidenceBucket;
import com.netscope.traffic.TrafficDeviceUsage;
import com.netscope.traffic.TrafficIntervalMeasurement;
import com.netscope.traffic.TrafficMeasurementScope;
import com.netscope.traffic.TrafficQueryRepository;
import com.netscope.traffic.TrafficRepository;
import com.netscope.traffic.TrafficRollupBucket;
import com.netscope.traffic.TrafficSource;
import com.netscope.traffic.TrafficSourceCapabilities;
import com.netscope.traffic.TrafficSourceHealth;
import com.netscope.traffic.TrafficSourceScope;
import com.netscope.traffic.TrafficSourceState;
import com.netscope.traffic.TrafficSourceSelectionDecision;
import com.netscope.traffic.TrafficSourceSelectionRejection;
import com.netscope.traffic.TrafficSourceSelectionRepository;
import com.netscope.traffic.TrafficSourceStatus;
import com.netscope.traffic.TrafficSourceType;
import com.netscope.traffic.TrafficUnattributedBreakdown;
import com.netscope.traffic.TrafficUnattributedMeasurement;
import com.netscope.traffic.TrafficUnattributedReason;
import com.netscope.traffic.TrafficUsageAggregator;
import com.netscope.traffic.TrafficValueKind;
import com.netscope.traffic.UnattributedBreakdownDimension;

import java.io.IOException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/**
 * SQLite implementation of the traffic accounting and query repositories.
 *
 * <p>Writes are transactional and idempotent: raw interval rows are keyed uniquely, and hourly
 * rollups are only incremented when a raw row is actually inserted. Existing device, health, and
 * Sentinel tables are read only (the device registry is queried for known device IDs).</p>
 */
public final class SqliteTrafficRepository
        implements TrafficRepository, TrafficAccountingRepository, TrafficQueryRepository,
        TrafficAttributionDecisionRepository, TrafficSourceSelectionRepository {

    private final DatabaseInitializer databaseInitializer;

    public SqliteTrafficRepository() throws IOException, SQLException {
        this(new DatabaseInitializer());
    }

    public SqliteTrafficRepository(DatabaseInitializer databaseInitializer)
            throws IOException, SQLException {
        this.databaseInitializer = Objects.requireNonNull(databaseInitializer, "databaseInitializer");
        this.databaseInitializer.initialize();
    }

    // ------------------------------------------------------------------ sources

    @Override
    public synchronized void saveSourceState(TrafficSource source, TrafficSourceHealth health, Instant seenAt) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(health, "health");
        Objects.requireNonNull(seenAt, "seenAt");
        String sql = "INSERT INTO traffic_sources (" +
                "source_id, source_type, source_scope, display_name, platform, description, " +
                "per_device, directional, ipv6, cumulative_counters, requires_elevated_privileges, " +
                "status, detail, last_attempt_at, last_attempt_epoch_second, last_attempt_nano, " +
                "last_success_at, last_success_epoch_second, last_success_nano, first_seen_at, last_seen_at" +
                ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) " +
                "ON CONFLICT(source_id) DO UPDATE SET " +
                "source_type = excluded.source_type, source_scope = excluded.source_scope, " +
                "display_name = excluded.display_name, platform = excluded.platform, " +
                "description = excluded.description, per_device = excluded.per_device, " +
                "directional = excluded.directional, ipv6 = excluded.ipv6, " +
                "cumulative_counters = excluded.cumulative_counters, " +
                "requires_elevated_privileges = excluded.requires_elevated_privileges, " +
                "status = excluded.status, detail = excluded.detail, " +
                "last_attempt_at = excluded.last_attempt_at, " +
                "last_attempt_epoch_second = excluded.last_attempt_epoch_second, " +
                "last_attempt_nano = excluded.last_attempt_nano, " +
                "last_success_at = COALESCE(excluded.last_success_at, traffic_sources.last_success_at), " +
                "last_success_epoch_second = COALESCE(excluded.last_success_epoch_second, traffic_sources.last_success_epoch_second), " +
                "last_success_nano = COALESCE(excluded.last_success_nano, traffic_sources.last_success_nano), " +
                "last_seen_at = excluded.last_seen_at";
        try (Connection connection = databaseInitializer.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            TrafficSourceCapabilities capabilities = source.capabilities();
            int index = 1;
            statement.setString(index++, source.sourceId());
            statement.setString(index++, source.type().name());
            statement.setString(index++, source.scope().name());
            statement.setString(index++, source.displayName());
            statement.setString(index++, source.platform());
            statement.setString(index++, source.description());
            statement.setInt(index++, capabilities.perDevice() ? 1 : 0);
            statement.setInt(index++, capabilities.directional() ? 1 : 0);
            statement.setInt(index++, capabilities.ipv6() ? 1 : 0);
            statement.setInt(index++, capabilities.cumulativeCounters() ? 1 : 0);
            statement.setInt(index++, capabilities.requiresElevatedPrivileges() ? 1 : 0);
            statement.setString(index++, health.status().name());
            statement.setString(index++, health.detail());
            index = setInstant(statement, index, health.lastAttemptAt());
            if (health.lastSuccessAt() == null) {
                statement.setNull(index++, Types.VARCHAR);
                statement.setNull(index++, Types.INTEGER);
                statement.setNull(index++, Types.INTEGER);
            } else {
                index = setInstant(statement, index, health.lastSuccessAt());
            }
            statement.setString(index++, seenAt.toString());
            statement.setString(index, seenAt.toString());
            statement.executeUpdate();
        } catch (SQLException exception) {
            throw new IllegalStateException("Unable to save traffic source state", exception);
        }
    }

    @Override
    public synchronized List<TrafficSourceState> findSourceStates() {
        String sql = "SELECT source_id, source_type, source_scope, display_name, platform, description, " +
                "per_device, directional, ipv6, cumulative_counters, requires_elevated_privileges, " +
                "status, detail, last_attempt_at, last_attempt_epoch_second, last_attempt_nano, " +
                "last_success_at, first_seen_at, last_seen_at FROM traffic_sources ORDER BY source_scope, source_id";
        try (Connection connection = databaseInitializer.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql);
             ResultSet results = statement.executeQuery()) {
            List<TrafficSourceState> states = new ArrayList<>();
            while (results.next()) {
                TrafficSource source = new TrafficSource(
                        results.getString("source_id"),
                        TrafficSourceType.valueOf(results.getString("source_type")),
                        TrafficSourceScope.valueOf(results.getString("source_scope")),
                        results.getString("display_name"),
                        results.getString("platform"),
                        results.getString("description"),
                        new TrafficSourceCapabilities(
                                results.getInt("per_device") != 0,
                                results.getInt("directional") != 0,
                                results.getInt("ipv6") != 0,
                                results.getInt("cumulative_counters") != 0,
                                results.getInt("requires_elevated_privileges") != 0));
                String lastSuccessText = results.getString("last_success_at");
                Instant lastSuccess = lastSuccessText == null ? null : Instant.parse(lastSuccessText);
                TrafficSourceHealth health = new TrafficSourceHealth(
                        source.sourceId(),
                        TrafficSourceStatus.valueOf(results.getString("status")),
                        results.getString("detail"),
                        Instant.parse(results.getString("last_attempt_at")),
                        lastSuccess);
                states.add(new TrafficSourceState(source, health,
                        Instant.parse(results.getString("first_seen_at")),
                        Instant.parse(results.getString("last_seen_at"))));
            }
            return List.copyOf(states);
        } catch (SQLException exception) {
            throw new IllegalStateException("Unable to read traffic source states", exception);
        }
    }

    // ------------------------------------------------------------------ address bindings

    @Override
    public synchronized void closeAllOpenBindings(Instant at) {
        Objects.requireNonNull(at, "at");
        String sql = "UPDATE traffic_address_bindings SET valid_until = ?, " +
                "valid_until_epoch_second = ?, valid_until_nano = ? " +
                "WHERE valid_until_epoch_second IS NULL AND " +
                "(valid_from_epoch_second < ? OR (valid_from_epoch_second = ? AND valid_from_nano <= ?))";
        try (Connection connection = databaseInitializer.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            int index = setInstant(statement, 1, at);
            statement.setLong(index++, at.getEpochSecond());
            statement.setInt(index++, at.getNano());
            statement.setLong(index++, at.getEpochSecond());
            statement.setInt(index, at.getNano());
            statement.executeUpdate();
        } catch (SQLException exception) {
            throw new IllegalStateException("Unable to close open traffic bindings", exception);
        }
    }

    @Override
    public synchronized void saveBinding(TrafficAddressBinding binding) {
        Objects.requireNonNull(binding, "binding");
        String sql = "INSERT OR IGNORE INTO traffic_address_bindings (" +
                "device_id, ip_address, mac_address, attribution_method, confidence, source_id, raw_identity, " +
                "valid_from, valid_from_epoch_second, valid_from_nano, " +
                "valid_until, valid_until_epoch_second, valid_until_nano" +
                ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        try (Connection connection = databaseInitializer.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            int index = 1;
            statement.setString(index++, binding.deviceId().toString());
            statement.setString(index++, binding.ipAddress());
            statement.setString(index++, binding.macAddress());
            statement.setString(index++, binding.method().name());
            statement.setString(index++, binding.confidence().name());
            statement.setString(index++, binding.sourceId());
            statement.setString(index++, binding.rawIdentity());
            index = setInstant(statement, index, binding.validFrom());
            if (binding.validUntil() == null) {
                statement.setNull(index++, Types.VARCHAR);
                statement.setNull(index++, Types.INTEGER);
                statement.setNull(index, Types.INTEGER);
            } else {
                setInstant(statement, index, binding.validUntil());
            }
            statement.executeUpdate();
        } catch (SQLException exception) {
            throw new IllegalStateException("Unable to save traffic address binding", exception);
        }
    }

    @Override
    public synchronized List<TrafficAddressBinding> findBindingsCovering(
            Instant fromInclusive, Instant toInclusive) {
        Objects.requireNonNull(fromInclusive, "fromInclusive");
        Objects.requireNonNull(toInclusive, "toInclusive");
        String sql = "SELECT device_id, ip_address, mac_address, attribution_method, confidence, " +
                "source_id, raw_identity, valid_from, valid_until FROM traffic_address_bindings " +
                "WHERE (valid_from_epoch_second < ? OR (valid_from_epoch_second = ? AND valid_from_nano <= ?)) " +
                "AND (valid_until_epoch_second IS NULL OR valid_until_epoch_second > ? " +
                "OR (valid_until_epoch_second = ? AND valid_until_nano >= ?)) " +
                "ORDER BY binding_id";
        try (Connection connection = databaseInitializer.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            int index = 1;
            statement.setLong(index++, fromInclusive.getEpochSecond());
            statement.setLong(index++, fromInclusive.getEpochSecond());
            statement.setInt(index++, fromInclusive.getNano());
            statement.setLong(index++, toInclusive.getEpochSecond());
            statement.setLong(index++, toInclusive.getEpochSecond());
            statement.setInt(index, toInclusive.getNano());
            try (ResultSet results = statement.executeQuery()) {
                return readBindings(results);
            }
        } catch (SQLException exception) {
            throw new IllegalStateException("Unable to read covering traffic address bindings", exception);
        }
    }

    @Override
    public synchronized List<TrafficAddressBinding> findBindings() {
        String sql = "SELECT device_id, ip_address, mac_address, attribution_method, confidence, " +
                "source_id, raw_identity, valid_from, valid_until FROM traffic_address_bindings ORDER BY binding_id";
        try (Connection connection = databaseInitializer.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql);
             ResultSet results = statement.executeQuery()) {
            return readBindings(results);
        } catch (SQLException exception) {
            throw new IllegalStateException("Unable to read traffic address bindings", exception);
        }
    }

    private static List<TrafficAddressBinding> readBindings(ResultSet results) throws SQLException {
        List<TrafficAddressBinding> bindings = new ArrayList<>();
        while (results.next()) {
            String validUntil = results.getString("valid_until");
            bindings.add(new TrafficAddressBinding(
                    UUID.fromString(results.getString("device_id")),
                    results.getString("ip_address"),
                    results.getString("mac_address"),
                    AttributionMethod.valueOf(results.getString("attribution_method")),
                    MeasurementConfidence.valueOf(results.getString("confidence")),
                    results.getString("source_id"),
                    results.getString("raw_identity"),
                    Instant.parse(results.getString("valid_from")),
                    validUntil == null ? null : Instant.parse(validUntil)));
        }
        return List.copyOf(bindings);
    }

    // ------------------------------------------------------------------ attribution and source selection audit history

    @Override
    public synchronized void saveAttributionDecision(TrafficAttributionDecision decision) {
        Objects.requireNonNull(decision, "decision");
        String sql = "INSERT INTO traffic_attribution_decisions(" +
                "measurement_key, source_id, source_reported_device_id, resolved_device_id, confidence, reason, " +
                "evidence, evidence_at, network_id, segment_id, decided_at, decided_epoch_second, decided_nano) " +
                "VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?) " +
                "ON CONFLICT(measurement_key) DO UPDATE SET source_id=excluded.source_id, " +
                "source_reported_device_id=excluded.source_reported_device_id, resolved_device_id=excluded.resolved_device_id, " +
                "confidence=excluded.confidence, reason=excluded.reason, evidence=excluded.evidence, " +
                "evidence_at=excluded.evidence_at, network_id=excluded.network_id, segment_id=excluded.segment_id, " +
                "decided_at=excluded.decided_at, decided_epoch_second=excluded.decided_epoch_second, " +
                "decided_nano=excluded.decided_nano";
        try (Connection connection = databaseInitializer.getConnection(); PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, decision.measurementKey());
            statement.setString(2, decision.sourceId());
            statement.setString(3, decision.sourceReportedDeviceId());
            statement.setString(4, decision.resolvedDeviceId() == null ? null : decision.resolvedDeviceId().toString());
            statement.setString(5, decision.confidence().name());
            statement.setString(6, decision.reason() == null ? null : decision.reason().name());
            statement.setString(7, decision.evidence());
            statement.setString(8, decision.evidenceAt().toString());
            statement.setString(9, decision.networkId());
            statement.setString(10, decision.segmentId());
            statement.setString(11, decision.decidedAt().toString());
            statement.setLong(12, decision.decidedAt().getEpochSecond());
            statement.setInt(13, decision.decidedAt().getNano());
            statement.executeUpdate();
        } catch (SQLException exception) {
            throw new IllegalStateException("Unable to save traffic attribution decision", exception);
        }
    }

    @Override
    public synchronized Optional<TrafficAttributionDecision> findAttributionDecision(String measurementKey) {
        Objects.requireNonNull(measurementKey, "measurementKey");
        String sql = "SELECT * FROM traffic_attribution_decisions WHERE measurement_key = ?";
        try (Connection connection = databaseInitializer.getConnection(); PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, measurementKey);
            try (ResultSet results = statement.executeQuery()) {
                return results.next() ? Optional.of(readAttributionDecision(results)) : Optional.empty();
            }
        } catch (SQLException exception) {
            throw new IllegalStateException("Unable to read traffic attribution decision", exception);
        }
    }

    @Override
    public synchronized List<TrafficAttributionDecision> findRecentAttributionDecisions(int limit) {
        if (limit < 1 || limit > 1000) throw new IllegalArgumentException("limit must be between 1 and 1000");
        String sql = "SELECT * FROM traffic_attribution_decisions ORDER BY decided_epoch_second DESC, decided_nano DESC, " +
                "measurement_key DESC LIMIT ?";
        try (Connection connection = databaseInitializer.getConnection(); PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setInt(1, limit);
            try (ResultSet results = statement.executeQuery()) {
                List<TrafficAttributionDecision> decisions = new ArrayList<>();
                while (results.next()) decisions.add(readAttributionDecision(results));
                return List.copyOf(decisions);
            }
        } catch (SQLException exception) {
            throw new IllegalStateException("Unable to read traffic attribution decisions", exception);
        }
    }

    @Override
    public synchronized List<TrafficAttributionDecision> findAttributionDecisions(int page, int pageSize, Instant snapshotAt) {
        if (page < 1 || pageSize < 1 || snapshotAt == null) throw new IllegalArgumentException("invalid attribution page");
        long offset = (long) (page - 1) * pageSize;
        String sql = "SELECT * FROM traffic_attribution_decisions WHERE "
                + "(decided_epoch_second < ? OR (decided_epoch_second = ? AND decided_nano <= ?)) "
                + "ORDER BY decided_epoch_second DESC, decided_nano DESC, measurement_key DESC LIMIT ? OFFSET ?";
        try (Connection connection = databaseInitializer.getConnection(); PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, snapshotAt.getEpochSecond());
            statement.setLong(2, snapshotAt.getEpochSecond());
            statement.setInt(3, snapshotAt.getNano());
            statement.setInt(4, pageSize);
            statement.setLong(5, offset);
            try (ResultSet results = statement.executeQuery()) {
                List<TrafficAttributionDecision> decisions = new ArrayList<>();
                while (results.next()) decisions.add(readAttributionDecision(results));
                return List.copyOf(decisions);
            }
        } catch (SQLException exception) {
            throw new IllegalStateException("Unable to read paged traffic attribution decisions", exception);
        }
    }

    private static TrafficAttributionDecision readAttributionDecision(ResultSet results) throws SQLException {
        String reason = results.getString("reason");
        String resolved = results.getString("resolved_device_id");
        return new TrafficAttributionDecision(results.getString("measurement_key"), results.getString("source_id"),
                results.getString("source_reported_device_id"), resolved == null ? null : UUID.fromString(resolved),
                TrafficAttributionConfidence.valueOf(results.getString("confidence")),
                reason == null ? null : TrafficUnattributedReason.valueOf(reason), results.getString("evidence"),
                Instant.parse(results.getString("evidence_at")), results.getString("network_id"),
                results.getString("segment_id"), Instant.parse(results.getString("decided_at")));
    }

    @Override
    public synchronized void saveSourceSelection(TrafficSourceSelectionDecision decision) {
        Objects.requireNonNull(decision, "decision");
        String sql = "INSERT INTO traffic_source_selection_history(" +
                "domain_id, direction, selected_source_id, selection_reason, valid_from, valid_until, rejected_sources, " +
                "decided_at, decided_epoch_second, decided_nano) VALUES(?,?,?,?,?,?,?,?,?,?)";
        try (Connection connection = databaseInitializer.getConnection(); PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, decision.domainId());
            statement.setString(2, decision.direction().name());
            statement.setString(3, decision.selectedSourceId());
            statement.setString(4, decision.selectionReason());
            statement.setString(5, decision.validFrom().toString());
            statement.setString(6, decision.validUntil().toString());
            statement.setString(7, encodeRejections(decision.rejectedSources()));
            statement.setString(8, decision.decidedAt().toString());
            statement.setLong(9, decision.decidedAt().getEpochSecond());
            statement.setInt(10, decision.decidedAt().getNano());
            statement.executeUpdate();
        } catch (SQLException exception) {
            throw new IllegalStateException("Unable to save traffic source selection", exception);
        }
    }

    @Override
    public synchronized List<TrafficSourceSelectionDecision> findSourceSelectionHistory(String domainId, int limit) {
        Objects.requireNonNull(domainId, "domainId");
        if (limit < 1 || limit > 1000) throw new IllegalArgumentException("limit must be between 1 and 1000");
        String sql = "SELECT selection_id, domain_id, direction, selected_source_id, selection_reason, valid_from, valid_until, " +
                "rejected_sources, decided_at FROM traffic_source_selection_history WHERE domain_id = ? " +
                "ORDER BY decided_epoch_second DESC, decided_nano DESC, selection_id DESC LIMIT ?";
        try (Connection connection = databaseInitializer.getConnection(); PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, domainId);
            statement.setInt(2, limit);
            try (ResultSet results = statement.executeQuery()) {
                List<TrafficSourceSelectionDecision> decisions = new ArrayList<>();
                while (results.next()) decisions.add(new TrafficSourceSelectionDecision(
                        results.getLong("selection_id"),
                        results.getString("domain_id"), TrafficCounterDirection.valueOf(results.getString("direction")),
                        results.getString("selected_source_id"), results.getString("selection_reason"),
                        Instant.parse(results.getString("valid_from")), Instant.parse(results.getString("valid_until")),
                        decodeRejections(results.getString("rejected_sources")), Instant.parse(results.getString("decided_at"))));
                return List.copyOf(decisions);
            }
        } catch (SQLException exception) {
            throw new IllegalStateException("Unable to read traffic source selection history", exception);
        }
    }

    @Override
    public synchronized List<TrafficSourceSelectionDecision> findSourceSelectionHistory(
            String domainId, int page, int pageSize, Instant snapshotAt) {
        Objects.requireNonNull(domainId, "domainId");
        if (page < 1 || pageSize < 1 || snapshotAt == null) throw new IllegalArgumentException("invalid source-selection page");
        long offset = (long) (page - 1) * pageSize;
        String sql = "SELECT selection_id, domain_id, direction, selected_source_id, selection_reason, valid_from, valid_until, "
                + "rejected_sources, decided_at FROM traffic_source_selection_history "
                + "WHERE domain_id = ? AND (decided_epoch_second < ? OR "
                + "(decided_epoch_second = ? AND decided_nano <= ?)) "
                + "ORDER BY decided_epoch_second DESC, decided_nano DESC, selection_id DESC LIMIT ? OFFSET ?";
        try (Connection connection = databaseInitializer.getConnection(); PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, domainId);
            statement.setLong(2, snapshotAt.getEpochSecond());
            statement.setLong(3, snapshotAt.getEpochSecond());
            statement.setInt(4, snapshotAt.getNano());
            statement.setInt(5, pageSize);
            statement.setLong(6, offset);
            try (ResultSet results = statement.executeQuery()) {
                List<TrafficSourceSelectionDecision> decisions = new ArrayList<>();
                while (results.next()) decisions.add(readSourceSelectionDecision(results));
                return List.copyOf(decisions);
            }
        } catch (SQLException exception) {
            throw new IllegalStateException("Unable to read paged traffic source selections", exception);
        }
    }

    @Override
    public synchronized Optional<TrafficSourceSelectionDecision> findSourceSelectionDecision(long decisionId) {
        if (decisionId < 1) throw new IllegalArgumentException("decisionId must be positive");
        String sql = "SELECT selection_id, domain_id, direction, selected_source_id, selection_reason, valid_from, valid_until, "
                + "rejected_sources, decided_at FROM traffic_source_selection_history WHERE selection_id = ?";
        try (Connection connection = databaseInitializer.getConnection(); PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, decisionId);
            try (ResultSet results = statement.executeQuery()) {
                return results.next() ? Optional.of(readSourceSelectionDecision(results)) : Optional.empty();
            }
        } catch (SQLException exception) {
            throw new IllegalStateException("Unable to read traffic source selection", exception);
        }
    }

    private static TrafficSourceSelectionDecision readSourceSelectionDecision(ResultSet results) throws SQLException {
        return new TrafficSourceSelectionDecision(results.getLong("selection_id"), results.getString("domain_id"),
                TrafficCounterDirection.valueOf(results.getString("direction")),
                results.getString("selected_source_id"), results.getString("selection_reason"),
                Instant.parse(results.getString("valid_from")), Instant.parse(results.getString("valid_until")),
                decodeRejections(results.getString("rejected_sources")), Instant.parse(results.getString("decided_at")));
    }

    private static String encodeRejections(List<TrafficSourceSelectionRejection> rejections) {
        return rejections.stream().map(rejection -> rejection.sourceId() + "\t" + rejection.reason()
                .replace("\\", "\\\\").replace("\t", " ").replace("\n", " ")).reduce((left, right) -> left + "\n" + right).orElse("");
    }

    private static List<TrafficSourceSelectionRejection> decodeRejections(String encoded) {
        if (encoded == null || encoded.isBlank()) return List.of();
        List<TrafficSourceSelectionRejection> result = new ArrayList<>();
        for (String line : encoded.split("\\n")) {
            int separator = line.indexOf('\t');
            if (separator > 0 && separator < line.length() - 1) {
                result.add(new TrafficSourceSelectionRejection(line.substring(0, separator), line.substring(separator + 1)));
            }
        }
        return List.copyOf(result);
    }

    // ------------------------------------------------------------------ checkpoints

    @Override
    public synchronized Optional<TrafficCounterCheckpoint> findCheckpoint(String sourceId, String entityId) {
        String sql = "SELECT source_id, entity_id, observed_at, monotonic_nanos, rx_bytes, tx_bytes, " +
                "direction, counter_width, ip_address, mac_address, configured_device_id, raw_identity " +
                "FROM traffic_counter_checkpoints WHERE source_id = ? AND entity_id = ?";
        try (Connection connection = databaseInitializer.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, sourceId);
            statement.setString(2, entityId);
            try (ResultSet results = statement.executeQuery()) {
                if (!results.next()) return Optional.empty();
                return Optional.of(new TrafficCounterCheckpoint(
                        results.getString("source_id"),
                        results.getString("entity_id"),
                        Instant.parse(results.getString("observed_at")),
                        nullableLong(results, "monotonic_nanos"),
                        nullableLong(results, "rx_bytes"),
                        nullableLong(results, "tx_bytes"),
                        TrafficCounterDirection.valueOf(results.getString("direction")),
                        CounterWidth.valueOf(results.getString("counter_width")),
                        results.getString("ip_address"),
                        results.getString("mac_address"),
                        uuidOrNull(results.getString("configured_device_id")),
                        results.getString("raw_identity")));
            }
        } catch (SQLException exception) {
            throw new IllegalStateException("Unable to read traffic counter checkpoint", exception);
        }
    }

    // ------------------------------------------------------------------ accounting commit

    @Override
    public synchronized void applyAccounting(AccountingCommit commit) {
        Objects.requireNonNull(commit, "commit");
        try (Connection connection = databaseInitializer.getConnection()) {
            connection.setAutoCommit(false);
            try {
                if (commit.checkpoint() != null) {
                    upsertCheckpoint(connection, commit.checkpoint());
                }
                for (TrafficIntervalMeasurement measurement : commit.measurements()) {
                    insertMeasurement(connection, measurement);
                }
                for (TrafficUnattributedMeasurement measurement : commit.unattributedMeasurements()) {
                    insertUnattributed(connection, measurement);
                }
                connection.commit();
            } catch (SQLException | RuntimeException exception) {
                try {
                    connection.rollback();
                } catch (SQLException rollbackFailure) {
                    exception.addSuppressed(rollbackFailure);
                }
                throw exception;
            }
        } catch (SQLException exception) {
            throw new IllegalStateException("Unable to apply traffic accounting commit", exception);
        }
    }

    private static void upsertCheckpoint(Connection connection, TrafficCounterCheckpoint checkpoint)
            throws SQLException {
        String sql = "INSERT INTO traffic_counter_checkpoints (" +
                "source_id, entity_id, observed_at, observed_epoch_second, observed_nano, monotonic_nanos, " +
                "rx_bytes, tx_bytes, direction, counter_width, ip_address, mac_address, " +
                "configured_device_id, raw_identity, updated_at" +
                ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) " +
                "ON CONFLICT(source_id, entity_id) DO UPDATE SET " +
                "observed_at = excluded.observed_at, observed_epoch_second = excluded.observed_epoch_second, " +
                "observed_nano = excluded.observed_nano, monotonic_nanos = excluded.monotonic_nanos, " +
                "rx_bytes = excluded.rx_bytes, tx_bytes = excluded.tx_bytes, direction = excluded.direction, " +
                "counter_width = excluded.counter_width, ip_address = excluded.ip_address, " +
                "mac_address = excluded.mac_address, configured_device_id = excluded.configured_device_id, " +
                "raw_identity = excluded.raw_identity, updated_at = excluded.updated_at";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            int index = 1;
            statement.setString(index++, checkpoint.sourceId());
            statement.setString(index++, checkpoint.entityId());
            index = setInstant(statement, index, checkpoint.observedAt());
            setNullableLong(statement, index++, checkpoint.monotonicNanos());
            setNullableLong(statement, index++, checkpoint.rxBytes());
            setNullableLong(statement, index++, checkpoint.txBytes());
            statement.setString(index++, checkpoint.direction().name());
            statement.setString(index++, checkpoint.counterWidth().name());
            statement.setString(index++, checkpoint.ipAddress());
            statement.setString(index++, checkpoint.macAddress());
            statement.setString(index++, checkpoint.configuredDeviceId() == null
                    ? null : checkpoint.configuredDeviceId().toString());
            statement.setString(index++, checkpoint.rawIdentity());
            statement.setString(index, checkpoint.observedAt().toString());
            statement.executeUpdate();
        }
    }

    private void insertMeasurement(Connection connection, TrafficIntervalMeasurement measurement)
            throws SQLException {
        String sql = "INSERT OR IGNORE INTO traffic_interval_measurements (" +
                "measurement_key, source_id, entity_id, scope, device_id, value_kind, attribution_method, " +
                "confidence, upload_bytes, download_bytes, " +
                "interval_start, interval_start_epoch_second, interval_start_nano, " +
                "interval_end, interval_end_epoch_second, interval_end_nano, " +
                "duration_nanos, recorded_at, raw_identity" +
                ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            int index = 1;
            statement.setString(index++, measurement.measurementKey());
            statement.setString(index++, measurement.sourceId());
            statement.setString(index++, measurement.entityId());
            statement.setString(index++, measurement.scope().name());
            statement.setString(index++, measurement.deviceId() == null ? null : measurement.deviceId().toString());
            statement.setString(index++, measurement.valueKind().name());
            statement.setString(index++, measurement.attributionMethod() == null
                    ? null : measurement.attributionMethod().name());
            statement.setString(index++, measurement.confidence().name());
            setNullableLong(statement, index++, measurement.uploadBytes());
            setNullableLong(statement, index++, measurement.downloadBytes());
            index = setInstant(statement, index, measurement.intervalStart());
            index = setInstant(statement, index, measurement.intervalEnd());
            statement.setLong(index++, measurement.durationNanos());
            statement.setString(index++, measurement.recordedAt().toString());
            statement.setString(index, measurement.rawIdentity());
            int inserted = statement.executeUpdate();
            if (inserted == 1) {
                upsertRollup(connection, measurement.scope(), measurement.deviceId(), measurement.valueKind(),
                        measurement.intervalStart(), measurement.intervalEnd(), measurement.uploadBytes(),
                        measurement.downloadBytes(), measurement.attributionMethod(), measurement.confidence(),
                        measurement.sourceId(), 1);
            }
        }
    }

    private void insertUnattributed(Connection connection, TrafficUnattributedMeasurement measurement)
            throws SQLException {
        String sql = "INSERT OR IGNORE INTO traffic_unattributed_measurements (" +
                "measurement_key, source_id, entity_id, raw_identity, reason, confidence, " +
                "upload_bytes, download_bytes, " +
                "interval_start, interval_start_epoch_second, interval_start_nano, " +
                "interval_end, interval_end_epoch_second, interval_end_nano, " +
                "duration_nanos, recorded_at" +
                ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            int index = 1;
            statement.setString(index++, measurement.measurementKey());
            statement.setString(index++, measurement.sourceId());
            statement.setString(index++, measurement.entityId());
            statement.setString(index++, measurement.rawIdentity());
            statement.setString(index++, measurement.reason().name());
            statement.setString(index++, measurement.confidence().name());
            setNullableLong(statement, index++, measurement.uploadBytes());
            setNullableLong(statement, index++, measurement.downloadBytes());
            index = setInstant(statement, index, measurement.intervalStart());
            index = setInstant(statement, index, measurement.intervalEnd());
            statement.setLong(index++, measurement.durationNanos());
            statement.setString(index, measurement.recordedAt().toString());
            int inserted = statement.executeUpdate();
            if (inserted == 1) {
                upsertRollup(connection, TrafficMeasurementScope.UNATTRIBUTED, null,
                        TrafficValueKind.UNATTRIBUTED, measurement.intervalStart(), measurement.intervalEnd(),
                        measurement.uploadBytes(), measurement.downloadBytes(), null,
                        measurement.confidence(), measurement.sourceId(), 1);
            }
        }
    }

    private static void upsertRollup(
            Connection connection,
            TrafficMeasurementScope scope,
            UUID deviceId,
            TrafficValueKind valueKind,
            Instant intervalStart,
            Instant intervalEnd,
            Long uploadBytes,
            Long downloadBytes,
            AttributionMethod attributionMethod,
            MeasurementConfidence confidence,
            String sourceId,
            int measurementCount) throws SQLException {
        String deviceKey = deviceId == null ? "" : deviceId.toString();
        Instant bucketStart = TrafficUsageAggregator.hourBucketStart(intervalEnd);
        String sql = "INSERT INTO traffic_hourly_rollups (" +
                "scope, device_id, value_kind, bucket_start, bucket_start_epoch_second, " +
                "upload_bytes, download_bytes, measurement_count, " +
                "last_measured_at, last_measured_epoch_second, last_measured_nano, " +
                "last_attribution_method, last_confidence, last_source_id" +
                ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) " +
                "ON CONFLICT(scope, device_id, value_kind, bucket_start_epoch_second) DO UPDATE SET " +
                "upload_bytes = CASE " +
                "WHEN traffic_hourly_rollups.upload_bytes IS NULL THEN excluded.upload_bytes " +
                "WHEN excluded.upload_bytes IS NULL THEN traffic_hourly_rollups.upload_bytes " +
                "ELSE traffic_hourly_rollups.upload_bytes + excluded.upload_bytes END, " +
                "download_bytes = CASE " +
                "WHEN traffic_hourly_rollups.download_bytes IS NULL THEN excluded.download_bytes " +
                "WHEN excluded.download_bytes IS NULL THEN traffic_hourly_rollups.download_bytes " +
                "ELSE traffic_hourly_rollups.download_bytes + excluded.download_bytes END, " +
                "measurement_count = traffic_hourly_rollups.measurement_count + excluded.measurement_count, " +
                "last_measured_at = CASE WHEN excluded.last_measured_epoch_second > traffic_hourly_rollups.last_measured_epoch_second " +
                "OR (excluded.last_measured_epoch_second = traffic_hourly_rollups.last_measured_epoch_second " +
                "AND excluded.last_measured_nano >= traffic_hourly_rollups.last_measured_nano) " +
                "THEN excluded.last_measured_at ELSE traffic_hourly_rollups.last_measured_at END, " +
                "last_measured_epoch_second = MAX(traffic_hourly_rollups.last_measured_epoch_second, excluded.last_measured_epoch_second), " +
                "last_measured_nano = CASE WHEN excluded.last_measured_epoch_second > traffic_hourly_rollups.last_measured_epoch_second " +
                "OR (excluded.last_measured_epoch_second = traffic_hourly_rollups.last_measured_epoch_second " +
                "AND excluded.last_measured_nano >= traffic_hourly_rollups.last_measured_nano) " +
                "THEN excluded.last_measured_nano ELSE traffic_hourly_rollups.last_measured_nano END, " +
                "last_attribution_method = CASE WHEN excluded.last_measured_epoch_second > traffic_hourly_rollups.last_measured_epoch_second " +
                "OR (excluded.last_measured_epoch_second = traffic_hourly_rollups.last_measured_epoch_second " +
                "AND excluded.last_measured_nano >= traffic_hourly_rollups.last_measured_nano) " +
                "THEN excluded.last_attribution_method ELSE traffic_hourly_rollups.last_attribution_method END, " +
                "last_confidence = CASE WHEN excluded.last_measured_epoch_second > traffic_hourly_rollups.last_measured_epoch_second " +
                "OR (excluded.last_measured_epoch_second = traffic_hourly_rollups.last_measured_epoch_second " +
                "AND excluded.last_measured_nano >= traffic_hourly_rollups.last_measured_nano) " +
                "THEN excluded.last_confidence ELSE traffic_hourly_rollups.last_confidence END, " +
                "last_source_id = CASE WHEN excluded.last_measured_epoch_second > traffic_hourly_rollups.last_measured_epoch_second " +
                "OR (excluded.last_measured_epoch_second = traffic_hourly_rollups.last_measured_epoch_second " +
                "AND excluded.last_measured_nano >= traffic_hourly_rollups.last_measured_nano) " +
                "THEN excluded.last_source_id ELSE traffic_hourly_rollups.last_source_id END";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            int index = 1;
            statement.setString(index++, scope.name());
            statement.setString(index++, deviceKey);
            statement.setString(index++, valueKind.name());
            statement.setString(index++, bucketStart.toString());
            statement.setLong(index++, bucketStart.getEpochSecond());
            setNullableLong(statement, index++, uploadBytes);
            setNullableLong(statement, index++, downloadBytes);
            statement.setInt(index++, measurementCount);
            index = setInstant(statement, index, intervalEnd);
            statement.setString(index++, attributionMethod == null ? null : attributionMethod.name());
            statement.setString(index++, confidence == null ? null : confidence.name());
            statement.setString(index, sourceId);
            statement.executeUpdate();
        }
    }

    @Override
    public synchronized void pruneRawMeasurements(Instant before) {
        Objects.requireNonNull(before, "before");
        String rawSql = "DELETE FROM traffic_interval_measurements WHERE " +
                "interval_end_epoch_second < ? OR (interval_end_epoch_second = ? AND interval_end_nano < ?)";
        String unattributedSql = "DELETE FROM traffic_unattributed_measurements WHERE " +
                "interval_end_epoch_second < ? OR (interval_end_epoch_second = ? AND interval_end_nano < ?)";
        try (Connection connection = databaseInitializer.getConnection()) {
            connection.setAutoCommit(false);
            try (PreparedStatement raw = connection.prepareStatement(rawSql);
                 PreparedStatement unattributed = connection.prepareStatement(unattributedSql)) {
                bindCutoff(raw, before);
                bindCutoff(unattributed, before);
                raw.executeUpdate();
                unattributed.executeUpdate();
                connection.commit();
            } catch (SQLException exception) {
                connection.rollback();
                throw exception;
            }
        } catch (SQLException exception) {
            throw new IllegalStateException("Unable to prune raw traffic measurements", exception);
        }
    }

    private static void bindCutoff(PreparedStatement statement, Instant before) throws SQLException {
        statement.setLong(1, before.getEpochSecond());
        statement.setLong(2, before.getEpochSecond());
        statement.setInt(3, before.getNano());
    }

    @Override
    public synchronized Set<UUID> findKnownDeviceIds() {
        Set<UUID> ids = new TreeSet<>(Comparator.comparing(UUID::toString));
        try (Connection connection = databaseInitializer.getConnection();
             PreparedStatement statement = connection.prepareStatement("SELECT id FROM devices");
             ResultSet results = statement.executeQuery()) {
            while (results.next()) {
                try {
                    ids.add(UUID.fromString(results.getString(1)));
                } catch (IllegalArgumentException ignored) {
                    // Existing device ids are UUIDs; ignore any foreign/legacy rows defensively.
                }
            }
            return Set.copyOf(ids);
        } catch (SQLException exception) {
            throw new IllegalStateException("Unable to read known device ids", exception);
        }
    }

    // ------------------------------------------------------------------ queries

    @Override
    public synchronized TrafficAggregate aggregateScope(
            TrafficMeasurementScope scope, Instant fromInclusive, Instant toInclusive) {
        Objects.requireNonNull(scope, "scope");
        return aggregateRollups(scope, null, null, fromInclusive, toInclusive);
    }

    @Override
    public synchronized TrafficAggregate aggregateScopeForSource(
            TrafficMeasurementScope scope, String sourceId, Instant fromInclusive, Instant toInclusive) {
        Objects.requireNonNull(scope, "scope");
        if (sourceId == null || sourceId.isBlank()) throw new IllegalArgumentException("sourceId must not be blank");
        return aggregateRawForSource(scope, sourceId, fromInclusive, toInclusive);
    }

    @Override
    public synchronized TrafficAggregate aggregateDevice(
            UUID deviceId, Instant fromInclusive, Instant toInclusive) {
        Objects.requireNonNull(deviceId, "deviceId");
        return aggregateRollups(TrafficMeasurementScope.DEVICE, deviceId, null, fromInclusive, toInclusive);
    }

    @Override
    public synchronized TrafficAggregate aggregateUnattributed(Instant fromInclusive, Instant toInclusive) {
        return aggregateRollups(TrafficMeasurementScope.UNATTRIBUTED, null, null, fromInclusive, toInclusive);
    }

    @Override
    public synchronized TrafficAggregate aggregateUnattributedForSource(
            String sourceId, Instant fromInclusive, Instant toInclusive) {
        if (sourceId == null || sourceId.isBlank()) throw new IllegalArgumentException("sourceId must not be blank");
        return aggregateRawForSource(TrafficMeasurementScope.UNATTRIBUTED, sourceId, fromInclusive, toInclusive);
    }

    private TrafficAggregate aggregateRollups(
            TrafficMeasurementScope scope, UUID deviceId, String sourceId,
            Instant fromInclusive, Instant toInclusive) {
        Objects.requireNonNull(fromInclusive, "fromInclusive");
        Objects.requireNonNull(toInclusive, "toInclusive");
        long fromEpoch = fromInclusive.getEpochSecond();
        long toEpoch = toInclusive.getEpochSecond();
        boolean filterDevice = deviceId != null;
        String where = "scope = ? AND bucket_start_epoch_second >= ? AND bucket_start_epoch_second <= ?"
                + (filterDevice ? " AND device_id = ?" : "");
        String sumSql = "SELECT SUM(upload_bytes) AS upload_total, SUM(download_bytes) AS download_total, " +
                "SUM(measurement_count) AS measurement_total FROM traffic_hourly_rollups WHERE " + where;
        String latestSql = "SELECT last_measured_at FROM traffic_hourly_rollups WHERE " + where +
                " ORDER BY last_measured_epoch_second DESC, last_measured_nano DESC LIMIT 1";
        try (Connection connection = databaseInitializer.getConnection()) {
            Long upload;
            Long download;
            int count;
            try (PreparedStatement statement = connection.prepareStatement(sumSql)) {
                int index = bindRollupFilter(statement, scope, fromEpoch, toEpoch);
                if (filterDevice) statement.setString(index, deviceId.toString());
                try (ResultSet results = statement.executeQuery()) {
                    if (!results.next()) return TrafficAggregate.empty();
                    upload = nullableLong(results, "upload_total");
                    download = nullableLong(results, "download_total");
                    count = results.getInt("measurement_total");
                }
            }
            if (count == 0) return TrafficAggregate.empty();
            Instant last = null;
            try (PreparedStatement statement = connection.prepareStatement(latestSql)) {
                int index = bindRollupFilter(statement, scope, fromEpoch, toEpoch);
                if (filterDevice) statement.setString(index, deviceId.toString());
                try (ResultSet results = statement.executeQuery()) {
                    if (results.next()) last = Instant.parse(results.getString(1));
                }
            }
            return new TrafficAggregate(upload, download, count, last);
        } catch (SQLException exception) {
            throw new IllegalStateException("Unable to aggregate traffic rollups", exception);
        }
    }

    private TrafficAggregate aggregateRawForSource(TrafficMeasurementScope scope, String sourceId,
                                                   Instant fromInclusive, Instant toInclusive) {
        Objects.requireNonNull(fromInclusive, "fromInclusive");
        Objects.requireNonNull(toInclusive, "toInclusive");
        String table = scope == TrafficMeasurementScope.UNATTRIBUTED
                ? "traffic_unattributed_measurements" : "traffic_interval_measurements";
        String scopeClause = scope == TrafficMeasurementScope.UNATTRIBUTED ? "" : " AND scope = ?";
        String where = "source_id = ?" + scopeClause
                + " AND (interval_end_epoch_second > ? OR (interval_end_epoch_second = ? AND interval_end_nano >= ?))"
                + " AND (interval_end_epoch_second < ? OR (interval_end_epoch_second = ? AND interval_end_nano <= ?))";
        String sql = "SELECT SUM(upload_bytes) AS upload_total, SUM(download_bytes) AS download_total, "
                + "COUNT(*) AS measurement_total FROM " + table + " WHERE " + where;
        String latestSql = "SELECT interval_end FROM " + table + " WHERE " + where
                + " ORDER BY interval_end_epoch_second DESC, interval_end_nano DESC LIMIT 1";
        try (Connection connection = databaseInitializer.getConnection()) {
            Long upload;
            Long download;
            int count;
            try (PreparedStatement statement = connection.prepareStatement(sql)) {
                int index = bindSourceIntervalWindow(statement, sourceId, scopeClause, scope,
                        fromInclusive, toInclusive);
                try (ResultSet results = statement.executeQuery()) {
                    results.next();
                    upload = nullableLong(results, "upload_total");
                    download = nullableLong(results, "download_total");
                    count = results.getInt("measurement_total");
                }
            }
            if (count == 0) return TrafficAggregate.empty();
            Instant latest;
            try (PreparedStatement statement = connection.prepareStatement(latestSql)) {
                bindSourceIntervalWindow(statement, sourceId, scopeClause, scope,
                        fromInclusive, toInclusive);
                try (ResultSet results = statement.executeQuery()) {
                    results.next();
                    latest = Instant.parse(results.getString(1));
                }
            }
            return new TrafficAggregate(upload, download, count, latest);
        } catch (SQLException exception) {
            throw new IllegalStateException("Unable to aggregate source traffic", exception);
        }
    }

    private static int bindSourceIntervalWindow(PreparedStatement statement, String sourceId,
                                                String scopeClause, TrafficMeasurementScope scope,
                                                Instant fromInclusive, Instant toInclusive) throws SQLException {
        int index = 1;
        statement.setString(index++, sourceId);
        if (!scopeClause.isEmpty()) statement.setString(index++, scope.name());
        statement.setLong(index++, fromInclusive.getEpochSecond());
        statement.setLong(index++, fromInclusive.getEpochSecond());
        statement.setInt(index++, fromInclusive.getNano());
        statement.setLong(index++, toInclusive.getEpochSecond());
        statement.setLong(index++, toInclusive.getEpochSecond());
        statement.setInt(index++, toInclusive.getNano());
        return index;
    }

    private static int bindRollupFilter(PreparedStatement statement, TrafficMeasurementScope scope,
                                        long fromEpoch, long toEpoch) throws SQLException {
        statement.setString(1, scope.name());
        statement.setLong(2, fromEpoch);
        statement.setLong(3, toEpoch);
        return 4;
    }

    @Override
    public synchronized List<TrafficDeviceUsage> findDeviceUsage(
            Instant fromInclusive, Instant toInclusive, DeviceUsageSort sort, int limit) {
        Objects.requireNonNull(sort, "sort");
        List<TrafficDeviceUsage> all = loadDeviceUsage(fromInclusive, toInclusive, null);
        Comparator<TrafficDeviceUsage> comparator = switch (sort) {
            case TOTAL -> Comparator.comparing(
                    (TrafficDeviceUsage usage) -> totalBytes(usage.uploadBytes(), usage.downloadBytes()),
                    Comparator.nullsLast(Comparator.reverseOrder()));
            case UPLOAD -> Comparator.comparing(TrafficDeviceUsage::uploadBytes,
                    Comparator.nullsLast(Comparator.reverseOrder()));
            case DOWNLOAD -> Comparator.comparing(TrafficDeviceUsage::downloadBytes,
                    Comparator.nullsLast(Comparator.reverseOrder()));
        };
        comparator = comparator.thenComparing(usage -> usage.deviceId().toString());
        return all.stream().sorted(comparator).limit(Math.max(0, limit)).toList();
    }

    @Override
    public synchronized Optional<TrafficDeviceUsage> findDeviceUsageForDevice(
            UUID deviceId, Instant fromInclusive, Instant toInclusive) {
        Objects.requireNonNull(deviceId, "deviceId");
        return loadDeviceUsage(fromInclusive, toInclusive, deviceId).stream().findFirst();
    }

    private List<TrafficDeviceUsage> loadDeviceUsage(
            Instant fromInclusive, Instant toInclusive, UUID deviceFilter) {
        Objects.requireNonNull(fromInclusive, "fromInclusive");
        Objects.requireNonNull(toInclusive, "toInclusive");
        String sql = "SELECT device_id, bucket_start_epoch_second, bucket_start, upload_bytes, download_bytes, " +
                "measurement_count, last_measured_at, last_attribution_method, last_confidence, last_source_id " +
                "FROM traffic_hourly_rollups WHERE scope = 'DEVICE' AND bucket_start_epoch_second >= ? " +
                "AND bucket_start_epoch_second <= ? " + (deviceFilter != null ? "AND device_id = ? " : "") +
                "ORDER BY device_id, bucket_start_epoch_second";
        try (Connection connection = databaseInitializer.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, fromInclusive.getEpochSecond());
            statement.setLong(2, toInclusive.getEpochSecond());
            if (deviceFilter != null) statement.setString(3, deviceFilter.toString());
            Map<UUID, DeviceAccumulator> byDevice = new LinkedHashMap<>();
            try (ResultSet results = statement.executeQuery()) {
                while (results.next()) {
                    UUID deviceId = UUID.fromString(results.getString("device_id"));
                    DeviceAccumulator accumulator = byDevice.computeIfAbsent(deviceId,
                            ignored -> new DeviceAccumulator());
                    Instant measuredAt = Instant.parse(results.getString("last_measured_at"));
                    accumulator.add(nullableLong(results, "upload_bytes"), nullableLong(results, "download_bytes"),
                            results.getInt("measurement_count"), measuredAt,
                            attributionMethodOrNull(results.getString("last_attribution_method")),
                            confidenceOrNull(results.getString("last_confidence")),
                            results.getString("last_source_id"));
                }
            }
            List<TrafficDeviceUsage> usage = new ArrayList<>();
            for (Map.Entry<UUID, DeviceAccumulator> entry : byDevice.entrySet()) {
                usage.add(entry.getValue().toUsage(entry.getKey()));
            }
            return usage;
        } catch (SQLException exception) {
            throw new IllegalStateException("Unable to read per-device traffic usage", exception);
        }
    }

    @Override
    public synchronized List<TrafficUnattributedBreakdown> findUnattributedBreakdown(
            Instant fromInclusive, Instant toInclusive, UnattributedBreakdownDimension dimension) {
        Objects.requireNonNull(dimension, "dimension");
        String groupColumn = dimension == UnattributedBreakdownDimension.REASON ? "reason" : "source_id";
        String sql = "SELECT " + groupColumn + " AS group_key, SUM(upload_bytes) AS upload_total, " +
                "SUM(download_bytes) AS download_total, COUNT(*) AS measurement_total " +
                "FROM traffic_unattributed_measurements WHERE " +
                "(interval_end_epoch_second > ? OR (interval_end_epoch_second = ? AND interval_end_nano >= ?)) AND " +
                "(interval_end_epoch_second < ? OR (interval_end_epoch_second = ? AND interval_end_nano <= ?)) " +
                "GROUP BY " + groupColumn + " ORDER BY group_key";
        try (Connection connection = databaseInitializer.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, fromInclusive.getEpochSecond());
            statement.setLong(2, fromInclusive.getEpochSecond());
            statement.setInt(3, fromInclusive.getNano());
            statement.setLong(4, toInclusive.getEpochSecond());
            statement.setLong(5, toInclusive.getEpochSecond());
            statement.setInt(6, toInclusive.getNano());
            try (ResultSet results = statement.executeQuery()) {
                List<TrafficUnattributedBreakdown> breakdown = new ArrayList<>();
                while (results.next()) {
                    breakdown.add(new TrafficUnattributedBreakdown(
                            results.getString("group_key"),
                            nullableLong(results, "upload_total"),
                            nullableLong(results, "download_total"),
                            results.getInt("measurement_total")));
                }
                return List.copyOf(breakdown);
            }
        } catch (SQLException exception) {
            throw new IllegalStateException("Unable to read unattributed traffic breakdown", exception);
        }
    }

    @Override
    public synchronized List<TrafficRollupBucket> findHourlyRollups(
            TrafficMeasurementScope scope, UUID deviceId, Instant fromInclusive, Instant toExclusive) {
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(fromInclusive, "fromInclusive");
        Objects.requireNonNull(toExclusive, "toExclusive");
        String sql = "SELECT bucket_start, upload_bytes, download_bytes, measurement_count " +
                "FROM traffic_hourly_rollups WHERE scope = ? AND device_id = ? " +
                "AND bucket_start_epoch_second >= ? AND bucket_start_epoch_second < ? " +
                "ORDER BY bucket_start_epoch_second";
        try (Connection connection = databaseInitializer.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, scope.name());
            statement.setString(2, deviceId == null ? "" : deviceId.toString());
            statement.setLong(3, fromInclusive.getEpochSecond());
            statement.setLong(4, toExclusive.getEpochSecond());
            try (ResultSet results = statement.executeQuery()) {
                List<TrafficRollupBucket> buckets = new ArrayList<>();
                while (results.next()) {
                    buckets.add(new TrafficRollupBucket(
                            Instant.parse(results.getString("bucket_start")),
                            nullableLong(results, "upload_bytes"),
                            nullableLong(results, "download_bytes"),
                            results.getInt("measurement_count")));
                }
                return List.copyOf(buckets);
            }
        } catch (SQLException exception) {
            throw new IllegalStateException("Unable to read hourly traffic rollups", exception);
        }
    }

    @Override
    public synchronized List<TrafficIntervalMeasurement> findLatestMeasurements() {
        String sql = "SELECT measurement_key, source_id, entity_id, scope, device_id, value_kind, " +
                "attribution_method, confidence, upload_bytes, download_bytes, " +
                "interval_start, interval_end, duration_nanos, recorded_at, raw_identity FROM (" +
                "SELECT m.*, ROW_NUMBER() OVER (PARTITION BY source_id, entity_id, scope, " +
                "COALESCE(device_id, ''), value_kind ORDER BY interval_end_epoch_second DESC, " +
                "interval_end_nano DESC) AS row_number FROM traffic_interval_measurements m" +
                ") WHERE row_number = 1 ORDER BY source_id, entity_id, scope, COALESCE(device_id, '')";
        try (Connection connection = databaseInitializer.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql);
             ResultSet results = statement.executeQuery()) {
            List<TrafficIntervalMeasurement> measurements = new ArrayList<>();
            while (results.next()) {
                measurements.add(readMeasurement(results));
            }
            return List.copyOf(measurements);
        } catch (SQLException exception) {
            throw new IllegalStateException("Unable to read latest traffic measurements", exception);
        }
    }

    @Override
    public synchronized List<TrafficConfidenceBucket> findAttributionConfidenceBuckets(
            Instant fromInclusive, Instant toInclusive) {
        Objects.requireNonNull(fromInclusive, "fromInclusive");
        Objects.requireNonNull(toInclusive, "toInclusive");
        String sql = "SELECT category, unattributed, SUM(upload_bytes) AS upload_total, " +
                "SUM(download_bytes) AS download_total, COUNT(*) AS measurement_total FROM (" +
                "SELECT COALESCE(d.confidence, 'UNAVAILABLE') AS category, 0 AS unattributed, " +
                "m.upload_bytes, m.download_bytes FROM traffic_interval_measurements m " +
                "LEFT JOIN traffic_attribution_decisions d ON d.measurement_key = " +
                "m.source_id || '|' || m.entity_id || '|ATTRIBUTION|' || " +
                "m.interval_end_epoch_second || '.' || m.interval_end_nano " +
                "WHERE m.scope = 'DEVICE' AND " +
                "(m.interval_end_epoch_second > ? OR (m.interval_end_epoch_second = ? AND m.interval_end_nano >= ?)) " +
                "AND (m.interval_end_epoch_second < ? OR (m.interval_end_epoch_second = ? AND m.interval_end_nano <= ?)) " +
                "UNION ALL SELECT 'UNATTRIBUTED', 1, u.upload_bytes, u.download_bytes " +
                "FROM traffic_unattributed_measurements u WHERE " +
                "(u.interval_end_epoch_second > ? OR (u.interval_end_epoch_second = ? AND u.interval_end_nano >= ?)) " +
                "AND (u.interval_end_epoch_second < ? OR (u.interval_end_epoch_second = ? AND u.interval_end_nano <= ?))" +
                ") GROUP BY category, unattributed ORDER BY category";
        try (Connection connection = databaseInitializer.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            int index = 1;
            index = bindIntervalWindow(statement, index, fromInclusive, toInclusive);
            bindIntervalWindow(statement, index, fromInclusive, toInclusive);
            try (ResultSet results = statement.executeQuery()) {
                List<TrafficConfidenceBucket> buckets = new ArrayList<>();
                while (results.next()) {
                    String category = results.getString("category");
                    boolean unattributed = results.getInt("unattributed") != 0;
                    TrafficAttributionConfidence confidence = "UNAVAILABLE".equals(category)
                            ? null : TrafficAttributionConfidence.valueOf(category);
                    buckets.add(new TrafficConfidenceBucket(category, confidence, unattributed,
                            nullableLong(results, "upload_total"), nullableLong(results, "download_total"),
                            results.getInt("measurement_total")));
                }
                return List.copyOf(buckets);
            }
        } catch (SQLException exception) {
            throw new IllegalStateException("Unable to read traffic attribution confidence distribution", exception);
        }
    }

    private static int bindIntervalWindow(PreparedStatement statement, int index,
                                          Instant fromInclusive, Instant toInclusive) throws SQLException {
        statement.setLong(index++, fromInclusive.getEpochSecond());
        statement.setLong(index++, fromInclusive.getEpochSecond());
        statement.setInt(index++, fromInclusive.getNano());
        statement.setLong(index++, toInclusive.getEpochSecond());
        statement.setLong(index++, toInclusive.getEpochSecond());
        statement.setInt(index++, toInclusive.getNano());
        return index;
    }

    private static TrafficIntervalMeasurement readMeasurement(ResultSet results) throws SQLException {
        return new TrafficIntervalMeasurement(
                results.getString("measurement_key"),
                results.getString("source_id"),
                results.getString("entity_id"),
                TrafficMeasurementScope.valueOf(results.getString("scope")),
                uuidOrNull(results.getString("device_id")),
                TrafficValueKind.valueOf(results.getString("value_kind")),
                attributionMethodOrNull(results.getString("attribution_method")),
                MeasurementConfidence.valueOf(results.getString("confidence")),
                nullableLong(results, "upload_bytes"),
                nullableLong(results, "download_bytes"),
                Instant.parse(results.getString("interval_start")),
                Instant.parse(results.getString("interval_end")),
                results.getLong("duration_nanos"),
                Instant.parse(results.getString("recorded_at")),
                results.getString("raw_identity"));
    }

    // ------------------------------------------------------------------ helpers

    private static int setInstant(PreparedStatement statement, int index, Instant instant) throws SQLException {
        statement.setString(index++, instant.toString());
        statement.setLong(index++, instant.getEpochSecond());
        statement.setInt(index++, instant.getNano());
        return index;
    }

    private static void setNullableLong(PreparedStatement statement, int index, Long value) throws SQLException {
        if (value == null) {
            statement.setNull(index, Types.BIGINT);
        } else {
            statement.setLong(index, value);
        }
    }

    private static Long nullableLong(ResultSet results, String column) throws SQLException {
        long value = results.getLong(column);
        return results.wasNull() ? null : value;
    }

    private static UUID uuidOrNull(String value) {
        return value == null || value.isBlank() ? null : UUID.fromString(value);
    }

    private static AttributionMethod attributionMethodOrNull(String value) {
        return value == null || value.isBlank() ? null : AttributionMethod.valueOf(value);
    }

    private static MeasurementConfidence confidenceOrNull(String value) {
        return value == null || value.isBlank() ? null : MeasurementConfidence.valueOf(value);
    }

    private static Long totalBytes(Long upload, Long download) {
        if (upload == null && download == null) return null;
        if (upload == null) return download;
        if (download == null) return upload;
        try {
            return Math.addExact(upload, download);
        } catch (ArithmeticException exception) {
            return Long.MAX_VALUE;
        }
    }

    private static final class DeviceAccumulator {
        private Long upload;
        private Long download;
        private int count;
        private Instant lastMeasuredAt;
        private AttributionMethod method;
        private MeasurementConfidence confidence;
        private String sourceId;

        void add(Long uploadBytes, Long downloadBytes, int measurements, Instant measuredAt,
                 AttributionMethod attributionMethod, MeasurementConfidence measurementConfidence,
                 String source) {
            upload = TrafficUsageAggregator.sumNullable(upload, uploadBytes);
            download = TrafficUsageAggregator.sumNullable(download, downloadBytes);
            count = Math.addExact(count, measurements);
            if (lastMeasuredAt == null || measuredAt.isAfter(lastMeasuredAt)) {
                lastMeasuredAt = measuredAt;
                method = attributionMethod;
                confidence = measurementConfidence;
                sourceId = source;
            }
        }

        TrafficDeviceUsage toUsage(UUID deviceId) {
            return new TrafficDeviceUsage(deviceId, upload, download, count, lastMeasuredAt,
                    method, confidence, sourceId);
        }
    }
}
