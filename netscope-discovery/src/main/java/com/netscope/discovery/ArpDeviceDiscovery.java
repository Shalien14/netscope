
package com.netscope.discovery;

import com.netscope.core.discovery.DeviceDiscovery;
import com.netscope.core.model.Device;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class ArpDeviceDiscovery implements DeviceDiscovery {

    private static final Pattern ARP_ENTRY = Pattern.compile(
            "^\\s*(.*?)\\s*\\((\\d{1,3}(?:\\.\\d{1,3}){3})\\)"
                    + "\\s+at\\s+([^\\s]+)"
                    + "(?:\\s+on\\s+(\\S+))?",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern MAC_PATTERN = Pattern.compile(
            "^(?:[0-9a-fA-F]{2}:){5}[0-9a-fA-F]{2}$"
    );

    @Override
    public List<Device> discoverDevices() throws IOException {

        String os = System.getProperty("os.name")
                .toLowerCase(Locale.ROOT);

        if (!os.contains("mac") && !os.contains("linux")) {
            throw new IOException(
                    "ARP discovery is not supported on: " + os
            );
        }

        String output = executeArpCommand();

        Map<String, Device> discoveredDevices =
                new LinkedHashMap<>();

        Instant observedAt = Instant.now();

        for (String line : output.split("\\R")) {

            Matcher matcher = ARP_ENTRY.matcher(line);

            if (!matcher.find()) {
                continue;
            }

            String rawHostname = matcher.group(1).trim();
            String ipAddress = matcher.group(2);
            String rawMacAddress = matcher.group(3);
            String interfaceName = matcher.group(4);

            // Validate IPv4 address.
            if (!isValidIpv4(ipAddress)) {
                continue;
            }

            // Validate and normalize MAC address.
            if (!isValidMac(rawMacAddress)) {
                continue;
            }

            String macAddress =
                    rawMacAddress.toLowerCase(Locale.ROOT);

            // Ignore broadcast, multicast and zero MAC addresses.
            if (!isUnicastMac(macAddress)) {
                continue;
            }

            String hostname =
                    rawHostname.isBlank()
                            || rawHostname.equals("?")
                            ? null
                            : rawHostname;

            if (interfaceName == null) {
                interfaceName = "Unknown";
            }

            // This identifies an ARP observation, not a guaranteed
            // permanent identity for the physical device.
            String deviceId =
                    "arp:" + ipAddress + ":" + macAddress;

            Device device = new Device(
                    deviceId,
                    ipAddress,
                    macAddress,
                    hostname,
                    interfaceName,
                    "ARP_CACHE",
                    observedAt
            );

            // Prevent duplicate IP/MAC observations.
            discoveredDevices.put(deviceId, device);
        }

        return new ArrayList<>(discoveredDevices.values());
    }

    private boolean isValidIpv4(String ipAddress) {

        String[] octets = ipAddress.split("\\.");

        if (octets.length != 4) {
            return false;
        }

        for (String octet : octets) {

            try {

                int value = Integer.parseInt(octet);

                if (value < 0 || value > 255) {
                    return false;
                }

            } catch (NumberFormatException e) {
                return false;
            }
        }

        return true;
    }

    private boolean isValidMac(String macAddress) {

        return macAddress != null
                && MAC_PATTERN.matcher(macAddress).matches();
    }

    private boolean isUnicastMac(String macAddress) {

        if (macAddress.equals("ff:ff:ff:ff:ff:ff")) {
            return false;
        }

        if (macAddress.equals("00:00:00:00:00:00")) {
            return false;
        }

        String[] octets = macAddress.split(":");

        int firstOctet = Integer.parseInt(octets[0], 16);

        // The least significant bit indicates multicast.
        boolean multicast = (firstOctet & 1) != 0;

        return !multicast;
    }

    private String executeArpCommand() throws IOException {

        Process process = new ProcessBuilder("arp", "-a")
                .redirectErrorStream(true)
                .start();

        try {

            boolean completed = process.waitFor(
                    5, TimeUnit.SECONDS
            );

            if (!completed) {

                process.destroyForcibly();

                throw new IOException(
                        "ARP command timed out"
                );
            }

            String output = new String(
                    process.getInputStream().readAllBytes()
            );

            if (process.exitValue() != 0) {

                throw new IOException(
                        "ARP command failed: " + output
                );
            }

            return output;

        } catch (InterruptedException e) {

            process.destroyForcibly();

            Thread.currentThread().interrupt();

            throw new IOException(
                    "ARP discovery interrupted", e
            );
        }
    }
}
