package com.netscope.monitoring;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Immutable notification that a Sentinel report was persisted and can be fetched by ID. */
public record SentinelReportPublishedEvent(
        UUID eventId,
        Instant occurredAt,
        long reportId,
        int findingCount
) implements NetScopeEvent {

    public SentinelReportPublishedEvent {
        Objects.requireNonNull(eventId, "eventId");
        Objects.requireNonNull(occurredAt, "occurredAt");
        if (reportId <= 0) {
            throw new IllegalArgumentException("reportId must be positive");
        }
        if (findingCount < 0) {
            throw new IllegalArgumentException("findingCount must not be negative");
        }
    }
}
