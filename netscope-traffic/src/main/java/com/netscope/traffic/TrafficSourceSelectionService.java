package com.netscope.traffic;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/** Selects one authoritative source; it never combines overlapping sources. */
public final class TrafficSourceSelectionService {
    public TrafficSourceSelectionDecision select(TrafficMeasurementDomain requestedDomain,
            List<TrafficSourceSelectionCandidate> candidates, Instant now, Duration staleAfter,
            Instant validUntil) {
        Objects.requireNonNull(requestedDomain, "requestedDomain");
        Objects.requireNonNull(candidates, "candidates");
        Objects.requireNonNull(now, "now");
        Objects.requireNonNull(staleAfter, "staleAfter");
        Objects.requireNonNull(validUntil, "validUntil");
        if (staleAfter.isZero() || staleAfter.isNegative()) throw new IllegalArgumentException("staleAfter must be positive");
        List<TrafficSourceSelectionRejection> rejected = new ArrayList<>();
        List<TrafficSourceSelectionCandidate> eligible = new ArrayList<>();
        for (TrafficSourceSelectionCandidate candidate : candidates) {
            TrafficSourceState state = candidate.state();
            if (!sameDomain(requestedDomain, candidate.domain())) {
                rejected.add(new TrafficSourceSelectionRejection(state.source().sourceId(), "different network, segment, direction, or observation point"));
                continue;
            }
            if (state.health().status() != TrafficSourceStatus.ACTIVE) {
                rejected.add(new TrafficSourceSelectionRejection(state.source().sourceId(), "source is not active"));
                continue;
            }
            if (candidate.latestMeasurementAt().isAfter(now)
                    || Duration.between(candidate.latestMeasurementAt(), now).compareTo(staleAfter) > 0) {
                rejected.add(new TrafficSourceSelectionRejection(state.source().sourceId(), "latest measurement is stale"));
                continue;
            }
            if (requestedDomain.measurementScope() == TrafficSourceScope.DEVICE_ACCOUNTING
                    && (!state.source().capabilities().perDevice() || !candidate.identityAttributionReliable())) {
                rejected.add(new TrafficSourceSelectionRejection(state.source().sourceId(), "reliable per-device identity coverage is unavailable"));
                continue;
            }
            eligible.add(candidate);
        }
        eligible.sort(Comparator.comparingInt(TrafficSourceSelectionService::rank).reversed()
                .thenComparing(candidate -> candidate.state().source().sourceId()));
        if (eligible.isEmpty()) {
            return new TrafficSourceSelectionDecision(requestedDomain.domainId(), requestedDomain.direction(), null,
                    "No active, fresh, compatible source is eligible; traffic remains unresolved",
                    now, validUntil, rejected, now);
        }
        TrafficSourceSelectionCandidate selected = eligible.getFirst();
        for (int i = 1; i < eligible.size(); i++) {
            TrafficSourceSelectionCandidate loser = eligible.get(i);
            rejected.add(new TrafficSourceSelectionRejection(loser.state().source().sourceId(),
                    "overlapping eligible source rejected in favor of " + selected.state().source().sourceId()));
        }
        return new TrafficSourceSelectionDecision(requestedDomain.domainId(), requestedDomain.direction(),
                selected.state().source().sourceId(), reason(selected), now, validUntil, rejected, now);
    }

    private static int rank(TrafficSourceSelectionCandidate candidate) {
        TrafficSource source = candidate.state().source();
        int scope = switch (source.scope()) {
            case DEVICE_ACCOUNTING -> 300;
            case NETWORK_TOTAL -> 200;
            case HOST_TRAFFIC -> 100;
        };
        return scope + (candidate.identityAttributionReliable() ? 10 : 0);
    }
    private static String reason(TrafficSourceSelectionCandidate candidate) {
        return switch (candidate.state().source().scope()) {
            case DEVICE_ACCOUNTING -> "selected fresh reliable per-device source; overlapping sources are not combined";
            case NETWORK_TOTAL -> "selected fresh network-total source; interface totals are not added";
            case HOST_TRAFFIC -> "selected fresh host source because no stronger source was eligible";
        };
    }
    private static boolean sameDomain(TrafficMeasurementDomain requested, TrafficMeasurementDomain candidate) {
        return requested.networkId().equals(candidate.networkId()) && requested.segmentId().equals(candidate.segmentId())
                && requested.direction() == candidate.direction()
                && requested.observationPoint().equals(candidate.observationPoint());
    }
}
