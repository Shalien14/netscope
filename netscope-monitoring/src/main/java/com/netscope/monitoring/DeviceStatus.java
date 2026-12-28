package com.netscope.monitoring;

/** Availability state maintained independently from the persisted device record. */
public enum DeviceStatus {
    UNKNOWN,
    ONLINE,
    SUSPECTED_OFFLINE,
    OFFLINE
}
