package com.netscope.discovery;

import com.netscope.monitoring.HealthStatus;
import com.netscope.monitoring.NetworkHealthConfiguration;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetAddress;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InetInternetHealthProbeTest {

    @Test
    void allConfiguredTargetsRespondingIsHealthy() {
        AtomicInteger calls = new AtomicInteger();
        InetInternetHealthProbe probe = probe((address, timeout) -> {
            assertEquals(30, timeout);
            calls.incrementAndGet();
            return true;
        }, 2);

        var result = probe.measure();

        assertEquals(HealthStatus.HEALTHY, result.status());
        assertEquals(8, calls.get());
        assertEquals(4, result.latency().orElseThrow().sampleCount());
        assertEquals(4, result.packetLoss().orElseThrow().totalProbes());
    }

    @Test
    void oneFailingTargetWithAnotherRespondingIsDegraded() {
        InetInternetHealthProbe probe = probe(
                (address, timeout) -> address.getHostAddress().equals("8.8.8.8"), 2);

        var result = probe.measure();

        assertEquals(HealthStatus.DEGRADED, result.status());
        assertEquals(2, result.latency().orElseThrow().sampleCount());
    }

    @Test
    void allTargetsFailingIsUnavailable() {
        InetInternetHealthProbe probe = probe((address, timeout) -> false, 2);

        var result = probe.measure();

        assertEquals(HealthStatus.UNAVAILABLE, result.status());
        assertTrue(result.latency().isEmpty());
    }

    @Test
    void mixedResponsesAcrossSamplesAreDegraded() {
        AtomicInteger calls = new AtomicInteger();
        InetInternetHealthProbe probe = probe(
                (address, timeout) -> calls.incrementAndGet() % 2 == 0, 2);

        var result = probe.measure();

        assertEquals(HealthStatus.DEGRADED, result.status());
        assertEquals(2, result.latency().orElseThrow().sampleCount());
    }

    @Test
    void exceptionsForAllTargetsAreUnknown() {
        InetInternetHealthProbe probe = probe((address, timeout) -> {
            throw new IOException("probe unavailable");
        }, 2);

        assertEquals(HealthStatus.UNKNOWN, probe.measure().status());
    }

    @Test
    void unparsableTargetsAreInsufficientEvidence() {
        NetworkHealthConfiguration configuration = new NetworkHealthConfiguration(
                Duration.ofMillis(30), Duration.ofMillis(30), 2,
                List.of("not-an-address", "also-invalid"));
        InetInternetHealthProbe probe = new InetInternetHealthProbe(configuration,
                NumericAddressParser::parse, (address, timeout) -> true,
                java.time.Clock.fixed(Instant.EPOCH, ZoneOffset.UTC));

        assertEquals(HealthStatus.UNKNOWN, probe.measure().status());
    }

    private InetInternetHealthProbe probe(InetInternetHealthProbe.ReachabilityCheck check,
                                          int samples) {
        NetworkHealthConfiguration configuration = new NetworkHealthConfiguration(
                Duration.ofMillis(30), Duration.ofMillis(30), samples,
                List.of("1.1.1.1", "8.8.8.8"));
        NetworkHealthConfiguration boundedConfiguration = new NetworkHealthConfiguration(
                configuration.gatewayProbeTimeout(), configuration.internetProbeTimeout(),
                configuration.latencySamples(), configuration.externalTargets(),
                configuration.dnsTimeout(), configuration.dnsTestHostnames(),
                configuration.dnsQueriesPerHostname(), 2, Duration.ofMillis(30),
                configuration.qualityThresholds());
        return new InetInternetHealthProbe(boundedConfiguration, NumericAddressParser::parse,
                check, java.time.Clock.fixed(Instant.EPOCH, ZoneOffset.UTC));
    }
}
