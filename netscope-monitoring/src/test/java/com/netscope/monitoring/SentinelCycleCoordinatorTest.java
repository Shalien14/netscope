package com.netscope.monitoring;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SentinelCycleCoordinatorTest {
    private static final Instant AT = Instant.parse("2026-01-01T12:00:00Z");
    private static final Duration MAX_EVIDENCE_AGE = Duration.ofMinutes(5);
    private static final UUID DEVICE_ID =
            UUID.fromString("00000000-0000-0000-0000-000000000001");

    @Test
    void firstCycleRunsSentinelOnceEvenWithoutTransitionsAndNotifiesObserver() {
        RecordingRepository repository = new RecordingRepository(77L);
        List<SentinelExecutionResult> observed = new ArrayList<>();
        List<NetScopeEvent> events = new ArrayList<>();
        SentinelCycleCoordinator coordinator = coordinator(
                repository, healthAt(AT, HealthStatus.UNAVAILABLE), () -> List.of(device(AT)),
                events::add, observed::add);

        coordinator.onCycleCompleted(new MonitoringCycleOutcome(1, 3, 0));

        assertEquals(1, repository.saveAttempts);
        assertEquals(List.of(77L), repository.savedIds);
        assertEquals(1, events.size());
        SentinelReportPublishedEvent published =
                (SentinelReportPublishedEvent) events.getFirst();
        DiagnosticReport report = repository.savedReports.getFirst();
        assertEquals(77L, published.reportId());
        assertEquals(report.findings().size(), published.findingCount());
        assertEquals(report.generatedAt(), published.occurredAt());
        assertEquals(1, observed.size());
        assertEquals(OptionalLong.of(77L), observed.getFirst().persistedReportId());
        assertTrue(report.findings().stream()
                .anyMatch(finding -> finding.id().equals("SNTL-GATEWAY-UNAVAILABLE")));
    }

    @Test
    void unchangedCyclesAfterTheFirstNeverRunSentinel() {
        RecordingRepository repository = new RecordingRepository(1L);
        List<NetScopeEvent> events = new ArrayList<>();
        List<SentinelExecutionResult> observed = new ArrayList<>();
        SentinelCycleCoordinator coordinator = coordinator(
                repository, healthyAt(AT), () -> List.of(device(AT)),
                events::add, observed::add);

        coordinator.onCycleCompleted(new MonitoringCycleOutcome(1, 2, 1));
        coordinator.onCycleCompleted(new MonitoringCycleOutcome(2, 2, 0));
        coordinator.onCycleCompleted(new MonitoringCycleOutcome(3, 0, 0));
        coordinator.onCycleCompleted(new MonitoringCycleOutcome(4, 5, 0));

        assertEquals(1, repository.saveAttempts);
        assertEquals(1, events.size());
        assertEquals(1, observed.size());
    }

    @Test
    void transitionCycleRunsSentinelAtMostOncePerCycle() {
        RecordingRepository repository = new RecordingRepository(10L, 11L, 12L);
        List<NetScopeEvent> events = new ArrayList<>();
        List<SentinelExecutionResult> observed = new ArrayList<>();
        SentinelCycleCoordinator coordinator = coordinator(
                repository, healthyAt(AT), () -> List.of(device(AT)),
                events::add, observed::add);

        coordinator.onCycleCompleted(new MonitoringCycleOutcome(1, 5, 0));
        coordinator.onCycleCompleted(new MonitoringCycleOutcome(2, 5, 0));
        coordinator.onCycleCompleted(new MonitoringCycleOutcome(3, 5, 4));
        coordinator.onCycleCompleted(new MonitoringCycleOutcome(4, 5, 0));
        coordinator.onCycleCompleted(new MonitoringCycleOutcome(5, 5, 1));

        assertEquals(3, repository.saveAttempts);
        assertEquals(List.of(10L, 11L, 12L), events.stream()
                .map(event -> ((SentinelReportPublishedEvent) event).reportId())
                .toList());
        assertEquals(1, observed.size());
    }

    @Test
    void persistenceFailureDoesNotPublishOrConsumeTheReportId() {
        RecordingRepository repository = new RecordingRepository();
        repository.failNextSave = new IllegalStateException("database unavailable");
        List<NetScopeEvent> events = new ArrayList<>();
        List<SentinelExecutionResult> observed = new ArrayList<>();
        SentinelCycleCoordinator coordinator = coordinator(
                repository, healthyAt(AT), () -> List.of(device(AT)),
                events::add, observed::add);

        coordinator.onCycleCompleted(new MonitoringCycleOutcome(1, 1, 0));

        assertEquals(1, repository.saveAttempts);
        assertTrue(events.isEmpty());
        assertEquals(1, observed.size());
        assertTrue(observed.getFirst().report().isPresent());
        assertTrue(observed.getFirst().persistedReportId().isEmpty());
        assertTrue(observed.getFirst().error().orElseThrow().contains("database unavailable"));

        repository.failNextSave = null;
        repository.nextId = 31L;
        coordinator.onCycleCompleted(new MonitoringCycleOutcome(2, 1, 1));

        assertEquals(2, repository.saveAttempts);
        assertEquals(1, events.size());
        assertEquals(31L,
                ((SentinelReportPublishedEvent) events.getFirst()).reportId());
    }

    @Test
    void executionFailureDoesNotPublishAndObserverReceivesErrorResult() {
        RecordingRepository repository = new RecordingRepository(42L);
        List<NetScopeEvent> events = new ArrayList<>();
        List<SentinelExecutionResult> observed = new ArrayList<>();
        SentinelCycleCoordinator coordinator = coordinator(
                repository, healthyAt(AT), () -> null, events::add, observed::add);

        coordinator.onCycleCompleted(new MonitoringCycleOutcome(1, 1, 0));

        assertEquals(0, repository.saveAttempts);
        assertTrue(events.isEmpty());
        assertEquals(1, observed.size());
        assertTrue(observed.getFirst().report().isEmpty());
        assertTrue(observed.getFirst().persistedReportId().isEmpty());
        assertTrue(observed.getFirst().error().isPresent());
    }

    @Test
    void invalidPersistedIdIsNeverPublished() {
        RecordingRepository repository = new RecordingRepository(0L);
        List<NetScopeEvent> events = new ArrayList<>();
        SentinelCycleCoordinator coordinator = coordinator(
                repository, healthyAt(AT), () -> List.of(device(AT)),
                events::add, ignored -> { });

        coordinator.onCycleCompleted(new MonitoringCycleOutcome(1, 1, 0));

        assertEquals(1, repository.saveAttempts);
        assertTrue(events.isEmpty());
    }

    @Test
    void snapshotFailureAndPublisherFailureAreIsolatedFromLaterCycles() {
        RecordingRepository repository = new RecordingRepository(1L, 2L);
        AtomicInteger supplierCalls = new AtomicInteger();
        List<NetScopeEvent> events = new ArrayList<>();
        List<SentinelExecutionResult> observed = new ArrayList<>();
        SentinelCycleCoordinator coordinator = coordinator(
                repository, healthyAt(AT),
                () -> {
                    if (supplierCalls.getAndIncrement() == 0) {
                        throw new IllegalStateException("registry unavailable");
                    }
                    return List.of(device(AT));
                },
                event -> {
                    events.add(event);
                    if (events.size() == 1) {
                        throw new IllegalStateException("event hub unavailable");
                    }
                },
                observed::add);

        coordinator.onCycleCompleted(new MonitoringCycleOutcome(1, 1, 0));

        assertEquals(0, repository.saveAttempts);
        assertTrue(events.isEmpty());
        assertTrue(observed.isEmpty());

        coordinator.onCycleCompleted(new MonitoringCycleOutcome(2, 1, 1));

        assertEquals(1, repository.saveAttempts);
        assertEquals(1, events.size());
        assertEquals(2, supplierCalls.get());
        assertTrue(observed.isEmpty());

        coordinator.onCycleCompleted(new MonitoringCycleOutcome(3, 2, 2));

        assertEquals(2, repository.saveAttempts);
        assertEquals(2, events.size());
        assertTrue(observed.isEmpty());
    }

    @Test
    void observerFailureIsIsolatedAfterTheFirstCycle() {
        RecordingRepository repository = new RecordingRepository(1L, 2L);
        List<NetScopeEvent> events = new ArrayList<>();
        SentinelCycleCoordinator coordinator = coordinator(
                repository, healthyAt(AT), () -> List.of(device(AT)),
                events::add, ignored -> {
                    throw new IllegalStateException("observer failed");
                });

        coordinator.onCycleCompleted(new MonitoringCycleOutcome(1, 1, 0));
        coordinator.onCycleCompleted(new MonitoringCycleOutcome(2, 1, 1));

        assertEquals(2, repository.saveAttempts);
        assertEquals(2, events.size());
    }

    @Test
    void staleStartupHealthSnapshotNeverProducesCurrentFailureFindings() {
        RecordingRepository repository = new RecordingRepository(5L, 6L);
        List<NetScopeEvent> events = new ArrayList<>();
        NetworkHealthSnapshot staleSnapshot =
                healthAt(AT.minus(Duration.ofMinutes(10)), HealthStatus.UNAVAILABLE);
        SentinelCycleCoordinator coordinator = coordinator(
                repository, staleSnapshot, () -> List.of(offlineDevice(AT)),
                events::add, ignored -> { });

        coordinator.onCycleCompleted(new MonitoringCycleOutcome(1, 1, 0));
        coordinator.onCycleCompleted(new MonitoringCycleOutcome(2, 1, 1));

        assertEquals(2, repository.saveAttempts);
        assertEquals(2, events.size());
        for (DiagnosticReport report : repository.savedReports) {
            assertFalse(report.findings().stream()
                            .anyMatch(finding -> finding.id().equals("SNTL-GATEWAY-UNAVAILABLE")),
                    "stale startup gateway health must not drive a current diagnosis");
            DiagnosticFinding freshness = report.findings().stream()
                    .filter(finding -> finding.id().equals("SNTL-EVIDENCE-FRESHNESS"))
                    .findFirst().orElseThrow();
            assertEquals(DiagnosticSeverity.INFO, freshness.severity());
            assertEquals(DiagnosticCategory.UNKNOWN, freshness.category());
            assertTrue(freshness.supportingEvidence().stream().anyMatch(evidence ->
                    evidence.source().equals("Network health snapshot")
                            && evidence.observedAt().equals(Optional.of(AT.minus(Duration.ofMinutes(10))))
                            && evidence.observation().contains("age=PT10M")));
            assertTrue(report.findings().stream().anyMatch(finding ->
                    finding.id().equals("SNTL-DEVICE-OFFLINE-" + DEVICE_ID)));
        }
    }

    @Test
    void freshStartupHealthSnapshotIsStillUsedOnTransitionCycles() {
        RecordingRepository repository = new RecordingRepository(5L, 6L);
        SentinelCycleCoordinator coordinator = coordinator(
                repository, healthAt(AT.minus(Duration.ofMinutes(1)), HealthStatus.UNAVAILABLE),
                () -> List.of(offlineDevice(AT)), event -> { }, ignored -> { });

        coordinator.onCycleCompleted(new MonitoringCycleOutcome(1, 1, 0));
        coordinator.onCycleCompleted(new MonitoringCycleOutcome(2, 1, 1));

        assertEquals(2, repository.saveAttempts);
        for (DiagnosticReport report : repository.savedReports) {
            assertTrue(report.findings().stream()
                    .anyMatch(finding -> finding.id().equals("SNTL-GATEWAY-UNAVAILABLE")));
            assertTrue(report.findings().stream()
                    .noneMatch(finding -> finding.id().equals("SNTL-EVIDENCE-FRESHNESS")));
        }
    }

    @Test
    void transitionCycleUsesLatestHealthSnapshotFromSupplier() {
        RecordingRepository repository = new RecordingRepository(5L, 6L);
        AtomicInteger supplierCalls = new AtomicInteger();
        NetworkHealthSnapshot healthy = healthyAt(AT.minus(Duration.ofMinutes(1)));
        NetworkHealthSnapshot newerUnavailable =
                healthAt(AT, HealthStatus.UNAVAILABLE);
        NetworkHealthSnapshot[] current = {healthy};
        SentinelCycleCoordinator coordinator = coordinatorWithSupplier(
                repository, () -> {
                    supplierCalls.incrementAndGet();
                    return current[0];
                }, () -> List.of(device(AT)), event -> { }, ignored -> { });

        coordinator.onCycleCompleted(new MonitoringCycleOutcome(1, 1, 0));
        coordinator.onCycleCompleted(new MonitoringCycleOutcome(2, 1, 0));
        assertEquals(1, supplierCalls.get(),
                "unchanged cycles must not request health evidence or run Sentinel");

        current[0] = newerUnavailable;
        coordinator.onCycleCompleted(new MonitoringCycleOutcome(3, 1, 1));

        assertEquals(2, supplierCalls.get());
        assertEquals(2, repository.saveAttempts);
        assertFalse(repository.savedReports.getFirst().findings().stream()
                .anyMatch(finding -> finding.id().equals("SNTL-GATEWAY-UNAVAILABLE")));
        DiagnosticFinding gatewayFinding = repository.savedReports.get(1).findings().stream()
                .filter(finding -> finding.id().equals("SNTL-GATEWAY-UNAVAILABLE"))
                .findFirst().orElseThrow();
        assertTrue(gatewayFinding.supportingEvidence().stream().anyMatch(evidence ->
                evidence.source().equals("Network health snapshot")
                        && evidence.observedAt().equals(Optional.of(AT))));
    }

    @Test
    void latestStaleHealthSnapshotStillObservesExistingFreshnessRules() {
        RecordingRepository repository = new RecordingRepository(5L, 6L);
        NetworkHealthSnapshot fresh = healthyAt(AT.minus(Duration.ofMinutes(1)));
        NetworkHealthSnapshot staleUnavailable =
                healthAt(AT.minus(Duration.ofMinutes(10)), HealthStatus.UNAVAILABLE);
        NetworkHealthSnapshot[] current = {fresh};
        SentinelCycleCoordinator coordinator = coordinatorWithSupplier(
                repository, () -> current[0], () -> List.of(device(AT)),
                event -> { }, ignored -> { });

        coordinator.onCycleCompleted(new MonitoringCycleOutcome(1, 1, 0));
        current[0] = staleUnavailable;
        coordinator.onCycleCompleted(new MonitoringCycleOutcome(2, 1, 1));

        assertEquals(2, repository.saveAttempts);
        DiagnosticReport second = repository.savedReports.get(1);
        assertFalse(second.findings().stream()
                .anyMatch(finding -> finding.id().equals("SNTL-GATEWAY-UNAVAILABLE")));
        DiagnosticFinding freshness = second.findings().stream()
                .filter(finding -> finding.id().equals("SNTL-EVIDENCE-FRESHNESS"))
                .findFirst().orElseThrow();
        assertTrue(freshness.supportingEvidence().stream().anyMatch(evidence ->
                evidence.source().equals("Network health snapshot")
                        && evidence.observedAt().equals(
                                Optional.of(AT.minus(Duration.ofMinutes(10))))
                        && evidence.observation().contains("age=PT10M")));
    }

    @Test
    void runsSynchronouslyOnCallerThreadWithoutCreatingAScheduler() {
        RecordingRepository repository = new RecordingRepository(9L);
        String callerThread = Thread.currentThread().getName();
        List<NetScopeEvent> events = new ArrayList<>();
        SentinelCycleCoordinator coordinator = coordinator(
                repository, healthyAt(AT), () -> List.of(device(AT)),
                events::add, ignored -> { });

        coordinator.onCycleCompleted(new MonitoringCycleOutcome(1, 1, 0));

        assertEquals(callerThread, repository.saveThreadName);
        assertTrue(events.size() == 1);
        assertFalse(Thread.getAllStackTraces().keySet().stream()
                .anyMatch(thread -> thread.getName().startsWith("netscope-sentinel")));
    }

    @Test
    void cycleOutcomeValidatesItsCounts() {
        assertTrue(new MonitoringCycleOutcome(1, 2, 1).statusChanged());
        assertFalse(new MonitoringCycleOutcome(1, 2, 0).statusChanged());
        assertThrows(IllegalArgumentException.class,
                () -> new MonitoringCycleOutcome(0, 1, 0));
        assertThrows(IllegalArgumentException.class,
                () -> new MonitoringCycleOutcome(1, -1, 0));
        assertThrows(IllegalArgumentException.class,
                () -> new MonitoringCycleOutcome(1, 1, 2));
        assertThrows(IllegalArgumentException.class,
                () -> new MonitoringCycleOutcome(1, 1, -1));
    }

    private static SentinelCycleCoordinator coordinator(
            RecordingRepository repository,
            NetworkHealthSnapshot startupHealthSnapshot,
            Supplier<List<DeviceMonitoringSnapshot>> snapshots,
            NetScopeEventPublisher publisher,
            java.util.function.Consumer<SentinelExecutionResult> observer) {
        SentinelDiagnosticEngine engine = new SentinelDiagnosticEngine(
                Clock.fixed(AT, ZoneOffset.UTC), new SentinelConfiguration(MAX_EVIDENCE_AGE));
        SentinelDiagnosticRunner runner = new SentinelDiagnosticRunner(engine, repository);
        return new SentinelCycleCoordinator(
                runner, startupHealthSnapshot, snapshots, publisher, observer);
    }

    private static SentinelCycleCoordinator coordinatorWithSupplier(
            RecordingRepository repository,
            Supplier<NetworkHealthSnapshot> healthSnapshotSupplier,
            Supplier<List<DeviceMonitoringSnapshot>> snapshots,
            NetScopeEventPublisher publisher,
            java.util.function.Consumer<SentinelExecutionResult> observer) {
        SentinelDiagnosticEngine engine = new SentinelDiagnosticEngine(
                Clock.fixed(AT, ZoneOffset.UTC), new SentinelConfiguration(MAX_EVIDENCE_AGE));
        SentinelDiagnosticRunner runner = new SentinelDiagnosticRunner(engine, repository);
        return new SentinelCycleCoordinator(
                runner, healthSnapshotSupplier, snapshots, publisher, observer);
    }

    private static NetworkHealthSnapshot healthyAt(Instant measuredAt) {
        return healthAt(measuredAt, HealthStatus.HEALTHY);
    }

    private static NetworkHealthSnapshot healthAt(Instant measuredAt, HealthStatus gatewayStatus) {
        return new NetworkHealthSnapshot(
                gatewayStatus, HealthStatus.HEALTHY, Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(),
                NetworkQualityAssessment.unknown(), measuredAt);
    }

    private static DeviceMonitoringSnapshot device(Instant evaluatedAt) {
        return new DeviceMonitoringSnapshot(
                DEVICE_ID, Optional.of("workstation"), Set.of("192.0.2.10"),
                new DeviceMonitoringStatus(DeviceStatus.ONLINE, 0),
                Optional.of(evaluatedAt), Optional.of(evaluatedAt));
    }

    private static DeviceMonitoringSnapshot offlineDevice(Instant evaluatedAt) {
        return new DeviceMonitoringSnapshot(
                DEVICE_ID, Optional.of("workstation"), Set.of("192.0.2.10"),
                new DeviceMonitoringStatus(DeviceStatus.OFFLINE, 3),
                Optional.of(evaluatedAt), Optional.of(evaluatedAt));
    }

    private static final class RecordingRepository implements DiagnosticHistoryRepository {
        private final List<Long> ids = new ArrayList<>();
        private final List<Long> savedIds = new ArrayList<>();
        private final List<DiagnosticReport> savedReports = new ArrayList<>();
        private long nextId;
        private int saveAttempts;
        private RuntimeException failNextSave;
        private String saveThreadName;

        private RecordingRepository(long... ids) {
            for (long id : ids) {
                this.ids.add(id);
            }
        }

        @Override
        public Optional<StoredDiagnosticReport> findLatest() {
            return Optional.empty();
        }

        @Override
        public List<StoredDiagnosticReport> findRecent(int limit) {
            return List.of();
        }

        @Override
        public Optional<StoredDiagnosticReport> findById(long id) {
            return Optional.empty();
        }

        @Override
        public long save(DiagnosticReport report) {
            saveAttempts++;
            saveThreadName = Thread.currentThread().getName();
            if (failNextSave != null) {
                RuntimeException failure = failNextSave;
                failNextSave = null;
                throw failure;
            }
            long id;
            if (!ids.isEmpty()) {
                id = ids.removeFirst();
            } else {
                id = nextId;
            }
            savedIds.add(id);
            savedReports.add(report);
            return id;
        }
    }
}
