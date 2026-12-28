package com.netscope.monitoring;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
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
        NetworkHealthService service = new NetworkHealthService(
                () -> new HealthProbeResult(HealthStatus.HEALTHY,
                        Optional.of(gatewayLatency)),
                () -> {
                    internetWasCalled.set(true);
                    return new HealthProbeResult(HealthStatus.DEGRADED,
                            Optional.of(internetLatency));
                },
                Clock.fixed(SNAPSHOT_TIME, ZoneOffset.UTC));

        NetworkHealthSnapshot snapshot = service.checkHealth();

        assertTrue(internetWasCalled.get());
        assertEquals(HealthStatus.HEALTHY, snapshot.gatewayStatus());
        assertEquals(HealthStatus.DEGRADED, snapshot.internetStatus());
        assertEquals(Optional.of(gatewayLatency), snapshot.gatewayLatency());
        assertEquals(Optional.of(internetLatency), snapshot.internetLatency());
        assertEquals(SNAPSHOT_TIME, snapshot.measuredAt());
    }

    @Test
    void gatewayFailureDoesNotPreventInternetProbe() {
        AtomicBoolean internetWasCalled = new AtomicBoolean();
        NetworkHealthService service = new NetworkHealthService(
                () -> { throw new IllegalStateException("gateway failed"); },
                () -> {
                    internetWasCalled.set(true);
                    return HealthProbeResult.unknown();
                },
                Clock.fixed(SNAPSHOT_TIME, ZoneOffset.UTC));

        NetworkHealthSnapshot snapshot = service.checkHealth();

        assertTrue(internetWasCalled.get());
        assertEquals(HealthStatus.UNKNOWN, snapshot.gatewayStatus());
        assertEquals(HealthStatus.UNKNOWN, snapshot.internetStatus());
        assertTrue(snapshot.gatewayLatency().isEmpty());
    }

    @Test
    void internetFailureDoesNotDiscardGatewayResult() {
        LatencyMeasurement gatewayLatency = latency("gateway", 2.0);
        NetworkHealthService service = new NetworkHealthService(
                () -> new HealthProbeResult(HealthStatus.HEALTHY,
                        Optional.of(gatewayLatency)),
                () -> { throw new IllegalStateException("internet failed"); },
                Clock.fixed(SNAPSHOT_TIME, ZoneOffset.UTC));

        NetworkHealthSnapshot snapshot = service.checkHealth();

        assertEquals(HealthStatus.HEALTHY, snapshot.gatewayStatus());
        assertEquals(Optional.of(gatewayLatency), snapshot.gatewayLatency());
        assertEquals(HealthStatus.UNKNOWN, snapshot.internetStatus());
        assertTrue(snapshot.internetLatency().isEmpty());
    }

    private LatencyMeasurement latency(String target, double millis) {
        return new LatencyMeasurement(target, millis, millis, millis, 1, SNAPSHOT_TIME);
    }
}
