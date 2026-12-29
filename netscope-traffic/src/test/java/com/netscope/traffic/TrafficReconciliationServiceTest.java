package com.netscope.traffic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class TrafficReconciliationServiceTest {
    private static final Instant FROM = Instant.parse("2026-01-01T00:00:00Z");
    private static final Instant TO = Instant.parse("2026-01-02T00:00:00Z");
    private static final Instant NOW = Instant.parse("2026-01-02T00:00:00Z");

    @Test
    void reconcilesCompatibleAggregateAndDeviceDomainsWithoutRedistributingUnattributedTraffic() {
        var aggregateDomain = domain("network", "router-total", TrafficSourceScope.NETWORK_TOTAL);
        var deviceDomain = domain("devices", "router-devices", TrafficSourceScope.DEVICE_ACCOUNTING);
        var repository = new FakeQueryRepository(
                new TrafficAggregate(1_000L, 500L, 2, NOW),
                new TrafficAggregate(700L, 300L, 2, NOW),
                new TrafficAggregate(100L, 50L, 1, NOW));

        var result = new TrafficReconciliationService(repository,
                new FakeDomainRepository(List.of(aggregateDomain, deviceDomain)))
                .reconcile(null, FROM, TO, NOW);

        assertEquals(true, result.comparable());
        assertEquals(200L, result.uploadDifference());
        assertEquals(150L, result.downloadDifference());
        assertEquals(0.7666666666666667, result.measuredCoverage(), 0.0000001);
        assertEquals(List.of("router-devices", "router-total"), result.sourceIds());
    }

    @Test
    void refusesToCompareWhenPerDeviceDomainDoesNotMatchAggregateContext() {
        var aggregateDomain = domain("network", "router-total", TrafficSourceScope.NETWORK_TOTAL);
        var differentSegment = new TrafficMeasurementDomain("devices", "home", "guest", "router-devices",
                "gateway", List.of("192.0.2.0/24"), TrafficCounterDirection.BOTH,
                TrafficSourceScope.DEVICE_ACCOUNTING);

        var result = new TrafficReconciliationService(
                new FakeQueryRepository(new TrafficAggregate(100L, 50L, 1, NOW),
                        new TrafficAggregate(100L, 50L, 1, NOW), TrafficAggregate.empty()),
                new FakeDomainRepository(List.of(aggregateDomain, differentSegment)))
                .reconcile("network", FROM, TO, NOW);

        assertFalse(result.comparable());
        assertNull(result.uploadDifference());
        assertEquals("No compatible per-device domain exists for the selected aggregate domain.",
                result.detail());
    }

    @Test
    void reportsMissingAggregateAsNonComparableInsteadOfInventingCoverage() {
        var deviceDomain = domain("devices", "router-devices", TrafficSourceScope.DEVICE_ACCOUNTING);

        var result = new TrafficReconciliationService(
                new FakeQueryRepository(TrafficAggregate.empty(), TrafficAggregate.empty(), TrafficAggregate.empty()),
                new FakeDomainRepository(List.of(deviceDomain)))
                .reconcile(null, FROM, TO, NOW);

        assertFalse(result.comparable());
        assertNull(result.measuredCoverage());
        assertEquals("No compatible configured NETWORK_TOTAL domain exists for reconciliation.", result.detail());
    }

    @Test
    void refusesAmbiguousAggregateDomainsInsteadOfCombiningSources() {
        var first = domain("network-a", "router-total-a", TrafficSourceScope.NETWORK_TOTAL);
        var second = domain("network-b", "router-total-b", TrafficSourceScope.NETWORK_TOTAL);
        var device = domain("devices", "router-devices", TrafficSourceScope.DEVICE_ACCOUNTING);
        var result = new TrafficReconciliationService(
                new FakeQueryRepository(new TrafficAggregate(100L, 50L, 1, NOW),
                        new TrafficAggregate(100L, 50L, 1, NOW), TrafficAggregate.empty()),
                new FakeDomainRepository(List.of(first, second, device)))
                .reconcile(null, FROM, TO, NOW);
        assertFalse(result.comparable());
        assertEquals("Multiple NETWORK_TOTAL domains match; authoritative reconciliation is ambiguous.", result.detail());
    }

    private static TrafficMeasurementDomain domain(String id, String sourceId, TrafficSourceScope scope) {
        return new TrafficMeasurementDomain(id, "home", "lan", sourceId, "gateway",
                List.of("192.0.2.0/24"), TrafficCounterDirection.BOTH, scope);
    }

    private static final class FakeDomainRepository implements TrafficMeasurementDomainRepository {
        private final List<TrafficMeasurementDomain> domains;

        private FakeDomainRepository(List<TrafficMeasurementDomain> domains) {
            this.domains = domains;
        }

        @Override
        public void replaceAll(List<TrafficMeasurementDomain> domains) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<TrafficMeasurementDomain> findAll() {
            return domains;
        }
    }

    private static final class FakeQueryRepository implements TrafficQueryRepository {
        private final TrafficAggregate networkTotal;
        private final TrafficAggregate device;
        private final TrafficAggregate unattributed;

        private FakeQueryRepository(TrafficAggregate networkTotal, TrafficAggregate device,
                                    TrafficAggregate unattributed) {
            this.networkTotal = networkTotal;
            this.device = device;
            this.unattributed = unattributed;
        }

        @Override
        public List<TrafficSourceState> findSourceStates() { return List.of(); }
        @Override
        public Set<UUID> findKnownDeviceIds() { return Set.of(); }
        @Override
        public TrafficAggregate aggregateScope(TrafficMeasurementScope scope, Instant fromInclusive,
                                               Instant toInclusive) {
            return scope == TrafficMeasurementScope.NETWORK_TOTAL ? networkTotal : device;
        }
        @Override
        public TrafficAggregate aggregateScopeForSource(TrafficMeasurementScope scope, String sourceId,
                                                        Instant fromInclusive, Instant toInclusive) {
            return scope == TrafficMeasurementScope.NETWORK_TOTAL ? networkTotal : device;
        }
        @Override
        public TrafficAggregate aggregateDevice(UUID deviceId, Instant fromInclusive, Instant toInclusive) {
            return device;
        }
        @Override
        public TrafficAggregate aggregateUnattributed(Instant fromInclusive, Instant toInclusive) {
            return unattributed;
        }
        @Override
        public TrafficAggregate aggregateUnattributedForSource(String sourceId, Instant fromInclusive,
                                                               Instant toInclusive) { return unattributed; }
        @Override
        public List<TrafficDeviceUsage> findDeviceUsage(Instant fromInclusive, Instant toInclusive,
                                                        DeviceUsageSort sort, int limit) { return List.of(); }
        @Override
        public Optional<TrafficDeviceUsage> findDeviceUsageForDevice(UUID deviceId, Instant fromInclusive,
                                                                      Instant toInclusive) { return Optional.empty(); }
        @Override
        public List<TrafficUnattributedBreakdown> findUnattributedBreakdown(Instant fromInclusive,
                Instant toInclusive, UnattributedBreakdownDimension dimension) { return List.of(); }
        @Override
        public List<TrafficRollupBucket> findHourlyRollups(TrafficMeasurementScope scope, UUID deviceId,
                Instant fromInclusive, Instant toExclusive) { return List.of(); }
        @Override
        public List<TrafficIntervalMeasurement> findLatestMeasurements() { return List.of(); }
    }
}
