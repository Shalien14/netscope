
package com.netscope.discovery;

import com.netscope.core.discovery.ActiveHostScanner;
import com.netscope.core.model.HostProbeResult;
import com.netscope.core.model.LocalSubnet;

import java.io.IOException;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

public class InetReachabilityScanner implements ActiveHostScanner {

    private static final int THREAD_COUNT = 32;
    private static final int TIMEOUT_MS = 1000;
    private static final int MAX_HOSTS = 1024;

    @Override
    public List<HostProbeResult> scan(LocalSubnet subnet)
            throws IOException {

        NetworkInterface networkInterface =
                NetworkInterface.getByName(subnet.interfaceName());

        if (networkInterface == null || !networkInterface.isUp()) {
            throw new IOException(
                    "Network interface unavailable: "
                            + subnet.interfaceName()
            );
        }

        long network = ipv4ToLong(subnet.networkAddress());
        long broadcast = ipv4ToLong(subnet.broadcastAddress());
        long localIp = ipv4ToLong(subnet.localIpAddress());

        long hostCount = broadcast - network - 1;

        if (hostCount < 1) {
            return List.of();
        }

        if (hostCount > MAX_HOSTS) {
            throw new IOException(
                    "Subnet contains " + hostCount
                            + " candidate hosts. Maximum supported: "
                            + MAX_HOSTS
            );
        }

        ExecutorService executor =
                Executors.newFixedThreadPool(THREAD_COUNT);

        List<Future<Optional<HostProbeResult>>> futures =
                new ArrayList<>();

        try {

            for (long ip = network + 1; ip < broadcast; ip++) {

                if (ip == localIp) {
                    continue;
                }

                String targetIp = longToIpv4(ip);

                Callable<Optional<HostProbeResult>> task = () -> {

                    try {

                        InetAddress target =
                                InetAddress.getByName(targetIp);

                        boolean reachable = target.isReachable(
                                networkInterface,
                                64,
                                TIMEOUT_MS
                        );

                        if (!reachable) {
                            return Optional.empty();
                        }

                        return Optional.of(new HostProbeResult(
                                targetIp,
                                subnet.interfaceName(),
                                "ICMP_OR_JAVA_REACHABILITY",
                                Instant.now()
                        ));

                    } catch (IOException e) {
                        return Optional.empty();
                    }
                };

                futures.add(executor.submit(task));
            }

            List<HostProbeResult> results = new ArrayList<>();

            for (Future<Optional<HostProbeResult>> future : futures) {

                try {

                    future.get().ifPresent(results::add);

                } catch (InterruptedException e) {

                    Thread.currentThread().interrupt();

                    throw new IOException(
                            "Subnet scan interrupted", e
                    );

                } catch (ExecutionException e) {

                    throw new IOException(
                            "Host probe failed", e
                    );
                }
            }

            return results;

        } finally {

            executor.shutdownNow();
        }
    }

    private long ipv4ToLong(String address) {

        String[] parts = address.split("\\.");

        long result = 0;

        for (String part : parts) {
            result = (result << 8)
                    | Integer.parseInt(part);
        }

        return result;
    }

    private String longToIpv4(long value) {

        return ((value >> 24) & 255) + "."
                + ((value >> 16) & 255) + "."
                + ((value >> 8) & 255) + "."
                + (value & 255);
    }
}
