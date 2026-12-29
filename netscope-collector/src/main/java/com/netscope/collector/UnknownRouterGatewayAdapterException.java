package com.netscope.collector;

public final class UnknownRouterGatewayAdapterException extends IllegalArgumentException {
    public UnknownRouterGatewayAdapterException(String adapterId) {
        super("Unknown router gateway adapter: " + adapterId);
    }
}
