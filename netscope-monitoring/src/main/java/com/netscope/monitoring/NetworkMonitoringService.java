package com.netscope.monitoring;

import com.netscope.core.discovery.DeviceRegistry;
import com.netscope.core.model.DeviceRecord;

import java.util.List;
import java.time.Clock;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Coordinates repeated probes of devices already known to the core registry. */
public final class NetworkMonitoringService implements AutoCloseable {

    private static final Logger LOGGER =
            Logger.getLogger(NetworkMonitoringService.class.getName());

    private final DeviceRegistry deviceRegistry;
    private final DeviceProbe deviceProbe;
    private final DeviceStatusEvaluator statusEvaluator;
    private final MonitoringScheduler scheduler;
    private final NetScopeEventPublisher eventPublisher;
    private final AtomicLong cycleCounter = new AtomicLong();
    private final AtomicBoolean firstCycleCallbackInvoked = new AtomicBoolean();
    private volatile Runnable firstCycleCallback;
    private volatile Consumer<MonitoringCycleOutcome> cycleObserver = ignored -> { };

    public NetworkMonitoringService(
            DeviceRegistry deviceRegistry,
            DeviceProbe deviceProbe,
            MonitoringConfiguration configuration) {
        this(deviceRegistry, deviceProbe, configuration, Clock.systemUTC(), ignored -> { });
    }

    public NetworkMonitoringService(
            DeviceRegistry deviceRegistry,
            DeviceProbe deviceProbe,
            MonitoringConfiguration configuration,
            NetScopeEventPublisher eventPublisher) {
        this(deviceRegistry, deviceProbe, configuration, Clock.systemUTC(), eventPublisher);
    }

    NetworkMonitoringService(
            DeviceRegistry deviceRegistry,
            DeviceProbe deviceProbe,
            MonitoringConfiguration configuration,
            Clock clock) {
        this(deviceRegistry, deviceProbe, configuration, clock, ignored -> { });
    }

    NetworkMonitoringService(
            DeviceRegistry deviceRegistry,
            DeviceProbe deviceProbe,
            MonitoringConfiguration configuration,
            Clock clock,
            NetScopeEventPublisher eventPublisher) {
        this.deviceRegistry = Objects.requireNonNull(deviceRegistry, "deviceRegistry");
        this.deviceProbe = Objects.requireNonNull(deviceProbe, "deviceProbe");
        Objects.requireNonNull(configuration, "configuration");
        this.statusEvaluator = new DeviceStatusEvaluator(
                configuration.consecutiveFailureThreshold(), clock);
        this.scheduler = new MonitoringScheduler(
                this::runMonitoringCycle, configuration.interval());
        this.eventPublisher = Objects.requireNonNull(eventPublisher, "eventPublisher");
    }

    public void start() {
        scheduler.start();
    }

    /** Starts monitoring and invokes the callback once after the first completed cycle. */
    public void start(Runnable afterFirstCycle) {
        this.firstCycleCallback = Objects.requireNonNull(afterFirstCycle, "afterFirstCycle");
        scheduler.start();
    }

    /**
     * Starts monitoring and notifies the observer after every completed cycle, on the existing
     * monitoring thread. Observer failures are isolated from monitoring.
     */
    public void start(Consumer<MonitoringCycleOutcome> cycleObserver) {
        this.cycleObserver = Objects.requireNonNull(cycleObserver, "cycleObserver");
        scheduler.start();
    }

