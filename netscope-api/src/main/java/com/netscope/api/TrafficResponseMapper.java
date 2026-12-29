package com.netscope.api;

import com.netscope.api.dto.TrafficDeviceUsageDetailResponse;
import com.netscope.api.dto.TrafficCoverageResponse;
import com.netscope.api.dto.TrafficCoverageGapResponse;
import com.netscope.api.dto.TrafficDomainOverlapResponse;
import com.netscope.api.dto.TrafficMeasurementDomainResponse;
import com.netscope.api.dto.TrafficDeviceUsageListResponse;
import com.netscope.api.dto.TrafficDeviceUsageResponse;
import com.netscope.api.dto.TrafficHistoryBucketResponse;
import com.netscope.api.dto.TrafficHistoryResponse;
import com.netscope.api.dto.TrafficRateResponse;
import com.netscope.api.dto.TrafficRatesResponse;
import com.netscope.api.dto.TrafficScopeRateResponse;
import com.netscope.api.dto.TrafficSourceCapabilitiesResponse;
import com.netscope.api.dto.TrafficSourceHealthResponse;
import com.netscope.api.dto.TrafficSourceResponse;
import com.netscope.api.dto.TrafficSourcesResponse;
import com.netscope.api.dto.TrafficTimeWindowResponse;
import com.netscope.api.dto.TrafficUnattributedBreakdownResponse;
import com.netscope.api.dto.TrafficUnattributedResponse;
import com.netscope.api.dto.TrafficUsageSummaryResponse;
import com.netscope.api.dto.TrafficUsageTotalsResponse;
import com.netscope.api.dto.TrafficAttributionDecisionResponse;
import com.netscope.api.dto.TrafficSourceSelectionDecisionResponse;
import com.netscope.api.dto.TrafficReconciliationResponse;
import com.netscope.api.dto.TrafficComparisonScopeResponse;
import com.netscope.api.dto.TrafficPeriodComparisonResponse;
import com.netscope.api.dto.TrafficConfidenceBucketResponse;
import com.netscope.api.dto.TrafficConfidenceDistributionResponse;
import com.netscope.traffic.DeviceUsageSort;
import com.netscope.traffic.TrafficDeviceUsage;
import com.netscope.traffic.TrafficDeviceUsageDetail;
import com.netscope.traffic.TrafficCoverageAssessment;
import com.netscope.traffic.TrafficHistory;
import com.netscope.traffic.TrafficPeriod;
import com.netscope.traffic.TrafficRate;
import com.netscope.traffic.TrafficRates;
import com.netscope.traffic.TrafficScopeRate;
import com.netscope.traffic.TrafficSourceState;
import com.netscope.traffic.TrafficTimeWindow;
import com.netscope.traffic.TrafficUnattributedBreakdown;
import com.netscope.traffic.TrafficUnattributedSummary;
import com.netscope.traffic.TrafficUsageAggregator;
import com.netscope.traffic.TrafficUsageSummary;
import com.netscope.traffic.TrafficUsageTotals;
import com.netscope.traffic.TrafficAttributionDecision;
import com.netscope.traffic.TrafficReconciliation;
import com.netscope.traffic.TrafficSourceSelectionDecision;
import com.netscope.traffic.TrafficPeriodComparison;
import com.netscope.traffic.TrafficComparisonScope;
import com.netscope.traffic.TrafficConfidenceDistribution;
import com.netscope.traffic.TrafficConfidenceBucket;

import java.time.Instant;
import java.util.List;
import java.util.regex.Pattern;

final class TrafficResponseMapper {
    private static final Pattern SENSITIVE_VALUE = Pattern.compile(
            "(?i)([\\\"']?(?:authorization|password|passwd|token|secret|api[-_]?key)[\\\"']?\\s*[:=]\\s*[\\\"']?)([^\\\"'\\s&,;]+)");
    private static final Pattern BEARER_VALUE = Pattern.compile(
            "(?i)(?:authorization\\s*[:=]\\s*)?bearer\\s+[^\\s,;\\\"']+");
    private TrafficResponseMapper() {}

    static TrafficTimeWindowResponse window(TrafficTimeWindow window) {
        return new TrafficTimeWindowResponse(window.fromInclusive(), window.toInclusive());
    }

    static TrafficUsageTotalsResponse totals(TrafficUsageTotals totals) {
        return new TrafficUsageTotalsResponse(totals.valueKind(), totals.uploadBytes(), totals.downloadBytes(),
                totals.measurementCount(), totals.lastMeasuredAt(), totals.stale(), totals.detail());
    }

    static TrafficUsageSummaryResponse summary(TrafficUsageSummary summary) {
        return new TrafficUsageSummaryResponse(summary.generatedAt(), summary.period(), window(summary.window()),
                totals(summary.hostTraffic()), totals(summary.networkTotal()), totals(summary.perDevice()),
                totals(summary.unattributed()));
    }

