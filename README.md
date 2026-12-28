# NetScope

NetScope is a Java 21 Maven multi-module network intelligence application. It discovers local interfaces and devices, stores device observations in SQLite, and monitors known devices continuously.

## Build and run

Build all modules and tests from the repository root:

```sh
mvn clean install
```

Start NetScope from the repository root:

```sh
mvn -pl netscope-discovery exec:java
```

Startup performs the existing interface, gateway, ARP, and active subnet discovery. It then prints one Network Health snapshot and continues device monitoring at its configured interval. Press Ctrl+C to stop the application gracefully.

## Network Health Intelligence

Feature 08 Batch 1 adds a one-shot health check during application startup. `NetworkHealthService` runs the local gateway and internet probes independently and prints both statuses, available latency measurements, and a common snapshot timestamp. Health status is in memory only; no health history is written to SQLite.

### Gateway health

The gateway probe reuses `SystemGatewayResolver` to find the current default gateway and its interface. It checks reachability on that interface and measures successful response times. If the gateway or interface cannot be identified, the result is `UNKNOWN`. If all samples respond, status is `HEALTHY`; if only some respond, it is `DEGRADED`; if every sample completes without a response, it is `UNAVAILABLE`. Exceptions that prevent meaningful sampling produce `UNKNOWN`.

### Internet connectivity

The internet probe checks multiple configured numeric IP targets. All configured targets must respond to all samples for `HEALTHY`. Any successful response with partial failures is `DEGRADED`. If every configured target completes its samples without a successful response, status is `UNAVAILABLE`. Invalid targets or exceptions that leave insufficient evidence produce `UNKNOWN`.

Internet latency combines successful samples across configured targets. Gateway and internet measurements include minimum, average, and maximum response time and the successful sample count. Missing measurements are displayed as unavailable; they are never represented by zero latency.

### Configuration

Use Java system properties to adjust settings without editing source:

| Property | Default | Valid range |
| --- | --- | --- |
| `netscope.health.gateway.timeout-ms` | `1000` | 1–10000 ms |
| `netscope.health.internet.timeout-ms` | `1000` | 1–10000 ms |
| `netscope.health.latency-samples` | `3` | 1–5 |
| `netscope.health.internet.targets` | `1.1.1.1,8.8.8.8` | 2–8 distinct numeric IP addresses |

Example:

```sh
mvn -Dnetscope.health.gateway.timeout-ms=750 \
    -Dnetscope.health.internet.timeout-ms=1200 \
    -Dnetscope.health.latency-samples=2 \
    -Dnetscope.health.internet.targets=1.1.1.1,8.8.8.8 \
    -pl netscope-discovery exec:java
```

The health check runs once during startup; it does not add another scheduler or alter the existing 30-second device-monitoring interval.

### Measurement limitations

Java `InetAddress.isReachable()` is platform-dependent and is not guaranteed to use ICMP exclusively. A failed check can reflect host policy, local permissions, routing, or timeout behavior as well as an actual outage. Internet target checks measure reachability to those IP addresses; they do not test DNS resolution or application-level service health. Defaults can be changed to targets appropriate for the local network. DNS monitoring, advanced packet-loss analysis, combined health scoring, and persisted health history are not implemented in this batch.
