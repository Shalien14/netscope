
package com.netscope.discovery;

import com.netscope.core.model.NetworkInterfaceInfo;
import com.netscope.core.model.Device;
import com.netscope.core.model.GatewayInfo;
import com.netscope.core.discovery.DeviceDiscovery;
import com.netscope.core.model.LocalSubnet;
import com.netscope.core.model.HostProbeResult;
import com.netscope.core.discovery.ActiveHostScanner;
import com.netscope.core.discovery.SubnetResolver;
import com.netscope.core.discovery.DeviceRegistry;
import com.netscope.monitoring.MonitoringConfiguration;
import com.netscope.monitoring.LatencyMeasurement;
import com.netscope.monitoring.NetworkHealthConfiguration;
import com.netscope.monitoring.NetworkHealthReport;
import com.netscope.monitoring.NetworkHealthService;
import com.netscope.monitoring.NetworkQualityAnalyzer;
import com.netscope.monitoring.NetworkMonitoringService;
import com.netscope.monitoring.DiagnosticHistoryRepository;
import com.netscope.monitoring.DiagnosticFinding;
import com.netscope.monitoring.DiagnosticReport;
import com.netscope.monitoring.SentinelDiagnosticEngine;
import com.netscope.monitoring.SentinelDiagnosticRunner;
import com.netscope.monitoring.SentinelExecutionResult;
import com.netscope.monitoring.SentinelRuntimeConfiguration;
import com.netscope.monitoring.StoredDiagnosticReport;
import com.netscope.storage.SqliteDeviceRegistry;
import com.netscope.storage.DatabaseInitializer;
import com.netscope.storage.SqliteNetworkHealthHistoryRepository;
import com.netscope.storage.SqliteDiagnosticHistoryRepository;


import java.io.IOException;
import java.sql.SQLException;
import java.util.Optional;
import java.util.List;

public class NetScopeApplication {

