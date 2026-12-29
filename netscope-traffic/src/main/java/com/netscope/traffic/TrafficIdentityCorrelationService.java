package com.netscope.traffic;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Deterministic, conservative identity correlation. It never merges device records. */
public final class TrafficIdentityCorrelationService {
    public TrafficIdentityCorrelationResult correlate(TrafficIdentityEvidence observed,
            List<TrafficIdentityEvidence> candidates, Set<UUID> knownDeviceIds,
            Instant intervalStart, Instant intervalEnd, Instant decidedAt) {
        Objects.requireNonNull(observed, "observed");
        Objects.requireNonNull(candidates, "candidates");
        Objects.requireNonNull(knownDeviceIds, "knownDeviceIds");
        Objects.requireNonNull(intervalStart, "intervalStart");
        Objects.requireNonNull(intervalEnd, "intervalEnd");
        Objects.requireNonNull(decidedAt, "decidedAt");
        if (intervalEnd.isBefore(intervalStart)) throw new IllegalArgumentException("intervalEnd precedes intervalStart");
        if (observed.observedAt().isAfter(decidedAt)) {
            return new TrafficIdentityCorrelationResult(null, TrafficAttributionConfidence.UNATTRIBUTED, null,
                    TrafficUnattributedReason.NO_BINDING,
                    "observation timestamp is in the future and cannot be used as evidence",
                    List.of(observed), decidedAt);
        }
        List<TrafficIdentityEvidence> active = candidates.stream()
                .filter(candidate -> sameContext(observed, candidate))
                .filter(candidate -> candidate.activeDuring(intervalStart, intervalEnd))
                .filter(candidate -> !candidate.observedAt().isAfter(decidedAt))
                .filter(candidate -> candidate.netScopeDeviceId() != null && knownDeviceIds.contains(candidate.netScopeDeviceId()))
                .toList();

        List<TrafficIdentityEvidence> trusted = active.stream()
                .filter(TrafficIdentityEvidence::trustedSourceReportedIdentity)
                .filter(candidate -> observed.sourceReportedDeviceId() != null
                        && Objects.equals(candidate.sourceReportedDeviceId(), observed.sourceReportedDeviceId()))
                .toList();
        TrafficIdentityCorrelationResult trustedResult = unique(trusted, TrafficAttributionConfidence.VERIFIED,
                AttributionMethod.ROUTER_CLIENT, "trusted source-reported identity", observed, decidedAt);
        if (trustedResult != null) return trustedResult;

        List<TrafficIdentityEvidence> macIp = active.stream()
                .filter(candidate -> same(candidate.macAddress(), observed.macAddress()))
                .filter(candidate -> same(candidate.ipAddress(), observed.ipAddress()))
                .toList();
        TrafficIdentityCorrelationResult macIpResult = unique(macIp, TrafficAttributionConfidence.HIGH_CONFIDENCE,
                AttributionMethod.DEVICE_REGISTRY, "corroborated MAC and IP evidence", observed, decidedAt);
        if (macIpResult != null) return macIpResult;

        List<TrafficIdentityEvidence> mac = active.stream()
                .filter(candidate -> candidate.macAddress() != null && same(candidate.macAddress(), observed.macAddress()))
                .toList();
        TrafficIdentityCorrelationResult macResult = unique(mac, TrafficAttributionConfidence.HIGH_CONFIDENCE,
                AttributionMethod.ARP_NEIGHBOR, "unique MAC evidence within segment", observed, decidedAt);
        if (macResult != null) return macResult;

        List<TrafficIdentityEvidence> ip = active.stream()
                .filter(candidate -> candidate.ipAddress() != null && same(candidate.ipAddress(), observed.ipAddress()))
                .toList();
        TrafficIdentityCorrelationResult ipResult = unique(ip, TrafficAttributionConfidence.LOW_CONFIDENCE,
                AttributionMethod.IP_ONLY, "IP-only evidence is not sufficient to resolve a device", observed, decidedAt);
        if (ipResult != null) return ipResult;

        boolean conflicting = active.stream().anyMatch(candidate -> same(candidate.ipAddress(), observed.ipAddress())
                && !same(candidate.macAddress(), observed.macAddress()));
        return new TrafficIdentityCorrelationResult(null,
                conflicting ? TrafficAttributionConfidence.AMBIGUOUS : TrafficAttributionConfidence.UNATTRIBUTED,
                null,
                conflicting ? TrafficUnattributedReason.CONFLICTING_BINDING : TrafficUnattributedReason.NO_BINDING,
                conflicting ? "identity evidence conflicts within the same segment" : "no time-valid identity evidence matched",
                List.of(observed), decidedAt);
    }

    private static TrafficIdentityCorrelationResult unique(List<TrafficIdentityEvidence> matches,
            TrafficAttributionConfidence confidence, AttributionMethod method, String detail,
            TrafficIdentityEvidence observed, Instant decidedAt) {
        Map<UUID, TrafficIdentityEvidence> byDevice = new LinkedHashMap<>();
        for (TrafficIdentityEvidence evidence : matches) byDevice.putIfAbsent(evidence.netScopeDeviceId(), evidence);
        if (byDevice.size() != 1) {
            if (byDevice.size() > 1) return new TrafficIdentityCorrelationResult(null,
                    TrafficAttributionConfidence.AMBIGUOUS, null, TrafficUnattributedReason.CONFLICTING_BINDING,
                    "multiple devices match the same identity evidence", new ArrayList<>(matches), decidedAt);
            return null;
        }
        if (confidence == TrafficAttributionConfidence.LOW_CONFIDENCE) return new TrafficIdentityCorrelationResult(null,
                confidence, null, TrafficUnattributedReason.LOW_CONFIDENCE, detail, List.of(observed, byDevice.values().iterator().next()), decidedAt);
        return new TrafficIdentityCorrelationResult(byDevice.keySet().iterator().next(), confidence, method, null,
                detail, List.of(observed, byDevice.values().iterator().next()), decidedAt);
    }

    private static boolean sameContext(TrafficIdentityEvidence left, TrafficIdentityEvidence right) {
        return left.sourceId().equals(right.sourceId()) && left.networkId().equals(right.networkId())
                && left.segmentId().equals(right.segmentId());
    }
    private static boolean same(String left, String right) {
        return left != null && right != null && left.equalsIgnoreCase(right);
    }
}
