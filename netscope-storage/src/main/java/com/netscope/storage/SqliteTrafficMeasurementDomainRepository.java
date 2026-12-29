package com.netscope.storage;

import com.netscope.traffic.TrafficCounterDirection;
import com.netscope.traffic.TrafficMeasurementDomain;
import com.netscope.traffic.TrafficMeasurementDomainRepository;
import com.netscope.traffic.TrafficSourceScope;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/** SQLite store for operator-configured measurement domains. */
public final class SqliteTrafficMeasurementDomainRepository implements TrafficMeasurementDomainRepository {
    private final DatabaseInitializer database;

    public SqliteTrafficMeasurementDomainRepository(DatabaseInitializer database) {
        this.database = Objects.requireNonNull(database);
    }

    @Override public synchronized void replaceAll(List<TrafficMeasurementDomain> domains) {
        Objects.requireNonNull(domains);
        try (Connection connection = database.getConnection()) {
            connection.setAutoCommit(false);
            try (PreparedStatement delete = connection.prepareStatement("DELETE FROM traffic_measurement_domains")) {
                delete.executeUpdate();
            }
            String sql = "INSERT INTO traffic_measurement_domains(domain_id,network_id,segment_id,source_id,observation_point,address_scopes,direction,measurement_scope,downstream_behind_nat,identity_correlatable) VALUES(?,?,?,?,?,?,?,?,?,?)";
            try (PreparedStatement insert = connection.prepareStatement(sql)) {
                for (TrafficMeasurementDomain domain : domains) {
                    insert.setString(1, domain.domainId()); insert.setString(2, domain.networkId());
                    insert.setString(3, domain.segmentId()); insert.setString(4, domain.sourceId());
                    insert.setString(5, domain.observationPoint()); insert.setString(6, String.join(";", domain.addressScopes()));
                    insert.setString(7, domain.direction().name()); insert.setString(8, domain.measurementScope().name());
                    insert.setInt(9, domain.downstreamBehindNat() ? 1 : 0); insert.setInt(10, domain.identityCorrelatable() ? 1 : 0);
                    insert.addBatch();
                }
                insert.executeBatch();
                connection.commit();
            } catch (SQLException | RuntimeException exception) {
                connection.rollback(); throw exception;
            }
        } catch (SQLException exception) { throw new IllegalStateException("Unable to save traffic domains", exception); }
    }

    @Override public synchronized List<TrafficMeasurementDomain> findAll() {
        String sql = "SELECT domain_id,network_id,segment_id,source_id,observation_point,address_scopes,direction,measurement_scope,downstream_behind_nat,identity_correlatable FROM traffic_measurement_domains ORDER BY domain_id";
        try (Connection connection = database.getConnection(); PreparedStatement statement = connection.prepareStatement(sql); ResultSet rows = statement.executeQuery()) {
            java.util.ArrayList<TrafficMeasurementDomain> result = new java.util.ArrayList<>();
            while (rows.next()) {
                String scopes = rows.getString("address_scopes");
                result.add(new TrafficMeasurementDomain(rows.getString("domain_id"), rows.getString("network_id"),
                        rows.getString("segment_id"), rows.getString("source_id"), rows.getString("observation_point"),
                        scopes == null || scopes.isBlank() ? List.of() : Arrays.asList(scopes.split(";")),
                        TrafficCounterDirection.valueOf(rows.getString("direction")),
                        TrafficSourceScope.valueOf(rows.getString("measurement_scope")),
                        rows.getInt("downstream_behind_nat") != 0, rows.getInt("identity_correlatable") != 0));
            }
            return List.copyOf(result);
        } catch (SQLException exception) { throw new IllegalStateException("Unable to read traffic domains", exception); }
    }
}
