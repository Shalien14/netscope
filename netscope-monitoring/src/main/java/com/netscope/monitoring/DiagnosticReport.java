package com.netscope.monitoring;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** Complete result of one deterministic Sentinel analysis. */
public record DiagnosticReport(
        String summary,
        List<DiagnosticFinding> findings,
        Instant generatedAt
) {
    public DiagnosticReport {
        if (summary == null || summary.isBlank()) {
            throw new IllegalArgumentException("summary must not be blank");
        }
        findings = List.copyOf(Objects.requireNonNull(findings, "findings"));
        if (findings.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException("findings must not contain null");
        }
        Set<String> ids = new HashSet<>();
        if (findings.stream().anyMatch(finding -> !ids.add(finding.id()))) {
            throw new IllegalArgumentException("finding ids must be unique within a report");
        }
        Objects.requireNonNull(generatedAt, "generatedAt");
    }

    public boolean hasFindings() {
        return !findings.isEmpty();
    }
}
