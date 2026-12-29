package com.netscope.monitoring;

import com.netscope.core.discovery.DeviceRegistry;
import com.netscope.core.model.DeviceObservation;
import com.netscope.core.model.DeviceRecord;
import com.netscope.core.model.DiscoverySource;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.text.MessageFormat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NetworkMonitoringServiceTest {

    @Test
    void startAndCloseManageTheMonitoringLifecycle() throws Exception {
        AtomicInteger registryReads = new AtomicInteger();
        CountDownLatch firstCycle = new CountDownLatch(1);
        DeviceRegistry registry = new DeviceRegistry() {
            @Override
            public DeviceRecord register(DeviceObservation observation) {
                throw new UnsupportedOperationException("Not used in this test");
            }

            @Override
            public List<DeviceRecord> getAllDevices() {
                registryReads.incrementAndGet();
                firstCycle.countDown();
                return List.of();
            }
        };

        NetworkMonitoringService service = new NetworkMonitoringService(
                registry, ignored -> true,
                new MonitoringConfiguration(Duration.ofMillis(20), 3));
        service.start();
        assertTrue(firstCycle.await(1, TimeUnit.SECONDS));
        service.close();
        int readsAtShutdown = registryReads.get();
        Thread.sleep(80);

        assertEquals(readsAtShutdown, registryReads.get());
    }

    @Test
    void firstCycleCallbackRunsOnceAndItsFailureDoesNotStopMonitoring() throws Exception {
        AtomicInteger registryReads = new AtomicInteger();
        AtomicInteger callbackCalls = new AtomicInteger();
        CountDownLatch twoCycles = new CountDownLatch(2);
        DeviceRegistry registry = new DeviceRegistry() {
            @Override
            public DeviceRecord register(DeviceObservation observation) {
                throw new UnsupportedOperationException("Not used in this test");
            }

            @Override
            public List<DeviceRecord> getAllDevices() {
                registryReads.incrementAndGet();
                twoCycles.countDown();
                return List.of();
            }
        };
        NetworkMonitoringService service = new NetworkMonitoringService(
                registry, ignored -> true,
                new MonitoringConfiguration(Duration.ofMillis(20), 3));
        service.start(() -> {
            callbackCalls.incrementAndGet();
            throw new IllegalStateException("diagnostics unavailable");
        });

        try {
            assertTrue(twoCycles.await(1, TimeUnit.SECONDS));
            assertTrue(registryReads.get() >= 2);
            assertEquals(1, callbackCalls.get());
        } finally {
            service.close();
        }
    }

    @Test
    void logsCycleMetricsAndOnlyStatusTransitions() {
        UUID deviceId = UUID.randomUUID();
        DeviceRecord device = new DeviceRecord(deviceId, null, null, "en0",
                Set.of("192.0.2.10"), Set.of(DiscoverySource.ACTIVE_PROBE),
                Instant.EPOCH, Instant.EPOCH);
        DeviceRegistry registry = new DeviceRegistry() {
            @Override
            public DeviceRecord register(DeviceObservation observation) {
                throw new UnsupportedOperationException("Not used in this test");
            }

            @Override
            public List<DeviceRecord> getAllDevices() {
                return List.of(device);
            }
        };
        AtomicBoolean reachable = new AtomicBoolean(true);
        NetworkMonitoringService service = new NetworkMonitoringService(
                registry, ignored -> reachable.get(),
                new MonitoringConfiguration(Duration.ofSeconds(30), 3));

        Logger logger = Logger.getLogger(NetworkMonitoringService.class.getName());
        Level previousLevel = logger.getLevel();
        boolean previousParentHandlers = logger.getUseParentHandlers();
        List<String> messages = new ArrayList<>();
        Handler capture = new Handler() {
            @Override
            public void publish(LogRecord record) {
                messages.add(MessageFormat.format(
                        record.getMessage(), record.getParameters()));
            }

            @Override
            public void flush() {}

            @Override
            public void close() {}
        };
        capture.setLevel(Level.ALL);
        logger.addHandler(capture);
        logger.setLevel(Level.INFO);
        logger.setUseParentHandlers(false);
        try {
            service.runMonitoringCycle();
            reachable.set(false);
            service.runMonitoringCycle();
        } finally {
            logger.removeHandler(capture);
            logger.setLevel(previousLevel);
            logger.setUseParentHandlers(previousParentHandlers);
        }

        assertTrue(messages.stream().anyMatch(message -> message.contains("cycle #1 started")));
        assertTrue(messages.stream().anyMatch(message -> message.contains(
                "cycle #1 completed: devicesChecked=1, successfulProbes=1, failedProbes=0")));
        assertTrue(messages.stream().anyMatch(message -> message.contains("durationMs=")));
        assertTrue(messages.stream().anyMatch(message -> message.contains("UNKNOWN -> ONLINE")));
        assertTrue(messages.stream().anyMatch(message -> message.contains("cycle #2 started")));
        assertTrue(messages.stream().anyMatch(message -> message.contains(
                "cycle #2 completed: devicesChecked=1, successfulProbes=0, failedProbes=1")));
        assertTrue(messages.stream().anyMatch(message -> message.contains(
                "ONLINE -> SUSPECTED_OFFLINE")));
    }

    @Test
    void bulkSnapshotIncludesDeviceIdentityAndImmutableTimestampedState() {
        UUID deviceId = UUID.randomUUID();
        Instant evaluatedAt = Instant.parse("2026-01-01T12:00:00Z");
        DeviceRecord device = new DeviceRecord(deviceId, null, "workstation", "en0",
                Set.of("192.0.2.20", "2001:db8::20"), Set.of(DiscoverySource.ACTIVE_PROBE),
                evaluatedAt.minusSeconds(60), evaluatedAt.minusSeconds(60));
        NetworkMonitoringService service = serviceFor(device, ignored -> true,
                Clock.fixed(evaluatedAt, ZoneOffset.UTC));
        service.runMonitoringCycle();

        List<DeviceMonitoringSnapshot> snapshot = service.getMonitoringSnapshot();

        assertEquals(1, snapshot.size());
        DeviceMonitoringSnapshot deviceSnapshot = snapshot.getFirst();
        assertEquals(deviceId, deviceSnapshot.deviceId());
        assertEquals(java.util.Optional.of("workstation"), deviceSnapshot.hostname());
        assertEquals(device.ipAddresses(), deviceSnapshot.ipAddresses());
        assertEquals(new DeviceMonitoringStatus(DeviceStatus.ONLINE, 0), deviceSnapshot.status());
        assertEquals(java.util.Optional.of(evaluatedAt), deviceSnapshot.lastEvaluatedAt());
        assertEquals(java.util.Optional.of(evaluatedAt), deviceSnapshot.statusChangedAt());
        assertThrows(UnsupportedOperationException.class,
                () -> snapshot.add(deviceSnapshot));
        assertThrows(UnsupportedOperationException.class,
                () -> deviceSnapshot.ipAddresses().add("192.0.2.21"));
        service.close();
    }

    @Test
    void bulkSnapshotRepresentsNeverEvaluatedDevicesAsUnknownWithoutInventingTimes() {
        DeviceRecord device = new DeviceRecord(UUID.randomUUID(), null, null, "en0",
                Set.of("192.0.2.30"), Set.of(DiscoverySource.ACTIVE_PROBE),
                Instant.EPOCH, Instant.EPOCH);
        NetworkMonitoringService service = serviceFor(device, ignored -> true,
                Clock.fixed(Instant.parse("2026-01-01T12:00:00Z"), ZoneOffset.UTC));

        DeviceMonitoringSnapshot snapshot = service.getMonitoringSnapshot().getFirst();

        assertEquals(DeviceStatus.UNKNOWN, snapshot.status().status());
        assertTrue(snapshot.lastEvaluatedAt().isEmpty());
        assertTrue(snapshot.statusChangedAt().isEmpty());
        service.close();
    }

    @Test
    void bulkSnapshotWaitsForAnInFlightCycleInsteadOfReturningPartialState() throws Exception {
        UUID deviceId = UUID.randomUUID();
        DeviceRecord device = new DeviceRecord(deviceId, null, null, "en0",
                Set.of("192.0.2.20"), Set.of(DiscoverySource.ACTIVE_PROBE),
                Instant.EPOCH, Instant.EPOCH);
        CountDownLatch probeStarted = new CountDownLatch(1);
        CountDownLatch allowProbeToFinish = new CountDownLatch(1);
        NetworkMonitoringService service = serviceFor(device, ignored -> {
            probeStarted.countDown();
            if (!allowProbeToFinish.await(1, TimeUnit.SECONDS)) {
                throw new IllegalStateException("test did not release probe");
            }
            return true;
        }, Clock.fixed(Instant.parse("2026-01-01T12:00:00Z"), ZoneOffset.UTC));
        AtomicReference<List<DeviceMonitoringSnapshot>> snapshot = new AtomicReference<>();
        CountDownLatch snapshotStarted = new CountDownLatch(1);
        CountDownLatch snapshotReturned = new CountDownLatch(1);

        Thread cycleThread = new Thread(service::runMonitoringCycle);
        cycleThread.start();
        assertTrue(probeStarted.await(1, TimeUnit.SECONDS));
        Thread snapshotThread = new Thread(() -> {
            snapshotStarted.countDown();
            snapshot.set(service.getMonitoringSnapshot());
            snapshotReturned.countDown();
        });
        snapshotThread.start();
        assertTrue(snapshotStarted.await(1, TimeUnit.SECONDS));
        assertFalse(snapshotReturned.await(50, TimeUnit.MILLISECONDS));
        allowProbeToFinish.countDown();
        assertTrue(snapshotReturned.await(1, TimeUnit.SECONDS));
        cycleThread.join(1_000);
        snapshotThread.join(1_000);

        assertEquals(DeviceStatus.ONLINE, snapshot.get().getFirst().status().status());
        service.close();
    }

    @Test
    void publishesOnlyActualStatusTransitionsWithStructuredPayloads() {
        UUID deviceId = UUID.randomUUID();
        DeviceRecord device = new DeviceRecord(deviceId, null, "workstation", "en0",
                Set.of("192.0.2.40"), Set.of(DiscoverySource.ACTIVE_PROBE),
                Instant.EPOCH, Instant.EPOCH);
        DeviceRegistry registry = registryFor(List.of(device));
        Instant t0 = Instant.parse("2026-01-01T12:00:00Z");
        Instant t1 = t0.plusSeconds(30);
        Instant t2 = t0.plusSeconds(60);
        Instant t3 = t0.plusSeconds(90);
        Instant t4 = t0.plusSeconds(120);
        Instant t5 = t0.plusSeconds(150);
        MutableClock clock = new MutableClock(t0);
        AtomicBoolean reachable = new AtomicBoolean(true);
        List<NetScopeEvent> events = new ArrayList<>();
        NetworkMonitoringService service = new NetworkMonitoringService(
                registry, ignored -> reachable.get(),
                new MonitoringConfiguration(Duration.ofSeconds(30), 3), clock, events::add);

        try {
            service.runMonitoringCycle();
            clock.set(t1);
            reachable.set(false);
            service.runMonitoringCycle();
            clock.set(t2);
            service.runMonitoringCycle();
            clock.set(t3);
            service.runMonitoringCycle();
            clock.set(t4);
            reachable.set(true);
            service.runMonitoringCycle();
            clock.set(t5);
            service.runMonitoringCycle();
        } finally {
            service.close();
        }

        assertEquals(4, events.size());
        List<DeviceStatusChangedEvent> changes = events.stream()
                .map(DeviceStatusChangedEvent.class::cast)
                .toList();
        assertTransition(changes.get(0), deviceId,
                DeviceStatus.UNKNOWN, DeviceStatus.ONLINE, 0, t0, t0);
        assertTransition(changes.get(1), deviceId,
                DeviceStatus.ONLINE, DeviceStatus.SUSPECTED_OFFLINE, 1, t1, t1);
        assertTransition(changes.get(2), deviceId,
                DeviceStatus.SUSPECTED_OFFLINE, DeviceStatus.OFFLINE, 3, t3, t3);
        assertTransition(changes.get(3), deviceId,
                DeviceStatus.OFFLINE, DeviceStatus.ONLINE, 0, t4, t4);
        Set<UUID> eventIds = new HashSet<>();
        for (DeviceStatusChangedEvent change : changes) {
            assertTrue(eventIds.add(change.eventId()));
        }
    }

    @Test
    void publisherFailureDoesNotStopCycleOrPreventOtherDeviceEvents() {
        UUID firstId = UUID.randomUUID();
        UUID secondId = UUID.randomUUID();
        List<DeviceRecord> devices = List.of(
                new DeviceRecord(firstId, null, null, "en0",
                        Set.of("192.0.2.50"), Set.of(DiscoverySource.ACTIVE_PROBE),
                        Instant.EPOCH, Instant.EPOCH),
                new DeviceRecord(secondId, null, null, "en0",
                        Set.of("192.0.2.51"), Set.of(DiscoverySource.ACTIVE_PROBE),
                        Instant.EPOCH, Instant.EPOCH));
        AtomicInteger publishAttempts = new AtomicInteger();
        NetScopeEventPublisher failingPublisher = event -> {
            publishAttempts.incrementAndGet();
            throw new IllegalStateException("event hub unavailable");
        };
        NetworkMonitoringService service = new NetworkMonitoringService(
                registryFor(devices), ignored -> true,
                new MonitoringConfiguration(Duration.ofSeconds(30), 3),
                Clock.fixed(Instant.parse("2026-01-01T12:00:00Z"), ZoneOffset.UTC),
                failingPublisher);

        try {
            service.runMonitoringCycle();

            assertEquals(2, publishAttempts.get());
            assertEquals(DeviceStatus.ONLINE, service.getStatus(firstId).status());
            assertEquals(DeviceStatus.ONLINE, service.getStatus(secondId).status());
            assertEquals(2, service.getMonitoringSnapshot().size());

            service.runMonitoringCycle();
            assertEquals(2, publishAttempts.get());
        } finally {
            service.close();
        }
    }

    @Test
    void cycleObserverReportsTransitionCountsAndRunsOnExistingMonitoringThread() throws Exception {
        UUID firstId = UUID.randomUUID();
        UUID secondId = UUID.randomUUID();
        List<DeviceRecord> devices = List.of(
                new DeviceRecord(firstId, null, null, "en0",
                        Set.of("192.0.2.80"), Set.of(DiscoverySource.ACTIVE_PROBE),
                        Instant.EPOCH, Instant.EPOCH),
                new DeviceRecord(secondId, null, null, "en0",
                        Set.of("192.0.2.81"), Set.of(DiscoverySource.ACTIVE_PROBE),
                        Instant.EPOCH, Instant.EPOCH));
        Set<UUID> reachable = java.util.concurrent.ConcurrentHashMap.newKeySet();
        reachable.add(firstId);
        reachable.add(secondId);
        List<MonitoringCycleOutcome> outcomes = new java.util.ArrayList<>();
        List<String> observerThreads = new java.util.ArrayList<>();
        CountDownLatch fiveCycles = new CountDownLatch(5);
        NetworkMonitoringService service = new NetworkMonitoringService(
                registryFor(devices), device -> reachable.contains(device.id()),
                new MonitoringConfiguration(Duration.ofMillis(20), 1));

        service.start(outcome -> {
            outcomes.add(outcome);
            observerThreads.add(Thread.currentThread().getName());
            if (outcome.cycleNumber() == 1) {
                reachable.remove(firstId);
            } else if (outcome.cycleNumber() == 2) {
                reachable.remove(secondId);
            } else if (outcome.cycleNumber() == 3) {
                reachable.add(firstId);
                reachable.add(secondId);
            }
            fiveCycles.countDown();
        });

        try {
            assertTrue(fiveCycles.await(2, TimeUnit.SECONDS));
        } finally {
            service.close();
        }

        assertTrue(outcomes.size() >= 5);
        assertEquals(new MonitoringCycleOutcome(1, 2, 2), outcomes.get(0));
        assertEquals(new MonitoringCycleOutcome(2, 2, 1), outcomes.get(1));
        assertEquals(new MonitoringCycleOutcome(3, 2, 1), outcomes.get(2));
        assertEquals(new MonitoringCycleOutcome(4, 2, 2), outcomes.get(3));
        assertFalse(outcomes.get(4).statusChanged());
        assertEquals(2, outcomes.get(4).devicesChecked());
        assertTrue(observerThreads.stream()
                .allMatch(name -> name.equals("netscope-monitoring")));
    }

    @Test
    void cycleObserverFailureDoesNotStopLaterCyclesOrStatusUpdates() throws Exception {
        UUID deviceId = UUID.randomUUID();
        DeviceRecord device = new DeviceRecord(deviceId, null, null, "en0",
                Set.of("192.0.2.82"), Set.of(DiscoverySource.ACTIVE_PROBE),
                Instant.EPOCH, Instant.EPOCH);
        AtomicInteger observerCalls = new AtomicInteger();
        CountDownLatch threeCycles = new CountDownLatch(3);
        NetworkMonitoringService service = new NetworkMonitoringService(
                registryFor(List.of(device)), ignored -> true,
                new MonitoringConfiguration(Duration.ofMillis(20), 3));

        service.start(outcome -> {
            observerCalls.incrementAndGet();
            threeCycles.countDown();
            throw new IllegalStateException("observer unavailable");
        });

        try {
            assertTrue(threeCycles.await(1, TimeUnit.SECONDS));
            assertTrue(observerCalls.get() >= 3);
            assertEquals(DeviceStatus.ONLINE, service.getStatus(deviceId).status());
        } finally {
            service.close();
        }
    }

    private void assertTransition(
            DeviceStatusChangedEvent event,
            UUID deviceId,
            DeviceStatus previous,
            DeviceStatus current,
            int consecutiveFailures,
            Instant occurredAt,
            Instant evaluatedAt) {
        assertEquals(deviceId, event.deviceId());
        assertEquals(previous, event.previousStatus());
        assertEquals(current, event.currentStatus());
        assertEquals(consecutiveFailures, event.consecutiveFailures());
        assertEquals(occurredAt, event.occurredAt());
        assertEquals(evaluatedAt, event.evaluatedAt());
    }

    private DeviceRegistry registryFor(List<DeviceRecord> devices) {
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

    private static final class MutableClock extends Clock {
        private Instant instant;

        private MutableClock(Instant instant) {
            this.instant = instant;
        }

        void set(Instant instant) {
            this.instant = instant;
        }

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }

    private NetworkMonitoringService serviceFor(
            DeviceRecord device, DeviceProbe probe, Clock clock) {
        DeviceRegistry registry = new DeviceRegistry() {
            @Override
            public DeviceRecord register(DeviceObservation observation) {
                throw new UnsupportedOperationException("Not used in this test");
            }

            @Override
            public List<DeviceRecord> getAllDevices() {
                return List.of(device);
            }
        };
        return new NetworkMonitoringService(registry, probe,
                new MonitoringConfiguration(Duration.ofSeconds(30), 3), clock);
    }
}
