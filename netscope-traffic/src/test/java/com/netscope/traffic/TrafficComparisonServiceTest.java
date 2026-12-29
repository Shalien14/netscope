package com.netscope.traffic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class TrafficComparisonServiceTest {
    private static final Instant NOW = Instant.parse("2026-01-07T12:34:56Z");
    private static final UUID DEVICE = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private final Instant currentStart = Instant.parse("2026-01-07T00:00:00Z");
    private final Instant previousStart = Instant.parse("2026-01-06T00:00:00Z");

    @Test
    void usesEquivalentElapsedDayWindowsInUtc() {
        var windows = TrafficComparisonService.windows(TrafficPeriod.DAY, NOW);

        assertEquals(currentStart, windows.current().fromInclusive());
        assertEquals(NOW, windows.current().toInclusive());
        assertEquals(previousStart, windows.previous().fromInclusive());
        assertEquals(Instant.parse("2026-01-06T12:34:56Z"), windows.previous().toInclusive());
        assertEquals("Z", windows.timezone());
    }

    @Test
    void usesMondayAndMonthCalendarBoundaries() {
        Instant monthNow = Instant.parse("2026-03-18T08:00:00Z");
        var week = TrafficComparisonService.windows(TrafficPeriod.WEEK, monthNow);
        var month = TrafficComparisonService.windows(TrafficPeriod.MONTH, monthNow);

        assertEquals(Instant.parse("2026-03-16T00:00:00Z"), week.current().fromInclusive());
        assertEquals(Instant.parse("2026-03-09T00:00:00Z"), week.previous().fromInclusive());
        assertEquals(Instant.parse("2026-03-01T00:00:00Z"), month.current().fromInclusive());
        assertEquals(Instant.parse("2026-02-01T00:00:00Z"), month.previous().fromInclusive());
    }

    @Test
    void calculatesPositiveNegativeAndZeroPreviousPeriodChanges() {
        var repository = new FakeQueryRepository(Map.of(
                currentStart, new TrafficAggregate(150L, 50L, 1, NOW),
                previousStart, new TrafficAggregate(100L, 100L, 1, previousStart)));
        var result = service(repository).compare(TrafficPeriod.DAY).scopes().stream()
                .filter(scope -> scope.scope() == TrafficMeasurementScope.NETWORK_TOTAL).findFirst().orElseThrow();

        assertEquals(50L, result.uploadDifference());
        assertEquals(-50L, result.downloadDifference());
        assertEquals(50.0, result.uploadPercentageChange());
        assertEquals(-50.0, result.downloadPercentageChange());

        var zeroPrevious = new FakeQueryRepository(Map.of(
                currentStart, new TrafficAggregate(10L, 20L, 1, NOW),
                previousStart, new TrafficAggregate(0L, 0L, 1, previousStart)));
        var zeroResult = service(zeroPrevious).compare(TrafficPeriod.DAY).scopes().stream()
                .filter(scope -> scope.scope() == TrafficMeasurementScope.NETWORK_TOTAL).findFirst().orElseThrow();
        assertEquals(10L, zeroResult.uploadDifference());
        assertEquals(20L, zeroResult.downloadDifference());
        assertNull(zeroResult.uploadPercentageChange());
        assertNull(zeroResult.downloadPercentageChange());
    }

    @Test
    void doesNotInventChangesWhenHistoricalDataIsMissing() {
        var repository = new FakeQueryRepository(Map.of(
                currentStart, new TrafficAggregate(10L, 20L, 1, NOW),
                previousStart, TrafficAggregate.empty()));
        var result = service(repository).compare(TrafficPeriod.DAY).scopes().stream()
                .filter(scope -> scope.scope() == TrafficMeasurementScope.NETWORK_TOTAL).findFirst().orElseThrow();

        assertTrueAvailable(result);
        assertFalse(result.previousAvailable());
        assertNull(result.uploadDifference());
        assertNull(result.downloadDifference());
        assertEquals("Comparison is unavailable because one or both periods contain no measured data.", result.detail());
    }

    @Test
    void rejectsTotalBecauseItHasNoEquivalentPreviousWindow() {
        assertThrows(IllegalArgumentException.class, () -> service(new FakeQueryRepository(Map.of()))
                .compare(TrafficPeriod.TOTAL));
    }

    private TrafficComparisonService service(FakeQueryRepository repository) {
        return new TrafficComparisonService(repository, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static void assertTrueAvailable(TrafficComparisonScope scope) {
        if (!scope.currentAvailable()) throw new AssertionError("current period should be available");
    }

    private static final class FakeQueryRepository implements TrafficQueryRepository {
        private final Map<Instant, TrafficAggregate> values;

        private FakeQueryRepository(Map<Instant, TrafficAggregate> values) {
            this.values = values;
        }

        @Override public List<TrafficSourceState> findSourceStates() { return List.of(); }
        @Override public Set<UUID> findKnownDeviceIds() { return Set.of(DEVICE); }
        @Override public TrafficAggregate aggregateScope(TrafficMeasurementScope scope, Instant from, Instant to) {
            return values.getOrDefault(from, TrafficAggregate.empty());
        }
        @Override public TrafficAggregate aggregateScopeForSource(TrafficMeasurementScope scope, String sourceId,
                Instant from, Instant to) { return values.getOrDefault(from, TrafficAggregate.empty()); }
        @Override public TrafficAggregate aggregateDevice(UUID deviceId, Instant from, Instant to) {
            return values.getOrDefault(from, TrafficAggregate.empty());
        }
        @Override public TrafficAggregate aggregateUnattributed(Instant from, Instant to) {
            return values.getOrDefault(from, TrafficAggregate.empty());
        }
        @Override public TrafficAggregate aggregateUnattributedForSource(String sourceId, Instant from, Instant to) {
            return values.getOrDefault(from, TrafficAggregate.empty());
        }
        @Override public List<TrafficDeviceUsage> findDeviceUsage(Instant from, Instant to,
                DeviceUsageSort sort, int limit) { return List.of(); }
        @Override public Optional<TrafficDeviceUsage> findDeviceUsageForDevice(UUID deviceId, Instant from,
                Instant to) { return Optional.empty(); }
        @Override public List<TrafficUnattributedBreakdown> findUnattributedBreakdown(Instant from, Instant to,
                UnattributedBreakdownDimension dimension) { return List.of(); }
        @Override public List<TrafficRollupBucket> findHourlyRollups(TrafficMeasurementScope scope, UUID deviceId,
                Instant from, Instant to) { return List.of(); }
        @Override public List<TrafficIntervalMeasurement> findLatestMeasurements() { return List.of(); }
    }
}
