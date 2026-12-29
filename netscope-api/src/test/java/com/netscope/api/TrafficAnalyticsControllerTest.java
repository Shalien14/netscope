package com.netscope.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.netscope.discovery.NetScopeRuntime;
import com.netscope.traffic.TrafficConfidenceDistribution;
import com.netscope.traffic.TrafficConfidenceBucket;
import com.netscope.traffic.TrafficAttributionConfidence;
import com.netscope.traffic.TrafficPeriod;
import com.netscope.traffic.TrafficPeriodComparison;
import com.netscope.traffic.TrafficComparisonService;
import com.netscope.traffic.TrafficComparisonWindows;
import com.netscope.traffic.TrafficComparisonScope;
import com.netscope.traffic.TrafficMeasurementScope;
import com.netscope.traffic.TrafficAggregate;
import com.netscope.traffic.TrafficQueryService;
import com.netscope.traffic.TrafficTimeWindow;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class TrafficAnalyticsControllerTest {
    private static final Instant NOW = Instant.parse("2026-01-07T12:00:00Z");

    @Test
    void mapsComparisonWindowsDeltasAndConfidenceBuckets() {
        var runtime = mock(NetScopeRuntime.class);
        var query = mock(TrafficQueryService.class);
        var current = new TrafficAggregate(20L, 10L, 1, NOW);
        var previous = new TrafficAggregate(10L, 20L, 1, NOW.minusSeconds(86400));
        var scope = new TrafficComparisonScope(TrafficMeasurementScope.NETWORK_TOTAL, true, true,
                current, previous, 10L, -10L, 100.0, -50.0, "comparable");
        var windows = new TrafficComparisonWindows(new TrafficTimeWindow(NOW.minusSeconds(3600), NOW),
                new TrafficTimeWindow(NOW.minusSeconds(90000), NOW.minusSeconds(86400)), "Z");
        when(runtime.trafficQueryService()).thenReturn(query);
        when(query.comparison(TrafficPeriod.DAY)).thenReturn(new TrafficPeriodComparison(NOW,
                TrafficPeriod.DAY, windows, List.of(scope)));
        when(query.confidenceDistribution(TrafficPeriod.DAY)).thenReturn(new TrafficConfidenceDistribution(
                NOW, TrafficPeriod.DAY, windows.current(), true, "measured", List.of(
                new TrafficConfidenceBucket("VERIFIED", TrafficAttributionConfidence.VERIFIED, false,
                        20L, 10L, 1),
                new TrafficConfidenceBucket("UNATTRIBUTED", TrafficAttributionConfidence.UNATTRIBUTED, true,
                        5L, 2L, 1))));

        var controller = new TrafficController(runtime);
        var comparison = controller.comparison("day");
        var distribution = controller.confidenceDistribution("day");

        assertEquals("Z", comparison.timezone());
        assertEquals(10L, comparison.scopes().getFirst().uploadDifference());
        assertEquals("UNATTRIBUTED", distribution.buckets().get(1).category());
        assertEquals(2, distribution.buckets().size());
    }

    @Test
    void validatesComparisonPeriodThroughExistingPeriodParser() {
        var runtime = mock(NetScopeRuntime.class);
        var query = mock(TrafficQueryService.class);
        when(runtime.trafficQueryService()).thenReturn(query);
        when(query.comparison(TrafficPeriod.TOTAL)).thenThrow(new IllegalArgumentException("period must be day, week, or month"));
        assertThrows(IllegalArgumentException.class,
                () -> new TrafficController(runtime).comparison("total"));
    }
}
