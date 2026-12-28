package com.netscope.monitoring;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SentinelDiagnosticRunnerTest {
    @Test
    void runsDeterministicallyAndPersistsInsufficientEvidenceFinding() {
        AtomicInteger saved = new AtomicInteger();
        DiagnosticHistoryRepository repository = new NoHistoryRepository() {
            @Override
            public long save(DiagnosticReport report) {
                assertEquals("SNTL-INSUFFICIENT-EVIDENCE", report.findings().getFirst().id());
                saved.incrementAndGet();
                return 42;
            }
        };
        SentinelDiagnosticRunner runner = new SentinelDiagnosticRunner(
                new SentinelDiagnosticEngine(new SentinelConfiguration(Duration.ofMinutes(5))),
                repository);

        SentinelExecutionResult result = runner.run(unknownHealth(), List.of());

        assertTrue(result.report().orElseThrow().hasFindings());
        assertEquals(OptionalLong.of(42), result.persistedReportId());
        assertTrue(result.error().isEmpty());
        assertEquals(1, saved.get());
    }

    @Test
    void persistenceFailureKeepsTheGeneratedReportAvailable() {
        DiagnosticHistoryRepository repository = new NoHistoryRepository() {
            @Override
            public long save(DiagnosticReport report) {
                throw new IllegalStateException("database unavailable");
            }
        };
        SentinelDiagnosticRunner runner = new SentinelDiagnosticRunner(
                new SentinelDiagnosticEngine(), repository);

        SentinelExecutionResult result = runner.run(unknownHealth(), List.of());

        assertTrue(result.report().isPresent());
        assertTrue(result.persistedReportId().isEmpty());
        assertEquals(Optional.of("database unavailable"), result.error());
    }

    @Test
    void runtimeConfigurationSupportsDisableAndFreshnessProperties() {
        String oldEnabled = System.getProperty(SentinelRuntimeConfiguration.ENABLED_PROPERTY);
        String oldAge = System.getProperty(SentinelRuntimeConfiguration.MAX_EVIDENCE_AGE_SECONDS_PROPERTY);
        try {
            System.setProperty(SentinelRuntimeConfiguration.ENABLED_PROPERTY, "false");
            System.setProperty(SentinelRuntimeConfiguration.MAX_EVIDENCE_AGE_SECONDS_PROPERTY, "90");
            SentinelRuntimeConfiguration configuration = SentinelRuntimeConfiguration.fromSystemProperties();
            assertFalse(configuration.enabled());
            assertEquals(Duration.ofSeconds(90),
                    configuration.diagnosticConfiguration().maximumEvidenceAge());
        } finally {
            restore(SentinelRuntimeConfiguration.ENABLED_PROPERTY, oldEnabled);
            restore(SentinelRuntimeConfiguration.MAX_EVIDENCE_AGE_SECONDS_PROPERTY, oldAge);
        }
    }

    private static NetworkHealthSnapshot unknownHealth() {
        return new NetworkHealthSnapshot(HealthStatus.UNKNOWN, HealthStatus.UNKNOWN,
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                NetworkQualityAssessment.unknown(), Instant.now());
    }

    private static void restore(String key, String value) {
        if (value == null) System.clearProperty(key);
        else System.setProperty(key, value);
    }

    private abstract static class NoHistoryRepository implements DiagnosticHistoryRepository {
        @Override public Optional<StoredDiagnosticReport> findLatest() { return Optional.empty(); }
        @Override public List<StoredDiagnosticReport> findRecent(int limit) { return List.of(); }
        @Override public Optional<StoredDiagnosticReport> findById(long id) { return Optional.empty(); }
        @Override public long save(DiagnosticReport report) { return 1; }
    }
}
