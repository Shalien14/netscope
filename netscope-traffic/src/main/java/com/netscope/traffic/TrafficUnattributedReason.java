package com.netscope.traffic;

/** Why measured bytes were not assigned to a device. */
public enum TrafficUnattributedReason {
    /** No address binding was active at measurement time. */
    NO_BINDING,
    /** A binding existed but could not be resolved to a NetScope device. */
    NO_DEVICE_MATCH,
    /** The only matching bindings were below the reliable attribution threshold. */
    LOW_CONFIDENCE,
    /** Address evidence disagreed with an existing binding (for example a different MAC). */
    CONFLICTING_BINDING
}
