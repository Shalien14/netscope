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
                    + "\\s+at\\s+([^\\s]+)",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern MAC_ADDRESS = Pattern.compile(
            "^(?:[0-9a-fA-F]{2}:){5}[0-9a-fA-F]{2}$"
    );

    @Override
    public List<Device> discoverDevices() throws IOException {

        String os = System.getProperty("os.name").toLowerCase();

        if (!os.contains("mac") && !os.contains("linux")) {
            throw new IOException(
                    "ARP discovery is not supported on: " + os
            );
        }

        String output = executeArpCommand();

        Map<String, Device> discovered = new LinkedHashMap<>();

        Instant observedAt = Instant.now();

        for (String line : output.split("\\R")) {

            Matcher matcher = ARP_ENTRY.matcher(line);

            if (!matcher.find()) {
                continue;
            }

            String rawHostname = matcher.group(1).trim();
            String ipAddress = matcher.group(2);
            String macAddress = matcher.group(3);

            // Ignore incomplete ARP entries.
            if (!MAC_ADDRESS.matcher(macAddress).matches()) {
                continue;
            }

            String hostname = rawHostname.isBlank()
                    || rawHostname.equals("?")
                    ? null
                    : rawHostname;

            String normalizedMac =
                    macAddress.toLowerCase(Locale.ROOT);

            String deviceId = "mac:" + normalizedMac;

            Device device = new Device(
                    deviceId,
                    ipAddress,
                    normalizedMac,
                    hostname,
                    observedAt
            );

            discovered.put(deviceId, device);
        }

        return new ArrayList<>(discovered.values());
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
                throw new IOException("ARP command timed out");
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

