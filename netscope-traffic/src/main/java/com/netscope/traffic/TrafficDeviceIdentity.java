package com.netscope.traffic;

import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Snapshot of a discovered device used to create conservative address bindings. */
public record TrafficDeviceIdentity(UUID deviceId, String macAddress, Set<String> ipAddresses) {
    public TrafficDeviceIdentity {
        Objects.requireNonNull(deviceId, "deviceId");
        macAddress = TrafficCounterSnapshot.normalizeMac(macAddress);
        ipAddresses = Set.copyOf(Objects.requireNonNull(ipAddresses, "ipAddresses"));
    }
}
