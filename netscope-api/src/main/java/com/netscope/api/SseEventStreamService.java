package com.netscope.api;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.netscope.api.dto.DeviceStatusChangedPayload;
import com.netscope.api.dto.EventEnvelope;
import com.netscope.api.dto.ResyncRequiredPayload;
import com.netscope.api.dto.SentinelReportPublishedPayload;
import com.netscope.discovery.EventReplayUnavailableException;
import com.netscope.discovery.InProcessNetScopeEventHub;
import com.netscope.discovery.NetScopeEventSubscription;
import com.netscope.discovery.SequencedNetScopeEvent;
import com.netscope.monitoring.DeviceStatusChangedEvent;
import com.netscope.monitoring.NetScopeEvent;
import com.netscope.monitoring.SentinelReportPublishedEvent;
import org.springframework.http.MediaType;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.LongFunction;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Bridges the in-process event hub to Spring {@link SseEmitter} connections.
 *
 * <p>Hub callbacks never write to the network. Each connection buffers outbound frames in a
 * bounded queue and drains them on one shared, bounded delivery executor. A single shared
 * heartbeat task checks connection health and schedules heartbeat frames through the same executor.
 * There is no scheduler per connection. Termination closes the hub subscription and completes the
 * emitter on a short-lived virtual thread so a blocked network write cannot block the heartbeat
 * timer or the shared delivery pool.</p>
 */
public final class SseEventStreamService implements AutoCloseable {
    private static final Logger LOGGER =
            Logger.getLogger(SseEventStreamService.class.getName());
    private static final int ENVELOPE_VERSION = 1;
    private static final String CONNECTED_COMMENT = "connected";
    private static final String HEARTBEAT_COMMENT = "heartbeat";
    private static final AtomicInteger SERVICE_IDS = new AtomicInteger();

    private final Supplier<InProcessNetScopeEventHub> hubSupplier;
    private final ObjectMapper objectMapper;
    private final long timeoutMillis;
    private final int connectionQueueCapacity;
    private final LongFunction<SseEmitter> emitterFactory;
    private final ThreadPoolExecutor deliveryExecutor;
    private final ScheduledExecutorService heartbeatScheduler;
    private final Set<Connection> connections = ConcurrentHashMap.newKeySet();
    private final Object lifecycleLock = new Object();
    private volatile boolean closed;

    public SseEventStreamService(
            Supplier<InProcessNetScopeEventHub> hubSupplier,
            ObjectMapper objectMapper,
            long heartbeatIntervalMillis,
            long timeoutMillis,
            int deliveryThreads,
            int deliveryQueueCapacity,
            int connectionQueueCapacity) {
        this(hubSupplier, objectMapper, heartbeatIntervalMillis, timeoutMillis,
                deliveryThreads, deliveryQueueCapacity, connectionQueueCapacity,
                timeout -> new SseEmitter(timeout));
    }

