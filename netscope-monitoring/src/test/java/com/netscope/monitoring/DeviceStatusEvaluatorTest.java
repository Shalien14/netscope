package com.netscope.monitoring;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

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
}