    static TrafficScopeRateResponse scopeRate(TrafficScopeRate rate) {
        return new TrafficScopeRateResponse(rate.scope(), rate.valueKind(), rate.uploadBytesPerSecond(),
                rate.downloadBytesPerSecond(), rate.stale(), rate.detail(), rate.sourceIds());
    }

    static TrafficRateResponse rate(TrafficRate rate) {
        return new TrafficRateResponse(rate.sourceId(), rate.entityId(), rate.scope(), rate.deviceId(),
                rate.valueKind(), rate.confidence(), rate.uploadBytesPerSecond(), rate.downloadBytesPerSecond(),
                rate.intervalStart(), rate.intervalEnd(), rate.durationNanos(), rate.computedAt(), rate.stale());
    }

    static TrafficRatesResponse rates(TrafficRates rates) {
        return new TrafficRatesResponse(rates.generatedAt(), rates.staleAfterSeconds(),
                rates.scopes().stream().map(TrafficResponseMapper::scopeRate).toList(),
                rates.entities().stream().map(TrafficResponseMapper::rate).toList());
    }

    static TrafficDeviceUsageResponse deviceUsage(TrafficDeviceUsage usage) {
        return new TrafficDeviceUsageResponse(usage.deviceId(), usage.uploadBytes(), usage.downloadBytes(),
                usage.measurementCount(), usage.lastMeasuredAt(), usage.attributionMethod(),
                usage.confidence(), usage.sourceId());
    }

    static TrafficDeviceUsageListResponse deviceUsageList(
            TrafficPeriod period, Instant now, DeviceUsageSort sort, int limit,
            List<TrafficDeviceUsage> devices) {
        return new TrafficDeviceUsageListResponse(now, period,
                window(TrafficUsageAggregator.window(period, now)), sort, limit, devices.size(),
                devices.stream().map(TrafficResponseMapper::deviceUsage).toList());
    }

    static TrafficDeviceUsageDetailResponse deviceUsageDetail(TrafficDeviceUsageDetail detail) {
        return new TrafficDeviceUsageDetailResponse(detail.deviceId(), detail.period(), window(detail.window()),
                detail.valueKind(), detail.uploadBytes(), detail.downloadBytes(), detail.measurementCount(),
                detail.lastMeasuredAt(), detail.stale(), detail.attributionMethod(), detail.confidence(),
                detail.detail());
    }

    static TrafficHistoryBucketResponse historyBucket(
            com.netscope.traffic.TrafficHistoryBucket bucket) {
        return new TrafficHistoryBucketResponse(bucket.bucketStart(), bucket.valueKind(),
                bucket.uploadBytes(), bucket.downloadBytes(), bucket.measurementCount());
    }

    static TrafficHistoryResponse history(TrafficHistory history) {
        return new TrafficHistoryResponse(history.generatedAt(), history.resolution(),
                window(history.effectiveWindow()), history.scope(), history.deviceId(), history.valueKind(),
                history.detail(), history.buckets().size(),
                history.buckets().stream().map(TrafficResponseMapper::historyBucket).toList());
    }

    static TrafficUnattributedBreakdownResponse breakdown(TrafficUnattributedBreakdown value) {
        return new TrafficUnattributedBreakdownResponse(value.key(), value.uploadBytes(),
                value.downloadBytes(), value.measurementCount());
    }

    static TrafficUnattributedResponse unattributed(TrafficUnattributedSummary summary) {
        return new TrafficUnattributedResponse(summary.generatedAt(), summary.period(), window(summary.window()),
                summary.valueKind(), summary.uploadBytes(), summary.downloadBytes(), summary.measurementCount(),
                summary.lastMeasuredAt(), summary.stale(), summary.detail(),
                summary.byReason().stream().map(TrafficResponseMapper::breakdown).toList(),
                summary.bySource().stream().map(TrafficResponseMapper::breakdown).toList());
    }

    static TrafficSourceResponse source(TrafficSourceState state) {
        return new TrafficSourceResponse(
                state.source().sourceId(), state.source().type(), state.source().scope(),
                state.source().displayName(), state.source().platform(), state.source().description(),
                new TrafficSourceCapabilitiesResponse(
                        state.source().capabilities().perDevice(),
                        state.source().capabilities().directional(),
                        state.source().capabilities().ipv6(),
                        state.source().capabilities().cumulativeCounters(),
                        state.source().capabilities().requiresElevatedPrivileges()),
                new TrafficSourceHealthResponse(state.health().status(), state.health().detail(),
                        state.health().lastAttemptAt(), state.health().lastSuccessAt()),
                state.firstSeenAt(), state.lastSeenAt());
    }

    static TrafficSourcesResponse sources(Instant now, List<TrafficSourceState> states) {
        return new TrafficSourcesResponse(now, states.size(),
                states.stream().map(TrafficResponseMapper::source).toList());
    }

