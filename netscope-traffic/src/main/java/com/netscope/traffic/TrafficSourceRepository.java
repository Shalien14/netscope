package com.netscope.traffic;

import java.time.Instant;
import java.util.List;

/** Persistence boundary for traffic source metadata and latest source health. */
public interface TrafficSourceRepository {
    void saveSourceState(TrafficSource source, TrafficSourceHealth health, Instant seenAt);

    List<TrafficSourceState> findSourceStates();
}
