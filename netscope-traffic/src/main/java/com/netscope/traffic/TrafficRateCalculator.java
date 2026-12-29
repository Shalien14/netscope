package com.netscope.traffic;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/** Derives per-second rates from measured intervals and marks stale snapshots. */
public final class TrafficRateCalculator {
    private final Duration staleAfter;

    public TrafficRateCalculator(Duration staleAfter) {
        this.staleAfter = Objects.requireNonNull(staleAfter, "staleAfter");
        if (staleAfter.isNegative()) throw new IllegalArgumentException("staleAfter must not be negative");
    }

    public Duration staleAfter() {
        return staleAfter;
    }

    public Optional<TrafficRate> fromDelta(
            TrafficDeltaResult delta,
            TrafficMeasurementScope scope,
            java.util.UUID deviceId,
            TrafficValueKind valueKind,
            MeasurementConfidence confidence,
            Instant now) {
        Objects.requireNonNull(delta, "delta");
        if (!delta.measured()) return Optional.empty();
        Double upload = bytesPerSecond(delta.uploadBytes(), delta.durationNanos());
        Double download = bytesPerSecond(delta.downloadBytes(), delta.durationNanos());
        return Optional.of(new TrafficRate(
                delta.sourceId(), delta.entityId(), scope, deviceId, valueKind,
                Objects.requireNonNull(confidence, "confidence"), upload, download,
                delta.intervalStart(), delta.intervalEnd(), delta.durationNanos(),
                Objects.requireNonNull(now, "now"), isStale(delta.intervalEnd(), now)));
    }

    public TrafficRate fromMeasurement(TrafficIntervalMeasurement measurement, Instant now) {
        Objects.requireNonNull(measurement, "measurement");
        Objects.requireNonNull(now, "now");
        return new TrafficRate(
                measurement.sourceId(), measurement.entityId(), measurement.scope(), measurement.deviceId(),
                measurement.valueKind(), measurement.confidence(),
                bytesPerSecond(measurement.uploadBytes(), measurement.durationNanos()),
                bytesPerSecond(measurement.downloadBytes(), measurement.durationNanos()),
                measurement.intervalStart(), measurement.intervalEnd(), measurement.durationNanos(),
                now, isStale(measurement.intervalEnd(), now));
    }

    public boolean isStale(Instant measuredAt, Instant now) {
        if (measuredAt == null) return false;
        return Duration.between(measuredAt, now).compareTo(staleAfter) > 0;
    }

    private Double bytesPerSecond(Long bytes, long durationNanos) {
        if (bytes == null) return null;
        return bytes * 1_000_000_000.0 / durationNanos;
    }
}
