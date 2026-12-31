package com.netscope.discovery;

import com.netscope.monitoring.NetScopeEvent;
import com.netscope.monitoring.NetScopeEventPublisher;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Single-process event fan-out with ordered sequences, a bounded replay history, and bounded
 * per-subscriber buffers. Publishing never waits for subscriber callbacks: each subscriber has a
 * virtual delivery thread, and a subscriber that falls too far behind is disconnected.
 */
public final class InProcessNetScopeEventHub implements NetScopeEventPublisher, AutoCloseable {

    private static final Logger LOGGER =
            Logger.getLogger(InProcessNetScopeEventHub.class.getName());
    public static final int DEFAULT_HISTORY_CAPACITY = 256;
    public static final int DEFAULT_SUBSCRIBER_PENDING_LIMIT = 64;

    private final ReentrantLock lock = new ReentrantLock();
    private final ArrayDeque<SequencedNetScopeEvent> history;
    private final Set<Subscriber> subscribers = new HashSet<>();
    private final Set<CloseListener> closeListeners = new HashSet<>();
    private final int historyCapacity;
    private final int subscriberPendingLimit;
    private long lastSequence;
    private long nextSubscriberId;
    private boolean closed;

    public InProcessNetScopeEventHub() {
        this(DEFAULT_HISTORY_CAPACITY, DEFAULT_SUBSCRIBER_PENDING_LIMIT);
    }

    /**
     * @param historyCapacity number of latest events retained for replay
     * @param subscriberPendingLimit number of live events each subscriber may queue
     */
    public InProcessNetScopeEventHub(int historyCapacity, int subscriberPendingLimit) {
        if (historyCapacity < 1) {
            throw new IllegalArgumentException("historyCapacity must be at least 1");
        }
        if (subscriberPendingLimit < 1) {
            throw new IllegalArgumentException("subscriberPendingLimit must be at least 1");
        }
        this.historyCapacity = historyCapacity;
        this.subscriberPendingLimit = subscriberPendingLimit;
        this.history = new ArrayDeque<>(historyCapacity);
    }

    /**
     * Publishes without invoking subscriber callbacks on the calling thread. A slow subscriber
     * whose pending buffer is full is marked closed and interrupted.
     */
    @Override
    public void publish(NetScopeEvent event) {
        Objects.requireNonNull(event, "event");
        List<Thread> workersToInterrupt = new ArrayList<>();
        int disconnected = 0;
        long publishedSequence;
        lock.lock();
        try {
            if (closed) {
                throw new IllegalStateException("Event hub is closed");
            }
            long sequence = Math.addExact(lastSequence, 1);
            lastSequence = sequence;
            publishedSequence = sequence;
            SequencedNetScopeEvent sequenced = new SequencedNetScopeEvent(sequence, event);
            history.addLast(sequenced);
            if (history.size() > historyCapacity) {
                history.removeFirst();
            }

            List<Subscriber> overflowed = new ArrayList<>();
            for (Subscriber subscriber : subscribers) {
                if (subscriber.pending.size() >= subscriberPendingLimit) {
                    overflowed.add(subscriber);
                } else {
                    subscriber.pending.addLast(sequenced);
                    subscriber.ready.signal();
                }
            }
            for (Subscriber subscriber : overflowed) {
                Thread worker = deactivateLocked(subscriber);
                subscribers.remove(subscriber);
                if (worker != null) {
                    workersToInterrupt.add(worker);
                    disconnected++;
                }
            }
        } finally {
            lock.unlock();
        }
        for (Thread worker : workersToInterrupt) {
            worker.interrupt();
        }
        if (disconnected > 0) {
            LOGGER.log(Level.WARNING,
                    "Disconnected {0} slow event subscriber(s) while publishing sequence {1}",
                    new Object[]{disconnected, publishedSequence});
        }
    }

    /** Subscribes to events published after this call. */
    public NetScopeEventSubscription subscribe(Consumer<SequencedNetScopeEvent> listener) {
        return subscribe(null, listener);
    }

    /**
     * Atomically replays events after {@code lastEventId}, if supplied and still retained, and
     * subscribes to subsequent events. Replay and live delivery preserve sequence order without
     * gaps or duplicates.
     *
     * @throws EventReplayUnavailableException when events after the cursor were evicted or the
     *         cursor is newer than this hub's latest sequence
     */
    public NetScopeEventSubscription subscribe(
            Long lastEventId, Consumer<SequencedNetScopeEvent> listener) {
        Objects.requireNonNull(listener, "listener");
        if (lastEventId != null && lastEventId < 0) {
            throw new IllegalArgumentException("lastEventId must not be negative");
        }

        lock.lock();
        try {
            if (closed) {
                throw new IllegalStateException("Event hub is closed");
            }
            List<SequencedNetScopeEvent> replay = List.of();
            if (lastEventId != null) {
                validateReplayCursorLocked(lastEventId);
                if (!history.isEmpty()) {
                    replay = history.stream()
                            .filter(event -> event.sequence() > lastEventId)
                            .toList();
                }
            }

            Subscriber subscriber = new Subscriber(
                    listener, lock.newCondition(), subscriberPendingLimit, replay);
            subscribers.add(subscriber);
            Thread worker = Thread.ofVirtual()
                    .name("netscope-event-subscriber-" + (++nextSubscriberId))
                    .unstarted(() -> deliver(subscriber));
            subscriber.worker = worker;
            worker.start();
            return subscriber;
        } finally {
            lock.unlock();
        }
    }

