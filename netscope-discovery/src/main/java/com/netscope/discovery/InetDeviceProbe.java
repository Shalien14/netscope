package com.netscope.discovery;

import com.netscope.core.model.DeviceRecord;
import com.netscope.monitoring.DeviceProbe;

import java.io.IOException;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.util.Objects;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Probes each stored numeric IP on the device's recorded network interface. */
public final class InetDeviceProbe implements DeviceProbe {

    private static final Logger LOGGER = Logger.getLogger(InetDeviceProbe.class.getName());

    private static final int TTL = 64;
    private static final int TIMEOUT_MS = 1000;

    private final InterfaceLookup interfaceLookup;
    private final ReachabilityCheck reachabilityCheck;

    public InetDeviceProbe() {
        this(NetworkInterface::getByName,
                (address, networkInterface) ->
                        address.isReachable(networkInterface, TTL, TIMEOUT_MS));
    }

    InetDeviceProbe(InterfaceLookup interfaceLookup, ReachabilityCheck reachabilityCheck) {
        this.interfaceLookup = Objects.requireNonNull(interfaceLookup, "interfaceLookup");
        this.reachabilityCheck = Objects.requireNonNull(reachabilityCheck, "reachabilityCheck");
    }

    @Override
    public boolean isReachable(DeviceRecord device) {
        if (device == null || device.interfaceName() == null
                || device.interfaceName().isBlank()
                || device.interfaceName().equalsIgnoreCase("Unknown")
                || device.ipAddresses().isEmpty()) {
            return false;
        }

        NetworkInterface networkInterface;
        try {
            networkInterface = interfaceLookup.find(device.interfaceName());
            if (networkInterface == null || !networkInterface.isUp()) {
                return false;
            }
        } catch (SocketException | SecurityException exception) {
            LOGGER.log(Level.FINE,
                    "Unable to use interface " + device.interfaceName() + " for device "
                            + device.id(), exception);
            return false;
        }

        for (String ipAddress : device.ipAddresses()) {
            InetAddress address = NumericAddressParser.parse(ipAddress);
            if (address == null) {
                continue;
            }
            try {
                if (reachabilityCheck.isReachable(address, networkInterface)) {
                    return true;
                }
            } catch (IOException | SecurityException exception) {
                // A single bad address must not prevent trying the device's other IPs.
                LOGGER.log(Level.FINE,
                        "Reachability check failed for device " + device.id()
                                + " at " + ipAddress, exception);
            }
        }
        return false;
    }

    @FunctionalInterface
    interface InterfaceLookup {
        NetworkInterface find(String name) throws SocketException;
    }

    @FunctionalInterface
    interface ReachabilityCheck {
        boolean isReachable(InetAddress address, NetworkInterface networkInterface)
                throws IOException;
    }
}
