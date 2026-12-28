package com.netscope.discovery;

import com.netscope.monitoring.DnsHealthMeasurement;
import com.netscope.monitoring.DnsHealthProbe;
import com.netscope.monitoring.HealthStatus;
import com.netscope.monitoring.LatencyMeasurement;
import com.netscope.monitoring.MeasurementStatistics;
import com.netscope.monitoring.NetworkHealthConfiguration;

import java.net.InetAddress;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.logging.Level;
import java.util.logging.Logger;

/** DNS health probe with bounded resolver workers and per-query wait limits. */
public final class InetDnsHealthProbe implements DnsHealthProbe, AutoCloseable {

    private static final Logger LOGGER = Logger.getLogger(InetDnsHealthProbe.class.getName());
    private static final int WORKER_COUNT = 2;
    private static final int QUEUE_CAPACITY = 8;

    private final NetworkHealthConfiguration configuration;
    private final DnsResolver resolver;
    private final Clock clock;
    private final ThreadPoolExecutor resolverExecutor;

    public InetDnsHealthProbe(NetworkHealthConfiguration configuration) {
        this(configuration, InetAddress::getAllByName, Clock.systemUTC());
    }

    InetDnsHealthProbe(
            NetworkHealthConfiguration configuration,
            DnsResolver resolver,
            Clock clock) {
        this.configuration = Objects.requireNonNull(configuration, "configuration");
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.resolverExecutor = new ThreadPoolExecutor(
                WORKER_COUNT, WORKER_COUNT, 0L, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(QUEUE_CAPACITY), task -> {
                    Thread thread = new Thread(task, "netscope-dns-health");
                    thread.setDaemon(true);
                    return thread;
                }, new ThreadPoolExecutor.AbortPolicy());
    }

    @Override
    public DnsHealthMeasurement measure() {
        long startedAt = System.nanoTime();
        int totalQueries = 0;
        int successfulQueries = 0;
        int failedQueries = 0;
        List<Double> successfulLatencies = new ArrayList<>();
        Set<String> failedHostnames = new LinkedHashSet<>();
        Set<String> hostnamesWithSuccessfulResolution = new LinkedHashSet<>();
        int expectedQueries = configuration.dnsTestHostnames().size()
                * configuration.dnsQueriesPerHostname();
        boolean interrupted = false;

        outer:
        for (String hostname : configuration.dnsTestHostnames()) {
            int hostSuccesses = 0;
            int hostFailures = 0;
            for (int query = 0; query < configuration.dnsQueriesPerHostname(); query++) {
                long queryStartedAt = System.nanoTime();
                Future<InetAddress[]> future;
                try {
                    future = resolverExecutor.submit(() -> resolver.resolve(hostname));
                } catch (RejectedExecutionException exception) {
                    LOGGER.log(Level.WARNING,
                            "DNS query was not queued for {0}; bounded resolver is busy", hostname);
                    break;
                }
                totalQueries++;
                try {
                    InetAddress[] answers = future.get(
                            configuration.dnsTimeout().toNanos(), TimeUnit.NANOSECONDS);
                    if (answers == null || answers.length == 0) {
                        failedQueries++;
                        hostFailures++;
                        failedHostnames.add(hostname);
                    } else {
                        successfulQueries++;
                        hostSuccesses++;
                        hostnamesWithSuccessfulResolution.add(hostname);
                        successfulLatencies.add((System.nanoTime() - queryStartedAt)
                                / 1_000_000.0);
                    }
                } catch (TimeoutException exception) {
                    failedQueries++;
                    hostFailures++;
                    failedHostnames.add(hostname);
                    future.cancel(true);
                    LOGGER.log(Level.WARNING,
                            "DNS query timed out for " + hostname, exception);
                } catch (ExecutionException exception) {
                    failedQueries++;
                    hostFailures++;
                    failedHostnames.add(hostname);
                    LOGGER.log(Level.FINE,
                            "DNS resolution failed for " + hostname, exception.getCause());
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    future.cancel(true);
                    totalQueries--;
                    interrupted = true;
                    LOGGER.log(Level.WARNING, "DNS health check interrupted", exception);
                    break outer;
                }
            }
            LOGGER.log(Level.INFO, "DNS hostname {0}: successfulQueries={1}, failedQueries={2}",
                    new Object[]{hostname, hostSuccesses, hostFailures});
        }

        HealthStatus status = assess(expectedQueries, totalQueries, successfulQueries,
                failedQueries, failedHostnames.size(), hostnamesWithSuccessfulResolution.size(),
                configuration.dnsTestHostnames().size(), interrupted);
        Optional<LatencyMeasurement> latency = MeasurementStatistics.latency(
                "DNS resolution", successfulLatencies, clock.instant());
        DnsHealthMeasurement measurement = new DnsHealthMeasurement(status, totalQueries,
                successfulQueries, failedQueries, List.copyOf(failedHostnames), latency,
                clock.instant());
        LOGGER.log(Level.INFO,
                "DNS health: status={0}, successfulQueries={1}/{2}, failedQueries={3}, " +
                        "resolutionLatency={4}, durationMs={5}",
                new Object[]{status, successfulQueries, totalQueries, failedQueries,
                        formatLatency(latency), (System.nanoTime() - startedAt) / 1_000_000});
        return measurement;
    }

    private HealthStatus assess(
            int expectedQueries,
            int totalQueries,
            int successfulQueries,
            int failedQueries,
            int failedHostnameCount,
            int successfulHostnameCount,
            int configuredHostnameCount,
            boolean interrupted) {
        if (totalQueries == 0 || interrupted) {
            return HealthStatus.UNKNOWN;
        }
        if (successfulQueries == expectedQueries && failedQueries == 0) {
            return HealthStatus.HEALTHY;
        }
        if (successfulQueries > 0) {
            return HealthStatus.DEGRADED;
        }
        if (totalQueries == expectedQueries
                && failedHostnameCount == configuredHostnameCount
                && successfulHostnameCount == 0) {
            return HealthStatus.UNAVAILABLE;
        }
        return HealthStatus.UNKNOWN;
    }

    private String formatLatency(Optional<LatencyMeasurement> latency) {
        return latency.map(value -> String.format("min=%.2fms,avg=%.2fms,max=%.2fms,samples=%d",
                value.minimumMillis(), value.averageMillis(), value.maximumMillis(),
                value.sampleCount())).orElse("unavailable");
    }

    @Override
    public void close() {
        resolverExecutor.shutdownNow();
    }

    @FunctionalInterface
    interface DnsResolver {
        InetAddress[] resolve(String hostname) throws Exception;
    }
}
