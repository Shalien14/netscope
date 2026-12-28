package com.netscope.monitoring;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MeasurementStatisticsTest {

    @Test
    void calculatesLatencyOnlyFromSuccessfulSamples() {
        var measurement = MeasurementStatistics.latency(
                "gateway", List.of(10.0, 20.0, 40.0), Instant.EPOCH).orElseThrow();

        assertEquals(10.0, measurement.minimumMillis());
        assertEquals(70.0 / 3.0, measurement.averageMillis(), 0.000001);
        assertEquals(40.0, measurement.maximumMillis());
        assertEquals(3, measurement.sampleCount());
    }

    @Test
    void emptyLatencySamplesProduceNoMeasurement() {
        assertTrue(MeasurementStatistics.latency("gateway", List.of(), Instant.EPOCH).isEmpty());
    }

    @Test
    void calculatesZeroPartialAndCompletePacketLoss() {
        var noLoss = MeasurementStatistics.packetLoss("gateway", 5, 0, Instant.EPOCH)
                .orElseThrow();
        var partialLoss = MeasurementStatistics.packetLoss("gateway", 3, 2, Instant.EPOCH)
                .orElseThrow();
        var completeLoss = MeasurementStatistics.packetLoss("gateway", 0, 5, Instant.EPOCH)
                .orElseThrow();

        assertEquals(0.0, noLoss.lossPercentage());
        assertEquals(40.0, partialLoss.lossPercentage());
        assertEquals(100.0, completeLoss.lossPercentage());
        assertTrue(MeasurementStatistics.packetLoss("gateway", 0, 0, Instant.EPOCH).isEmpty());
    }
}