    static TrafficAttributionDecisionResponse attribution(TrafficAttributionDecision value) {
        return new TrafficAttributionDecisionResponse(value.measurementKey(), value.sourceId(),
                value.sourceReportedDeviceId(), value.resolvedDeviceId(), value.confidence(), value.reason(),
                redact(value.evidence()), value.evidenceAt(), value.networkId(), value.segmentId(), value.decidedAt());
    }
    static TrafficSourceSelectionDecisionResponse selection(TrafficSourceSelectionDecision value) {
        return new TrafficSourceSelectionDecisionResponse(value.domainId(), value.direction(),
                value.selectedSourceId(), redact(value.selectionReason()), value.validFrom(), value.validUntil(),
                value.rejectedSources().stream().map(rejection -> new com.netscope.traffic.TrafficSourceSelectionRejection(
                        rejection.sourceId(), redact(rejection.reason()))).toList(), value.decidedAt(), value.decisionId());
    }

    static TrafficSourceSelectionDecisionResponse selection(TrafficSourceSelectionDecision value, long decisionId) {
        return new TrafficSourceSelectionDecisionResponse(value.domainId(), value.direction(),
                value.selectedSourceId(), redact(value.selectionReason()), value.validFrom(), value.validUntil(),
                value.rejectedSources().stream().map(rejection -> new com.netscope.traffic.TrafficSourceSelectionRejection(
                        rejection.sourceId(), redact(rejection.reason()))).toList(), value.decidedAt(), decisionId);
    }
    private static String redact(String value) {
        if (value == null) return null;
        String bearerRedacted = BEARER_VALUE.matcher(value).replaceAll("Authorization: Bearer [REDACTED]");
        return SENSITIVE_VALUE.matcher(bearerRedacted).replaceAll(match -> match.group(1) + "[REDACTED]");
    }
    static TrafficReconciliationResponse reconciliation(TrafficReconciliation value) {
        return new TrafficReconciliationResponse(value.generatedAt(), value.fromInclusive(), value.toInclusive(),
                value.comparable(), usageTotals(value.aggregate()), usageTotals(value.attributed()),
                usageTotals(value.unattributed()), value.uploadDifference(), value.downloadDifference(),
                value.measuredCoverage(), value.sourceIds(), value.detail());
    }
    private static TrafficUsageTotalsResponse usageTotals(com.netscope.traffic.TrafficAggregate value) {
        return new TrafficUsageTotalsResponse(value.hasMeasurements() ? com.netscope.traffic.TrafficValueKind.MEASURED
                : com.netscope.traffic.TrafficValueKind.UNSUPPORTED, value.uploadBytes(), value.downloadBytes(),
                value.measurementCount(), value.lastMeasuredAt(), false, null);
    }

    static TrafficPeriodComparisonResponse comparison(TrafficPeriodComparison value) {
        return new TrafficPeriodComparisonResponse(value.generatedAt(), value.period(),
                value.windows().timezone(), window(value.windows().current()), window(value.windows().previous()),
                value.scopes().stream().map(TrafficResponseMapper::comparisonScope).toList());
    }

    private static TrafficComparisonScopeResponse comparisonScope(TrafficComparisonScope value) {
        return new TrafficComparisonScopeResponse(value.scope(), value.currentAvailable(),
                value.previousAvailable(), value.current().uploadBytes(), value.current().downloadBytes(),
                value.current().measurementCount(), value.previous().uploadBytes(), value.previous().downloadBytes(),
                value.previous().measurementCount(), value.uploadDifference(), value.downloadDifference(),
                value.uploadPercentageChange(), value.downloadPercentageChange(), value.detail());
    }

    static TrafficConfidenceDistributionResponse confidenceDistribution(TrafficConfidenceDistribution value) {
        return new TrafficConfidenceDistributionResponse(value.generatedAt(), value.period(), window(value.window()),
                value.available(), value.availability().name(), value.detail(), value.buckets().stream()
                        .map(TrafficResponseMapper::confidenceBucket).toList());
    }

    private static TrafficConfidenceBucketResponse confidenceBucket(TrafficConfidenceBucket value) {
        return new TrafficConfidenceBucketResponse(value.category(), value.confidence(), value.unattributed(),
                value.uploadBytes(), value.downloadBytes(), value.measurementCount());
    }

    static TrafficCoverageResponse coverage(TrafficCoverageAssessment assessment) {
        return new TrafficCoverageResponse(assessment.assessedAt(), assessment.capabilityStatus(),
                assessment.coverageStatus(), assessment.domains().stream().map(domain ->
                new TrafficMeasurementDomainResponse(domain.domainId(), domain.networkId(), domain.segmentId(),
                        domain.sourceId(), domain.observationPoint(), domain.addressScopes(),
                        domain.direction(), domain.measurementScope(), domain.downstreamBehindNat(),
                        domain.identityCorrelatable())).toList(),
                assessment.gaps().stream().map(gap -> new TrafficCoverageGapResponse(gap.reason(),
                        gap.segmentId(), gap.sourceId(), gap.detail())).toList(),
                assessment.overlaps().stream().map(overlap -> new TrafficDomainOverlapResponse(
                        overlap.firstDomainId(), overlap.secondDomainId(), overlap.reason())).toList());
    }
}
