package com.netscope.monitoring;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NetworkHealthServiceTest {

    private static final Instant SNAPSHOT_TIME = Instant.parse("2026-01-01T12:00:00Z");

    @Test
    void successfulProbesProduceOneConsistentSnapshot() {
        AtomicBoolean internetWasCalled = new AtomicBoolean();
        LatencyMeasurement gatewayLatency = latency("gateway", 2.0);
        LatencyMeasurement internetLatency = latency("external", 5.0);
        DnsHealthMeasurement dnsMeasurement = new DnsHealthMeasurement(
                HealthStatus.HEALTHY, 2, 2, 0, List.of(),
                Optional.of(new LatencyMeasurement("DNS", 3.0, 3.0, 3.0,
                        2, SNAPSHOT_TIME)), SNAPSHOT_TIME);
        NetworkHealthService service = new NetworkHealthService(
                () -> new HealthProbeResult(HealthStatus.HEALTHY,
                        Optional.of(gatewayLatency)),
                () -> {
                    internetWasCalled.set(true);
                    return new HealthProbeResult(HealthStatus.DEGRADED,
                            Optional.of(internetLatency));
                },
                () -> dnsMeasurement,
                new NetworkQualityAnalyzer(NetworkQualityThresholds.defaults()),
                Clock.fixed(SNAPSHOT_TIME, ZoneOffset.UTC));

        NetworkHealthSnapshot snapshot = service.checkHealth();

        assertTrue(internetWasCalled.get());
        assertEquals(HealthStatus.HEALTHY, snapshot.gatewayStatus());
        assertEquals(HealthStatus.DEGRADED, snapshot.internetStatus());
        assertEquals(Optional.of(gatewayLatency), snapshot.gatewayLatency());
        assertEquals(Optional.of(internetLatency), snapshot.internetLatency());
        assertEquals(Optional.of(dnsMeasurement), snapshot.dnsMeasurement());
        assertEquals(SNAPSHOT_TIME, snapshot.measuredAt());
    }

    @Test
    void gatewayFailureDoesNotPreventInternetProbe() {
        AtomicBoolean internetWasCalled = new AtomicBoolean();
        AtomicBoolean dnsWasCalled = new AtomicBoolean();
        NetworkHealthService service = new NetworkHealthService(
                () -> { throw new IllegalStateException("gateway failed"); },
                () -> {
                    internetWasCalled.set(true);
                    return HealthProbeResult.unknown();
                },
                () -> {
                    dnsWasCalled.set(true);
                    return DnsHealthMeasurement.unknown(SNAPSHOT_TIME);
                },
                new NetworkQualityAnalyzer(NetworkQualityThresholds.defaults()),
                Clock.fixed(SNAPSHOT_TIME, ZoneOffset.UTC));

        NetworkHealthSnapshot snapshot = service.checkHealth();

        assertTrue(internetWasCalled.get());
        assertTrue(dnsWasCalled.get());
        assertEquals(HealthStatus.UNKNOWN, snapshot.gatewayStatus());
        assertEquals(HealthStatus.UNKNOWN, snapshot.internetStatus());
        assertTrue(snapshot.gatewayLatency().isEmpty());
    }

    @Test
    void internetFailureDoesNotDiscardGatewayResult() {
        LatencyMeasurement gatewayLatency = latency("gateway", 2.0);
        AtomicBoolean dnsWasCalled = new AtomicBoolean();
        NetworkHealthService service = new NetworkHealthService(
                () -> new HealthProbeResult(HealthStatus.HEALTHY,
                        Optional.of(gatewayLatency)),
                () -> { throw new IllegalStateException("internet failed"); },
                () -> {
                    dnsWasCalled.set(true);
                    return DnsHealthMeasurement.unknown(SNAPSHOT_TIME);
                },
                new NetworkQualityAnalyzer(NetworkQualityThresholds.defaults()),
                Clock.fixed(SNAPSHOT_TIME, ZoneOffset.UTC));

        NetworkHealthSnapshot snapshot = service.checkHealth();

        assertTrue(dnsWasCalled.get());
        assertEquals(HealthStatus.HEALTHY, snapshot.gatewayStatus());
        assertEquals(Optional.of(gatewayLatency), snapshot.gatewayLatency());
        assertEquals(HealthStatus.UNKNOWN, snapshot.internetStatus());
        assertTrue(snapshot.internetLatency().isEmpty());
    }

    private LatencyMeasurement latency(String target, double millis) {
        return new LatencyMeasurement(target, millis, millis, millis, 1, SNAPSHOT_TIME);
    }
}
