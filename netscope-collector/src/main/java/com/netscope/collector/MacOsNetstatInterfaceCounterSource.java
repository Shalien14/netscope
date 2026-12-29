package com.netscope.collector;

import com.netscope.traffic.CounterWidth;
import com.netscope.traffic.TrafficCounterDirection;
import com.netscope.traffic.TrafficCounterSnapshot;
import com.netscope.traffic.TrafficSource;
import com.netscope.traffic.TrafficSourceBatch;
import com.netscope.traffic.TrafficSourceCapabilities;
import com.netscope.traffic.TrafficSourceHealth;
import com.netscope.traffic.TrafficSourceScope;
import com.netscope.traffic.TrafficSourceType;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Reads cumulative interface byte counters from macOS {@code netstat -ibn}. The command is
 * fixed, read-only, executed without a shell, and injectable for fixture-based tests.
 */
public final class MacOsNetstatInterfaceCounterSource implements TrafficSourceAdapter {
    public static final String SOURCE_ID = "macos-netstat";
    private static final List<String> COMMAND = List.of("netstat", "-ibn");

    private final TrafficSource source;
    private final Set<String> interfaceFilter;
    private final CommandExecutor executor;
    private final Duration timeout;

    public MacOsNetstatInterfaceCounterSource(TrafficSourceScope scope, Set<String> interfaceFilter,
                                              CommandExecutor executor, Duration timeout) {
        if (scope == TrafficSourceScope.DEVICE_ACCOUNTING) {
            throw new IllegalArgumentException("interface counters cannot provide device accounting");
        }
        this.interfaceFilter = Set.copyOf(interfaceFilter == null ? Set.of() : interfaceFilter);
        this.executor = Objects.requireNonNull(executor, "executor");
        this.timeout = Objects.requireNonNull(timeout, "timeout");
        this.source = new TrafficSource(SOURCE_ID, TrafficSourceType.MACOS_INTERFACE, scope,
                "macOS interface counters (netstat -ibn)", "macos",
                "Cumulative per-interface receive/transmit byte counters from macOS netstat. "
                        + "Describes only the collector host's interfaces; it cannot identify remote devices.",
                new TrafficSourceCapabilities(false, true, true, true, false));
    }

    @Override
    public TrafficSource source() {
        return source;
    }

    @Override
    public TrafficSourceBatch collect(Instant attemptedAt) {
        Objects.requireNonNull(attemptedAt, "attemptedAt");
        CommandResult result;
        try {
            result = executor.execute(COMMAND, timeout);
        } catch (IOException exception) {
            return new TrafficSourceBatch(source,
                    TrafficSourceHealth.unavailable(SOURCE_ID, attemptedAt, null,
                            "Unable to run netstat: " + exception.getMessage()),
                    List.of(), attemptedAt);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return new TrafficSourceBatch(source,
                    TrafficSourceHealth.unavailable(SOURCE_ID, attemptedAt, null,
                            "netstat collection was interrupted"),
                    List.of(), attemptedAt);
        }
        if (!result.succeeded()) {
            String stderr = result.stderr() == null ? "" : result.stderr().trim();
            return new TrafficSourceBatch(source,
                    TrafficSourceHealth.unavailable(SOURCE_ID, attemptedAt, null,
                            "netstat exited with code " + result.exitCode()
                                    + (stderr.isEmpty() ? "" : ": " + stderr)),
                    List.of(), attemptedAt);
        }
        List<TrafficCounterSnapshot> snapshots = parse(result.stdout(), source.scope(), interfaceFilter, attemptedAt);
        if (snapshots.isEmpty()) {
            String detail = interfaceFilter.isEmpty()
                    ? "No interface counters were reported by netstat"
                    : "None of the configured interfaces were reported by netstat";
            return new TrafficSourceBatch(source,
                    TrafficSourceHealth.unavailable(SOURCE_ID, attemptedAt, null, detail),
                    List.of(), attemptedAt);
        }
        return new TrafficSourceBatch(source,
                TrafficSourceHealth.active(SOURCE_ID, attemptedAt, null, null), snapshots, attemptedAt);
    }

    /**
     * Parses {@code netstat -ibn} output. macOS prints multiple address-family rows per
     * interface with identical counters; the first numeric row per interface is used.
     */
    public static List<TrafficCounterSnapshot> parse(
            String output, TrafficSourceScope scope, Set<String> filter, Instant observedAt) {
        Objects.requireNonNull(output, "output");
        Map<String, TrafficCounterSnapshot> byName = new LinkedHashMap<>();
        for (String line : output.split("\\R")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty()) continue;
            String[] fields = trimmed.split("\\s+");
            if (fields.length < 10) continue;
            String name = fields[0];
            if ("Name".equalsIgnoreCase(name)) continue;
            if (!filter.isEmpty() && !filter.contains(name)) continue;
            if (filter.isEmpty() && isLoopback(name)) continue;
            if (byName.containsKey(name)) continue;
            Long rxBytes = parseCounter(fields[6]);
            Long txBytes = parseCounter(fields[9]);
            if (rxBytes == null || txBytes == null) continue;
            byName.put(name, new TrafficCounterSnapshot(SOURCE_ID, name, observedAt,
                    LinuxProcInterfaceCounterSource.monotonicNow(), rxBytes, txBytes,
                    TrafficCounterDirection.BOTH, CounterWidth.BITS_64, null, null, null,
                    "interface:" + name));
        }
        return List.copyOf(new ArrayList<>(byName.values()));
    }

    private static Long parseCounter(String value) {
        try {
            long parsed = Long.parseLong(value);
            return parsed < 0 ? null : parsed;
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    private static boolean isLoopback(String name) {
        return "lo".equals(name) || "lo0".equals(name);
    }
}
