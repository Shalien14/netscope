package com.netscope.core.model;

public record NetworkInterfaceInfo(
        String name,
        String displayName,
        String macAddress,
        String ipAddress,
        boolean up,
        boolean loopback
) {}
