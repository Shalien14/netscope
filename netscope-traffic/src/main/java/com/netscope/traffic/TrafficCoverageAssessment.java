package com.netscope.traffic;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

public record TrafficCoverageAssessment(
        Instant assessedAt,
        NetworkAccountingCapabilityStatus capabilityStatus,
        TrafficCoverageStatus coverageStatus,
        List<TrafficMeasurementDomain> domains,
        List<TrafficCoverageGap> gaps,
        List<TrafficDomainOverlap> overlaps
) {
    public TrafficCoverageAssessment {
        Objects.requireNonNull(assessedAt, "assessedAt");
        Objects.requireNonNull(capabilityStatus, "capabilityStatus");
        Objects.requireNonNull(coverageStatus, "coverageStatus");
        domains = List.copyOf(domains);
        gaps = List.copyOf(gaps);
        overlaps = List.copyOf(overlaps);
    }
}
