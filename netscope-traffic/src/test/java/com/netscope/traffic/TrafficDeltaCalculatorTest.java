package com.netscope.traffic;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TrafficDeltaCalculatorTest {
    private static final TrafficAccountingConfiguration CONFIG =
            TrafficAccountingConfiguration.defaults(Duration.ofSeconds(10));
    private static final Instant T0 = Instant.parse("2026-01-01T00:00:00Z");

    @Test
    void firstSampleIsOnlyABaselineAndNormalDeltaKeepsDirections() {
        TrafficDeltaCalculator calculator = new TrafficDeltaCalculator(CONFIG);
        TrafficCounterSnapshot first = sample(100, 200, T0, 1_000_000_000L);
        TrafficCounterSnapshot second = sample(160, 275, T0.plusSeconds(10), 11_000_000_000L);

        TrafficDeltaResult baseline = calculator.calculate(
                TrafficCounterCheckpoint.from(first), first);
        TrafficDeltaResult delta = calculator.calculate(first, second);

        assertEquals(TrafficDeltaOutcome.DUPLICATE_OR_OUT_OF_ORDER, baseline.outcome());
        assertEquals(TrafficDeltaOutcome.MEASURED, delta.outcome());
        assertEquals(75L, delta.uploadBytes());
        assertEquals(60L, delta.downloadBytes());
        assertEquals(Duration.ofSeconds(10).toNanos(), delta.durationNanos());
    }

    @Test
    void resetDiscardsIntervalAndKnown32BitWrapIsHandled() {
        TrafficDeltaCalculator calculator = new TrafficDeltaCalculator(CONFIG);
        TrafficCounterSnapshot resetBefore = sample(100, 200, T0, null);
        TrafficCounterSnapshot resetAfter = sample(90, 250, T0.plusSeconds(10), null);
        assertEquals(TrafficDeltaOutcome.RESET,
                calculator.calculate(resetBefore, resetAfter).outcome());

        TrafficCounterSnapshot wrappedBefore = new TrafficCounterSnapshot(
                "source", "entity", T0, null, 0xfffffff0L, 0xfffffff0L,
                TrafficCounterDirection.BOTH, CounterWidth.BITS_32, null, null, null, "raw");
        TrafficCounterSnapshot wrappedAfter = new TrafficCounterSnapshot(
                "source", "entity", T0.plusSeconds(10), null, 20L, 30L,
                TrafficCounterDirection.BOTH, CounterWidth.BITS_32, null, null, null, "raw");
        TrafficDeltaResult wrapped = calculator.calculate(wrappedBefore, wrappedAfter);
        assertEquals(TrafficDeltaOutcome.MEASURED, wrapped.outcome());
        assertEquals(46L, wrapped.uploadBytes());
        assertEquals(36L, wrapped.downloadBytes());
    }

    @Test
    void duplicateOutOfOrderGapAndClockRollbackDoNotFabricateBytes() {
        TrafficDeltaCalculator calculator = new TrafficDeltaCalculator(CONFIG);
        TrafficCounterSnapshot first = sample(100, 200, T0, 10_000_000_000L);
        assertEquals(TrafficDeltaOutcome.DUPLICATE_OR_OUT_OF_ORDER,
                calculator.calculate(first, sample(110, 210, T0, 10_000_000_000L)).outcome());
        assertEquals(TrafficDeltaOutcome.DUPLICATE_OR_OUT_OF_ORDER,
                calculator.calculate(first, sample(110, 210, T0.minusSeconds(1), 9_000_000_000L)).outcome());
        assertEquals(TrafficDeltaOutcome.GAP_DETECTED,
                calculator.calculate(first, sample(110, 210, T0.plusSeconds(30), 40_000_000_000L)).outcome());

        TrafficDeltaResult adjusted = calculator.calculate(first,
                sample(110, 210, T0.minusSeconds(2), 11_000_000_000L));
        assertEquals(TrafficDeltaOutcome.MEASURED, adjusted.outcome());
        assertTrue(adjusted.clockAdjusted());
        assertFalse(adjusted.durationNanos() <= 0);
    }

    @Test
    void missingDirectionalCounterIsNotZero() {
        TrafficDeltaCalculator calculator = new TrafficDeltaCalculator(CONFIG);
        TrafficCounterSnapshot previous = new TrafficCounterSnapshot(
                "source", "entity", T0, null, null, 200L,
                TrafficCounterDirection.UPLOAD, CounterWidth.UNKNOWN, null, null, null, "raw");
        TrafficCounterSnapshot current = new TrafficCounterSnapshot(
                "source", "entity", T0.plusSeconds(10), null, null, 250L,
                TrafficCounterDirection.UPLOAD, CounterWidth.UNKNOWN, null, null, null, "raw");
        TrafficDeltaResult result = calculator.calculate(previous, current);
        assertEquals(TrafficDeltaOutcome.MEASURED, result.outcome());
        assertEquals(50L, result.uploadBytes());
        assertEquals(null, result.downloadBytes());
    }

    private static TrafficCounterSnapshot sample(long rx, long tx, Instant at, Long monotonic) {
        return new TrafficCounterSnapshot("source", "entity", at, monotonic, rx, tx,
                TrafficCounterDirection.BOTH, CounterWidth.UNKNOWN, null, null, null, "raw");
    }
}
