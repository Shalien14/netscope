package com.netscope.traffic;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/** Reconciles only domains that describe the same network, segment, vantage point and direction. */
public final class TrafficReconciliationService {
    private final TrafficQueryRepository repository;
    private final TrafficMeasurementDomainRepository domains;

    public TrafficReconciliationService(TrafficQueryRepository repository,
                                        TrafficMeasurementDomainRepository domains) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.domains = Objects.requireNonNull(domains, "domains");
    }

    public TrafficReconciliation reconcile(String domainId, Instant fromInclusive, Instant toInclusive,
                                           Instant generatedAt) {
        Objects.requireNonNull(fromInclusive, "fromInclusive");
        Objects.requireNonNull(toInclusive, "toInclusive");
        Objects.requireNonNull(generatedAt, "generatedAt");
        if (!fromInclusive.isBefore(toInclusive)) throw new IllegalArgumentException("from must be earlier than to");
        if (toInclusive.isAfter(generatedAt)) throw new IllegalArgumentException("to must not be in the future");
        List<TrafficMeasurementDomain> configured = domains.findAll();
        List<TrafficMeasurementDomain> aggregateDomains = configured.stream()
                .filter(domain -> domainId == null || domain.domainId().equals(domainId))
                .filter(domain -> domain.measurementScope() == TrafficSourceScope.NETWORK_TOTAL)
                .toList();
        TrafficAggregate empty = TrafficAggregate.empty();
        if (aggregateDomains.size() != 1) {
            return new TrafficReconciliation(generatedAt, fromInclusive, toInclusive, false,
                    empty, empty, empty, null, null, null, List.of(),
                    aggregateDomains.isEmpty()
                            ? "No compatible configured NETWORK_TOTAL domain exists for reconciliation."
                            : "Multiple NETWORK_TOTAL domains match; authoritative reconciliation is ambiguous.");
        }
        TrafficMeasurementDomain aggregateDomain = aggregateDomains.getFirst();
        List<TrafficMeasurementDomain> deviceDomains = configured.stream().filter(domain ->
                domain.measurementScope() == TrafficSourceScope.DEVICE_ACCOUNTING
                        && domain.networkId().equals(aggregateDomain.networkId())
                        && domain.segmentId().equals(aggregateDomain.segmentId())
                        && domain.observationPoint().equals(aggregateDomain.observationPoint())
                        && domain.direction() == aggregateDomain.direction()).toList();
        if (deviceDomains.size() != 1) {
            return new TrafficReconciliation(generatedAt, fromInclusive, toInclusive, false,
                    empty, empty, empty, null, null, null,
                    List.of(aggregateDomain.sourceId()),
                    deviceDomains.isEmpty()
                            ? "No compatible per-device domain exists for the selected aggregate domain."
                            : "Multiple compatible per-device domains match; authoritative reconciliation is ambiguous.");
        }
        TrafficMeasurementDomain deviceDomain = deviceDomains.getFirst();
        TrafficAggregate aggregate = repository.aggregateScopeForSource(TrafficMeasurementScope.NETWORK_TOTAL,
                aggregateDomain.sourceId(), fromInclusive, toInclusive);
        TrafficAggregate attributed = repository.aggregateScopeForSource(TrafficMeasurementScope.DEVICE,
                deviceDomain.sourceId(), fromInclusive, toInclusive);
        TrafficAggregate unattributed = repository.aggregateUnattributedForSource(deviceDomain.sourceId(),
                fromInclusive, toInclusive);
        List<String> sourceIds = List.of(aggregateDomain.sourceId(), deviceDomain.sourceId()).stream().distinct().sorted().toList();
        if (!aggregate.hasMeasurements()) {
            return new TrafficReconciliation(generatedAt, fromInclusive, toInclusive, false,
                    aggregate, attributed, unattributed, null, null, null, sourceIds,
                    "The selected authoritative aggregate period has no measured traffic.");
        }
        Long assignedUpload = sum(attributed.uploadBytes(), unattributed.uploadBytes());
        Long assignedDownload = sum(attributed.downloadBytes(), unattributed.downloadBytes());
        Long uploadDifference = difference(aggregate.uploadBytes(), assignedUpload);
        Long downloadDifference = difference(aggregate.downloadBytes(), assignedDownload);
        Double coverage = coverage(assignedUpload, assignedDownload, aggregate.uploadBytes(), aggregate.downloadBytes());
        return new TrafficReconciliation(generatedAt, fromInclusive, toInclusive, true, aggregate,
                attributed, unattributed, uploadDifference, downloadDifference, coverage, sourceIds,
                "Comparison is limited to compatible configured domains; unattributed traffic is not redistributed.");
    }

    private static Long sum(Long left, Long right) {
        if (left == null && right == null) return null;
        return Math.addExact(left == null ? 0 : left, right == null ? 0 : right);
    }
    private static Long difference(Long aggregate, Long assigned) {
        return aggregate == null || assigned == null ? null : aggregate - assigned;
    }
    private static Double coverage(Long upload, Long download, Long aggregateUpload, Long aggregateDownload) {
        long assigned = (upload == null ? 0 : upload) + (download == null ? 0 : download);
        long total = (aggregateUpload == null ? 0 : aggregateUpload) + (aggregateDownload == null ? 0 : aggregateDownload);
        return total == 0 ? null : Math.min(1.0, Math.max(0.0, ((double) assigned) / total));
    }
}
