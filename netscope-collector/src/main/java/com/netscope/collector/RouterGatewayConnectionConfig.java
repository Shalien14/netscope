package com.netscope.collector;

import java.time.Duration;
import java.util.Objects;

/** Ephemeral, non-secret connection settings supplied to an adapter. */
public record RouterGatewayConnectionConfig(
        String host,
        int port,
        RouterGatewayProtocol protocol,
        Duration connectTimeout,
        Duration readTimeout,
        Duration pollingInterval,
        RouterGatewayAuthenticationMethod authenticationMethod
) {
    public RouterGatewayConnectionConfig {
        if (host == null || host.isBlank()) throw new IllegalArgumentException("host must not be blank");
        if (host.chars().anyMatch(Character::isWhitespace)) throw new IllegalArgumentException("host must not contain whitespace");
        if (port < 1 || port > 65535) throw new IllegalArgumentException("port must be between 1 and 65535");
        Objects.requireNonNull(protocol, "protocol");
        requirePositive(connectTimeout, "connectTimeout");
        requirePositive(readTimeout, "readTimeout");
        requirePositive(pollingInterval, "pollingInterval");
        Objects.requireNonNull(authenticationMethod, "authenticationMethod");
    }

    /** Router integrations are intentionally read-only in this framework. */
    public boolean readOnly() {
        return true;
    }

    private static void requirePositive(Duration duration, String name) {
        Objects.requireNonNull(duration, name);
        if (duration.isZero() || duration.isNegative()) throw new IllegalArgumentException(name + " must be positive");
    }
}
