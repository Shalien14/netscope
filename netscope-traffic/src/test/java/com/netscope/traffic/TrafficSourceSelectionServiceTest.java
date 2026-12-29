package com.netscope.traffic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class TrafficSourceSelectionServiceTest {
    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");
    private final TrafficSourceSelectionService service = new TrafficSourceSelectionService();

    @Test
    void prefersReliablePerDeviceSourceOverAggregateSource() {
        var requested = domain("requested", "device", TrafficSourceScope.DEVICE_ACCOUNTING);
        var device = candidate("device", TrafficSourceScope.DEVICE_ACCOUNTING, requested, true, TrafficSourceStatus.ACTIVE, NOW);
        var aggregate = candidate("aggregate", TrafficSourceScope.NETWORK_TOTAL, domain("aggregate-domain", "aggregate", TrafficSourceScope.NETWORK_TOTAL), false, TrafficSourceStatus.ACTIVE, NOW);
        var decision = service.select(requested, List.of(device, aggregate), NOW, Duration.ofSeconds(30), NOW.plus(Duration.ofMinutes(1)));
        assertEquals("device", decision.selectedSourceId());
        assertTrue(decision.rejectedSources().stream().anyMatch(r -> r.sourceId().equals("aggregate")));
    }

    @Test
    void doesNotCombineOverlappingEligibleSources() {
        var requested = domain("requested", "first", TrafficSourceScope.NETWORK_TOTAL);
        var first = candidate("first", TrafficSourceScope.NETWORK_TOTAL, requested, false, TrafficSourceStatus.ACTIVE, NOW);
        var second = candidate("second", TrafficSourceScope.NETWORK_TOTAL, domain("second-domain", "second", TrafficSourceScope.NETWORK_TOTAL), false, TrafficSourceStatus.ACTIVE, NOW);
        var decision = service.select(requested, List.of(second, first), NOW, Duration.ofSeconds(30), NOW.plus(Duration.ofMinutes(1)));
        assertEquals("first", decision.selectedSourceId());
        assertEquals(1, decision.rejectedSources().stream().filter(r -> r.sourceId().equals("second")).count());
    }

    @Test
    void staleAndUnavailableSourcesAreRejected() {
        var requested = domain("requested", "stale", TrafficSourceScope.NETWORK_TOTAL);
        var stale = candidate("stale", TrafficSourceScope.NETWORK_TOTAL, requested, false, TrafficSourceStatus.ACTIVE, NOW.minus(Duration.ofMinutes(2)));
        var unavailable = candidate("down", TrafficSourceScope.NETWORK_TOTAL, domain("down-domain", "down", TrafficSourceScope.NETWORK_TOTAL), false, TrafficSourceStatus.UNAVAILABLE, NOW);
        var decision = service.select(requested, List.of(stale, unavailable), NOW, Duration.ofSeconds(30), NOW.plus(Duration.ofMinutes(1)));
        assertNull(decision.selectedSourceId());
        assertEquals(2, decision.rejectedSources().size());
    }

    @Test
    void sourceSelectionIsStableOnTieBySourceId() {
        var requested = domain("requested", "a", TrafficSourceScope.NETWORK_TOTAL);
        var a = candidate("a", TrafficSourceScope.NETWORK_TOTAL, requested, false, TrafficSourceStatus.ACTIVE, NOW);
        var b = candidate("b", TrafficSourceScope.NETWORK_TOTAL, domain("b-domain", "b", TrafficSourceScope.NETWORK_TOTAL), false, TrafficSourceStatus.ACTIVE, NOW);
        assertEquals("a", service.select(requested, List.of(b, a), NOW, Duration.ofSeconds(30), NOW.plus(Duration.ofMinutes(1))).selectedSourceId());
    }

    @Test
    void deviceDomainRejectsInterfaceOnlySource() {
        var requested = domain("requested", "interface", TrafficSourceScope.DEVICE_ACCOUNTING);
        var interfaceSource = candidate("interface", TrafficSourceScope.HOST_TRAFFIC, domain("interface-domain", "interface", TrafficSourceScope.HOST_TRAFFIC), false, TrafficSourceStatus.ACTIVE, NOW);
        var decision = service.select(requested, List.of(interfaceSource), NOW, Duration.ofSeconds(30), NOW.plus(Duration.ofMinutes(1)));
        assertNull(decision.selectedSourceId());
    }

    @Test
    void freshSourceCanRecoverAfterUnavailableSource() {
        var requested = domain("requested", "recovered", TrafficSourceScope.NETWORK_TOTAL);
        var recovered = candidate("recovered", TrafficSourceScope.NETWORK_TOTAL, requested, false, TrafficSourceStatus.ACTIVE, NOW);
        assertEquals("recovered", service.select(requested, List.of(recovered), NOW, Duration.ofSeconds(30), NOW.plus(Duration.ofMinutes(1))).selectedSourceId());
    }

    private static TrafficMeasurementDomain domain(String id, String sourceId, TrafficSourceScope scope) {
        return new TrafficMeasurementDomain(id, "home", "lan", sourceId, "gateway", List.of("192.0.2.0/24"),
                TrafficCounterDirection.BOTH, scope);
    }
    private static TrafficSourceSelectionCandidate candidate(String sourceId, TrafficSourceScope scope,
            TrafficMeasurementDomain domain, boolean perDevice, TrafficSourceStatus status, Instant latest) {
        var source = new TrafficSource(sourceId, TrafficSourceType.ROUTER_API, scope, sourceId, "test", null,
                new TrafficSourceCapabilities(perDevice, true, true, true, false));
        var health = new TrafficSourceHealth(sourceId, status, null, NOW, status == TrafficSourceStatus.ACTIVE ? NOW : null);
        return new TrafficSourceSelectionCandidate(new TrafficSourceState(source, health, NOW, NOW), domain, latest, perDevice);
    }
}
