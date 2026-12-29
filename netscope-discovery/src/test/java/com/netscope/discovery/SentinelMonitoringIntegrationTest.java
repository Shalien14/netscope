package com.netscope.discovery;

import com.netscope.core.discovery.DeviceRegistry;
import com.netscope.core.model.DeviceObservation;
import com.netscope.core.model.DeviceRecord;
import com.netscope.core.model.DiscoverySource;
import com.netscope.monitoring.DeviceMonitoringSnapshot;
import com.netscope.monitoring.DeviceStatus;
import com.netscope.monitoring.DeviceStatusChangedEvent;
import com.netscope.monitoring.DiagnosticHistoryRepository;
import com.netscope.monitoring.DiagnosticReport;
import com.netscope.monitoring.HealthStatus;
import com.netscope.monitoring.MonitoringConfiguration;
import com.netscope.monitoring.NetworkHealthSnapshot;
import com.netscope.monitoring.NetworkMonitoringService;
import com.netscope.monitoring.NetworkQualityAssessment;
import com.netscope.monitoring.SentinelCycleCoordinator;
import com.netscope.monitoring.SentinelDiagnosticEngine;
import com.netscope.monitoring.SentinelDiagnosticRunner;
import com.netscope.monitoring.SentinelReportPublishedEvent;
import com.netscope.monitoring.SentinelRuntimeConfiguration;
import com.netscope.monitoring.StoredDiagnosticReport;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SentinelMonitoringIntegrationTest {

    @Test
    void sentinelRunsOnFirstCycleAndOnTransitionCyclesWithHubOrderingAndSingleObserver() throws Exception {
        UUID firstId = UUID.randomUUID();
        UUID secondId = UUID.randomUUID();
        List<DeviceRecord> devices = List.of(
                new DeviceRecord(firstId, null, null, "en0",
                        Set.of("192.0.2.90"), Set.of(DiscoverySource.ACTIVE_PROBE),
                        Instant.EPOCH, Instant.EPOCH),
                new DeviceRecord(secondId, null, null, "en0",
                        Set.of("192.0.2.91"), Set.of(DiscoverySource.ACTIVE_PROBE),
                        Instant.EPOCH, Instant.EPOCH));
        DeviceRegistry registry = registryFor(devices);
        AtomicBoolean reachable = new AtomicBoolean(true);
        InProcessNetScopeEventHub hub = new InProcessNetScopeEventHub(64, 64);
        BlockingQueue<SequencedNetScopeEvent> received = new LinkedBlockingQueue<>();
        hub.subscribe(received::add);
        AtomicLong persistedIds = new AtomicLong(100L);
        List<DiagnosticReport> savedReports = new ArrayList<>();
        DiagnosticHistoryRepository repository = new RecordingRepository(persistedIds, savedReports);
        SentinelDiagnosticRunner runner = new SentinelDiagnosticRunner(
                new SentinelDiagnosticEngine(
                        SentinelRuntimeConfiguration.defaults().diagnosticConfiguration()),
                repository);
        NetworkMonitoringService service = new NetworkMonitoringService(
                registry, device -> reachable.get(),
                new MonitoringConfiguration(Duration.ofHours(1), 3), hub);
        AtomicInteger observerCalls = new AtomicInteger();
        List<String> observerThreads = new ArrayList<>();
        SentinelCycleCoordinator coordinator = new SentinelCycleCoordinator(
                runner, freshHealth(),
                service::getMonitoringSnapshot, hub,
                result -> {
                    observerCalls.incrementAndGet();
                    observerThreads.add(Thread.currentThread().getName());
                });

        try {
            service.start(coordinator::onCycleCompleted);

            SequencedNetScopeEvent firstDevice = take(received);
            SequencedNetScopeEvent secondDevice = take(received);
            SequencedNetScopeEvent firstSentinel = take(received);
            assertDeviceTransition(firstDevice, 1L, DeviceStatus.UNKNOWN, DeviceStatus.ONLINE);
            assertDeviceTransition(secondDevice, 2L, DeviceStatus.UNKNOWN, DeviceStatus.ONLINE);
            assertSentinelPublished(firstSentinel, 3L, 100L, savedReports.get(0));
            assertEquals(1, observerCalls.get());
            assertEquals("netscope-monitoring", observerThreads.getFirst());

            service.runMonitoringCycle();
            assertNull(received.poll(100, TimeUnit.MILLISECONDS),
                    "unchanged cycle must not publish device or Sentinel events");

            reachable.set(false);
            service.runMonitoringCycle();
            assertDeviceTransition(take(received), 4L,
                    DeviceStatus.ONLINE, DeviceStatus.SUSPECTED_OFFLINE);
            assertDeviceTransition(take(received), 5L,
                    DeviceStatus.ONLINE, DeviceStatus.SUSPECTED_OFFLINE);
            assertSentinelPublished(take(received), 6L, 101L, savedReports.get(1));
            assertEquals(2, savedReports.size());

            service.runMonitoringCycle();
            assertNull(received.poll(100, TimeUnit.MILLISECONDS),
                    "failed probes before a status transition must not rerun Sentinel");

            service.runMonitoringCycle();
            assertDeviceTransition(take(received), 7L,
                    DeviceStatus.SUSPECTED_OFFLINE, DeviceStatus.OFFLINE);
            assertDeviceTransition(take(received), 8L,
                    DeviceStatus.SUSPECTED_OFFLINE, DeviceStatus.OFFLINE);
            assertSentinelPublished(take(received), 9L, 102L, savedReports.get(2));
            assertEquals(3, savedReports.size());
            assertEquals(1, observerCalls.get());
        } finally {
            service.close();
            hub.close();
        }
    }

    @Test
    void coordinatorAddsNoSchedulerAndUsesTheExistingMonitoringThread() throws Exception {
        InProcessNetScopeEventHub hub = new InProcessNetScopeEventHub(16, 16);
        List<String> sentinelThreads = new java.util.concurrent.CopyOnWriteArrayList<>();
        DiagnosticHistoryRepository repository = new RecordingRepository(
                new AtomicLong(1L), new ArrayList<>()) {
            @Override
            public long save(DiagnosticReport report) {
                sentinelThreads.add(Thread.currentThread().getName());
                return super.save(report);
            }
        };
        SentinelDiagnosticRunner runner = new SentinelDiagnosticRunner(
                new SentinelDiagnosticEngine(), repository);
        NetworkMonitoringService service = new NetworkMonitoringService(
                registryFor(List.of()), ignored -> true,
                new MonitoringConfiguration(Duration.ofHours(1), 3), hub);
        SentinelCycleCoordinator coordinator = new SentinelCycleCoordinator(
                runner, freshHealth(), service::getMonitoringSnapshot, hub, ignored -> { });

        try {
            service.start(coordinator::onCycleCompleted);
            awaitTrue(() -> sentinelThreads.size() == 1);
            assertEquals("netscope-monitoring", sentinelThreads.getFirst());
            long monitoringThreads = Thread.getAllStackTraces().keySet().stream()
                    .filter(Thread::isAlive)
                    .filter(thread -> thread.getName().equals("netscope-monitoring"))
                    .count();
            assertEquals(1, monitoringThreads);
            assertTrue(Thread.getAllStackTraces().keySet().stream()
                    .filter(Thread::isAlive)
                    .noneMatch(thread -> thread.getName().startsWith("netscope-sentinel")));
        } finally {
            service.close();
            hub.close();
        }
        awaitTrue(() -> Thread.getAllStackTraces().keySet().stream()
                .noneMatch(thread -> thread.isAlive()
                        && thread.getName().equals("netscope-monitoring")));
    }

    private static void assertDeviceTransition(
            SequencedNetScopeEvent sequenced,
            long sequence,
            DeviceStatus previous,
            DeviceStatus current) {
        assertEquals(sequence, sequenced.sequence());
        DeviceStatusChangedEvent event =
                assertInstanceOf(DeviceStatusChangedEvent.class, sequenced.event());
        assertEquals(previous, event.previousStatus());
        assertEquals(current, event.currentStatus());
    }

    private static void assertSentinelPublished(
            SequencedNetScopeEvent sequenced,
            long sequence,
            long reportId,
            DiagnosticReport report) {
        assertEquals(sequence, sequenced.sequence());
        SentinelReportPublishedEvent event =
                assertInstanceOf(SentinelReportPublishedEvent.class, sequenced.event());
        assertEquals(reportId, event.reportId());
        assertEquals(report.findings().size(), event.findingCount());
        assertEquals(report.generatedAt(), event.occurredAt());
    }

    private static SequencedNetScopeEvent take(BlockingQueue<SequencedNetScopeEvent> queue)
            throws InterruptedException {
        SequencedNetScopeEvent event = queue.poll(2, TimeUnit.SECONDS);
        assertNotNull(event, "timed out waiting for an event");
        return event;
    }

    private static void awaitTrue(java.util.function.BooleanSupplier condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        while (System.nanoTime() < deadline) {
            if (condition.getAsBoolean()) {
                return;
            }
            Thread.sleep(10);
        }
        assertTrue(condition.getAsBoolean(), "condition was not met in time");
    }

    private static NetworkHealthSnapshot freshHealth() {
        return new NetworkHealthSnapshot(
                HealthStatus.HEALTHY, HealthStatus.HEALTHY, Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(),
                NetworkQualityAssessment.unknown(), Instant.now());
    }

    private static DeviceRegistry registryFor(List<DeviceRecord> devices) {
        return new DeviceRegistry() {
            @Override
            public DeviceRecord register(DeviceObservation observation) {
                throw new UnsupportedOperationException("Not used in this test");
            }

            @Override
            public List<DeviceRecord> getAllDevices() {
                return devices;
            }
        };
    }

    private static class RecordingRepository implements DiagnosticHistoryRepository {
        private final AtomicLong nextId;
        private final List<DiagnosticReport> savedReports;

        private RecordingRepository(AtomicLong nextId, List<DiagnosticReport> savedReports) {
            this.nextId = nextId;
            this.savedReports = savedReports;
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
            savedReports.add(report);
            return nextId.getAndIncrement();
        }
    }
}
