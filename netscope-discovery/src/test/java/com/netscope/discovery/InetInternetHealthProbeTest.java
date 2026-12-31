package com.netscope.discovery;

import com.netscope.monitoring.HealthProbeResult;
import com.netscope.monitoring.HealthStatus;
import com.netscope.monitoring.NetworkHealthConfiguration;
import com.netscope.monitoring.NetworkQualityThresholds;
import com.netscope.monitoring.PacketLossMeasurement;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketAddress;
import java.net.SocketTimeoutException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InetInternetHealthProbeTest {

    private static final Instant MEASURED_AT = Instant.parse("2026-01-01T12:00:00Z");
    private static final Clock FIXED_CLOCK = Clock.fixed(MEASURED_AT, ZoneOffset.UTC);
    private static final List<String> TARGETS = List.of("1.1.1.1", "8.8.8.8");

    @Test
    void allTcpTargetsSucceedIsHealthy() {
        AtomicInteger connectCalls = new AtomicInteger();
        AtomicInteger reachabilityCalls = new AtomicInteger();
        InetInternetHealthProbe probe = probe(
                (address, port, timeoutMillis) -> {
                    assertEquals(InetInternetHealthProbe.HTTPS_PORT, port);
                    assertEquals(30, timeoutMillis);
                    return connectCalls.incrementAndGet() * 5_000_000L;
                },
                (address, timeoutMillis) -> {
                    assertEquals(40, timeoutMillis);
                    reachabilityCalls.incrementAndGet();
                    return true;
                },
                2, TARGETS, 2);

        HealthProbeResult result = probe.measure();

        assertEquals(HealthStatus.HEALTHY, result.status());
        assertEquals(4, connectCalls.get());
        assertEquals(4, reachabilityCalls.get());
        var latency = result.latency().orElseThrow();
        assertEquals("1.1.1.1, 8.8.8.8", latency.target());
        assertEquals(5.0, latency.minimumMillis(), 0.0001);
        assertEquals(12.5, latency.averageMillis(), 0.0001);
        assertEquals(20.0, latency.maximumMillis(), 0.0001);
        assertEquals(4, latency.sampleCount());
        assertEquals(MEASURED_AT, latency.measuredAt());
        var loss = result.packetLoss().orElseThrow();
        assertEquals(4, loss.totalProbes());
        assertEquals(4, loss.successfulProbes());
        assertEquals(0, loss.failedProbes());
        assertEquals(0.0, loss.lossPercentage(), 0.0001);
        assertEquals(MEASURED_AT, loss.measuredAt());
    }

    @Test
    void oneTargetSucceedsWhileAnotherFailsIsDegraded() {
        InetInternetHealthProbe probe = probe(
                (address, port, timeoutMillis) -> {
                    if (address.getHostAddress().equals("8.8.8.8")) {
                        return 7_000_000L;
                    }
                    throw new IOException("connection refused");
                },
                (address, timeoutMillis) -> true, 2, TARGETS, 2);

        HealthProbeResult result = probe.measure();

        assertEquals(HealthStatus.DEGRADED, result.status());
        assertEquals(2, result.latency().orElseThrow().sampleCount());
        assertEquals(7.0, result.latency().orElseThrow().averageMillis(), 0.0001);
    }

    @Test
    void allTcpTargetsFailingIsUnavailable() {
        InetInternetHealthProbe probe = probe(
                (address, port, timeoutMillis) -> {
                    throw new IOException("connection refused");
                },
                (address, timeoutMillis) -> true, 2, TARGETS, 2);

        HealthProbeResult result = probe.measure();

        assertEquals(HealthStatus.UNAVAILABLE, result.status());
        assertTrue(result.latency().isEmpty());
        assertTrue(result.packetLoss().isPresent());
    }

    @Test
    void socketTimeoutsForAllTargetsAreUnavailable() {
        InetInternetHealthProbe probe = probe(
                (address, port, timeoutMillis) -> {
                    throw new SocketTimeoutException("connect timed out");
                },
                (address, timeoutMillis) -> true, 2, TARGETS, 2);

        HealthProbeResult result = probe.measure();

        assertEquals(HealthStatus.UNAVAILABLE, result.status());
        assertTrue(result.latency().isEmpty());
    }

    @Test
    void socketTimeoutForOneTargetStillAllowsDegradedStatus() {
        InetInternetHealthProbe probe = probe(
                (address, port, timeoutMillis) -> {
                    if (address.getHostAddress().equals("1.1.1.1")) {
                        throw new SocketTimeoutException("connect timed out");
                    }
                    return 4_000_000L;
                },
                (address, timeoutMillis) -> true, 2, TARGETS, 2);

        HealthProbeResult result = probe.measure();

        assertEquals(HealthStatus.DEGRADED, result.status());
        assertEquals(2, result.latency().orElseThrow().sampleCount());
    }

    @Test
    void invalidTargetsAreUnknownWithoutOpeningSockets() {
        InetInternetHealthProbe probe = probe(
                (address, port, timeoutMillis) -> {
                    throw new AssertionError("no TCP probe expected for invalid targets");
                },
                (address, timeoutMillis) -> {
                    throw new AssertionError("no reachability probe expected for invalid targets");
                },
                2, List.of("not-an-address", "also-invalid"), 2);

        HealthProbeResult result = probe.measure();

        assertEquals(HealthStatus.UNKNOWN, result.status());
        assertTrue(result.latency().isEmpty());
        assertTrue(result.packetLoss().isEmpty());
    }

    @Test
    void invalidTargetMixedWithFailedValidTargetIsUnknown() {
        InetInternetHealthProbe probe = probe(
                (address, port, timeoutMillis) -> {
                    throw new IOException("connection refused");
                },
                (address, timeoutMillis) -> true, 2,
                List.of("1.1.1.1", "not-an-address"), 2);

        assertEquals(HealthStatus.UNKNOWN, probe.measure().status());
    }

    @Test
    void invalidTargetMixedWithSucceedingValidTargetIsDegraded() {
        InetInternetHealthProbe probe = probe(
                (address, port, timeoutMillis) -> 3_000_000L,
                (address, timeoutMillis) -> true, 2,
                List.of("1.1.1.1", "not-an-address"), 2);

        HealthProbeResult result = probe.measure();

        assertEquals(HealthStatus.DEGRADED, result.status());
        assertEquals(2, result.latency().orElseThrow().sampleCount());
    }

    @Test
    void addressResolverFailureIsInsufficientEvidence() {
        NetworkHealthConfiguration configuration = configuration(2, TARGETS, 2);
        InetInternetHealthProbe probe = new InetInternetHealthProbe(
                configuration,
                target -> {
                    throw new IllegalArgumentException("resolver failure");
                },
                (address, port, timeoutMillis) -> {
                    throw new AssertionError("no TCP probe expected without an address");
                },
                (address, timeoutMillis) -> {
                    throw new AssertionError("no reachability probe expected without an address");
                },
                FIXED_CLOCK);

        assertEquals(HealthStatus.UNKNOWN, probe.measure().status());
    }

    @Test
    void tcpSuccessWithFailingReachabilityRemainsHealthy() {
        InetInternetHealthProbe probe = probe(
                (address, port, timeoutMillis) -> 6_000_000L,
                (address, timeoutMillis) -> false, 2, TARGETS, 2);

        HealthProbeResult result = probe.measure();

        assertEquals(HealthStatus.HEALTHY, result.status());
        assertEquals(4, result.latency().orElseThrow().sampleCount());
    }

    @Test
    void failedReachabilityWithoutAnyResponseIsNotMeasuredPacketLoss() {
        InetInternetHealthProbe probe = probe(
                (address, port, timeoutMillis) -> 6_000_000L,
                (address, timeoutMillis) -> false, 2, TARGETS, 2);

        HealthProbeResult result = probe.measure();

        assertEquals(HealthStatus.HEALTHY, result.status());
        assertTrue(result.packetLoss().isEmpty(),
                "filtered reachability checks must not be reported as 100% packet loss");
    }

    @Test
    void failedReachabilityOnUnresponsiveTargetIsExcludedFromPacketLoss() {
        Map<String, AtomicInteger> reachabilityCalls = new ConcurrentHashMap<>();
        InetInternetHealthProbe probe = probe(
                (address, port, timeoutMillis) -> 6_000_000L,
                (address, timeoutMillis) -> {
                    int call = reachabilityCalls
                            .computeIfAbsent(address.getHostAddress(), key -> new AtomicInteger())
                            .incrementAndGet();
                    return address.getHostAddress().equals("1.1.1.1") && call == 1;
                },
                2, TARGETS, 2);

        HealthProbeResult result = probe.measure();

        assertEquals(HealthStatus.HEALTHY, result.status());
        PacketLossMeasurement loss = result.packetLoss().orElseThrow();
        assertEquals(2, loss.totalProbes());
        assertEquals(1, loss.successfulProbes());
        assertEquals(1, loss.failedProbes());
        assertEquals(50.0, loss.lossPercentage(), 0.0001);
    }

    @Test
    void reachabilityErrorsDoNotAffectTcpHealthOrCreatePacketLoss() {
        InetInternetHealthProbe probe = probe(
                (address, port, timeoutMillis) -> 6_000_000L,
                (address, timeoutMillis) -> {
                    throw new IllegalStateException("reachability check failed");
                },
                2, TARGETS, 2);

        HealthProbeResult result = probe.measure();

        assertEquals(HealthStatus.HEALTHY, result.status());
        assertEquals(4, result.latency().orElseThrow().sampleCount());
        assertTrue(result.packetLoss().isEmpty());
    }

    @Test
    void reachabilityLossIsReportedWhenEveryTargetResponds() {
        Map<String, AtomicInteger> reachabilityCalls = new ConcurrentHashMap<>();
        InetInternetHealthProbe probe = probe(
                (address, port, timeoutMillis) -> 6_000_000L,
                (address, timeoutMillis) -> reachabilityCalls
                        .computeIfAbsent(address.getHostAddress(), key -> new AtomicInteger())
                        .incrementAndGet() == 1,
                2, TARGETS, 2);

        HealthProbeResult result = probe.measure();

        PacketLossMeasurement loss = result.packetLoss().orElseThrow();
        assertEquals(4, loss.totalProbes());
        assertEquals(2, loss.successfulProbes());
        assertEquals(2, loss.failedProbes());
        assertEquals(50.0, loss.lossPercentage(), 0.0001);
    }

    @Test
    void partialTcpSuccessAcrossSamplesIsDegraded() {
        Map<String, AtomicInteger> connectCalls = new ConcurrentHashMap<>();
        InetInternetHealthProbe probe = probe(
                (address, port, timeoutMillis) -> {
                    int call = connectCalls
                            .computeIfAbsent(address.getHostAddress(), key -> new AtomicInteger())
                            .incrementAndGet();
                    if (call == 1) {
                        return 8_000_000L;
                    }
                    throw new SocketTimeoutException("connect timed out");
                },
                (address, timeoutMillis) -> true, 2, TARGETS, 2);

        HealthProbeResult result = probe.measure();

        assertEquals(HealthStatus.DEGRADED, result.status());
        assertEquals(2, result.latency().orElseThrow().sampleCount());
        assertEquals(8.0, result.latency().orElseThrow().averageMillis(), 0.0001);
    }

    @Test
    void socketsAreClosedAfterSuccessfulConnections() {
        List<TrackingSocket> sockets = new ArrayList<>();
        InetInternetHealthProbe probe = probeWithSockets(
                () -> {
                    TrackingSocket socket = new TrackingSocket(null);
                    sockets.add(socket);
                    return socket;
                },
                (address, timeoutMillis) -> true, 2);

        HealthProbeResult result = probe.measure();

        assertEquals(HealthStatus.HEALTHY, result.status());
        assertEquals(4, sockets.size());
        for (TrackingSocket socket : sockets) {
            assertTrue(socket.connectAttempted);
            assertTrue(socket.closed, "socket must be closed after a successful connection");
            assertEquals(30, socket.connectTimeoutMillis);
            InetSocketAddress endpoint = (InetSocketAddress) socket.endpoint;
            assertEquals(InetInternetHealthProbe.HTTPS_PORT, endpoint.getPort());
            assertTrue(List.of("1.1.1.1", "8.8.8.8")
                    .contains(endpoint.getAddress().getHostAddress()));
        }
        assertEquals(4, result.latency().orElseThrow().sampleCount());
    }

    @Test
    void socketsAreClosedAfterConnectionErrors() {
        List<TrackingSocket> sockets = new ArrayList<>();
        InetInternetHealthProbe probe = probeWithSockets(
                () -> {
                    TrackingSocket socket = new TrackingSocket(
                            new SocketTimeoutException("connect timed out"));
                    sockets.add(socket);
                    return socket;
                },
                (address, timeoutMillis) -> true, 2);

        HealthProbeResult result = probe.measure();

        assertEquals(HealthStatus.UNAVAILABLE, result.status());
        assertEquals(4, sockets.size());
        for (TrackingSocket socket : sockets) {
            assertTrue(socket.connectAttempted);
            assertTrue(socket.closed, "socket must be closed after a failed connection");
        }
        assertTrue(result.latency().isEmpty());
    }

    @Test
    void socketFactoryFailureIsHandledAsConnectionError() {
        AtomicInteger created = new AtomicInteger();
        InetInternetHealthProbe probe = probeWithSockets(
                () -> {
                    if (created.getAndIncrement() == 0) {
                        throw new IOException("socket unavailable");
                    }
                    return new TrackingSocket(null);
                },
                (address, timeoutMillis) -> true, 1);

        HealthProbeResult result = probe.measure();

        assertEquals(HealthStatus.DEGRADED, result.status());
        assertEquals(1, result.latency().orElseThrow().sampleCount());
        assertFalse(result.packetLoss().isEmpty());
    }

    private static InetInternetHealthProbe probe(
            InetInternetHealthProbe.TcpConnector connector,
            InetInternetHealthProbe.ReachabilityCheck reachabilityCheck,
            int samples,
            List<String> targets,
            int packetLossProbes) {
        return new InetInternetHealthProbe(
                configuration(samples, targets, packetLossProbes),
                NumericAddressParser::parse, connector, reachabilityCheck, FIXED_CLOCK);
    }

    private static InetInternetHealthProbe probeWithSockets(
            InetInternetHealthProbe.SocketFactory socketFactory,
            InetInternetHealthProbe.ReachabilityCheck reachabilityCheck,
            int samples) {
        return new InetInternetHealthProbe(
                configuration(samples, TARGETS, 2),
                NumericAddressParser::parse, socketFactory, reachabilityCheck, FIXED_CLOCK);
    }

    private static NetworkHealthConfiguration configuration(
            int samples, List<String> targets, int packetLossProbes) {
        return new NetworkHealthConfiguration(
                Duration.ofMillis(30), Duration.ofMillis(30), samples, targets,
                Duration.ofMillis(1_500), List.of("example.com", "iana.org"), 2,
                packetLossProbes, Duration.ofMillis(40),
                NetworkQualityThresholds.defaults());
    }

    private static final class TrackingSocket extends Socket {
        private final IOException failure;
        private SocketAddress endpoint;
        private int connectTimeoutMillis;
        private boolean connectAttempted;
        private boolean closed;

        private TrackingSocket(IOException failure) {
            this.failure = failure;
        }

        @Override
        public void connect(SocketAddress endpoint, int timeout) throws IOException {
            this.endpoint = endpoint;
            this.connectTimeoutMillis = timeout;
            this.connectAttempted = true;
            if (failure != null) {
                throw failure;
            }
        }

        @Override
        public void close() {
            this.closed = true;
        }
    }
}
