package com.netscope.collector;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.netscope.traffic.CounterWidth;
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
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Reads operator-configured named nftables counters through {@code nft -j list counters}.
 *
 * <p>This adapter is strictly read-only: it never installs, changes, or flushes firewall rules
 * and never invokes a privileged helper. It only reads counters explicitly listed in the
 * collector configuration. Missing binary, insufficient privileges, and non-Linux platforms are
 * reported as source health instead of being hidden.</p>
 */
public final class LinuxNftablesCounterSource implements TrafficSourceAdapter {
    public static final String SOURCE_ID = "linux-nftables";
    public static final String PRIVILEGE_DETAIL =
            "Reading nftables counters requires elevated privileges (typically root or CAP_NET_ADMIN). "
                    + "Grant them to the collector process deliberately; NetScope never elevates privileges "
                    + "or modifies firewall rules.";

    private final TrafficSource source;
    private final List<NftablesCounterBinding> bindings;
    private final String nftCommand;
    private final CommandExecutor executor;
    private final Duration timeout;
    private final boolean linuxPlatform;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public LinuxNftablesCounterSource(CollectorConfiguration configuration, CommandExecutor executor) {
        this(configuration.nftablesBindings(), configuration.nftCommand(), configuration.commandTimeout(),
                executor, isLinux());
    }

    public LinuxNftablesCounterSource(List<NftablesCounterBinding> bindings, String nftCommand,
                                      Duration timeout, CommandExecutor executor, boolean linuxPlatform) {
        this.bindings = List.copyOf(Objects.requireNonNull(bindings, "bindings"));
        if (nftCommand == null || nftCommand.isBlank()) {
            throw new IllegalArgumentException("nftCommand must not be blank");
        }
        this.nftCommand = nftCommand.trim();
        this.executor = Objects.requireNonNull(executor, "executor");
        this.timeout = Objects.requireNonNull(timeout, "timeout");
        this.linuxPlatform = linuxPlatform;
        this.source = new TrafficSource(SOURCE_ID, TrafficSourceType.LINUX_NFTABLES,
                TrafficSourceScope.DEVICE_ACCOUNTING,
                "Linux nftables named counters", "linux",
                "Reads only operator-configured named nftables counters via `nft -j list counters`. "
                        + "NetScope does not install or modify firewall rules; per-device attribution uses "
                        + "the configured counter bindings and time-bounded address bindings.",
                new TrafficSourceCapabilities(!this.bindings.isEmpty(), true, true, true, true));
    }

    @Override
    public TrafficSource source() {
        return source;
    }

    @Override
    public TrafficSourceBatch collect(Instant attemptedAt) {
        Objects.requireNonNull(attemptedAt, "attemptedAt");
        if (!linuxPlatform) {
            return new TrafficSourceBatch(source,
                    TrafficSourceHealth.unsupported(SOURCE_ID, attemptedAt,
                            "nftables counters require Linux; this platform is not supported"),
                    List.of(), attemptedAt);
        }
        if (bindings.isEmpty()) {
            return new TrafficSourceBatch(source,
                    TrafficSourceHealth.unsupported(SOURCE_ID, attemptedAt,
                            "No named nftables counters are configured"),
                    List.of(), attemptedAt);
        }
        CommandResult result;
        try {
            result = executor.execute(List.of(nftCommand, "-j", "list", "counters"), timeout);
        } catch (IOException exception) {
            String message = exception.getMessage() == null ? "" : exception.getMessage();
            String lower = message.toLowerCase(Locale.ROOT);
            if (lower.contains("no such file") || lower.contains("cannot run program")
                    || lower.contains("error=2")) {
                return new TrafficSourceBatch(source,
                        TrafficSourceHealth.unsupported(SOURCE_ID, attemptedAt,
                                "nft binary not found (" + nftCommand + "); nftables counter collection is unavailable"),
                        List.of(), attemptedAt);
            }
            return new TrafficSourceBatch(source,
                    TrafficSourceHealth.unavailable(SOURCE_ID, attemptedAt, null,
                            "Unable to run nft: " + message),
                    List.of(), attemptedAt);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return new TrafficSourceBatch(source,
                    TrafficSourceHealth.unavailable(SOURCE_ID, attemptedAt, null,
                            "nft collection was interrupted"),
                    List.of(), attemptedAt);
        }
        if (!result.succeeded()) {
            String stderr = result.stderr() == null ? "" : result.stderr().trim();
            String lower = stderr.toLowerCase(Locale.ROOT);
            if (lower.contains("operation not permitted") || lower.contains("permission denied")) {
                return new TrafficSourceBatch(source,
                        TrafficSourceHealth.unavailable(SOURCE_ID, attemptedAt, null,
                                "Insufficient privileges to read nftables counters. " + PRIVILEGE_DETAIL),
                        List.of(), attemptedAt);
            }
            if (lower.contains("no such file") || lower.contains("not found")) {
                return new TrafficSourceBatch(source,
                        TrafficSourceHealth.unsupported(SOURCE_ID, attemptedAt,
                                "nft binary or rule set is unavailable: " + stderr),
                        List.of(), attemptedAt);
            }
            return new TrafficSourceBatch(source,
                    TrafficSourceHealth.unavailable(SOURCE_ID, attemptedAt, null,
                            "nft exited with code " + result.exitCode()
                                    + (stderr.isEmpty() ? "" : ": " + stderr)),
                    List.of(), attemptedAt);
        }
        return parseResult(result.stdout(), attemptedAt);
    }