    SseEventStreamService(
            Supplier<InProcessNetScopeEventHub> hubSupplier,
            ObjectMapper objectMapper,
            long heartbeatIntervalMillis,
            long timeoutMillis,
            int deliveryThreads,
            int deliveryQueueCapacity,
            int connectionQueueCapacity,
            LongFunction<SseEmitter> emitterFactory) {
        this.hubSupplier = Objects.requireNonNull(hubSupplier, "hubSupplier");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
        if (heartbeatIntervalMillis <= 0) {
            throw new IllegalArgumentException("heartbeatIntervalMillis must be positive");
        }
        if (timeoutMillis <= 0) {
            throw new IllegalArgumentException("timeoutMillis must be positive");
        }
        if (deliveryThreads < 1) {
            throw new IllegalArgumentException("deliveryThreads must be at least 1");
        }
        if (deliveryQueueCapacity < 1) {
            throw new IllegalArgumentException("deliveryQueueCapacity must be at least 1");
        }
        if (connectionQueueCapacity < 1) {
            throw new IllegalArgumentException("connectionQueueCapacity must be at least 1");
        }
        this.timeoutMillis = timeoutMillis;
        this.connectionQueueCapacity = connectionQueueCapacity;
        this.emitterFactory = Objects.requireNonNull(emitterFactory, "emitterFactory");

        int serviceId = SERVICE_IDS.incrementAndGet();
        AtomicInteger deliveryThreadIds = new AtomicInteger();
        this.deliveryExecutor = new ThreadPoolExecutor(
                deliveryThreads, deliveryThreads, 0L, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(deliveryQueueCapacity),
                runnable -> {
                    Thread thread = new Thread(runnable, "netscope-sse-" + serviceId
                            + "-delivery-" + deliveryThreadIds.incrementAndGet());
                    thread.setDaemon(true);
                    return thread;
                },
                new ThreadPoolExecutor.AbortPolicy());
        this.heartbeatScheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "netscope-sse-" + serviceId + "-heartbeat");
            thread.setDaemon(true);
            return thread;
        });
        this.heartbeatScheduler.scheduleWithFixedDelay(
                this::heartbeatTick,
                heartbeatIntervalMillis, heartbeatIntervalMillis, TimeUnit.MILLISECONDS);
    }

    /**
     * Opens an SSE connection. When {@code lastEventId} is null only future events are delivered;
     * otherwise retained events after the cursor are replayed before live events. If the cursor
     * cannot be replayed, a {@code resync.required} event is sent first with the latest hub
     * sequence as its ID (resetting the client cursor) and live delivery starts from new events.
     */
    public SseEmitter subscribe(Long lastEventId) {
        if (lastEventId != null && lastEventId < 0) {
            throw new IllegalArgumentException("lastEventId must not be negative");
        }
        InProcessNetScopeEventHub hub = hubSupplier.get();
        if (hub == null) {
            throw new EventStreamUnavailableException("Live event stream is not available.");
        }
        SseEmitter emitter = Objects.requireNonNull(
                emitterFactory.apply(timeoutMillis), "emitter");
        Connection connection = new Connection(emitter);
        connection.registerCallbacks();

        synchronized (lifecycleLock) {
            if (closed) {
                connection.discard();
                throw new EventStreamUnavailableException("Live event stream is not available.");
            }
            try {
                connection.attachHubCloseRegistration(hub.onClose(connection::terminate));
                NetScopeEventSubscription subscription;
                if (lastEventId == null) {
                    subscription = hub.subscribe(connection::offer);
                } else {
                    try {
                        subscription = hub.subscribe(lastEventId, connection::offer);
                    } catch (EventReplayUnavailableException replay) {
                        connection.enqueueResync(replay);
                        subscription = hub.subscribe(connection::offer);
                    }
                }
                connection.attachSubscription(subscription);
                if (connection.isTerminated()) {
                    throw new EventStreamUnavailableException(
                            "Live event stream is not available.");
                }
                connection.sendConnected();
                if (connection.isTerminated()) {
                    throw new EventStreamUnavailableException(
                            "Live event stream is not available.");
                }
                connections.add(connection);
                connection.activate();
            } catch (EventStreamUnavailableException exception) {
                connection.discard();
                throw exception;
            } catch (RuntimeException exception) {
                connection.discard();
                throw new EventStreamUnavailableException(
                        "Live event stream is not available.", exception);
            }
        }
        return emitter;
    }

    /** Number of currently registered SSE connections; used by tests and diagnostics. */
    int activeConnectionCount() {
        return connections.size();
    }

    @Override
    public void close() {
        List<Connection> active;
        synchronized (lifecycleLock) {
            if (closed) {
                return;
            }
            closed = true;
            active = new ArrayList<>(connections);
            connections.clear();
        }
        for (Connection connection : active) {
            connection.terminate();
        }
        heartbeatScheduler.shutdownNow();
        deliveryExecutor.shutdownNow();
    }

    private void heartbeatTick() {
        if (closed) {
            return;
        }
        try {
            for (Connection connection : connections) {
                connection.heartbeat();
            }
        } catch (RuntimeException exception) {
            LOGGER.log(Level.WARNING, "SSE heartbeat sweep failed", exception);
        }
    }

    private SseFrame frameFor(SequencedNetScopeEvent sequenced) {
        NetScopeEvent event = sequenced.event();
        String type;
        Object payload;
        switch (event) {
            case DeviceStatusChangedEvent changed -> {
                type = SseEventTypes.DEVICE_STATUS_CHANGED;
                payload = new DeviceStatusChangedPayload(
                        changed.deviceId(),
                        changed.previousStatus().name(),
                        changed.currentStatus().name(),
                        changed.consecutiveFailures(),
                        changed.evaluatedAt());
            }
            case SentinelReportPublishedEvent published -> {
                type = SseEventTypes.SENTINEL_REPORT_PUBLISHED;
                payload = new SentinelReportPublishedPayload(
                        published.reportId(), published.findingCount());
            }
        }
        EventEnvelope<Object> envelope = new EventEnvelope<>(
                ENVELOPE_VERSION, type, sequenced.sequence(), event.eventId(),
                event.occurredAt(), payload);
        return new SseFrame(
                Long.toString(sequenced.sequence()), type, json(envelope));
    }

    private SseFrame resyncFrame(EventReplayUnavailableException replay) {
        ResyncRequiredPayload payload = new ResyncRequiredPayload(
                SseEventTypes.REPLAY_UNAVAILABLE_REASON,
                replay.requestedLastEventId(),
                replay.oldestRetainedSequence(),
                replay.latestSequence());
        EventEnvelope<ResyncRequiredPayload> envelope = new EventEnvelope<>(
                ENVELOPE_VERSION, SseEventTypes.RESYNC_REQUIRED, replay.latestSequence(),
                UUID.randomUUID(), Instant.now(), payload);
        return new SseFrame(
                Long.toString(replay.latestSequence()), SseEventTypes.RESYNC_REQUIRED,
                json(envelope));
    }

    private String json(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Could not serialize SSE event envelope", exception);
        }
    }

    private final class Connection {
        private final SseEmitter emitter;
        private final ArrayBlockingQueue<OutboundMessage> outbound;
        private final Object stateLock = new Object();
        private final AtomicBoolean terminated = new AtomicBoolean();
        private boolean ready;
        private boolean draining;
        private NetScopeEventSubscription subscription;
        private AutoCloseable hubCloseRegistration;

        private Connection(SseEmitter emitter) {
            this.emitter = emitter;
            this.outbound = new ArrayBlockingQueue<>(connectionQueueCapacity);
        }

        private void registerCallbacks() {
            emitter.onCompletion(this::onContainerCompletion);
            emitter.onTimeout(this::terminate);
            emitter.onError(error -> onContainerCompletion());
        }

        private boolean isTerminated() {
            return terminated.get();
        }

        private void attachSubscription(NetScopeEventSubscription newSubscription) {
            boolean alreadyTerminated;
            synchronized (stateLock) {
                alreadyTerminated = terminated.get();
                if (!alreadyTerminated) {
                    this.subscription = newSubscription;
                }
            }
            if (alreadyTerminated) {
                newSubscription.close();
            }
        }

        private void attachHubCloseRegistration(AutoCloseable registration) {
            boolean alreadyTerminated;
            synchronized (stateLock) {
                alreadyTerminated = terminated.get();
                if (!alreadyTerminated) hubCloseRegistration = registration;
            }
            if (alreadyTerminated) closeRegistration(registration);
        }

        /** Flushes response headers promptly so native EventSource fires its open event. */
        private void sendConnected() {
            try {
                emitter.send(SseEmitter.event().comment(CONNECTED_COMMENT));
            } catch (IOException exception) {
                throw new EventStreamUnavailableException(
                        "Live event stream is not available.", exception);
            }
        }

        /**
         * Called on the hub's delivery thread and never performs network I/O. A full connection
         * queue applies backpressure by blocking this virtual hub worker, which lets the hub's own
         * bounded pending buffer evict a stalled connection and interrupt the blocked offer.
         */
        private void offer(SequencedNetScopeEvent event) {
            if (terminated.get()) {
                return;
            }
            try {
                outbound.put(new OutboundEvent(event));
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                terminate();
                return;
            }
            scheduleDrain();
        }

        private void enqueueResync(EventReplayUnavailableException replay) {
            try {
                outbound.put(new OutboundResync(replay));
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                terminate();
                throw new EventStreamUnavailableException(
                        "Interrupted while preparing event stream replay.");
            }
        }

        /**
         * Enables delivery only after the initial comment has flushed headers and any replay or
         * resync frames are queued, so frames are always sent in order after {@code :connected}.
         */
        private void activate() {
            synchronized (stateLock) {
                if (terminated.get()) {
                    return;
                }
                ready = true;
            }
            scheduleDrain();
        }

        private void scheduleDrain() {
            synchronized (stateLock) {
                if (terminated.get() || !ready || draining) {
                    return;
                }
                draining = true;
            }
            try {
                deliveryExecutor.execute(this::drain);
            } catch (RejectedExecutionException exception) {
                synchronized (stateLock) {
                    draining = false;
                }
                terminate();
            }
        }

        private void drain() {
            try {
                while (!terminated.get()) {
                    OutboundMessage message = outbound.poll();
                    if (message == null) {
                        synchronized (stateLock) {
                            if (outbound.isEmpty()) {
                                draining = false;
                                return;
                            }
                        }
                        continue;
                    }
                    NetScopeEventSubscription current;
                    synchronized (stateLock) {
                        current = subscription;
                    }
                    if (current != null && !current.isOpen()) {
                        terminate();
                        return;
                    }
                    try {
                        send(message);
                    } catch (IOException exception) {
                        terminate();
                        return;
                    } catch (RuntimeException exception) {
                        LOGGER.log(Level.WARNING, "SSE event delivery failed", exception);
                        terminate();
                        return;
                    }
                    if (current != null && !current.isOpen()) {
                        terminate();
                        return;
                    }
                }
            } catch (RuntimeException exception) {
                LOGGER.log(Level.WARNING, "SSE delivery loop failed", exception);
                terminate();
            } finally {
                synchronized (stateLock) {
                    if (terminated.get()) {
                        draining = false;
                    }
                }
            }
        }

        private void send(OutboundMessage message) throws IOException {
            switch (message) {
                case OutboundEvent event -> sendFrame(frameFor(event.event()));
                case OutboundResync resync -> sendFrame(resyncFrame(resync.exception()));
                case OutboundHeartbeat ignored ->
                        emitter.send(SseEmitter.event().comment(HEARTBEAT_COMMENT));
            }
        }

        private void sendFrame(SseFrame frame) throws IOException {
            SseEmitter.SseEventBuilder builder = SseEmitter.event();
            builder.id(frame.id());
            builder.name(frame.eventName());
            builder.data(frame.json(), MediaType.TEXT_PLAIN);
            emitter.send(builder);
        }

        private void heartbeat() {
            if (terminated.get()) {
                return;
            }
            NetScopeEventSubscription current;
            synchronized (stateLock) {
                current = subscription;
            }
            if (current == null) {
                return;
            }
            if (!current.isOpen()) {
                terminate();
                return;
            }
            if (outbound.offer(OutboundHeartbeat.INSTANCE)) {
                scheduleDrain();
            }
        }

        private void onContainerCompletion() {
            if (terminated.compareAndSet(false, true)) {
                cleanup();
            }
        }

        /** Stops delivery promptly and completes the emitter without blocking the caller. */
        private void terminate() {
            if (!terminated.compareAndSet(false, true)) {
                return;
            }
            cleanup();
            Thread.ofVirtual().name("netscope-sse-complete").start(() -> {
                try {
                    emitter.complete();
                } catch (RuntimeException exception) {
                    LOGGER.log(Level.FINE, "SSE emitter completion failed", exception);
                }
            });
        }

        private void discard() {
            if (terminated.compareAndSet(false, true)) {
                cleanup();
            }
        }

        private void cleanup() {
            NetScopeEventSubscription toClose;
            AutoCloseable hubRegistration;
            synchronized (stateLock) {
                toClose = subscription;
                subscription = null;
                hubRegistration = hubCloseRegistration;
                hubCloseRegistration = null;
            }
            closeRegistration(hubRegistration);
            if (toClose != null) {
                try {
                    toClose.close();
                } catch (RuntimeException exception) {
                    LOGGER.log(Level.FINE, "SSE hub subscription close failed", exception);
                }
            }
            connections.remove(this);
            outbound.clear();
        }

        private void closeRegistration(AutoCloseable registration) {
            if (registration == null) return;
            try { registration.close(); }
            catch (Exception exception) {
                LOGGER.log(Level.FINE, "SSE hub-close registration cleanup failed", exception);
            }
        }
    }

    private sealed interface OutboundMessage
            permits OutboundEvent, OutboundResync, OutboundHeartbeat {}

    private record OutboundEvent(SequencedNetScopeEvent event) implements OutboundMessage {}

    private record OutboundResync(EventReplayUnavailableException exception)
            implements OutboundMessage {}

    private record OutboundHeartbeat() implements OutboundMessage {
        private static final OutboundHeartbeat INSTANCE = new OutboundHeartbeat();
    }

    private record SseFrame(String id, String eventName, String json) {}
}
