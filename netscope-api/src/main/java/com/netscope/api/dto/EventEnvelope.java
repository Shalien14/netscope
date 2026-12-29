package com.netscope.api.dto;

import java.time.Instant;
import java.util.UUID;

/** Versioned JSON envelope carried as the data of every server-sent event. */
public record EventEnvelope<T>(
        int version,
        String type,
        long sequence,
        UUID eventId,
        Instant occurredAt,
        T payload
) {}
