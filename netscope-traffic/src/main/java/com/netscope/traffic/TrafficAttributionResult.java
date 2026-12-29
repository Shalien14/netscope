package com.netscope.traffic;

import java.util.UUID;

/** Result of resolving raw address evidence against time-bounded device bindings. */
public record TrafficAttributionResult(
        boolean attributed,
        UUID deviceId,
        AttributionMethod method,
        MeasurementConfidence confidence,
        TrafficUnattributedReason reason,
        String detail
) {
    public static TrafficAttributionResult attributed(UUID deviceId, AttributionMethod method,
                                                      MeasurementConfidence confidence) {
        return new TrafficAttributionResult(true, deviceId, method, confidence, null, null);
    }

    public static TrafficAttributionResult unattributed(TrafficUnattributedReason reason,
                                                        MeasurementConfidence confidence, String detail) {
        return new TrafficAttributionResult(false, null, null, confidence, reason, detail);
    }
}
