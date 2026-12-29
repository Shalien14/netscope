package com.netscope.collector;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.netscope.traffic.CounterWidth;
import com.netscope.traffic.TrafficCapabilityDiscoveryService;
import com.netscope.traffic.TrafficCollectionBatch;
import com.netscope.traffic.TrafficCounterDirection;
import com.netscope.traffic.TrafficCounterSnapshot;
import com.netscope.traffic.TrafficMeasurementDomain;
import com.netscope.traffic.TrafficSource;
import com.netscope.traffic.TrafficSourceBatch;
import com.netscope.traffic.TrafficSourceCapabilities;
import com.netscope.traffic.TrafficSourceHealth;
import com.netscope.traffic.TrafficSourceScope;
import com.netscope.traffic.TrafficSourceState;
import com.netscope.traffic.TrafficSourceStatus;
import com.netscope.traffic.TrafficSourceType;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class RouterGatewayFrameworkTest {
    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");
    private static final RouterGatewayConnectionConfig CONFIG = new RouterGatewayConnectionConfig(
            "192.0.2.10", 443, RouterGatewayProtocol.HTTPS, Duration.ofSeconds(2),
            Duration.ofSeconds(3), Duration.ofSeconds(10), RouterGatewayAuthenticationMethod.TOKEN);

    @Test
    void registryRegistersAndDiscoversAdaptersInStableOrder() {
        var registry = new RouterGatewayAdapterRegistry(List.of(new MockAdapter("zeta"), new MockAdapter("alpha")));
        assertEquals(List.of("alpha", "zeta"), registry.adapters().stream().map(a -> a.metadata().adapterId()).toList());
        assertEquals("alpha", registry.require("alpha").metadata().adapterId());
    }

    @Test
    void unknownAdapterIsRejected() {
        var registry = new RouterGatewayAdapterRegistry(List.of(new MockAdapter("alpha")));
        assertThrows(UnknownRouterGatewayAdapterException.class, () -> registry.require("missing"));
    }

    @Test
    void duplicateAdapterIdsAreRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> new RouterGatewayAdapterRegistry(List.of(new MockAdapter("same"), new MockAdapter("same"))));
    }

    @Test
    void declaredAndRuntimeCapabilitiesAreDistinct() throws Exception {
        var adapter = new MockAdapter("mock");
        var declared = adapter.declaredCapabilities();
        var detected = adapter.detectCapabilities(adapter.connect(CONFIG, credentials(), NOW), NOW).capabilities();
        assertTrue(declared.scopes().contains(TrafficSourceScope.DEVICE_ACCOUNTING));
        assertEquals(Set.of(TrafficSourceScope.HOST_TRAFFIC), detected.scopes());
        assertFalse(declared.scopes().equals(detected.scopes()));
    }

    @Test
    void connectionSuccessReturnsReadOnlyConnection() throws Exception {
        var adapter = new MockAdapter("mock");
        try (var credentials = credentials(); var connection = adapter.connect(CONFIG, credentials, NOW)) {
            assertTrue(connection.isOpen());
            assertEquals("mock", connection.adapterMetadata().adapterId());
            assertTrue(CONFIG.readOnly());
        }
    }

    @Test
    void connectionTimeoutIsTyped() {
        var adapter = new MockAdapter("mock").fails(RouterGatewayFailureReason.CONNECTION_TIMEOUT);
        try (var credentials = credentials()) {
            var exception = assertThrows(RouterGatewayConnectionException.class,
                    () -> adapter.connect(CONFIG, credentials, NOW));
            assertEquals(RouterGatewayFailureReason.CONNECTION_TIMEOUT, exception.reason());
        }
    }

    @Test
    void authenticationFailureIsTyped() {
        var adapter = new MockAdapter("mock").fails(RouterGatewayFailureReason.AUTHENTICATION_FAILED);
        try (var credentials = credentials()) {
            var exception = assertThrows(RouterGatewayConnectionException.class,
                    () -> adapter.connect(CONFIG, credentials, NOW));
            assertEquals(RouterGatewayFailureReason.AUTHENTICATION_FAILED, exception.reason());
        }
    }

    @Test
    void unavailableRouterIsTyped() {
        var adapter = new MockAdapter("mock").fails(RouterGatewayFailureReason.ROUTER_UNAVAILABLE);
        try (var credentials = credentials()) {
            var exception = assertThrows(RouterGatewayConnectionException.class,
                    () -> adapter.connect(CONFIG, credentials, NOW));
            assertEquals(RouterGatewayFailureReason.ROUTER_UNAVAILABLE, exception.reason());
        }
    }

    @Test
    void malformedAdapterResponseIsTyped() throws Exception {
        var adapter = new MockAdapter("mock").fails(RouterGatewayFailureReason.MALFORMED_RESPONSE);
        try (var credentials = credentials(); var connection = adapter.connect(CONFIG, credentials, NOW)) {
            var exception = assertThrows(RouterGatewayConnectionException.class,
                    () -> adapter.detectCapabilities(connection, NOW));
            assertEquals(RouterGatewayFailureReason.MALFORMED_RESPONSE, exception.reason());
        }
    }

    @Test
    void credentialsRedactSecretsAndClearMemory() {
        var credentials = credentials();
        assertTrue(credentials.toString().contains("REDACTED"));
        assertFalse(credentials.toString().contains("super-token"));
        credentials.close();
        assertThrows(IllegalStateException.class, credentials::secretCopy);
    }

    @Test
    void pollingHealthDetailNeverIncludesAdapterExceptionSecrets() {
        var adapter = new MockAdapter("mock").failsOnCollect(new IllegalStateException(
                "Authorization: Bearer fake-bearer-token password=fake-password"));
        var received = new AtomicReference<TrafficCollectionBatch>();
        var coordinator = new RouterGatewayPollingCoordinator(new RouterGatewayAdapterRegistry(List.of(adapter)),
                received::set);

        assertTrue(coordinator.pollOnce(NOW));
        String detail = received.get().sources().getFirst().health().detail();
        assertEquals("Collection failed: adapter failure (IllegalStateException)", detail);
        assertFalse(detail.contains("fake-bearer-token"));
        assertFalse(detail.contains("fake-password"));
    }

    @Test
    void typedConnectionFailureAndStringsNeverRetainSensitiveDetails() {
        var failure = new RouterGatewayConnectionException(
                RouterGatewayFailureReason.AUTHENTICATION_FAILED,
                "Authorization: Bearer fake-bearer-token password=fake-password",
                new IllegalStateException("password=fake-password"));
        assertEquals(RouterGatewayFailureReason.AUTHENTICATION_FAILED, failure.reason());
        assertFalse(failure.toString().contains("fake-bearer-token"));
        assertFalse(failure.toString().contains("fake-password"));
        assertFalse(failure.getMessage().contains("fake-bearer-token"));
        assertFalse(failure.getMessage().contains("fake-password"));
        try (var credentials = credentials()) {
            assertFalse(credentials.toString().contains("super-token"));
        }
        assertNull(failure.getCause());
    }

    @Test
    void pollingUsesTypedFailureReasonWithoutForwardingWrappedSecrets() {
        var typedFailure = new RouterGatewayConnectionException(
                RouterGatewayFailureReason.AUTHENTICATION_FAILED,
                "Bearer fake-bearer-token password=fake-password");
        var adapter = new MockAdapter("mock").failsOnCollect(new IllegalStateException(
                "request failed: fake-bearer-token", typedFailure));
        var received = new AtomicReference<TrafficCollectionBatch>();
        var coordinator = new RouterGatewayPollingCoordinator(new RouterGatewayAdapterRegistry(List.of(adapter)),
                received::set);

        assertTrue(coordinator.pollOnce(NOW));
        String detail = received.get().sources().getFirst().health().detail();
        assertEquals("Collection failed: router gateway failure (AUTHENTICATION_FAILED)", detail);
        assertFalse(detail.contains("fake-bearer-token"));
        assertFalse(detail.contains("fake-password"));
    }

    @Test
    void counterSnapshotNormalizesIdentityWithoutChangingAccountingSemantics() {
        var snapshot = new TrafficCounterSnapshot("mock", "client-1", NOW, null, 100L, 200L,
                TrafficCounterDirection.BOTH, CounterWidth.BITS_64, " 192.0.2.20 ", "AA-BB-CC-DD-EE-FF", null, "router-id");
        assertEquals("192.0.2.20", snapshot.ipAddress());
        assertEquals("aa:bb:cc:dd:ee:ff", snapshot.macAddress());
        assertEquals(TrafficCounterDirection.BOTH, snapshot.direction());
    }

    @Test
    void interfaceSourceRemainsDistinctFromPerDeviceSource() {
        var interfaceAdapter = new MockAdapter("interface").withSourceScope(TrafficSourceScope.HOST_TRAFFIC, false);
        var deviceAdapter = new MockAdapter("device").withSourceScope(TrafficSourceScope.DEVICE_ACCOUNTING, true);
        assertFalse(interfaceAdapter.source().capabilities().perDevice());
        assertTrue(deviceAdapter.source().capabilities().perDevice());
        assertEquals(TrafficSourceScope.HOST_TRAFFIC, interfaceAdapter.source().scope());
        assertEquals(TrafficSourceScope.DEVICE_ACCOUNTING, deviceAdapter.source().scope());
    }

    @Test
    void activeSourceBatchFeedsCoverageAssessment() {
        var adapter = new MockAdapter("device").withSourceScope(TrafficSourceScope.DEVICE_ACCOUNTING, true);
        var batch = adapter.collect(NOW);
        var state = new TrafficSourceState(batch.source(), batch.health(), NOW, NOW);
        var domain = new TrafficMeasurementDomain("domain", "home", "lan", "device", "gateway", List.of("192.0.2.0/24"),
                TrafficCounterDirection.BOTH, TrafficSourceScope.DEVICE_ACCOUNTING);
        var assessment = new TrafficCapabilityDiscoveryService().assess(List.of(state), List.of(domain), Set.of("lan"), NOW,
                Duration.ofSeconds(30));
        assertEquals("COMPLETE", assessment.coverageStatus().name());
    }

    @Test
    void pollingFailureProducesUnavailableSourceHealth() {
        var adapter = new MockAdapter("mock").failsOnCollect(new IllegalStateException("router unavailable"));
        var received = new AtomicReference<TrafficCollectionBatch>();
        var coordinator = new RouterGatewayPollingCoordinator(new RouterGatewayAdapterRegistry(List.of(adapter)),
                received::set);
        assertTrue(coordinator.pollOnce(NOW));
        assertEquals(TrafficSourceStatus.UNAVAILABLE, received.get().sources().getFirst().health().status());
    }

    @Test
    void duplicatePollingIsRejectedWhilePollIsInProgress() throws Exception {
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var adapter = new MockAdapter("mock").blocksOnCollect(entered, release);
        var coordinator = new RouterGatewayPollingCoordinator(new RouterGatewayAdapterRegistry(List.of(adapter)), batch -> { });
        var first = new Thread(() -> coordinator.pollOnce(NOW));
        first.start();
        assertTrue(entered.await(2, TimeUnit.SECONDS));
        assertFalse(coordinator.pollOnce(NOW));
        release.countDown();
        first.join(2_000);
        assertFalse(first.isAlive());
    }

    @Test
    void schedulerStartsOnlyOnceAndShutsDownGracefully() throws Exception {
        var runs = new AtomicInteger();
        try (var scheduler = new TrafficCollectionScheduler(runs::incrementAndGet, Duration.ofMillis(20))) {
            scheduler.start();
            scheduler.start();
            Thread.sleep(80);
            assertTrue(runs.get() > 0);
        }
    }

    private static RouterGatewayCredentials credentials() {
        return RouterGatewayCredentials.of("operator", "super-token".toCharArray());
    }

    private static final class MockAdapter implements RouterGatewayAdapter {
        private final RouterGatewayAdapterMetadata metadata;
        private RuntimeException collectFailure;
        private RouterGatewayFailureReason connectionFailure;
        private CountDownLatch entered;
        private CountDownLatch release;
        private TrafficSource source;

        private MockAdapter(String id) {
            metadata = new RouterGatewayAdapterMetadata(id, "Mock " + id, "test adapter",
                    Set.of(RouterGatewayProtocol.HTTPS), true);
            withSourceScope(TrafficSourceScope.DEVICE_ACCOUNTING, true);
        }

        private MockAdapter withSourceScope(TrafficSourceScope scope, boolean perDevice) {
            source = new TrafficSource(metadata.adapterId(), TrafficSourceType.ROUTER_API, scope,
                    metadata.displayName(), "test", metadata.description(),
                    new TrafficSourceCapabilities(perDevice, true, true, true, false));
            return this;
        }

        private MockAdapter fails(RouterGatewayFailureReason reason) {
            connectionFailure = reason;
            return this;
        }

        private MockAdapter failsOnCollect(RuntimeException failure) {
            collectFailure = failure;
            return this;
        }

        private MockAdapter blocksOnCollect(CountDownLatch entered, CountDownLatch release) {
            this.entered = entered;
            this.release = release;
            return this;
        }

        @Override public TrafficSource source() { return source; }
        @Override public RouterGatewayAdapterMetadata metadata() { return metadata; }
        @Override public RouterGatewayCapabilities declaredCapabilities() {
            return new RouterGatewayCapabilities(Set.of(TrafficSourceScope.DEVICE_ACCOUNTING), true, true, true, true, true);
        }
        @Override public RouterGatewayConnection connect(RouterGatewayConnectionConfig configuration,
                RouterGatewayCredentials credentials, Instant attemptedAt) throws RouterGatewayConnectionException {
            if (connectionFailure != null && connectionFailure != RouterGatewayFailureReason.MALFORMED_RESPONSE) {
                throw new RouterGatewayConnectionException(connectionFailure, "mock failure");
            }
            return new MockConnection(metadata);
        }
        @Override public RouterGatewayCapabilityDetection detectCapabilities(RouterGatewayConnection connection,
                Instant detectedAt) throws RouterGatewayConnectionException {
            if (connectionFailure == RouterGatewayFailureReason.MALFORMED_RESPONSE) {
                throw new RouterGatewayConnectionException(connectionFailure, "mock response was invalid");
            }
            return new RouterGatewayCapabilityDetection(
                    new RouterGatewayCapabilities(Set.of(TrafficSourceScope.HOST_TRAFFIC), true, true, true, false, true),
                    detectedAt, "detected by fixture");
        }
        @Override public TrafficSourceBatch collect(Instant attemptedAt) {
            if (entered != null) {
                entered.countDown();
                try { release.await(2, TimeUnit.SECONDS); } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                }
            }
            if (collectFailure != null) throw collectFailure;
            var snapshot = new TrafficCounterSnapshot(source.sourceId(), "client-1", attemptedAt, null, 100L, 200L,
                    TrafficCounterDirection.BOTH, CounterWidth.BITS_64, "192.0.2.20", null, null, "client-1");
            return new TrafficSourceBatch(source, TrafficSourceHealth.active(source.sourceId(), attemptedAt, null, null),
                    List.of(snapshot), attemptedAt);
        }
    }

    private record MockConnection(RouterGatewayAdapterMetadata adapterMetadata) implements RouterGatewayConnection {
        @Override public boolean isOpen() { return true; }
        @Override public void close() { }
    }
}
