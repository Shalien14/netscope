package com.netscope.traffic;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Period usage summary for one known device, including attribution evidence. */
public record TrafficDeviceUsageDetail(
        UUID deviceId,
        TrafficPeriod period,
        TrafficTimeWindow window,
        TrafficValueKind valueKind,
        Long uploadBytes,
        Long downloadBytes,
        int measurementCount,
        Instant lastMeasuredAt,
        boolean stale,
        AttributionMethod attributionMethod,
        MeasurementConfidence confidence,
        String detail
) {
    public TrafficDeviceUsageDetail {
        Objects.requireNonNull(deviceId, "deviceId");
        Objects.requireNonNull(period, "period");
        Objects.requireNonNull(window, "window");
        Objects.requireNonNull(valueKind, "valueKind");
    }
}
