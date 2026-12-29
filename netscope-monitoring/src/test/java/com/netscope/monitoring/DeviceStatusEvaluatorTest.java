package com.netscope.monitoring;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DeviceStatusEvaluatorTest {

    private final DeviceStatusEvaluator evaluator = new DeviceStatusEvaluator(3);
    private final UUID deviceId = UUID.randomUUID();

    @Test
    void initialStatusIsUnknown() {
        assertEquals(new DeviceMonitoringStatus(DeviceStatus.UNKNOWN, 0),
                evaluator.getStatus(deviceId));
    }

    @Test
    void successfulProbeSetsOnline() {
        assertEquals(new DeviceMonitoringStatus(DeviceStatus.ONLINE, 0),
                evaluator.recordSuccess(deviceId).current());
    }

    @Test
    void firstAndSecondFailuresAreSuspectedOffline() {
        assertEquals(new DeviceMonitoringStatus(DeviceStatus.SUSPECTED_OFFLINE, 1),
                evaluator.recordFailure(deviceId).current());
        assertEquals(new DeviceMonitoringStatus(DeviceStatus.SUSPECTED_OFFLINE, 2),
                evaluator.recordFailure(deviceId).current());
    }

    @Test
    void thirdConsecutiveFailureIsOffline() {
        evaluator.recordFailure(deviceId);
        evaluator.recordFailure(deviceId);

        assertEquals(new DeviceMonitoringStatus(DeviceStatus.OFFLINE, 3),
                evaluator.recordFailure(deviceId).current());
    }

    @Test
    void successAfterFailuresRestoresOnlineAndResetsCount() {
        evaluator.recordFailure(deviceId);
        evaluator.recordFailure(deviceId);

        assertEquals(new DeviceMonitoringStatus(DeviceStatus.ONLINE, 0),
                evaluator.recordSuccess(deviceId).current());
        assertEquals(new DeviceMonitoringStatus(DeviceStatus.SUSPECTED_OFFLINE, 1),
                evaluator.recordFailure(deviceId).current());
    }

    @Test
    void evaluationSnapshotPreservesLastEvaluatedAndLastChangedTimes() {
        Instant first = Instant.parse("2026-01-01T12:00:00Z");
        Instant second = first.plusSeconds(30);
        MutableClock clock = new MutableClock(first);
        DeviceStatusEvaluator timestamped = new DeviceStatusEvaluator(3, clock);

        timestamped.recordFailure(deviceId);
        clock.set(second);
        timestamped.recordFailure(deviceId);
        Map<UUID, DeviceStatusEvaluation> snapshot = timestamped.getEvaluationSnapshot();
        DeviceStatusEvaluation evaluation = snapshot.get(deviceId);

        assertEquals(second, evaluation.lastEvaluatedAt());
        assertEquals(first, evaluation.statusChangedAt());
        assertEquals(DeviceStatus.SUSPECTED_OFFLINE, evaluation.status().status());
        assertThrows(UnsupportedOperationException.class, snapshot::clear);
    }

    @Test
    void successReturnsStructuredTransitionFromUnknown() {
        Instant first = Instant.parse("2026-01-01T12:00:00Z");
        DeviceStatusEvaluator timestamped =
                new DeviceStatusEvaluator(3, new MutableClock(first));

        DeviceStatusUpdate update = timestamped.recordSuccess(deviceId);

        assertEquals(deviceId, update.deviceId());
        assertEquals(DeviceStatus.UNKNOWN, update.previousStatus());
        assertEquals(DeviceStatus.ONLINE, update.currentStatus());
        assertEquals(0, update.consecutiveFailures());
        assertEquals(first, update.evaluatedAt());
        assertEquals(first, update.statusChangedAt());
        assertTrue(update.changed());
    }

    @Test
    void repeatedFailureKeepsChangedTimeUntilOfflineThresholdThenChangesAgain() {
        Instant first = Instant.parse("2026-01-01T12:00:00Z");
        Instant second = first.plusSeconds(30);
        Instant third = second.plusSeconds(30);
        MutableClock clock = new MutableClock(first);
        DeviceStatusEvaluator timestamped = new DeviceStatusEvaluator(3, clock);

        DeviceStatusUpdate suspected = timestamped.recordFailure(deviceId);
        clock.set(second);
        DeviceStatusUpdate stillSuspected = timestamped.recordFailure(deviceId);
        clock.set(third);
        DeviceStatusUpdate offline = timestamped.recordFailure(deviceId);

        assertEquals(DeviceStatus.UNKNOWN, suspected.previousStatus());
        assertEquals(DeviceStatus.SUSPECTED_OFFLINE, suspected.currentStatus());
        assertEquals(1, suspected.consecutiveFailures());
        assertEquals(first, suspected.evaluatedAt());
        assertEquals(first, suspected.statusChangedAt());
        assertTrue(suspected.changed());

        assertEquals(DeviceStatus.SUSPECTED_OFFLINE, stillSuspected.previousStatus());
        assertEquals(DeviceStatus.SUSPECTED_OFFLINE, stillSuspected.currentStatus());
        assertEquals(2, stillSuspected.consecutiveFailures());
        assertEquals(second, stillSuspected.evaluatedAt());
        assertEquals(first, stillSuspected.statusChangedAt());
        assertFalse(stillSuspected.changed());

        assertEquals(DeviceStatus.SUSPECTED_OFFLINE, offline.previousStatus());
        assertEquals(DeviceStatus.OFFLINE, offline.currentStatus());
        assertEquals(3, offline.consecutiveFailures());
        assertEquals(third, offline.evaluatedAt());
        assertEquals(third, offline.statusChangedAt());
        assertTrue(offline.changed());
    }

    @Test
    void repeatedSuccessReportsNoTransitionAndPreservesChangedTime() {
        Instant first = Instant.parse("2026-01-01T12:00:00Z");
        Instant second = first.plusSeconds(30);
        MutableClock clock = new MutableClock(first);
        DeviceStatusEvaluator timestamped = new DeviceStatusEvaluator(3, clock);
        timestamped.recordSuccess(deviceId);
        clock.set(second);

        DeviceStatusUpdate update = timestamped.recordSuccess(deviceId);

        assertEquals(DeviceStatus.ONLINE, update.previousStatus());
        assertEquals(DeviceStatus.ONLINE, update.currentStatus());
        assertEquals(0, update.consecutiveFailures());
        assertEquals(second, update.evaluatedAt());
        assertEquals(first, update.statusChangedAt());
        assertFalse(update.changed());
    }

    private static final class MutableClock extends Clock {
        private Instant instant;

        private MutableClock(Instant instant) {
            this.instant = instant;
        }

        void set(Instant instant) {
            this.instant = instant;
        }

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}
