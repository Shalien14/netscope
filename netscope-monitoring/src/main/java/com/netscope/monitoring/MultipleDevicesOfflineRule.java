package com.netscope.monitoring;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

final class MultipleDevicesOfflineRule implements SentinelRule {
    @Override
    public List<DiagnosticFinding> evaluate(DiagnosticContext context) {
        List<Map.Entry<UUID, DeviceMonitoringStatus>> offline = context.deviceStatuses().entrySet()
                .stream()
                .filter(entry -> entry.getValue().status() == DeviceStatus.OFFLINE)
                .sorted(Map.Entry.comparingByKey(Comparator.comparing(UUID::toString)))
                .toList();
        if (offline.size() < 2) return List.of();
        String affectedDevices = offline.stream().map(entry -> entry.getKey().toString())
                .reduce((left, right) -> left + ", " + right).orElseThrow();
        DiagnosticEvidence evidence = DiagnosticFindingFactory.evidence(context,
                "Device monitoring state machines", offline.size()
                        + " devices are OFFLINE: " + affectedDevices);
        return List.of(DiagnosticFindingFactory.finding(
                "SNTL-MULTIPLE-DEVICES-OFFLINE", DiagnosticCategory.LAN_CONNECTIVITY,
                DiagnosticSeverity.WARNING, DiagnosticConfidence.MEDIUM,
                "Possible LAN-wide connectivity issue",
                "Multiple monitored devices are OFFLINE, which may indicate a shared LAN or access problem. "
                        + "Individual device, power, filtering, or probe behavior can produce the same symptoms.",
                List.of(evidence),
                "Check whether the affected devices share a switch, access point, or network segment before treating this as a LAN-wide outage.",
                context));
    }
}
