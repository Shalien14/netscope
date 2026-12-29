package com.netscope.traffic;

import java.util.List;

/** Current rate summary for one source scope. */
public record TrafficScopeRate(
        TrafficSourceScope scope,
        TrafficValueKind valueKind,
        Double uploadBytesPerSecond,
        Double downloadBytesPerSecond,
        boolean stale,
        String detail,
        List<String> sourceIds
) {
    public TrafficScopeRate {
        sourceIds = List.copyOf(sourceIds);
    }
}
