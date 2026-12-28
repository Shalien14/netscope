package com.netscope.discovery;

import com.netscope.monitoring.HealthStatus;
import com.netscope.monitoring.NetworkHealthConfiguration;
import com.netscope.monitoring.NetworkQualityThresholds;
import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InetDnsHealthProbeTest {

    @Test
    void successfulQueriesAcrossMultipleHostnamesAreHealthy() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        try (InetDnsHealthProbe probe = probe((hostname) -> {
            calls.incrementAndGet();
            return new InetAddress[]{InetAddress.getLoopbackAddress()};
        }, Duration.ofMillis(100), 2, List.of("a.test", "b.test"))) {
            var result = probe.measure();

            assertEquals(HealthStatus.HEALTHY, result.status());
            assertEquals(4, calls.get());
            assertEquals(4, result.totalQueries());
            assertEquals(4, result.resolutionLatency().orElseThrow().sampleCount());
        }
    }

    @Test
    void oneFailedHostnameDoesNotStopTheOtherChecks() throws Exception {
        try (InetDnsHealthProbe probe = probe(hostname -> {
            if (hostname.equals("bad.test")) {
                throw new UnknownHostException(hostname);
            }
            return new InetAddress[]{InetAddress.getLoopbackAddress()};
        }, Duration.ofMillis(100), 1, List.of("bad.test", "good.test"))) {
            var result = probe.measure();

            assertEquals(HealthStatus.DEGRADED, result.status());
            assertEquals(2, result.totalQueries());
            assertEquals(1, result.successfulQueries());
            assertEquals(1, result.failedQueries());
            assertEquals(List.of("bad.test"), result.failedHostnames());
        }
    }

    @Test
    void stalledResolverIsBoundedByConfiguredTimeout() throws Exception {
        try (InetDnsHealthProbe probe = probe(hostname -> {
            if (hostname.equals("slow.test")) {
                Thread.sleep(2_000);
            }
            return new InetAddress[]{InetAddress.getLoopbackAddress()};
        }, Duration.ofMillis(30), 1, List.of("slow.test", "fast.test"))) {
            long startedAt = System.nanoTime();
            var result = probe.measure();
            long elapsedMillis = (System.nanoTime() - startedAt) / 1_000_000;

            assertEquals(HealthStatus.DEGRADED, result.status());
            assertEquals(2, result.totalQueries());
            assertEquals(1, result.failedQueries());
            assertEquals(1, result.successfulQueries());
            assertTrue(elapsedMillis < 1_000, "DNS wait should honor the configured timeout");
        }
    }

    @Test
    void allConfiguredHostsFailWithUnavailableStatus() throws Exception {
        try (InetDnsHealthProbe probe = probe(hostname -> {
            throw new UnknownHostException(hostname);
        }, Duration.ofMillis(100), 2, List.of("a.test", "b.test"))) {
            var result = probe.measure();

            assertEquals(HealthStatus.UNAVAILABLE, result.status());
            assertEquals(4, result.failedQueries());
            assertTrue(result.resolutionLatency().isEmpty());
        }
    }

    @Test
    void resolverFailuresAcrossAllQueriesRemainCounted() throws Exception {
        try (InetDnsHealthProbe probe = probe(hostname -> {
            throw new UnknownHostException(hostname);
        }, Duration.ofMillis(100), 1, List.of("invalid.test", "also-invalid.test"))) {
            var result = probe.measure();

            assertEquals(2, result.totalQueries());
            assertEquals(2, result.failedHostnames().size());
        }
    }

    private InetDnsHealthProbe probe(
            InetDnsHealthProbe.DnsResolver resolver,
            Duration timeout,
            int queriesPerHost,
            List<String> hostnames) {
        NetworkHealthConfiguration configuration = new NetworkHealthConfiguration(
                Duration.ofMillis(100), Duration.ofMillis(100), 2,
                List.of("1.1.1.1", "8.8.8.8"), timeout, hostnames,
                queriesPerHost, 2, Duration.ofMillis(100),
                NetworkQualityThresholds.defaults());
        return new InetDnsHealthProbe(configuration, resolver,
                Clock.fixed(Instant.EPOCH, ZoneOffset.UTC));
    }
}
