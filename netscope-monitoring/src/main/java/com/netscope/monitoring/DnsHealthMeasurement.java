package com.netscope.monitoring;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

public record DnsHealthMeasurement(
        HealthStatus status,
        int totalQueries,
        int successfulQueries,
        int failedQueries,
        List<String> failedHostnames,
        Optional<LatencyMeasurement> resolutionLatency,
        Instant measuredAt
) {

    public DnsHealthMeasurement {
        Objects.requireNonNull(status, "status");
        if (totalQueries < 0 || successfulQueries < 0 || failedQueries < 0
                || (long) successfulQueries + failedQueries != totalQueries) {
            throw new IllegalArgumentException("DNS query counts must be nonnegative and sum to totalQueries");
        }
        Objects.requireNonNull(failedHostnames, "failedHostnames");
        failedHostnames = List.copyOf(failedHostnames);
        Objects.requireNonNull(resolutionLatency, "resolutionLatency");
        Objects.requireNonNull(measuredAt, "measuredAt");
        if (totalQueries == 0 && status != HealthStatus.UNKNOWN) {
            throw new IllegalArgumentException("DNS status must be UNKNOWN when no queries ran");
        }
        if (resolutionLatency.isPresent()
                && resolutionLatency.orElseThrow().sampleCount() != successfulQueries) {
            throw new IllegalArgumentException("DNS latency samples must match successfulQueries");
        }
    }

    public static DnsHealthMeasurement unknown(Instant measuredAt) {
        return new DnsHealthMeasurement(HealthStatus.UNKNOWN, 0, 0, 0,
                List.of(), Optional.empty(), measuredAt);
    }
}
