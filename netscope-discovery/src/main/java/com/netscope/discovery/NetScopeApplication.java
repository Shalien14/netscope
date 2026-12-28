package com.netscope.discovery;

import com.netscope.core.model.DeviceRecord;
import com.netscope.core.model.NetworkInterfaceInfo;
import com.netscope.monitoring.DiagnosticFinding;
import com.netscope.monitoring.LatencyMeasurement;
import com.netscope.monitoring.NetworkHealthReport;
import com.netscope.monitoring.PacketLossMeasurement;
import com.netscope.monitoring.SentinelExecutionResult;
import com.netscope.monitoring.StoredDiagnosticReport;

import java.io.IOException;
import java.sql.SQLException;
import java.util.Optional;

/** Console entry point. The API uses the same {@link NetScopeRuntimeFactory} composition path. */
public final class NetScopeApplication {
    private NetScopeApplication() {}

    public static void main(String[] args) {
        System.out.println("""

                =========================================
                       NetScope Network Intelligence
                =========================================
                See Your Network. Understand Everything.

                """);

        try {
            NetScopeRuntime runtime = NetScopeRuntimeFactory.start(NetScopeApplication::printDiagnosticResult);
            Runtime.getRuntime().addShutdownHook(new Thread(
                    runtime::close, "netscope-monitoring-shutdown"));
            printStartupState(runtime);
            System.out.println("Continuous monitoring started (interval: "
                    + runtime.monitoringIntervalSeconds() + " seconds).");
            System.out.println("Press Ctrl+C to stop NetScope gracefully.");
        } catch (IOException | SQLException | RuntimeException exception) {
            System.err.println("NetScope startup failed: " + exception.getMessage());
        }
    }

    private static void printStartupState(NetScopeRuntime runtime) {
        System.out.println("NETWORK INTERFACES");
        System.out.println("-----------------------------------------");
        for (NetworkInterfaceInfo info : runtime.networkInterfaces()) {
            System.out.println("Name       : " + info.name());
            System.out.println("Display    : " + info.displayName());
            System.out.println("IP Address : " + info.ipAddress());
            System.out.println("MAC Address: " + info.macAddress());
            System.out.println("Status     : " + (info.up() ? "UP" : "DOWN"));
            System.out.println("Loopback   : " + info.loopback());
            System.out.println("-----------------------------------------");
        }

        System.out.println("\nNETWORK GATEWAY");
        System.out.println("-----------------------------------------");
        runtime.gateway().ifPresentOrElse(gateway -> {
            System.out.println("Gateway IP       : " + gateway.ipAddress());
            System.out.println("Active Interface : " + gateway.interfaceName());
            System.out.println("Route Status     : DEFAULT");
        }, () -> System.out.println("No default gateway found."));
        System.out.println("-----------------------------------------");

        System.out.println("\nDISCOVERED DEVICES");
        System.out.println("------------------------------------------------");
        System.out.println("Devices observed: " + runtime.arpDevices().size());
        runtime.arpDevices().forEach(device -> {
            System.out.println("Device ID  : " + device.id());
            System.out.println("IP Address : " + device.ipAddress());
            System.out.println("MAC Address: " + device.macAddress());
            System.out.println("Hostname   : " + (device.hostname() == null ? "Unknown" : device.hostname()));
            System.out.println("Interface  : " + device.interfaceName());
            System.out.println("Source     : " + device.discoverySource());
            System.out.println("Observed At: " + device.observedAt());
            System.out.println("------------------------------------------------");
        });

        System.out.println("\nACTIVE SUBNET SCAN");
        System.out.println("------------------------------------------------");
        runtime.subnet().ifPresentOrElse(subnet -> {
            System.out.println("Interface       : " + subnet.interfaceName());
            System.out.println("Local IP        : " + subnet.localIpAddress());
            System.out.println("Network         : " + subnet.networkAddress() + "/" + subnet.prefixLength());
            System.out.println("Broadcast       : " + subnet.broadcastAddress());
        }, () -> System.out.println("No usable subnet was found."));
        System.out.println("Responsive hosts: " + runtime.responsiveHosts().size());
        runtime.responsiveHosts().forEach(host -> {
            System.out.println("IP Address : " + host.ipAddress());
            System.out.println("Interface  : " + host.interfaceName());
            System.out.println("Probe      : " + host.probeMethod());
            System.out.println("Observed At: " + host.observedAt());
            System.out.println("------------------------------------------------");
        });

        System.out.println("\nUNIFIED DEVICE REGISTRY");
        System.out.println("================================================");
        var registeredDevices = runtime.devices();
        System.out.println("Total registered devices: " + registeredDevices.size());
        for (DeviceRecord device : registeredDevices) {
            System.out.println("\nDevice ID : " + device.id());
            System.out.println("MAC       : " + (device.macAddress() == null ? "Unknown" : device.macAddress()));
            System.out.println("Hostname  : " + (device.hostname() == null ? "Unknown" : device.hostname()));
            System.out.println("Interface : " + device.interfaceName());
            System.out.println("IP Addresses : " + device.ipAddresses());
            System.out.println("Discovery Sources : " + device.discoverySources());
            System.out.println("First Seen : " + device.firstSeen());
            System.out.println("Last Observed : " + device.lastObserved());
            System.out.println("------------------------------------------------");
        }

        Long healthId = runtime.initialHealthSnapshotId().isPresent()
                ? runtime.initialHealthSnapshotId().getAsLong() : null;
        runtime.initialHealthReport().ifPresent(report -> printNetworkHealth(report, healthId));
        runtime.previousDiagnosticReport().ifPresent(NetScopeApplication::printPreviousDiagnosticSummary);
        if (!runtime.sentinelEnabled()) {
            System.out.println("Sentinel diagnostics are disabled.");
        }
    }

