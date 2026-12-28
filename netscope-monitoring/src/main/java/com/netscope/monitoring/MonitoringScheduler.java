package com.netscope.monitoring;

import java.time.Duration;
import java.util.Objects;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** Runs monitoring cycles serially and keeps scheduling after a failed cycle. */
public final class MonitoringScheduler implements AutoCloseable {

    private static final Logger LOGGER =
            Logger.getLogger(MonitoringScheduler.class.getName());
    private static final Duration SHUTDOWN_TIMEOUT = Duration.ofSeconds(5);

    private final ScheduledExecutorService executor =
            Executors.newSingleThreadScheduledExecutor(task -> {
                Thread thread = new Thread(task, "netscope-monitoring");
                thread.setDaemon(false);
                return thread;
            });
    private final Runnable monitoringCycle;
    private final Duration interval;
    private final AtomicBoolean started = new AtomicBoolean();

    public MonitoringScheduler(Runnable monitoringCycle, Duration interval) {
        this.monitoringCycle = Objects.requireNonNull(monitoringCycle, "monitoringCycle");
        this.interval = Objects.requireNonNull(interval, "interval");
        if (interval.isZero() || interval.isNegative()) {
            throw new IllegalArgumentException("interval must be positive");
        }
    }

    /** Starts immediately; repeated start calls do not schedule duplicate tasks. */
    public void start() {
        if (started.compareAndSet(false, true)) {
            executor.scheduleWithFixedDelay(
                    this::runCycleSafely, 0, interval.toNanos(), TimeUnit.NANOSECONDS);
        }
    }

    private void runCycleSafely() {
        try {
            monitoringCycle.run();
        } catch (RuntimeException exception) {
            LOGGER.log(Level.SEVERE,
                    "Monitoring cycle failed; future cycles will continue", exception);
        }
    }

    /** Stops future cycles and waits briefly for an in-flight cycle to finish. */
    public void shutdown() {
        executor.shutdown();
        try {
            if (!executor.awaitTermination(
                    SHUTDOWN_TIMEOUT.toNanos(), TimeUnit.NANOSECONDS)) {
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
