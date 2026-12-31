package com.netscope.discovery;

/** Safe wrapper for a lifecycle failure; the underlying exception is logged, not exposed to clients. */
public final class NetScopeManagementException extends RuntimeException {
    public NetScopeManagementException(String message, Throwable cause) {
        super(message, cause);
    }
}
