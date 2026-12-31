package com.netscope.discovery;

import com.netscope.core.model.Device;
import com.netscope.core.model.DeviceRecord;
import com.netscope.core.model.GatewayInfo;
import com.netscope.core.model.HostProbeResult;
import com.netscope.core.model.LocalSubnet;
import com.netscope.core.model.NetworkInterfaceInfo;
import com.netscope.monitoring.DeviceMonitoringSnapshot;
import com.netscope.monitoring.DiagnosticHistoryRepository;
import com.netscope.monitoring.NetworkHealthHistoryRepository;
import com.netscope.monitoring.NetworkHealthReport;
import com.netscope.collector.TrafficCollectorRuntime;
import com.netscope.monitoring.StoredDiagnosticReport;
import com.netscope.traffic.TrafficAccountingConfiguration;
import com.netscope.traffic.TrafficBindingService;
import com.netscope.traffic.TrafficQueryService;
import com.netscope.traffic.TrafficCoverageAssessment;
import com.netscope.traffic.TrafficAuditService;
import com.netscope.traffic.TrafficReconciliationService;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;

/** Shared application runtime used by both the console entry point and the REST API. */
public interface NetScopeRuntime extends AutoCloseable {
    Instant startedAt();

    List<NetworkInterfaceInfo> networkInterfaces();

    Optional<GatewayInfo> gateway();

    Optional<LocalSubnet> subnet();

    List<Device> arpDevices();

    List<HostProbeResult> responsiveHosts();

    List<DeviceRecord> devices();

    List<DeviceMonitoringSnapshot> monitoringSnapshot();

    InProcessNetScopeEventHub eventHub();

    Optional<NetworkHealthReport> initialHealthReport();

    OptionalLong initialHealthSnapshotId();

    NetworkHealthHistoryRepository healthHistoryRepository();

    DiagnosticHistoryRepository diagnosticHistoryRepository();

    Optional<StoredDiagnosticReport> previousDiagnosticReport();

    boolean sentinelEnabled();

    long monitoringIntervalSeconds();

    /** Read-only traffic query facade backed by the traffic repository. */
    TrafficQueryService trafficQueryService();

    /** Current read-only capability and measurement-coverage assessment. */
    TrafficCoverageAssessment trafficCoverageAssessment();

    default TrafficAuditService trafficAuditService() {
        throw new UnsupportedOperationException("traffic audit service is not configured");
    }

    default TrafficReconciliationService trafficReconciliationService() {
        throw new UnsupportedOperationException("traffic reconciliation service is not configured");
    }

    /** Time-bounded address binding management used by the runtime composition root. */
    TrafficBindingService trafficBindingService();

    /** Accounting configuration currently in effect. */
    TrafficAccountingConfiguration trafficAccountingConfiguration();

    /** Embedded local traffic collector, or {@code null} when traffic collection is disabled. */
    TrafficCollectorRuntime trafficCollector();

    /** Current lifecycle state used by the system-management API. */
    default NetScopeRuntimeStatus managementStatus() {
        return NetScopeRuntimeStatus.running(startedAt(), trafficCollector() != null);
    }

    /** Restarts the in-process NetScope runtime while preserving persistent data. */
    default NetScopeRuntimeStatus restart() {
        throw new UnsupportedOperationException("runtime restart is not configured");
    }

    /** Replaces the configured database with a freshly initialized database and restarts the runtime. */
    default NetScopeRuntimeStatus resetAllData(String confirmation) {
        throw new UnsupportedOperationException("runtime reset is not configured");
    }

    @Override
    void close();
}