    /** Parses `nft -j list counters` output, emitting snapshots only for configured counter names. */
    public TrafficSourceBatch parseResult(String json, Instant attemptedAt) {
        Map<String, List<JsonNode>> countersByName = new LinkedHashMap<>();
        try {
            JsonNode root = objectMapper.readTree(json);
            JsonNode items = root == null ? null : root.get("nftables");
            if (items == null || !items.isArray()) {
                throw new IOException("missing nftables array");
            }
            for (JsonNode item : items) {
                JsonNode counter = item.get("counter");
                if (counter == null || !counter.isObject()) continue;
                String name = counter.path("name").asText(null);
                if (name == null || name.isBlank()) continue;
                countersByName.computeIfAbsent(name, ignored -> new ArrayList<>()).add(counter);
            }
        } catch (IOException | RuntimeException exception) {
            return new TrafficSourceBatch(source,
                    TrafficSourceHealth.unavailable(SOURCE_ID, attemptedAt, null,
                            "Unable to parse nft JSON output: " + exception.getMessage()),
                    List.of(), attemptedAt);
        }

        List<TrafficCounterSnapshot> snapshots = new ArrayList<>();
        List<String> missing = new ArrayList<>();
        List<String> ambiguous = new ArrayList<>();
        for (NftablesCounterBinding binding : bindings) {
            List<JsonNode> matches = countersByName.get(binding.counterName());
            if (matches == null || matches.isEmpty()) {
                missing.add(binding.counterName());
                continue;
            }
            if (matches.size() > 1) {
                ambiguous.add(binding.counterName());
                continue;
            }
            JsonNode counter = matches.getFirst();
            if (!counter.has("bytes") || !counter.get("bytes").isIntegralNumber() || !counter.get("bytes").canConvertToLong()) {
                missing.add(binding.counterName());
                continue;
            }
            long bytes = counter.get("bytes").asLong();
            if (bytes < 0) {
                missing.add(binding.counterName());
                continue;
            }
            Long rxBytes = binding.direction() == com.netscope.traffic.TrafficCounterDirection.DOWNLOAD
                    ? bytes : null;
            Long txBytes = binding.direction() == com.netscope.traffic.TrafficCounterDirection.UPLOAD
                    ? bytes : null;
            String table = counter.path("table").asText("");
            String family = counter.path("family").asText("");
            String rawIdentity = "nftables:" + (family.isEmpty() ? "" : family + ":")
                    + (table.isEmpty() ? "" : table + ":") + binding.counterName();
            snapshots.add(new TrafficCounterSnapshot(SOURCE_ID, binding.counterName(), attemptedAt,
                    LinuxProcInterfaceCounterSource.monotonicNow(), rxBytes, txBytes,
                    binding.direction(), CounterWidth.BITS_64, binding.ipAddress(), binding.macAddress(),
                    binding.deviceId(), rawIdentity));
        }

        if (snapshots.isEmpty()) {
            String detail = "None of the configured nftables counters were found";
            if (!ambiguous.isEmpty()) detail += "; ambiguous counter names: " + String.join(", ", ambiguous);
            if (!missing.isEmpty()) detail += "; missing counter names: " + String.join(", ", missing);
            if (!ambiguous.isEmpty() || !missing.isEmpty()) {
                return new TrafficSourceBatch(source,
                        TrafficSourceHealth.unavailable(SOURCE_ID, attemptedAt, null, detail),
                        List.of(), attemptedAt);
            }
            return new TrafficSourceBatch(source,
                    TrafficSourceHealth.unavailable(SOURCE_ID, attemptedAt, null, detail),
                    List.of(), attemptedAt);
        }
        String detail = null;
        if (!missing.isEmpty() || !ambiguous.isEmpty()) {
            StringBuilder builder = new StringBuilder("Some configured nftables counters were skipped");
            if (!missing.isEmpty()) builder.append("; missing: ").append(String.join(", ", missing));
            if (!ambiguous.isEmpty()) builder.append("; ambiguous: ").append(String.join(", ", ambiguous));
            detail = builder.toString();
        }
        return new TrafficSourceBatch(source,
                TrafficSourceHealth.active(SOURCE_ID, attemptedAt, null, detail), snapshots, attemptedAt);
    }

    private static boolean isLinux() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("linux");
    }
}
