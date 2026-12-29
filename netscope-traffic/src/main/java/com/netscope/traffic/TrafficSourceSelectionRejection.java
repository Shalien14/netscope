package com.netscope.traffic;

public record TrafficSourceSelectionRejection(String sourceId, String reason) {
    public TrafficSourceSelectionRejection {
        if (sourceId == null || sourceId.isBlank()) throw new IllegalArgumentException("sourceId must not be blank");
        if (reason == null || reason.isBlank()) throw new IllegalArgumentException("reason must not be blank");
    }
}
