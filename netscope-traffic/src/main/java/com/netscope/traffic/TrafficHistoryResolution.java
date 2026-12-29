package com.netscope.traffic;

import java.util.Locale;

/** Rollup resolution for traffic history queries. */
public enum TrafficHistoryResolution {
    HOUR,
    DAY;

    public static TrafficHistoryResolution parse(String value) {
        if (value == null || value.isBlank()) return HOUR;
        try {
            return valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("resolution must be one of hour, day");
        }
    }
}
