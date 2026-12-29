package com.netscope.traffic;

import java.time.Clock;
import java.time.Duration;
import java.util.Objects;
import java.util.Set;

/** Joins persisted source health and configured domains into a fresh coverage assessment. */
public final class TrafficCoverageService {
    private final TrafficSourceRepository sources;
    private final TrafficMeasurementDomainRepository domains;
    private final TrafficCapabilityDiscoveryService discovery;
    private final Clock clock;
    private final Duration staleAfter;
    private final Set<String> expectedSegments;

    public TrafficCoverageService(TrafficSourceRepository sources, TrafficMeasurementDomainRepository domains,
            Duration staleAfter, Set<String> expectedSegments, Clock clock) {
        this.sources = Objects.requireNonNull(sources);
        this.domains = Objects.requireNonNull(domains);
        this.staleAfter = Objects.requireNonNull(staleAfter);
        this.expectedSegments = Set.copyOf(expectedSegments);
        this.clock = Objects.requireNonNull(clock);
        this.discovery = new TrafficCapabilityDiscoveryService();
    }

    public TrafficCoverageAssessment assess() {
        return discovery.assess(sources.findSourceStates(), domains.findAll(), expectedSegments,
                clock.instant(), staleAfter);
    }
}
