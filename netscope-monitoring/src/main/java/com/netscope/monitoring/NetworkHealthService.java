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
    private final Clock clock;

    public NetworkHealthService(
            LocalNetworkHealthProbe gatewayProbe,
            InternetHealthProbe internetProbe) {
        this(gatewayProbe, internetProbe, Clock.systemUTC());
    }

    NetworkHealthService(
            LocalNetworkHealthProbe gatewayProbe,
            InternetHealthProbe internetProbe,
            Clock clock) {
        this.gatewayProbe = Objects.requireNonNull(gatewayProbe, "gatewayProbe");
        this.internetProbe = Objects.requireNonNull(internetProbe, "internetProbe");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public NetworkHealthSnapshot checkHealth() {
        long startedAt = System.nanoTime();
        LOGGER.info("Network health check started");

        HealthProbeResult gatewayResult = measureIndependently("gateway", gatewayProbe::measure);
        HealthProbeResult internetResult = measureIndependently("internet", internetProbe::measure);
        NetworkHealthSnapshot snapshot = new NetworkHealthSnapshot(
                gatewayResult.status(), internetResult.status(),
                gatewayResult.latency(), internetResult.latency(), clock.instant());

        long durationMillis = (System.nanoTime() - startedAt) / 1_000_000;
        LOGGER.log(Level.INFO,
                "Network health check completed: gateway={0}, gatewayLatency={1}, " +
                        "internet={2}, internetLatency={3}, durationMs={4}",
                new Object[]{snapshot.gatewayStatus(), formatLatency(snapshot.gatewayLatency()),
                        snapshot.internetStatus(), formatLatency(snapshot.internetLatency()),
                        durationMillis});
        return snapshot;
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

    @FunctionalInterface
    private interface ProbeCall {
        HealthProbeResult measure() throws Exception;
    }
}