    /** Runs one cycle synchronously, useful for controlled startup and testing. */
    public synchronized void runMonitoringCycle() {
        long cycleNumber = cycleCounter.incrementAndGet();
        long startedAt = System.nanoTime();
        int devicesChecked = 0;
        int successfulProbes = 0;
        int failedProbes = 0;
        int statusTransitions = 0;
        String cycleError = null;

        LOGGER.log(Level.INFO, "Monitoring cycle #{0} started", cycleNumber);
        try {
            List<DeviceRecord> devices = deviceRegistry.getAllDevices();
            for (DeviceRecord device : devices) {
                devicesChecked++;
                DeviceStatusUpdate update;
                try {
                    if (deviceProbe.isReachable(device)) {
                        successfulProbes++;
                        update = statusEvaluator.recordSuccess(device.id());
                    } else {
                        failedProbes++;
                        update = statusEvaluator.recordFailure(device.id());
                    }
                } catch (Exception exception) {
                    failedProbes++;
                    update = statusEvaluator.recordFailure(device.id());
                    LOGGER.log(Level.WARNING,
                            "Monitoring cycle #" + cycleNumber + ": probe failed for device "
                                    + device.id() + "; continuing with other devices",
                            exception);
                }

                if (update.changed()) {
                    statusTransitions++;
                    LOGGER.log(Level.INFO,
                            "Monitoring cycle #{0}: device {1} status {2} -> {3}",
                            new Object[]{cycleNumber, device.id(), update.previousStatus(),
                                    update.currentStatus()});
                    publishStatusChanged(update);
                }
            }
        } catch (RuntimeException exception) {
            cycleError = exception.getClass().getSimpleName();
            LOGGER.log(Level.SEVERE,
                    "Monitoring cycle #" + cycleNumber + " failed while loading devices",
                    exception);
        } finally {
            long durationMillis = (System.nanoTime() - startedAt) / 1_000_000;
            LOGGER.log(Level.INFO,
                    "Monitoring cycle #{0} completed: devicesChecked={1}, successfulProbes={2}, " +
                            "failedProbes={3}, durationMs={4}, cycleError={5}",
                    new Object[]{cycleNumber, devicesChecked, successfulProbes, failedProbes,
                            durationMillis, cycleError == null ? "none" : cycleError});
        }
        Runnable callback = firstCycleCallback;
        if (callback != null && firstCycleCallbackInvoked.compareAndSet(false, true)) {
            try {
                callback.run();
            } catch (RuntimeException exception) {
                LOGGER.log(Level.SEVERE,
                        "Post-first-cycle callback failed; scheduled monitoring will continue",
                        exception);
            }
        }
        Consumer<MonitoringCycleOutcome> observer = cycleObserver;
        if (observer != null) {
            try {
                observer.accept(new MonitoringCycleOutcome(
                        cycleNumber, devicesChecked, statusTransitions));
            } catch (RuntimeException exception) {
                LOGGER.log(Level.SEVERE,
                        "Monitoring cycle observer failed; scheduled monitoring will continue",
                        exception);
            }
        }
    }

    public DeviceMonitoringStatus getStatus(UUID deviceId) {
        return statusEvaluator.getStatus(deviceId);
    }

    /**
     * Captures registry identity and current status evaluations under the same service lock used
     * by monitoring cycles. Returned records and collections are immutable snapshots.
     */
    public synchronized List<DeviceMonitoringSnapshot> getMonitoringSnapshot() {
        List<DeviceRecord> devices = deviceRegistry.getAllDevices();
        var evaluations = statusEvaluator.getEvaluationSnapshot();
        List<DeviceMonitoringSnapshot> snapshot = new java.util.ArrayList<>(devices.size());
        for (DeviceRecord device : devices) {
            DeviceStatusEvaluation evaluation = evaluations.get(device.id());
            DeviceMonitoringStatus status = evaluation == null
                    ? new DeviceMonitoringStatus(DeviceStatus.UNKNOWN, 0)
                    : evaluation.status();
            snapshot.add(new DeviceMonitoringSnapshot(
                    device.id(), java.util.Optional.ofNullable(device.hostname()),
                    device.ipAddresses(), status,
                    java.util.Optional.ofNullable(evaluation == null ? null : evaluation.lastEvaluatedAt()),
                    java.util.Optional.ofNullable(evaluation == null ? null : evaluation.statusChangedAt())));
        }
        return List.copyOf(snapshot);
    }

    private void publishStatusChanged(DeviceStatusUpdate update) {
        try {
            eventPublisher.publish(new DeviceStatusChangedEvent(
                    UUID.randomUUID(), update.statusChangedAt(), update.deviceId(),
                    update.previousStatus(), update.currentStatus(),
                    update.consecutiveFailures(), update.evaluatedAt()));
        } catch (RuntimeException exception) {
            LOGGER.log(Level.WARNING,
                    "Device status change event could not be published for device "
                            + update.deviceId(),
                    exception);
        }
    }

    @Override
    public void close() {
        scheduler.shutdown();
    }
}
