package com.netscope.discovery;

import com.netscope.monitoring.NetworkHealthConfiguration;
import com.netscope.monitoring.NetworkHealthHistoryRepository;
import com.netscope.monitoring.NetworkHealthReport;
import com.netscope.monitoring.NetworkHealthScheduler;
import com.netscope.monitoring.NetworkHealthService;
import com.netscope.monitoring.NetworkHealthSnapshot;
import com.netscope.monitoring.NetworkQualityAnalyzer;

import java.time.Duration;
import java.util.Objects;
import java.util.OptionalLong;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Owns the health probe and recurring assessment scheduler for the runtime lifetime. Initial
 * assessment and persistence happen once during creation; recurring scheduling starts only when
 * the caller explicitly starts it after the rest of the runtime is ready.
 */
final class NetworkHealthRuntime implements AutoCloseable {
    private static final Logger LOGGER = Logger.getLogger(NetworkHealthRuntime.class.getName());

    private final InetDnsHealthProbe dnsProbe;
    private final NetworkHealthScheduler scheduler;
    private final NetworkHealthReport initialReport;
    private final OptionalLong initialSnapshotId;
    private boolean closed;

    private NetworkHealthRuntime(
            InetDnsHealthProbe dnsProbe,
            NetworkHealthScheduler scheduler,
            NetworkHealthReport initialReport,
            Long initialSnapshotId) {
        this.dnsProbe = Objects.requireNonNull(dnsProbe, "dnsProbe");
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
        this.initialReport = Objects.requireNonNull(initialReport, "initialReport");
        this.initialSnapshotId = initialSnapshotId == null
                ? OptionalLong.empty() : OptionalLong.of(initialSnapshotId);
    }

    static NetworkHealthRuntime initialize(
            NetworkHealthConfiguration configuration,
            Duration interval,
            NetworkHealthHistoryRepository historyRepository) {
        Objects.requireNonNull(configuration, "configuration");
        InetDnsHealthProbe dnsProbe = new InetDnsHealthProbe(configuration);
        NetworkHealthService healthService;
        try {
            healthService = new NetworkHealthService(
                    new InetLocalNetworkHealthProbe(new SystemGatewayResolver(), configuration),
                    new InetInternetHealthProbe(configuration),
                    dnsProbe,
                    new NetworkQualityAnalyzer(configuration.qualityThresholds()));
        } catch (RuntimeException | Error exception) {
            dnsProbe.close();
            throw exception;
        }
        return initialize(dnsProbe, healthService, historyRepository, interval);
    }

    static NetworkHealthRuntime initialize(
            InetDnsHealthProbe dnsProbe,
            NetworkHealthService healthService,
            NetworkHealthHistoryRepository historyRepository,
            Duration interval) {
        Objects.requireNonNull(dnsProbe, "dnsProbe");
        boolean created = false;
        try {
            Objects.requireNonNull(healthService, "healthService");
            Objects.requireNonNull(historyRepository, "historyRepository");
            Objects.requireNonNull(interval, "interval");
            NetworkHealthReport initialReport =
                    healthService.checkHealthReport();
            Long persistedHealthId = persistInitial(historyRepository, initialReport);
            NetworkHealthScheduler scheduler = new NetworkHealthScheduler(
                    healthService::checkHealthReport, historyRepository, interval, initialReport);
            NetworkHealthRuntime runtime = new NetworkHealthRuntime(
                    dnsProbe, scheduler, initialReport, persistedHealthId);
            created = true;
            return runtime;
        } finally {
            if (!created) {
                dnsProbe.close();
            }
        }
    }

    private static Long persistInitial(
            NetworkHealthHistoryRepository historyRepository,
            NetworkHealthReport initialReport) {
        try {
            return historyRepository.save(initialReport.snapshot(), initialReport.assessment());
        } catch (RuntimeException exception) {
            LOGGER.log(Level.WARNING, "Network health snapshot persistence failed", exception);
            return null;
        }
    }

    void startMonitoring() {
        scheduler.start();
    }

    NetworkHealthReport initialReport() {
        return initialReport;
    }

    OptionalLong initialSnapshotId() {
        return initialSnapshotId;
    }

    /** Latest successful report, published through the scheduler's thread-safe reference. */
    NetworkHealthSnapshot latestSnapshot() {
        return scheduler.latestSnapshot();
    }

    /**
     * Stops recurring checks before closing the probe used by those checks. If an assessment is
     * still running after the scheduler shutdown timeout, probe closure is deferred until that
     * assessment has finished so the probe is never closed while in use.
     */
    @Override
    public synchronized void close() {
        if (closed) {
            return;
        }
        closed = true;
        scheduler.close();
        if (!scheduler.isTerminated()) {
            LOGGER.warning("Network health scheduler has not terminated; deferring DNS probe "
                    + "closure until the active assessment finishes");
        }
        scheduler.whenTerminated(dnsProbe::close);
    }
}