    /** Registers a callback that runs when this hub closes. The registration is removable. */
    public AutoCloseable onClose(Runnable callback) {
        Objects.requireNonNull(callback, "callback");
        CloseListener registration = new CloseListener(callback);
        boolean invokeNow;
        lock.lock();
        try {
            invokeNow = closed;
            if (!invokeNow) closeListeners.add(registration);
        } finally {
            lock.unlock();
        }
        if (invokeNow) callback.run();
        return registration;
    }

    /**
     * Stops all subscribers and rejects future publication. In-flight listener callbacks are
     * interrupted but not awaited, so shutdown cannot be held up by a slow subscriber.
     */
    @Override
    public void close() {
        List<Thread> workers = new ArrayList<>();
        List<CloseListener> listeners;
        lock.lock();
        try {
            if (closed) {
                return;
            }
            closed = true;
            listeners = new ArrayList<>(closeListeners);
            closeListeners.clear();
            for (Subscriber subscriber : subscribers) {
                Thread worker = deactivateLocked(subscriber);
                if (worker != null) {
                    workers.add(worker);
                }
            }
            subscribers.clear();
            history.clear();
        } finally {
            lock.unlock();
        }
        for (Thread worker : workers) {
            worker.interrupt();
        }
        for (CloseListener listener : listeners) {
            listener.invoke();
        }
    }

    private final class CloseListener implements AutoCloseable {
        private final Runnable callback;
        private final AtomicBoolean registered = new AtomicBoolean(true);

        private CloseListener(Runnable callback) { this.callback = callback; }

        private void invoke() {
            if (registered.compareAndSet(true, false)) callback.run();
        }

        @Override
        public void close() {
            if (registered.compareAndSet(true, false)) {
                lock.lock();
                try { closeListeners.remove(this); }
                finally { lock.unlock(); }
            }
        }
    }

    private void validateReplayCursorLocked(long lastEventId) {
        long oldestRetained = history.isEmpty() ? lastSequence + 1 : history.peekFirst().sequence();
        if (lastEventId > lastSequence || lastEventId < oldestRetained - 1) {
            throw new EventReplayUnavailableException(
                    lastEventId, oldestRetained, lastSequence);
        }
    }

    /** Marks a subscriber inactive. Callers must hold the lock and remove it from the set. */
    private Thread deactivateLocked(Subscriber subscriber) {
        if (!subscriber.open) {
            return null;
        }
        subscriber.open = false;
        subscriber.replay.clear();
        subscriber.pending.clear();
        subscriber.ready.signalAll();
        return subscriber.worker;
    }

    private void deliver(Subscriber subscriber) {
        while (true) {
            SequencedNetScopeEvent event;
            lock.lock();
            try {
                while (subscriber.open
                        && subscriber.replay.isEmpty()
                        && subscriber.pending.isEmpty()) {
                    try {
                        subscriber.ready.await();
                    } catch (InterruptedException exception) {
                        if (subscriber.open) {
                            deactivateLocked(subscriber);
                            subscribers.remove(subscriber);
                        }
                        Thread.currentThread().interrupt();
                        return;
                    }
                }
                if (!subscriber.open) {
                    return;
                }
                event = !subscriber.replay.isEmpty()
                        ? subscriber.replay.pollFirst()
                        : subscriber.pending.pollFirst();
            } finally {
                lock.unlock();
            }

            try {
                subscriber.listener.accept(event);
            } catch (RuntimeException exception) {
                LOGGER.log(Level.WARNING,
                        "Event subscriber failed while handling sequence " + event.sequence(),
                        exception);
            }
        }
    }

    private final class Subscriber implements NetScopeEventSubscription {
        private final Consumer<SequencedNetScopeEvent> listener;
        private final Condition ready;
        private final ArrayDeque<SequencedNetScopeEvent> replay;
        private final ArrayDeque<SequencedNetScopeEvent> pending;
        private Thread worker;
        private volatile boolean open = true;

        private Subscriber(
                Consumer<SequencedNetScopeEvent> listener,
                Condition ready,
                int pendingCapacity,
                List<SequencedNetScopeEvent> replay) {
            this.listener = listener;
            this.ready = ready;
            this.replay = new ArrayDeque<>(replay);
            this.pending = new ArrayDeque<>(pendingCapacity);
        }

        @Override
        public boolean isOpen() {
            return open;
        }

        @Override
        public void close() {
            Thread workerToInterrupt;
            lock.lock();
            try {
                workerToInterrupt = deactivateLocked(this);
                subscribers.remove(this);
            } finally {
                lock.unlock();
            }
            if (workerToInterrupt != null && workerToInterrupt != Thread.currentThread()) {
                workerToInterrupt.interrupt();
            }
        }
    }
}
