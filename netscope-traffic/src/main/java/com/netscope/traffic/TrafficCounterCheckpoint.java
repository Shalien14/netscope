package com.netscope.traffic;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Last accepted cumulative sample for a source entity. */
public record TrafficCounterCheckpoint(
        String sourceId,
        String entityId,
        Instant observedAt,
        Long monotonicNanos,
        Long rxBytes,
        Long txBytes,
        TrafficCounterDirection direction,
        CounterWidth counterWidth,
        String ipAddress,
        String macAddress,
        UUID configuredDeviceId,
        String rawIdentity
) {
    public TrafficCounterCheckpoint {
        if (sourceId == null || sourceId.isBlank()) throw new IllegalArgumentException("sourceId must not be blank");
        if (entityId == null || entityId.isBlank()) throw new IllegalArgumentException("entityId must not be blank");
        Objects.requireNonNull(observedAt, "observedAt");
        Objects.requireNonNull(direction, "direction");
        counterWidth = counterWidth == null ? CounterWidth.UNKNOWN : counterWidth;
    }

    public static TrafficCounterCheckpoint from(TrafficCounterSnapshot snapshot) {
        Objects.requireNonNull(snapshot, "snapshot");
        return new TrafficCounterCheckpoint(
                snapshot.sourceId(), snapshot.entityId(), snapshot.observedAt(), snapshot.monotonicNanos(),
                snapshot.rxBytes(), snapshot.txBytes(), snapshot.direction(), snapshot.counterWidth(),
                snapshot.ipAddress(), snapshot.macAddress(), snapshot.configuredDeviceId(), snapshot.rawIdentity());
    }
}
