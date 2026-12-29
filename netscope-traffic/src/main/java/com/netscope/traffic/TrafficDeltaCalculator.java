package com.netscope.traffic;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * Pure, deterministic conversion of consecutive cumulative counter samples into byte deltas.
 *
 * <p>The calculator never invents traffic: the first sample only establishes a baseline,
 * gaps/resets/missing counters produce no measurement, duplicates and out-of-order samples
 * leave the checkpoint untouched, and monotonic time is preferred for interval duration so
 * wall-clock adjustments do not create false rates. Only a known 32-bit counter width enables
 * wrap handling.</p>
 */
public final class TrafficDeltaCalculator {
    private static final long UINT32_RANGE = 1L << 32;
    private static final long UINT32_HALF = 1L << 31;

    private final TrafficAccountingConfiguration configuration;

    public TrafficDeltaCalculator(TrafficAccountingConfiguration configuration) {
        this.configuration = Objects.requireNonNull(configuration, "configuration");
    }

    public TrafficDeltaResult calculate(TrafficCounterSnapshot previousSample, TrafficCounterSnapshot current) {
        Objects.requireNonNull(previousSample, "previousSample");
        Objects.requireNonNull(current, "current");
        return calculate(TrafficCounterCheckpoint.from(previousSample), current);
    }

    public TrafficDeltaResult calculate(TrafficCounterCheckpoint previous, TrafficCounterSnapshot current) {
        Objects.requireNonNull(previous, "previous");
        Objects.requireNonNull(current, "current");
        if (!previous.sourceId().equals(current.sourceId())
                || !previous.entityId().equals(current.entityId())) {
            throw new IllegalArgumentException("previous and current samples must describe the same source entity");
        }
        String sourceId = current.sourceId();
        String entityId = current.entityId();

        Timing timing = determineTiming(previous, current);
        if (timing.outcome != null) {
            return new TrafficDeltaResult(timing.outcome, sourceId, entityId, null, null, 0,
                    null, null, false, false, timing.detail);
        }
        if (timing.gap) {
            return new TrafficDeltaResult(TrafficDeltaOutcome.GAP_DETECTED, sourceId, entityId,
                    null, null, timing.durationNanos, timing.intervalStart, timing.intervalEnd,
                    timing.clockAdjusted, true, timing.detail);
        }
        if (previous.direction() != current.direction()) {
            return new TrafficDeltaResult(TrafficDeltaOutcome.RESET, sourceId, entityId,
                    null, null, timing.durationNanos, timing.intervalStart, timing.intervalEnd,
                    timing.clockAdjusted, true, "counter direction changed; checkpoint rebased");
        }
        if (!hasRequiredCounters(previous.direction(), previous.rxBytes(), previous.txBytes())
                || !hasRequiredCounters(current.direction(), current.rxBytes(), current.txBytes())) {
            return new TrafficDeltaResult(TrafficDeltaOutcome.MISSING_COUNTER, sourceId, entityId,
                    null, null, timing.durationNanos, timing.intervalStart, timing.intervalEnd,
                    timing.clockAdjusted, true, "a required directional counter is missing");
        }

        DirectionDelta upload = null;
        DirectionDelta download = null;
        if (current.direction() == TrafficCounterDirection.BOTH
                || current.direction() == TrafficCounterDirection.UPLOAD) {
            upload = advance(previous.txBytes(), current.txBytes(), current.counterWidth(),
                    timing.durationNanos, "upload");
        }
        if (current.direction() == TrafficCounterDirection.BOTH
                || current.direction() == TrafficCounterDirection.DOWNLOAD) {
            download = advance(previous.rxBytes(), current.rxBytes(), current.counterWidth(),
                    timing.durationNanos, "download");
        }
        if ((upload != null && upload.reset) || (download != null && download.reset)) {
            String which = upload != null && upload.reset ? "upload" : "download";
            return new TrafficDeltaResult(TrafficDeltaOutcome.RESET, sourceId, entityId,
                    null, null, timing.durationNanos, timing.intervalStart, timing.intervalEnd,
                    timing.clockAdjusted, true, which + " counter decreased without a plausible known-width wrap");
        }

        boolean wrapped = (upload != null && upload.wrapped) || (download != null && download.wrapped);
        String detail = wrapped ? "32-bit counter wrap handled" : null;
        return new TrafficDeltaResult(TrafficDeltaOutcome.MEASURED, sourceId, entityId,
                upload == null ? null : upload.bytes,
                download == null ? null : download.bytes,
                timing.durationNanos, timing.intervalStart, timing.intervalEnd,
                timing.clockAdjusted, true, detail);
    }

