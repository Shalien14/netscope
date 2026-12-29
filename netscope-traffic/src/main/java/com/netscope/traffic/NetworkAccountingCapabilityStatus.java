package com.netscope.traffic;

/** Capability state is independent of the current health of any source. */
public enum NetworkAccountingCapabilityStatus {
    SUPPORTED, PARTIAL, UNSUPPORTED, UNCONFIGURED, UNAVAILABLE
}
