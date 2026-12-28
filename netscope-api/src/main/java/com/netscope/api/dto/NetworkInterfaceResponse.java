package com.netscope.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record NetworkInterfaceResponse(String name, String displayName, String macAddress,
                                       String ipAddress, String status, boolean loopback) {}
