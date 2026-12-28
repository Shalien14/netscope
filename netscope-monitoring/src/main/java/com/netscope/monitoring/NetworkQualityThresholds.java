package com.netscope.monitoring;

public record NetworkQualityThresholds(
        double goodLatencyMaximumMillis,
        double elevatedLatencyMaximumMillis,
        double goodPacketLossMaximumPercent,
        double degradedPacketLossMaximumPercent
) {

    public NetworkQualityThresholds {
        if (!Double.isFinite(goodLatencyMaximumMillis)
                || !Double.isFinite(elevatedLatencyMaximumMillis)
                || goodLatencyMaximumMillis <= 0
                || elevatedLatencyMaximumMillis <= goodLatencyMaximumMillis) {
            throw new IllegalArgumentException("latency thresholds must be positive and increasing");
        }
        if (!Double.isFinite(goodPacketLossMaximumPercent)
                || !Double.isFinite(degradedPacketLossMaximumPercent)
                || goodPacketLossMaximumPercent < 0
                || degradedPacketLossMaximumPercent <= goodPacketLossMaximumPercent
                || degradedPacketLossMaximumPercent > 100) {
            throw new IllegalArgumentException("packet-loss thresholds must be valid and increasing");
        }
    }

    public static NetworkQualityThresholds defaults() {
        return new NetworkQualityThresholds(50.0, 150.0, 1.0, 5.0);
    }
}
