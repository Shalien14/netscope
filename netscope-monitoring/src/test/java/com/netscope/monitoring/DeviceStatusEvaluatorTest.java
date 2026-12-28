package com.netscope.monitoring;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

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
                evaluator.recordSuccess(deviceId));
    }

    @Test
    void firstAndSecondFailuresAreSuspectedOffline() {
        assertEquals(new DeviceMonitoringStatus(DeviceStatus.SUSPECTED_OFFLINE, 1),
                evaluator.recordFailure(deviceId));
        assertEquals(new DeviceMonitoringStatus(DeviceStatus.SUSPECTED_OFFLINE, 2),
                evaluator.recordFailure(deviceId));
    }

    @Test
    void thirdConsecutiveFailureIsOffline() {
        evaluator.recordFailure(deviceId);
        evaluator.recordFailure(deviceId);

        assertEquals(new DeviceMonitoringStatus(DeviceStatus.OFFLINE, 3),
                evaluator.recordFailure(deviceId));
    }

    @Test
    void successAfterFailuresRestoresOnlineAndResetsCount() {
        evaluator.recordFailure(deviceId);
        evaluator.recordFailure(deviceId);

        assertEquals(new DeviceMonitoringStatus(DeviceStatus.ONLINE, 0),
                evaluator.recordSuccess(deviceId));
        assertEquals(new DeviceMonitoringStatus(DeviceStatus.SUSPECTED_OFFLINE, 1),
                evaluator.recordFailure(deviceId));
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
