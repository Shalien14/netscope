package com.netscope.collector;

import com.netscope.traffic.TrafficCollectionBatch;
import com.netscope.traffic.TrafficSource;
import com.netscope.traffic.TrafficSourceBatch;
import com.netscope.traffic.TrafficSourceHealth;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Owns the traffic collector lifecycle: builds platform adapters, runs bounded collection
 * cycles, delivers batches to the sink, and shuts down gracefully. Adapter failures are
 * converted into source health states so one broken source never blocks the others.
 */
public final class TrafficCollectorRuntime implements AutoCloseable {
    private static final Logger LOGGER = Logger.getLogger(TrafficCollectorRuntime.class.getName());

    private final CollectorConfiguration configuration;
    private final List<TrafficSourceAdapter> adapters;
    private final TrafficBatchSink sink;
    private final Clock clock;
    private final TrafficCollectionScheduler scheduler;
    private final AtomicBoolean started = new AtomicBoolean();
    private final AtomicBoolean closed = new AtomicBoolean();

    public TrafficCollectorRuntime(CollectorConfiguration configuration,
                                   List<TrafficSourceAdapter> adapters,
                                   TrafficBatchSink sink) {
        this(configuration, adapters, sink, Clock.systemUTC());
    }

    public TrafficCollectorRuntime(CollectorConfiguration configuration,
                                   List<TrafficSourceAdapter> adapters,
                                   TrafficBatchSink sink,
                                   Clock clock) {
        this.configuration = Objects.requireNonNull(configuration, "configuration");
        this.adapters = List.copyOf(Objects.requireNonNull(adapters, "adapters"));
        this.sink = Objects.requireNonNull(sink, "sink");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.scheduler = new TrafficCollectionScheduler(this::runCycleSafely, configuration.interval());
    }

    public CollectorConfiguration configuration() {
        return configuration;
    }

    public List<TrafficSourceAdapter> adapters() {
        return adapters;
    }

    public boolean started() {
        return started.get();
    }

    public void start() {
        if (closed.get()) throw new IllegalStateException("traffic collector is closed");
        if (started.compareAndSet(false, true)) {
            scheduler.start();
        }
    }

    /** Runs exactly one collection cycle now and returns the delivered batch. */
    public TrafficCollectionBatch collectOnce() {
        return collectOnce(clock.instant());
    }

    public TrafficCollectionBatch collectOnce(Instant now) {
        Objects.requireNonNull(now, "now");
        List<TrafficSourceBatch> results = new ArrayList<>(adapters.size());
        for (TrafficSourceAdapter adapter : adapters) {
            results.add(collectSafely(adapter, now));
        }
        TrafficCollectionBatch batch = new TrafficCollectionBatch(results, now);
        sink.accept(batch);
        return batch;
    }

    private void runCycleSafely() {
        try {
            collectOnce();
        } catch (RuntimeException exception) {
            LOGGER.log(Level.SEVERE, "Traffic collection cycle failed; future cycles will continue", exception);
        }
    }

    private TrafficSourceBatch collectSafely(TrafficSourceAdapter adapter, Instant now) {
        TrafficSource source = adapter.source();
        try {
            TrafficSourceBatch batch = adapter.collect(now);
            if (batch == null) {
                return failure(source, now, "Adapter returned no batch");
            }
            return batch;
        } catch (RuntimeException exception) {
            LOGGER.log(Level.WARNING, "Traffic source " + source.sourceId() + " failed", exception);
            return failure(source, now, "Collection failed: " + exception.getMessage());
        }
    }

    private static TrafficSourceBatch failure(TrafficSource source, Instant now, String detail) {
        return new TrafficSourceBatch(source,
                TrafficSourceHealth.unavailable(source.sourceId(), now, null, detail),
                List.of(), now);
    }

    /**
     * Builds the platform-appropriate adapters. Interface counters are host-scoped and never
     * indicate per-device accounting; nftables counters are added only when explicitly configured.
     */
    public static List<TrafficSourceAdapter> platformAdapters(CollectorConfiguration configuration) {
        Objects.requireNonNull(configuration, "configuration");
        return platformAdapters(configuration, new SystemCommandExecutor(), System.getProperty("os.name", ""));
    }

    public static List<TrafficSourceAdapter> platformAdapters(
            CollectorConfiguration configuration, CommandExecutor executor, String osName) {
        List<TrafficSourceAdapter> adapters = new ArrayList<>();
        String os = osName == null ? "" : osName.toLowerCase(java.util.Locale.ROOT);
        if (os.contains("linux")) {
            adapters.add(new LinuxProcInterfaceCounterSource(
                    configuration.interfaceScope(), configuration.interfaceNames()));
        } else if (os.contains("mac") || os.contains("darwin")) {
            adapters.add(new MacOsNetstatInterfaceCounterSource(
                    com.netscope.traffic.TrafficSourceScope.HOST_TRAFFIC, configuration.interfaceNames(),
                    executor, configuration.commandTimeout()));
        }
        if (!configuration.nftablesBindings().isEmpty()) {
            adapters.add(new LinuxNftablesCounterSource(configuration, executor));
        }
        return List.copyOf(adapters);
    }

    public void close() {
        if (!closed.compareAndSet(false, true)) return;
        scheduler.close();
    }

    public void closeQuietly() {
        try {
            close();
        } catch (RuntimeException exception) {
            LOGGER.log(Level.WARNING, "Traffic collector shutdown failed", exception);
        }
    }
}
