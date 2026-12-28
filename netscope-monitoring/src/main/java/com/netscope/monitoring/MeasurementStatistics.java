package com.netscope.monitoring;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public final class MeasurementStatistics {

    private MeasurementStatistics() {}

    public static Optional<LatencyMeasurement> latency(
            String target, List<Double> successfulSamples, Instant measuredAt) {
        if (successfulSamples.isEmpty()) {
            return Optional.empty();
        }
        double minimum = successfulSamples.stream().mapToDouble(Double::doubleValue)
                .min().orElseThrow();
        double average = successfulSamples.stream().mapToDouble(Double::doubleValue)
                .average().orElseThrow();
        double maximum = successfulSamples.stream().mapToDouble(Double::doubleValue)
                .max().orElseThrow();
        return Optional.of(new LatencyMeasurement(target, minimum, average, maximum,
                successfulSamples.size(), measuredAt));
    }

    public static Optional<PacketLossMeasurement> packetLoss(
            String target, int successfulProbes, int failedProbes, Instant measuredAt) {
        long total = (long) successfulProbes + failedProbes;
        if (total == 0) {
            return Optional.empty();
        }
        return Optional.of(new PacketLossMeasurement(target, Math.toIntExact(total),
                successfulProbes, failedProbes, failedProbes * 100.0 / total, measuredAt));
    }
}
