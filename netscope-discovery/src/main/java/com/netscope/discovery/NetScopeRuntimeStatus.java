package com.netscope.discovery;

import java.time.Instant;

/** Safe lifecycle information exposed by system management; it contains no configuration details. */
public record NetScopeRuntimeStatus(State state, Instant startedAt, Instant lastSuccessfulStartupAt,
                                    boolean collectorRunning, String detail) {
    public enum State { RUNNING, RESTARTING, RESETTING, STOPPED, ERROR }

    public NetScopeRuntimeStatus {
        if (state == null) throw new IllegalArgumentException("state is required");
    }

    public static NetScopeRuntimeStatus running(Instant startedAt, boolean collectorRunning) {
        return new NetScopeRuntimeStatus(State.RUNNING, startedAt, startedAt, collectorRunning,
                "NetScope runtime is operational.");
    }
}
