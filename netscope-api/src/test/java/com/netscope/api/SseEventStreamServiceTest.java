package com.netscope.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.netscope.discovery.InProcessNetScopeEventHub;
import com.netscope.monitoring.DeviceStatus;
import com.netscope.monitoring.DeviceStatusChangedEvent;
import com.netscope.monitoring.NetScopeEvent;
import com.netscope.monitoring.SentinelReportPublishedEvent;
import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyEmitter.DataWithMediaType;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SseEventStreamServiceTest {
    private static final Instant OCCURRED_AT = Instant.parse("2026-01-01T12:00:00Z");
    private static final UUID DEVICE_ID =
            UUID.fromString("00000000-0000-0000-0000-000000000010");

    private final ObjectMapper objectMapper = new ObjectMapper()
            .findAndRegisterModules()
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    @Test
    void serializesNamedEventsWithMonotonicIdsAndVersionedEnvelopes() throws Exception {
        InProcessNetScopeEventHub hub = new InProcessNetScopeEventHub(16, 16);
        List<FakeEmitter> emitters = new CopyOnWriteArrayList<>();
        SseEventStreamService service = service(hub, emitters, 30_000, 4, 16, 16);
        try {
            service.subscribe(null);
            FakeEmitter emitter = emitters.getFirst();
            assertEquals(":connected\n\n", emitter.frames.poll(1, TimeUnit.SECONDS));

            UUID deviceEventId = UUID.randomUUID();
            UUID sentinelEventId = UUID.randomUUID();
            Instant evaluatedAt = OCCURRED_AT.plusSeconds(1);
            hub.publish(new DeviceStatusChangedEvent(
                    deviceEventId, OCCURRED_AT, DEVICE_ID, DeviceStatus.ONLINE,
                    DeviceStatus.SUSPECTED_OFFLINE, 1, evaluatedAt));
            hub.publish(new SentinelReportPublishedEvent(
                    sentinelEventId, OCCURRED_AT.plusSeconds(2), 42L, 3));

            Frame first = Frame.parse(emitter.takeFrame());
            assertEquals("1", first.id());
            assertEquals("device.status.changed", first.eventName());
            JsonNode firstEnvelope = objectMapper.readTree(first.data());
            assertEquals(1, firstEnvelope.get("version").asInt());
            assertEquals("device.status.changed", firstEnvelope.get("type").asText());
            assertEquals(1L, firstEnvelope.get("sequence").asLong());
            assertEquals(deviceEventId.toString(), firstEnvelope.get("eventId").asText());
            assertEquals(OCCURRED_AT.toString(), firstEnvelope.get("occurredAt").asText());
            JsonNode firstPayload = firstEnvelope.get("payload");
            assertEquals(DEVICE_ID.toString(), firstPayload.get("deviceId").asText());
            assertEquals("ONLINE", firstPayload.get("previousStatus").asText());
            assertEquals("SUSPECTED_OFFLINE", firstPayload.get("currentStatus").asText());
            assertEquals(1, firstPayload.get("consecutiveFailures").asInt());
            assertEquals(evaluatedAt.toString(), firstPayload.get("evaluatedAt").asText());

            Frame second = Frame.parse(emitter.takeFrame());
            assertEquals("2", second.id());
            assertEquals("sentinel.report.published", second.eventName());
            JsonNode secondEnvelope = objectMapper.readTree(second.data());
            assertEquals(1, secondEnvelope.get("version").asInt());
            assertEquals("sentinel.report.published", secondEnvelope.get("type").asText());
            assertEquals(2L, secondEnvelope.get("sequence").asLong());
            assertEquals(sentinelEventId.toString(), secondEnvelope.get("eventId").asText());
            assertEquals(42L, secondEnvelope.get("payload").get("reportId").asLong());
            assertEquals(3, secondEnvelope.get("payload").get("findingCount").asInt());
            assertNull(emitter.frames.poll(80, TimeUnit.MILLISECONDS));
            assertEquals(1, service.activeConnectionCount());
        } finally {
            service.close();
            hub.close();
        }
    }

    @Test
    void replaysRetainedEventsAfterLastEventIdAndContinuesWithLiveEvents() throws Exception {
        InProcessNetScopeEventHub hub = new InProcessNetScopeEventHub(8, 8);
        List<FakeEmitter> emitters = new CopyOnWriteArrayList<>();
        SseEventStreamService service = service(hub, emitters, 30_000, 2, 16, 16);
        try {
            for (int i = 0; i < 4; i++) {
                hub.publish(deviceEvent(DeviceStatus.ONLINE, DeviceStatus.SUSPECTED_OFFLINE, i + 1));
            }

            service.subscribe(2L);
            FakeEmitter replaying = emitters.getFirst();
            assertEquals(":connected\n\n", replaying.frames.poll(1, TimeUnit.SECONDS));
            assertEquals("3", Frame.parse(replaying.takeFrame()).id());
            assertEquals("4", Frame.parse(replaying.takeFrame()).id());
            assertNull(replaying.frames.poll(80, TimeUnit.MILLISECONDS));

            hub.publish(deviceEvent(DeviceStatus.SUSPECTED_OFFLINE, DeviceStatus.OFFLINE, 5));
            Frame live = Frame.parse(replaying.takeFrame());
            assertEquals("5", live.id());
            assertEquals(5L, objectMapper.readTree(live.data()).get("sequence").asLong());

            service.subscribe(0L);
            FakeEmitter fromZero = emitters.get(1);
            assertEquals(":connected\n\n", fromZero.frames.poll(1, TimeUnit.SECONDS));
            List<String> replayedIds = new ArrayList<>();
            for (int i = 0; i < 5; i++) {
                replayedIds.add(Frame.parse(fromZero.takeFrame()).id());
            }
            assertEquals(List.of("1", "2", "3", "4", "5"), replayedIds);
        } finally {
            service.close();
            hub.close();
        }
    }

    @Test
    void unavailableReplayCursorSendsExplicitResyncThenResumesLiveDelivery() throws Exception {
        InProcessNetScopeEventHub hub = new InProcessNetScopeEventHub(3, 8);
        List<FakeEmitter> emitters = new CopyOnWriteArrayList<>();
        SseEventStreamService service = service(hub, emitters, 30_000, 2, 16, 16);
        try {
            for (int i = 0; i < 5; i++) {
                hub.publish(deviceEvent(DeviceStatus.ONLINE, DeviceStatus.OFFLINE, i + 1));
            }

            service.subscribe(1L);
            FakeEmitter stale = emitters.getFirst();
            assertEquals(":connected\n\n", stale.frames.poll(1, TimeUnit.SECONDS));
            Frame resync = Frame.parse(stale.takeFrame());
            assertEquals("5", resync.id());
            assertEquals("resync.required", resync.eventName());
            JsonNode resyncEnvelope = objectMapper.readTree(resync.data());
            assertEquals(1, resyncEnvelope.get("version").asInt());
            assertEquals("resync.required", resyncEnvelope.get("type").asText());
            assertEquals(5L, resyncEnvelope.get("sequence").asLong());
            assertEquals("REPLAY_UNAVAILABLE", resyncEnvelope.get("payload").get("reason").asText());
            assertEquals(1L,
                    resyncEnvelope.get("payload").get("requestedLastEventId").asLong());
            assertEquals(3L,
                    resyncEnvelope.get("payload").get("oldestRetainedSequence").asLong());
            assertEquals(5L, resyncEnvelope.get("payload").get("latestSequence").asLong());
            assertNull(stale.frames.poll(80, TimeUnit.MILLISECONDS),
                    "unavailable replay must not send a partial history");

            hub.publish(deviceEvent(DeviceStatus.ONLINE, DeviceStatus.OFFLINE, 6));
            Frame live = Frame.parse(stale.takeFrame());
            assertEquals("6", live.id());
            assertEquals("device.status.changed", live.eventName());

            service.subscribe(99L);
            FakeEmitter future = emitters.get(1);
            assertEquals(":connected\n\n", future.frames.poll(1, TimeUnit.SECONDS));
            Frame futureResync = Frame.parse(future.takeFrame());
            assertEquals("6", futureResync.id());
            assertEquals("resync.required", futureResync.eventName());
            JsonNode futurePayload = objectMapper.readTree(futureResync.data()).get("payload");
            assertEquals(99L, futurePayload.get("requestedLastEventId").asLong());
            assertEquals(4L, futurePayload.get("oldestRetainedSequence").asLong());
            assertEquals(6L, futurePayload.get("latestSequence").asLong());
        } finally {
            service.close();
            hub.close();
        }
    }

    @Test
    void heartbeatsUseSharedExecutorAndSingleSharedTimer() throws Exception {
        InProcessNetScopeEventHub hub = new InProcessNetScopeEventHub(16, 16);
        List<FakeEmitter> emitters = new CopyOnWriteArrayList<>();
        java.util.Set<String> threadsBefore = liveThreadNames();
        SseEventStreamService service = service(hub, emitters, 25, 2, 16, 16);
        try {
            service.subscribe(null);
            service.subscribe(null);
            service.subscribe(null);
            for (FakeEmitter emitter : emitters) {
                assertEquals(":connected\n\n", emitter.frames.poll(1, TimeUnit.SECONDS));
            }
            for (FakeEmitter emitter : emitters) {
                emitter.awaitFrame(":heartbeat\n\n", 1_000);
            }
            long heartbeatThreads = liveThreadNames().stream()
                    .filter(name -> !threadsBefore.contains(name))
                    .filter(name -> name.matches("netscope-sse-\\d+-heartbeat"))
                    .count();
            assertEquals(1, heartbeatThreads);
            assertTrue(emitters.stream().flatMap(emitter -> emitter.sendThreads.stream())
                    .allMatch(name -> name.matches("netscope-sse-\\d+-delivery-\\d+")));
        } finally {
            service.close();
            hub.close();
        }
    }

    @Test
    void timeoutCallbackTerminatesConnectionWithoutClosingOthers() throws Exception {
        InProcessNetScopeEventHub hub = new InProcessNetScopeEventHub(16, 16);
        List<FakeEmitter> emitters = new CopyOnWriteArrayList<>();
        SseEventStreamService service = service(hub, emitters, 30_000, 2, 16, 16);
        try {
            service.subscribe(null);
            service.subscribe(null);
            FakeEmitter expiring = emitters.get(0);
            FakeEmitter healthy = emitters.get(1);
            expiring.frames.poll(1, TimeUnit.SECONDS);
            healthy.frames.poll(1, TimeUnit.SECONDS);

            assertNotNull(expiring.timeoutCallback);
            expiring.timeoutCallback.run();

            awaitTrue(() -> expiring.completes.get() >= 1);
            assertEquals(1, service.activeConnectionCount());
            hub.publish(deviceEvent(DeviceStatus.ONLINE, DeviceStatus.OFFLINE, 1));
            assertEquals("1", Frame.parse(healthy.takeFrame()).id());
            assertNull(expiring.frames.poll(80, TimeUnit.MILLISECONDS));
        } finally {
            service.close();
            hub.close();
        }
    }

    @Test
    void completionErrorAndSendFailureCleanUpConnections() throws Exception {
        InProcessNetScopeEventHub hub = new InProcessNetScopeEventHub(16, 16);
        List<FakeEmitter> emitters = new CopyOnWriteArrayList<>();
        SseEventStreamService service = service(hub, emitters, 30_000, 2, 16, 16);
        try {
            service.subscribe(null);
            service.subscribe(null);
            service.subscribe(null);
            FakeEmitter completed = emitters.get(0);
            FakeEmitter errored = emitters.get(1);
            FakeEmitter failing = emitters.get(2);
            completed.frames.poll(1, TimeUnit.SECONDS);
            errored.frames.poll(1, TimeUnit.SECONDS);
            failing.frames.poll(1, TimeUnit.SECONDS);

            assertNotNull(completed.completionCallback);
            assertNotNull(errored.errorCallback);
            completed.completionCallback.run();
            errored.errorCallback.accept(new IOException("client disconnected"));
            awaitTrue(() -> service.activeConnectionCount() == 1);

            failing.failSends = true;
            hub.publish(deviceEvent(DeviceStatus.ONLINE, DeviceStatus.OFFLINE, 1));
            awaitTrue(() -> failing.completes.get() >= 1);
            awaitTrue(() -> service.activeConnectionCount() == 0);
            assertNull(completed.frames.poll(50, TimeUnit.MILLISECONDS));
            assertNull(errored.frames.poll(50, TimeUnit.MILLISECONDS));

            hub.publish(deviceEvent(DeviceStatus.ONLINE, DeviceStatus.OFFLINE, 2));
            assertNull(failing.frames.poll(50, TimeUnit.MILLISECONDS));
        } finally {
            service.close();
            hub.close();
        }
    }

    @Test
    void hubEvictionTerminatesStalledConnectionAndClosesItsSubscription() throws Exception {
        InProcessNetScopeEventHub hub = new InProcessNetScopeEventHub(8, 1);
        List<FakeEmitter> emitters = new CopyOnWriteArrayList<>();
        SseEventStreamService service = service(hub, emitters, 40, 1, 4, 1);
        try {
            service.subscribe(null);
            FakeEmitter emitter = emitters.getFirst();
            assertEquals(":connected\n\n", emitter.frames.poll(1, TimeUnit.SECONDS));
            CountDownLatch gate = new CountDownLatch(1);
            emitter.sendGate = gate;
            try {
                hub.publish(deviceEvent(DeviceStatus.ONLINE, DeviceStatus.SUSPECTED_OFFLINE, 1));
                assertTrue(emitter.sendEntered.await(1, TimeUnit.SECONDS));
                for (int i = 2; i <= 5; i++) {
                    hub.publish(deviceEvent(DeviceStatus.ONLINE, DeviceStatus.OFFLINE, i));
                    Thread.sleep(30);
                }

                awaitTrue(() -> emitter.completes.get() >= 1);
                awaitTrue(() -> service.activeConnectionCount() == 0);
            } finally {
                gate.countDown();
            }
            assertDoesNotThrow(() -> hub.publish(
                    deviceEvent(DeviceStatus.OFFLINE, DeviceStatus.ONLINE, 6)));
            var subscription = hub.subscribe(ignored -> { });
            assertNotNull(subscription);
            subscription.close();
        } finally {
            service.close();
            hub.close();
        }
    }

    @Test
    void blockedNetworkWriteDoesNotBlockPublisherAndSaturatedDeliveryQueueEvictsOverflow() throws Exception {
        InProcessNetScopeEventHub hub = new InProcessNetScopeEventHub(16, 16);
        List<FakeEmitter> emitters = new CopyOnWriteArrayList<>();
        SseEventStreamService service = service(hub, emitters, 60_000, 1, 1, 16);
        try {
            service.subscribe(null);
            FakeEmitter blocked = emitters.get(0);
            blocked.frames.poll(1, TimeUnit.SECONDS);
            blocked.sendFinished = false;
            CountDownLatch gate = new CountDownLatch(1);
            blocked.sendGate = gate;
            try {
                hub.publish(deviceEvent(DeviceStatus.ONLINE, DeviceStatus.OFFLINE, 1));
                assertTrue(blocked.sendEntered.await(1, TimeUnit.SECONDS));
                assertFalse(blocked.sendFinished);

                service.subscribe(null);
                FakeEmitter queued = emitters.get(1);
                queued.frames.poll(1, TimeUnit.SECONDS);
                service.subscribe(null);
                FakeEmitter overflowed = emitters.get(2);
                overflowed.frames.poll(1, TimeUnit.SECONDS);

                hub.publish(deviceEvent(DeviceStatus.OFFLINE, DeviceStatus.ONLINE, 2));

                awaitTrue(() -> overflowed.completes.get() >= 1);
                awaitTrue(() -> service.activeConnectionCount() == 2);
                assertEquals(0, queued.completes.get());
                assertEquals(0, blocked.completes.get());

                gate.countDown();
                awaitTrue(() -> blocked.sendFinished);
                Frame blockedLive = Frame.parse(blocked.takeFrame());
                assertEquals("1", blockedLive.id());
                assertEquals("2", Frame.parse(queued.takeFrame()).id());
            } finally {
                gate.countDown();
            }
        } finally {
            service.close();
            hub.close();
        }
    }

    @Test
    void closeTerminatesAllConnectionsRejectsSubscribersAndStopsSharedThreads() throws Exception {
        InProcessNetScopeEventHub hub = new InProcessNetScopeEventHub(16, 16);
        List<FakeEmitter> emitters = new CopyOnWriteArrayList<>();
        java.util.Set<String> threadsBefore = liveThreadNames();
        SseEventStreamService service = service(hub, emitters, 20, 2, 16, 16);
        try {
            service.subscribe(null);
            service.subscribe(null);
            FakeEmitter first = emitters.get(0);
            FakeEmitter second = emitters.get(1);
            first.frames.poll(1, TimeUnit.SECONDS);
            second.frames.poll(1, TimeUnit.SECONDS);
            assertTrue(first.timeoutCallback != null);

            service.close();
            service.close();

            awaitTrue(() -> first.completes.get() >= 1 && second.completes.get() >= 1);
            assertEquals(0, service.activeConnectionCount());
            assertThrows(EventStreamUnavailableException.class, () -> service.subscribe(null));
            awaitTrue(() -> liveThreadNames().stream()
                    .filter(name -> !threadsBefore.contains(name))
                    .noneMatch(name -> name.startsWith("netscope-sse-")));
        } finally {
            hub.close();
        }
    }

    @Test
    void runtimeReplacementClosesOldConnectionsAndNewConnectionsUseReplacementHub() throws Exception {
        InProcessNetScopeEventHub oldHub = new InProcessNetScopeEventHub(16, 16);
        InProcessNetScopeEventHub replacementHub = new InProcessNetScopeEventHub(16, 16);
        AtomicReference<InProcessNetScopeEventHub> current = new AtomicReference<>(oldHub);
        List<FakeEmitter> emitters = new CopyOnWriteArrayList<>();
        SseEventStreamService service = new SseEventStreamService(
                current::get, objectMapper, 60_000, 30_000, 2, 16, 16,
                timeout -> { FakeEmitter emitter = new FakeEmitter(timeout); emitters.add(emitter); return emitter; });
        try {
            service.subscribe(null);
            FakeEmitter oldEmitter = emitters.getFirst();
            assertEquals(":connected\n\n", oldEmitter.frames.poll(1, TimeUnit.SECONDS));
            assertEquals(1, service.activeConnectionCount());

            current.set(replacementHub);
            oldHub.close();
            awaitTrue(() -> oldEmitter.completes.get() >= 1);
            awaitTrue(() -> service.activeConnectionCount() == 0);

            service.subscribe(null);
            FakeEmitter newEmitter = emitters.get(1);
            assertEquals(":connected\n\n", newEmitter.frames.poll(1, TimeUnit.SECONDS));
            replacementHub.publish(deviceEvent(DeviceStatus.ONLINE, DeviceStatus.OFFLINE, 1));
            assertEquals("1", Frame.parse(newEmitter.takeFrame()).id());
            assertNull(oldEmitter.frames.poll(80, TimeUnit.MILLISECONDS));
        } finally {
            service.close();
            oldHub.close();
            replacementHub.close();
        }
    }

    @Test
    void closedOrMissingHubAndNegativeCursorAreRejected() {
        InProcessNetScopeEventHub closedHub = new InProcessNetScopeEventHub();
        closedHub.close();
        SseEventStreamService closedService = new SseEventStreamService(
                () -> closedHub, objectMapper, 1_000, 1_000, 1, 4, 4);
        try {
            assertThrows(EventStreamUnavailableException.class, () -> closedService.subscribe(null));
            assertEquals(0, closedService.activeConnectionCount());
        } finally {
            closedService.close();
        }

        SseEventStreamService missingHub = new SseEventStreamService(
                () -> null, objectMapper, 1_000, 1_000, 1, 4, 4);
        try {
            assertThrows(EventStreamUnavailableException.class, () -> missingHub.subscribe(null));
            assertThrows(IllegalArgumentException.class, () -> missingHub.subscribe(-1L));
        } finally {
            missingHub.close();
        }
    }

    private SseEventStreamService service(
            InProcessNetScopeEventHub hub,
            List<FakeEmitter> emitters,
            long heartbeatMillis,
            int deliveryThreads,
            int deliveryQueueCapacity,
            int connectionQueueCapacity) {
        return new SseEventStreamService(
                () -> hub, objectMapper, heartbeatMillis, 30_000, deliveryThreads,
                deliveryQueueCapacity, connectionQueueCapacity,
                timeout -> {
                    FakeEmitter emitter = new FakeEmitter(timeout);
                    emitters.add(emitter);
                    return emitter;
                });
    }

    private static NetScopeEvent deviceEvent(
            DeviceStatus previous, DeviceStatus current, int index) {
        return new DeviceStatusChangedEvent(
                UUID.randomUUID(), OCCURRED_AT.plusSeconds(index), DEVICE_ID,
                previous, current, 1, OCCURRED_AT.plusSeconds(index));
    }

    private static java.util.Set<String> liveThreadNames() {
        java.util.Set<String> names = new java.util.HashSet<>();
        for (Thread thread : Thread.getAllStackTraces().keySet()) {
            if (thread.isAlive()) {
                names.add(thread.getName());
            }
        }
        return names;
    }

    private static void awaitTrue(java.util.function.BooleanSupplier condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        while (System.nanoTime() < deadline) {
            if (condition.getAsBoolean()) {
                return;
            }
            Thread.sleep(10);
        }
        assertTrue(condition.getAsBoolean(), "condition was not met in time");
    }

    private record Frame(String id, String eventName, String data) {
        private static Frame parse(String raw) {
            assertTrue(raw.endsWith("\n\n"), "SSE frame must end with a blank line: " + raw);
            String id = null;
            String eventName = null;
            String data = null;
            for (String line : raw.split("\n")) {
                if (line.startsWith("id:")) {
                    id = line.substring("id:".length());
                } else if (line.startsWith("event:")) {
                    eventName = line.substring("event:".length());
                } else if (line.startsWith("data:")) {
                    data = line.substring("data:".length());
                }
            }
            assertNotNull(data, "frame had no data line: " + raw);
            return new Frame(id, eventName, data);
        }
    }

    private static final class FakeEmitter extends SseEmitter {
        private final LinkedBlockingQueue<String> frames = new LinkedBlockingQueue<>();
        private final List<String> sendThreads = new CopyOnWriteArrayList<>();
        private final AtomicInteger sendCount = new AtomicInteger();
        private final AtomicInteger completes = new AtomicInteger();
        private volatile Runnable timeoutCallback;
        private volatile Consumer<Throwable> errorCallback;
        private volatile Runnable completionCallback;
        private volatile CountDownLatch sendGate;
        private final CountDownLatch sendEntered = new CountDownLatch(1);
        private volatile boolean sendFinished;
        private volatile boolean failSends;

        private FakeEmitter(Long timeout) {
            super(timeout);
        }

        @Override
        public void send(SseEventBuilder builder) throws IOException {
            if (sendCount.getAndIncrement() > 0) {
                sendThreads.add(Thread.currentThread().getName());
            }
            CountDownLatch gate = sendGate;
            if (gate != null) {
                sendEntered.countDown();
                try {
                    gate.await();
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    throw new IOException("interrupted", exception);
                }
            }
            if (failSends) {
                throw new IOException("client disconnected");
            }
            StringBuilder raw = new StringBuilder();
            for (DataWithMediaType dataWithMediaType : builder.build()) {
                raw.append((String) dataWithMediaType.getData());
            }
            frames.add(raw.toString());
            sendFinished = true;
        }

        @Override
        public void complete() {
            completes.incrementAndGet();
        }

        @Override
        public void onTimeout(Runnable callback) {
            timeoutCallback = callback;
            super.onTimeout(callback);
        }

        @Override
        public void onError(Consumer<Throwable> callback) {
            errorCallback = callback;
            super.onError(callback);
        }

        @Override
        public void onCompletion(Runnable callback) {
            completionCallback = callback;
            super.onCompletion(callback);
        }

        private String takeFrame() throws InterruptedException {
            String frame = frames.poll(1, TimeUnit.SECONDS);
            assertNotNull(frame, "timed out waiting for SSE frame");
            return frame;
        }

        private void awaitFrame(String expected, long timeoutMillis) throws InterruptedException {
            long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis);
            while (System.nanoTime() < deadline) {
                String frame = frames.poll(25, TimeUnit.MILLISECONDS);
                if (expected.equals(frame)) {
                    return;
                }
            }
            assertTrue(false, "did not receive frame: " + expected);
        }
    }
}
