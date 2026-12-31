package com.netscope.api;

import com.netscope.api.dto.DeviceResponse;
import com.netscope.api.dto.DiagnosticHistoryResponse;
import com.netscope.api.dto.DiagnosticReportResponse;
import com.netscope.api.dto.GatewayResponse;
import com.netscope.api.dto.HealthHistoryResponse;
import com.netscope.api.dto.HealthResponse;
import com.netscope.api.dto.NetworkInterfaceResponse;
import com.netscope.api.dto.SubnetResponse;
import com.netscope.api.dto.SystemResponse;
import com.netscope.api.dto.SystemManagementResponse;
import com.netscope.api.dto.SystemResetRequest;
import com.netscope.core.model.DeviceRecord;
import com.netscope.discovery.NetScopeRuntime;
import com.netscope.discovery.NetScopeRuntimeStatus;
import com.netscope.monitoring.DeviceMonitoringSnapshot;
import com.netscope.monitoring.DeviceStatus;
import com.netscope.monitoring.StoredDiagnosticReport;
import com.netscope.monitoring.StoredNetworkHealthSnapshot;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/v1")
public class NetScopeController {
    private static final int MAX_HISTORY_LIMIT = 100;
    private final NetScopeRuntime runtime;

    public NetScopeController(NetScopeRuntime runtime) {
        this.runtime = runtime;
    }

    @GetMapping("/system")
    @Operation(summary = "Get NetScope system status")
    @ApiResponse(responseCode = "200", description = "Application status and timestamps")
    public SystemResponse system() {
        Package appPackage = NetScopeApiApplication.class.getPackage();
        String version = appPackage == null ? null : appPackage.getImplementationVersion();
        String apiStatus = switch (runtime.managementStatus().state()) {
            case RUNNING -> "UP";
            case RESTARTING, RESETTING -> "OUT_OF_SERVICE";
            case STOPPED, ERROR -> "DOWN";
        };
        return new SystemResponse("NetScope", version, apiStatus, runtime.startedAt(), Instant.now());
    }

    @GetMapping("/system/management/status")
    @Operation(summary = "Get backend and collector lifecycle status")
    public SystemManagementResponse managementStatus() {
        return managementResponse(runtime.managementStatus());
    }

    @PostMapping("/system/management/restart")
    @Operation(summary = "Restart the in-process NetScope runtime while preserving data")
    public SystemManagementResponse restart() {
        return managementResponse(runtime.restart());
    }

    @PostMapping("/system/management/reset")
    @Operation(summary = "Delete persistent NetScope data and initialize a fresh database")
    public SystemManagementResponse reset(@RequestBody SystemResetRequest request) {
        return managementResponse(runtime.resetAllData(request == null ? null : request.confirmation()));
    }

    @GetMapping("/network/interfaces")
    @Operation(summary = "List discovered network interfaces")
    public List<NetworkInterfaceResponse> interfaces() {
        return runtime.networkInterfaces().stream()
                .map(info -> new NetworkInterfaceResponse(info.name(), info.displayName(),
                        availableValue(info.macAddress()), info.ipAddress(),
                        info.up() ? "UP" : "DOWN", info.loopback()))
                .toList();
    }

    @GetMapping("/network/gateway")
    @Operation(summary = "Get cached default gateway information")
    public GatewayResponse gateway() {
        return runtime.gateway()
                .map(info -> new GatewayResponse(true, info.ipAddress(), info.interfaceName()))
                .orElseGet(() -> new GatewayResponse(false, null, null));
    }

    @GetMapping("/network/subnet")
    @Operation(summary = "Get cached local subnet information")
    public SubnetResponse subnet() {
        return runtime.subnet()
                .map(info -> new SubnetResponse(true, info.interfaceName(), info.localIpAddress(),
                        info.networkAddress(), info.broadcastAddress(), info.prefixLength()))
                .orElseGet(() -> new SubnetResponse(false, null, null, null, null, null));
    }

    @GetMapping("/devices")
    @Operation(summary = "List registered devices and their current monitoring status")
    public List<DeviceResponse> devices() {
        Map<UUID, DeviceMonitoringSnapshot> monitoringById = runtime.monitoringSnapshot().stream()
                .collect(Collectors.toMap(DeviceMonitoringSnapshot::deviceId, Function.identity()));
        return runtime.devices().stream()
                .sorted(Comparator.comparing(device -> device.id().toString()))
                .map(device -> deviceResponse(device, monitoringById.get(device.id())))
                .toList();
    }

