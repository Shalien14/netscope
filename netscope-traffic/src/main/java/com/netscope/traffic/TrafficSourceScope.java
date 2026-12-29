package com.netscope.traffic;

/**
 * What a collection source is allowed to describe.
 *
 * <p>{@link #NETWORK_TOTAL} is an operator-declared total for the monitored network at a known
 * vantage point (for example a gateway WAN interface). {@link #HOST_TRAFFIC} is traffic observed
 * on the collector host's interface and must never be presented as a whole-network total.
 * {@link #DEVICE_ACCOUNTING} is a per-device accounting domain whose entities are attributed to
 * devices.</p>
 */
public enum TrafficSourceScope {
    NETWORK_TOTAL,
    HOST_TRAFFIC,
    DEVICE_ACCOUNTING
}
