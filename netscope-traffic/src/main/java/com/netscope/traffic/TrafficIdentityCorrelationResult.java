package com.netscope.traffic;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Explainable identity-correlation result. Ambiguous and low-confidence results are not resolved. */
public record TrafficIdentityCorrelationResult(
        UUID deviceId,
        TrafficAttributionConfidence confidence,
        AttributionMethod method,
        TrafficUnattributedReason unattributedReason,
        String detail,
        List<TrafficIdentityEvidence> evidence,
        Instant decidedAt
) {
    public TrafficIdentityCorrelationResult {
        if (confidence == null) throw new IllegalArgumentException("confidence must not be null");
        if (confidence == TrafficAttributionConfidence.VERIFIED || confidence == TrafficAttributionConfidence.HIGH_CONFIDENCE) {
            if (deviceId == null || method == null) throw new IllegalArgumentException("resolved result requires device and method");
        } else if (deviceId != null || method != null) {
            throw new IllegalArgumentException("unresolved result cannot carry a resolved device");
        }
        evidence = List.copyOf(evidence == null ? List.of() : evidence);
        if (decidedAt == null) throw new IllegalArgumentException("decidedAt must not be null");
    }

    public boolean resolved() {
        return deviceId != null;
    }
}
