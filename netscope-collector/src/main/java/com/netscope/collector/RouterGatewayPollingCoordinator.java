package com.netscope.collector;

import com.netscope.traffic.TrafficCollectionBatch;
import com.netscope.traffic.TrafficSourceBatch;
import com.netscope.traffic.TrafficSourceHealth;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/** Serializes router polling and turns adapter failures into ordinary source-health results. */
public final class RouterGatewayPollingCoordinator {
    private final List<RouterGatewayAdapter> adapters;
    private final TrafficBatchSink sink;
    private final AtomicBoolean polling = new AtomicBoolean();

    public RouterGatewayPollingCoordinator(RouterGatewayAdapterRegistry registry, TrafficBatchSink sink) {
        this.adapters = List.copyOf(Objects.requireNonNull(registry, "registry").adapters());
        this.sink = Objects.requireNonNull(sink, "sink");
    }

    /** Returns false when a poll is already in progress, preventing duplicate concurrent polling. */
    public boolean pollOnce(Instant now) {
        Objects.requireNonNull(now, "now");
        if (!polling.compareAndSet(false, true)) return false;
        try {
            List<TrafficSourceBatch> batches = new ArrayList<>(adapters.size());
            for (RouterGatewayAdapter adapter : adapters) {
                try {
                    TrafficSourceBatch batch = adapter.collect(now);
                    batches.add(batch == null ? unavailable(adapter, now, "Adapter returned no batch") : batch);
                } catch (RuntimeException exception) {
                    batches.add(unavailable(adapter, now, "Collection failed: " + safeFailureDescription(exception)));
                }
            }
            sink.accept(new TrafficCollectionBatch(batches, now));
            return true;
        } finally {
            polling.set(false);
        }
    }

    private static TrafficSourceBatch unavailable(RouterGatewayAdapter adapter, Instant now, String detail) {
        return new TrafficSourceBatch(adapter.source(),
                TrafficSourceHealth.unavailable(adapter.source().sourceId(), now, null, detail), List.of(), now);
    }

    private static String safeFailureDescription(Throwable exception) {
        for (Throwable current = exception; current != null; current = current.getCause()) {
            if (current instanceof RouterGatewayConnectionException connectionException) {
                return "router gateway failure (" + connectionException.reason().name() + ")";
            }
        }
        String category = exception.getClass().getSimpleName();
        return category == null || category.isBlank() ? "runtime failure" : "adapter failure (" + category + ")";
    }
}
