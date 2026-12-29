package com.netscope.traffic;

import java.util.Locale;

/** Calendar period window in UTC. */
public enum TrafficPeriod {
    DAY,
    WEEK,
    MONTH,
    TOTAL;

    public static TrafficPeriod parse(String value) {
        if (value == null || value.isBlank()) return DAY;
        try {
            return valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("period must be one of day, week, month, total");
        }
    }
}
