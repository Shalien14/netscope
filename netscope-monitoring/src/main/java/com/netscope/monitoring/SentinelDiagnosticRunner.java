package com.netscope.monitoring;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Runs Sentinel and saves its result without allowing diagnostics to affect monitoring. */
public final class SentinelDiagnosticRunner {
    private static final Logger LOGGER = Logger.getLogger(SentinelDiagnosticRunner.class.getName());

    private final SentinelDiagnosticEngine engine;
    private final DiagnosticHistoryRepository historyRepository;

    public SentinelDiagnosticRunner(
            SentinelDiagnosticEngine engine,
            DiagnosticHistoryRepository historyRepository) {
        this.engine = Objects.requireNonNull(engine, "engine");
        this.historyRepository = Objects.requireNonNull(historyRepository, "historyRepository");
    }

    public SentinelExecutionResult run(
            NetworkHealthSnapshot healthSnapshot,
            List<DeviceMonitoringSnapshot> deviceSnapshots) {
        LOGGER.info("Sentinel diagnostic run started");
        DiagnosticReport report;
        try {
            report = engine.analyze(healthSnapshot, deviceSnapshots);
        } catch (RuntimeException exception) {
            LOGGER.log(Level.SEVERE, "Sentinel analysis failed", exception);
            return new SentinelExecutionResult(Optional.empty(), OptionalLong.empty(),
                    Optional.of(exception.getMessage() == null
                            ? exception.getClass().getSimpleName() : exception.getMessage()));
        }

        try {
            long id = historyRepository.save(report);
            LOGGER.info(() -> "Sentinel diagnostic run completed: findings="
                    + report.findings().size() + ", persistedReportId=" + id);
            return new SentinelExecutionResult(Optional.of(report), OptionalLong.of(id),
                    Optional.empty());
        } catch (RuntimeException exception) {
            LOGGER.log(Level.SEVERE, "Sentinel diagnostic run completed: findings="
                    + report.findings().size() + ", persistence=failed", exception);
            return new SentinelExecutionResult(Optional.of(report), OptionalLong.empty(),
                    Optional.of(exception.getMessage() == null
                            ? exception.getClass().getSimpleName() : exception.getMessage()));
        }
    }
}
