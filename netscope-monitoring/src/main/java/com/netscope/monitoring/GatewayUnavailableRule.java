package com.netscope.monitoring;

import java.util.ArrayList;
import java.util.List;

final class GatewayUnavailableRule implements SentinelRule {
    @Override
    public List<DiagnosticFinding> evaluate(DiagnosticContext context) {
        if (context.snapshot().isEmpty()) return List.of();
        NetworkHealthSnapshot snapshot = context.snapshot().orElseThrow();
        if (snapshot.gatewayStatus() != HealthStatus.UNAVAILABLE) return List.of();
        List<DiagnosticEvidence> evidence = new ArrayList<>();
        evidence.add(DiagnosticFindingFactory.evidenceAt(snapshot.measuredAt(),
                "Network health snapshot", "gatewayStatus=UNAVAILABLE"));
        snapshot.gatewayPacketLoss().ifPresent(value -> evidence.add(
                DiagnosticFindingFactory.evidenceAt(value.measuredAt(), "Gateway packet-loss measurement",
                        value.failedProbes() + "/" + value.totalProbes() + " probes failed")));
        return List.of(DiagnosticFindingFactory.finding(
                "SNTL-GATEWAY-UNAVAILABLE", DiagnosticCategory.LOCAL_GATEWAY,
                DiagnosticSeverity.CRITICAL, DiagnosticConfidence.HIGH,
                "Local gateway connectivity is unavailable",
                "The gateway health probe reports no successful reachability. This indicates a local path problem, "
                        + "but does not establish that router hardware is faulty.",
                evidence,
                "Check the local interface, route, gateway address, and local filtering before replacing equipment.",
                context));
    }
}
