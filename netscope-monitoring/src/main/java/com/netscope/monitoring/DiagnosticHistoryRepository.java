package com.netscope.monitoring;

import java.util.List;
import java.util.Optional;

/** Storage-independent contract for persisted Sentinel reports. */
public interface DiagnosticHistoryRepository {
    long save(DiagnosticReport report);

    Optional<StoredDiagnosticReport> findLatest();

    List<StoredDiagnosticReport> findRecent(int limit);

    Optional<StoredDiagnosticReport> findById(long id);
}
