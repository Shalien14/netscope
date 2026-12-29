package com.netscope.collector;

/** Authentication schemes understood by the integration contract. */
public enum RouterGatewayAuthenticationMethod {
    NONE,
    USERNAME_PASSWORD,
    TOKEN,
    SNMP_COMMUNITY,
    SNMP_USM
}
