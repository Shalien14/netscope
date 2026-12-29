package com.netscope.discovery;

import com.netscope.core.discovery.DeviceRegistry;
import com.netscope.core.model.DeviceObservation;
import com.netscope.core.model.DeviceRecord;
import com.netscope.core.model.DiscoverySource;
import com.netscope.monitoring.DeviceStatus;
import com.netscope.monitoring.DeviceStatusChangedEvent;
import com.netscope.monitoring.MonitoringConfiguration;
import com.netscope.monitoring.NetworkMonitoringService;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class MonitoringEventHubWiringTest {

    @Test
    void monitoringPublishesTransitionsThroughHubInOrder() throws Exception {
        UUID deviceId = UUID.randomUUID();
        DeviceRecord device = new DeviceRecord(deviceId, null, null, "en0",
                Set.of("192.0.2.60"), Set.of(DiscoverySource.ACTIVE_PROBE),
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
        InProcessNetScopeEventHub hub = new InProcessNetScopeEventHub(8, 8);
        BlockingQueue<SequencedNetScopeEvent> received = new LinkedBlockingQueue<>();
        hub.subscribe(received::add);
        AtomicBoolean reachable = new AtomicBoolean(true);
        try (NetworkMonitoringService service = new NetworkMonitoringService(
                registry, ignored -> reachable.get(),
                new MonitoringConfiguration(Duration.ofSeconds(30), 3), hub)) {
            service.runMonitoringCycle();
            assertTransition(take(received), 1L, DeviceStatus.UNKNOWN, DeviceStatus.ONLINE, 0);
            assertNull(received.poll(50, TimeUnit.MILLISECONDS));

            reachable.set(false);
            service.runMonitoringCycle();
            assertTransition(take(received), 2L,
                    DeviceStatus.ONLINE, DeviceStatus.SUSPECTED_OFFLINE, 1);

            service.runMonitoringCycle();
            assertNull(received.poll(50, TimeUnit.MILLISECONDS));

            service.runMonitoringCycle();
            assertTransition(take(received), 3L,
                    DeviceStatus.SUSPECTED_OFFLINE, DeviceStatus.OFFLINE, 3);
            assertEquals(DeviceStatus.OFFLINE, service.getStatus(deviceId).status());
        } finally {
            hub.close();
        }
    }

    private static SequencedNetScopeEvent take(BlockingQueue<SequencedNetScopeEvent> queue)
            throws InterruptedException {
        SequencedNetScopeEvent event = queue.poll(1, TimeUnit.SECONDS);
        assertNotNull(event, "timed out waiting for monitoring event");
        return event;
    }

    private static void assertTransition(
            SequencedNetScopeEvent sequenced,
            long expectedSequence,
            DeviceStatus previous,
            DeviceStatus current,
            int consecutiveFailures) {
        assertEquals(expectedSequence, sequenced.sequence());
        DeviceStatusChangedEvent event = assertInstanceOf(
                DeviceStatusChangedEvent.class, sequenced.event());
        assertEquals(previous, event.previousStatus());
        assertEquals(current, event.currentStatus());
        assertEquals(consecutiveFailures, event.consecutiveFailures());
    }
}
