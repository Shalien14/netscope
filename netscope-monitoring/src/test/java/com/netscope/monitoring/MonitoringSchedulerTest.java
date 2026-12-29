package com.netscope.monitoring;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MonitoringSchedulerTest {

    @Test
    void shutdownStopsFutureCycles() throws Exception {
        AtomicInteger runs = new AtomicInteger();
        CountDownLatch firstCycle = new CountDownLatch(1);
        MonitoringScheduler scheduler = new MonitoringScheduler(() -> {
            runs.incrementAndGet();
            firstCycle.countDown();
        }, Duration.ofMillis(30));

        scheduler.start();
        assertTrue(firstCycle.await(1, TimeUnit.SECONDS));
        scheduler.shutdown();
        int runsAtShutdown = runs.get();
        Thread.sleep(100);

        assertEquals(runsAtShutdown, runs.get());
    }

    @Test
    void monitoringCyclesNeverOverlap() throws Exception {
        AtomicInteger activeCycles = new AtomicInteger();
        AtomicInteger maximumActiveCycles = new AtomicInteger();
        CountDownLatch twoCycles = new CountDownLatch(2);
        MonitoringScheduler scheduler = new MonitoringScheduler(() -> {
            int active = activeCycles.incrementAndGet();
            maximumActiveCycles.accumulateAndGet(active, Math::max);
            twoCycles.countDown();
            try {
                Thread.sleep(60);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            } finally {
                activeCycles.decrementAndGet();
            }
        }, Duration.ofMillis(5));

        scheduler.start();
        assertTrue(twoCycles.await(2, TimeUnit.SECONDS));
        scheduler.shutdown();

        assertEquals(1, maximumActiveCycles.get());
    }

    @Test
    void repeatedStartDoesNotScheduleDuplicateMonitoringThreads() throws Exception {
        CountDownLatch firstCycle = new CountDownLatch(1);
        MonitoringScheduler scheduler = new MonitoringScheduler(() -> {
            firstCycle.countDown();
        }, Duration.ofMillis(20));

        scheduler.start();
        scheduler.start();
        try {
            assertTrue(firstCycle.await(1, TimeUnit.SECONDS));
            long monitoringThreads = Thread.getAllStackTraces().keySet().stream()
                    .filter(Thread::isAlive)
                    .filter(thread -> thread.getName().equals("netscope-monitoring"))
                    .count();
            assertEquals(1, monitoringThreads);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void runtimeExceptionDoesNotCancelFutureCycles() throws Exception {
        AtomicInteger runs = new AtomicInteger();
        CountDownLatch secondCycle = new CountDownLatch(1);
        MonitoringScheduler scheduler = new MonitoringScheduler(() -> {
            if (runs.incrementAndGet() == 1) {
                throw new IllegalStateException("expected test exception");
            }
            secondCycle.countDown();
        }, Duration.ofMillis(10));

        scheduler.start();
        assertTrue(secondCycle.await(1, TimeUnit.SECONDS));
        scheduler.shutdown();

        assertTrue(runs.get() >= 2);
    }
}
