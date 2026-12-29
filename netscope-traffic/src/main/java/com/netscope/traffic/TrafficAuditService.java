package com.netscope.traffic;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.time.Instant;

/** Bounded, read-only access to persisted attribution and source-selection history. */
public final class TrafficAuditService {
    public static final int MAX_LIMIT = 1000;
    public static final int MAX_PAGE_SIZE = 100;
    private final TrafficAttributionDecisionRepository attribution;
    private final TrafficSourceSelectionRepository selection;

    public TrafficAuditService(TrafficAttributionDecisionRepository attribution,
                               TrafficSourceSelectionRepository selection) {
        this.attribution = Objects.requireNonNull(attribution, "attribution");
        this.selection = Objects.requireNonNull(selection, "selection");
    }
    public List<TrafficAttributionDecision> attributionDecisions(int limit) {
        validateLimit(limit);
        return attribution.findRecentAttributionDecisions(limit);
    }
    public TrafficAuditPage<TrafficAttributionDecision> attributionPage(int page, int pageSize, Instant snapshotAt) {
        validatePage(page, pageSize, snapshotAt);
        List<TrafficAttributionDecision> rows = attribution.findAttributionDecisions(page, pageSize + 1, snapshotAt);
        boolean more = rows.size() > pageSize;
        return new TrafficAuditPage<>(more ? rows.subList(0, pageSize) : rows, page, pageSize, more, snapshotAt);
    }
    public Optional<TrafficAttributionDecision> attributionDecision(String measurementKey) {
        return attribution.findAttributionDecision(Objects.requireNonNull(measurementKey, "measurementKey"));
    }
    public List<TrafficSourceSelectionDecision> sourceSelectionDecisions(String domainId, int limit) {
        validateLimit(limit);
        return selection.findSourceSelectionHistory(Objects.requireNonNull(domainId, "domainId"), limit);
    }
    public TrafficAuditPage<TrafficSourceSelectionDecision> sourceSelectionPage(String domainId, int page, int pageSize, Instant snapshotAt) {
        validatePage(page, pageSize, snapshotAt);
        List<TrafficSourceSelectionDecision> rows = selection.findSourceSelectionHistory(
                Objects.requireNonNull(domainId, "domainId"), page, pageSize + 1, snapshotAt);
        boolean more = rows.size() > pageSize;
        return new TrafficAuditPage<>(more ? rows.subList(0, pageSize) : rows, page, pageSize, more, snapshotAt);
    }
    public Optional<TrafficSourceSelectionDecision> sourceSelectionDecision(long decisionId) {
        if (decisionId < 1) throw new IllegalArgumentException("decisionId must be positive");
        return selection.findSourceSelectionDecision(decisionId);
    }
    private static void validateLimit(int limit) {
        if (limit < 1 || limit > MAX_LIMIT) throw new IllegalArgumentException("limit must be between 1 and " + MAX_LIMIT);
    }
    private static void validatePage(int page, int pageSize, Instant snapshotAt) {
        if (page < 1) throw new IllegalArgumentException("page must be at least 1");
        if (pageSize < 1 || pageSize > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("pageSize must be between 1 and " + MAX_PAGE_SIZE);
        }
        if (snapshotAt == null || snapshotAt.isAfter(Instant.now())) {
            throw new IllegalArgumentException("snapshotAt must not be in the future");
        }
        if (page > Integer.MAX_VALUE / pageSize) throw new IllegalArgumentException("page is out of range");
    }
}
