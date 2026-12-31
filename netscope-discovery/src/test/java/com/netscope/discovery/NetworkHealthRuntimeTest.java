package com.netscope.discovery;

import com.netscope.monitoring.DnsHealthProbe;
import com.netscope.monitoring.HealthProbeResult;
import com.netscope.monitoring.HealthStatus;
import com.netscope.monitoring.NetworkHealthAssessment;
import com.netscope.monitoring.NetworkHealthConfiguration;
import com.netscope.monitoring.NetworkHealthHistoryRepository;
import com.netscope.monitoring.NetworkHealthService;
import com.netscope.monitoring.NetworkHealthSnapshot;
import com.netscope.monitoring.NetworkQualityAnalyzer;
import com.netscope.monitoring.NetworkQualityThresholds;
import com.netscope.monitoring.StoredNetworkHealthSnapshot;
import com.netscope.storage.DatabaseInitializer;
import com.netscope.storage.SqliteNetworkHealthHistoryRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.InetAddress;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NetworkHealthRuntimeTest {

    @TempDir
    Path tempDir;

    @Test
    void persistsInitialAndRecurringSnapshotsUsingOneLiveDnsProbeThenClosesIt() throws Exception {
        NetworkHealthConfiguration configuration = configuration();
        SqliteNetworkHealthHistoryRepository history = new SqliteNetworkHealthHistoryRepository(
                new DatabaseInitializer(tempDir.resolve("health.db")));
        AtomicInteger resolverCalls = new AtomicInteger();
        InetDnsHealthProbe probe = new InetDnsHealthProbe(configuration, hostname -> {
            resolverCalls.incrementAndGet();
            return new InetAddress[]{InetAddress.getLoopbackAddress()};
        }, Clock.systemUTC());
        NetworkHealthService service = service(configuration, probe);
        NetworkHealthRuntime runtime = NetworkHealthRuntime.initialize(
                probe, service, history, Duration.ofMillis(25));

        assertEquals(1, history.findRecent(10).size());
        assertTrue(runtime.initialSnapshotId().isPresent());
        assertEquals(2, resolverCalls.get(), "initial check should query both configured hostnames");
        assertEquals(runtime.initialReport().snapshot(), runtime.latestSnapshot());

        try {
            runtime.startMonitoring();
            awaitTrue(() -> history.findRecent(10).size() >= 2 && resolverCalls.get() >= 4);
        } finally {
            runtime.close();
            runtime.close();
        }

        assertTrue(history.findRecent(10).size() >= 2);
        assertTrue(resolverCalls.get() >= 4,
                "recurring checks should reuse the same live DNS probe");
        int callsAfterShutdown = resolverCalls.get();
        var afterClose = probe.measure();
        assertEquals(HealthStatus.UNKNOWN, afterClose.status());
        assertEquals(0, afterClose.totalQueries());
        assertEquals(callsAfterShutdown, resolverCalls.get(),
                "a closed DNS probe must not accept further resolver work");
    }

    @Test
    void initialPersistenceFailureRetainsReportAndLaterCyclesPersist() throws Exception {
        NetworkHealthConfiguration configuration = configuration();
        SqliteNetworkHealthHistoryRepository history = new SqliteNetworkHealthHistoryRepository(
                new DatabaseInitializer(tempDir.resolve("flaky-health.db")));
        AtomicBoolean failFirstSave = new AtomicBoolean(true);
        NetworkHealthHistoryRepository flakyHistory = new NetworkHealthHistoryRepository() {
            @Override
            public long save(
                    NetworkHealthSnapshot snapshot, NetworkHealthAssessment assessment) {
                if (failFirstSave.compareAndSet(true, false)) {
                    throw new IllegalStateException("database unavailable");
                }
                return history.save(snapshot, assessment);
            }

            @Override
            public Optional<StoredNetworkHealthSnapshot> findLatest() {
                return history.findLatest();
            }

            @Override
            public List<StoredNetworkHealthSnapshot> findRecent(int limit) {
                return history.findRecent(limit);
            }

            @Override
            public List<StoredNetworkHealthSnapshot> findBetween(
                    Instant fromInclusive, Instant toExclusive, int limit) {
                return history.findBetween(fromInclusive, toExclusive, limit);
            }
        };
        InetDnsHealthProbe probe = new InetDnsHealthProbe(configuration,
                hostname -> new InetAddress[]{InetAddress.getLoopbackAddress()},
                Clock.systemUTC());
        NetworkHealthRuntime runtime = NetworkHealthRuntime.initialize(
                probe, service(configuration, probe), flakyHistory, Duration.ofMillis(25));

        try {
            assertTrue(runtime.initialSnapshotId().isEmpty());
            assertTrue(history.findRecent(10).isEmpty());
            assertEquals(runtime.initialReport().snapshot(), runtime.latestSnapshot());

            runtime.startMonitoring();
            awaitTrue(() -> history.findRecent(10).size() >= 1);
            assertTrue(runtime.latestSnapshot().measuredAt()
                    .isAfter(runtime.initialReport().snapshot().measuredAt()));
        } finally {
            runtime.close();
        }
    }

    @Test
    void closeDefersDnsProbeClosureUntilBlockedAssessmentFinishes() throws Exception {
        NetworkHealthConfiguration configuration = configuration();
        SqliteNetworkHealthHistoryRepository history = new SqliteNetworkHealthHistoryRepository(
                new DatabaseInitializer(tempDir.resolve("blocked-health.db")));
        AtomicInteger resolverCalls = new AtomicInteger();
        InetDnsHealthProbe probe = new InetDnsHealthProbe(configuration, hostname -> {
            resolverCalls.incrementAndGet();
            return new InetAddress[]{InetAddress.getLoopbackAddress()};
        }, Clock.systemUTC());
        CountDownLatch recurringAssessmentStarted = new CountDownLatch(1);
        CountDownLatch releaseAssessment = new CountDownLatch(1);
        AtomicBoolean assessmentSawInterrupt = new AtomicBoolean();
        AtomicInteger healthProbeCalls = new AtomicInteger();
        DnsHealthProbe blockingDnsProbe = () -> {
            if (healthProbeCalls.incrementAndGet() >= 2) {
                recurringAssessmentStarted.countDown();
                while (true) {
                    try {
                        if (releaseAssessment.await(2, TimeUnit.SECONDS)) {
                            break;
                        }
                        throw new IllegalStateException("test did not release assessment");
                    } catch (InterruptedException exception) {
                        assessmentSawInterrupt.set(true);
                    }
                }
            }
            return probe.measure();
        };
        NetworkHealthService service = new NetworkHealthService(
                () -> new HealthProbeResult(HealthStatus.HEALTHY, Optional.empty()),
                () -> new HealthProbeResult(HealthStatus.HEALTHY, Optional.empty()),
                blockingDnsProbe,
                new NetworkQualityAnalyzer(configuration.qualityThresholds()));
        NetworkHealthRuntime runtime = NetworkHealthRuntime.initialize(
                probe, service, history, Duration.ofMillis(25));
        CountDownLatch closeFinished = new CountDownLatch(1);
        AtomicBoolean closeInterruptPreserved = new AtomicBoolean();
        Thread closer = new Thread(() -> {
            runtime.close();
            closeInterruptPreserved.set(Thread.currentThread().isInterrupted());
            closeFinished.countDown();
        }, "health-runtime-closer");

        try {
            assertEquals(1, history.findRecent(10).size());
            assertEquals(2, resolverCalls.get());
            runtime.startMonitoring();
            assertTrue(recurringAssessmentStarted.await(2, TimeUnit.SECONDS));

            closer.start();
            assertFalse(closeFinished.await(100, TimeUnit.MILLISECONDS),
                    "runtime close must wait for an in-flight assessment");

            closer.interrupt();
            assertTrue(closeFinished.await(2, TimeUnit.SECONDS));
            assertTrue(closeInterruptPreserved.get());
            awaitTrue(assessmentSawInterrupt::get);

            int callsBeforeDirectCheck = resolverCalls.get();
            var directCheck = probe.measure();
            assertEquals(HealthStatus.HEALTHY, directCheck.status(),
                    "probe must not be closed while an assessment is still running");
            assertEquals(callsBeforeDirectCheck + 2, resolverCalls.get());

            releaseAssessment.countDown();
            awaitTrue(() -> history.findRecent(10).size() >= 2);
            awaitTrue(() -> {
                var measurement = probe.measure();
                return measurement.status() == HealthStatus.UNKNOWN
                        && measurement.totalQueries() == 0;
            });
        } finally {
            releaseAssessment.countDown();
            closer.interrupt();
            runtime.close();
        }

        int callsAfterClose = resolverCalls.get();
        var afterClose = probe.measure();
        assertEquals(HealthStatus.UNKNOWN, afterClose.status());
        assertEquals(0, afterClose.totalQueries());
        assertEquals(callsAfterClose, resolverCalls.get(),
                "a closed DNS probe must not accept further resolver work");
    }

    @Test
    void initialAssessmentFailureClosesTheProbeAndDoesNotSchedule() throws Exception {
        NetworkHealthConfiguration configuration = configuration();
        SqliteNetworkHealthHistoryRepository history = new SqliteNetworkHealthHistoryRepository(
                new DatabaseInitializer(tempDir.resolve("failed-health.db")));
        AtomicInteger resolverCalls = new AtomicInteger();
        InetDnsHealthProbe probe = new InetDnsHealthProbe(configuration, hostname -> {
            resolverCalls.incrementAndGet();
            return new InetAddress[]{InetAddress.getLoopbackAddress()};
        }, Clock.systemUTC());
        DnsHealthProbe failingDns = () -> {
            throw new AssertionError("initial health check failed");
        };
        NetworkHealthService failingService = new NetworkHealthService(
                () -> HealthProbeResult.unknown(),
                () -> HealthProbeResult.unknown(),
                failingDns,
                new NetworkQualityAnalyzer(configuration.qualityThresholds()));

        assertThrows(AssertionError.class, () -> NetworkHealthRuntime.initialize(
                probe, failingService, history, Duration.ofMillis(20)));

        assertTrue(history.findRecent(10).isEmpty());
        var afterFailure = probe.measure();
        assertEquals(HealthStatus.UNKNOWN, afterFailure.status());
        assertEquals(0, afterFailure.totalQueries());
        assertEquals(0, resolverCalls.get());
        Thread.sleep(80);
        assertTrue(history.findRecent(10).isEmpty());
        assertTrue(Thread.getAllStackTraces().keySet().stream()
                .noneMatch(thread -> thread.isAlive()
                        && thread.getName().equals("netscope-health")));
    }

    @Test
    void schedulerCreationFailureAlsoClosesTheProbe() throws Exception {
        NetworkHealthConfiguration configuration = configuration();
        SqliteNetworkHealthHistoryRepository history = new SqliteNetworkHealthHistoryRepository(
                new DatabaseInitializer(tempDir.resolve("bad-interval.db")));
        AtomicInteger resolverCalls = new AtomicInteger();
        InetDnsHealthProbe probe = new InetDnsHealthProbe(configuration, hostname -> {
            resolverCalls.incrementAndGet();
            return new InetAddress[]{InetAddress.getLoopbackAddress()};
        }, Clock.systemUTC());
        NetworkHealthService service = service(configuration, probe);

        assertThrows(IllegalArgumentException.class, () -> NetworkHealthRuntime.initialize(
                probe, service, history, Duration.ZERO));

        var afterFailure = probe.measure();
        assertEquals(HealthStatus.UNKNOWN, afterFailure.status());
        assertEquals(0, afterFailure.totalQueries());
        assertTrue(resolverCalls.get() >= 2, "initial assessment ran before scheduler validation");
    }

    private static NetworkHealthService service(
            NetworkHealthConfiguration configuration, InetDnsHealthProbe probe) {
        return new NetworkHealthService(
                () -> new HealthProbeResult(HealthStatus.HEALTHY, Optional.empty()),
                () -> new HealthProbeResult(HealthStatus.HEALTHY, Optional.empty()),
                probe,
                new NetworkQualityAnalyzer(configuration.qualityThresholds()));
    }

    private static NetworkHealthConfiguration configuration() {
        return new NetworkHealthConfiguration(
                Duration.ofMillis(50), Duration.ofMillis(50), 1,
                List.of("1.1.1.1", "8.8.8.8"), Duration.ofMillis(100),
                List.of("one.test", "two.test"), 1, 1, Duration.ofMillis(50),
                NetworkQualityThresholds.defaults());
    }

    private static void awaitTrue(java.util.function.BooleanSupplier condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        while (System.nanoTime() < deadline) {
            if (condition.getAsBoolean()) {
                return;
            }
            Thread.sleep(10);
        }
        assertTrue(condition.getAsBoolean(), "condition was not met in time");
    }
}
