package com.netscope.discovery;

import com.netscope.core.model.GatewayInfo;
import com.netscope.monitoring.HealthStatus;
import com.netscope.monitoring.NetworkHealthConfiguration;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Enumeration;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InetLocalNetworkHealthProbeTest {

    @Test
    void measuresReachableLocalGateway() throws Exception {
        NetworkInterface loopback = loopbackInterface();
        InetLocalNetworkHealthProbe probe = new InetLocalNetworkHealthProbe(
                () -> Optional.of(new GatewayInfo("127.0.0.1", loopback.getName())),
                configuration(2), NetworkInterface::getByName,
                (address, networkInterface, timeout) ->
                        address.isReachable(networkInterface, 64, timeout),
                Clock.fixed(Instant.EPOCH, ZoneOffset.UTC));

        var result = probe.measure();

        assertEquals(HealthStatus.HEALTHY, result.status());
        assertTrue(result.latency().isPresent());
        assertEquals(2, result.latency().orElseThrow().sampleCount());
        assertEquals(2, result.packetLoss().orElseThrow().totalProbes());
    }

    @Test
    void missingGatewayProducesUnknownWithoutLatency() {
        InetLocalNetworkHealthProbe probe = new InetLocalNetworkHealthProbe(
                Optional::<GatewayInfo>empty, configuration(2),
                ignored -> null, (address, networkInterface, timeout) -> true,
                Clock.systemUTC());

        var result = probe.measure();

        assertEquals(HealthStatus.UNKNOWN, result.status());
        assertTrue(result.latency().isEmpty());
    }

    @Test
    void unavailableInterfaceProducesUnknown() throws Exception {
        InetLocalNetworkHealthProbe probe = new InetLocalNetworkHealthProbe(
                () -> Optional.of(new GatewayInfo("127.0.0.1", "missing")),
                configuration(2), ignored -> null,
                (address, networkInterface, timeout) -> true, Clock.systemUTC());

        assertEquals(HealthStatus.UNKNOWN, probe.measure().status());
    }

    @Test
    void failedSamplesProduceUnavailableAndRespectTimeout() {
        AtomicInteger calls = new AtomicInteger();
        InetLocalNetworkHealthProbe probe = new InetLocalNetworkHealthProbe(
                () -> Optional.of(new GatewayInfo("127.0.0.1", "loopback")),
                configuration(2), ignored -> fakeInterface(),
                (address, networkInterface, timeout) -> {
                    assertEquals(40, timeout);
                    calls.incrementAndGet();
                    return false;
                }, Clock.systemUTC());

        var result = probe.measure();

        assertEquals(HealthStatus.UNAVAILABLE, result.status());
        assertTrue(result.latency().isEmpty());
        assertEquals(4, calls.get());
    }

    @Test
    void partialSampleFailureProducesDegradedMeasurement() {
        AtomicInteger calls = new AtomicInteger();
        InetLocalNetworkHealthProbe probe = new InetLocalNetworkHealthProbe(
                () -> Optional.of(new GatewayInfo("127.0.0.1", "loopback")),
                configuration(3), ignored -> fakeInterface(),
                (address, networkInterface, timeout) -> calls.incrementAndGet() != 2,
                Clock.systemUTC());

        var result = probe.measure();

        assertEquals(HealthStatus.DEGRADED, result.status());
        assertEquals(2, result.latency().orElseThrow().sampleCount());
    }

    @Test
    void exceptionsAcrossAllSamplesProduceUnknown() {
        InetLocalNetworkHealthProbe probe = new InetLocalNetworkHealthProbe(
                () -> Optional.of(new GatewayInfo("127.0.0.1", "loopback")),
                configuration(2), ignored -> fakeInterface(),
                (address, networkInterface, timeout) -> {
                    throw new IOException("probe unavailable");
                }, Clock.systemUTC());

        assertEquals(HealthStatus.UNKNOWN, probe.measure().status());
    }

    private NetworkHealthConfiguration configuration(int samples) {
        return new NetworkHealthConfiguration(Duration.ofMillis(40), Duration.ofMillis(40),
                samples, java.util.List.of("192.0.2.1", "198.51.100.1"),
                Duration.ofMillis(40), java.util.List.of("example.test", "invalid.test"),
                1, 2, Duration.ofMillis(40),
                com.netscope.monitoring.NetworkQualityThresholds.defaults());
    }

    private NetworkInterface fakeInterface() {
        try {
            return loopbackInterface();
        } catch (SocketException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private NetworkInterface loopbackInterface() throws SocketException {
        Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
        while (interfaces.hasMoreElements()) {
            NetworkInterface networkInterface = interfaces.nextElement();
            if (networkInterface.isLoopback() && networkInterface.isUp()) {
                return networkInterface;
            }
        }
        throw new SocketException("No active loopback interface");
    }
}
