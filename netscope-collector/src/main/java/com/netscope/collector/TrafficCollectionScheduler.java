package com.netscope.collector;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Bounded scheduler dedicated to traffic collection. It is intentionally separate from the
 * device monitoring scheduler and runs cycles serially on its own daemon thread.
 */
public final class TrafficCollectionScheduler implements AutoCloseable {
    private static final Logger LOGGER = Logger.getLogger(TrafficCollectionScheduler.class.getName());
    private static final Duration SHUTDOWN_TIMEOUT = Duration.ofSeconds(5);

    private final ScheduledExecutorService executor =
            Executors.newSingleThreadScheduledExecutor(task -> {
                Thread thread = new Thread(task, "netscope-traffic-collector");
                thread.setDaemon(true);
                return thread;
            });
    private final Runnable cycle;
    private final Duration interval;
    private final AtomicBoolean started = new AtomicBoolean();
    private final AtomicBoolean closed = new AtomicBoolean();

    public TrafficCollectionScheduler(Runnable cycle, Duration interval) {
        this.cycle = Objects.requireNonNull(cycle, "cycle");
        this.interval = Objects.requireNonNull(interval, "interval");
        if (interval.isZero() || interval.isNegative()) {
            throw new IllegalArgumentException("interval must be positive");
        }
    }

    /** Starts immediately; repeated calls do not schedule duplicate tasks. */
    public void start() {
        if (closed.get()) throw new IllegalStateException("scheduler is closed");
        if (started.compareAndSet(false, true)) {
            executor.scheduleWithFixedDelay(this::runCycleSafely, 0, interval.toNanos(), TimeUnit.NANOSECONDS);
        }
    }

    private void runCycleSafely() {
        try {
            cycle.run();
        } catch (RuntimeException exception) {
            LOGGER.log(Level.SEVERE, "Traffic collection cycle failed; future cycles will continue", exception);
        }
    }

    public void shutdown() {
        if (!closed.compareAndSet(false, true)) return;
        executor.shutdown();
        try {
            if (!executor.awaitTermination(SHUTDOWN_TIMEOUT.toNanos(), TimeUnit.NANOSECONDS)) {
                executor.shutdownNow();
            }
        } catch (InterruptedException exception) {
            executor.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public void close() {
        shutdown();
    }
}
