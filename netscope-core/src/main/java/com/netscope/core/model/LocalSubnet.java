package com.netscope.core.model;

public record LocalSubnet(
        String interfaceName,
        String localIpAddress,
        int prefixLength,
        String networkAddress,
        String broadcastAddress
) {}
