package com.netscope.discovery;

import com.netscope.collector.TrafficCollectorRuntime;
import com.netscope.core.model.Device;
import com.netscope.core.model.DeviceRecord;
import com.netscope.core.model.GatewayInfo;
import com.netscope.core.model.HostProbeResult;
import com.netscope.core.model.LocalSubnet;
import com.netscope.core.model.NetworkInterfaceInfo;
import com.netscope.monitoring.DeviceMonitoringSnapshot;
import com.netscope.monitoring.DiagnosticHistoryRepository;
import com.netscope.monitoring.NetworkHealthHistoryRepository;
import com.netscope.monitoring.NetworkHealthReport;
import com.netscope.monitoring.StoredDiagnosticReport;
import com.netscope.storage.DatabaseInitializer;
import com.netscope.storage.DatabasePathResolver;
import com.netscope.traffic.TrafficAccountingConfiguration;
import com.netscope.traffic.TrafficAuditService;
import com.netscope.traffic.TrafficBindingService;
import com.netscope.traffic.TrafficCoverageAssessment;
import com.netscope.traffic.TrafficQueryService;
import com.netscope.traffic.TrafficReconciliationService;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Owns the replaceable runtime graph and serializes system-management operations. */
public final class NetScopeRuntimeManager implements NetScopeRuntime {
    private static final Logger LOGGER = Logger.getLogger(NetScopeRuntimeManager.class.getName());
    private static final String RESET_CONFIRMATION = "RESET";

    @FunctionalInterface
    interface RuntimeStarter {
        NetScopeRuntime start() throws Exception;
    }

    private final RuntimeStarter starter;
    private final Path databasePath;
    private final ReentrantLock operationLock = new ReentrantLock();
    private final AtomicReference<NetScopeRuntime> current = new AtomicReference<>();
    private final AtomicBoolean shutdownStarted = new AtomicBoolean();
    private volatile NetScopeRuntimeStatus status;

    public NetScopeRuntimeManager(NetScopeRuntime initialRuntime) {
        this(initialRuntime, () -> NetScopeRuntimeFactory.start(),
                DatabasePathResolver.resolve().toAbsolutePath().normalize());
    }

    NetScopeRuntimeManager(NetScopeRuntime initialRuntime, RuntimeStarter starter, Path databasePath) {
        this.current.set(Objects.requireNonNull(initialRuntime, "initialRuntime"));
        this.starter = Objects.requireNonNull(starter, "starter");
        this.databasePath = Objects.requireNonNull(databasePath, "databasePath")
                .toAbsolutePath().normalize();
        Instant startedAt = initialRuntime.startedAt();
        this.status = NetScopeRuntimeStatus.running(startedAt, initialRuntime.trafficCollector() != null);
    }

    @Override public NetScopeRuntimeStatus managementStatus() { return status; }

    @Override
    public NetScopeRuntimeStatus restart() {
        ensureNotShutdown();
        return replace(false, null);
    }

    @Override
    public NetScopeRuntimeStatus resetAllData(String confirmation) {
        ensureNotShutdown();
        if (!RESET_CONFIRMATION.equals(confirmation)) {
            throw new IllegalArgumentException("confirmation must be RESET");
        }
        return replace(true, confirmation);
    }

    private NetScopeRuntimeStatus replace(boolean reset, String ignoredConfirmation) {
        ensureNotShutdown();
        if (!operationLock.tryLock()) {
            throw new NetScopeManagementBusyException();
        }
        NetScopeRuntime previous = null;
        NetScopeRuntime replacement = null;
        try {
            ensureNotShutdown();
            status = new NetScopeRuntimeStatus(
                    reset ? NetScopeRuntimeStatus.State.RESETTING : NetScopeRuntimeStatus.State.RESTARTING,
                    current.get() == null ? null : current.get().startedAt(),
                    status.lastSuccessfulStartupAt(),
                    false,
                    reset ? "Persistent NetScope data is being reset." : "NetScope runtime is restarting.");
            previous = current.getAndSet(null);
            closeRuntime(previous);
            if (reset) {
                deleteDatabaseFiles();
                new DatabaseInitializer(databasePath).initialize();
            }
            replacement = starter.start();
            current.set(replacement);
            if (shutdownStarted.get()) {
                current.compareAndSet(replacement, null);
                throw new NetScopeManagementShutdownException();
            }
            status = NetScopeRuntimeStatus.running(replacement.startedAt(),
                    replacement.trafficCollector() != null);
            return status;
        } catch (Throwable throwable) {
            boolean replacementCleanupFailed = false;
            NetScopeRuntime allocated = current.getAndSet(null);
            if (allocated != null && allocated != previous) {
                replacementCleanupFailed |= closeReplacementAfterFailure(allocated, throwable);
            }
            if (replacement != null && replacement != allocated && replacement != previous) {
                replacementCleanupFailed |= closeReplacementAfterFailure(replacement, throwable);
            }
            if (throwable instanceof NetScopeRuntimeStartupException startup
                    && startup.partialRuntime() != null
                    && startup.partialRuntime() != allocated
                    && startup.partialRuntime() != previous
                    && startup.partialRuntime() != replacement) {
                replacementCleanupFailed |= closeReplacementAfterFailure(startup.partialRuntime(), throwable);
            }
            if (throwable instanceof NetScopeManagementShutdownException) {
                status = replacementCleanupFailed
                        ? errorStatus("NetScope runtime shutdown failed while cleaning up the replacement runtime.")
                        : stoppedStatus();
                throw (NetScopeManagementShutdownException) throwable;
            }
            LOGGER.log(Level.SEVERE, "NetScope runtime management operation failed", throwable);
            status = errorStatus(reset ? "NetScope data reset failed." : "NetScope runtime restart failed.");
            throw new NetScopeManagementException("NetScope runtime management operation failed", throwable);
        } finally {
            operationLock.unlock();
        }
    }

