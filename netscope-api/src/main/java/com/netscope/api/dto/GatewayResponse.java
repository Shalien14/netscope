package com.netscope.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record GatewayResponse(boolean available, String ipAddress, String interfaceName) {}
