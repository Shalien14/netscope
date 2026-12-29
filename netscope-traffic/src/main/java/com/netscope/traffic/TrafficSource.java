package com.netscope.traffic;

import java.util.Objects;

/** Immutable metadata describing one traffic measurement source. */
public record TrafficSource(
        String sourceId,
        TrafficSourceType type,
        TrafficSourceScope scope,
        String displayName,
        String platform,
        String description,
        TrafficSourceCapabilities capabilities
) {
    public TrafficSource {
        if (sourceId == null || sourceId.isBlank()) {
            throw new IllegalArgumentException("sourceId must not be blank");
        }
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(scope, "scope");
        if (displayName == null || displayName.isBlank()) {
            throw new IllegalArgumentException("displayName must not be blank");
        }
        Objects.requireNonNull(capabilities, "capabilities");
    }
}
