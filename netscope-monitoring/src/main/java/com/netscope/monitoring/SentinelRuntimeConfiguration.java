package com.netscope.monitoring;

import java.time.Duration;
import java.util.Objects;

/** Application-level Sentinel enablement and evidence freshness settings. */
public record SentinelRuntimeConfiguration(
        boolean enabled,
        SentinelConfiguration diagnosticConfiguration
) {
    public static final String ENABLED_PROPERTY = "netscope.sentinel.enabled";
    public static final String MAX_EVIDENCE_AGE_SECONDS_PROPERTY =
            "netscope.sentinel.max-evidence-age-seconds";

    public SentinelRuntimeConfiguration {
        Objects.requireNonNull(diagnosticConfiguration, "diagnosticConfiguration");
    }

    public static SentinelRuntimeConfiguration defaults() {
        return new SentinelRuntimeConfiguration(true, SentinelConfiguration.defaults());
    }

    public static SentinelRuntimeConfiguration fromSystemProperties() {
        String enabledValue = System.getProperty(ENABLED_PROPERTY, "true");
        if (!enabledValue.equalsIgnoreCase("true") && !enabledValue.equalsIgnoreCase("false")) {
            throw new IllegalArgumentException(ENABLED_PROPERTY + " must be true or false");
        }
        long maxAgeSeconds;
        try {
            maxAgeSeconds = Long.parseLong(System.getProperty(
                    MAX_EVIDENCE_AGE_SECONDS_PROPERTY, "300"));
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException(
                    MAX_EVIDENCE_AGE_SECONDS_PROPERTY + " must be a positive integer", exception);
        }
        return new SentinelRuntimeConfiguration(
                Boolean.parseBoolean(enabledValue),
                new SentinelConfiguration(Duration.ofSeconds(maxAgeSeconds)));
    }
}
