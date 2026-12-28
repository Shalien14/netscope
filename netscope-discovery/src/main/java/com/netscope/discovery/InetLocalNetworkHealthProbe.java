package com.netscope.discovery;

import com.netscope.core.discovery.GatewayResolver;
import com.netscope.core.model.GatewayInfo;
import com.netscope.monitoring.HealthProbeResult;
import com.netscope.monitoring.HealthStatus;
import com.netscope.monitoring.LatencyMeasurement;
import com.netscope.monitoring.LocalNetworkHealthProbe;
import com.netscope.monitoring.MeasurementStatistics;
import com.netscope.monitoring.NetworkHealthConfiguration;
import com.netscope.monitoring.PacketLossMeasurement;

import java.io.IOException;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Measures reachability and latency to the dynamically resolved default gateway. */
public final class InetLocalNetworkHealthProbe implements LocalNetworkHealthProbe {

    private static final Logger LOGGER =
            Logger.getLogger(InetLocalNetworkHealthProbe.class.getName());
    private static final int TTL = 64;

    private final GatewayResolver gatewayResolver;
    private final NetworkHealthConfiguration configuration;
    private final InterfaceLookup interfaceLookup;
    private final ReachabilityCheck reachabilityCheck;
    private final Clock clock;

    public InetLocalNetworkHealthProbe(
            GatewayResolver gatewayResolver,
            NetworkHealthConfiguration configuration) {
        this(gatewayResolver, configuration, NetworkInterface::getByName,
                (address, networkInterface, timeoutMillis) ->
                        address.isReachable(networkInterface, TTL, timeoutMillis),
                Clock.systemUTC());
    }

    InetLocalNetworkHealthProbe(
            GatewayResolver gatewayResolver,
            NetworkHealthConfiguration configuration,
            InterfaceLookup interfaceLookup,
            ReachabilityCheck reachabilityCheck,
            Clock clock) {
        this.gatewayResolver = Objects.requireNonNull(gatewayResolver, "gatewayResolver");
        this.configuration = Objects.requireNonNull(configuration, "configuration");
        this.interfaceLookup = Objects.requireNonNull(interfaceLookup, "interfaceLookup");
        this.reachabilityCheck = Objects.requireNonNull(reachabilityCheck, "reachabilityCheck");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Override
    public HealthProbeResult measure() {
        long startedAt = System.nanoTime();
        try {
            Optional<GatewayInfo> resolved = gatewayResolver.detectDefaultGateway();
            if (resolved.isEmpty()) {
                LOGGER.warning("Gateway health is UNKNOWN: no default gateway was found");
                return HealthProbeResult.unknown();
            }
            GatewayInfo gateway = resolved.orElseThrow();
            NetworkInterface networkInterface = interfaceLookup.find(gateway.interfaceName());
            if (networkInterface == null || !networkInterface.isUp()) {
                LOGGER.warning("Gateway health is UNKNOWN: interface unavailable: "
                        + gateway.interfaceName());
                return HealthProbeResult.unknown();
            }
            InetAddress address = NumericAddressParser.parse(gateway.ipAddress());
            if (address == null) {
                LOGGER.warning("Gateway health is UNKNOWN: invalid numeric gateway address");
                return HealthProbeResult.unknown();
            }

            List<Double> successfulLatencies = new ArrayList<>();
            int completedResponses = 0;
            for (int sample = 1; sample <= configuration.latencySamples(); sample++) {
                long probeStartedAt = System.nanoTime();
                try {
                    if (reachabilityCheck.isReachable(address, networkInterface,
                            Math.toIntExact(configuration.gatewayProbeTimeout().toMillis()))) {
                        completedResponses++;
                        successfulLatencies.add(elapsedMillis(probeStartedAt));
                    } else {
                        completedResponses++;
                        LOGGER.log(Level.FINE, "Gateway probe {0}/{1} timed out or did not respond",
                                new Object[]{sample, configuration.latencySamples()});
                    }
                } catch (IOException | SecurityException exception) {
                    LOGGER.log(Level.WARNING, "Gateway probe " + sample + " failed", exception);
                }
            }

            HealthStatus status = assessGateway(successfulLatencies.size(),
                    completedResponses, configuration.latencySamples());
            Optional<LatencyMeasurement> latency = latencyMeasurement(
                    gateway.ipAddress(), successfulLatencies);
            int successfulLossProbes = 0;
            int failedLossProbes = 0;
            for (int probe = 1; probe <= configuration.packetLossProbeCount(); probe++) {
                try {
                    if (reachabilityCheck.isReachable(address, networkInterface,
                            Math.toIntExact(configuration.packetLossProbeTimeout().toMillis()))) {
                        successfulLossProbes++;
                    } else {
                        failedLossProbes++;
                    }
                } catch (IOException | SecurityException exception) {
                    LOGGER.log(Level.WARNING,
                            "Gateway packet-loss probe " + probe + " was unavailable", exception);
                }
            }
            Optional<PacketLossMeasurement> packetLoss = MeasurementStatistics.packetLoss(
                    gateway.ipAddress(), successfulLossProbes, failedLossProbes, clock.instant());
            LOGGER.log(Level.INFO, "Gateway health: target={0}, status={1}, " +
                            "successfulSamples={2}/{3}, latency={4}, packetLoss={5}",
                    new Object[]{gateway.ipAddress(), status, successfulLatencies.size(),
                            configuration.latencySamples(), formatLatency(latency),
                            formatPacketLoss(packetLoss)});
            return new HealthProbeResult(status, latency, packetLoss);
        } catch (IOException | SecurityException exception) {
            LOGGER.log(Level.WARNING,
                    "Gateway health measurement unavailable; result is UNKNOWN", exception);
            return HealthProbeResult.unknown();
        } finally {
            LOGGER.log(Level.FINE, "Gateway health probe durationMs={0}",
                    (System.nanoTime() - startedAt) / 1_000_000);
        }
    }

    private HealthStatus assessGateway(int successes, int completedResponses, int sampleCount) {
        if (successes == sampleCount) {
            return HealthStatus.HEALTHY;
        }
        if (successes > 0) {
            return HealthStatus.DEGRADED;
        }
        return completedResponses == sampleCount
                ? HealthStatus.UNAVAILABLE : HealthStatus.UNKNOWN;
    }

    private Optional<LatencyMeasurement> latencyMeasurement(
            String target, List<Double> samples) {
        return MeasurementStatistics.latency(target, samples, clock.instant());
    }

    private double elapsedMillis(long startedAt) {
        return (System.nanoTime() - startedAt) / 1_000_000.0;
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
    interface InterfaceLookup {
        NetworkInterface find(String name) throws SocketException;
    }

    @FunctionalInterface
    interface ReachabilityCheck {
        boolean isReachable(InetAddress address, NetworkInterface networkInterface,
                            int timeoutMillis) throws IOException;
    }
}
