package com.netscope.monitoring;

import java.util.ArrayList;
import java.util.List;

/** Reports coarse assessments when granular health snapshot evidence is not supplied. */
final class HealthAssessmentRule implements SentinelRule {
    @Override
    public List<DiagnosticFinding> evaluate(DiagnosticContext context) {
        if (context.assessment().isEmpty()) return List.of();
        NetworkHealthAssessment assessment = context.assessment().orElseThrow();
        if (assessment.status() == HealthStatus.HEALTHY
                || assessment.status() == HealthStatus.UNKNOWN) return List.of();
        List<DiagnosticEvidence> evidence = new ArrayList<>();
        evidence.add(DiagnosticFindingFactory.evidenceAt(assessment.assessedAt(),
                "Network health assessment", "status=" + assessment.status()
                        + ", summary=" + assessment.summary()));
        assessment.conditions().forEach(condition -> evidence.add(
                DiagnosticFindingFactory.evidenceAt(assessment.assessedAt(),
                        "Network health assessment condition", condition)));
        if (assessment.contributingMeasurements().isEmpty() && assessment.conditions().isEmpty()) {
            evidence.add(DiagnosticFindingFactory.evidenceAt(assessment.assessedAt(),
                    "Network health assessment", "No detailed measurements were included"));
        }
        assessment.contributingMeasurements().forEach(measurement -> evidence.add(
                DiagnosticFindingFactory.evidenceAt(assessment.assessedAt(),
                        "Network health assessment measurement", measurement)));
        boolean unavailable = assessment.status() == HealthStatus.UNAVAILABLE;
        return List.of(DiagnosticFindingFactory.finding(
                "SNTL-OVERALL-NETWORK-" + assessment.status(), DiagnosticCategory.UNKNOWN,
                unavailable ? DiagnosticSeverity.CRITICAL : DiagnosticSeverity.WARNING,
                DiagnosticConfidence.MEDIUM,
                unavailable ? "Network health assessment reports unavailable connectivity"
                        : "Network health assessment reports degraded connectivity",
                "The supplied combined health assessment reports " + assessment.status()
                        + ". Sentinel received no granular component snapshot to isolate a more specific cause.",
                evidence,
                "Review the assessment's component findings and collect the corresponding gateway, internet, DNS, and quality measurements.",
                context));
    }
}
