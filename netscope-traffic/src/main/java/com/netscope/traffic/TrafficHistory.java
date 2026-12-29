package com.netscope.traffic;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Aggregated hourly/daily history for one scope (host/network total or one device). */
public record TrafficHistory(
        Instant generatedAt,
        TrafficHistoryResolution resolution,
        TrafficTimeWindow effectiveWindow,
        TrafficMeasurementScope scope,
        UUID deviceId,
        TrafficValueKind valueKind,
        String detail,
        List<TrafficHistoryBucket> buckets
) {
    public TrafficHistory {
        Objects.requireNonNull(generatedAt, "generatedAt");
        Objects.requireNonNull(resolution, "resolution");
        Objects.requireNonNull(effectiveWindow, "effectiveWindow");
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(valueKind, "valueKind");
        buckets = List.copyOf(Objects.requireNonNull(buckets, "buckets"));
    }
}
