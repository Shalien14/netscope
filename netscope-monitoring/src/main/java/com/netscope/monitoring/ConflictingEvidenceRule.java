package com.netscope.monitoring;

import java.util.ArrayList;
import java.util.List;

/** Surfaces directly contradictory component status and successful measurements. */
final class ConflictingEvidenceRule implements SentinelRule {
    @Override
    public List<DiagnosticFinding> evaluate(DiagnosticContext context) {
        if (!context.hasFreshSnapshot()) return List.of();
        NetworkHealthSnapshot snapshot = context.snapshot().orElseThrow();
        List<DiagnosticFinding> findings = new ArrayList<>();
        if (context.hasConflict("gateway")) {
            LatencyMeasurement latency = snapshot.gatewayLatency().orElseThrow();
            findings.add(conflict(context, "SNTL-CONFLICTING-GATEWAY-EVIDENCE", "gateway",
                    snapshot.measuredAt(), latency));
        }
        if (context.hasConflict("internet")) {
            LatencyMeasurement latency = snapshot.internetLatency().orElseThrow();
            findings.add(conflict(context, "SNTL-CONFLICTING-INTERNET-EVIDENCE", "internet",
                    snapshot.measuredAt(), latency));
        }
        if (context.hasConflict("dns")) {
            DnsHealthMeasurement dns = snapshot.dnsMeasurement().orElseThrow();
            findings.add(DiagnosticFindingFactory.finding(
                    "SNTL-CONFLICTING-DNS-EVIDENCE", DiagnosticCategory.DNS,
                    DiagnosticSeverity.WARNING, DiagnosticConfidence.LOW,
                    "DNS observations conflict",
                    "The DNS status is UNAVAILABLE even though the same DNS measurement includes successful queries. "
                            + "Sentinel is withholding a current DNS outage diagnosis.",
                    List.of(DiagnosticFindingFactory.evidenceAt(dns.measuredAt(), "DNS health measurement",
                                    "status=UNAVAILABLE"),
                            DiagnosticFindingFactory.evidenceAt(dns.measuredAt(), "DNS query counts",
                                    dns.successfulQueries() + " successful of " + dns.totalQueries())),
                    "Repeat DNS checks and verify that the status and query counts are produced from the same measurement window.",
                    context));
        }
        return List.copyOf(findings);
    }

    private DiagnosticFinding conflict(
            DiagnosticContext context, String id, String component,
            java.time.Instant statusAt, LatencyMeasurement latency) {
        return DiagnosticFindingFactory.finding(
                id, component.equals("gateway") ? DiagnosticCategory.LOCAL_GATEWAY
                        : DiagnosticCategory.INTERNET_CONNECTIVITY,
                DiagnosticSeverity.WARNING, DiagnosticConfidence.LOW,
                "Conflicting " + component + " observations",
                "The " + component + " status is UNAVAILABLE, but its latency measurement contains successful samples. "
                        + "Sentinel is preserving the conflict instead of asserting a current outage.",
                List.of(DiagnosticFindingFactory.evidenceAt(statusAt, "Network health snapshot",
                                component + "Status=UNAVAILABLE"),
                        DiagnosticFindingFactory.evidenceAt(latency.measuredAt(), component + " latency measurement",
                                "successful sample count=" + latency.sampleCount())),
                "Repeat the component health check and verify both values use the same measurement window.",
                context);
    }
}
