package com.netscope.monitoring;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class NetworkHealthModelsTest {

    private final Instant measuredAt = Instant.parse("2026-01-01T00:00:00Z");

    @Test
    void constructsValidLatencyMeasurement() {
        LatencyMeasurement measurement = new LatencyMeasurement(
                "127.0.0.1", 1.0, 2.0, 3.0, 3, measuredAt);

        assertEquals(3, measurement.sampleCount());
    }

    @Test
    void rejectsInvalidLatencyValuesAndSampleCounts() {
        assertThrows(IllegalArgumentException.class,
                () -> new LatencyMeasurement("target", -1, 0, 1, 1, measuredAt));
        assertThrows(IllegalArgumentException.class,
                () -> new LatencyMeasurement("target", 0, 2, 1, 1, measuredAt));
        assertThrows(IllegalArgumentException.class,
                () -> new LatencyMeasurement("target", 0, 0, 0, 0, measuredAt));
    }

    @Test
    void constructsValidPacketLossMeasurement() {
        PacketLossMeasurement measurement = new PacketLossMeasurement(
                "target", 4, 3, 1, 25.0, measuredAt);

        assertEquals(25.0, measurement.lossPercentage());
    }

    @Test
    void rejectsInconsistentPacketLossCountsAndPercentage() {
        assertThrows(IllegalArgumentException.class,
                () -> new PacketLossMeasurement("target", 4, 3, 0, 25.0, measuredAt));
        assertThrows(IllegalArgumentException.class,
                () -> new PacketLossMeasurement("target", 4, 3, 1, 20.0, measuredAt));
        assertThrows(IllegalArgumentException.class,
                () -> new PacketLossMeasurement("target", 4, 3, 1, 101.0, measuredAt));
    }

    @Test
    void snapshotRepresentsMissingMeasurementsExplicitly() {
        NetworkHealthSnapshot snapshot = new NetworkHealthSnapshot(
                HealthStatus.UNKNOWN, HealthStatus.UNAVAILABLE,
                Optional.empty(), Optional.empty(), measuredAt);

        assertEquals(Optional.empty(), snapshot.gatewayLatency());
        assertEquals(Optional.empty(), snapshot.internetLatency());
        assertEquals(measuredAt, snapshot.measuredAt());
    }
}
