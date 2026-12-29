package com.netscope.traffic;

import java.util.Locale;

/** Sort order for the per-device usage ranking. */
public enum DeviceUsageSort {
    TOTAL,
    UPLOAD,
    DOWNLOAD;

    public static DeviceUsageSort parse(String value) {
        if (value == null || value.isBlank()) return TOTAL;
        try {
            return valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("sort must be one of total, upload, download");
        }
    }
}
