package com.netscope.traffic;

import java.time.Instant;
import java.util.List;

/** Auditable source-selection result for one measurement domain and observation period. */
public record TrafficSourceSelectionDecision(
        String domainId,
        TrafficCounterDirection direction,
        String selectedSourceId,
        String selectionReason,
        Instant validFrom,
        Instant validUntil,
        List<TrafficSourceSelectionRejection> rejectedSources,
        Instant decidedAt
) {
    public TrafficSourceSelectionDecision {
        if (domainId == null || domainId.isBlank()) throw new IllegalArgumentException("domainId must not be blank");
        if (direction == null) throw new IllegalArgumentException("direction must not be null");
        if (selectionReason == null || selectionReason.isBlank()) throw new IllegalArgumentException("selectionReason must not be blank");
        if (validFrom == null || validUntil == null || validUntil.isBefore(validFrom)) throw new IllegalArgumentException("invalid decision interval");
        rejectedSources = List.copyOf(rejectedSources == null ? List.of() : rejectedSources);
        if (decidedAt == null) throw new IllegalArgumentException("decidedAt must not be null");
    }
}