    private void ensureNotShutdown() {
        if (shutdownStarted.get()) {
            throw new NetScopeManagementShutdownException();
        }
    }

    private static boolean closeReplacementAfterFailure(NetScopeRuntime replacement, Throwable original) {
        try {
            replacement.close();
            return false;
        } catch (Throwable cleanupFailure) {
            original.addSuppressed(cleanupFailure);
            LOGGER.log(Level.WARNING, "Failed to close partially initialized replacement runtime",
                    cleanupFailure);
            return true;
        }
    }

    private NetScopeRuntimeStatus errorStatus(String detail) {
        return new NetScopeRuntimeStatus(NetScopeRuntimeStatus.State.ERROR, null,
                status.lastSuccessfulStartupAt(), false, detail);
    }

    private NetScopeRuntimeStatus stoppedStatus() {
        return new NetScopeRuntimeStatus(NetScopeRuntimeStatus.State.STOPPED, null,
                status.lastSuccessfulStartupAt(), false, "NetScope runtime is stopped.");
    }

    private void deleteDatabaseFiles() throws IOException {
        if (Files.exists(databasePath) && !Files.isRegularFile(databasePath)) {
            throw new IOException("Configured database path is not a regular file");
        }
        Files.deleteIfExists(databasePath);
        Files.deleteIfExists(sidecar("-wal"));
        Files.deleteIfExists(sidecar("-shm"));
    }

    private Path sidecar(String suffix) {
        Path fileName = databasePath.getFileName();
        if (fileName == null) throw new IllegalStateException("Configured database path has no filename");
        return databasePath.resolveSibling(fileName + suffix);
    }

    private static void closeRuntime(NetScopeRuntime runtime) throws Exception {
        if (runtime != null) runtime.close();
    }

    private NetScopeRuntime delegate() {
        NetScopeRuntime runtime = current.get();
        if (runtime == null) throw new NetScopeRuntimeUnavailableException();
        return runtime;
    }

    @Override public Instant startedAt() { return delegate().startedAt(); }
    @Override public List<NetworkInterfaceInfo> networkInterfaces() { return delegate().networkInterfaces(); }
    @Override public Optional<GatewayInfo> gateway() { return delegate().gateway(); }
    @Override public Optional<LocalSubnet> subnet() { return delegate().subnet(); }
    @Override public List<Device> arpDevices() { return delegate().arpDevices(); }
    @Override public List<HostProbeResult> responsiveHosts() { return delegate().responsiveHosts(); }
    @Override public List<DeviceRecord> devices() { return delegate().devices(); }
    @Override public List<DeviceMonitoringSnapshot> monitoringSnapshot() { return delegate().monitoringSnapshot(); }
    @Override public InProcessNetScopeEventHub eventHub() { return delegate().eventHub(); }
    @Override public Optional<NetworkHealthReport> initialHealthReport() { return delegate().initialHealthReport(); }
    @Override public OptionalLong initialHealthSnapshotId() { return delegate().initialHealthSnapshotId(); }
    @Override public NetworkHealthHistoryRepository healthHistoryRepository() { return delegate().healthHistoryRepository(); }
    @Override public DiagnosticHistoryRepository diagnosticHistoryRepository() { return delegate().diagnosticHistoryRepository(); }
    @Override public Optional<StoredDiagnosticReport> previousDiagnosticReport() { return delegate().previousDiagnosticReport(); }
    @Override public boolean sentinelEnabled() { return delegate().sentinelEnabled(); }
    @Override public long monitoringIntervalSeconds() { return delegate().monitoringIntervalSeconds(); }
    @Override public TrafficQueryService trafficQueryService() { return delegate().trafficQueryService(); }
    @Override public TrafficCoverageAssessment trafficCoverageAssessment() { return delegate().trafficCoverageAssessment(); }
    @Override public TrafficAuditService trafficAuditService() { return delegate().trafficAuditService(); }
    @Override public TrafficReconciliationService trafficReconciliationService() { return delegate().trafficReconciliationService(); }
    @Override public TrafficBindingService trafficBindingService() { return delegate().trafficBindingService(); }
    @Override public TrafficAccountingConfiguration trafficAccountingConfiguration() { return delegate().trafficAccountingConfiguration(); }
    @Override public TrafficCollectorRuntime trafficCollector() { return delegate().trafficCollector(); }
    @Override public void close() {
        if (!shutdownStarted.compareAndSet(false, true)) return;
        operationLock.lock();
        try {
            NetScopeRuntime runtime = current.getAndSet(null);
            boolean preserveError = status.state() == NetScopeRuntimeStatus.State.ERROR;
            closeRuntime(runtime);
            if (!preserveError) {
                status = stoppedStatus();
            }
        } catch (Throwable throwable) {
            status = errorStatus("NetScope runtime shutdown failed.");
            LOGGER.log(Level.WARNING, "NetScope runtime shutdown failed", throwable);
        } finally {
            operationLock.unlock();
        }
    }
}
