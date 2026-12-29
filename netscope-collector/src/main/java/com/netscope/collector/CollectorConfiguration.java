package com.netscope.collector;

import com.netscope.traffic.TrafficAccountingConfiguration;
import com.netscope.traffic.TrafficCounterDirection;
import com.netscope.traffic.TrafficSourceScope;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/** System-property configuration for the embedded local traffic collector. */
public record CollectorConfiguration(
        boolean enabled,
        Duration interval,
        Duration rawIntervalRetention,
        Duration staleAfter,
        TrafficSourceScope interfaceScope,
        Set<String> interfaceNames,
        List<NftablesCounterBinding> nftablesBindings,
        String nftCommand,
        Duration commandTimeout
) {
    public static final long DEFAULT_INTERVAL_SECONDS = 10;
    public static final long DEFAULT_RAW_RETENTION_HOURS = 168;
    public static final String ENABLED_PROPERTY = "netscope.traffic.enabled";
    public static final String INTERVAL_PROPERTY = "netscope.traffic.interval-seconds";
    public static final String RAW_RETENTION_PROPERTY = "netscope.traffic.raw-retention-hours";
    public static final String STALE_AFTER_PROPERTY = "netscope.traffic.stale-after-seconds";
    public static final String INTERFACE_SCOPE_PROPERTY = "netscope.traffic.interface-scope";
    public static final String INTERFACES_PROPERTY = "netscope.traffic.interfaces";
    public static final String NFTABLES_COUNTERS_PROPERTY = "netscope.traffic.nftables.counters";
    public static final String NFTABLES_COMMAND_PROPERTY = "netscope.traffic.nftables.command";
    public static final String NFTABLES_TIMEOUT_PROPERTY = "netscope.traffic.nftables.command-timeout-seconds";

    public CollectorConfiguration {
        if (interval == null || interval.toSeconds() < 1 || interval.toSeconds() > 3600) {
            throw new IllegalArgumentException("interval must be between 1 and 3600 seconds");
        }
        if (rawIntervalRetention == null || rawIntervalRetention.toHours() < 1
                || rawIntervalRetention.toHours() > 8760) {
            throw new IllegalArgumentException("rawIntervalRetention must be between 1 and 8760 hours");
        }
        if (staleAfter == null || staleAfter.toSeconds() < 1) {
            throw new IllegalArgumentException("staleAfter must be at least 1 second");
        }
        if (interfaceScope != TrafficSourceScope.HOST_TRAFFIC
                && interfaceScope != TrafficSourceScope.NETWORK_TOTAL) {
            throw new IllegalArgumentException("interfaceScope must be HOST_TRAFFIC or NETWORK_TOTAL");
        }
        interfaceNames = Set.copyOf(interfaceNames == null ? Set.of() : interfaceNames);
        nftablesBindings = List.copyOf(nftablesBindings == null ? List.of() : nftablesBindings);
        if (nftCommand == null || nftCommand.isBlank()) {
            throw new IllegalArgumentException("nftCommand must not be blank");
        }
        nftCommand = nftCommand.trim();
        if (commandTimeout == null || commandTimeout.toMillis() < 100) {
            throw new IllegalArgumentException("commandTimeout must be at least 100 ms");
        }
    }

    public static CollectorConfiguration defaults() {
        Duration interval = Duration.ofSeconds(DEFAULT_INTERVAL_SECONDS);
        return new CollectorConfiguration(true, interval,
                Duration.ofHours(DEFAULT_RAW_RETENTION_HOURS), interval.multipliedBy(3),
                TrafficSourceScope.HOST_TRAFFIC, Set.of(), List.of(), "nft", Duration.ofSeconds(5));
    }

    public TrafficAccountingConfiguration accountingConfiguration() {
        return new TrafficAccountingConfiguration(interval,
                TrafficAccountingConfiguration.DEFAULT_MAX_GAP_FACTOR,
                rawIntervalRetention, staleAfter,
                TrafficAccountingConfiguration.DEFAULT_MAX_PLAUSIBLE_BYTES_PER_SECOND);
    }

    public static CollectorConfiguration fromSystemProperties() {
        boolean enabled = Boolean.parseBoolean(System.getProperty(ENABLED_PROPERTY, "true").trim());
        long intervalSeconds = longProperty(INTERVAL_PROPERTY, DEFAULT_INTERVAL_SECONDS, 1, 3600);
        long retentionHours = longProperty(RAW_RETENTION_PROPERTY, DEFAULT_RAW_RETENTION_HOURS, 1, 8760);
        long staleSeconds = longProperty(STALE_AFTER_PROPERTY, intervalSeconds * 3, 1, 86_400);
        TrafficSourceScope interfaceScope = parseInterfaceScope(System.getProperty(INTERFACE_SCOPE_PROPERTY));
        Set<String> interfaces = parseInterfaceNames(System.getProperty(INTERFACES_PROPERTY));
        List<NftablesCounterBinding> bindings = parseNftablesBindings(
                System.getProperty(NFTABLES_COUNTERS_PROPERTY));
        String nftCommand = System.getProperty(NFTABLES_COMMAND_PROPERTY, "nft").trim();
        long timeoutSeconds = longProperty(NFTABLES_TIMEOUT_PROPERTY, 5, 1, 60);
        return new CollectorConfiguration(enabled, Duration.ofSeconds(intervalSeconds),
                Duration.ofHours(retentionHours), Duration.ofSeconds(staleSeconds),
                interfaceScope, interfaces, bindings, nftCommand, Duration.ofSeconds(timeoutSeconds));
    }

    private static long longProperty(String name, long defaultValue, long min, long max) {
        String raw = System.getProperty(name);
        if (raw == null || raw.isBlank()) return defaultValue;
        long value;
        try {
            value = Long.parseLong(raw.trim());
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException(name + " must be an integer");
        }
        if (value < min || value > max) {
            throw new IllegalArgumentException(name + " must be between " + min + " and " + max);
        }
        return value;
    }

    private static TrafficSourceScope parseInterfaceScope(String raw) {
        if (raw == null || raw.isBlank()) return TrafficSourceScope.HOST_TRAFFIC;
        try {
            TrafficSourceScope scope = TrafficSourceScope.valueOf(raw.trim().toUpperCase(Locale.ROOT));
            if (scope == TrafficSourceScope.DEVICE_ACCOUNTING) {
                throw new IllegalArgumentException("interface scope must be HOST_TRAFFIC or NETWORK_TOTAL");
            }
            return scope;
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("interface scope must be HOST_TRAFFIC or NETWORK_TOTAL");
        }
    }

    private static Set<String> parseInterfaceNames(String raw) {
        if (raw == null || raw.isBlank()) return Set.of();
        Set<String> names = new LinkedHashSet<>();
        for (String part : raw.split(",")) {
            String name = part.trim();
            if (!name.isEmpty()) names.add(name);
        }
        return names;
    }

    /**
     * Parses entries separated by ';'. Each entry is
     * {@code counterName,DIRECTION[,ip][,mac][,deviceId]}.
     */
    public static List<NftablesCounterBinding> parseNftablesBindings(String raw) {
        if (raw == null || raw.isBlank()) return List.of();
        List<NftablesCounterBinding> bindings = new ArrayList<>();
        Set<String> seenNames = new LinkedHashSet<>();
        for (String entry : raw.split(";")) {
            String trimmed = entry.trim();
            if (trimmed.isEmpty()) continue;
            String[] fields = trimmed.split(",", -1);
            if (fields.length < 2 || fields.length > 5) {
                throw new IllegalArgumentException(
                        "nftables counter binding must be counterName,DIRECTION[,ip][,mac][,deviceId]");
            }
            String name = fields[0].trim();
            if (!seenNames.add(name)) {
                throw new IllegalArgumentException("duplicate nftables counter binding: " + name);
            }
            TrafficCounterDirection direction;
            try {
                direction = TrafficCounterDirection.valueOf(fields[1].trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException exception) {
                throw new IllegalArgumentException("nftables counter direction must be UPLOAD or DOWNLOAD");
            }
            String ip = fields.length > 2 ? fields[2].trim() : "";
            String mac = fields.length > 3 ? fields[3].trim() : "";
            String device = fields.length > 4 ? fields[4].trim() : "";
            UUID deviceId = null;
            if (!device.isEmpty()) {
                try {
                    deviceId = UUID.fromString(device);
                } catch (IllegalArgumentException exception) {
                    throw new IllegalArgumentException("nftables counter deviceId must be a UUID");
                }
            }
            bindings.add(new NftablesCounterBinding(name, direction,
                    ip.isEmpty() ? null : ip, mac.isEmpty() ? null : mac, deviceId));
        }
        return List.copyOf(bindings);
    }
}
