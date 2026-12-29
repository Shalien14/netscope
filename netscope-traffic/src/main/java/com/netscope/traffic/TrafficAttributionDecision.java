package com.netscope.traffic;

import java.time.Instant;
import java.util.UUID;

/** Persistable explanation of one attribution decision; raw measurements are never rewritten. */
public record TrafficAttributionDecision(
        String measurementKey,
        String sourceId,
        String sourceReportedDeviceId,
        UUID resolvedDeviceId,
        TrafficAttributionConfidence confidence,
        TrafficUnattributedReason reason,
        String evidence,
        Instant evidenceAt,
        String networkId,
        String segmentId,
        Instant decidedAt
) {
    public TrafficAttributionDecision {
        if (measurementKey == null || measurementKey.isBlank()) throw new IllegalArgumentException("measurementKey must not be blank");
        if (sourceId == null || sourceId.isBlank()) throw new IllegalArgumentException("sourceId must not be blank");
        if (confidence == null) throw new IllegalArgumentException("confidence must not be null");
        if (evidence == null || evidence.isBlank()) throw new IllegalArgumentException("evidence must not be blank");
        if (networkId == null || networkId.isBlank() || segmentId == null || segmentId.isBlank()) throw new IllegalArgumentException("network context required");
        if (evidenceAt == null || decidedAt == null) throw new IllegalArgumentException("decision timestamps required");
    }
}
