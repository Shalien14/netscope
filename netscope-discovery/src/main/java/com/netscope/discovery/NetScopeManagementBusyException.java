package com.netscope.discovery;

/** Indicates that another restart or reset is already in progress. */
public final class NetScopeManagementBusyException extends RuntimeException {
    public NetScopeManagementBusyException() {
        super("Another NetScope management operation is already in progress.");
    }
}
