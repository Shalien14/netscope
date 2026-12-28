
package com.netscope.discovery;

import com.netscope.core.model.NetworkInterfaceInfo;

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
    }
}

