package com.netscope.monitoring;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/** Immutable, explainable diagnostic emitted by one Sentinel rule. */
public record DiagnosticFinding(
        String id,
        DiagnosticCategory category,
        DiagnosticSeverity severity,
        DiagnosticConfidence confidence,
        String title,
        String explanation,
        List<DiagnosticEvidence> supportingEvidence,
        String recommendedNextAction,
        Instant detectedAt
) {
    public DiagnosticFinding {
        if (id == null || id.isBlank()) throw new IllegalArgumentException("id must not be blank");
        Objects.requireNonNull(category, "category");
        Objects.requireNonNull(severity, "severity");
        Objects.requireNonNull(confidence, "confidence");
        if (title == null || title.isBlank()) throw new IllegalArgumentException("title must not be blank");
        if (explanation == null || explanation.isBlank()) {
            throw new IllegalArgumentException("explanation must not be blank");
        }
        supportingEvidence = List.copyOf(Objects.requireNonNull(
                supportingEvidence, "supportingEvidence"));
        if (supportingEvidence.isEmpty()) {
            throw new IllegalArgumentException("supportingEvidence must not be empty");
        }
        if (supportingEvidence.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException("supportingEvidence must not contain null");
        }
        if (recommendedNextAction == null || recommendedNextAction.isBlank()) {
            throw new IllegalArgumentException("recommendedNextAction must not be blank");
        }
        Objects.requireNonNull(detectedAt, "detectedAt");
    }
}
