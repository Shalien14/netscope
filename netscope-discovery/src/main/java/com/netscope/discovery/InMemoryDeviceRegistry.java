package com.netscope.discovery;

import com.netscope.core.discovery.DeviceRegistry;
import com.netscope.core.model.DeviceObservation;
import com.netscope.core.model.DeviceRecord;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

public class InMemoryDeviceRegistry implements DeviceRegistry {

    private final List<DeviceRecord> devices = new ArrayList<>();

    @Override
    public synchronized DeviceRecord register(
            DeviceObservation observation
    ) {

        String mac = normalizeMac(observation.macAddress());

        DeviceRecord existing = findMatchingDevice(
                observation.ipAddress(),
                mac
        );

        if (existing == null) {

            DeviceRecord newDevice = new DeviceRecord(
                    UUID.randomUUID(),
                    mac,
                    observation.hostname(),
                    observation.interfaceName(),
                    Set.of(observation.ipAddress()),
                    Set.of(observation.source()),
                    observation.observedAt(),
                    observation.observedAt()
            );

            devices.add(newDevice);

            return newDevice;
        }

        Set<String> ipAddresses =
                new HashSet<>(existing.ipAddresses());

        ipAddresses.add(observation.ipAddress());

        Set<com.netscope.core.model.DiscoverySource> sources =
                new HashSet<>(existing.discoverySources());

        sources.add(observation.source());

        String updatedMac = existing.macAddress();

        if (updatedMac == null) {
            updatedMac = mac;
        }

        String hostname = observation.hostname() != null
                ? observation.hostname()
                : existing.hostname();

        String interfaceName =
                !"Unknown".equals(observation.interfaceName())
                        ? observation.interfaceName()
                        : existing.interfaceName();

        DeviceRecord updated = new DeviceRecord(
                existing.id(),
                updatedMac,
                hostname,
                interfaceName,
                ipAddresses,
                sources,
                existing.firstSeen(),
                observation.observedAt().isAfter(existing.lastObserved())
                        ? observation.observedAt()
                        : existing.lastObserved()
        );

        devices.set(devices.indexOf(existing), updated);

        return updated;
    }

    private DeviceRecord findMatchingDevice(
            String ipAddress,
            String macAddress
    ) {

        // Prefer matching by MAC address when available.
        if (macAddress != null) {

            for (DeviceRecord device : devices) {

                if (macAddress.equals(device.macAddress())) {
                    return device;
                }
            }
        }

        // If there is no MAC, match by IP.
        // If a MAC is available, only promote an IP-only record.
        for (DeviceRecord device : devices) {

            if (!device.ipAddresses().contains(ipAddress)) {
                continue;
            }

            if (macAddress == null
                    || device.macAddress() == null
                    || device.macAddress().equals(macAddress)) {
                return device;
            }
        }

        return null;
    }

    private String normalizeMac(String macAddress) {

        if (macAddress == null
                || macAddress.isBlank()
                || macAddress.equalsIgnoreCase("Unknown")
                || macAddress.equalsIgnoreCase("Unavailable")) {
            return null;
        }

        return macAddress.toLowerCase(Locale.ROOT);
    }

    @Override
    public synchronized List<DeviceRecord> getAllDevices() {
        return List.copyOf(devices);
    }
}

