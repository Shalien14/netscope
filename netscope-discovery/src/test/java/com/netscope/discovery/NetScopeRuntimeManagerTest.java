package com.netscope.discovery;

import com.netscope.storage.DatabaseInitializer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NetScopeRuntimeManagerTest {
    @TempDir Path tempDir;

    @Test
    void restartClosesOldRuntimeAndInstallsReplacement() {
        AtomicInteger closed = new AtomicInteger();
        NetScopeRuntime oldRuntime = fakeRuntime(closed, Instant.parse("2026-12-01T10:00:00Z"));
        NetScopeRuntime replacement = fakeRuntime(new AtomicInteger(), Instant.parse("2026-12-01T10:01:00Z"));
        NetScopeRuntimeManager manager = new NetScopeRuntimeManager(oldRuntime,
                () -> replacement, tempDir.resolve("netscope.db"));

        NetScopeRuntimeStatus result = manager.restart();

        assertEquals(1, closed.get());
        assertEquals(replacement.startedAt(), manager.startedAt());
        assertEquals(NetScopeRuntimeStatus.State.RUNNING, result.state());
        manager.close();
    }

    @Test
    void resetDeletesOnlyConfiguredDatabaseSidecarsAndInitializesFreshDatabase() throws Exception {
        Path database = tempDir.resolve("nested").resolve("netscope.db");
        Files.createDirectories(database.getParent());
        Files.writeString(database, "old");
        Path wal = database.resolveSibling("netscope.db-wal");
        Path shm = database.resolveSibling("netscope.db-shm");
        Path unrelated = tempDir.resolve("keep.txt");
        Files.writeString(wal, "wal");
        Files.writeString(shm, "shm");
        Files.writeString(unrelated, "keep");
        AtomicInteger starts = new AtomicInteger();
        NetScopeRuntimeManager manager = new NetScopeRuntimeManager(
                fakeRuntime(new AtomicInteger(), Instant.now()),
                () -> { starts.incrementAndGet(); return fakeRuntime(new AtomicInteger(), Instant.now()); },
                database);

        manager.resetAllData("RESET");

        assertEquals(1, starts.get());
        assertTrue(Files.exists(database));
        assertEquals(DatabaseInitializer.TRAFFIC_SCHEMA_VERSION, new DatabaseInitializer(database).schemaVersion());
        assertFalse(Files.exists(wal));
        assertFalse(Files.exists(shm));
        assertTrue(Files.exists(unrelated));
        manager.close();
    }

    @Test
    void resetRequiresExactConfirmation() {
        NetScopeRuntimeManager manager = new NetScopeRuntimeManager(
                fakeRuntime(new AtomicInteger(), Instant.now()), () -> fakeRuntime(new AtomicInteger(), Instant.now()),
                tempDir.resolve("netscope.db"));
        assertThrows(IllegalArgumentException.class, () -> manager.resetAllData("reset"));
        manager.close();
    }

    @Test
    void concurrentManagementOperationIsRejected() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        NetScopeRuntimeManager manager = new NetScopeRuntimeManager(
                fakeRuntime(new AtomicInteger(), Instant.now()),
                () -> {
                    entered.countDown();
                    release.await(2, TimeUnit.SECONDS);
                    return fakeRuntime(new AtomicInteger(), Instant.now());
                }, tempDir.resolve("netscope.db"));
        Thread first = new Thread(manager::restart);
        first.start();
        assertTrue(entered.await(2, TimeUnit.SECONDS));
        assertThrows(NetScopeManagementBusyException.class, manager::restart);
        release.countDown();
        first.join(2_000);
        manager.close();
    }

    @Test
    void operationsAreRejectedAfterShutdownBegins() {
        NetScopeRuntimeManager manager = new NetScopeRuntimeManager(
                fakeRuntime(new AtomicInteger(), Instant.now()), () -> fakeRuntime(new AtomicInteger(), Instant.now()),
                tempDir.resolve("netscope.db"));
        manager.close();

        assertThrows(NetScopeManagementShutdownException.class, manager::restart);
        assertThrows(NetScopeManagementShutdownException.class, () -> manager.resetAllData("RESET"));
    }

    @Test
    void startupFailureClosesPartiallyInitializedReplacementAndLeavesRecoverableError() {
        AtomicInteger partialClosed = new AtomicInteger();
        NetScopeRuntime partial = fakeRuntime(partialClosed, Instant.now());
        NetScopeRuntimeManager manager = new NetScopeRuntimeManager(
                fakeRuntime(new AtomicInteger(), Instant.now()),
                () -> { throw new NetScopeRuntimeStartupException("startup failed", partial,
                        new IllegalStateException("test failure")); }, tempDir.resolve("netscope.db"));

        assertThrows(NetScopeManagementException.class, manager::restart);
        assertEquals(1, partialClosed.get());
        assertEquals(NetScopeRuntimeStatus.State.ERROR, manager.managementStatus().state());
        manager.close();
    }

    @Test
    void shutdownRequestedDuringRestartDoesNotLeaveManagerRunning() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger replacementClosed = new AtomicInteger();
        NetScopeRuntime replacement = fakeRuntime(replacementClosed, Instant.now());
        NetScopeRuntimeManager manager = new NetScopeRuntimeManager(
                fakeRuntime(new AtomicInteger(), Instant.now()),
                () -> {
                    entered.countDown();
                    release.await(2, TimeUnit.SECONDS);
                    return replacement;
                }, tempDir.resolve("netscope.db"));
        AtomicReference<Throwable> restartFailure = new AtomicReference<>();
        Thread restart = new Thread(() -> {
            try {
                manager.restart();
            } catch (Throwable failure) {
                restartFailure.set(failure);
            }
        });
        restart.start();
        assertTrue(entered.await(2, TimeUnit.SECONDS));

        Thread shutdown = new Thread(manager::close);
        shutdown.start();
        long shutdownDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        boolean shutdownObserved = false;
        while (System.nanoTime() < shutdownDeadline) {
            try {
                manager.restart();
            } catch (NetScopeManagementShutdownException expected) {
                shutdownObserved = true;
                break;
            } catch (NetScopeManagementBusyException expected) {
                Thread.yield();
            }
        }
        assertTrue(shutdownObserved);
        release.countDown();
        restart.join(2_000);
        shutdown.join(2_000);

        assertTrue(restartFailure.get() instanceof NetScopeManagementShutdownException);
        assertEquals(1, replacementClosed.get());
        assertEquals(NetScopeRuntimeStatus.State.STOPPED, manager.managementStatus().state());
    }

    @Test
    void shutdownReplacementCleanupFailureLeavesErrorStateAndDoesNotCloseTwice() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger replacementClosed = new AtomicInteger();
        IllegalStateException cleanupFailure = new IllegalStateException("replacement close failed");
        NetScopeRuntime replacement = fakeRuntime(replacementClosed, Instant.now(), cleanupFailure);
        NetScopeRuntimeManager manager = new NetScopeRuntimeManager(
                fakeRuntime(new AtomicInteger(), Instant.now()),
                () -> {
                    entered.countDown();
                    release.await(2, TimeUnit.SECONDS);
                    return replacement;
                }, tempDir.resolve("netscope.db"));
        AtomicReference<Throwable> restartFailure = new AtomicReference<>();
        Thread restart = new Thread(() -> {
            try {
                manager.restart();
            } catch (Throwable failure) {
                restartFailure.set(failure);
            }
        });
        restart.start();
        assertTrue(entered.await(2, TimeUnit.SECONDS));

        Thread shutdown = new Thread(manager::close);
        shutdown.start();
        long shutdownDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        boolean shutdownObserved = false;
        while (System.nanoTime() < shutdownDeadline) {
            try {
                manager.restart();
            } catch (NetScopeManagementShutdownException expected) {
                shutdownObserved = true;
                break;
            } catch (NetScopeManagementBusyException expected) {
                Thread.yield();
            }
        }
        assertTrue(shutdownObserved);
        release.countDown();
        restart.join(2_000);
        shutdown.join(2_000);

        assertTrue(restartFailure.get() instanceof NetScopeManagementShutdownException);
        assertEquals(cleanupFailure, restartFailure.get().getSuppressed()[0]);
        assertEquals(1, replacementClosed.get());
        assertEquals(NetScopeRuntimeStatus.State.ERROR, manager.managementStatus().state());
        assertEquals("NetScope runtime shutdown failed while cleaning up the replacement runtime.",
                manager.managementStatus().detail());
    }

    @Test
    void startupErrorIsPreservedAndLeavesErrorState() {
        AssertionError startupError = new AssertionError("startup error");
        NetScopeRuntimeManager manager = new NetScopeRuntimeManager(
                fakeRuntime(new AtomicInteger(), Instant.now()),
                () -> { throw startupError; }, tempDir.resolve("netscope.db"));

        NetScopeManagementException failure = assertThrows(NetScopeManagementException.class,
                manager::restart);

        assertEquals(startupError, failure.getCause());
        assertEquals(NetScopeRuntimeStatus.State.ERROR, manager.managementStatus().state());
        manager.close();
    }

    @Test
    void resetDoesNotDeleteDatabaseWhenOldRuntimeCloseFails() throws Exception {
        Path database = tempDir.resolve("netscope.db");
        Path wal = database.resolveSibling("netscope.db-wal");
        Path shm = database.resolveSibling("netscope.db-shm");
        Files.writeString(database, "old");
        Files.writeString(wal, "wal");
        Files.writeString(shm, "shm");
        AtomicInteger starts = new AtomicInteger();
        NetScopeRuntimeManager manager = new NetScopeRuntimeManager(
                fakeRuntime(new AtomicInteger(), Instant.now(), new IllegalStateException("close failed")),
                () -> { starts.incrementAndGet(); return fakeRuntime(new AtomicInteger(), Instant.now()); }, database);

        assertThrows(NetScopeManagementException.class, () -> manager.resetAllData("RESET"));
        assertEquals(0, starts.get());
        assertEquals("old", Files.readString(database));
        assertTrue(Files.exists(wal));
        assertTrue(Files.exists(shm));
        assertEquals(NetScopeRuntimeStatus.State.ERROR, manager.managementStatus().state());
        manager.close();
    }

    private static NetScopeRuntime fakeRuntime(AtomicInteger closed, Instant startedAt) {
        return fakeRuntime(closed, startedAt, null);
    }

    private static NetScopeRuntime fakeRuntime(AtomicInteger closed, Instant startedAt,
                                               RuntimeException closeFailure) {
        return (NetScopeRuntime) Proxy.newProxyInstance(
                NetScopeRuntime.class.getClassLoader(), new Class<?>[]{NetScopeRuntime.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "startedAt" -> startedAt;
                    case "trafficCollector" -> null;
                    case "close" -> {
                        closed.incrementAndGet();
                        if (closeFailure != null) throw closeFailure;
                        yield null;
                    }
                    case "toString" -> "fake-runtime";
                    default -> null;
                });
    }

}
