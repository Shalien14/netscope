package com.netscope.monitoring;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** Bounded historical access to completed health assessments. */
public interface NetworkHealthHistoryRepository {

    long save(NetworkHealthSnapshot snapshot, NetworkHealthAssessment assessment);

    Optional<StoredNetworkHealthSnapshot> findLatest();

    List<StoredNetworkHealthSnapshot> findRecent(int limit);

    List<StoredNetworkHealthSnapshot> findBetween(Instant fromInclusive, Instant toExclusive, int limit);
}
