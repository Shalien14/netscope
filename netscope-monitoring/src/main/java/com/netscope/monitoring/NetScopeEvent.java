package com.netscope.monitoring;

import java.time.Instant;
import java.util.UUID;

/** Immutable domain event published by NetScope monitoring. */
public sealed interface NetScopeEvent
        permits DeviceStatusChangedEvent, SentinelReportPublishedEvent {

    UUID eventId();

    Instant occurredAt();
}
