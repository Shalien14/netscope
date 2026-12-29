package com.netscope.traffic;

import java.util.Objects;

/** Unique-measurement traffic volume grouped by persisted attribution confidence. */
public record TrafficConfidenceBucket(
        String category,
        TrafficAttributionConfidence confidence,
        boolean unattributed,
        Long uploadBytes,
        Long downloadBytes,
        int measurementCount
) {
    public TrafficConfidenceBucket {
        if (category == null || category.isBlank()) throw new IllegalArgumentException("category must not be blank");
        if (uploadBytes == null && downloadBytes == null) {
            throw new IllegalArgumentException("bucket requires at least one direction");
        }
        if (measurementCount < 1) throw new IllegalArgumentException("measurementCount must be positive");
        if (unattributed != (confidence == TrafficAttributionConfidence.UNATTRIBUTED)) {
            throw new IllegalArgumentException("unattributed bucket must use UNATTRIBUTED confidence");
        }
    }
}