    private static void printPreviousDiagnosticSummary(StoredDiagnosticReport stored) {
        System.out.println("\nPREVIOUS SENTINEL REPORT");
        System.out.println("--------------------------------");
        System.out.println("Report ID   : " + stored.id());
        System.out.println("Generated at: " + stored.report().generatedAt());
        System.out.println("Summary     : " + stored.report().summary());
        System.out.println("Findings    : " + stored.report().findings().size());
        System.out.println("--------------------------------");
    }

    private static void printDiagnosticResult(SentinelExecutionResult result) {
        result.report().ifPresent(report -> {
            System.out.println("\nSENTINEL DIAGNOSTIC REPORT");
            System.out.println("=========================================");
            System.out.println("Report ID   : " + result.persistedReportId().stream()
                    .mapToObj(Long::toString).findFirst().orElse("not persisted"));
            System.out.println("Generated at: " + report.generatedAt());
            System.out.println("Summary     : " + report.summary());
            System.out.println("Findings    : " + report.findings().size());
            for (DiagnosticFinding finding : report.findings()) {
                System.out.println("\n[" + finding.severity() + "] " + finding.title());
                System.out.println("Category    : " + finding.category());
                System.out.println("Confidence  : " + finding.confidence());
                System.out.println("Details     : " + finding.explanation());
                System.out.println("Next action : " + finding.recommendedNextAction());
                finding.supportingEvidence().forEach(evidence -> System.out.println("Evidence    : "
                        + evidence.source() + " — " + evidence.observation()
                        + evidence.observedAt().map(at -> " (" + at + ")").orElse("")));
            }
            System.out.println("Persistence : " + result.error().map(error -> "failed: " + error)
                    .orElse("saved"));
            System.out.println("=========================================");
        });
        if (result.report().isEmpty()) {
            System.err.println("Sentinel diagnostic run failed: "
                    + result.error().orElse("unknown error"));
        }
    }

    private static void printNetworkHealth(NetworkHealthReport report, Long persistedHealthId) {
        var snapshot = report.snapshot();
        System.out.println("\nNETWORK HEALTH REPORT");
        System.out.println("--------------------------------");
        System.out.println("Overall Status : " + report.assessment().status());
        System.out.println("Gateway status  : " + snapshot.gatewayStatus());
        System.out.println("Gateway latency : " + formatLatency(snapshot.gatewayLatency()));
        System.out.println("Gateway loss    : " + formatPacketLoss(snapshot.gatewayPacketLoss()));
        System.out.println("Internet status : " + snapshot.internetStatus());
        System.out.println("Internet latency: " + formatLatency(snapshot.internetLatency()));
        System.out.println("Internet loss   : " + formatPacketLoss(snapshot.internetPacketLoss()));
        System.out.println("DNS status      : " + snapshot.dnsStatus());
        System.out.println("DNS latency     : " + formatLatency(snapshot.dnsLatency()));
        snapshot.dnsMeasurement().ifPresent(dns -> System.out.println("DNS queries     : "
                + dns.successfulQueries() + " successes, " + dns.failedQueries()
                + " failures; failed hosts=" + dns.failedHostnames()));
        System.out.println("Network quality : " + snapshot.networkQuality().quality());
        System.out.println("Assessment      : " + report.assessment().summary());
        report.assessment().conditions().forEach(condition -> System.out.println("  - " + condition));
        System.out.println("Snapshot        : " + (persistedHealthId == null
                ? "Persistence failed" : "Persisted successfully (id=" + persistedHealthId + ")"));
        System.out.println("--------------------------------");
    }

    private static String formatLatency(Optional<LatencyMeasurement> measurement) {
        return measurement.map(latency -> String.format(
                "target=%s, min=%.2f ms, avg=%.2f ms, max=%.2f ms (%d samples)",
                latency.target(), latency.minimumMillis(), latency.averageMillis(),
                latency.maximumMillis(), latency.sampleCount())).orElse("unavailable");
    }

    private static String formatPacketLoss(Optional<PacketLossMeasurement> measurement) {
        return measurement.map(loss -> String.format("%.2f%% (%d/%d failed)",
                loss.lossPercentage(), loss.failedProbes(), loss.totalProbes())).orElse("unavailable");
    }
}
