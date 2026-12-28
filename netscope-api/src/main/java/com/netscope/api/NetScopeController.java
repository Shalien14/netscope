package com.netscope.api;

import com.netscope.api.dto.DeviceResponse;
import com.netscope.api.dto.GatewayResponse;
import com.netscope.api.dto.NetworkInterfaceResponse;
import com.netscope.api.dto.SubnetResponse;
import com.netscope.api.dto.SystemResponse;
import com.netscope.core.model.DeviceRecord;
import com.netscope.discovery.NetScopeRuntime;
import com.netscope.monitoring.DeviceMonitoringSnapshot;
import com.netscope.monitoring.DeviceStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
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
    private final NetScopeRuntime runtime;

    public NetScopeController(NetScopeRuntime runtime) {
        this.runtime = runtime;
    }

    @GetMapping("/system")
    public SystemResponse system() {
        Package appPackage = NetScopeApiApplication.class.getPackage();
        String version = appPackage == null ? null : appPackage.getImplementationVersion();
        return new SystemResponse("NetScope", version, "UP", runtime.startedAt(), Instant.now());
    }

    @GetMapping("/network/interfaces")
    public List<NetworkInterfaceResponse> interfaces() {
        return runtime.networkInterfaces().stream()
                .map(info -> new NetworkInterfaceResponse(info.name(), info.displayName(),
                        availableValue(info.macAddress()), info.ipAddress(),
                        info.up() ? "UP" : "DOWN", info.loopback()))
                .toList();
    }

    @GetMapping("/network/gateway")
    public GatewayResponse gateway() {
        return runtime.gateway()
                .map(info -> new GatewayResponse(true, info.ipAddress(), info.interfaceName()))
                .orElseGet(() -> new GatewayResponse(false, null, null));
    }

    @GetMapping("/network/subnet")
    public SubnetResponse subnet() {
        return runtime.subnet()
                .map(info -> new SubnetResponse(true, info.interfaceName(), info.localIpAddress(),
                        info.networkAddress(), info.broadcastAddress(), info.prefixLength()))
                .orElseGet(() -> new SubnetResponse(false, null, null, null, null, null));
    }

    @GetMapping("/devices")
    public List<DeviceResponse> devices() {
        Map<UUID, DeviceMonitoringSnapshot> monitoringById = runtime.monitoringSnapshot().stream()
                .collect(Collectors.toMap(DeviceMonitoringSnapshot::deviceId, Function.identity()));
        return runtime.devices().stream()
                .sorted(Comparator.comparing(device -> device.id().toString()))
                .map(device -> deviceResponse(device, monitoringById.get(device.id())))
                .toList();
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

    private String availableValue(String value) {
        if (value == null || value.isBlank() || value.equalsIgnoreCase("Unavailable")
                || value.equalsIgnoreCase("Unknown")) return null;
        return value;
    }
}
