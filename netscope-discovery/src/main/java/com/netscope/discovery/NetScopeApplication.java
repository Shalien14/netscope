
package com.netscope.discovery;

import com.netscope.core.model.NetworkInterfaceInfo;

import com.netscope.core.model.Device;

import com.netscope.core.model.GatewayInfo;
import com.netscope.core.discovery.DeviceDiscovery;

import java.util.Optional;
import java.util.List;

public class NetScopeApplication {

    public static void main(String[] args) {

        System.out.println("""
                
                =========================================
                       NetScope Network Intelligence
                =========================================
                See Your Network. Understand Everything.
                
                """);

        NetworkInterfaceScanner scanner =
                new NetworkInterfaceScanner();

        List<NetworkInterfaceInfo> interfaces =
                scanner.discoverInterfaces();

        System.out.println("NETWORK INTERFACES");
        System.out.println("-----------------------------------------");

        for (NetworkInterfaceInfo info : interfaces) {

            System.out.println("Name       : " + info.name());
            System.out.println("Display    : " + info.displayName());
            System.out.println("IP Address : " + info.ipAddress());
            System.out.println("MAC Address: " + info.macAddress());
            System.out.println("Status     : " + (info.up() ? "UP" : "DOWN"));
            System.out.println("Loopback   : " + info.loopback());

            System.out.println("-----------------------------------------");
        }
        System.out.println("\nNETWORK GATEWAY");
        System.out.println("-----------------------------------------");

        try {

            SystemGatewayResolver gatewayResolver =
                    new SystemGatewayResolver();

            Optional<GatewayInfo> gateway =
                    gatewayResolver.detectDefaultGateway();

            if (gateway.isPresent()) {

                GatewayInfo info = gateway.get();

                System.out.println(
                        "Gateway IP       : " + info.ipAddress()
                );

                System.out.println(
                        "Active Interface : " + info.interfaceName()
                );

                System.out.println("Route Status     : DEFAULT");

            } else {

                System.out.println("No default gateway found.");

            }

        } catch (Exception e) {

            System.err.println(
                    "Gateway detection failed: " + e.getMessage()
            );

        }

        System.out.println("-----------------------------------------");

        System.out.println("\nDISCOVERED DEVICES");
        System.out.println("------------------------------------------------");

        try {

            DeviceDiscovery deviceDiscovery =
                    new ArpDeviceDiscovery();

            List<Device> devices =
                    deviceDiscovery.discoverDevices();

            if (devices.isEmpty()) {

                System.out.println(
                        "No devices found in the ARP table."
                );

            } else {

                System.out.println(
                        "Devices observed: " + devices.size()
                );

                for (Device device : devices) {

                    System.out.println(
                            "Device ID  : " + device.id()
                    );

                    System.out.println(
                            "IP Address : " + device.ipAddress()
                    );

                    System.out.println(
                            "MAC Address: " + device.macAddress()
                    );

                    System.out.println(
                            "Hostname   : " +
                            (device.hostname() == null
                                    ? "Unknown"
                                    : device.hostname())
                    );

                    System.out.println(
                            "Observed At: " + device.lastSeen()
                    );

                    System.out.println(
                            "------------------------------------------------"
                    );
                }
            }

        } catch (Exception e) {

            System.err.println(
                    "Device discovery failed: " + e.getMessage()
            );
        }

    }
}

