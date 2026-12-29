package com.netscope.api.dto;

import com.netscope.traffic.TrafficCounterDirection;
import com.netscope.traffic.TrafficSourceScope;
import java.util.List;

public record TrafficMeasurementDomainResponse(String domainId, String networkId, String segmentId,
        String sourceId, String observationPoint, List<String> addressScopes,
        TrafficCounterDirection direction, TrafficSourceScope measurementScope,
        boolean downstreamBehindNat, boolean identityCorrelatable) {}
