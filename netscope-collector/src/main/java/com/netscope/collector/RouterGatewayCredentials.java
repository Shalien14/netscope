package com.netscope.collector;

import java.util.Arrays;

/** Short-lived credentials. The secret is never included in string output or persisted by this type. */
public final class RouterGatewayCredentials implements AutoCloseable {
    private final String username;
    private char[] secret;

    private RouterGatewayCredentials(String username, char[] secret) {
        this.username = username;
        this.secret = secret.clone();
    }

    public static RouterGatewayCredentials of(String username, char[] secret) {
        if (username == null || username.isBlank()) throw new IllegalArgumentException("username must not be blank");
        if (secret == null || secret.length == 0) throw new IllegalArgumentException("secret must not be empty");
        return new RouterGatewayCredentials(username, secret);
    }

    public String username() {
        return username;
    }

    /** Returns a copy for the adapter transport; callers must clear their copy. */
    public synchronized char[] secretCopy() {
        if (secret == null) throw new IllegalStateException("credentials have been cleared");
        return secret.clone();
    }

    @Override
    public synchronized void close() {
        if (secret != null) {
            Arrays.fill(secret, '\0');
            secret = null;
        }
    }

    @Override
    public String toString() {
        return "RouterGatewayCredentials[username=" + username + ", secret=REDACTED]";
    }
}
