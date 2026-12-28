package com.netscope.monitoring;

import java.util.Objects;

/** A health snapshot and its assessment as stored in history. */
public record StoredNetworkHealthSnapshot(
        long id,
        NetworkHealthSnapshot snapshot,
        NetworkHealthAssessment assessment
) {
    public StoredNetworkHealthSnapshot {
        if (id < 1) {
            throw new IllegalArgumentException("id must be positive");
        }
        Objects.requireNonNull(snapshot, "snapshot");
        Objects.requireNonNull(assessment, "assessment");
    }
}
