package com.netscope.traffic;

/** Describes whether a confidence distribution has usable measurement evidence. */
public enum TrafficConfidenceAvailability {
    NO_MEASUREMENTS,
    MEASURED_ZERO_BYTES,
    ATTRIBUTION_UNAVAILABLE,
    VALID
}
