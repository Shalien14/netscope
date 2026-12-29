package com.netscope.traffic;

/** Accounting scope of an interval measurement or hourly rollup. */
public enum TrafficMeasurementScope {
    NETWORK_TOTAL,
    HOST_TRAFFIC,
    DEVICE,
    UNATTRIBUTED
}
