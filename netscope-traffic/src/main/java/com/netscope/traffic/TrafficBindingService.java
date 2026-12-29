package com.netscope.traffic;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Logger;

/**
 * Registers time-bounded address bindings. Bindings only become valid from the registration
 * instant; cumulative historical IP lists are never treated as past ownership.
 */
public final class TrafficBindingService {
    private static final Logger LOGGER = Logger.getLogger(TrafficBindingService.class.getName());
    private static final String DEVICE_REGISTRY_SOURCE = "device-registry";
    private static final String STATIC_CONFIG_SOURCE = "nftables-config";

    private final TrafficAccountingRepository repository;

    public TrafficBindingService(TrafficAccountingRepository repository) {
        this.repository = Objects.requireNonNull(repository, "repository");
    }

    /** Starts a new collector session: previous open bindings are closed and preserved. */
    public void beginSession(Instant at) {
        repository.closeAllOpenBindings(Objects.requireNonNull(at, "at"));
    }

    /**
     * Opens bindings for the currently discovered identity of each device. A binding with both
     * MAC and IP is HIGH confidence; an IP-only (no MAC) binding is LOW confidence and is never
     * used for reliable per-device attribution.
     */
    public void registerDiscoveredDevices(List<TrafficDeviceIdentity> devices, Instant at) {
        Objects.requireNonNull(devices, "devices");
        Objects.requireNonNull(at, "at");
        Set<UUID> known = repository.findKnownDeviceIds();
        for (TrafficDeviceIdentity device : devices) {
            if (!known.contains(device.deviceId())) {
                LOGGER.warning("Skipping traffic binding for unknown device " + device.deviceId());
                continue;
            }
            String mac = TrafficCounterSnapshot.normalizeMac(device.macAddress());
            for (String rawIp : device.ipAddresses().stream().sorted().toList()) {
                String ip = TrafficCounterSnapshot.normalizeIp(rawIp);
                if (ip == null) continue;
                boolean reliable = mac != null;
                repository.saveBinding(new TrafficAddressBinding(
                        device.deviceId(), ip, mac,
                        reliable ? AttributionMethod.DEVICE_REGISTRY : AttributionMethod.IP_ONLY,
                        reliable ? MeasurementConfidence.HIGH : MeasurementConfidence.LOW,
                        DEVICE_REGISTRY_SOURCE,
                        "device-registry:" + device.deviceId() + ":" + ip,
                        at, null));
            }
        }
    }

    /**
     * Registers an explicit operator-configured static binding for a named counter. Returns
     * false (and saves nothing) when the device is not present in the device registry.
     */
    public boolean registerStaticBinding(UUID deviceId, String ipAddress, String macAddress,
                                         String rawIdentity, Instant at) {
        if (deviceId == null) return false;
        Objects.requireNonNull(at, "at");
        if (!repository.findKnownDeviceIds().contains(deviceId)) {
            LOGGER.warning("Skipping static traffic binding for unknown device " + deviceId);
            return false;
        }
        repository.saveBinding(new TrafficAddressBinding(
                deviceId, ipAddress, macAddress, AttributionMethod.STATIC_CONFIG,
                MeasurementConfidence.HIGH, STATIC_CONFIG_SOURCE,
                rawIdentity == null || rawIdentity.isBlank() ? "nftables-config:" + deviceId : rawIdentity,
                at, null));
        return true;
    }
}
