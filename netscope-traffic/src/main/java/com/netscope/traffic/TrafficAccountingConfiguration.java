package com.netscope.traffic;

import java.time.Duration;
import java.util.Objects;

/** Tuning for deterministic delta, gap, staleness, and retention decisions. */
public record TrafficAccountingConfiguration(
        Duration expectedInterval,
        double maxGapFactor,
        Duration rawIntervalRetention,
        Duration staleAfter,
        double maxPlausibleBytesPerSecond
) {
    public static final double DEFAULT_MAX_GAP_FACTOR = 2.5;
    public static final double DEFAULT_MAX_PLAUSIBLE_BYTES_PER_SECOND = 12_500_000_000.0;

    public TrafficAccountingConfiguration {
        Objects.requireNonNull(expectedInterval, "expectedInterval");
        if (expectedInterval.isZero() || expectedInterval.isNegative()) {
            throw new IllegalArgumentException("expectedInterval must be positive");
        }
        if (!(maxGapFactor > 1.0)) throw new IllegalArgumentException("maxGapFactor must be greater than 1");
        Objects.requireNonNull(rawIntervalRetention, "rawIntervalRetention");
        if (rawIntervalRetention.isZero() || rawIntervalRetention.isNegative()) {
            throw new IllegalArgumentException("rawIntervalRetention must be positive");
        }
        Objects.requireNonNull(staleAfter, "staleAfter");
        if (staleAfter.isNegative()) throw new IllegalArgumentException("staleAfter must not be negative");
        if (!(maxPlausibleBytesPerSecond > 0)) {
            throw new IllegalArgumentException("maxPlausibleBytesPerSecond must be positive");
        }
    }

    public static TrafficAccountingConfiguration defaults(Duration interval) {
        return new TrafficAccountingConfiguration(
                interval, DEFAULT_MAX_GAP_FACTOR, Duration.ofDays(7),
                interval.multipliedBy(3), DEFAULT_MAX_PLAUSIBLE_BYTES_PER_SECOND);
    }
}
