package com.netscope.api.dto;

/**
 * Payload of a {@code resync.required} server-sent event. Clients must discard cached event-derived
 * state, refetch the REST resources they display, and then continue consuming live events.
 */
public record ResyncRequiredPayload(
        String reason,
        long requestedLastEventId,
        long oldestRetainedSequence,
        long latestSequence
) {}
