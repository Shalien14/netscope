package com.netscope.traffic;

import java.util.List;
import java.util.Objects;

/** Atomic set of accounting changes produced for one counter sample. */
public record AccountingCommit(
        TrafficCounterCheckpoint checkpoint,
        List<TrafficIntervalMeasurement> measurements,
        List<TrafficUnattributedMeasurement> unattributedMeasurements
) {
    public AccountingCommit {
        measurements = List.copyOf(Objects.requireNonNull(measurements, "measurements"));
        unattributedMeasurements = List.copyOf(
                Objects.requireNonNull(unattributedMeasurements, "unattributedMeasurements"));
    }

    public static AccountingCommit checkpointOnly(TrafficCounterCheckpoint checkpoint) {
        return new AccountingCommit(Objects.requireNonNull(checkpoint, "checkpoint"), List.of(), List.of());
    }

    public static AccountingCommit measurement(
            TrafficCounterCheckpoint checkpoint, TrafficIntervalMeasurement measurement) {
        return new AccountingCommit(checkpoint, List.of(measurement), List.of());
    }

    public static AccountingCommit unattributed(
            TrafficCounterCheckpoint checkpoint, TrafficUnattributedMeasurement measurement) {
        return new AccountingCommit(checkpoint, List.of(), List.of(measurement));
    }

    public boolean isEmpty() {
        return checkpoint == null && measurements.isEmpty() && unattributedMeasurements.isEmpty();
    }
}
