# Network monitoring and Sentinel

This document covers local discovery, the device monitoring state machine, and the deterministic Sentinel diagnostic engine. Network health probes and quality classification are covered separately in [Internet and network health](INTERNET_HEALTH.md); persistence and scheduling are summarized in [Architecture](ARCHITECTURE.md).

## Discovery

Startup discovery is best-effort: a failed step is logged and the runtime continues with the information it could collect.

| Step | Behavior |
| --- | --- |
| Interfaces | Enumerates Java `NetworkInterface` entries and addresses, including name, display name, MAC when available (`Unavailable` otherwise), IP address, up/down state, and loopback flag. Served from the startup snapshot by the API. |
| Default gateway | Uses `route -n get default` on macOS and `ip -4 route show default` on Linux with a 3-second command timeout. Unsupported platforms or failures leave the gateway absent. |
| ARP cache | Runs `arp -a` on macOS/Linux (5-second timeout), parses IPv4 entries with valid unicast MAC addresses, excludes addresses assigned to the local host and invalid/broadcast/multicast/zero MACs, and records `ARP_CACHE` observations. Missing hostnames are stored as absent. |
| Local subnet | Uses the default gateway's interface and the first non-loopback, up IPv4 interface address with prefix `/1`–`/30`. |
| Active scan | If a subnet is available, scans its IPv4 host range on that interface using Java reachability with a 1-second timeout per host and up to 32 worker threads. The local address is skipped; subnets with more than 1024 candidate hosts are rejected. Responsive hosts are recorded as `ACTIVE_PROBE` observations. |

The SQLite device registry merges observations into persistent device records with a generated UUID, preserving first-seen time, updating last-observed time, accumulating IP addresses, and keeping discovery sources. A MAC match is preferred when present; otherwise an IP address can match an existing device. Observations are also retained.

## Device monitoring

`NetworkMonitoringService` runs monitoring cycles on the `netscope-monitoring` single-thread scheduler, which starts immediately and then uses a fixed delay (default 30 seconds). Each cycle probes every registered device on that thread and publishes SSE `device.status.changed` events for actual status transitions.

`InetDeviceProbe`:

- Requires a recorded, non-blank interface name other than `Unknown`, an up interface, and at least one numeric stored IP address.
- Tries each stored numeric IP on that interface with Java `InetAddress.isReachable(interface, 64, 1000)`. One reachable address is enough for device success; exceptions on one address do not prevent trying the others.
- Returns false for missing/unusable interfaces or when no address responds.

The reachability result depends on the platform's Java implementation, local permissions, routing, and host policy; it is not a guaranteed ICMP-only probe.

### Status state machine

| Condition | Status | Failure count |
| --- | --- | --- |
| No evaluation yet for a registered device in this runtime | `UNKNOWN` | 0 |
| Successful probe | `ONLINE` | 0 |
| Failed probe while count is below the consecutive-failure threshold | `SUSPECTED_OFFLINE` | Incremented |
| Failed probe reaching the threshold | `OFFLINE` | Incremented; stays `OFFLINE` while failures continue |
| Any success after failures | `ONLINE` | Reset to 0 |

The default consecutive-failure threshold is 3, so the default sequence is `ONLINE → SUSPECTED_OFFLINE` after one failure, `SUSPECTED_OFFLINE → OFFLINE` after the third consecutive failure, and `ONLINE` immediately on a successful probe. `UNKNOWN` and `SUSPECTED_OFFLINE` do not trigger Sentinel's device-offline rules.

Device status and failure counts are in memory only. After a runtime restart or reset, devices begin at `UNKNOWN` and are re-evaluated by monitoring. There is no device monitoring history endpoint.

### Configuration

Java system properties apply to monitoring:

| Property | Default | Constraint |
| --- | --- | --- |
| `netscope.monitoring.interval-seconds` | `30` | Positive duration; invalid cycles are isolated and later cycles continue. |
| `netscope.monitoring.consecutive-failure-threshold` | `3` | At least `1`. |

## Sentinel diagnostic engine

Sentinel is deterministic and rule-based. It analyzes supplied `NetworkHealthSnapshot` and/or `NetworkHealthAssessment` values plus current device-monitoring states. It does not run probes, inspect the operating system, access SQLite, or alter health classification.

Each `DiagnosticFinding` has a stable rule/category ID, category, severity (`CRITICAL`, `WARNING`, `INFO`), confidence (`HIGH`, `MEDIUM`, `LOW`), title, explanation, timestamped supporting evidence, and recommended next action. Reports sort findings by severity, confidence, category relevance, then supporting evidence count (descending), with finding ID as the final tie-breaker. All findings remain in the report.

With no actionable evidence, Sentinel returns an informational `SNTL-INSUFFICIENT-EVIDENCE` finding. With meaningful healthy evidence and no diagnosed issue, it returns an empty finding list. Severity expresses symptom priority; confidence expresses how directly the supplied evidence supports the stated diagnosis, not proof of hardware or provider root cause.

### Evidence freshness

`SentinelConfiguration` sets `maximumEvidenceAge` (default five minutes; `netscope.sentinel.max-evidence-age-seconds=300`).

- Evidence exactly at the age boundary is current. Older evidence is stale.
- Future-dated evidence relative to analysis time is treated as not current.
- Health rules use snapshot/assessment times; quality rules also check each underlying measurement time; device rules require a fresh last-evaluated time.
- Stale or untimestamped evidence is retained in an informational `SNTL-EVIDENCE-FRESHNESS` finding and excluded from current-failure diagnoses. Device states with missing timestamps are specifically called out as unverifiable.
- Historical snapshots remain in history but, once older than the configured age, cannot drive a current outage diagnosis.

### Rules

