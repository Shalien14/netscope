package com.netscope.discovery;

/** Raised briefly when a runtime is being replaced. */
public final class NetScopeRuntimeUnavailableException extends RuntimeException {
    public NetScopeRuntimeUnavailableException() {
        super("NetScope runtime is temporarily unavailable.");
    }
}
