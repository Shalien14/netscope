package com.netscope.monitoring;

import java.util.Objects;

/** Component measurements and combined assessment for one completed check. */
public record NetworkHealthReport(
        NetworkHealthSnapshot snapshot,
        NetworkHealthAssessment assessment
) {
    public NetworkHealthReport {
        Objects.requireNonNull(snapshot, "snapshot");
        Objects.requireNonNull(assessment, "assessment");
    }
}
