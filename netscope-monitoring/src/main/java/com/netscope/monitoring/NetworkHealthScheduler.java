package com.netscope.monitoring;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Runs recurring network health assessments on a dedicated single-thread scheduler.
 * Fixed-delay scheduling prevents cycles from overlapping, and failures are isolated so later
 * cycles continue.
 */
public final class NetworkHealthScheduler implements AutoCloseable {

    private static final Logger LOGGER =
            Logger.getLogger(NetworkHealthScheduler.class.getName());
    public static final String INTERVAL_PROPERTY = "netscope.health.interval-seconds";
    public static final long DEFAULT_INTERVAL_SECONDS = 10;
    public static final long MIN_INTERVAL_SECONDS = 1;
    public static final long MAX_INTERVAL_SECONDS = 86_400;
    private static final Duration DEFAULT_SHUTDOWN_TIMEOUT = Duration.ofSeconds(5);

    private final Supplier<NetworkHealthReport> healthAssessment;
    private final NetworkHealthHistoryRepository historyRepository;
    private final Duration interval;
    private final Duration shutdownTimeout;
    private final AtomicReference<NetworkHealthReport> latestReport;
    private final ScheduledExecutorService executor;
    private final List<Runnable> terminationActions = new ArrayList<>();
    private boolean started;
    private boolean closed;
    private int activeAssessments;

    public NetworkHealthScheduler(
            NetworkHealthService healthService,
            NetworkHealthHistoryRepository historyRepository,
            Duration interval,
            NetworkHealthReport initialReport) {
        this(requireService(healthService)::checkHealthReport,
                historyRepository, interval, initialReport);
    }

    public NetworkHealthScheduler(
            Supplier<NetworkHealthReport> healthAssessment,
            NetworkHealthHistoryRepository historyRepository,
            Duration interval,
            NetworkHealthReport initialReport) {
        this(healthAssessment, historyRepository, interval, initialReport,
                DEFAULT_SHUTDOWN_TIMEOUT);
    }

    NetworkHealthScheduler(
            Supplier<NetworkHealthReport> healthAssessment,
            NetworkHealthHistoryRepository historyRepository,
            Duration interval,
            NetworkHealthReport initialReport,
            Duration shutdownTimeout) {
        this.healthAssessment = Objects.requireNonNull(healthAssessment, "healthAssessment");
        this.historyRepository = Objects.requireNonNull(historyRepository, "historyRepository");
        this.interval = validateInterval(interval);
        this.shutdownTimeout = validateInterval(shutdownTimeout);
        this.latestReport = new AtomicReference<>(
                Objects.requireNonNull(initialReport, "initialReport"));
        this.executor = Executors.newSingleThreadScheduledExecutor(task -> {
            Thread thread = new Thread(task, "netscope-health");
            thread.setDaemon(true);
            return thread;
        });
    }

    /**
     * Resolves the configured interval in seconds. Invalid, non-numeric, and out-of-range values
     * are rejected instead of silently falling back to the default.
     */
    public static Duration intervalFromSystemProperties() {
        String raw = System.getProperty(INTERVAL_PROPERTY);
        if (raw == null || raw.isBlank()) {
            return Duration.ofSeconds(DEFAULT_INTERVAL_SECONDS);
        }
        long seconds;
        try {
            seconds = Long.parseLong(raw.trim());
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException(
                    INTERVAL_PROPERTY + " must be an integer number of seconds", exception);
        }
        if (seconds < MIN_INTERVAL_SECONDS || seconds > MAX_INTERVAL_SECONDS) {
            throw new IllegalArgumentException(INTERVAL_PROPERTY + " must be between "
                    + MIN_INTERVAL_SECONDS + " and " + MAX_INTERVAL_SECONDS + " seconds");
        }
        return Duration.ofSeconds(seconds);
    }

    private static NetworkHealthService requireService(NetworkHealthService healthService) {
        return Objects.requireNonNull(healthService, "healthService");
    }

    private static Duration validateInterval(Duration interval) {
        Objects.requireNonNull(interval, "interval");
        if (interval.isZero() || interval.isNegative()) {
            throw new IllegalArgumentException("interval must be positive");
        }
        try {
            interval.toNanos();
        } catch (ArithmeticException exception) {
            throw new IllegalArgumentException("interval is too large", exception);
        }
        return interval;
    }

    /** Starts recurring checks after one full interval; repeated calls do not duplicate work. */
    public synchronized void start() {
        if (closed) {
            throw new IllegalStateException("Network health scheduler is closed");
        }
        if (started) {
            return;
        }
        started = true;
        long delayNanos = interval.toNanos();
        executor.scheduleWithFixedDelay(
                this::runScheduledAssessment, delayNanos, delayNanos, TimeUnit.NANOSECONDS);
        LOGGER.log(Level.INFO,
                "Network health scheduler started: interval={0}, initialDelay={1}",
                new Object[]{interval, interval});
    }

