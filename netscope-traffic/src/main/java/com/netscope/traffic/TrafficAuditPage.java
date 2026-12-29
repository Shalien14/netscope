package com.netscope.traffic;

import java.time.Instant;
import java.util.List;

/** A stable, read-only page over audit history captured at one snapshot instant. */
public record TrafficAuditPage<T>(List<T> items, int page, int pageSize, boolean hasMore, Instant snapshotAt) {
    public TrafficAuditPage {
        items = List.copyOf(items);
        if (page < 1 || pageSize < 1 || snapshotAt == null) {
            throw new IllegalArgumentException("invalid audit page");
        }
    }
}
