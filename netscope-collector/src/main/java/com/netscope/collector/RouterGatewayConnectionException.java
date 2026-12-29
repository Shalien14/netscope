package com.netscope.collector;

import java.util.Objects;

/** Safe, typed connection failure. Adapter detail and causes are intentionally not retained. */
public final class RouterGatewayConnectionException extends Exception {
    private final RouterGatewayFailureReason reason;

    public RouterGatewayConnectionException(RouterGatewayFailureReason reason, String safeDetail) {
        super(Objects.requireNonNull(reason, "reason").name());
        this.reason = reason;
    }

    public RouterGatewayConnectionException(RouterGatewayFailureReason reason, String safeDetail, Throwable cause) {
        // Do not retain adapter detail or cause: either may contain credentials or request data.
        super(Objects.requireNonNull(reason, "reason").name());
        this.reason = reason;
    }

    public RouterGatewayFailureReason reason() {
        return reason;
    }

}
