package com.netscope.api;

/** Names used for server-sent event types and matching envelope {@code type} values. */
public final class SseEventTypes {
    public static final String DEVICE_STATUS_CHANGED = "device.status.changed";
    public static final String SENTINEL_REPORT_PUBLISHED = "sentinel.report.published";
    public static final String RESYNC_REQUIRED = "resync.required";
    public static final String REPLAY_UNAVAILABLE_REASON = "REPLAY_UNAVAILABLE";

    private SseEventTypes() {}
}
