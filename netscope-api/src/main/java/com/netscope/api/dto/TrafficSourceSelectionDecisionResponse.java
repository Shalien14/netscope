package com.netscope.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.netscope.traffic.TrafficCounterDirection;
import com.netscope.traffic.TrafficSourceSelectionRejection;
import java.time.Instant;
import java.util.List;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record TrafficSourceSelectionDecisionResponse(
        String domainId, TrafficCounterDirection direction, String selectedSourceId,
        String selectionReason, Instant validFrom, Instant validUntil,
        List<TrafficSourceSelectionRejection> rejectedSources, Instant decidedAt, Long decisionId) {
    public TrafficSourceSelectionDecisionResponse(String domainId, TrafficCounterDirection direction,
            String selectedSourceId, String selectionReason, Instant validFrom, Instant validUntil,
            List<TrafficSourceSelectionRejection> rejectedSources, Instant decidedAt) {
        this(domainId, direction, selectedSourceId, selectionReason, validFrom, validUntil,
                rejectedSources, decidedAt, null);
    }
}