    private Timing determineTiming(TrafficCounterCheckpoint previous, TrafficCounterSnapshot current) {
        Long previousMonotonic = previous.monotonicNanos();
        Long currentMonotonic = current.monotonicNanos();
        long durationNanos;
        InstantPair pair;
        boolean clockAdjusted = false;

        if (previousMonotonic != null && currentMonotonic != null) {
            long monotonicDelta = currentMonotonic - previousMonotonic;
            if (monotonicDelta <= 0) {
                return Timing.rejected(TrafficDeltaOutcome.DUPLICATE_OR_OUT_OF_ORDER,
                        "monotonic clock did not advance; sample ignored");
            }
            durationNanos = monotonicDelta;
            Instant end = current.observedAt();
            Instant start = end.minusNanos(durationNanos);
            long wallDeltaNanos;
            try {
                wallDeltaNanos = Duration.between(previous.observedAt(), current.observedAt()).toNanos();
            } catch (ArithmeticException exception) {
                wallDeltaNanos = Long.MAX_VALUE;
            }
            long tolerance = Math.max(1_000_000_000L, durationNanos / 10);
            if (wallDeltaNanos <= 0 || Math.abs(wallDeltaNanos - durationNanos) > tolerance) {
                clockAdjusted = true;
            }
            pair = new InstantPair(start, end);
        } else {
            Duration wallDelta = Duration.between(previous.observedAt(), current.observedAt());
            if (wallDelta.isZero() || wallDelta.isNegative()) {
                return Timing.rejected(TrafficDeltaOutcome.DUPLICATE_OR_OUT_OF_ORDER,
                        "sample timestamp is not newer than the checkpoint; sample ignored");
            }
            try {
                durationNanos = wallDelta.toNanos();
            } catch (ArithmeticException exception) {
                return Timing.rejected(TrafficDeltaOutcome.INVALID_INTERVAL,
                        "sample interval is outside the supported duration range; sample ignored");
            }
            pair = new InstantPair(previous.observedAt(), current.observedAt());
        }

        if (durationNanos <= 0) {
            return Timing.rejected(TrafficDeltaOutcome.DUPLICATE_OR_OUT_OF_ORDER,
                    "sample interval has no positive duration; sample ignored");
        }
        double expectedNanos = configuration.expectedInterval().toNanos();
        boolean gap = durationNanos > expectedNanos * configuration.maxGapFactor();
        String detail = gap
                ? "sample interval exceeded the allowed gap threshold; no delta emitted"
                : (clockAdjusted ? "wall clock differed from monotonic elapsed time; monotonic duration used" : null);
        return new Timing(null, durationNanos, pair.start, pair.end, clockAdjusted, gap, detail);
    }

    private boolean hasRequiredCounters(TrafficCounterDirection direction, Long rxBytes, Long txBytes) {
        return switch (direction) {
            case BOTH -> rxBytes != null && txBytes != null;
            case UPLOAD -> txBytes != null;
            case DOWNLOAD -> rxBytes != null;
        };
    }

    private DirectionDelta advance(Long previous, Long current, CounterWidth width,
                                   long durationNanos, String label) {
        if (current >= previous) {
            return new DirectionDelta(current - previous, false, false);
        }
        long wrapped = UINT32_RANGE - previous + current;
        boolean known32 = width == CounterWidth.BITS_32
                && previous <= 0xFFFF_FFFFL && current <= 0xFFFF_FFFFL
                && previous >= UINT32_HALF && current < UINT32_HALF;
        double seconds = durationNanos / 1_000_000_000.0;
        double plausibleMax = configuration.maxPlausibleBytesPerSecond() * Math.max(seconds, 0.001);
        if (known32 && wrapped <= plausibleMax) {
            return new DirectionDelta(wrapped, true, false);
        }
        return new DirectionDelta(0, false, true);
    }

    private record DirectionDelta(long bytes, boolean wrapped, boolean reset) {}

    private record InstantPair(java.time.Instant start, java.time.Instant end) {}

    private record Timing(TrafficDeltaOutcome outcome, long durationNanos,
                          java.time.Instant intervalStart, java.time.Instant intervalEnd,
                          boolean clockAdjusted, boolean gap, String detail) {
        static Timing rejected(TrafficDeltaOutcome outcome, String detail) {
            return new Timing(outcome, 0, null, null, false, false, detail);
        }
    }
}
