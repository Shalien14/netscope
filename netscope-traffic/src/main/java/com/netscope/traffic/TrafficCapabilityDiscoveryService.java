package com.netscope.traffic;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Deterministically assesses configured per-device coverage from source metadata and health. */
public final class TrafficCapabilityDiscoveryService {
    public TrafficCoverageAssessment assess(List<TrafficSourceState> sources,
            List<TrafficMeasurementDomain> domains, Set<String> expectedSegments,
            Instant now, Duration staleAfter) {
        Objects.requireNonNull(sources); Objects.requireNonNull(domains); Objects.requireNonNull(expectedSegments);
        Objects.requireNonNull(now); Objects.requireNonNull(staleAfter);
        if (staleAfter.isNegative() || staleAfter.isZero()) throw new IllegalArgumentException("staleAfter must be positive");
        List<TrafficCoverageGap> gaps = new ArrayList<>();
        Set<String> domainSegments = new HashSet<>();
        Set<String> configuredSourceIds = new HashSet<>();
        Map<String, boolean[]> coveredDirections = new HashMap<>();
        boolean anyDeviceSource = false;
        boolean anyUsableDeviceDomain = false;
        boolean unavailable = false;
        for (TrafficSourceState state : sources) {
            TrafficSource source = state.source();
            if (source.capabilities().perDevice() && source.scope() == TrafficSourceScope.DEVICE_ACCOUNTING) anyDeviceSource = true;
        }
        if (domains.isEmpty()) {
            gaps.add(new TrafficCoverageGap(TrafficCoverageGapReason.SOURCE_NOT_CONFIGURED, null, null,
                    "No measurement domains are configured"));
        }
        for (TrafficMeasurementDomain domain : domains) {
            domainSegments.add(domain.segmentId());
            configuredSourceIds.add(domain.sourceId());
            TrafficSourceState state = sources.stream().filter(s -> s.source().sourceId().equals(domain.sourceId())).findFirst().orElse(null);
            if (state == null) {
                gaps.add(new TrafficCoverageGap(TrafficCoverageGapReason.SOURCE_NOT_CONFIGURED, domain.segmentId(), domain.sourceId(), "Configured source has not reported"));
                continue;
            }
            if (state.source().scope() != TrafficSourceScope.DEVICE_ACCOUNTING || !state.source().capabilities().perDevice()) {
                gaps.add(new TrafficCoverageGap(TrafficCoverageGapReason.INTERFACE_COUNTERS_ONLY, domain.segmentId(), domain.sourceId(), "Source reports interface or aggregate counters only"));
                continue;
            }
            if (domain.downstreamBehindNat()) {
                gaps.add(new TrafficCoverageGap(TrafficCoverageGapReason.DOWNSTREAM_HIDDEN_BEHIND_NAT,
                        domain.segmentId(), domain.sourceId(), "Downstream device identity is hidden at this observation point by NAT"));
                continue;
            }
            if (!domain.identityCorrelatable()) {
                gaps.add(new TrafficCoverageGap(TrafficCoverageGapReason.IDENTITY_UNCORRELATABLE,
                        domain.segmentId(), domain.sourceId(), "Source identities cannot be reliably matched to registered devices"));
                continue;
            }
            if (state.health().status() != TrafficSourceStatus.ACTIVE
                    || !isFresh(state.health().lastAttemptAt(), now, staleAfter)
                    || state.health().lastSuccessAt() == null
                    || !isFresh(state.health().lastSuccessAt(), now, staleAfter)) {
                gaps.add(new TrafficCoverageGap(TrafficCoverageGapReason.SOURCE_STALE, domain.segmentId(), domain.sourceId(), "Per-device source is unavailable or stale"));
                continue;
            }
            if (domain.direction() == TrafficCounterDirection.BOTH && !state.source().capabilities().directional()) {
                gaps.add(new TrafficCoverageGap(TrafficCoverageGapReason.DIRECTION_NOT_COVERED, domain.segmentId(), domain.sourceId(), "Source does not report both traffic directions"));
                continue;
            }
            boolean[] directions = coveredDirections.computeIfAbsent(domain.segmentId(), ignored -> new boolean[2]);
            if (domain.direction() == TrafficCounterDirection.BOTH || domain.direction() == TrafficCounterDirection.UPLOAD) directions[0] = true;
            if (domain.direction() == TrafficCounterDirection.BOTH || domain.direction() == TrafficCounterDirection.DOWNLOAD) directions[1] = true;
            anyUsableDeviceDomain = true;
        }
        for (TrafficSourceState state : sources) {
            if (configuredSourceIds.contains(state.source().sourceId())
                    && (state.health().status() == TrafficSourceStatus.UNAVAILABLE
                    || !isFresh(state.health().lastAttemptAt(), now, staleAfter))) unavailable = true;
        }
        for (String segment : expectedSegments) if (!domainSegments.contains(segment)) {
            gaps.add(new TrafficCoverageGap(TrafficCoverageGapReason.SEGMENT_NOT_MONITORED, segment, null, "Network segment has no configured measurement domain"));
        }
        for (String segment : domainSegments) {
            boolean[] directions = coveredDirections.get(segment);
            if (directions != null && directions[0] != directions[1]) {
                gaps.add(new TrafficCoverageGap(TrafficCoverageGapReason.DIRECTION_NOT_COVERED, segment, null,
                        directions[0] ? "Download is not covered for this network segment" : "Upload is not covered for this network segment"));
            }
        }
        List<TrafficDomainOverlap> overlaps = detectOverlaps(domains);
        TrafficCoverageStatus coverage;
        NetworkAccountingCapabilityStatus capability;
        if (domains.isEmpty()) {
            coverage = TrafficCoverageStatus.UNCONFIGURED;
            capability = anyDeviceSource ? NetworkAccountingCapabilityStatus.UNCONFIGURED : NetworkAccountingCapabilityStatus.UNCONFIGURED;
            if (!anyDeviceSource) gaps.add(new TrafficCoverageGap(TrafficCoverageGapReason.NO_PER_DEVICE_SOURCE, null, null, "No per-device counter source is available"));
        } else if (!anyDeviceSource) {
            coverage = TrafficCoverageStatus.UNSUPPORTED;
            capability = NetworkAccountingCapabilityStatus.UNSUPPORTED;
            gaps.add(new TrafficCoverageGap(TrafficCoverageGapReason.NO_PER_DEVICE_SOURCE, null, null, "No source exposes per-device counters"));
        } else if (!anyUsableDeviceDomain && unavailable) {
            coverage = TrafficCoverageStatus.TEMPORARILY_UNAVAILABLE;
            capability = NetworkAccountingCapabilityStatus.UNAVAILABLE;
        } else if (gaps.isEmpty()) {
            coverage = TrafficCoverageStatus.COMPLETE;
            capability = NetworkAccountingCapabilityStatus.SUPPORTED;
        } else {
            coverage = TrafficCoverageStatus.PARTIAL;
            capability = NetworkAccountingCapabilityStatus.PARTIAL;
        }
        return new TrafficCoverageAssessment(now, capability, coverage, domains, gaps, overlaps);
    }

