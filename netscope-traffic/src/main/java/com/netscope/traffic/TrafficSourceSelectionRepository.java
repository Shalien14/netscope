package com.netscope.traffic;

import java.util.List;

public interface TrafficSourceSelectionRepository {
    void saveSourceSelection(TrafficSourceSelectionDecision decision);
    List<TrafficSourceSelectionDecision> findSourceSelectionHistory(String domainId, int limit);
}
