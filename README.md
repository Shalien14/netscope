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

Feature 08 performs a one-shot health check during application startup. `NetworkHealthService` runs gateway, external reachability, and DNS probes independently, then prints the measurements and a common snapshot timestamp. Health status is in memory only; no health history is written to SQLite.

### Gateway health

The gateway probe reuses `SystemGatewayResolver` to find the current default gateway and its interface. It checks reachability on that interface and measures successful response times. If the gateway or interface cannot be identified, the result is `UNKNOWN`. If all samples respond, status is `HEALTHY`; if only some respond, it is `DEGRADED`; if every sample completes without a response, it is `UNAVAILABLE`. Exceptions that prevent meaningful sampling produce `UNKNOWN`.

### Internet connectivity

The internet probe checks multiple configured numeric IP targets. All configured targets must respond to all samples for `HEALTHY`. Any successful response with partial failures is `DEGRADED`. If every configured target completes its samples without a successful response, status is `UNAVAILABLE`. Invalid targets or exceptions that leave insufficient evidence produce `UNKNOWN`.

Internet latency combines successful samples across configured targets. Gateway and internet measurements include minimum, average, and maximum response time and the successful sample count. Failed probes are not included as zero-millisecond latency samples. Missing measurements are displayed as unavailable.

### DNS health

DNS checks resolve multiple configured hostnames, count each successful or failed query, and measure resolution time for successful queries. Each query runs in a bounded resolver pool and is waited on only until its configured timeout. The pool has two workers and a finite queue; timed-out native resolver calls may ignore interruption, so a query that cannot be queued is excluded from the counts and may leave the result `UNKNOWN` or `DEGRADED`. Resolver caching and operating-system DNS configuration can affect timings and answers. DNS failures are reported independently and do not change gateway or internet reachability status.

DNS status is `HEALTHY` when every configured query succeeds, `DEGRADED` when there are both successful and failed queries, `UNAVAILABLE` when all configured queries fail across all configured hostnames, and `UNKNOWN` when insufficient queries could run.

### Packet loss and latency analysis

Gateway and internet probes perform additional reachability checks for packet-loss measurements. The percentage is calculated as `failed probes / completed probes × 100`. Only calls that return a reachable or unreachable result enter the counts; exceptions are excluded and logged, so partial measurements can have fewer probes than configured. The probe count and timeout are bounded by configuration.

Packet-loss and latency data use Java's platform-dependent reachability API and are not guaranteed to represent pure ICMP packet loss. A successful Java reachability result also does not guarantee application-level connectivity.

`NetworkQualityAnalyzer` classifies each available latency and loss measurement, without producing a numeric score. It requires at least two successful latency samples or two completed packet-loss probes. With sufficient data, any poor metric yields `POOR`; otherwise any elevated/degraded metric yields `ELEVATED`; if all available metrics are good, it yields `GOOD`. If no metric has enough samples, it yields `UNKNOWN`.

Initial configurable heuristics are:

- Average latency below 50 ms: good; 50–150 ms: elevated; above 150 ms: poor.
- Packet loss below 1%: good; 1–5%: degraded; above 5%: poor.

These are starting thresholds, not universal networking standards. A one-probe 100% loss result is not used to classify network quality.

### Configuration

Use Java system properties to adjust settings without editing source:

| Property | Default | Valid range |
| --- | --- | --- |
| `netscope.health.gateway.timeout-ms` | `1000` | 1–10000 ms |
| `netscope.health.internet.timeout-ms` | `1000` | 1–10000 ms |
| `netscope.health.latency-samples` | `3` | 1–5 |
| `netscope.health.internet.targets` | `1.1.1.1,8.8.8.8` | 2–8 distinct numeric IP addresses |
| `netscope.health.dns.timeout-ms` | `1500` | 1–10000 ms |
| `netscope.health.dns.hostnames` | `example.com,iana.org` | 2–8 distinct names |
| `netscope.health.dns.queries-per-hostname` | `2` | 1–5 |
| `netscope.health.packet-loss.probes` | `5` | 1–10 per target |
| `netscope.health.packet-loss.timeout-ms` | `1000` | 1–10000 ms |
| `netscope.health.quality.latency-good-max-ms` | `50` | positive, below elevated maximum |
| `netscope.health.quality.latency-elevated-max-ms` | `150` | above good maximum |
| `netscope.health.quality.packet-loss-good-max-percent` | `1` | 0 or greater, below degraded maximum |
| `netscope.health.quality.packet-loss-degraded-max-percent` | `5` | above good maximum, at most 100 |

Example:

```sh
mvn -Dnetscope.health.gateway.timeout-ms=750 \
    -Dnetscope.health.internet.timeout-ms=1200 \
    -Dnetscope.health.latency-samples=2 \
    -Dnetscope.health.internet.targets=1.1.1.1,8.8.8.8 \
    -Dnetscope.health.dns.timeout-ms=1500 \
    -Dnetscope.health.dns.hostnames=example.com,iana.org \
    -Dnetscope.health.dns.queries-per-hostname=2 \
    -Dnetscope.health.packet-loss.probes=5 \
    -pl netscope-discovery exec:java
```

The health check runs once during startup; it does not add another scheduler or alter the existing 30-second device-monitoring interval.

### Measurement limitations

Java `InetAddress.isReachable()` is platform-dependent and is not guaranteed to use ICMP exclusively. Packet loss therefore describes failed Java reachability checks, not guaranteed wire-level ICMP loss. A failed check can reflect host policy, local permissions, routing, or timeout behavior as well as an actual outage. Internet target checks measure reachability to configured IP addresses; DNS is measured separately and neither check proves application-level service health. DNS timings may include operating-system resolver caching. Health checks run once at startup; there is no separate health scheduler. Persisted health history and an overall numeric score are not implemented.
