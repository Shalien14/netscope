package com.netscope.traffic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class TrafficIdentityCorrelationServiceTest {
    private static final Instant AT = Instant.parse("2026-01-01T00:00:00Z");
    private static final UUID FIRST = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID SECOND = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private final TrafficIdentityCorrelationService service = new TrafficIdentityCorrelationService();

    @Test
    void trustedSourceReportedIdentityWins() {
        var observed = observed("router-device-1", "aa:bb:cc:dd:ee:01", "192.0.2.10");
        var candidate = candidate(FIRST, "router-device-1", "aa:bb:cc:dd:ee:01", "192.0.2.10", true);
        var result = correlate(observed, List.of(candidate));
        assertEquals(FIRST, result.deviceId());
        assertEquals(TrafficAttributionConfidence.VERIFIED, result.confidence());
    }

    @Test
    void corroboratedMacAndIpIsHighConfidence() {
        var observed = observed(null, "aa:bb:cc:dd:ee:01", "192.0.2.10");
        var result = correlate(observed, List.of(candidate(FIRST, null, "aa:bb:cc:dd:ee:01", "192.0.2.10", false)));
        assertEquals(FIRST, result.deviceId());
        assertEquals(TrafficAttributionConfidence.HIGH_CONFIDENCE, result.confidence());
    }

    @Test
    void uniqueMacIsHighConfidence() {
        var observed = observed(null, "aa:bb:cc:dd:ee:01", "192.0.2.99");
        var result = correlate(observed, List.of(candidate(FIRST, null, "aa:bb:cc:dd:ee:01", "192.0.2.10", false)));
        assertEquals(FIRST, result.deviceId());
    }

    @Test
    void ipOnlyEvidenceIsExplicitlyLowConfidenceAndUnresolved() {
        var observed = observed(null, "aa:bb:cc:dd:ee:02", "192.0.2.10");
        var result = correlate(observed, List.of(candidate(FIRST, null, null, "192.0.2.10", false)));
        assertFalse(result.resolved());
        assertEquals(TrafficAttributionConfidence.LOW_CONFIDENCE, result.confidence());
        assertEquals(TrafficUnattributedReason.LOW_CONFIDENCE, result.unattributedReason());
    }

    @Test
    void ambiguousIpRemainsUnattributed() {
        var observed = observed(null, null, "192.0.2.10");
        var result = correlate(observed, List.of(candidate(FIRST, null, null, "192.0.2.10", false),
                candidate(SECOND, null, null, "192.0.2.10", false)));
        assertFalse(result.resolved());
        assertEquals(TrafficAttributionConfidence.AMBIGUOUS, result.confidence());
    }

    @Test
    void dhcpReassignmentUsesTimeValidEvidenceOnly() {
        var observed = observed(null, "aa:bb:cc:dd:ee:02", "192.0.2.10");
        var old = candidate(FIRST, null, "aa:bb:cc:dd:ee:01", "192.0.2.10", false,
                AT.minusSeconds(100), AT.minusSeconds(1));
        var current = candidate(SECOND, null, "aa:bb:cc:dd:ee:02", "192.0.2.10", false,
                AT, null);
        var result = correlate(observed, List.of(old, current), AT.plusSeconds(1), AT.plusSeconds(2));
        assertEquals(SECOND, result.deviceId());
    }

    @Test
    void expiredEvidenceDoesNotMatch() {
        var observed = observed(null, "aa:bb:cc:dd:ee:01", "192.0.2.10");
        var expired = candidate(FIRST, null, "aa:bb:cc:dd:ee:01", "192.0.2.10", false,
                AT.minusSeconds(10), AT.minusSeconds(1));
        var result = correlate(observed, List.of(expired), AT, AT.plusSeconds(1));
        assertFalse(result.resolved());
    }

    @Test
    void ipv6PrivacyAddressCanBeCorrelatedWithoutMergingDevices() {
        var observed = observed(null, "aa:bb:cc:dd:ee:01", "2001:db8::10");
        var result = correlate(observed, List.of(candidate(FIRST, null, "aa:bb:cc:dd:ee:01", "2001:db8::10", false)));
        assertEquals(FIRST, result.deviceId());
        assertEquals(1, result.evidence().stream().filter(e -> e.netScopeDeviceId() != null).count());
    }

    @Test
    void randomizedMacWithConflictingCandidatesIsAmbiguous() {
        var observed = observed(null, "aa:bb:cc:dd:ee:99", "192.0.2.10");
        var result = correlate(observed, List.of(candidate(FIRST, null, "aa:bb:cc:dd:ee:01", "192.0.2.10", false),
                candidate(SECOND, null, "aa:bb:cc:dd:ee:02", "192.0.2.10", false)));
        assertEquals(TrafficAttributionConfidence.AMBIGUOUS, result.confidence());
        assertEquals(TrafficUnattributedReason.CONFLICTING_BINDING, result.unattributedReason());
    }

    @Test
    void differentSegmentsNeverMatch() {
        var observed = observed(null, "aa:bb:cc:dd:ee:01", "192.0.2.10");
        var candidate = new TrafficIdentityEvidence(FIRST, "router", null, "192.0.2.10", "aa:bb:cc:dd:ee:01",
                "home", "guest", AT, AT, null, "arp", "guest observation", MeasurementConfidence.HIGH, false);
        assertFalse(correlate(observed, List.of(candidate)).resolved());
    }

    @Test
    void unknownDeviceIsNotInvented() {
        var observed = observed(null, "aa:bb:cc:dd:ee:01", "192.0.2.10");
        var candidate = candidate(FIRST, null, "aa:bb:cc:dd:ee:01", "192.0.2.10", false);
        var result = new TrafficIdentityCorrelationService().correlate(observed, List.of(candidate), Set.of(), AT, AT.plusSeconds(1), AT);
        assertFalse(result.resolved());
        assertEquals(TrafficAttributionConfidence.UNATTRIBUTED, result.confidence());
    }

    @Test
    void futureObservedEvidenceCannotResolveADevice() {
        var future = new TrafficIdentityEvidence(null, "router", null, "192.0.2.10", "aa:bb:cc:dd:ee:01",
                "home", "lan", AT.plusSeconds(60), AT.plusSeconds(60), null,
                "router-api", "future-observation", MeasurementConfidence.HIGH, false);
        var candidate = candidate(FIRST, null, "aa:bb:cc:dd:ee:01", "192.0.2.10", false);
        var result = correlate(future, List.of(candidate));
        assertFalse(result.resolved());
        assertEquals(TrafficAttributionConfidence.UNATTRIBUTED, result.confidence());
    }

    @Test
    void futureCandidateEvidenceCannotResolveADevice() {
        var observed = observed(null, "aa:bb:cc:dd:ee:01", "192.0.2.10");
        var future = candidate(FIRST, null, "aa:bb:cc:dd:ee:01", "192.0.2.10", false,
                AT.plusSeconds(60), null);
        var result = correlate(observed, List.of(future));
        assertFalse(result.resolved());
        assertEquals(TrafficAttributionConfidence.UNATTRIBUTED, result.confidence());
    }

    @Test
    void provenanceAndDecisionTimeArePreserved() {
        var observed = observed(null, "aa:bb:cc:dd:ee:01", "192.0.2.10");
        var result = correlate(observed, List.of(candidate(FIRST, null, "aa:bb:cc:dd:ee:01", "192.0.2.10", false)));
        assertEquals("router-observation", result.evidence().getFirst().provenance());
        assertEquals(AT, result.decidedAt());
    }

    private static TrafficIdentityCorrelationResult correlate(TrafficIdentityEvidence observed, List<TrafficIdentityEvidence> candidates) {
        return correlate(observed, candidates, AT, AT.plusSeconds(1));
    }
    private static TrafficIdentityCorrelationResult correlate(TrafficIdentityEvidence observed, List<TrafficIdentityEvidence> candidates,
            Instant start, Instant end) {
        return new TrafficIdentityCorrelationService().correlate(observed, candidates, Set.of(FIRST, SECOND), start, end, AT);
    }
    private static TrafficIdentityEvidence observed(String sourceIdentity, String mac, String ip) {
        return new TrafficIdentityEvidence(null, "router", sourceIdentity, ip, mac, "home", "lan", AT, AT, null,
                "router-api", "router-observation", MeasurementConfidence.HIGH, false);
    }
    private static TrafficIdentityEvidence candidate(UUID device, String sourceIdentity, String mac, String ip, boolean trusted) {
        return candidate(device, sourceIdentity, mac, ip, trusted, AT, null);
    }
    private static TrafficIdentityEvidence candidate(UUID device, String sourceIdentity, String mac, String ip, boolean trusted,
            Instant validFrom, Instant validUntil) {
        return new TrafficIdentityEvidence(device, "router", sourceIdentity, ip, mac, "home", "lan", validFrom, validFrom, validUntil,
                "device-registry", "router-observation", MeasurementConfidence.HIGH, trusted);
    }
}