| Finding ID | Category | Trigger and cautions |
| --- | --- | --- |
| `SNTL-GATEWAY-UNAVAILABLE` | `LOCAL_GATEWAY` | Fresh snapshot with gateway `UNAVAILABLE`, no contradictory gateway evidence. `CRITICAL`, `HIGH`. Describes local path/connectivity trouble; does not establish router hardware failure. Multiple offline devices may be included as supporting evidence. |
| `SNTL-POSSIBLE-UPSTREAM-ISSUE` | `INTERNET_CONNECTIVITY` | Fresh snapshot with gateway `HEALTHY` and internet `UNAVAILABLE`, no contradictory internet evidence. `WARNING`, `MEDIUM`. Cautious wording: external TCP checks failed while the gateway was reachable; this is not proof that general internet access or a provider is down. |
| `SNTL-DNS-RESOLUTION-UNAVAILABLE` | `DNS` | Fresh DNS `UNAVAILABLE` with a fresh DNS measurement, no conflicting DNS evidence. `WARNING`, `HIGH`. If internet status is `HEALTHY`, explains that the problem appears isolated to DNS. |
| `SNTL-NETWORK-QUALITY-DEGRADED` | `NETWORK_QUALITY` | Fresh snapshot quality is `ELEVATED` or `POOR` with at least one matching fresh latency (`sampleCount >= 2`) or packet-loss (`totalProbes >= 2`) measurement. One piece of evidence is `MEDIUM`; multiple are `HIGH`; missing or stale measurements are not fabricated. |
| `SNTL-DEVICE-OFFLINE-<deviceId>` | `DEVICE_CONNECTIVITY` | Fresh device evaluation with `OFFLINE` status, unless the gateway is fresh-unavailable with multiple offline devices (then the gateway correlation takes precedence). `WARNING`, `HIGH`. Describes repeated probe failure, not proof the device is powered off. |
| `SNTL-MULTIPLE-DEVICES-OFFLINE` | `LAN_CONNECTIVITY` | At least two fresh `OFFLINE` devices and no fresh gateway-unavailable condition. `WARNING`, `MEDIUM`. Suggests a possible shared LAN/access issue without naming a definite switch, access point, or cabling fault. |
| `SNTL-CONFLICTING-GATEWAY-EVIDENCE`, `SNTL-CONFLICTING-INTERNET-EVIDENCE`, `SNTL-CONFLICTING-DNS-EVIDENCE` | Component category | Fresh status is `UNAVAILABLE` while the same component measurement has successful samples or successful DNS queries. `WARNING`, `LOW`. The conflict is preserved and the corresponding component outage diagnosis is suppressed. |
| `SNTL-EVIDENCE-FRESHNESS` | `UNKNOWN` | One or more supplied observations are stale, future-dated, or untimestamped. `INFO`, `HIGH`. Excluded from current-failure diagnoses; preserves original observation timestamps where available. |
| `SNTL-OVERALL-NETWORK-<STATUS>` | `UNKNOWN` | Fallback when Sentinel is called with only a `DEGRADED`/`UNAVAILABLE` combined assessment and no granular snapshot. `WARNING`/`CRITICAL`, `MEDIUM`. The runtime normally supplies the granular snapshot. |
| `SNTL-INSUFFICIENT-EVIDENCE` | `UNKNOWN` | No meaningful non-unknown health or device evidence. `INFO`, `LOW`. |

Correlation behavior:

- A fresh gateway-unavailable finding with multiple fresh offline devices becomes the primary finding and includes those device IDs/IPs; separate device and LAN findings are suppressed for that symptom set.
- A healthy gateway with unavailable external checks and unavailable DNS can produce both a cautious upstream finding and a separate DNS finding; DNS is not asserted to be the cause of the external failure.
- Quality degradation is emitted once with only matching fresh latency/loss evidence.
- Direct status/measurement contradictions are reported as low-confidence conflict findings instead of asserting an outage.

### Execution and persistence

Sentinel has no scheduler or diagnostic interval. `SentinelCycleCoordinator` runs it on the existing `netscope-monitoring` thread:

1. After the first completed device-monitoring cycle.
2. After any later completed cycle in which at least one device status actually changed (for example `ONLINE → SUSPECTED_OFFLINE` or `SUSPECTED_OFFLINE → OFFLINE`), at most once per cycle.
3. Never merely because a health cycle completed. Each Sentinel run reads the latest successfully persisted health snapshot via a thread-safe supplier; before the first recurring persisted assessment succeeds, the startup snapshot is used.

Each run is persisted to diagnostic history first. Only after successful persistence does NetScope publish the SSE `sentinel.report.published` event with the persisted report ID and finding count. Analysis or persistence failures are logged, publish no report event, and do not stop device monitoring; persistence failures leave no new history record. The startup diagnostic observer is called only with the first completed Sentinel result.

Sentinel can also be called directly in Java code with synthetic or collected inputs:

```java
var sentinel = new SentinelDiagnosticEngine();
var report = sentinel.analyze(healthSnapshot, networkMonitoringService.getMonitoringSnapshot());
```

### Configuration

| Property | Default | Meaning |
| --- | --- | --- |
| `netscope.sentinel.enabled` | `true` | `true` or `false` (case-insensitive). `false` skips Sentinel analysis and diagnostic history reads/writes. |
| `netscope.sentinel.max-evidence-age-seconds` | `300` | Positive maximum evidence age for current diagnoses. |

The inherited limitation is that Sentinel explains supplied evidence; it does not prove an upstream provider, router hardware, or shared LAN component is at fault. Upstream interpretation also inherits the TCP probe and platform-dependent reachability boundaries described in [Internet and network health](INTERNET_HEALTH.md#measurement-limitations).
