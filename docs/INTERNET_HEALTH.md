# Internet and network health

NetScope continuously assesses local gateway reachability, external connectivity, DNS resolution, and network quality. Assessments run on a dedicated scheduler and are persisted as snapshots with their combined assessment and supporting measurements. The API and dashboard expose the latest snapshot and bounded history; see [REST API and deployment](API.md#read-endpoints) and [frontend/README.md](../frontend/README.md#network-health).

## Scheduling and persistence

- An initial health check runs synchronously during runtime startup and attempts to persist a snapshot. `NetworkHealthRuntime` starts recurring checks only after runtime wiring succeeds.
- Recurring checks run on the single-thread `netscope-health` scheduler with `scheduleWithFixedDelay`, waiting one full interval (default 10 seconds, `netscope.health.interval-seconds`) after startup before the first recurring cycle. Cycles never overlap.
- Gateway, external, and DNS probes are run independently within a cycle; an exception in one probe does not discard the others' measurements.
- Each cycle creates a complete snapshot and attempts to append a new SQLite history record in a transaction. A failed persistence attempt does not replace the latest successfully persisted snapshot used by Sentinel/future cycles; scheduling continues. The API `/health` response falls back to the startup report only when no history snapshot exists.
- Health checks do not trigger Sentinel runs. Sentinel reads the latest persisted snapshot on its own device-monitoring triggers; see [Network monitoring and Sentinel](NETWORK_MONITORING.md#execution-and-persistence).
- On shutdown, health scheduling stops before the DNS probe closes. If an assessment is still blocked after the scheduler's 5-second wait, DNS probe closure is deferred until that assessment finishes, so the probe is never closed while in use.

HTTP history limits are `1`–`100` (default `20`, newest first) and have no date-range filter. The storage repository also offers bounded interval queries in Java, but they are not exposed as API query parameters.

## Combined assessment

`NetworkHealthAssessor` combines component status and quality into `HEALTHY`, `DEGRADED`, `UNAVAILABLE`, or `UNKNOWN`. It records a summary, conditions, and contributing evidence, and does not calculate a numeric score.

| Overall status | When it applies |
| --- | --- |
| `UNAVAILABLE` | Gateway status is `UNAVAILABLE`, or gateway is `HEALTHY` while external connectivity is `UNAVAILABLE`. The summary distinguishes local gateway failure from reachable-gateway external failure. |
| `UNKNOWN` | An internet failure exists without enough independent evidence (for example gateway `UNKNOWN` with internet `UNAVAILABLE`), or required core evidence is incomplete: any of gateway/internet/DNS status or network quality is `UNKNOWN` after the earlier branches. |
| `DEGRADED` | Gateway or internet is `DEGRADED`, or (when both gateway and internet are `HEALTHY`) DNS is `DEGRADED`/`UNAVAILABLE` or quality is `ELEVATED`/`POOR`. |
| `HEALTHY` | Core statuses are healthy and no impairment conditions apply. |

DNS failure alone therefore does not make the whole network `UNAVAILABLE`: with a healthy gateway and internet path it produces `DEGRADED`. All available component evidence remains in the stored report even when another component fails.

## Gateway probe

The gateway probe resolves the current default gateway and its interface through the same gateway resolver used at startup, checks that the interface exists and is up, and parses the gateway as a numeric address.

- It takes `latencySamples` reachability measurements on that interface (TTL 64, configurable timeout). Latency statistics use only successful samples.
- All configured samples successful → `HEALTHY`; some successful → `DEGRADED`; every sample returned an unreachable result → `UNAVAILABLE`; missing gateway/interface/valid address, exceptions, or insufficient completed samples → `UNKNOWN`.
- A separate run of `packetLossProbeCount` reachability checks produces the optional gateway packet-loss diagnostic. Returned reachable/unreachable results enter the counts; exceptions are excluded.

## External connectivity probe (TCP port 443)

The primary external check opens TCP connections to each configured numeric IP target on port `443`. It does not use DNS resolution for these targets and does not use `InetAddress.isReachable()` for the primary status.

- Each target is attempted `latencySamples` times, bounded by the configured internet timeout. Every socket is closed after success or failure.
- All configured targets valid with every TCP sample succeeding → `HEALTHY`.
- Any successful TCP connection with partial target/sample failures → `DEGRADED`.
- Every valid target fails across all samples (and all configured targets were valid) → `UNAVAILABLE`.
- No valid targets, or failures that leave insufficient valid-target evidence → `UNKNOWN`.

**Latency semantics:** external latency is TCP connect latency — the time to establish the TCP connection. It is not ICMP round-trip time and does not include TLS negotiation, certificate validation, or HTTP exchange. A successful TCP connect therefore proves only that the TCP connection could be established; it does not prove TLS or application-level availability. A target that accepts TCP/443 but blocks ICMP can still be healthy, while a firewall blocking outbound TCP/443 produces failure even if ICMP succeeds.

### Separate reachability packet-loss diagnostic

The external probe also performs optional Java `InetAddress.isReachable()` checks using the configured packet-loss probe count and timeout. This diagnostic never determines the primary external status: failed reachability checks cannot turn successful TCP connectivity into an outage or change `HEALTHY`/`DEGRADED`/`UNAVAILABLE`.

- For each target, only calls returning reachable/unreachable enter counts; exceptions are excluded.
- A target with no reachable responses across its diagnostic probes has all its failed checks excluded, because blocked/filtered reachability cannot establish meaningful loss. If at least one target responds, only targets with reachability evidence contribute; the diagnostic's probe total can be lower than configured.
- If no target produces a reachable response, the internet packet-loss diagnostic is omitted/unavailable rather than reported as 100% loss.
- Because Java reachability is platform-dependent, this diagnostic represents failed Java reachability checks, not guaranteed wire-level ICMP packet loss.

Gateway packet-loss diagnostics use the same Java reachability API and have the same platform caveat; they are not guaranteed to be pure ICMP measurements either.

## DNS probe

DNS checks resolve each configured hostname `queriesPerHostname` times using a bounded resolver pool (two workers, queue capacity 8) and wait at most the configured DNS timeout per query. A query that cannot be queued is excluded from the total; an interrupted run returns `UNKNOWN`. Successful queries contribute resolution latency; failed or empty answers increment failures and record the hostname.

| DNS status | Condition |
| --- | --- |
| `HEALTHY` | Every expected query succeeded and none failed. |
| `DEGRADED` | There are both successful and failed queries. |
| `UNAVAILABLE` | All expected queries ran, all configured hostnames had failures, and no hostname resolved successfully. |
| `UNKNOWN` | No queries ran, the run was interrupted, or the completed/failed query counts are insufficient for the above classifications. |

Resolver caching and operating-system DNS configuration can affect timings and answers. DNS failures are reported independently and do not change gateway or external connectivity status.

## Network quality classification

`NetworkQualityAnalyzer` classifies each available latency and packet-loss measurement independently and combines them without producing a numeric score. A metric is ignored unless it has enough evidence: at least two successful latency samples or two completed packet-loss probes. A single-probe 100% loss result therefore cannot classify quality.

Default thresholds:

| Metric | GOOD | ELEVATED | POOR |
| --- | --- | --- | --- |
| Average latency | below 50 ms | 50–150 ms inclusive | above 150 ms |
| Packet loss | below 1% | 1–5% inclusive | above 5% |

With usable metrics, any `POOR` result yields `POOR`; otherwise any `ELEVATED` result yields `ELEVATED`; otherwise `GOOD`. With no usable metric, quality is `UNKNOWN`. Quality findings list each contributing metric's classification. These defaults are configurable starting thresholds, not universal networking standards.

`NetworkQualityAnalyzer` is used by Sentinel as an input; its findings do not by themselves run probes or change component statuses.

## Configuration

All settings are Java system properties read at runtime startup. Invalid values fail configuration construction/startup instead of being silently corrected.

| Property | Default | Valid range / meaning |
| --- | --- | --- |
| `netscope.health.gateway.timeout-ms` | `1000` | 1–10000 ms per gateway sample/probe. |
| `netscope.health.internet.timeout-ms` | `1000` | 1–10000 ms per TCP connect attempt. |
| `netscope.health.latency-samples` | `3` | 1–5 samples per gateway sample set and per external target. |
| `netscope.health.internet.targets` | `1.1.1.1,8.8.8.8` | 2–8 distinct non-blank comma-separated entries. The probe accepts only numeric IPv4/IPv6 addresses; invalid entries are skipped and can leave insufficient evidence/`UNKNOWN`. |
| `netscope.health.dns.timeout-ms` | `1500` | 1–10000 ms wait per DNS query. |
| `netscope.health.dns.hostnames` | `example.com,iana.org` | 2–8 distinct non-blank comma-separated hostnames. |
| `netscope.health.dns.queries-per-hostname` | `2` | 1–5 queries per hostname. |
| `netscope.health.packet-loss.probes` | `5` | 1–10 probes per gateway/internet target. |
| `netscope.health.packet-loss.timeout-ms` | `1000` | 1–10000 ms per reachability probe. |
| `netscope.health.interval-seconds` | `10` | 1–86400 seconds between recurring assessments. |
| `netscope.health.quality.latency-good-max-ms` | `50` | Positive, strictly below the elevated maximum. |
| `netscope.health.quality.latency-elevated-max-ms` | `150` | Strictly above the good maximum. |
| `netscope.health.quality.packet-loss-good-max-percent` | `1` | 0 or greater, strictly below the degraded maximum. |
| `netscope.health.quality.packet-loss-degraded-max-percent` | `5` | Strictly above the good maximum, at most 100. |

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
    -Dnetscope.health.interval-seconds=10 \
    -pl netscope-discovery exec:java
```

## Measurement limitations

Internet connectivity and latency reflect TCP connection establishment to the configured numeric targets on port 443. They do not complete TLS or HTTP, do not use DNS for target resolution, and do not prove application-level service health. External TCP status and TCP connect latency come from these connection attempts; packet-loss diagnostics come from separate, platform-dependent Java reachability calls and are excluded from primary status.

Gateway and device checks also use Java reachability and inherit its platform dependence. DNS timings can include resolver/OS caching. Health checks run continuously, but stale snapshots can still occur if checks or persistence fail or the service is paused; the dashboard displays snapshot age and staleness. The combined assessment is an explainable heuristic classification, not a guarantee of application availability.
