package com.netscope.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.netscope.monitoring.HealthStatus;
import com.netscope.monitoring.NetworkQuality;
import java.time.Instant;
import java.util.List;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record HealthResponse(Long snapshotId, Instant snapshotTimestamp,
                             HealthStatus overallStatus, HealthStatus gatewayStatus,
                             HealthStatus externalConnectivityStatus, HealthStatus dnsStatus,
                             DnsHealthResponse dns, LatencyResponse gatewayLatency,
                             LatencyResponse externalLatency, LatencyResponse dnsLatency,
                             PacketLossResponse gatewayPacketLoss,
                             PacketLossResponse externalPacketLoss,
                             NetworkQuality networkQuality, List<String> qualityFindings,
                             String assessmentExplanation, List<String> assessmentConditions,
                             List<String> contributingMeasurements, Instant assessedAt) {}
