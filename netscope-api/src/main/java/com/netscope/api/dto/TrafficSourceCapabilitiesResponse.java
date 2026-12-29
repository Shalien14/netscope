package com.netscope.api.dto;

public record TrafficSourceCapabilitiesResponse(
        boolean perDevice,
        boolean directional,
        boolean ipv6,
        boolean cumulativeCounters,
        boolean requiresElevatedPrivileges
) {}
