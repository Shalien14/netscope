package com.netscope.api.dto;

import java.time.Instant;
import java.util.List;

public record TrafficAuditPageResponse<T>(List<T> items, int page, int pageSize,
                                          boolean hasMore, Instant snapshotAt) {
    public TrafficAuditPageResponse {
        items = List.copyOf(items);
    }
}
