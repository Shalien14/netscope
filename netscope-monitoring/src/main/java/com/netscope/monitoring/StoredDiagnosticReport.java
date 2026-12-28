package com.netscope.monitoring;

import java.util.Objects;

/** A diagnostic report together with its stable database identifier. */
public record StoredDiagnosticReport(long id, DiagnosticReport report) {
    public StoredDiagnosticReport {
        if (id <= 0) throw new IllegalArgumentException("id must be positive");
        Objects.requireNonNull(report, "report");
    }
}
