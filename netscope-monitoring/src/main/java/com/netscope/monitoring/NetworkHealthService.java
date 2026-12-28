package com.netscope.monitoring;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Collects one local gateway and one external connectivity measurement. */
public final class NetworkHealthService {

    private static final Logger LOGGER =
            Logger.getLogger(NetworkHealthService.class.getName());

    private final LocalNetworkHealthProbe gatewayProbe;
    private final InternetHealthProbe internetProbe;
    private final DnsHealthProbe dnsProbe;
    private final NetworkQualityAnalyzer qualityAnalyzer;
    private final Clock clock;

    public NetworkHealthService(
            LocalNetworkHealthProbe gatewayProbe,
            InternetHealthProbe internetProbe) {
        this(gatewayProbe, internetProbe,
                () -> DnsHealthMeasurement.unknown(Instant.now()),
                new NetworkQualityAnalyzer(NetworkQualityThresholds.defaults()),
                Clock.systemUTC());
    }

    public NetworkHealthService(
            LocalNetworkHealthProbe gatewayProbe,
            InternetHealthProbe internetProbe,
            DnsHealthProbe dnsProbe,
            NetworkQualityAnalyzer qualityAnalyzer) {
        this(gatewayProbe, internetProbe, dnsProbe, qualityAnalyzer, Clock.systemUTC());
    }

    NetworkHealthService(
            LocalNetworkHealthProbe gatewayProbe,
            InternetHealthProbe internetProbe,
            Clock clock) {
        this(gatewayProbe, internetProbe,
                () -> DnsHealthMeasurement.unknown(clock.instant()),
                new NetworkQualityAnalyzer(NetworkQualityThresholds.defaults()), clock);
    }

    NetworkHealthService(
            LocalNetworkHealthProbe gatewayProbe,
            InternetHealthProbe internetProbe,
            DnsHealthProbe dnsProbe,
            NetworkQualityAnalyzer qualityAnalyzer,
            Clock clock) {
        this.gatewayProbe = Objects.requireNonNull(gatewayProbe, "gatewayProbe");
        this.internetProbe = Objects.requireNonNull(internetProbe, "internetProbe");
        this.dnsProbe = Objects.requireNonNull(dnsProbe, "dnsProbe");
        this.qualityAnalyzer = Objects.requireNonNull(qualityAnalyzer, "qualityAnalyzer");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public NetworkHealthSnapshot checkHealth() {
        long startedAt = System.nanoTime();
        LOGGER.info("Network health check started");

        HealthProbeResult gatewayResult = measureIndependently("gateway", gatewayProbe::measure);
        HealthProbeResult internetResult = measureIndependently("internet", internetProbe::measure);
        Optional<DnsHealthMeasurement> dnsMeasurement = measureDnsIndependently();
        NetworkQualityAssessment qualityAssessment = qualityAnalyzer.analyze(
                gatewayResult.latency(), internetResult.latency(),
                gatewayResult.packetLoss(), internetResult.packetLoss());
        NetworkHealthSnapshot snapshot = new NetworkHealthSnapshot(
                gatewayResult.status(), internetResult.status(), dnsMeasurement,
                gatewayResult.latency(), internetResult.latency(),
                gatewayResult.packetLoss(), internetResult.packetLoss(),
                qualityAssessment, clock.instant());

        long durationMillis = (System.nanoTime() - startedAt) / 1_000_000;
        LOGGER.log(Level.INFO,
                "Network health check completed: gateway={0}, gatewayLatency={1}, " +
                        "gatewayLoss={2}, internet={3}, internetLatency={4}, internetLoss={5}, " +
                        "dns={6}, quality={7}, durationMs={8}",
                new Object[]{snapshot.gatewayStatus(), formatLatency(snapshot.gatewayLatency()),
                        formatPacketLoss(snapshot.gatewayPacketLoss()), snapshot.internetStatus(),
                        formatLatency(snapshot.internetLatency()),
                        formatPacketLoss(snapshot.internetPacketLoss()), snapshot.dnsStatus(),
                        snapshot.networkQuality().quality(), durationMillis});
        return snapshot;
    }

    /** Collects component measurements and returns their explainable combined assessment. */
    public NetworkHealthReport checkHealthReport() {
        NetworkHealthSnapshot snapshot = checkHealth();
        return new NetworkHealthReport(snapshot, new NetworkHealthAssessor().assess(snapshot));
    }

    private Optional<DnsHealthMeasurement> measureDnsIndependently() {
        try {
            return Optional.of(Objects.requireNonNull(dnsProbe.measure(), "DNS result"));
        } catch (Exception exception) {
            LOGGER.log(Level.WARNING,
                    "Network health DNS probe failed; gateway and internet results are retained",
                    exception);
            return Optional.empty();
        }
    }

    private HealthProbeResult measureIndependently(
            String probeName, ProbeCall probeCall) {
        try {
            return Objects.requireNonNull(probeCall.measure(), probeName + " result");
        } catch (Exception exception) {
            LOGGER.log(Level.WARNING,
                    "Network health " + probeName + " probe failed; continuing", exception);
            return HealthProbeResult.unknown();
        }
    }

    private String formatLatency(Optional<LatencyMeasurement> latency) {
        if (latency.isEmpty()) {
            return "unavailable";
        }
        LatencyMeasurement measurement = latency.orElseThrow();
        return String.format("target=%s,min=%.2fms,avg=%.2fms,max=%.2fms,samples=%d",
                measurement.target(), measurement.minimumMillis(),
                measurement.averageMillis(), measurement.maximumMillis(),
                measurement.sampleCount());
    }

    private String formatPacketLoss(Optional<PacketLossMeasurement> packetLoss) {
        return packetLoss.map(value -> String.format("%.2f%% (%d/%d failed)",
                value.lossPercentage(), value.failedProbes(), value.totalProbes()))
                .orElse("unavailable");
    }

    @FunctionalInterface
    private interface ProbeCall {
        HealthProbeResult measure() throws Exception;
    }
}
