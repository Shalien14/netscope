package com.netscope.traffic;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/** Current rates across scopes and entities. */
public record TrafficRates(
        Instant generatedAt,
        long staleAfterSeconds,
        List<TrafficScopeRate> scopes,
        List<TrafficRate> entities
) {
    public TrafficRates {
        Objects.requireNonNull(generatedAt, "generatedAt");
        scopes = List.copyOf(Objects.requireNonNull(scopes, "scopes"));
        entities = List.copyOf(Objects.requireNonNull(entities, "entities"));
    }
}
