package com.netscope.monitoring;

import java.util.ArrayList;
import java.util.List;

final class UpstreamConnectivityRule implements SentinelRule {
    @Override
    public List<DiagnosticFinding> evaluate(DiagnosticContext context) {
        if (!context.hasFreshSnapshot() || context.hasConflict("internet")) return List.of();
        NetworkHealthSnapshot snapshot = context.snapshot().orElseThrow();
        if (snapshot.gatewayStatus() != HealthStatus.HEALTHY
                || snapshot.internetStatus() != HealthStatus.UNAVAILABLE) return List.of();
        List<DiagnosticEvidence> evidence = new ArrayList<>();
        evidence.add(DiagnosticFindingFactory.evidenceAt(snapshot.measuredAt(),
                "Network health snapshot", "gatewayStatus=HEALTHY"));
        evidence.add(DiagnosticFindingFactory.evidenceAt(snapshot.measuredAt(),
                "Network health snapshot", "internetStatus=UNAVAILABLE"));
        snapshot.internetPacketLoss().filter(value -> context.isFresh(value.measuredAt())).ifPresent(value -> evidence.add(
                DiagnosticFindingFactory.evidenceAt(value.measuredAt(), "Internet reachability measurement",
                        value.failedProbes() + "/" + value.totalProbes() + " probes failed")));
        return List.of(DiagnosticFindingFactory.finding(
                "SNTL-POSSIBLE-UPSTREAM-ISSUE", DiagnosticCategory.INTERNET_CONNECTIVITY,
                DiagnosticSeverity.WARNING, DiagnosticConfidence.MEDIUM,
                "Possible upstream connectivity issue",
                "The gateway is reachable but configured external reachability targets are unavailable. "
                        + "Java reachability checks are platform-dependent, so these results do not prove "
                        + "that general internet access is down.",
                evidence,
                "Verify an application-level connection and the upstream route before attributing the symptom to a provider.",
                context));
    }
}
