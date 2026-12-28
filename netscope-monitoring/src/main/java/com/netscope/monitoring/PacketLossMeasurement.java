package com.netscope.monitoring;

import java.time.Instant;
import java.util.Objects;

public record PacketLossMeasurement(
        String target,
        int totalProbes,
        int successfulProbes,
        int failedProbes,
        double lossPercentage,
        Instant measuredAt
) {

    public PacketLossMeasurement {
        if (target == null || target.isBlank()) {
            throw new IllegalArgumentException("target must not be blank");
        }
        if (totalProbes < 1 || successfulProbes < 0 || failedProbes < 0
                || (long) successfulProbes + failedProbes != totalProbes) {
            throw new IllegalArgumentException("probe counts must be nonnegative and sum to totalProbes");
        }
        if (!Double.isFinite(lossPercentage) || lossPercentage < 0 || lossPercentage > 100) {
            throw new IllegalArgumentException("lossPercentage must be between 0 and 100");
        }
        double expectedLoss = failedProbes * 100.0 / totalProbes;
        if (Math.abs(expectedLoss - lossPercentage) > 0.000001) {
            throw new IllegalArgumentException("lossPercentage must match the probe counts");
        }
        Objects.requireNonNull(measuredAt, "measuredAt");
    }
}
