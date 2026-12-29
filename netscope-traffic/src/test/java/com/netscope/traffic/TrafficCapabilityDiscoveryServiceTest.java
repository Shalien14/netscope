package com.netscope.traffic;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class TrafficCapabilityDiscoveryServiceTest {
    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");
    private final TrafficCapabilityDiscoveryService service = new TrafficCapabilityDiscoveryService();

    @Test void noConfiguredDomainIsUnconfiguredAndNotMeasured() {
        var result = service.assess(List.of(), List.of(), Set.of(), NOW, Duration.ofSeconds(30));
        assertEquals(NetworkAccountingCapabilityStatus.UNCONFIGURED, result.capabilityStatus());
        assertEquals(TrafficCoverageStatus.UNCONFIGURED, result.coverageStatus());
        assertTrue(result.domains().isEmpty());
    }

    @Test void interfaceOnlySourceIsUnsupportedForPerDeviceAccounting() {
        var result = service.assess(List.of(state(false, TrafficSourceScope.HOST_TRAFFIC, TrafficSourceStatus.ACTIVE)),
                List.of(domain("host", "192.168.1.0/24")), Set.of("lan"), NOW, Duration.ofSeconds(30));
        assertEquals(NetworkAccountingCapabilityStatus.UNSUPPORTED, result.capabilityStatus());
        assertTrue(result.gaps().stream().anyMatch(g -> g.reason() == TrafficCoverageGapReason.INTERFACE_COUNTERS_ONLY));
    }

    @Test void activeReliableSourceWithAllExpectedSegmentsIsSupported() {
        var result = service.assess(List.of(state(true, TrafficSourceScope.DEVICE_ACCOUNTING, TrafficSourceStatus.ACTIVE)),
                List.of(domain("lan", "192.168.1.0/24")), Set.of("lan"), NOW, Duration.ofSeconds(30));
        assertEquals(NetworkAccountingCapabilityStatus.SUPPORTED, result.capabilityStatus());
        assertEquals(TrafficCoverageStatus.COMPLETE, result.coverageStatus());
    }

    @Test void uncoveredSegmentAndNatProducePartialCoverage() {
        var natDomain = new TrafficMeasurementDomain("lan-domain", "home", "lan", "source", "gateway",
                List.of("192.168.1.0/24"), TrafficCounterDirection.BOTH, TrafficSourceScope.DEVICE_ACCOUNTING, true, true);
        var result = service.assess(List.of(state(true, TrafficSourceScope.DEVICE_ACCOUNTING, TrafficSourceStatus.ACTIVE)),
                List.of(natDomain), Set.of("lan", "cellular"), NOW, Duration.ofSeconds(30));
        assertEquals(NetworkAccountingCapabilityStatus.PARTIAL, result.capabilityStatus());
        assertTrue(result.gaps().stream().anyMatch(g -> g.reason() == TrafficCoverageGapReason.DOWNSTREAM_HIDDEN_BEHIND_NAT));
        assertTrue(result.gaps().stream().anyMatch(g -> g.reason() == TrafficCoverageGapReason.SEGMENT_NOT_MONITORED));
    }

    @Test void staleDeviceSourceIsTemporarilyUnavailable() {
        var result = service.assess(List.of(state(true, TrafficSourceScope.DEVICE_ACCOUNTING, TrafficSourceStatus.UNAVAILABLE)),
                List.of(domain("lan", "192.168.1.0/24")), Set.of("lan"), NOW, Duration.ofSeconds(30));
        assertEquals(NetworkAccountingCapabilityStatus.UNAVAILABLE, result.capabilityStatus());
        assertEquals(TrafficCoverageStatus.TEMPORARILY_UNAVAILABLE, result.coverageStatus());
    }

    @Test void unrelatedUnavailableSourceDoesNotChangeActiveConfiguredCoverage() {
        var active = stateWithId("configured", true, TrafficSourceScope.DEVICE_ACCOUNTING, TrafficSourceStatus.ACTIVE,
                NOW, NOW);
        var unavailable = stateWithId("unrelated", true, TrafficSourceScope.DEVICE_ACCOUNTING, TrafficSourceStatus.UNAVAILABLE,
                NOW, null);
        var result = service.assess(List.of(active, unavailable), List.of(domainForSource("configured", "192.168.1.0/24")),
                Set.of("lan"), NOW, Duration.ofSeconds(30));
        assertEquals(TrafficCoverageStatus.COMPLETE, result.coverageStatus());
        assertEquals(NetworkAccountingCapabilityStatus.SUPPORTED, result.capabilityStatus());
    }

    @Test void unavailableConfiguredSourceIsTemporarilyUnavailable() {
        var unavailable = stateWithId("configured", true, TrafficSourceScope.DEVICE_ACCOUNTING, TrafficSourceStatus.UNAVAILABLE,
                NOW, null);
        var unrelated = stateWithId("unrelated", true, TrafficSourceScope.DEVICE_ACCOUNTING, TrafficSourceStatus.ACTIVE,
                NOW, NOW);
        var result = service.assess(List.of(unavailable, unrelated), List.of(domainForSource("configured", "192.168.1.0/24")),
                Set.of("lan"), NOW, Duration.ofSeconds(30));
        assertEquals(TrafficCoverageStatus.TEMPORARILY_UNAVAILABLE, result.coverageStatus());
        assertEquals(NetworkAccountingCapabilityStatus.UNAVAILABLE, result.capabilityStatus());
    }

    @Test void missingConfiguredSourceDoesNotInheritUnrelatedUnavailableStatus() {
        var unrelated = stateWithId("unrelated", true, TrafficSourceScope.DEVICE_ACCOUNTING, TrafficSourceStatus.UNAVAILABLE,
                NOW, null);
        var result = service.assess(List.of(unrelated), List.of(domainForSource("missing", "192.168.1.0/24")),
                Set.of("lan"), NOW, Duration.ofSeconds(30));
        assertEquals(TrafficCoverageStatus.PARTIAL, result.coverageStatus());
        assertEquals(NetworkAccountingCapabilityStatus.PARTIAL, result.capabilityStatus());
        assertTrue(result.gaps().stream().anyMatch(g -> g.reason() == TrafficCoverageGapReason.SOURCE_NOT_CONFIGURED));
    }

    @Test void futureEvidenceTimestampIsNotFresh() {
        var future = NOW.plusSeconds(1);
        var state = stateWithId("configured", true, TrafficSourceScope.DEVICE_ACCOUNTING, TrafficSourceStatus.ACTIVE,
                future, future);
        var result = service.assess(List.of(state), List.of(domainForSource("configured", "192.168.1.0/24")),
                Set.of("lan"), NOW, Duration.ofSeconds(30));
        assertEquals(TrafficCoverageStatus.TEMPORARILY_UNAVAILABLE, result.coverageStatus());
        assertTrue(result.gaps().stream().anyMatch(g -> g.reason() == TrafficCoverageGapReason.SOURCE_STALE));
    }

    @Test void overlapDetectionIsDeterministicAndKeepsDisjointNetworksSeparate() {
        var left = domain("a", "192.168.1.0/24");
        var overlap = new TrafficMeasurementDomain("b", "home", "lan", "other", "router2",
                List.of("192.168.1.128/25"), TrafficCounterDirection.BOTH, TrafficSourceScope.NETWORK_TOTAL);
        var disjoint = new TrafficMeasurementDomain("c", "home", "cellular", "lte", "4g-router",
                List.of("10.0.0.0/24"), TrafficCounterDirection.BOTH, TrafficSourceScope.NETWORK_TOTAL);
        var overlaps = service.detectOverlaps(List.of(left, overlap, disjoint));
        assertEquals(1, overlaps.size());
        assertEquals("a", overlaps.getFirst().firstDomainId());
        assertEquals("b", overlaps.getFirst().secondDomainId());
    }

    @Test void domainValidatesNumericCidrsAndNormalizesScopes() {
        assertThrows(IllegalArgumentException.class, () -> domain("bad", "router.local/24"));
        assertEquals(List.of("192.168.1.0/24"), domain("good", "192.168.1.0/24").addressScopes());
    }

    private static TrafficMeasurementDomain domain(String id, String cidr) {
        return new TrafficMeasurementDomain(id, "home", "lan", "source", "gateway", List.of(cidr),
                TrafficCounterDirection.BOTH, TrafficSourceScope.DEVICE_ACCOUNTING);
    }
    private static TrafficMeasurementDomain domainForSource(String sourceId, String cidr) {
        return new TrafficMeasurementDomain(sourceId + "-domain", "home", "lan", sourceId, "gateway", List.of(cidr),
                TrafficCounterDirection.BOTH, TrafficSourceScope.DEVICE_ACCOUNTING);
    }
    private static TrafficSourceState state(boolean perDevice, TrafficSourceScope scope, TrafficSourceStatus status) {
        return stateWithId("source", perDevice, scope, status, NOW,
                status == TrafficSourceStatus.ACTIVE ? NOW : null);
    }
    private static TrafficSourceState stateWithId(String id, boolean perDevice, TrafficSourceScope scope,
            TrafficSourceStatus status, Instant lastAttemptAt, Instant lastSuccessAt) {
        var source = new TrafficSource(id, TrafficSourceType.ROUTER_API, scope, "Router", "test", null,
                new TrafficSourceCapabilities(perDevice, true, true, true, false));
        var health = new TrafficSourceHealth(id, status, null, lastAttemptAt, lastSuccessAt);
        return new TrafficSourceState(source, health, lastAttemptAt, lastAttemptAt);
    }
}
