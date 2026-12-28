package com.netscope.monitoring;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

class NetworkQualityAnalyzerTest {

    private final NetworkQualityAnalyzer analyzer =
            new NetworkQualityAnalyzer(NetworkQualityThresholds.defaults());

    @Test
    void classifiesHealthyMeasurementsAsGood() {
        var assessment = analyzer.analyze(
                Optional.of(latency(25, 3)), Optional.empty(),
                Optional.of(loss(0, 5)), Optional.empty());

        assertEquals(NetworkQuality.GOOD, assessment.quality());
    }

    @Test
    void classifiesElevatedLatency() {
        var assessment = analyzer.analyze(
                Optional.empty(), Optional.of(latency(75, 3)),
                Optional.empty(), Optional.empty());

        assertEquals(NetworkQuality.ELEVATED, assessment.quality());
    }

    @Test
    void classifiesHighLatencyAsPoor() {
        var assessment = analyzer.analyze(
                Optional.of(latency(151, 3)), Optional.empty(),
                Optional.empty(), Optional.empty());

        assertEquals(NetworkQuality.POOR, assessment.quality());
    }

    @Test
    void classifiesDegradedAndPoorPacketLoss() {
        var degraded = analyzer.analyze(Optional.empty(), Optional.empty(),
                Optional.of(loss(3, 100)), Optional.empty());
        var poor = analyzer.analyze(Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.of(loss(6, 100)));

        assertEquals(NetworkQuality.ELEVATED, degraded.quality());
        assertEquals(NetworkQuality.POOR, poor.quality());
    }

    @Test
    void returnsUnknownWhenOnlySingleSampleMeasurementsExist() {
        var assessment = analyzer.analyze(
                Optional.of(latency(20, 1)), Optional.empty(),
                Optional.of(loss(0, 1)), Optional.empty());

        assertEquals(NetworkQuality.UNKNOWN, assessment.quality());
    }

    private LatencyMeasurement latency(double average, int count) {
        return new LatencyMeasurement("test", average, average, average, count, Instant.EPOCH);
    }

    private PacketLossMeasurement loss(int failed, int total) {
        return new PacketLossMeasurement("test", total, total - failed, failed,
                failed * 100.0 / total, Instant.EPOCH);
    }
}
