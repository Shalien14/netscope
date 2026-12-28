package com.netscope.monitoring;

import java.util.ArrayList;
import java.util.List;

final class DnsResolutionFailureRule implements SentinelRule {
    @Override
    public List<DiagnosticFinding> evaluate(DiagnosticContext context) {
        if (!context.hasFreshSnapshot() || context.hasConflict("dns")) return List.of();
        NetworkHealthSnapshot snapshot = context.snapshot().orElseThrow();
        if (snapshot.dnsStatus() != HealthStatus.UNAVAILABLE
                || snapshot.dnsMeasurement().isEmpty()) return List.of();
        DnsHealthMeasurement dns = snapshot.dnsMeasurement().orElseThrow();
        if (!context.isFresh(dns.measuredAt())) return List.of();
        List<DiagnosticEvidence> evidence = new ArrayList<>();
        evidence.add(DiagnosticFindingFactory.evidenceAt(dns.measuredAt(), "DNS health measurement",
                "status=UNAVAILABLE, " + dns.failedQueries() + "/" + dns.totalQueries()
                        + " queries failed; failed hostnames=" + dns.failedHostnames()));
        dns.resolutionLatency().ifPresent(value -> evidence.add(
                DiagnosticFindingFactory.evidenceAt(value.measuredAt(), "DNS resolution latency",
                        "successful sample count=" + value.sampleCount())));
        String explanation = snapshot.internetStatus() == HealthStatus.HEALTHY
                ? "DNS resolution probes failed while external IP connectivity is healthy; the observed problem appears isolated to DNS."
                : "DNS resolution probes failed. The supplied external connectivity evidence does not establish that DNS is the only affected component.";
        return List.of(DiagnosticFindingFactory.finding(
                "SNTL-DNS-RESOLUTION-UNAVAILABLE", DiagnosticCategory.DNS,
                DiagnosticSeverity.WARNING, DiagnosticConfidence.HIGH,
                "DNS resolution is unavailable", explanation, evidence,
                "Check the configured resolver, DNS reachability, and whether the failures persist across nameservers.",
                context));
    }
}
