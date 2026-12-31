package com.netscope.discovery;

import com.netscope.monitoring.HealthProbeResult;
import com.netscope.monitoring.HealthStatus;
import com.netscope.monitoring.InternetHealthProbe;
import com.netscope.monitoring.LatencyMeasurement;
import com.netscope.monitoring.MeasurementStatistics;
import com.netscope.monitoring.NetworkHealthConfiguration;
import com.netscope.monitoring.PacketLossMeasurement;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Primary external connectivity probe using TCP connection attempts to configured numeric targets
 * on HTTPS port 443. Measured latency is TCP connect latency (time to establish the TCP
 * connection), not ICMP round-trip time. Separate reachability checks are retained only as an
 * optional packet-loss diagnostic and never decide primary connectivity status.
 */
public final class InetInternetHealthProbe implements InternetHealthProbe {

    static final int HTTPS_PORT = 443;
    private static final Logger LOGGER =
            Logger.getLogger(InetInternetHealthProbe.class.getName());

    private final NetworkHealthConfiguration configuration;
    private final AddressResolver addressResolver;
    private final TcpConnector tcpConnector;
    private final ReachabilityCheck reachabilityCheck;
    private final Clock clock;

    public InetInternetHealthProbe(NetworkHealthConfiguration configuration) {
        this(configuration, NumericAddressParser::parse, (SocketFactory) Socket::new,
                (address, timeoutMillis) -> address.isReachable(timeoutMillis),
                Clock.systemUTC());
    }

    InetInternetHealthProbe(
            NetworkHealthConfiguration configuration,
            AddressResolver addressResolver,
            SocketFactory socketFactory,
            ReachabilityCheck reachabilityCheck,
            Clock clock) {
        this(configuration, addressResolver,
                socketConnector(Objects.requireNonNull(socketFactory, "socketFactory")),
                reachabilityCheck, clock);
    }

