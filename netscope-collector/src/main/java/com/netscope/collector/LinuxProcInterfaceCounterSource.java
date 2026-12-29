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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Reads cumulative interface byte counters from Linux {@code /proc/net/dev}. The reader is
 * injectable so tests can use fixture files without root or a Linux host.
 */
public final class LinuxProcInterfaceCounterSource implements TrafficSourceAdapter {
    public static final String SOURCE_ID = "linux-proc-net-dev";
    public static final Path DEFAULT_PROC_PATH = Path.of("/proc/net/dev");

    /** Reads the raw procfs text. */
    @FunctionalInterface
    public interface ProcReader {
        String read() throws IOException;
    }

    private final TrafficSource source;
    private final Set<String> interfaceFilter;
    private final ProcReader reader;

    public LinuxProcInterfaceCounterSource(TrafficSourceScope scope, Set<String> interfaceFilter) {
        this(scope, interfaceFilter, () -> Files.readString(DEFAULT_PROC_PATH, StandardCharsets.UTF_8));
    }

    public LinuxProcInterfaceCounterSource(TrafficSourceScope scope, Set<String> interfaceFilter, ProcReader reader) {
        if (scope == TrafficSourceScope.DEVICE_ACCOUNTING) {
            throw new IllegalArgumentException("interface counters cannot provide device accounting");
        }
        Objects.requireNonNull(reader, "reader");
        this.interfaceFilter = Set.copyOf(interfaceFilter == null ? Set.of() : interfaceFilter);
        this.reader = reader;
        this.source = new TrafficSource(SOURCE_ID, TrafficSourceType.LINUX_INTERFACE, scope,
                "Linux interface counters (/proc/net/dev)", "linux",
                "Cumulative per-interface receive/transmit byte counters from Linux procfs. "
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
        String content;
        try {
            content = reader.read();
        } catch (IOException | RuntimeException exception) {
            return new TrafficSourceBatch(source,
                    TrafficSourceHealth.unavailable(SOURCE_ID, attemptedAt, null,
                            "Unable to read " + DEFAULT_PROC_PATH + ": " + exception.getMessage()),
                    List.of(), attemptedAt);
        }
        List<TrafficCounterSnapshot> snapshots = parse(content, source.scope(), interfaceFilter, attemptedAt);
        if (snapshots.isEmpty()) {
            String detail = interfaceFilter.isEmpty()
                    ? "No interface counters were found in /proc/net/dev"
                    : "None of the configured interfaces are present in /proc/net/dev";
            return new TrafficSourceBatch(source,
                    TrafficSourceHealth.unavailable(SOURCE_ID, attemptedAt, null, detail),
                    List.of(), attemptedAt);
        }
        return new TrafficSourceBatch(source,
                TrafficSourceHealth.active(SOURCE_ID, attemptedAt, null, null), snapshots, attemptedAt);
    }

    /** Parses procfs content. Loopback is skipped unless explicitly named in the filter. */
    public static List<TrafficCounterSnapshot> parse(
            String content, TrafficSourceScope scope, Set<String> filter, Instant observedAt) {
        Objects.requireNonNull(content, "content");
        List<TrafficCounterSnapshot> snapshots = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (String line : content.split("\\R")) {
            int colon = line.indexOf(':');
            if (colon < 0) continue;
            String name = line.substring(0, colon).trim();
            if (name.isEmpty() || name.contains("|") || name.startsWith("Inter-") || name.startsWith("face")) {
                continue;
            }
            boolean explicitlyRequested = filter.contains(name);
            if (!filter.isEmpty() && !explicitlyRequested) continue;
            if (filter.isEmpty() && isLoopback(name)) continue;
            String[] fields = line.substring(colon + 1).trim().split("\\s+");
            if (fields.length < 9) continue;
            Long rxBytes = parseCounter(fields[0]);
            Long txBytes = parseCounter(fields[8]);
            if (rxBytes == null || txBytes == null) continue;
            if (!seen.add(name)) continue;
            snapshots.add(snapshot(scope, name, observedAt, rxBytes, txBytes));
        }
        return List.copyOf(snapshots);
    }

    static TrafficCounterSnapshot snapshot(TrafficSourceScope scope, String name, Instant observedAt,
                                           Long rxBytes, Long txBytes) {
        return new TrafficCounterSnapshot(SOURCE_ID, name, observedAt,
                monotonicNow(), rxBytes, txBytes, TrafficCounterDirection.BOTH, CounterWidth.BITS_64,
                null, null, null, "interface:" + name);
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

    /** Monotonic nanoseconds from {@link System#nanoTime()} rebased to be positive. */
    public static long monotonicNow() {
        return System.nanoTime() & Long.MAX_VALUE;
    }
}