    public static void main(String[] args) {

        System.out.println("""
                
                =========================================
                       NetScope Network Intelligence
                =========================================
                See Your Network. Understand Everything.
                
                """);

        NetworkInterfaceScanner scanner =
                new NetworkInterfaceScanner();

        List<NetworkInterfaceInfo> interfaces =
                scanner.discoverInterfaces();

        System.out.println("NETWORK INTERFACES");
        System.out.println("-----------------------------------------");

        for (NetworkInterfaceInfo info : interfaces) {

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

        try {

            SystemGatewayResolver gatewayResolver =
                    new SystemGatewayResolver();

            Optional<GatewayInfo> gateway =
                    gatewayResolver.detectDefaultGateway();

            if (gateway.isPresent()) {

                GatewayInfo info = gateway.get();

                System.out.println(
                        "Gateway IP       : " + info.ipAddress()
                );

                System.out.println(
                        "Active Interface : " + info.interfaceName()
                );

                System.out.println("Route Status     : DEFAULT");

            } else {

                System.out.println("No default gateway found.");

            }

        } catch (Exception e) {

            System.err.println(
                    "Gateway detection failed: " + e.getMessage()
            );

        }

        System.out.println("-----------------------------------------");
        DeviceRegistry deviceRegistry;
        SqliteNetworkHealthHistoryRepository healthHistory;
        DiagnosticHistoryRepository diagnosticHistory;
        DatabaseInitializer databaseInitializer = new DatabaseInitializer();
        try {
            deviceRegistry = new SqliteDeviceRegistry(databaseInitializer);
            healthHistory = new SqliteNetworkHealthHistoryRepository(databaseInitializer);
            diagnosticHistory = new SqliteDiagnosticHistoryRepository(databaseInitializer);
        } catch (IOException | SQLException e) {
            System.err.println("Device database initialization failed: " + e.getMessage());
            return;
        }

        DeviceIntelligenceService intelligenceService =
                new DeviceIntelligenceService(deviceRegistry);
        System.out.println("\nDISCOVERED DEVICES");
        System.out.println("------------------------------------------------");

        try {

        DeviceDiscovery deviceDiscovery =
                new ArpDeviceDiscovery();

        List<Device> devices =
                deviceDiscovery.discoverDevices();
        intelligenceService.processArpResults(devices);
        System.out.println(
                "Devices observed: " + devices.size()
        );

        for (Device device : devices) {

                System.out.println("Device ID  : " + device.id());
                System.out.println("IP Address : " + device.ipAddress());
                System.out.println("MAC Address: " + device.macAddress());

                System.out.println(
                        "Hostname   : " +
                        (device.hostname() == null
                                ? "Unknown"
                                : device.hostname())
                );

                System.out.println(
                        "Interface  : " + device.interfaceName()
                );

                System.out.println(
                        "Source     : " + device.discoverySource()
                );

                System.out.println(
                        "Observed At: " + device.observedAt()
                );

                System.out.println(
                        "------------------------------------------------"
                );
        }

        } catch (Exception e) {

        System.err.println(
                "Device discovery failed: " + e.getMessage()
        );
        }

        System.out.println("\nACTIVE SUBNET SCAN");
        System.out.println("------------------------------------------------");

        try {

        // Reuse the interface selected by the default route.
        SystemGatewayResolver gatewayResolver =
                new SystemGatewayResolver();

        var gateway = gatewayResolver.detectDefaultGateway();

        if (gateway.isEmpty()) {
                throw new IllegalStateException(
                        "Default gateway not found"
                );
        }

        String interfaceName =
                gateway.get().interfaceName();

        SubnetResolver subnetResolver =
                new SystemSubnetResolver();

        Optional<LocalSubnet> subnet =
                subnetResolver.resolveSubnet(interfaceName);

        if (subnet.isEmpty()) {
                throw new IllegalStateException(
                        "Could not determine local IPv4 subnet"
                );
        }

        LocalSubnet localSubnet = subnet.get();

        System.out.println(
                "Interface       : " + localSubnet.interfaceName()
        );

        System.out.println(
                "Local IP        : " + localSubnet.localIpAddress()
        );

        System.out.println(
                "Network         : " + localSubnet.networkAddress()
                        + "/" + localSubnet.prefixLength()
        );

        System.out.println(
                "Broadcast       : " + localSubnet.broadcastAddress()
        );

        System.out.println("\nScanning for responsive hosts...");

        ActiveHostScanner activeHostScanner =
                new InetReachabilityScanner();

        List<HostProbeResult> hosts =
                activeHostScanner.scan(localSubnet);
        intelligenceService.processActiveScanResults(hosts);
        System.out.println("\nRESPONSIVE HOSTS");
        System.out.println("------------------------------------------------");

        System.out.println(
                "Responsive hosts: " + hosts.size()
        );

        for (HostProbeResult host : hosts) {

                System.out.println(
                        "IP Address : " + host.ipAddress()
                );

                System.out.println(
                        "Interface  : " + host.interfaceName()
                );

                System.out.println(
                        "Probe      : " + host.probeMethod()
                );

                System.out.println(
                        "Observed At: " + host.observedAt()
                );

                System.out.println(
                        "------------------------------------------------"
                );
        }

        } catch (Exception e) {

        System.err.println(
                "Active subnet scan failed: " + e.getMessage()
        );
        }

        System.out.println("\nUNIFIED DEVICE REGISTRY");
        System.out.println("================================================");

        var registeredDevices = intelligenceService.getDevices();

        System.out.println(
                "Total registered devices: " + registeredDevices.size()
        );

        for (var device : registeredDevices) {

        System.out.println("\nDevice ID : " + device.id());
        System.out.println("MAC       : " +
                (device.macAddress() == null
                        ? "Unknown"
                        : device.macAddress()));

        System.out.println("Hostname  : " +
                (device.hostname() == null
                        ? "Unknown"
                        : device.hostname()));

        System.out.println("Interface : " + device.interfaceName());

        System.out.println("IP Addresses : " + device.ipAddresses());

        System.out.println("Discovery Sources : " +
                device.discoverySources());

        System.out.println("First Seen : " + device.firstSeen());

        System.out.println("Last Observed : " + device.lastObserved());

        System.out.println("------------------------------------------------");
        }

        NetworkHealthConfiguration healthConfiguration =
                NetworkHealthConfiguration.fromSystemProperties();
        NetworkHealthReport healthReport;
        try (InetDnsHealthProbe dnsProbe = new InetDnsHealthProbe(healthConfiguration)) {
            NetworkHealthService healthService = new NetworkHealthService(
                    new InetLocalNetworkHealthProbe(
                            new SystemGatewayResolver(), healthConfiguration),
                    new InetInternetHealthProbe(healthConfiguration),
                    dnsProbe,
                    new NetworkQualityAnalyzer(healthConfiguration.qualityThresholds()));
            healthReport = healthService.checkHealthReport();
        }
        Long persistedHealthId = null;
        try {
            persistedHealthId = healthHistory.save(healthReport.snapshot(), healthReport.assessment());
        } catch (RuntimeException exception) {
            System.err.println("Network health snapshot persistence failed: " + exception.getMessage());
        }
        printNetworkHealth(healthReport, persistedHealthId);

        SentinelRuntimeConfiguration sentinelConfiguration =
                SentinelRuntimeConfiguration.fromSystemProperties();
        if (sentinelConfiguration.enabled()) {
            try {
                diagnosticHistory.findLatest().ifPresent(NetScopeApplication::printPreviousDiagnosticSummary);
            } catch (RuntimeException exception) {
                System.err.println("Previous Sentinel report could not be loaded: "
                        + exception.getMessage());
            }
        } else {
            System.out.println("Sentinel diagnostics are disabled (" +
                    SentinelRuntimeConfiguration.ENABLED_PROPERTY + "=false).");
        }

        MonitoringConfiguration monitoringConfiguration =
                MonitoringConfiguration.fromSystemProperties();
        NetworkMonitoringService monitoringService = new NetworkMonitoringService(
                deviceRegistry,
                new InetDeviceProbe(),
                monitoringConfiguration);
        Runtime.getRuntime().addShutdownHook(new Thread(
                monitoringService::close, "netscope-monitoring-shutdown"));
        if (sentinelConfiguration.enabled()) {
            SentinelDiagnosticRunner sentinelRunner = new SentinelDiagnosticRunner(
                    new SentinelDiagnosticEngine(sentinelConfiguration.diagnosticConfiguration()),
                    diagnosticHistory);
            monitoringService.start(() -> {
                SentinelExecutionResult result = sentinelRunner.run(
                        healthReport.snapshot(), monitoringService.getMonitoringSnapshot());
                result.report().ifPresent(report -> printDiagnosticReport(report,
                        result.persistedReportId().orElse(-1), result.error().orElse(null)));
                if (result.report().isEmpty()) {
                    System.err.println("Sentinel diagnostic run failed: "
                            + result.error().orElse("unknown error"));
                }
            });
        } else {
            monitoringService.start();
        }
        System.out.println("Continuous monitoring started (interval: "
                + monitoringConfiguration.interval().toSeconds() + " seconds).");
        System.out.println("Press Ctrl+C to stop NetScope gracefully.");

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

    private static void printDiagnosticReport(
            DiagnosticReport report, long persistedId, String persistenceError) {
        System.out.println("\nSENTINEL DIAGNOSTIC REPORT");
        System.out.println("=========================================");
        System.out.println("Report ID   : " + (persistedId > 0 ? persistedId : "not persisted"));
        System.out.println("Generated at: " + report.generatedAt());
        System.out.println("Summary     : " + report.summary());
        System.out.println("Findings    : " + report.findings().size());
        for (DiagnosticFinding finding : report.findings()) {
            System.out.println("\n[" + finding.severity() + "] " + finding.title());
            System.out.println("Category    : " + finding.category());
            System.out.println("Confidence  : " + finding.confidence());
            System.out.println("Details     : " + finding.explanation());
            System.out.println("Next action : " + finding.recommendedNextAction());
            for (var evidence : finding.supportingEvidence()) {
                System.out.println("Evidence    : " + evidence.source() + " — "
                        + evidence.observation() + evidence.observedAt()
                        .map(at -> " (" + at + ")").orElse(""));
            }
        }
        System.out.println("Persistence : " + (persistenceError == null
                ? "saved" : "failed: " + persistenceError));
        System.out.println("=========================================");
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
        snapshot.dnsMeasurement().ifPresent(dns -> {
            System.out.println("DNS queries     : " + dns.successfulQueries() + " successes, "
                    + dns.failedQueries() + " failures; failed hosts=" + dns.failedHostnames());
        });
        System.out.println("Network quality : " + snapshot.networkQuality().quality());
        System.out.println("Assessment      : " + report.assessment().summary());
        report.assessment().conditions().forEach(condition ->
                System.out.println("  - " + condition));
        System.out.println("Snapshot        : " + (persistedHealthId == null
                ? "Persistence failed" : "Persisted successfully (id=" + persistedHealthId + ")"));
        System.out.println("--------------------------------");
    }

    private static String formatLatency(Optional<LatencyMeasurement> measurement) {
        if (measurement.isEmpty()) {
            return "unavailable";
        }
        LatencyMeasurement latency = measurement.orElseThrow();
        return String.format("target=%s, min=%.2f ms, avg=%.2f ms, max=%.2f ms (%d samples)",
                latency.target(), latency.minimumMillis(), latency.averageMillis(),
                latency.maximumMillis(), latency.sampleCount());
    }

    private static String formatPacketLoss(
            Optional<com.netscope.monitoring.PacketLossMeasurement> measurement) {
        if (measurement.isEmpty()) {
            return "unavailable";
        }
        var loss = measurement.orElseThrow();
        return String.format("%.2f%% (%d/%d failed)", loss.lossPercentage(),
                loss.failedProbes(), loss.totalProbes());
    }
}

