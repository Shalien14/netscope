package com.netscope.monitoring;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NetScopeEventTest {

    private static final UUID EVENT_ID = UUID.randomUUID();
    private static final UUID DEVICE_ID = UUID.randomUUID();
    private static final Instant OCCURRED_AT = Instant.parse("2026-01-01T12:00:00Z");

    @Test
    void deviceStatusChangedEventValidatesItsContract() {
        DeviceStatusChangedEvent event = new DeviceStatusChangedEvent(
                EVENT_ID, OCCURRED_AT, DEVICE_ID, DeviceStatus.ONLINE,
                DeviceStatus.SUSPECTED_OFFLINE, 1, OCCURRED_AT.plusSeconds(1));

        assertEquals(EVENT_ID, event.eventId());
        assertEquals(OCCURRED_AT, event.occurredAt());
        assertEquals(DEVICE_ID, event.deviceId());
        assertEquals(DeviceStatus.ONLINE, event.previousStatus());
        assertEquals(DeviceStatus.SUSPECTED_OFFLINE, event.currentStatus());
        assertEquals(1, event.consecutiveFailures());
        assertEquals(OCCURRED_AT.plusSeconds(1), event.evaluatedAt());
        assertThrows(IllegalArgumentException.class, () -> new DeviceStatusChangedEvent(
                EVENT_ID, OCCURRED_AT, DEVICE_ID, DeviceStatus.ONLINE,
                DeviceStatus.ONLINE, 0, OCCURRED_AT));
        assertThrows(IllegalArgumentException.class, () -> new DeviceStatusChangedEvent(
                EVENT_ID, OCCURRED_AT, DEVICE_ID, DeviceStatus.ONLINE,
                DeviceStatus.SUSPECTED_OFFLINE, -1, OCCURRED_AT));
        assertThrows(IllegalArgumentException.class, () -> new DeviceStatusChangedEvent(
                EVENT_ID, OCCURRED_AT.plusSeconds(1), DEVICE_ID, DeviceStatus.ONLINE,
                DeviceStatus.SUSPECTED_OFFLINE, 1, OCCURRED_AT));
        assertThrows(NullPointerException.class, () -> new DeviceStatusChangedEvent(
                null, OCCURRED_AT, DEVICE_ID, DeviceStatus.ONLINE,
                DeviceStatus.SUSPECTED_OFFLINE, 1, OCCURRED_AT));
    }

    @Test
    void sentinelReportPublishedEventValidatesItsContract() {
        SentinelReportPublishedEvent event =
                new SentinelReportPublishedEvent(EVENT_ID, OCCURRED_AT, 42L, 2);

        assertEquals(EVENT_ID, event.eventId());
        assertEquals(OCCURRED_AT, event.occurredAt());
        assertEquals(42L, event.reportId());
        assertEquals(2, event.findingCount());
        assertTrue(event instanceof NetScopeEvent);
        assertThrows(IllegalArgumentException.class, () -> new SentinelReportPublishedEvent(
                EVENT_ID, OCCURRED_AT, 0L, 2));
        assertThrows(IllegalArgumentException.class, () -> new SentinelReportPublishedEvent(
                EVENT_ID, OCCURRED_AT, 42L, -1));
        assertThrows(NullPointerException.class, () -> new SentinelReportPublishedEvent(
                EVENT_ID, null, 42L, 2));
    }
}
