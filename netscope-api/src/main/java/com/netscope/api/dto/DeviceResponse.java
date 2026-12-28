package com.netscope.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record DeviceResponse(UUID id, List<String> ipAddresses, String macAddress,
                             String hostname, String interfaceName, List<String> discoverySources,
                             Instant firstSeen, Instant lastObserved, String monitoringStatus,
                             Instant lastMonitoringEvaluationTime) {}
