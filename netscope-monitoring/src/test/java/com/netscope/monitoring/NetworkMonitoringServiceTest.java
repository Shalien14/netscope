package com.netscope.monitoring;

import com.netscope.core.discovery.DeviceRegistry;
import com.netscope.core.model.DeviceObservation;
import com.netscope.core.model.DeviceRecord;
import com.netscope.core.model.DiscoverySource;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.text.MessageFormat;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
}
