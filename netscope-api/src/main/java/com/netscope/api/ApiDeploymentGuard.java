package com.netscope.api;

import java.net.InetAddress;
import java.net.UnknownHostException;

/** Refuses unsafe non-loopback listeners unless remote access is explicitly secured. */
public final class ApiDeploymentGuard {
    private ApiDeploymentGuard() {}

    public static void validate(String bindAddress, boolean remoteAccessEnabled,
                                boolean tlsEnabled, String username, String password) {
        if (bindAddress == null || bindAddress.isBlank()) {
            throw new IllegalStateException("API bind address must be explicitly configured");
        }
        final boolean loopback;
        try {
            loopback = InetAddress.getByName(bindAddress).isLoopbackAddress();
        } catch (UnknownHostException exception) {
            throw new IllegalStateException("API bind address could not be resolved", exception);
        }
        if (loopback) return;
        if (!remoteAccessEnabled) {
            throw new IllegalStateException("Non-loopback API binding requires netscope.api.remote-access-enabled=true");
        }
        if (!tlsEnabled) {
            throw new IllegalStateException("Remote API access requires server.ssl.enabled=true");
        }
        if (username == null || username.isBlank() || password == null || password.isBlank()) {
            throw new IllegalStateException(
                    "Remote API access requires NETSCOPE_API_USERNAME and NETSCOPE_API_PASSWORD");
        }
    }
}
