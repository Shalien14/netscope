package com.netscope.monitoring;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NetworkHealthSchedulerTest {
    private static final Instant START = Instant.parse("2026-01-01T12:00:00Z");

    @Test
    void waitsOneIntervalBeforeFirstCycleAndPersistsLatestSnapshot() throws Exception {
        RecordingRepository repository = new RecordingRepository();
        AtomicInteger checks = new AtomicInteger();
        AtomicReference<Instant> generatedAt = new AtomicReference<>();
        CountDownLatch twoCycles = new CountDownLatch(2);
        NetworkHealthReport initial = report(START);
        NetworkHealthScheduler scheduler = new NetworkHealthScheduler(
                () -> {
                    Instant at = START.plusSeconds(checks.incrementAndGet());
                    generatedAt.set(at);
                    twoCycles.countDown();
                    return report(at);
                },
                repository, Duration.ofMillis(150), initial);

        try {
            scheduler.start();
            assertFalse(twoCycles.await(40, TimeUnit.MILLISECONDS),
                    "first cycle must wait for the configured interval");
            assertTrue(twoCycles.await(2, TimeUnit.SECONDS));
        } finally {
            scheduler.close();
        }

        assertTrue(repository.saves.get() >= 2);
        assertEquals(generatedAt.get(), scheduler.latestSnapshot().measuredAt());
        assertEquals("netscope-health", repository.lastSaveThread);
    }

    @Test
    void cyclesNeverOverlapEvenWhenAssessmentTakesLongerThanInterval() throws Exception {
        AtomicInteger active = new AtomicInteger();
        AtomicInteger maximumActive = new AtomicInteger();
        AtomicInteger runs = new AtomicInteger();
        CountDownLatch twoCycles = new CountDownLatch(2);
        NetworkHealthScheduler scheduler = new NetworkHealthScheduler(
                () -> {
                    int current = active.incrementAndGet();
                    maximumActive.accumulateAndGet(current, Math::max);
                    try {
                        Thread.sleep(70);
                        return report(START.plusSeconds(runs.incrementAndGet()));
                    } catch (InterruptedException exception) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException(exception);
                    } finally {
                        active.decrementAndGet();
                        twoCycles.countDown();
                    }
                },
                new RecordingRepository(), Duration.ofMillis(10), report(START));

        try {
            scheduler.start();
            assertTrue(twoCycles.await(2, TimeUnit.SECONDS));
        } finally {
            scheduler.close();
        }

        assertEquals(1, maximumActive.get());
    }

    @Test
    void assessmentFailureIsLoggedAndFutureCyclesContinue() throws Exception {
        RecordingRepository repository = new RecordingRepository();
        AtomicInteger calls = new AtomicInteger();
        CountDownLatch secondCycle = new CountDownLatch(1);
        List<LogRecord> logs = new CopyOnWriteArrayList<>();
        Logger logger = Logger.getLogger(NetworkHealthScheduler.class.getName());
        Handler handler = recordingHandler(logs);
        logger.addHandler(handler);
        NetworkHealthReport initial = report(START);
        NetworkHealthReport next = report(START.plusSeconds(2));
        NetworkHealthScheduler scheduler = new NetworkHealthScheduler(
                () -> {
                    if (calls.incrementAndGet() == 1) {
                        throw new IllegalStateException("probe configuration failed");
                    }
                    secondCycle.countDown();
                    return next;
                },
                repository, Duration.ofMillis(25), initial);

        try {
            scheduler.start();
            assertTrue(secondCycle.await(2, TimeUnit.SECONDS));
        } finally {
            scheduler.close();
            logger.removeHandler(handler);
        }

        assertEquals(1, repository.saves.get());
        assertEquals(next.snapshot(), scheduler.latestSnapshot());
        assertTrue(messages(logs).stream()
                .anyMatch(message -> message.contains("cycle started")));
        assertTrue(messages(logs).stream()
                .anyMatch(message -> message.contains("cycle failed after")
                        && message.contains("ms")));
        assertTrue(messages(logs).stream()
                .anyMatch(message -> message.contains("cycle completed")
                        && message.contains("durationMs=")));
    }

    @Test
    void persistenceFailureKeepsPreviousSnapshotAndNextSuccessfulCyclePublishes() throws Exception {
        RecordingRepository repository = new RecordingRepository();
        repository.failSaves.set(1);
        repository.blockedAttempt = 2;
        CountDownLatch firstAttempt = new CountDownLatch(1);
        CountDownLatch secondSaveEntered = new CountDownLatch(1);
        CountDownLatch releaseSecondSave = new CountDownLatch(1);
        repository.saveAttemptObserver = firstAttempt;
        repository.blockedSaveEntered = secondSaveEntered;
        repository.releaseBlockedSave = releaseSecondSave;
        AtomicInteger calls = new AtomicInteger();
        AtomicReference<NetworkHealthReport> secondReport = new AtomicReference<>();
        List<LogRecord> logs = new CopyOnWriteArrayList<>();
        Logger logger = Logger.getLogger(NetworkHealthScheduler.class.getName());
        Handler handler = recordingHandler(logs);
        logger.addHandler(handler);
        NetworkHealthReport initial = report(START);
        NetworkHealthScheduler scheduler = new NetworkHealthScheduler(
                () -> {
                    int cycle = calls.incrementAndGet();
                    NetworkHealthReport report = report(START.plusSeconds(cycle));
                    if (cycle == 2) {
                        secondReport.set(report);
                    }
                    return report;
                },
                repository, Duration.ofMillis(150), initial);

        try {
            scheduler.start();
            assertTrue(firstAttempt.await(2, TimeUnit.SECONDS));
            assertTrue(secondSaveEntered.await(2, TimeUnit.SECONDS));
            assertEquals(initial.snapshot(), scheduler.latestSnapshot(),
                    "neither a failed save nor an in-progress save may replace latest");
            assertFalse(messages(logs).stream()
                    .anyMatch(message -> message.contains("cycle completed")
                            && message.contains("persistedSnapshotId=2")));

            releaseSecondSave.countDown();
            awaitTrue(() -> secondReport.get() != null
                    && scheduler.latestSnapshot().equals(secondReport.get().snapshot()));
        } finally {
            releaseSecondSave.countDown();
            scheduler.close();
            logger.removeHandler(handler);
        }

        assertTrue(messages(logs).stream()
                .anyMatch(message -> message.contains("persistence failed")));
    }

    @Test
    void shutdownWaitsForBlockedAssessmentAndRunsTerminationActionAfterItFinishes()
            throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch finished = new CountDownLatch(1);
        AtomicInteger runs = new AtomicInteger();
        AtomicBoolean actionRan = new AtomicBoolean();
        AtomicBoolean actionRanAfterFinish = new AtomicBoolean();
        NetworkHealthReport next = report(START.plusSeconds(1));
        NetworkHealthScheduler scheduler = new NetworkHealthScheduler(
                () -> {
                    runs.incrementAndGet();
                    started.countDown();
                    awaitUninterruptibly(release);
                    finished.countDown();
                    return next;
                },
                new RecordingRepository(), Duration.ofMillis(10), report(START),
                Duration.ofSeconds(2));
        scheduler.whenTerminated(() -> {
            actionRanAfterFinish.set(finished.getCount() == 0);
            actionRan.set(true);
        });

        ExecutorService closer = Executors.newSingleThreadExecutor();
        try {
            scheduler.start();
            assertTrue(started.await(2, TimeUnit.SECONDS));
            Future<?> closeFuture = closer.submit(scheduler::close);
            assertThrows(TimeoutException.class,
                    () -> closeFuture.get(150, TimeUnit.MILLISECONDS));
            assertFalse(actionRan.get());

            release.countDown();
            closeFuture.get(2, TimeUnit.SECONDS);

            assertTrue(actionRan.get());
            assertTrue(actionRanAfterFinish.get());
            assertEquals(1, runs.get());
        } finally {
            release.countDown();
            scheduler.close();
            closer.shutdownNow();
        }
    }

    @Test
    void shutdownTimeoutLogsStillRunningAndDefersTerminationUntilAssessmentFinishes()
            throws Exception {
        List<LogRecord> logs = new CopyOnWriteArrayList<>();
        Logger logger = Logger.getLogger(NetworkHealthScheduler.class.getName());
        Handler handler = recordingHandler(logs);
        logger.addHandler(handler);
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch finished = new CountDownLatch(1);
        AtomicBoolean sawInterrupt = new AtomicBoolean();
        AtomicInteger runs = new AtomicInteger();
        AtomicBoolean actionRan = new AtomicBoolean();
        AtomicBoolean actionRanAfterFinish = new AtomicBoolean();
        NetworkHealthScheduler scheduler = new NetworkHealthScheduler(
                () -> {
                    runs.incrementAndGet();
                    started.countDown();
                    boolean interrupted = false;
                    while (true) {
                        try {
                            if (release.await(2, TimeUnit.SECONDS)) {
                                break;
                            }
                            throw new IllegalStateException("test did not release assessment");
                        } catch (InterruptedException exception) {
                            interrupted = true;
                        }
                    }
                    sawInterrupt.set(interrupted);
                    finished.countDown();
                    return report(START.plusSeconds(1));
                },
                new RecordingRepository(), Duration.ofMillis(10), report(START),
                Duration.ofMillis(80));

        try {
            scheduler.start();
            assertTrue(started.await(2, TimeUnit.SECONDS));

            scheduler.shutdown();

            assertFalse(scheduler.isTerminated());
            assertTrue(messages(logs).stream()
                    .anyMatch(message -> message.contains("did not terminate within")
                            && message.contains("may still be running")));
            scheduler.whenTerminated(() -> {
                actionRanAfterFinish.set(finished.getCount() == 0);
                actionRan.set(true);
            });
            assertFalse(actionRan.get());
            scheduler.shutdown();
            assertFalse(scheduler.isTerminated());
            assertEquals(1, runs.get());

            release.countDown();
            awaitTrue(actionRan::get);
            awaitTrue(scheduler::isTerminated);

            assertTrue(sawInterrupt.get());
            assertTrue(actionRanAfterFinish.get());
            assertEquals(1, runs.get());
        } finally {
            release.countDown();
            scheduler.close();
            logger.removeHandler(handler);
        }
    }

    @Test
    void interruptedShutdownPreservesInterruptFlagAndStillAttemptsTermination()
            throws Exception {
        List<LogRecord> logs = new CopyOnWriteArrayList<>();
        Logger logger = Logger.getLogger(NetworkHealthScheduler.class.getName());
        Handler handler = recordingHandler(logs);
        logger.addHandler(handler);
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch finished = new CountDownLatch(1);
        AtomicBoolean sawInterrupt = new AtomicBoolean();
        AtomicBoolean actionRan = new AtomicBoolean();
        NetworkHealthScheduler scheduler = new NetworkHealthScheduler(
                () -> {
                    started.countDown();
                    boolean interrupted = false;
                    while (true) {
                        try {
                            if (release.await(2, TimeUnit.SECONDS)) {
                                break;
                            }
                            throw new IllegalStateException("test did not release assessment");
                        } catch (InterruptedException exception) {
                            interrupted = true;
                        }
                    }
                    sawInterrupt.set(interrupted);
                    finished.countDown();
                    return report(START.plusSeconds(1));
                },
                new RecordingRepository(), Duration.ofMillis(10), report(START),
                Duration.ofSeconds(2));

        try {
            scheduler.start();
            assertTrue(started.await(2, TimeUnit.SECONDS));

            Thread.currentThread().interrupt();
            try {
                scheduler.shutdown();
                assertTrue(Thread.currentThread().isInterrupted(),
                        "shutdown must preserve the caller's interrupt flag");
            } finally {
                Thread.interrupted();
            }

            assertFalse(scheduler.isTerminated());
            assertTrue(messages(logs).stream()
                    .anyMatch(message -> message.contains("Interrupted while waiting")
                            && message.contains("may still be running")));
            scheduler.whenTerminated(() -> actionRan.set(true));
            assertFalse(actionRan.get());

            release.countDown();
            awaitTrue(actionRan::get);
            awaitTrue(scheduler::isTerminated);

            assertTrue(sawInterrupt.get());
            assertEquals(0, finished.getCount());
        } finally {
            Thread.interrupted();
            release.countDown();
            scheduler.close();
            logger.removeHandler(handler);
        }
    }

    @Test
    void closeIsIdempotentAndStopsFutureCycles() throws Exception {
        CountDownLatch firstCycle = new CountDownLatch(1);
        AtomicInteger runs = new AtomicInteger();
        NetworkHealthScheduler scheduler = new NetworkHealthScheduler(
                () -> {
                    runs.incrementAndGet();
                    firstCycle.countDown();
                    return report(START.plusSeconds(1));
                },
                new RecordingRepository(), Duration.ofMillis(20), report(START));

        scheduler.start();
        assertTrue(firstCycle.await(2, TimeUnit.SECONDS));
        scheduler.close();
        scheduler.close();
        scheduler.shutdown();
        int runsAfterClose = runs.get();
        Thread.sleep(120);

        assertEquals(runsAfterClose, runs.get());
        assertTrue(Thread.getAllStackTraces().keySet().stream()
                .noneMatch(thread -> thread.isAlive()
                        && thread.getName().equals("netscope-health")));
        assertThrows(IllegalStateException.class, scheduler::start);

        NetworkHealthScheduler unstarted = new NetworkHealthScheduler(
                () -> report(START), new RecordingRepository(), Duration.ofMillis(20), report(START));
        unstarted.close();
        unstarted.close();
    }

    @Test
    void serviceConstructorRunsRecurringHealthAssessments() throws Exception {
        AtomicInteger dnsChecks = new AtomicInteger();
        CountDownLatch twoChecks = new CountDownLatch(2);
        NetworkHealthConfiguration configuration = NetworkHealthConfiguration.defaults();
        NetworkHealthService service = new NetworkHealthService(
                () -> HealthProbeResult.unknown(),
                () -> HealthProbeResult.unknown(),
                () -> {
                    dnsChecks.incrementAndGet();
                    twoChecks.countDown();
                    return DnsHealthMeasurement.unknown(Instant.now());
                },
                new NetworkQualityAnalyzer(configuration.qualityThresholds()));
        NetworkHealthReport initial = service.checkHealthReport();
        NetworkHealthScheduler scheduler = new NetworkHealthScheduler(
                service, new RecordingRepository(), Duration.ofMillis(20), initial);

        try {
            scheduler.start();
            assertTrue(twoChecks.await(2, TimeUnit.SECONDS));
        } finally {
            scheduler.close();
        }

        assertTrue(dnsChecks.get() >= 2);
    }

    @Test
    void intervalConfigurationDefaultsToTenSecondsAndRejectsInvalidValues() {
        String previous = System.getProperty(NetworkHealthScheduler.INTERVAL_PROPERTY);
        try {
            System.clearProperty(NetworkHealthScheduler.INTERVAL_PROPERTY);
            assertEquals(Duration.ofSeconds(10),
                    NetworkHealthScheduler.intervalFromSystemProperties());

            System.setProperty(NetworkHealthScheduler.INTERVAL_PROPERTY, "7");
            assertEquals(Duration.ofSeconds(7),
                    NetworkHealthScheduler.intervalFromSystemProperties());

            for (String invalid : List.of("0", "-1", "abc", "  ", "86401")) {
                System.setProperty(NetworkHealthScheduler.INTERVAL_PROPERTY, invalid);
                if (invalid.isBlank()) {
                    assertEquals(Duration.ofSeconds(10),
                            NetworkHealthScheduler.intervalFromSystemProperties());
                } else {
                    assertThrows(IllegalArgumentException.class,
                            NetworkHealthScheduler::intervalFromSystemProperties);
                }
            }
        } finally {
            if (previous == null) {
                System.clearProperty(NetworkHealthScheduler.INTERVAL_PROPERTY);
            } else {
                System.setProperty(NetworkHealthScheduler.INTERVAL_PROPERTY, previous);
            }
        }
    }

    @Test
    void constructorRejectsNonPositiveIntervals() {
        assertThrows(IllegalArgumentException.class, () -> new NetworkHealthScheduler(
                () -> report(START), new RecordingRepository(), Duration.ZERO, report(START)));
        assertThrows(IllegalArgumentException.class, () -> new NetworkHealthScheduler(
                () -> report(START), new RecordingRepository(),
                Duration.ofSeconds(-1), report(START)));
    }

    private static void awaitUninterruptibly(CountDownLatch latch) {
        boolean interrupted = false;
        while (true) {
            try {
                if (latch.await(2, TimeUnit.SECONDS)) {
                    break;
                }
                throw new IllegalStateException("test did not release latch");
            } catch (InterruptedException exception) {
                interrupted = true;
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private static void awaitTrue(BooleanSupplier condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        while (System.nanoTime() < deadline) {
            if (condition.getAsBoolean()) {
                return;
            }
            Thread.sleep(5);
        }
        assertTrue(condition.getAsBoolean(), "condition was not met in time");
    }

    private static Handler recordingHandler(List<LogRecord> logs) {
        return new Handler() {
            @Override
            public void publish(LogRecord record) {
                logs.add(record);
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
    }

    private static List<String> messages(List<LogRecord> logs) {
        List<String> formatted = new ArrayList<>();
        for (LogRecord log : logs) {
            String message = log.getMessage();
            Object[] parameters = log.getParameters();
            if (parameters != null && message != null) {
                for (int index = 0; index < parameters.length; index++) {
                    message = message.replace("{" + index + "}", String.valueOf(parameters[index]));
                }
            }
            formatted.add(message);
        }
        return formatted;
    }

    private static NetworkHealthReport report(Instant at) {
        NetworkHealthSnapshot snapshot = new NetworkHealthSnapshot(
                HealthStatus.HEALTHY, HealthStatus.HEALTHY, Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                NetworkQualityAssessment.unknown(), at);
        return new NetworkHealthReport(snapshot, new NetworkHealthAssessor().assess(snapshot));
    }

    private static final class RecordingRepository implements NetworkHealthHistoryRepository {
        private final AtomicInteger attempts = new AtomicInteger();
        private final AtomicInteger saves = new AtomicInteger();
        private final AtomicInteger failSaves = new AtomicInteger();
        private volatile CountDownLatch saveAttemptObserver;
        private volatile CountDownLatch blockedSaveEntered;
        private volatile CountDownLatch releaseBlockedSave;
        private volatile int blockedAttempt;
        private volatile String lastSaveThread;

        @Override
        public long save(NetworkHealthSnapshot snapshot, NetworkHealthAssessment assessment) {
            int attempt = attempts.incrementAndGet();
            lastSaveThread = Thread.currentThread().getName();
            if (attempt == blockedAttempt) {
                CountDownLatch entered = blockedSaveEntered;
                if (entered != null) {
                    entered.countDown();
                }
                CountDownLatch release = releaseBlockedSave;
                if (release != null) {
                    try {
                        if (!release.await(2, TimeUnit.SECONDS)) {
                            throw new IllegalStateException("test did not release blocked save");
                        }
                    } catch (InterruptedException exception) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException(exception);
                    }
                }
            }
            if (failSaves.getAndUpdate(value -> Math.max(0, value - 1)) > 0) {
                notifyAttempt();
                throw new IllegalStateException("database unavailable");
            }
            notifyAttempt();
            return saves.incrementAndGet();
        }

        private void notifyAttempt() {
            CountDownLatch observer = saveAttemptObserver;
            if (observer != null) {
                observer.countDown();
            }
        }

        @Override
        public Optional<StoredNetworkHealthSnapshot> findLatest() {
            return Optional.empty();
        }

        @Override
        public List<StoredNetworkHealthSnapshot> findRecent(int limit) {
            return List.of();
        }

        @Override
        public List<StoredNetworkHealthSnapshot> findBetween(
                Instant fromInclusive, Instant toExclusive, int limit) {
            return List.of();
        }
    }
}
