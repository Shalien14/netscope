package com.netscope.discovery;

import com.netscope.core.discovery.DeviceRegistry;
import com.netscope.core.model.DeviceRecord;
import com.netscope.core.model.DiscoverySource;
import com.netscope.monitoring.DeviceStatus;
import com.netscope.monitoring.MonitoringConfiguration;
import com.netscope.monitoring.NetworkMonitoringService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Assumptions;

import java.io.IOException;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.time.Duration;
import java.time.Instant;
import java.util.Enumeration;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InetDeviceProbeTest {

    @Test
    void probesReachableLocalGateway() throws Exception {
        var gateway = new SystemGatewayResolver().detectDefaultGateway();
        Assumptions.assumeTrue(gateway.isPresent(), "No default gateway is configured");

        DeviceRecord device = device(Set.of(gateway.orElseThrow().ipAddress()),
                gateway.orElseThrow().interfaceName());

        assertTrue(new InetDeviceProbe().isReachable(device));
    }

    @Test
    void returnsFalseForUnreachableTestAddress() throws Exception {
        var gateway = new SystemGatewayResolver().detectDefaultGateway();
        Assumptions.assumeTrue(gateway.isPresent(), "No default gateway is configured");

        DeviceRecord device = device(Set.of("192.0.2.1"), gateway.orElseThrow().interfaceName());

        assertFalse(new InetDeviceProbe().isReachable(device));
    }

    @Test
    void triesAvailableAddressesUntilOneResponds() throws Exception {
        NetworkInterface loopback = loopbackInterface();
        AtomicInteger probes = new AtomicInteger();
        InetDeviceProbe probe = new InetDeviceProbe(
                ignored -> loopback,
                (address, networkInterface) -> {
                    probes.incrementAndGet();
                    return address.isLoopbackAddress();
                });

        DeviceRecord device = device(Set.of("not-an-ip", "127.0.0.1", "198.51.100.7"),
                loopback.getName());

        assertTrue(probe.isReachable(device));
        assertTrue(probes.get() >= 1);
        assertTrue(probes.get() <= 2);
    }

    @Test
    void unavailableInterfaceIsAHandledProbeFailure() {
        DeviceRecord device = device(Set.of("127.0.0.1"), "missing-interface");

        assertFalse(new InetDeviceProbe().isReachable(device));
    }

    @Test
    void failedDeviceDoesNotInterruptOtherDevicesAndRealResultsChangeStatus() throws Exception {
        NetworkInterface loopback = loopbackInterface();
        UUID failedId = UUID.randomUUID();
        UUID reachableId = UUID.randomUUID();
        DeviceRecord failed = device(failedId, Set.of("127.0.0.1"), "missing-interface");
        DeviceRecord reachable = device(reachableId, Set.of("127.0.0.1"), loopback.getName());
        MutableRegistry registry = new MutableRegistry(List.of(failed, reachable));

        try (NetworkMonitoringService service = new NetworkMonitoringService(
                registry, new InetDeviceProbe(), new MonitoringConfiguration(Duration.ofSeconds(30), 3))) {
            service.runMonitoringCycle();

            assertEquals(DeviceStatus.SUSPECTED_OFFLINE, service.getStatus(failedId).status());
            assertEquals(DeviceStatus.ONLINE, service.getStatus(reachableId).status());

            registry.setDevices(List.of(device(reachableId, Set.of("192.0.2.1"), loopback.getName())));
            service.runMonitoringCycle();
            service.runMonitoringCycle();
            service.runMonitoringCycle();
            assertEquals(DeviceStatus.OFFLINE, service.getStatus(reachableId).status());

            registry.setDevices(List.of(device(reachableId, Set.of("127.0.0.1"), loopback.getName())));
            service.runMonitoringCycle();
            assertEquals(DeviceStatus.ONLINE, service.getStatus(reachableId).status());
        }
    }

    private NetworkInterface loopbackInterface() throws SocketException {
        Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
        while (interfaces.hasMoreElements()) {
            NetworkInterface networkInterface = interfaces.nextElement();
            if (networkInterface.isLoopback() && networkInterface.isUp()) {
                return networkInterface;
            }
        }
        throw new SocketException("No active loopback interface");
    }

    private DeviceRecord device(Set<String> ips, String interfaceName) {
        return device(UUID.randomUUID(), ips, interfaceName);
    }

    private DeviceRecord device(UUID id, Set<String> ips, String interfaceName) {
        Instant now = Instant.now();
        return new DeviceRecord(id, null, null, interfaceName, ips,
                Set.of(DiscoverySource.ACTIVE_PROBE), now, now);
    }

    private static final class MutableRegistry implements DeviceRegistry {
        private List<DeviceRecord> devices;

        private MutableRegistry(List<DeviceRecord> devices) {
            this.devices = devices;
        }

        private void setDevices(List<DeviceRecord> devices) {
            this.devices = devices;
        }

        @Override
        public DeviceRecord register(com.netscope.core.model.DeviceObservation observation) {
            throw new UnsupportedOperationException("Not used in this test");
        }

        @Override
        public List<DeviceRecord> getAllDevices() {
            return devices;
        }
    }
}
