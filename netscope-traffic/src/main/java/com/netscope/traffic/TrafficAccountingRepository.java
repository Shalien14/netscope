package com.netscope.traffic;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

/** Transactional writes used by traffic accounting and binding management. */
public interface TrafficAccountingRepository
        extends TrafficSourceRepository, TrafficAddressBindingRepository, TrafficCheckpointRepository,
        TrafficAttributionDecisionRepository, TrafficSourceSelectionRepository {

    /** Atomically applies a checkpoint update plus measurements and rollups. Must be idempotent. */
    void applyAccounting(AccountingCommit commit);

    /** Removes raw interval rows whose end is strictly before {@code before}. Rollups stay durable. */
    void pruneRawMeasurements(Instant before);

    /** Persistent device IDs from the existing device registry; read-only, never modified. */
    Set<UUID> findKnownDeviceIds();
}
