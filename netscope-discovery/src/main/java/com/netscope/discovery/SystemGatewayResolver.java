
package com.netscope.discovery;

import com.netscope.core.discovery.GatewayResolver;
import com.netscope.core.model.GatewayInfo;

import java.io.IOException;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

public class SystemGatewayResolver implements GatewayResolver {

    @Override
    public Optional<GatewayInfo> detectDefaultGateway()
            throws IOException {

        String os = System.getProperty("os.name").toLowerCase();

        if (os.contains("mac")) {
            return detectMacGateway();
        }

        if (os.contains("linux")) {
            return detectLinuxGateway();
        }

        throw new IOException(
                "Gateway detection is not supported on: " + os
        );
    }

    private Optional<GatewayInfo> detectMacGateway()
            throws IOException {

        String output = executeCommand(
                "route", "-n", "get", "default"
        );

        String gateway = null;
        String interfaceName = null;

        for (String line : output.split("\\R")) {

            String trimmed = line.trim();

            if (trimmed.startsWith("gateway:")) {
                gateway = trimmed.substring(8).trim();
            }

            if (trimmed.startsWith("interface:")) {
                interfaceName = trimmed.substring(10).trim();
            }
        }

        if (gateway == null || interfaceName == null) {
            return Optional.empty();
        }

        return Optional.of(
                new GatewayInfo(gateway, interfaceName)
        );
    }

    private Optional<GatewayInfo> detectLinuxGateway()
            throws IOException {

        String output = executeCommand(
                "ip", "-4", "route", "show", "default"
        );

        String gateway = null;
        String interfaceName = null;

        String[] parts = output.trim().split("\\s+");

        for (int i = 0; i < parts.length - 1; i++) {

            if (parts[i].equals("via")) {
                gateway = parts[i + 1];
            }

            if (parts[i].equals("dev")) {
                interfaceName = parts[i + 1];
            }
        }

        if (gateway == null || interfaceName == null) {
            return Optional.empty();
        }

        return Optional.of(
                new GatewayInfo(gateway, interfaceName)
        );
    }

    private String executeCommand(String... command)
            throws IOException {

        Process process = new ProcessBuilder(command)
                .redirectErrorStream(true)
                .start();

        try {
            boolean completed = process.waitFor(
                    3, TimeUnit.SECONDS
            );

            if (!completed) {
                process.destroyForcibly();
                throw new IOException("Command timed out");
            }

            String output = new String(
                    process.getInputStream().readAllBytes()
            );

            if (process.exitValue() != 0) {
                throw new IOException(
                        "Command failed: " + output
                );
            }

            return output;

        } catch (InterruptedException e) {

            process.destroyForcibly();
            Thread.currentThread().interrupt();

            throw new IOException(
                    "Gateway detection interrupted", e
            );
        }
    }
}
