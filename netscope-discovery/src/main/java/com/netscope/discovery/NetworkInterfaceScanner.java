
package com.netscope.discovery;

import com.netscope.core.discovery.NetworkDiscovery;
import com.netscope.core.model.NetworkInterfaceInfo;

import java.net.NetworkInterface;
import java.net.SocketException;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;

public class NetworkInterfaceScanner implements NetworkDiscovery {

    @Override
    public List<NetworkInterfaceInfo> discoverInterfaces() {

        List<NetworkInterfaceInfo> interfaces = new ArrayList<>();

        try {
            Enumeration<NetworkInterface> networkInterfaces =
                    NetworkInterface.getNetworkInterfaces();

            while (networkInterfaces.hasMoreElements()) {

                NetworkInterface networkInterface =
                        networkInterfaces.nextElement();

                String macAddress = getMacAddress(networkInterface);

                var addresses = networkInterface.getInetAddresses();

                while (addresses.hasMoreElements()) {

                    var address = addresses.nextElement();

                    interfaces.add(new NetworkInterfaceInfo(
                            networkInterface.getName(),
                            networkInterface.getDisplayName(),
                            macAddress,
                            address.getHostAddress(),
                            networkInterface.isUp(),
                            networkInterface.isLoopback()
                    ));
                }
            }

        } catch (SocketException e) {
            throw new RuntimeException(
                    "Unable to discover network interfaces", e
            );
        }

        return interfaces;
    }

    private String getMacAddress(NetworkInterface networkInterface)
            throws SocketException {

        byte[] hardwareAddress = networkInterface.getHardwareAddress();

        if (hardwareAddress == null) {
            return "Unavailable";
        }

        StringBuilder mac = new StringBuilder();

        for (int i = 0; i < hardwareAddress.length; i++) {
            mac.append(String.format("%02X", hardwareAddress[i] & 0xFF));

            if (i < hardwareAddress.length - 1) {
                mac.append(":");
            }
        }

        return mac.toString();
    }
}

