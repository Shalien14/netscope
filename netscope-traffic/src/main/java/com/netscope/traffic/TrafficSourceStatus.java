package com.netscope.traffic;

/** Last reported health of a traffic source (from the most recent collector cycle). */
public enum TrafficSourceStatus {
    ACTIVE,
    UNAVAILABLE,
    UNSUPPORTED
}
