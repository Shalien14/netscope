package com.netscope.monitoring;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/** One traceable fact used by a Sentinel diagnostic rule. */
public record DiagnosticEvidence(
        String source,
        String observation,
        Optional<Instant> observedAt
) {
    public DiagnosticEvidence(String source, String observation, Instant observedAt) {
        this(source, observation, Optional.of(Objects.requireNonNull(observedAt, "observedAt")));
    }

    public DiagnosticEvidence {
        if (source == null || source.isBlank()) {
            throw new IllegalArgumentException("source must not be blank");
        }
        if (observation == null || observation.isBlank()) {
            throw new IllegalArgumentException("observation must not be blank");
        }
        Objects.requireNonNull(observedAt, "observedAt");
    }
}
