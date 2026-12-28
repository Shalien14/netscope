package com.netscope.discovery;

import com.netscope.core.discovery.DeviceRegistry;
import com.netscope.core.model.Device;
import com.netscope.core.model.DeviceObservation;
import com.netscope.core.model.DeviceRecord;
import com.netscope.core.model.DiscoverySource;
import com.netscope.core.model.HostProbeResult;

import java.util.List;

public class DeviceIntelligenceService {

    private final DeviceRegistry registry;

    public DeviceIntelligenceService(DeviceRegistry registry) {
        this.registry = registry;
    }

    public void processArpResults(List<Device> devices) {

        for (Device device : devices) {

            DeviceObservation observation = new DeviceObservation(
                    device.ipAddress(),
                    device.macAddress(),
                    device.hostname(),
                    device.interfaceName(),
                    DiscoverySource.ARP_CACHE,
                    device.observedAt()
            );

            registry.register(observation);
        }
    }

    public void processActiveScanResults(
            List<HostProbeResult> hosts
    ) {

        for (HostProbeResult host : hosts) {

            DeviceObservation observation = new DeviceObservation(
                    host.ipAddress(),
                    null,
                    null,
                    host.interfaceName(),
                    DiscoverySource.ACTIVE_PROBE,
                    host.observedAt()
            );

            registry.register(observation);
        }
    }

    public List<DeviceRecord> getDevices() {
        return registry.getAllDevices();
    }
}