    private static boolean isFresh(Instant timestamp, Instant now, Duration staleAfter) {
        return timestamp != null && !timestamp.isAfter(now)
                && Duration.between(timestamp, now).compareTo(staleAfter) <= 0;
    }

    public List<TrafficDomainOverlap> detectOverlaps(List<TrafficMeasurementDomain> domains) {
        List<TrafficDomainOverlap> result = new ArrayList<>();
        for (int i = 0; i < domains.size(); i++) for (int j = i + 1; j < domains.size(); j++) {
            TrafficMeasurementDomain a = domains.get(i), b = domains.get(j);
            if (!directionsOverlap(a.direction(), b.direction())) continue;
            boolean sameSegment = a.networkId().equals(b.networkId()) && a.segmentId().equals(b.segmentId());
            boolean addressOverlap = a.addressScopes().stream().anyMatch(left -> b.addressScopes().stream().anyMatch(right -> cidrOverlap(left, right)));
            if (sameSegment || addressOverlap) result.add(new TrafficDomainOverlap(a.domainId(), b.domainId(),
                    sameSegment ? "same network segment and overlapping direction" : "overlapping address scopes and direction"));
        }
        return List.copyOf(result);
    }

    private static boolean directionsOverlap(TrafficCounterDirection a, TrafficCounterDirection b) {
        return a == TrafficCounterDirection.BOTH || b == TrafficCounterDirection.BOTH || a == b;
    }
    private static boolean cidrOverlap(String a, String b) {
        try {
            String[] ap = a.split("/"), bp = b.split("/");
            byte[] aa = InetAddress.getByName(ap[0]).getAddress(), ba = InetAddress.getByName(bp[0]).getAddress();
            if (aa.length != ba.length) return false;
            int bits = Math.min(Integer.parseInt(ap[1]), Integer.parseInt(bp[1]));
            for (int bit = 0; bit < bits; bit++) if (((aa[bit / 8] >> (7 - bit % 8)) & 1) != ((ba[bit / 8] >> (7 - bit % 8)) & 1)) return false;
            return true;
        } catch (UnknownHostException | NumberFormatException exception) { return false; }
    }
}
