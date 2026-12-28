package com.netscope.monitoring;

import java.util.ArrayList;
import java.util.List;

final class DeviceOfflineRule implements SentinelRule {
    @Override
    public List<DiagnosticFinding> evaluate(DiagnosticContext context) {
        List<DeviceMonitoringSnapshot> offline = context.currentDeviceSnapshots().stream()
                .filter(device -> device.status().status() == DeviceStatus.OFFLINE)
                .toList();
        if (context.gatewayUnavailable() && offline.size() > 1) return List.of();
        return offline.stream().map(device -> finding(context, device)).toList();
    }

    private DiagnosticFinding finding(
            DiagnosticContext context, DeviceMonitoringSnapshot device) {
        DeviceMonitoringStatus status = device.status();
        List<DiagnosticEvidence> evidence = new ArrayList<>();
        evidence.add(DiagnosticFindingFactory.evidenceAt(device.lastEvaluatedAt().orElseThrow(),
                "Device monitoring state machine", "device=" + device.deviceId()
                        + ", status=OFFLINE, consecutiveFailures=" + status.consecutiveFailures()
                        + ", IPs=" + device.ipAddresses().stream().sorted().toList()));
        device.hostname().ifPresent(hostname -> evidence.add(DiagnosticFindingFactory.evidenceAt(
                device.lastEvaluatedAt().orElseThrow(), "Device identity", "hostname=" + hostname)));
        return DiagnosticFindingFactory.finding(
                "SNTL-DEVICE-OFFLINE-" + device.deviceId(), DiagnosticCategory.DEVICE_CONNECTIVITY,
                DiagnosticSeverity.WARNING, DiagnosticConfidence.HIGH,
                "Device connectivity is unavailable",
                "The existing monitoring state machine classified this device OFFLINE after repeated failed probes. "
                        + "This describes probe reachability and does not prove that the device is powered off.",
                evidence,
                "Check the device's last known addresses and retry with an application-level or local network check.",
                context);
    }
}
