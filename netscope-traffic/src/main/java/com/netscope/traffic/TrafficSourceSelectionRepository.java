package com.netscope.traffic;

import java.util.List;
import java.util.Optional;
import java.time.Instant;

public interface TrafficSourceSelectionRepository {
    void saveSourceSelection(TrafficSourceSelectionDecision decision);
    List<TrafficSourceSelectionDecision> findSourceSelectionHistory(String domainId, int limit);
    List<TrafficSourceSelectionDecision> findSourceSelectionHistory(String domainId, int page, int pageSize, Instant snapshotAt);
    Optional<TrafficSourceSelectionDecision> findSourceSelectionDecision(long decisionId);
}
