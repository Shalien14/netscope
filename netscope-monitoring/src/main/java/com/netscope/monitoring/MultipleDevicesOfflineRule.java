package com.netscope.monitoring;

import java.util.List;

final class MultipleDevicesOfflineRule implements SentinelRule {
    @Override
    public List<DiagnosticFinding> evaluate(DiagnosticContext context) {
        if (context.gatewayUnavailable()) return List.of();
        List<DeviceMonitoringSnapshot> offline = context.currentDeviceSnapshots().stream()
                .filter(device -> device.status().status() == DeviceStatus.OFFLINE)
                .toList();
        if (offline.size() < 2) return List.of();
        List<DiagnosticEvidence> evidenceList = new java.util.ArrayList<>();
        offline.forEach(device -> evidenceList.add(DiagnosticFindingFactory.evidenceAt(
                device.lastEvaluatedAt().orElseThrow(), "Device monitoring state machine",
                "device=" + device.deviceId() + ", status=OFFLINE, IPs="
                        + device.ipAddresses().stream().sorted().toList())));
        context.snapshot().filter(snapshot -> context.hasFreshSnapshot()
                && snapshot.gatewayStatus() == HealthStatus.HEALTHY).ifPresent(snapshot ->
                evidenceList.add(DiagnosticFindingFactory.evidenceAt(snapshot.measuredAt(),
                        "Network health snapshot", "gatewayStatus=HEALTHY")));
        return List.of(DiagnosticFindingFactory.finding(
                "SNTL-MULTIPLE-DEVICES-OFFLINE", DiagnosticCategory.LAN_CONNECTIVITY,
                DiagnosticSeverity.WARNING, DiagnosticConfidence.MEDIUM,
                "Possible LAN-wide connectivity issue",
                "Multiple monitored devices are OFFLINE, which may indicate a shared LAN or access problem. "
                        + "Individual device, power, filtering, or probe behavior can produce the same symptoms.",
                evidenceList,
                "Check whether the affected devices share a switch, access point, or network segment before treating this as a LAN-wide outage.",
                context));
    }
}
