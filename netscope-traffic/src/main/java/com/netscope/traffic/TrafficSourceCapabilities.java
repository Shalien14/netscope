package com.netscope.traffic;

/** Declares what a source can and cannot measure. Used to keep per-device claims honest. */
public record TrafficSourceCapabilities(
        boolean perDevice,
        boolean directional,
        boolean ipv6,
        boolean cumulativeCounters,
        boolean requiresElevatedPrivileges
) {
    public static TrafficSourceCapabilities hostInterface() {
        return new TrafficSourceCapabilities(false, true, true, true, false);
    }

    public static TrafficSourceCapabilities unsupported() {
        return new TrafficSourceCapabilities(false, false, false, false, false);
    }
}
