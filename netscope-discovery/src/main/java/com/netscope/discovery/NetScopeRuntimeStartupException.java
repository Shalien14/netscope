package com.netscope.discovery;

/** Startup failure that carries a runtime graph allocated before startup completed. */
public final class NetScopeRuntimeStartupException extends Exception {
    private final NetScopeRuntime partialRuntime;

    public NetScopeRuntimeStartupException(String message, NetScopeRuntime partialRuntime,
                                           Throwable cause) {
        super(message, cause);
        this.partialRuntime = partialRuntime;
    }

    public NetScopeRuntime partialRuntime() { return partialRuntime; }
}
