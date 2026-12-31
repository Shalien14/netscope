package com.netscope.discovery;

/** Indicates that the runtime manager has begun permanent shutdown. */
public final class NetScopeManagementShutdownException extends RuntimeException {
    public NetScopeManagementShutdownException() {
        super("NetScope runtime manager is shutting down.");
    }
}
