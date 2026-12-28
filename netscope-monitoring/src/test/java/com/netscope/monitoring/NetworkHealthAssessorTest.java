package com.netscope.monitoring;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NetworkHealthAssessorTest {

    private static final Instant AT = Instant.parse("2026-01-01T00:00:00Z");
    private final NetworkHealthAssessor assessor = new NetworkHealthAssessor();

    @Test
    void allHealthyComponentsAndGoodQualityAreHealthy() {
        NetworkHealthAssessment assessment = assessor.assess(snapshot(
                HealthStatus.HEALTHY, HealthStatus.HEALTHY, HealthStatus.HEALTHY,
                NetworkQuality.GOOD));

        assertEquals(HealthStatus.HEALTHY, assessment.status());
        assertTrue(assessment.summary().contains("healthy"));
        assertFalse(assessment.contributingMeasurements().isEmpty());
        assertEquals(AT, assessment.assessedAt());
    }

    @Test
    void gatewayUnavailableIsClassifiedAsLocalOutage() {
        NetworkHealthAssessment assessment = assessor.assess(snapshot(
                HealthStatus.UNAVAILABLE, HealthStatus.HEALTHY, HealthStatus.HEALTHY,
                NetworkQuality.GOOD));

        assertEquals(HealthStatus.UNAVAILABLE, assessment.status());
        assertTrue(assessment.summary().contains("local gateway"));
    }

    @Test
    void internetUnavailableWithHealthyGatewayIsExternalOutage() {
        NetworkHealthAssessment assessment = assessor.assess(snapshot(
                HealthStatus.HEALTHY, HealthStatus.UNAVAILABLE, HealthStatus.HEALTHY,
                NetworkQuality.GOOD));

        assertEquals(HealthStatus.UNAVAILABLE, assessment.status());
        assertTrue(assessment.summary().contains("external connectivity"));
    }

    @Test
    void dnsUnavailableAloneDegradesButDoesNotDeclareOutage() {
        NetworkHealthAssessment assessment = assessor.assess(snapshot(
                HealthStatus.HEALTHY, HealthStatus.HEALTHY, HealthStatus.UNAVAILABLE,
                NetworkQuality.GOOD));

        assertEquals(HealthStatus.DEGRADED, assessment.status());
        assertTrue(assessment.conditions().stream().anyMatch(value -> value.contains("DNS")));
    }

    @Test
    void degradedQualityProducesDegradedAssessment() {
        NetworkHealthAssessment assessment = assessor.assess(snapshot(
                HealthStatus.HEALTHY, HealthStatus.HEALTHY, HealthStatus.HEALTHY,
                NetworkQuality.POOR));

        assertEquals(HealthStatus.DEGRADED, assessment.status());
    }

    @Test
    void partialAndUnknownEvidenceRemainUnknownUnlessImpairmentIsEstablished() {
        NetworkHealthAssessment assessment = assessor.assess(snapshot(
                HealthStatus.HEALTHY, HealthStatus.UNKNOWN, HealthStatus.HEALTHY,
                NetworkQuality.GOOD));

        assertEquals(HealthStatus.UNKNOWN, assessment.status());
        assertTrue(assessment.conditions().stream().anyMatch(value -> value.contains("incomplete")));
    }

    @Test
    void allUnknownMeasurementsAreUnknown() {
        NetworkHealthAssessment assessment = assessor.assess(snapshot(
                HealthStatus.UNKNOWN, HealthStatus.UNKNOWN, HealthStatus.UNKNOWN,
                NetworkQuality.UNKNOWN));

        assertEquals(HealthStatus.UNKNOWN, assessment.status());
    }

    @Test
    void uncorroboratedInternetFailureIsUnknownInsteadOfFalseOutage() {
        NetworkHealthAssessment assessment = assessor.assess(snapshot(
                HealthStatus.UNKNOWN, HealthStatus.UNAVAILABLE, HealthStatus.UNKNOWN,
                NetworkQuality.UNKNOWN));

        assertEquals(HealthStatus.UNKNOWN, assessment.status());
    }

    private NetworkHealthSnapshot snapshot(
            HealthStatus gateway, HealthStatus internet, HealthStatus dns,
            NetworkQuality quality) {
        DnsHealthMeasurement dnsMeasurement = new DnsHealthMeasurement(
                dns, 2, dns == HealthStatus.HEALTHY ? 2 : 0,
                dns == HealthStatus.HEALTHY ? 0 : 2,
                dns == HealthStatus.HEALTHY ? List.of() : List.of("example.test"),
                Optional.empty(), AT);
        return new NetworkHealthSnapshot(gateway, internet, Optional.of(dnsMeasurement),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                new NetworkQualityAssessment(quality, List.of("test evidence")), AT);
    }
}
