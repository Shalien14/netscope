package com.netscope.traffic;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/** Confidence distribution over unique device and unattributed measurements. */
public record TrafficConfidenceDistribution(
        Instant generatedAt,
        TrafficPeriod period,
        TrafficTimeWindow window,
        boolean available,
        TrafficConfidenceAvailability availability,
        String detail,
        List<TrafficConfidenceBucket> buckets
) {
    public TrafficConfidenceDistribution(Instant generatedAt, TrafficPeriod period, TrafficTimeWindow window,
            boolean available, String detail, List<TrafficConfidenceBucket> buckets) {
        this(generatedAt, period, window, available,
                available ? TrafficConfidenceAvailability.VALID : TrafficConfidenceAvailability.NO_MEASUREMENTS,
                detail, buckets);
    }

    public TrafficConfidenceDistribution {
        Objects.requireNonNull(generatedAt, "generatedAt");
        Objects.requireNonNull(period, "period");
        Objects.requireNonNull(window, "window");
        Objects.requireNonNull(availability, "availability");
        Objects.requireNonNull(detail, "detail");
        buckets = List.copyOf(Objects.requireNonNull(buckets, "buckets"));
    }
}
