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
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Measures external reachability against a bounded set of configured numeric IP targets. */
public final class InetInternetHealthProbe implements InternetHealthProbe {

    private static final Logger LOGGER =
            Logger.getLogger(InetInternetHealthProbe.class.getName());

    private final NetworkHealthConfiguration configuration;
    private final AddressResolver addressResolver;
    private final ReachabilityCheck reachabilityCheck;
    private final Clock clock;

    public InetInternetHealthProbe(NetworkHealthConfiguration configuration) {
        this(configuration, NumericAddressParser::parse,
                (address, timeoutMillis) -> address.isReachable(timeoutMillis),
                Clock.systemUTC());
    }

    InetInternetHealthProbe(
            NetworkHealthConfiguration configuration,
            AddressResolver addressResolver,
            ReachabilityCheck reachabilityCheck,
            Clock clock) {
        this.configuration = Objects.requireNonNull(configuration, "configuration");
        this.addressResolver = Objects.requireNonNull(addressResolver, "addressResolver");
        this.reachabilityCheck = Objects.requireNonNull(reachabilityCheck, "reachabilityCheck");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Override
    public HealthProbeResult measure() {
        List<Double> successfulLatencies = new ArrayList<>();
        int configuredTargets = configuration.externalTargets().size();
        int targetsWithResponse = 0;
        int targetsWithSuccess = 0;
        int validTargets = 0;
        int targetsWhoseSamplesAllThrew = 0;
        int sampleCount = configuration.latencySamples();
        int successfulLossProbes = 0;
        int failedLossProbes = 0;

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
            validTargets++;
            int targetSuccesses = 0;
            int targetResponses = 0;
            int targetExceptions = 0;
            for (int sample = 1; sample <= sampleCount; sample++) {
                long probeStartedAt = System.nanoTime();
                try {
                    boolean reachable = reachabilityCheck.isReachable(address,
                            Math.toIntExact(configuration.internetProbeTimeout().toMillis()));
                    targetResponses++;
                    if (reachable) {
                        targetSuccesses++;
                        successfulLatencies.add((System.nanoTime() - probeStartedAt)
                                / 1_000_000.0);
                    }
                } catch (IOException | SecurityException exception) {
                    targetExceptions++;
                    LOGGER.log(Level.WARNING,
                            "Internet health probe failed for target " + target, exception);
                }
            }
            if (targetResponses > 0) {
                targetsWithResponse++;
            }
            if (targetSuccesses > 0) {
                targetsWithSuccess++;
            }
            if (targetResponses == 0 && targetExceptions > 0) {
                targetsWhoseSamplesAllThrew++;
            }
            if (targetSuccesses == 0) {
                LOGGER.log(Level.INFO,
                        "Internet health target {0} had no successful responses ({1} samples)",
                        new Object[]{target, sampleCount});
            }

            int targetLossSuccesses = 0;
            int targetLossFailures = 0;
            for (int probe = 1; probe <= configuration.packetLossProbeCount(); probe++) {
                try {
                    if (reachabilityCheck.isReachable(address,
                            Math.toIntExact(configuration.packetLossProbeTimeout().toMillis()))) {
                        targetLossSuccesses++;
                    } else {
                        targetLossFailures++;
                    }
                } catch (IOException | SecurityException exception) {
                    LOGGER.log(Level.WARNING,
                            "Internet packet-loss probe failed for target " + target, exception);
                }
            }
            successfulLossProbes += targetLossSuccesses;
            failedLossProbes += targetLossFailures;
            LOGGER.log(Level.INFO,
                    "Internet packet loss target {0}: {1}/{2} failed probes",
                    new Object[]{target, targetLossFailures,
                            targetLossSuccesses + targetLossFailures});
        }

        HealthStatus status = assess(configuredTargets, validTargets,
                targetsWithResponse, targetsWithSuccess, targetsWhoseSamplesAllThrew,
                sampleCount, successfulLatencies.size());
        Optional<LatencyMeasurement> latency = MeasurementStatistics.latency(
                String.join(", ", configuration.externalTargets()),
                successfulLatencies, clock.instant());
        Optional<PacketLossMeasurement> packetLoss = MeasurementStatistics.packetLoss(
                String.join(", ", configuration.externalTargets()),
                successfulLossProbes, failedLossProbes, clock.instant());
        LOGGER.log(Level.INFO,
                "Internet health: status={0}, respondingTargets={1}/{2}, " +
                        "successfulSamples={3}/{4}, latency={5}, packetLoss={6}",
                new Object[]{status, targetsWithSuccess, configuredTargets,
                        successfulLatencies.size(), validTargets * sampleCount,
                        formatLatency(latency), formatPacketLoss(packetLoss)});
        return new HealthProbeResult(status, latency, packetLoss);
    }

    private HealthStatus assess(
            int configuredTargets,
            int validTargets,
            int targetsWithResponse,
            int targetsWithSuccess,
            int targetsWhoseSamplesAllThrew,
            int samplesPerTarget,
            int successfulSamples) {
        if (validTargets == 0) {
            return HealthStatus.UNKNOWN;
        }
        if (targetsWithSuccess == configuredTargets && validTargets == configuredTargets
                && successfulSamples == validTargets * samplesPerTarget) {
            return HealthStatus.HEALTHY;
        }
        if (successfulSamples > 0) {
            return HealthStatus.DEGRADED;
        }
        if (targetsWithResponse == validTargets && validTargets == configuredTargets
                && targetsWhoseSamplesAllThrew == 0) {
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

    @FunctionalInterface
    interface AddressResolver {
        InetAddress resolve(String target);
    }

    @FunctionalInterface
    interface ReachabilityCheck {
        boolean isReachable(InetAddress address, int timeoutMillis) throws IOException;
    }
}
