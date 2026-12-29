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
import com.netscope.monitoring.StoredDiagnosticReport;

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

    @Override
    void close();
}
