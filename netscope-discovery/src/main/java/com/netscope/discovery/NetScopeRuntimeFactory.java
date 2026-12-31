package com.netscope.discovery;

import com.netscope.core.discovery.ActiveHostScanner;
import com.netscope.core.discovery.DeviceDiscovery;
import com.netscope.core.discovery.DeviceRegistry;
import com.netscope.core.discovery.GatewayResolver;
import com.netscope.core.discovery.SubnetResolver;
import com.netscope.core.model.Device;
import com.netscope.core.model.DeviceRecord;
import com.netscope.core.model.GatewayInfo;
import com.netscope.core.model.HostProbeResult;
import com.netscope.core.model.LocalSubnet;
import com.netscope.core.model.NetworkInterfaceInfo;
import com.netscope.collector.CollectorConfiguration;
import com.netscope.collector.LocalInProcessBatchSink;
import com.netscope.collector.NftablesCounterBinding;
import com.netscope.collector.TrafficCollectorRuntime;
import com.netscope.collector.TrafficDomainConfiguration;
import com.netscope.collector.TrafficSourceAdapter;
import com.netscope.monitoring.DiagnosticHistoryRepository;
import com.netscope.monitoring.MonitoringConfiguration;
import com.netscope.monitoring.NetworkHealthConfiguration;
import com.netscope.monitoring.NetworkHealthHistoryRepository;
import com.netscope.monitoring.NetworkHealthReport;
import com.netscope.monitoring.NetworkHealthScheduler;
import com.netscope.monitoring.NetworkMonitoringService;
import com.netscope.monitoring.SentinelCycleCoordinator;
import com.netscope.monitoring.SentinelDiagnosticEngine;
import com.netscope.monitoring.SentinelDiagnosticRunner;
import com.netscope.monitoring.SentinelExecutionResult;
import com.netscope.monitoring.SentinelRuntimeConfiguration;
import com.netscope.monitoring.StoredDiagnosticReport;
import com.netscope.storage.DatabaseInitializer;
import com.netscope.storage.DatabasePathResolver;
import com.netscope.storage.SqliteDeviceRegistry;
import com.netscope.storage.SqliteDiagnosticHistoryRepository;
import com.netscope.storage.SqliteNetworkHealthHistoryRepository;
import com.netscope.storage.SqliteTrafficRepository;
import com.netscope.storage.SqliteTrafficMeasurementDomainRepository;
import com.netscope.traffic.TrafficAccountingConfiguration;
import com.netscope.traffic.TrafficAccountingService;
import com.netscope.traffic.TrafficAuditService;
import com.netscope.traffic.TrafficBindingService;
import com.netscope.traffic.TrafficDeviceIdentity;
import com.netscope.traffic.TrafficQueryService;
import com.netscope.traffic.TrafficCoverageService;
import com.netscope.traffic.TrafficReconciliationService;

import java.io.IOException;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Creates the shared NetScope service graph once for a process. */
public final class NetScopeRuntimeFactory {
    private static final Logger LOGGER = Logger.getLogger(NetScopeRuntimeFactory.class.getName());

    private NetScopeRuntimeFactory() {}

    static DatabaseInitializer createDatabaseInitializer() {
        return new DatabaseInitializer(DatabasePathResolver.resolve());
    }

    public static NetScopeRuntime start() throws IOException, SQLException {
        return start(ignored -> { });
    }

