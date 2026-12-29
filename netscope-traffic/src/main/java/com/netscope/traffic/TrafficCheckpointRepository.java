package com.netscope.traffic;

import java.util.Optional;

/** Persistence boundary for cumulative counter checkpoints. */
public interface TrafficCheckpointRepository {
    Optional<TrafficCounterCheckpoint> findCheckpoint(String sourceId, String entityId);
}
