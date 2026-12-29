package com.netscope.api.dto;

import com.netscope.traffic.NetworkAccountingCapabilityStatus;
import com.netscope.traffic.TrafficCoverageStatus;
import java.time.Instant;
import java.util.List;

public record TrafficCoverageResponse(Instant assessedAt, NetworkAccountingCapabilityStatus capabilityStatus,
        TrafficCoverageStatus coverageStatus, List<TrafficMeasurementDomainResponse> domains,
        List<TrafficCoverageGapResponse> gaps, List<TrafficDomainOverlapResponse> overlaps) {}