    /** The observer is called once with the first completed Sentinel result when Sentinel is enabled. */
    public static NetScopeRuntime start(Consumer<SentinelExecutionResult> diagnosticObserver)
            throws IOException, SQLException {
        Objects.requireNonNull(diagnosticObserver, "diagnosticObserver");
        Instant startedAt = Instant.now();

        List<NetworkInterfaceInfo> interfaces;
        try {
            interfaces = List.copyOf(new NetworkInterfaceScanner().discoverInterfaces());
        } catch (RuntimeException exception) {
            LOGGER.log(Level.WARNING, "Network interface discovery failed", exception);
            interfaces = List.of();
        }

        GatewayResolver gatewayResolver = new SystemGatewayResolver();
        Optional<GatewayInfo> gateway;
        try {
            gateway = gatewayResolver.detectDefaultGateway();
        } catch (IOException | RuntimeException exception) {
            LOGGER.log(Level.WARNING, "Gateway detection failed", exception);
            gateway = Optional.empty();
        }

        DatabaseInitializer databaseInitializer = createDatabaseInitializer();
        DeviceRegistry deviceRegistry = new SqliteDeviceRegistry(databaseInitializer);
        SqliteNetworkHealthHistoryRepository healthHistory =
                new SqliteNetworkHealthHistoryRepository(databaseInitializer);
        DiagnosticHistoryRepository diagnosticHistory =
                new SqliteDiagnosticHistoryRepository(databaseInitializer);
        DeviceIntelligenceService intelligenceService = new DeviceIntelligenceService(deviceRegistry);

        List<Device> arpDevices = new ArrayList<>();
        try {
            DeviceDiscovery discovery = new ArpDeviceDiscovery();
            arpDevices = List.copyOf(discovery.discoverDevices());
            intelligenceService.processArpResults(arpDevices);
        } catch (Exception exception) {
            LOGGER.log(Level.WARNING, "ARP device discovery failed", exception);
        }

        Optional<LocalSubnet> subnet = Optional.empty();
        List<HostProbeResult> responsiveHosts = List.of();
        if (gateway.isPresent()) {
            try {
                SubnetResolver subnetResolver = new SystemSubnetResolver();
                subnet = subnetResolver.resolveSubnet(gateway.orElseThrow().interfaceName());
                if (subnet.isPresent()) {
                    ActiveHostScanner activeHostScanner = new InetReachabilityScanner();
                    responsiveHosts = List.copyOf(activeHostScanner.scan(subnet.orElseThrow()));
                    intelligenceService.processActiveScanResults(responsiveHosts);
                }
            } catch (Exception exception) {
                LOGGER.log(Level.WARNING, "Active subnet scan failed", exception);
            }
        }

        NetworkHealthRuntime healthRuntime = null;
        TrafficCollectorRuntime trafficCollector = null;
        NetworkMonitoringService monitoringService = null;
        InProcessNetScopeEventHub eventHub = null;
        try {
            NetworkHealthConfiguration healthConfiguration =
                    NetworkHealthConfiguration.fromSystemProperties();
            Duration healthInterval = NetworkHealthScheduler.intervalFromSystemProperties();
            healthRuntime = NetworkHealthRuntime.initialize(
                    healthConfiguration, healthInterval, healthHistory);
            NetworkHealthReport healthReport = healthRuntime.initialReport();
            OptionalLong persistedHealthId = healthRuntime.initialSnapshotId();

            SentinelRuntimeConfiguration sentinelConfiguration =
                    SentinelRuntimeConfiguration.fromSystemProperties();
            Optional<StoredDiagnosticReport> previousDiagnostic = Optional.empty();
            if (sentinelConfiguration.enabled()) {
                try {
                    previousDiagnostic = diagnosticHistory.findLatest();
                } catch (RuntimeException exception) {
                    LOGGER.log(Level.WARNING, "Previous Sentinel report could not be loaded", exception);
                }
            }

            SqliteTrafficRepository trafficRepository =
                    new SqliteTrafficRepository(databaseInitializer);
            CollectorConfiguration collectorConfiguration =
                    CollectorConfiguration.fromSystemProperties();
            TrafficAccountingConfiguration trafficAccountingConfiguration =
                    collectorConfiguration.accountingConfiguration();
            TrafficBindingService trafficBindingService = new TrafficBindingService(trafficRepository);
            TrafficQueryService trafficQueryService = new TrafficQueryService(
                    trafficRepository, trafficAccountingConfiguration, Clock.systemUTC());
            SqliteTrafficMeasurementDomainRepository domainRepository =
                    new SqliteTrafficMeasurementDomainRepository(databaseInitializer);
            String configuredDomains = System.getProperty(TrafficDomainConfiguration.DOMAINS_PROPERTY);
            if (configuredDomains != null) {
                domainRepository.replaceAll(TrafficDomainConfiguration.fromSystemProperties());
            }
            TrafficAccountingService trafficAccountingService = new TrafficAccountingService(
                    trafficRepository, trafficAccountingConfiguration, Clock.systemUTC(), domainRepository);
            TrafficCoverageService trafficCoverageService = new TrafficCoverageService(trafficRepository,
                    domainRepository, collectorConfiguration.staleAfter(),
                    TrafficDomainConfiguration.expectedSegments(), Clock.systemUTC());
            TrafficAuditService trafficAuditService =
                    new TrafficAuditService(trafficRepository, trafficRepository);
            TrafficReconciliationService trafficReconciliationService = new TrafficReconciliationService(
                    trafficRepository, domainRepository);
            if (collectorConfiguration.enabled()) {
                try {
                    Instant bindingSessionStart = Instant.now();
                    trafficBindingService.beginSession(bindingSessionStart);
                    List<TrafficDeviceIdentity> identities = deviceRegistry.getAllDevices().stream()
                            .map(device -> new TrafficDeviceIdentity(
                                    device.id(), device.macAddress(), device.ipAddresses()))
                            .toList();
                    trafficBindingService.registerDiscoveredDevices(identities, bindingSessionStart);
                    for (NftablesCounterBinding binding : collectorConfiguration.nftablesBindings()) {
                        if (binding.deviceId() != null) {
                            trafficBindingService.registerStaticBinding(
                                    binding.deviceId(), binding.ipAddress(), binding.macAddress(),
                                    "nftables-config:" + binding.counterName(), bindingSessionStart);
                        }
                    }
                    List<TrafficSourceAdapter> adapters =
                            TrafficCollectorRuntime.platformAdapters(collectorConfiguration);
                    trafficCollector = new TrafficCollectorRuntime(collectorConfiguration, adapters,
                            new LocalInProcessBatchSink(trafficAccountingService));
                    trafficCollector.start();
                    LOGGER.info("Traffic collector started: interval="
                            + collectorConfiguration.interval()
                            + ", adapters=" + adapters.stream()
                            .map(adapter -> adapter.source().sourceId()).toList());
                } catch (RuntimeException exception) {
                    LOGGER.log(Level.SEVERE, "Traffic collector could not be started; traffic accounting "
                            + "will report sources as unavailable", exception);
                    if (trafficCollector != null) {
                        trafficCollector.closeQuietly();
                        trafficCollector = null;
                    }
                }
            }

            MonitoringConfiguration monitoringConfiguration =
                    MonitoringConfiguration.fromSystemProperties();
            eventHub = new InProcessNetScopeEventHub();
            monitoringService = new NetworkMonitoringService(
                    deviceRegistry, new InetDeviceProbe(), monitoringConfiguration, eventHub);
            if (sentinelConfiguration.enabled()) {
                SentinelDiagnosticRunner sentinelRunner = new SentinelDiagnosticRunner(
                        new SentinelDiagnosticEngine(sentinelConfiguration.diagnosticConfiguration()),
                        diagnosticHistory);
                SentinelCycleCoordinator sentinelCoordinator = new SentinelCycleCoordinator(
                        sentinelRunner, healthRuntime::latestSnapshot,
                        monitoringService::getMonitoringSnapshot, eventHub, diagnosticObserver);
                monitoringService.start(sentinelCoordinator::onCycleCompleted);
            } else {
                monitoringService.start();
            }
            healthRuntime.startMonitoring();

            LOGGER.info("NetScope runtime started: devices="
                    + deviceRegistry.getAllDevices().size()
                    + ", healthSnapshotId="
                    + (persistedHealthId.isEmpty() ? "not persisted" : persistedHealthId.getAsLong()));
            return new RuntimeImpl(startedAt, interfaces, gateway, subnet, arpDevices, responsiveHosts,
                    deviceRegistry, monitoringService, eventHub, healthRuntime,
                    Optional.of(healthReport), persistedHealthId,
                    healthHistory, diagnosticHistory, previousDiagnostic,
                    sentinelConfiguration.enabled(), monitoringConfiguration.interval().toSeconds(),
                    trafficQueryService, trafficCoverageService, trafficBindingService,
                    trafficAccountingConfiguration, trafficCollector, trafficAuditService,
                    trafficReconciliationService);
        } catch (IOException | SQLException | RuntimeException | Error exception) {
            try {
                closeQuietly(trafficCollector, "traffic collector");
            } finally {
                try {
                    closeQuietly(monitoringService, "device monitoring");
                } finally {
                    try {
                        closeQuietly(healthRuntime, "network health runtime");
                    } finally {
                        closeQuietly(eventHub, "event hub");
                    }
                }
            }
            throw exception;
        }
    }

