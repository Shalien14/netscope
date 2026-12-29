package com.netscope.traffic;

import java.util.List;
import java.util.Optional;

public interface TrafficAttributionDecisionRepository {
    void saveAttributionDecision(TrafficAttributionDecision decision);
    Optional<TrafficAttributionDecision> findAttributionDecision(String measurementKey);
    List<TrafficAttributionDecision> findRecentAttributionDecisions(int limit);
}
