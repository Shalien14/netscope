package com.netscope.monitoring;

import java.time.Duration;
import java.util.Objects;

/** Freshness policy used when Sentinel decides whether evidence can support a current diagnosis. */
public record SentinelConfiguration(Duration maximumEvidenceAge) {

    public SentinelConfiguration {
        Objects.requireNonNull(maximumEvidenceAge, "maximumEvidenceAge");
        if (maximumEvidenceAge.isZero() || maximumEvidenceAge.isNegative()) {
            throw new IllegalArgumentException("maximumEvidenceAge must be positive");
        }
    }

    public static SentinelConfiguration defaults() {
        return new SentinelConfiguration(Duration.ofMinutes(5));
    }
}
