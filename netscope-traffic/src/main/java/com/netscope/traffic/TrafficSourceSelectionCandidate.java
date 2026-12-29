package com.netscope.traffic;

import java.time.Instant;
import java.util.Objects;

/** Runtime selection input; raw source measurements remain untouched. */
public record TrafficSourceSelectionCandidate(
        TrafficSourceState state,
        TrafficMeasurementDomain domain,
        Instant latestMeasurementAt,
        boolean identityAttributionReliable
) {
    public TrafficSourceSelectionCandidate {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(domain, "domain");
        Objects.requireNonNull(latestMeasurementAt, "latestMeasurementAt");
        if (!state.source().sourceId().equals(domain.sourceId())) throw new IllegalArgumentException("source and domain IDs must match");
    }
}
