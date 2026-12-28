package com.netscope.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record SubnetResponse(boolean available, String interfaceName, String localIpAddress,
                             String networkAddress, String broadcastAddress, Integer prefixLength) {}