    @GetMapping("/health")
    @Operation(summary = "Get the latest network health snapshot and assessment")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Latest health snapshot",
                    content = @Content(schema = @Schema(implementation = HealthResponse.class))),
            @ApiResponse(responseCode = "404", description = "No health snapshot is available",
                    content = @Content(schema = @Schema(implementation = com.netscope.api.dto.ApiErrorResponse.class)))
    })
    public HealthResponse health() {
        return runtime.healthHistoryRepository().findLatest().map(ApiResponseMapper::health)
                .or(() -> runtime.initialHealthReport().map(report ->
                        ApiResponseMapper.health(report.snapshot(), report.assessment())))
                .orElseThrow(() -> new ApiResourceNotFoundException("Health snapshot"));
    }

    @GetMapping("/health/history")
    @Operation(summary = "Get recent persisted health snapshots, newest first")
    @ApiResponses({@ApiResponse(responseCode = "200", description = "Recent health snapshots"),
            @ApiResponse(responseCode = "400", description = "The requested limit is out of range")})
    public HealthHistoryResponse healthHistory(
            @Parameter(description = "Number of snapshots to return, from 1 through 100")
            @RequestParam(name = "limit", defaultValue = "20") int limit) {
        validateHistoryLimit(limit);
        List<HealthResponse> snapshots = runtime.healthHistoryRepository().findRecent(limit).stream()
                .sorted(Comparator.comparing((StoredNetworkHealthSnapshot stored) ->
                                stored.snapshot().measuredAt()).reversed()
                        .thenComparing(Comparator.comparingLong(StoredNetworkHealthSnapshot::id).reversed()))
                .map(ApiResponseMapper::health).toList();
        return new HealthHistoryResponse(limit, snapshots.size(), snapshots);
    }

    @GetMapping("/diagnostics")
    @Operation(summary = "Get the latest persisted Sentinel diagnostic report")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Latest Sentinel report",
                    content = @Content(schema = @Schema(implementation = DiagnosticReportResponse.class))),
            @ApiResponse(responseCode = "404", description = "No diagnostic report is available",
                    content = @Content(schema = @Schema(implementation = com.netscope.api.dto.ApiErrorResponse.class)))
    })
    public DiagnosticReportResponse diagnostics() {
        return runtime.diagnosticHistoryRepository().findLatest().map(ApiResponseMapper::diagnostic)
                .orElseThrow(() -> new ApiResourceNotFoundException("Diagnostic report"));
    }

    @GetMapping("/diagnostics/history")
    @Operation(summary = "Get recent persisted Sentinel reports, newest first")
    @ApiResponses({@ApiResponse(responseCode = "200", description = "Recent Sentinel reports"),
            @ApiResponse(responseCode = "400", description = "The requested limit is out of range")})
    public DiagnosticHistoryResponse diagnosticHistory(
            @Parameter(description = "Number of reports to return, from 1 through 100")
            @RequestParam(name = "limit", defaultValue = "20") int limit) {
        validateHistoryLimit(limit);
        List<DiagnosticReportResponse> reports = runtime.diagnosticHistoryRepository()
                .findRecent(limit).stream()
                .sorted(Comparator.comparing((StoredDiagnosticReport stored) ->
                                stored.report().generatedAt()).reversed()
                        .thenComparing(Comparator.comparingLong(StoredDiagnosticReport::id).reversed()))
                .map(ApiResponseMapper::diagnostic).toList();
        return new DiagnosticHistoryResponse(limit, reports.size(), reports);
    }

    @GetMapping("/diagnostics/{id}")
    @Operation(summary = "Get a Sentinel diagnostic report by ID")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "The requested Sentinel report",
                    content = @Content(schema = @Schema(implementation = DiagnosticReportResponse.class))),
            @ApiResponse(responseCode = "400", description = "The report ID is invalid"),
            @ApiResponse(responseCode = "404", description = "The report does not exist",
                    content = @Content(schema = @Schema(implementation = com.netscope.api.dto.ApiErrorResponse.class)))
    })
    public DiagnosticReportResponse diagnosticById(
            @Parameter(description = "Positive database ID of a persisted Sentinel report", example = "17")
            @PathVariable(name = "id") long id) {
        if (id <= 0) throw new IllegalArgumentException("id must be positive");
        return runtime.diagnosticHistoryRepository().findById(id).map(ApiResponseMapper::diagnostic)
                .orElseThrow(() -> new ApiResourceNotFoundException("Diagnostic report"));
    }

    private DeviceResponse deviceResponse(DeviceRecord device, DeviceMonitoringSnapshot monitoring) {
        return new DeviceResponse(
                device.id(),
                device.ipAddresses().stream().sorted().toList(),
                availableValue(device.macAddress()),
                availableValue(device.hostname()),
                availableValue(device.interfaceName()),
                device.discoverySources().stream().map(Enum::name).sorted().toList(),
                device.firstSeen(),
                device.lastObserved(),
                monitoring == null ? DeviceStatus.UNKNOWN.name() : monitoring.status().status().name(),
                monitoring == null ? null : monitoring.lastEvaluatedAt().orElse(null));
    }

    private static SystemManagementResponse managementResponse(NetScopeRuntimeStatus status) {
        String backend = switch (status.state()) {
            case RUNNING -> "RUNNING";
            case RESTARTING -> "RESTARTING";
            case RESETTING -> "RESETTING";
            case STOPPED -> "STOPPED";
            case ERROR -> "ERROR";
        };
        String collector = switch (status.state()) {
            case RUNNING -> status.collectorRunning() ? "RUNNING" : "STOPPED";
            case RESTARTING, RESETTING -> "RESTARTING";
            case STOPPED -> "STOPPED";
            case ERROR -> "ERROR";
        };
        return new SystemManagementResponse(status.state().name(), backend, collector,
                status.startedAt(), status.lastSuccessfulStartupAt(), status.detail());
    }

    private String availableValue(String value) {
        if (value == null || value.isBlank() || value.equalsIgnoreCase("Unavailable")
                || value.equalsIgnoreCase("Unknown")) return null;
        return value;
    }

    private void validateHistoryLimit(int limit) {
        if (limit < 1 || limit > MAX_HISTORY_LIMIT) {
            throw new IllegalArgumentException("limit must be between 1 and " + MAX_HISTORY_LIMIT);
        }
    }
}
