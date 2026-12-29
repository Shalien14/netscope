package com.netscope.traffic;

/** How a traffic entity was associated with a persistent NetScope device identifier. */
public enum AttributionMethod {
    /** An explicit operator-configured mapping (for example a named nftables counter binding). */
    STATIC_CONFIG,
    DHCP_LEASE,
    ROUTER_CLIENT,
    ARP_NEIGHBOR,
    NDP_NEIGHBOR,
    DEVICE_REGISTRY,
    IP_ONLY,
    NONE
}
