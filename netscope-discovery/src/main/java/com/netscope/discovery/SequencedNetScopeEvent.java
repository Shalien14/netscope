package com.netscope.discovery;

import com.netscope.monitoring.NetScopeEvent;

import java.util.Objects;

/** A published event paired with the hub-local sequence used for SSE IDs and replay. */
public record SequencedNetScopeEvent(long sequence, NetScopeEvent event) {

    public SequencedNetScopeEvent {
        if (sequence <= 0) {
            throw new IllegalArgumentException("sequence must be positive");
        }
        Objects.requireNonNull(event, "event");
    }
}
