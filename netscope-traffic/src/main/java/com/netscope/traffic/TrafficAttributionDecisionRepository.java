package com.netscope.traffic;

import java.util.List;
import java.util.Optional;
import java.time.Instant;

public interface TrafficAttributionDecisionRepository {
    void saveAttributionDecision(TrafficAttributionDecision decision);
    Optional<TrafficAttributionDecision> findAttributionDecision(String measurementKey);
    List<TrafficAttributionDecision> findRecentAttributionDecisions(int limit);
    List<TrafficAttributionDecision> findAttributionDecisions(int page, int pageSize, Instant snapshotAt);
}