    /** Most recent successfully persisted assessment, updated safely for runtime consumers. */
    public NetworkHealthReport latestReport() {
        return latestReport.get();
    }

    /** Most recent successfully persisted health snapshot, safe for concurrent consumers. */
    public NetworkHealthSnapshot latestSnapshot() {
        return latestReport.get().snapshot();
    }

    /** Whether the scheduler executor has fully terminated. */
    public boolean isTerminated() {
        return executor.isTerminated();
    }

    /**
     * Registers an action to run once shutdown has begun and no assessment is running. If that is
     * already true, the action runs synchronously on the calling thread.
     */
    public void whenTerminated(Runnable action) {
        Objects.requireNonNull(action, "action");
        boolean runNow;
        synchronized (this) {
            if (closed && activeAssessments == 0) {
                runNow = true;
            } else {
                terminationActions.add(action);
                runNow = false;
            }
        }
        if (runNow) {
            runTerminationAction(action);
        }
    }

    private void runScheduledAssessment() {
        synchronized (this) {
            if (closed) {
                return;
            }
            activeAssessments++;
        }
        try {
            long startedAt = System.nanoTime();
            LOGGER.info("Scheduled network health assessment cycle started");
            try {
                NetworkHealthReport report = Objects.requireNonNull(
                        healthAssessment.get(), "health assessment report");
                Long persistedId = null;
                try {
                    persistedId = historyRepository.save(
                            report.snapshot(), report.assessment());
                    latestReport.set(report);
                } catch (RuntimeException exception) {
                    LOGGER.log(Level.SEVERE,
                            "Scheduled network health snapshot persistence failed; the previous "
                                    + "persisted snapshot will remain latest for Sentinel and "
                                    + "future assessments will continue",
                            exception);
                }
                long durationMillis = (System.nanoTime() - startedAt) / 1_000_000;
                LOGGER.log(Level.INFO,
                        "Scheduled network health assessment cycle completed: status={0}, "
                                + "persistedSnapshotId={1}, durationMs={2}",
                        new Object[]{report.assessment().status(),
                                persistedId == null ? "failed" : persistedId, durationMillis});
            } catch (RuntimeException | Error failure) {
                long durationMillis = (System.nanoTime() - startedAt) / 1_000_000;
                LOGGER.log(Level.SEVERE,
                        "Scheduled network health assessment cycle failed after " + durationMillis
                                + " ms; future cycles will continue",
                        failure);
            }
        } finally {
            List<Runnable> actions = List.of();
            synchronized (this) {
                activeAssessments--;
                if (closed && activeAssessments == 0) {
                    actions = drainTerminationActionsLocked();
                }
            }
            runTerminationActions(actions);
        }
    }

    /**
     * Stops future cycles and waits for an in-flight assessment within the shutdown timeout. If it
     * does not finish, the assessment is interrupted and termination callbacks stay deferred until
     * it actually finishes.
     */
    public void shutdown() {
        List<Runnable> actions = List.of();
        synchronized (this) {
            if (closed) {
                return;
            }
            closed = true;
            executor.shutdown();
            if (activeAssessments == 0) {
                actions = drainTerminationActionsLocked();
            }
        }
        runTerminationActions(actions);

        boolean terminated;
        boolean interrupted = false;
        try {
            terminated = executor.awaitTermination(
                    shutdownTimeout.toNanos(), TimeUnit.NANOSECONDS);
        } catch (InterruptedException exception) {
            interrupted = true;
            Thread.currentThread().interrupt();
            terminated = executor.isTerminated();
        }
        if (terminated) {
            LOGGER.info("Network health scheduler stopped");
            return;
        }
        if (interrupted) {
            LOGGER.warning("Interrupted while waiting for network health scheduler termination; "
                    + "interrupting the active assessment, which may still be running");
        } else {
            LOGGER.log(Level.WARNING,
                    "Network health scheduler did not terminate within {0}; interrupting the "
                            + "active assessment, which may still be running",
                    shutdownTimeout);
        }
        executor.shutdownNow();
    }

    private List<Runnable> drainTerminationActionsLocked() {
        if (terminationActions.isEmpty()) {
            return List.of();
        }
        List<Runnable> actions = List.copyOf(terminationActions);
        terminationActions.clear();
        return actions;
    }

    private void runTerminationActions(List<Runnable> actions) {
        for (Runnable action : actions) {
            runTerminationAction(action);
        }
    }

    private void runTerminationAction(Runnable action) {
        try {
            action.run();
        } catch (RuntimeException exception) {
            LOGGER.log(Level.WARNING,
                    "Network health scheduler termination action failed", exception);
        }
    }

    @Override
    public void close() {
        shutdown();
    }
}
