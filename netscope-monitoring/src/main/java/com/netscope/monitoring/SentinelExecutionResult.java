package com.netscope.monitoring;

import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;

/** Result of one analysis attempt, including a separately reported persistence failure. */
public record SentinelExecutionResult(
        Optional<DiagnosticReport> report,
        OptionalLong persistedReportId,
        Optional<String> error
) {
    public SentinelExecutionResult {
        Objects.requireNonNull(report, "report");
        Objects.requireNonNull(persistedReportId, "persistedReportId");
        Objects.requireNonNull(error, "error");
        if (persistedReportId.isPresent() && report.isEmpty()) {
            throw new IllegalArgumentException("persisted report requires a report");
        }
    }
}
