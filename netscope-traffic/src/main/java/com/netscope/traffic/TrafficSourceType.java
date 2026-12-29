package com.netscope.traffic;

/** The kind of measurement adapter that produced a source. */
public enum TrafficSourceType {
    LINUX_INTERFACE,
    MACOS_INTERFACE,
    LINUX_NFTABLES,
    LINUX_CONNTRACK,
    SNMP_INTERFACE,
    ROUTER_API,
    FLOW_EXPORT,
    PCAP,
    EBPF,
    ENDPOINT_AGENT
}
