package com.netscope.monitoring;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

final class DeviceOfflineRule implements SentinelRule {
    @Override
    public List<DiagnosticFinding> evaluate(DiagnosticContext context) {
        return context.deviceStatuses().entrySet().stream()
                .filter(entry -> entry.getValue().status() == DeviceStatus.OFFLINE)
                .sorted(Map.Entry.comparingByKey(Comparator.comparing(UUID::toString)))
                .map(entry -> finding(context, entry.getKey(), entry.getValue()))
                .toList();
    }

    private DiagnosticFinding finding(
            DiagnosticContext context, UUID deviceId, DeviceMonitoringStatus status) {
        List<DiagnosticEvidence> evidence = new ArrayList<>();
        evidence.add(DiagnosticFindingFactory.evidence(context, "Device monitoring state machine",
                "device=" + deviceId + ", status=OFFLINE, consecutiveFailures="
                        + status.consecutiveFailures()));
        return DiagnosticFindingFactory.finding(
                "SNTL-DEVICE-OFFLINE-" + deviceId, DiagnosticCategory.DEVICE_CONNECTIVITY,
                DiagnosticSeverity.WARNING, DiagnosticConfidence.HIGH,
                "Device connectivity is unavailable",
                "The existing monitoring state machine classified this device OFFLINE after repeated failed probes. "
                        + "This describes probe reachability and does not prove that the device is powered off.",
                evidence,
                "Check the device's last known addresses and retry with an application-level or local network check.",
                context);
    }
}
