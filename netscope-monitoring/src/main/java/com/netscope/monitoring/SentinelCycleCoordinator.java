package com.netscope.monitoring;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Coordinates Sentinel executions with completed device-monitoring cycles without creating a
 * scheduler of its own. Sentinel runs after the first cycle and after any later cycle in which at
 * least one device actually changed status, at most once per cycle.
 */
public final class SentinelCycleCoordinator {
    private static final Logger LOGGER =
            Logger.getLogger(SentinelCycleCoordinator.class.getName());

    private final SentinelDiagnosticRunner runner;
    private final Supplier<NetworkHealthSnapshot> healthSnapshotSupplier;
    private final Supplier<List<DeviceMonitoringSnapshot>> monitoringSnapshotSupplier;
    private final NetScopeEventPublisher eventPublisher;
    private final Consumer<SentinelExecutionResult> firstResultObserver;

    /** Retains the fixed-snapshot constructor for callers that have no live health source. */
    public SentinelCycleCoordinator(
            SentinelDiagnosticRunner runner,
            NetworkHealthSnapshot startupHealthSnapshot,
            Supplier<List<DeviceMonitoringSnapshot>> monitoringSnapshotSupplier,
            NetScopeEventPublisher eventPublisher,
            Consumer<SentinelExecutionResult> firstResultObserver) {
        this(runner, fixedSupplier(startupHealthSnapshot),
                monitoringSnapshotSupplier, eventPublisher, firstResultObserver);
    }

    /**
     * Uses the supplied health snapshot on every Sentinel run so transition cycles observe the
     * latest successful health assessment.
     */
    public SentinelCycleCoordinator(
            SentinelDiagnosticRunner runner,
            Supplier<NetworkHealthSnapshot> healthSnapshotSupplier,
            Supplier<List<DeviceMonitoringSnapshot>> monitoringSnapshotSupplier,
            NetScopeEventPublisher eventPublisher,
            Consumer<SentinelExecutionResult> firstResultObserver) {
        this.runner = Objects.requireNonNull(runner, "runner");
        this.healthSnapshotSupplier = Objects.requireNonNull(
                healthSnapshotSupplier, "healthSnapshotSupplier");
        this.monitoringSnapshotSupplier = Objects.requireNonNull(
                monitoringSnapshotSupplier, "monitoringSnapshotSupplier");
        this.eventPublisher = Objects.requireNonNull(eventPublisher, "eventPublisher");
        this.firstResultObserver = Objects.requireNonNull(
                firstResultObserver, "firstResultObserver");
    }

    private static Supplier<NetworkHealthSnapshot> fixedSupplier(
            NetworkHealthSnapshot startupHealthSnapshot) {
        NetworkHealthSnapshot snapshot = Objects.requireNonNull(
                startupHealthSnapshot, "startupHealthSnapshot");
        return () -> snapshot;
    }

    /**
     * Handles one completed monitoring cycle. Failures are isolated so device monitoring and later
     * cycles continue.
     */
    public void onCycleCompleted(MonitoringCycleOutcome outcome) {
        Objects.requireNonNull(outcome, "outcome");
        boolean firstCycle = outcome.cycleNumber() == 1;
        if (!firstCycle && !outcome.statusChanged()) {
            return;
        }

        SentinelExecutionResult result;
        try {
            result = runner.run(healthSnapshotSupplier.get(), monitoringSnapshotSupplier.get());
        } catch (RuntimeException exception) {
            LOGGER.log(Level.SEVERE,
                    "Sentinel diagnostic run failed; device monitoring will continue", exception);
            return;
        }

        publishIfPersisted(result);
        if (firstCycle) {
            try {
                firstResultObserver.accept(result);
            } catch (RuntimeException exception) {
                LOGGER.log(Level.WARNING, "Sentinel diagnostic observer failed", exception);
            }
        }
    }

    private void publishIfPersisted(SentinelExecutionResult result) {
        Optional<DiagnosticReport> report = result.report();
        if (report.isEmpty() || result.persistedReportId().isEmpty()) {
            return;
        }
        long reportId = result.persistedReportId().getAsLong();
        if (reportId <= 0) {
            LOGGER.log(Level.WARNING,
                    "Sentinel report was not published because its persisted ID is invalid: {0}",
                    reportId);
            return;
        }
        DiagnosticReport persistedReport = report.orElseThrow();
        Instant occurredAt = persistedReport.generatedAt();
        try {
            eventPublisher.publish(new SentinelReportPublishedEvent(
                    UUID.randomUUID(), occurredAt, reportId, persistedReport.findings().size()));
        } catch (RuntimeException exception) {
            LOGGER.log(Level.WARNING,
                    "Sentinel report published event could not be published for report " + reportId,
                    exception);
        }
    }
}
