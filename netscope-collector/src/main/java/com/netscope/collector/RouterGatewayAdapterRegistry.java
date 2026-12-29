package com.netscope.collector;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.ServiceLoader;

/** Immutable registry for independently supplied router adapters. */
public final class RouterGatewayAdapterRegistry {
    private final List<RouterGatewayAdapter> adapters;

    public RouterGatewayAdapterRegistry(List<? extends RouterGatewayAdapter> adapters) {
        Objects.requireNonNull(adapters, "adapters");
        var sorted = new ArrayList<RouterGatewayAdapter>(adapters);
        sorted.sort(Comparator.comparing(adapter -> adapter.metadata().adapterId()));
        for (int i = 1; i < sorted.size(); i++) {
            if (sorted.get(i - 1).metadata().adapterId().equals(sorted.get(i).metadata().adapterId())) {
                throw new IllegalArgumentException("Duplicate router gateway adapter: " + sorted.get(i).metadata().adapterId());
            }
        }
        this.adapters = List.copyOf(sorted);
    }

    public static RouterGatewayAdapterRegistry discover() {
        return new RouterGatewayAdapterRegistry(ServiceLoader.load(RouterGatewayAdapter.class).stream()
                .map(ServiceLoader.Provider::get).toList());
    }

    public List<RouterGatewayAdapter> adapters() {
        return adapters;
    }

    public RouterGatewayAdapter require(String adapterId) {
        return adapters.stream().filter(adapter -> adapter.metadata().adapterId().equals(adapterId))
                .findFirst().orElseThrow(() -> new UnknownRouterGatewayAdapterException(adapterId));
    }
}
