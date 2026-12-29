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

import java.time.Instant;
import java.util.List;

final class TrafficResponseMapper {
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
