package com.netscope.monitoring;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/** Explainable overall assessment for one network health snapshot. */
public record NetworkHealthAssessment(
        HealthStatus status,
        String summary,
        List<String> conditions,
        List<String> contributingMeasurements,
        Instant assessedAt
) {
    public NetworkHealthAssessment {
        Objects.requireNonNull(status, "status");
        if (summary == null || summary.isBlank()) {
            throw new IllegalArgumentException("summary must not be blank");
        }
        conditions = List.copyOf(Objects.requireNonNull(conditions, "conditions"));
        contributingMeasurements = List.copyOf(Objects.requireNonNull(
                contributingMeasurements, "contributingMeasurements"));
        if (conditions.stream().anyMatch(Objects::isNull)
                || contributingMeasurements.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException("assessment lists must not contain null");
        }
        Objects.requireNonNull(assessedAt, "assessedAt");
    }
}
