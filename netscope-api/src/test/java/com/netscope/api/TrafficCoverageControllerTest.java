package com.netscope.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.netscope.traffic.NetworkAccountingCapabilityStatus;
import com.netscope.traffic.TrafficCoverageAssessment;
import com.netscope.traffic.TrafficCoverageStatus;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class TrafficCoverageControllerTest {
    @Test void coverageEndpointMapsExplicitUnsupportedStateAndGaps() {
        var runtime = mock(com.netscope.discovery.NetScopeRuntime.class);
        var now = Instant.parse("2026-01-01T00:00:00Z");
        when(runtime.trafficCoverageAssessment()).thenReturn(new TrafficCoverageAssessment(now,
                NetworkAccountingCapabilityStatus.UNSUPPORTED, TrafficCoverageStatus.UNSUPPORTED,
                List.of(), List.of(new com.netscope.traffic.TrafficCoverageGap(
                        com.netscope.traffic.TrafficCoverageGapReason.NO_PER_DEVICE_SOURCE, null, null,
                        "Only interface counters are available")), List.of()));

        var response = new TrafficController(runtime).coverage();

        assertEquals(NetworkAccountingCapabilityStatus.UNSUPPORTED, response.capabilityStatus());
        assertEquals(TrafficCoverageStatus.UNSUPPORTED, response.coverageStatus());
        assertEquals("Only interface counters are available", response.gaps().getFirst().detail());
    }
}