    InetInternetHealthProbe(
            NetworkHealthConfiguration configuration,
            AddressResolver addressResolver,
            TcpConnector tcpConnector,
            ReachabilityCheck reachabilityCheck,
            Clock clock) {
        this.configuration = Objects.requireNonNull(configuration, "configuration");
        this.addressResolver = Objects.requireNonNull(addressResolver, "addressResolver");
        this.tcpConnector = Objects.requireNonNull(tcpConnector, "tcpConnector");
        this.reachabilityCheck = Objects.requireNonNull(reachabilityCheck, "reachabilityCheck");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    private static TcpConnector socketConnector(SocketFactory socketFactory) {
        return (address, port, timeoutMillis) -> {
            Socket socket = socketFactory.create();
            try {
                long startedAt = System.nanoTime();
                socket.connect(new InetSocketAddress(address, port), timeoutMillis);
                return System.nanoTime() - startedAt;
            } finally {
                closeSocket(socket);
            }
        };
    }

    private static void closeSocket(Socket socket) {
        if (socket == null) {
            return;
        }
        try {
            socket.close();
        } catch (IOException exception) {
            LOGGER.log(Level.FINE, "Failed to close internet TCP probe socket", exception);
        }
    }

    @Override
    public HealthProbeResult measure() {
        List<Double> successfulLatencies = new ArrayList<>();
        List<ResolvedTarget> validTargets = new ArrayList<>();
        int configuredTargets = configuration.externalTargets().size();
        int sampleCount = configuration.latencySamples();
        int timeoutMillis = Math.toIntExact(
                configuration.internetProbeTimeout().toMillis());
        int targetsWithSuccess = 0;
        int successfulSamples = 0;

        for (String target : configuration.externalTargets()) {
            InetAddress address;
            try {
                address = addressResolver.resolve(target);
            } catch (RuntimeException exception) {
                LOGGER.log(Level.WARNING,
                        "Unable to prepare internet health target " + target, exception);
                continue;
            }
            if (address == null) {
                LOGGER.warning("Internet health target is not a valid numeric address: " + target);
                continue;
            }
            validTargets.add(new ResolvedTarget(target, address));
            int targetSuccesses = 0;
            for (int sample = 1; sample <= sampleCount; sample++) {
                long elapsedNanos;
                try {
                    elapsedNanos = Math.max(0L,
                            tcpConnector.connect(address, HTTPS_PORT, timeoutMillis));
                } catch (SocketTimeoutException exception) {
                    LOGGER.log(Level.WARNING,
                            "Internet TCP connect probe " + sample + "/" + sampleCount
                                    + " to " + target + ":" + HTTPS_PORT + " timed out after "
                                    + timeoutMillis + " ms",
                            exception);
                    continue;
                } catch (IOException | SecurityException exception) {
                    LOGGER.log(Level.WARNING,
                            "Internet TCP connect probe " + sample + "/" + sampleCount
                                    + " to " + target + ":" + HTTPS_PORT + " failed",
                            exception);
                    continue;
                }
                targetSuccesses++;
                successfulSamples++;
                successfulLatencies.add(elapsedNanos / 1_000_000.0);
            }
            if (targetSuccesses > 0) {
                targetsWithSuccess++;
            } else {
                LOGGER.log(Level.INFO,
                        "Internet health target {0}:{1} had no successful TCP connections "
                                + "({2} samples)",
                        new Object[]{target, HTTPS_PORT, sampleCount});
            }
        }

        HealthStatus status = assess(configuredTargets, validTargets.size(),
                targetsWithSuccess, successfulSamples, sampleCount);
        Optional<LatencyMeasurement> latency = MeasurementStatistics.latency(
                String.join(", ", configuration.externalTargets()),
                successfulLatencies, clock.instant());
        Optional<PacketLossMeasurement> packetLoss = measureReachabilityDiagnostic(validTargets);
        LOGGER.log(Level.INFO,
                "Internet health (TCP connect port {0}): status={1}, "
                        + "targetsWithSuccessfulTcp={2}/{3}, successfulSamples={4}/{5}, "
                        + "tcpConnectLatency={6}, reachabilityPacketLossDiagnostic={7}",
                new Object[]{HTTPS_PORT, status, targetsWithSuccess, configuredTargets,
                        successfulSamples, validTargets.size() * sampleCount,
                        formatLatency(latency), formatPacketLoss(packetLoss)});
        return new HealthProbeResult(status, latency, packetLoss);
    }

    /**
     * Runs optional Java reachability checks only as packet-loss diagnostics. A target whose
     * reachability checks never succeed cannot establish meaningful packet-loss evidence (for
     * example when ICMP is filtered), so its failed checks are not reported as measured loss.
     */
    private Optional<PacketLossMeasurement> measureReachabilityDiagnostic(
            List<ResolvedTarget> validTargets) {
        int successfulLossProbes = 0;
        int failedLossProbes = 0;
        int timeoutMillis = Math.toIntExact(
                configuration.packetLossProbeTimeout().toMillis());
        for (ResolvedTarget target : validTargets) {
            int targetSuccesses = 0;
            int targetFailures = 0;
            int targetExceptions = 0;
            for (int probe = 1; probe <= configuration.packetLossProbeCount(); probe++) {
                try {
                    if (reachabilityCheck.isReachable(target.address(), timeoutMillis)) {
                        targetSuccesses++;
                    } else {
                        targetFailures++;
                    }
                } catch (IOException | RuntimeException exception) {
                    targetExceptions++;
                    LOGGER.log(Level.WARNING,
                            "Internet reachability diagnostic failed for target "
                                    + target.target(),
                            exception);
                }
            }
            if (targetSuccesses == 0) {
                if (targetFailures > 0 || targetExceptions > 0) {
                    LOGGER.log(Level.INFO,
                            "Internet ICMP/reachability packet-loss diagnostic unavailable for "
                                    + "target {0}; no reachability response was observed in {1} "
                                    + "probes",
                            new Object[]{target.target(),
                                    targetFailures + targetExceptions});
                }
                continue;
            }
            successfulLossProbes += targetSuccesses;
            failedLossProbes += targetFailures;
            LOGGER.log(Level.INFO,
                    "Internet reachability diagnostic target {0}: {1}/{2} failed probes",
                    new Object[]{target.target(), targetFailures,
                            targetSuccesses + targetFailures});
        }
        return MeasurementStatistics.packetLoss(
                String.join(", ", configuration.externalTargets()),
                successfulLossProbes, failedLossProbes, clock.instant());
    }

    private HealthStatus assess(
            int configuredTargets,
            int validTargets,
            int targetsWithSuccess,
            int successfulSamples,
            int samplesPerTarget) {
        if (validTargets == 0) {
            return HealthStatus.UNKNOWN;
        }
        if (validTargets == configuredTargets
                && targetsWithSuccess == validTargets
                && successfulSamples == validTargets * samplesPerTarget) {
            return HealthStatus.HEALTHY;
        }
        if (successfulSamples > 0) {
            return HealthStatus.DEGRADED;
        }
        if (validTargets == configuredTargets) {
            return HealthStatus.UNAVAILABLE;
        }
        return HealthStatus.UNKNOWN;
    }

    private String formatLatency(Optional<LatencyMeasurement> latency) {
        return latency.map(value -> String.format("min=%.2fms,avg=%.2fms,max=%.2fms",
                value.minimumMillis(), value.averageMillis(), value.maximumMillis()))
                .orElse("unavailable");
    }

    private String formatPacketLoss(Optional<PacketLossMeasurement> packetLoss) {
        return packetLoss.map(value -> String.format("%.2f%% (%d/%d failed)",
                value.lossPercentage(), value.failedProbes(), value.totalProbes()))
                .orElse("unavailable");
    }

    private record ResolvedTarget(String target, InetAddress address) {}

    @FunctionalInterface
    interface AddressResolver {
        InetAddress resolve(String target);
    }

    @FunctionalInterface
    interface ReachabilityCheck {
        boolean isReachable(InetAddress address, int timeoutMillis) throws IOException;
    }

    @FunctionalInterface
    interface SocketFactory {
        Socket create() throws IOException;
    }

    /**
     * Opens a TCP connection and returns its connect duration in nanoseconds. Implementations must
     * throw {@link IOException} (including {@link SocketTimeoutException}) when connection
     * establishment fails.
     */
    @FunctionalInterface
    interface TcpConnector {
        long connect(InetAddress address, int port, int timeoutMillis) throws IOException;
    }
}