    private static void closeQuietly(AutoCloseable resource, String name) {
        if (resource == null) {
            return;
        }
        try {
            resource.close();
        } catch (Exception exception) {
            LOGGER.log(Level.WARNING, "Runtime startup cleanup failed while closing " + name,
                    exception);
        }
    }

    private record RuntimeImpl(
            Instant startedAt,
            List<NetworkInterfaceInfo> networkInterfaces,
            Optional<GatewayInfo> gateway,
            Optional<LocalSubnet> subnet,
            List<Device> arpDevices,
            List<HostProbeResult> responsiveHosts,
            DeviceRegistry deviceRegistry,
            NetworkMonitoringService monitoringService,
            InProcessNetScopeEventHub eventHub,
            NetworkHealthRuntime healthRuntime,
            Optional<NetworkHealthReport> initialHealthReport,
            OptionalLong initialHealthSnapshotId,
            NetworkHealthHistoryRepository healthHistoryRepository,
            DiagnosticHistoryRepository diagnosticHistoryRepository,
            Optional<StoredDiagnosticReport> previousDiagnosticReport,
            boolean sentinelEnabled,
            long monitoringIntervalSeconds,
            TrafficQueryService trafficQueryService,
            TrafficCoverageService trafficCoverageService,
            TrafficBindingService trafficBindingService,
            TrafficAccountingConfiguration trafficAccountingConfiguration,
            TrafficCollectorRuntime trafficCollector,
            TrafficAuditService trafficAuditService,
            TrafficReconciliationService trafficReconciliationService
    ) implements NetScopeRuntime {
        private RuntimeImpl {
            networkInterfaces = List.copyOf(networkInterfaces);
            arpDevices = List.copyOf(arpDevices);
            responsiveHosts = List.copyOf(responsiveHosts);
        }

        @Override public List<DeviceRecord> devices() { return List.copyOf(deviceRegistry.getAllDevices()); }
        @Override public List<com.netscope.monitoring.DeviceMonitoringSnapshot> monitoringSnapshot() {
            return monitoringService.getMonitoringSnapshot();
        }
        @Override public InProcessNetScopeEventHub eventHub() { return eventHub; }
        @Override public TrafficQueryService trafficQueryService() { return trafficQueryService; }
        @Override public com.netscope.traffic.TrafficCoverageAssessment trafficCoverageAssessment() {
            return trafficCoverageService.assess();
        }
        @Override public TrafficAuditService trafficAuditService() { return trafficAuditService; }
        @Override public TrafficReconciliationService trafficReconciliationService() { return trafficReconciliationService; }
        @Override public TrafficBindingService trafficBindingService() { return trafficBindingService; }
        @Override public TrafficAccountingConfiguration trafficAccountingConfiguration() {
            return trafficAccountingConfiguration;
        }
        @Override public TrafficCollectorRuntime trafficCollector() { return trafficCollector; }
        @Override public void close() {
            try {
                if (trafficCollector != null) {
                    trafficCollector.close();
                }
            } finally {
                try {
                    monitoringService.close();
                } finally {
                    try {
                        healthRuntime.close();
                    } finally {
                        eventHub.close();
                    }
                }
            }
        }
    }
}
