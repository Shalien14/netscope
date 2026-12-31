# NetScope

NetScope is a Java 21 Maven multi-module network intelligence application. It discovers local interfaces and devices, stores device observations in SQLite, and monitors known devices continuously.

## Traffic measurement coverage

Traffic sources report their own scope and health. Host interface counters describe the collector host; they do not establish per-device or whole-network usage. The read-only `GET /api/v1/traffic/coverage` endpoint reports capability, configured measurement domains, gaps, and possible overlap. Overlapping domains are reported and are not automatically combined.

Domains can be configured with the `netscope.traffic.domains` system property. Entries are separated by semicolons and use `domainId|networkId|segmentId|sourceId|observationPoint|direction|scope|cidr,cidr[|downstreamBehindNat|identityCorrelatable]`. Direction is `UPLOAD`, `DOWNLOAD`, or `BOTH`; scope is `DEVICE_ACCOUNTING`, `HOST_TRAFFIC`, or `NETWORK_TOTAL`. Use numeric IPv4/IPv6 CIDRs. The optional NAT and identity flags default to `false` and `true`. Expected segments can be listed in `netscope.traffic.expected-segments` as comma-separated identifiers.

For example, `-Dnetscope.traffic.domains=lan|home|private|linux-nftables|gateway-forward|BOTH|DEVICE_ACCOUNTING|192.168.1.0/24` declares a measurement domain; it does not install firewall rules or create counters. A domain is complete only when its source reports healthy per-device counters with reliable identity coverage and both traffic directions. Operators must verify observation point, router/NAT topology, source bindings, and packet coverage before declaring a segment measured.

### Router integration framework

`netscope-collector` provides the vendor-neutral `RouterGatewayAdapter` contract. An adapter supplies immutable metadata, declared capabilities, a read-only connection method, runtime capability detection, and the existing `TrafficSourceAdapter.collect` method. `RouterGatewayAdapterRegistry` supports explicit registration and Java `ServiceLoader` discovery; adapter IDs must be unique. `RouterGatewayPollingCoordinator` serializes polling and converts adapter failures into normal unavailable source health without duplicating accounting, delta, reset, overflow, gap, or attribution logic.

To add a verified integration, implement `RouterGatewayAdapter` in a separate module or package, publish a `META-INF/services/com.netscope.collector.RouterGatewayAdapter` entry, return a correctly scoped `TrafficSource`, and normalize raw observations into `TrafficCounterSnapshot` values. Use `RouterGatewayConnectionConfig` for host, port, protocol, bounded timeouts, and polling interval. Pass credentials only through the short-lived `RouterGatewayCredentials` object and clear them after connection setup. Adapter responses must distinguish connection timeout, authentication failure, unavailable router, malformed response, and unsupported protocol using `RouterGatewayConnectionException`.

No vendor adapter is included until its documented API or protocol can be verified. SNMP interface counters remain interface-level measurements and cannot establish `DEVICE_ACCOUNTING`; a router integration must not claim complete per-device coverage without actual per-device counters and reliable identity attribution. The framework exposes no router write operation and does not enable SNMP, SSH, firewall rules, or privileged access by itself.

## Build and run

Build all modules and tests from the repository root:

```sh
mvn clean install
```

Start NetScope from the repository root:

```sh
mvn -pl netscope-discovery exec:java
```

Startup performs the existing interface, gateway, ARP, and active subnet discovery. It then runs and persists an initial Network Health snapshot, starts continuous health checks on a dedicated scheduler (default every 10 seconds), and continues device monitoring at its configured interval. Press Ctrl+C to stop the application gracefully.

### Database location

Both the console entry point and the REST API use the shared runtime factory to open one SQLite database. The path is resolved in this order:

1. Java system property `netscope.database.path`
2. Environment variable `NETSCOPE_DATABASE_PATH`
3. Default `data/netscope.db` (relative to the process working directory)

Blank values are ignored, falling back to the next source. Parent directories are created when needed. Existing databases and migrations are preserved; pointing at a new path starts a separate database.

For example, set the environment variable before starting either entry point:

```sh
export NETSCOPE_DATABASE_PATH=/var/lib/netscope/netscope.db
mvn -pl netscope-api spring-boot:run
```

Or pass the Java system property to the console application:

```sh
mvn -Dnetscope.database.path=/var/lib/netscope/netscope.db -pl netscope-discovery exec:java
```

When starting the API with Maven, pass the property to the forked application JVM:

```sh
mvn -pl netscope-api spring-boot:run \
    -Dspring-boot.run.jvmArguments='-Dnetscope.database.path=/var/lib/netscope/netscope.db'
```

## Network Health Intelligence

Feature 08 performs an initial health check during application startup and continues checking network health on a dedicated scheduler (default interval: 10 seconds, configurable with `netscope.health.interval-seconds`). `NetworkHealthService` runs gateway, external reachability, and DNS probes independently. `NetworkHealthAssessor` combines those results with the network quality assessment into an explainable overall status. Each complete report is appended to SQLite at `data/netscope.db`; every run creates a new historical record. `NetworkHealthScheduler` uses one single-thread executor with `scheduleWithFixedDelay`, waits one full interval before its first recurring cycle, prevents overlapping assessments, keeps scheduling after assessment or persistence failures, and publishes the latest successful snapshot thread-safely for Sentinel. The runtime keeps one `InetDnsHealthProbe` alive across startup and recurring checks and closes it during runtime shutdown or partial-startup cleanup.

### Combined assessment

The overall status is `HEALTHY`, `DEGRADED`, `UNAVAILABLE`, or `UNKNOWN`. The assessment includes a short summary, detected conditions, contributing measurements, and the assessment timestamp. It does not calculate a numeric score.

- `HEALTHY` requires healthy gateway, internet, and DNS results plus `GOOD` network quality.
- `DEGRADED` reports component degradation or poor network quality when connectivity evidence remains; DNS failure by itself never means the whole network is unavailable.
- `UNAVAILABLE` distinguishes an unavailable local gateway from unavailable external connectivity. External unavailability is only classified when the gateway is healthy. An uncorroborated internet failure remains `UNKNOWN`.
- `UNKNOWN` means important evidence is missing or insufficient. It is never treated as an outage.

An unavailable gateway is reported as a local connectivity failure. Gateway, internet, DNS, and quality evidence remain in the stored report even when another component fails.

### SQLite health history

`SqliteNetworkHealthHistoryRepository` appends snapshots, measurements, assessment text, detected conditions, and contributing evidence. Gateway, external TCP connect, and DNS latency statistics and packet-loss counts retain their precision and individual measurement timestamps. Missing optional measurements remain absent. Normalized child tables hold DNS failure hostnames and assessment details; existing device tables are not changed. Writes use a transaction, so a failed child insert rolls back the parent snapshot too.

History queries are bounded (1–1000 results) and ordered newest first. From Java:

```java
var history = new SqliteNetworkHealthHistoryRepository();
var latest = history.findLatest();
var recent = history.findRecent(20);
var interval = history.findBetween(startInclusive, endExclusive, 100);
```

The application saves one snapshot after its existing initial discovery and health probes, prints the overall assessment and reasons, then starts the dedicated recurring health scheduler and continues its existing device monitoring lifecycle. If initial persistence fails, the in-memory assessment is still retained and later cycles continue attempting persistence. Recurring health scheduling starts only after startup wiring succeeds, and shutdown stops health scheduling before closing the DNS probe while preserving the existing traffic collector, device monitoring, and event hub shutdown order.

Console report fields include actual measured gateway, internet, DNS, packet-loss, and quality values, followed by the assessment conditions and the stored snapshot ID. Unavailable values are printed as `unavailable`; no sample values are synthesized.

### Gateway health

The gateway probe reuses `SystemGatewayResolver` to find the current default gateway and its interface. It checks reachability on that interface and measures successful response times. If the gateway or interface cannot be identified, the result is `UNKNOWN`. If all samples respond, status is `HEALTHY`; if only some respond, it is `DEGRADED`; if every sample completes without a response, it is `UNAVAILABLE`. Exceptions that prevent meaningful sampling produce `UNKNOWN`.

### Internet connectivity

The internet probe opens TCP connections to each configured numeric IP target on port 443 (HTTPS). It does not introduce DNS resolution and does not use `InetAddress.isReachable()` for the primary connectivity decision. All configured targets must establish TCP connections for all samples for `HEALTHY`. Any successful connection with partial failures is `DEGRADED`. If every valid configured target fails across all samples, status is `UNAVAILABLE`. Invalid targets or failures that leave insufficient evidence produce `UNKNOWN`. Connection attempts are bounded by `netscope.health.internet.timeout-ms`, and every socket is closed after the attempt whether it succeeds or fails.

Internet latency is TCP connect latency: the elapsed time to establish the TCP connection for each successful sample across configured targets. It is not ICMP round-trip time and does not include TLS or HTTP exchange time. Gateway and internet measurements include minimum, average, and maximum latency and the successful sample count. Failed connections are not included as zero-millisecond latency samples. Missing measurements are displayed as unavailable.

### DNS health

DNS checks resolve multiple configured hostnames, count each successful or failed query, and measure resolution time for successful queries. Each query runs in a bounded resolver pool and is waited on only until its configured timeout. The pool has two workers and a finite queue; timed-out native resolver calls may ignore interruption, so a query that cannot be queued is excluded from the counts and may leave the result `UNKNOWN` or `DEGRADED`. Resolver caching and operating-system DNS configuration can affect timings and answers. DNS failures are reported independently and do not change gateway or internet reachability status.

DNS status is `HEALTHY` when every configured query succeeds, `DEGRADED` when there are both successful and failed queries, `UNAVAILABLE` when all configured queries fail across all configured hostnames, and `UNKNOWN` when insufficient queries could run.

### Packet loss and latency analysis

Gateway and internet probes still perform separate Java reachability checks for packet-loss diagnostics. For the internet probe this diagnostic never determines the connectivity status: failed reachability checks cannot turn successful TCP connectivity into `UNAVAILABLE`. The percentage is calculated as `failed probes / completed probes × 100`. Only calls that return a reachable or unreachable result enter the counts; exceptions are excluded and logged, so partial measurements can have fewer probes than configured. The probe count and timeout are bounded by configuration.

Because filtered or blocked reachability cannot establish meaningful packet-loss evidence, an internet target with no reachable response across its diagnostic probes has its failed probes excluded from the internet packet-loss measurement. If no target produces a reachable response, the internet packet-loss diagnostic is reported as unavailable rather than 100% loss. When at least one target responds, the diagnostic reflects only probes with reachability evidence, so its total probe count can be lower than configured.

Gateway and internet packet-loss diagnostics use Java's platform-dependent reachability API and are not guaranteed to represent pure ICMP packet loss. Internet TCP connect latency and connectivity results come from separate TCP connection attempts.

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
| `netscope.health.interval-seconds` | `10` | 1–86400 seconds between recurring assessments |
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
    -Dnetscope.health.interval-seconds=10 \
    -pl netscope-discovery exec:java
```

Health checks run continuously on their own dedicated scheduler (default every 10 seconds). They do not share the device-monitoring scheduler or the traffic collector executor, and this does not alter the existing 30-second device-monitoring interval or 2-second traffic-collection interval. Invalid or non-positive interval values are rejected at startup. Each cycle updates the latest health snapshot for Sentinel and attempts to persist a new history record; failures are logged without stopping future cycles.

## Sentinel Diagnostic Engine and History

Sentinel is a deterministic, rule-based diagnostic foundation in `netscope-monitoring`. It accepts an existing `NetworkHealthSnapshot`, an existing `NetworkHealthAssessment`, and/or the current `DeviceMonitoringStatus` values supplied by the caller. It analyzes those values only: Sentinel does not run probes, inspect the operating system, access SQLite, or change Feature 08 health classification.

Each immutable `DiagnosticFinding` includes a stable rule-based ID, category, severity, confidence, title, explanation, supporting evidence with its original timestamp when known, and a recommended next action. A `DiagnosticReport` sorts findings by severity, confidence, category relevance, then supporting evidence count, with an ID tie-breaker. All findings remain in the report. With no actionable evidence, Sentinel returns an informational insufficient-evidence finding; healthy evidence with no diagnosed issue returns an empty finding list.

`NetworkMonitoringService.getMonitoringSnapshot()` returns an immutable list containing each registered device's UUID, optional hostname, IP addresses, monitoring state, last evaluation time, and last status-change time. It waits for an in-flight cycle to finish, so registry identity and evaluator state are not returned partway through a cycle. `getStatus(UUID)` retains its previous behavior.

Sentinel's default maximum evidence age is five minutes and can be changed with `SentinelConfiguration`. Evidence exactly at the age boundary is current; older or future-dated evidence is not current. Health rules use the snapshot or assessment time, quality rules also check each underlying measurement time, and device rules require a fresh last-evaluated time. Missing device timestamps are explicitly marked as unknown. Stale or untimestamped evidence is retained in a freshness finding but excluded from current-failure diagnoses. Original measurement timestamps are preserved in evidence.

Supported rules:

- **Gateway unavailable:** reports a local gateway connectivity symptom as critical with high confidence. It explicitly avoids claiming the router hardware is faulty.
- **Possible upstream issue:** requires a healthy gateway and unavailable external targets. It is a warning with medium confidence because Java reachability failures do not prove that general internet access is down.
- **DNS unavailable:** reports a DNS resolution problem with high confidence. If external IP checks are healthy, the explanation says the symptom appears isolated to DNS.
- **Network quality degraded:** requires `ELEVATED` or `POOR` quality plus matching available latency or packet-loss evidence. Confidence is medium for one supporting measurement and high for more than one. Missing measurements are not fabricated.
- **Device offline:** requires the existing state machine to report `OFFLINE`; `UNKNOWN` and `SUSPECTED_OFFLINE` do not trigger this rule. It reports each affected device with high confidence in the observed monitoring state, without claiming the device is powered off.
- **Multiple devices offline:** requires at least two `OFFLINE` statuses and reports a possible LAN-wide issue as a warning with medium confidence.

Severity expresses the priority of the symptom (critical, warning, informational). Confidence expresses how directly the supplied evidence supports the stated diagnosis; it does not establish hardware or provider root cause. The engine can be called independently with synthetic or collected inputs:

```java
var sentinel = new SentinelDiagnosticEngine();
var report = sentinel.analyze(healthSnapshot, networkMonitoringService.getMonitoringSnapshot());
```

### Sentinel correlation

- If a fresh gateway-unavailable result coincides with multiple fresh offline devices, the gateway finding becomes primary and includes the device IDs and IPs as supporting evidence. Separate device and LAN findings are suppressed for those same symptoms.
- If the gateway is healthy while external targets and DNS are unavailable, Sentinel emits a cautious possible-upstream finding plus a separate DNS symptom. DNS is not presented as the cause of external reachability failure.
- Elevated or poor quality is emitted as one finding backed only by matching fresh latency and/or loss measurements. Missing or stale measurements do not support the finding.
- Multiple fresh offline devices can suggest a LAN-wide issue. That finding remains medium confidence, including when the gateway itself is healthy; it does not name a definite switch, access point, or cabling fault.
- Direct contradictions, such as an unavailable component status paired with successful samples in that same measurement, produce a low-confidence conflict finding and suppress that component's outage diagnosis.

### Sentinel limitations

NetScope runs Sentinel once after the first completed monitoring cycle, when device statuses have timestamps. It then runs Sentinel at most once after any later completed monitoring cycle in which at least one device actually changed status (for example `ONLINE → SUSPECTED_OFFLINE` or `SUSPECTED_OFFLINE → OFFLINE`); unchanged cycles never run Sentinel, and a cycle with several transitions still runs it only once. Each run reads the latest successful health snapshot from a thread-safe supplier together with `NetworkMonitoringService.getMonitoringSnapshot()`; the startup snapshot is used until the first recurring health assessment succeeds. Health checks do not trigger Sentinel runs. Sentinel uses the existing monitoring scheduler thread (`netscope-monitoring`), so diagnostics cannot overlap and no second diagnostic scheduler is introduced. Health evidence retains its original measurement time and is subject to the same freshness rules as before, so once a snapshot is older than the configured maximum evidence age it is reported only in the informational freshness finding and never drives a current-failure diagnosis. Device monitoring evidence remains current because it is re-evaluated every cycle. A Sentinel analysis or persistence failure is logged and does not stop device monitoring. Device status remains in memory and is reevaluated after restart.

Each completed Sentinel run is first persisted to diagnostic history. Only after successful persistence does NetScope publish a `sentinel.report.published` event carrying the persisted report ID and finding count, so consumers can fetch the report by ID. Execution or persistence failures publish no event. `diagnosticObserver` still receives only the first completed Sentinel result.

`DiagnosticHistoryRepository` defines the storage-independent history API (`save`, `findLatest`, `findRecent`, and `findById`). `SqliteDiagnosticHistoryRepository` in `netscope-storage` stores reports, findings, and evidence in `diagnostic_reports`, `diagnostic_findings`, and `diagnostic_evidence`. Parent and child rows are saved in one transaction. Timestamps retain nanosecond precision; optional evidence timestamps remain absent when unavailable. Reads order reports newest first and preserve finding/evidence order. The schema is additive and uses the existing `CREATE TABLE IF NOT EXISTS` initialization strategy; it does not reset or rewrite device or health history.

Sentinel is coordinated by completed device-monitoring cycles (first cycle and status-transition cycles), so there is no diagnostic interval setting. Defaults enable Sentinel and set maximum evidence age to five minutes. Override these values with Java system properties:

| Property | Default | Meaning |
| --- | --- | --- |
| `netscope.sentinel.enabled` | `true` | Set to `false` to skip Sentinel analysis and diagnostic history reads/writes. |
| `netscope.sentinel.max-evidence-age-seconds` | `300` | Positive maximum age for evidence used in current diagnoses. |

For example, `mvn -Dnetscope.sentinel.enabled=false -pl netscope-discovery exec:java` disables Sentinel while leaving discovery, health checks, and device monitoring enabled. The existing shutdown hook closes the scheduler gracefully.

Untimestamped legacy status maps remain accepted for compatibility but cannot support current device-outage diagnoses. Multiple offline devices are only a possible shared LAN issue, not proof of a common cause. Upstream diagnosis inherits the platform-dependent limitations of `InetAddress.isReachable()`.

## REST API foundation

Feature 10 Batch 1 adds the `netscope-api` module using Spring Boot 3.5.16 and Java 21. The API and console entry point use the same `NetScopeRuntimeFactory`, which creates one database/registry graph and one `NetworkMonitoringService`. Spring owns that runtime as a singleton and closes it during application shutdown. The HTTP layer does not create probes, schedulers, repositories, or discovery services.

Network interfaces, the default gateway, and the selected subnet are discovered once during startup and then served from the runtime snapshot. Device responses combine the existing registry records with `NetworkMonitoringService.getMonitoringSnapshot()`. Empty device lists return `200 []`; absent optional values are omitted from JSON. Timestamps are ISO-8601 strings. API errors use `{ "code", "message", "timestamp" }` and do not return exception details.

The server binds to `127.0.0.1:8080` by default. Start the API after building the reactor:

```sh
mvn clean install
mvn -pl netscope-api spring-boot:run
```

Available read-only endpoints:

| Method | Path | Result |
| --- | --- | --- |
| `GET` | `/api/v1/system` | Application name, optional packaged version, status, startup time, and server time. |
| `GET` | `/api/v1/network/interfaces` | Cached interface details from startup discovery. |
| `GET` | `/api/v1/network/gateway` | Cached gateway details and an availability flag. |
| `GET` | `/api/v1/network/subnet` | Cached subnet details and an availability flag. |
| `GET` | `/api/v1/devices` | Persisted device identity plus current monitoring status and evaluation time. |
| `GET` | `/api/v1/health` | Latest persisted health snapshot and combined assessment. Falls back to the startup report if no stored snapshot exists. |
| `GET` | `/api/v1/health/history?limit=20` | Recent persisted health snapshots, newest first (`limit` 1–100). |
| `GET` | `/api/v1/diagnostics` | Latest persisted Sentinel report, including findings and evidence. |
| `GET` | `/api/v1/diagnostics/history?limit=20` | Recent Sentinel reports, newest first (`limit` 1–100). |
| `GET` | `/api/v1/diagnostics/{id}` | One Sentinel report by its positive database ID. |
| `GET` | `/api/v1/events` | Local-mode server-sent event stream (`text/event-stream`); see below. |

Interactive API documentation is available at `http://127.0.0.1:8080/swagger-ui/index.html`; the OpenAPI document is at `/v3/api-docs`. Documentation can be disabled with `NETSCOPE_API_OPENAPI_ENABLED=false`. Swagger and OpenAPI are protected by the same authentication policy as the API when remote access is enabled.

Health and diagnostic responses are API DTOs. They include persisted IDs, timestamps, status/assessment details, measurements, findings, and supporting evidence without exposing database entities. History limits default to 20 and reject values outside 1–100. Missing latest reports and unknown diagnostic IDs return a safe JSON `404`; malformed IDs and invalid limits return `400`.

Example:

```sh
curl http://127.0.0.1:8080/api/v1/devices
curl http://127.0.0.1:8080/api/v1/health
curl 'http://127.0.0.1:8080/api/v1/health/history?limit=10'
curl http://127.0.0.1:8080/api/v1/diagnostics
curl 'http://127.0.0.1:8080/api/v1/diagnostics/history?limit=10'
curl http://127.0.0.1:8080/api/v1/diagnostics/1
```

`GET /api/v1/system` returns a response shaped like:

```json
{
  "applicationName": "NetScope",
  "version": "0.1.0-SNAPSHOT",
  "apiStatus": "UP",
  "startedAt": "2026-12-01T10:15:30Z",
  "serverTime": "2026-12-01T10:15:31Z"
}
```

The `version` field is omitted when package version metadata is not available.

Health response example (optional measurement objects appear only when measurements exist):

```json
{
  "snapshotId": 12,
  "snapshotTimestamp": "2026-12-01T10:22:00Z",
  "overallStatus": "DEGRADED",
  "gatewayStatus": "HEALTHY",
  "externalConnectivityStatus": "DEGRADED",
  "dnsStatus": "HEALTHY",
  "gatewayLatency": {
    "target": "gateway",
    "minimumMillis": 2.0,
    "averageMillis": 3.0,
    "maximumMillis": 4.0,
    "sampleCount": 2,
    "measuredAt": "2026-12-01T10:22:00Z"
  },
  "networkQuality": "ELEVATED",
  "assessmentExplanation": "External connectivity is impaired.",
  "assessedAt": "2026-12-01T10:22:01Z"
}
```

Diagnostic response example:

```json
{
  "reportId": 28,
  "reportTimestamp": "2026-12-01T10:16:00Z",
  "summary": "DNS resolution is failing.",
  "findingCount": 1,
  "findings": [{
    "id": "SNTL-DNS-01",
    "category": "DNS",
    "severity": "WARNING",
    "confidence": "HIGH",
    "title": "DNS resolution issue",
    "explanation": "Configured DNS checks failed.",
    "supportingEvidence": [{
      "source": "DNS probe",
      "observation": "2 hostnames failed",
      "observedAt": "2026-12-01T10:16:00Z"
    }],
    "recommendedNextAction": "Check the configured resolver.",
    "detectedAt": "2026-12-01T10:16:00Z"
  }]
}
```

### Live event stream (SSE)

`GET /api/v1/events` is a Spring MVC `SseEmitter` endpoint that streams live events produced by the in-process event hub. It is available in the default local mode and works with the browser's native `EventSource` without authentication, because the default listener is loopback-only.

| SSE event name | Payload fields | When it is sent |
| --- | --- | --- |
| `device.status.changed` | `deviceId`, `previousStatus`, `currentStatus`, `consecutiveFailures`, `evaluatedAt` | A monitoring cycle records an actual device status transition. |
| `sentinel.report.published` | `reportId`, `findingCount` | A Sentinel report was successfully persisted. |
| `resync.required` | `reason` (`REPLAY_UNAVAILABLE`), `requestedLastEventId`, `oldestRetainedSequence`, `latestSequence` | The supplied `Last-Event-ID` cursor is no longer retained or is newer than the hub's latest sequence. |

Every frame uses the hub's monotonic numeric sequence as its SSE `id` (the `resync.required` frame uses the latest hub sequence to reset the cursor) and carries a versioned JSON envelope as its `data`:

```json
{
  "version": 1,
  "type": "device.status.changed",
  "sequence": 12,
  "eventId": "6f1c0d3e-2b6a-4a0e-9e0e-6d2f7c9b1a11",
  "occurredAt": "2026-12-01T10:16:03Z",
  "payload": {
    "deviceId": "2f1c0d3e-2b6a-4a0e-9e0e-6d2f7c9b1a11",
    "previousStatus": "ONLINE",
    "currentStatus": "SUSPECTED_OFFLINE",
    "consecutiveFailures": 1,
    "evaluatedAt": "2026-12-01T10:16:03Z"
  }
}
```

Behavior:

- **Replay:** sending `Last-Event-ID: <sequence>` replays retained events after that cursor in sequence order before live events continue. The hub retains a bounded history (256 events by default); a stale cursor, or a cursor ahead of the hub, receives one explicit `resync.required` event instead of a partial or gapped replay. The client should discard event-derived cached state, refetch the REST resources it displays (`/api/v1/devices`, `/api/v1/health`, `/api/v1/diagnostics`, history endpoints as needed), and then continue consuming live events from the reset cursor.
- **Heartbeats:** comment frames (`:heartbeat`) are sent roughly every 15 seconds by default to keep idle connections alive through proxies and browsers. The initial `:connected` comment flushes response headers promptly so native `EventSource` fires `open`.
- **Connection handling:** delivery uses one shared bounded executor and one shared heartbeat timer rather than a scheduler per connection. Hub callbacks only enqueue into a bounded per-connection queue; they never write to the network, so the monitoring scheduler is not blocked by slow or disconnected clients. A connection is closed and its hub subscription released on client disconnect, send error, container async timeout (30 minutes by default), hub eviction of a slow subscriber, or server shutdown.
- **Errors:** an invalid `Last-Event-ID` returns `400` JSON; a closed/unavailable hub returns `503` JSON. Error responses explicitly use `application/json` even when the request accepts `text/event-stream`.
- **Security limitation (remote mode):** when `netscope.api.remote-access-enabled=true`, `/api/v1/events` is deliberately disabled. Native `EventSource` cannot send an `Authorization` header, so unauthenticated remote requests receive `401` and authenticated remote requests receive an explicit `403` JSON response (`EVENT_STREAM_UNAVAILABLE`); no authentication is weakened to make SSE work remotely. Remote deployments should use REST polling or a same-origin authenticated gateway/proxy, not this endpoint directly.
- **CORS:** cross-origin preflights allow `GET`/`OPTIONS` and the `Accept`, `Authorization`, `Content-Type`, `Cache-Control`, and `Last-Event-ID` request headers for configured origins.
- **Proxies and buffering:** the SSE response sets `Cache-Control: no-cache` and `X-Accel-Buffering: no`. Reverse proxies must not buffer the response: for nginx disable `proxy_buffering` (and avoid gzip buffering for `text/event-stream`), for similar proxies disable response buffering/compression for this path, and make sure the proxy forwards the `Last-Event-ID` request header and does not impose a short read timeout. The bundled Vite dev proxy forwards `/api` to `http://127.0.0.1:8080` and streams this event-stream response without buffering or configuration changes; do not add compression middleware in front of `/api/v1/events`.
- **Dashboard client:** the React dashboard consumes this stream with one shared native `EventSource`, coalesces event-driven query invalidations in a short bounded window, refetches authoritative REST data on reconnect/resync, and uses native reconnection rather than manual retry loops. The topbar live indicator is separate from API connectivity; in remote mode it shows Disconnected and REST polling remains the fallback. Health snapshots are not pushed as events; the dashboard polls `/api/v1/health` every 5 seconds (with a 2-second stale time) while retaining its existing query key and retry policy. See `frontend/README.md` for details and limitations.

The initial discovery, active scan, health assessment, and first monitoring cycle complete as the runtime starts, before HTTP requests are served. Device monitoring remains on its existing 30-second schedule. The default listener is localhost-only and has no login prompt. CORS is disabled unless exact origins are configured; wildcard origins are rejected. CORS allows only GET and OPTIONS and the Accept, Authorization, Content-Type, Cache-Control, and Last-Event-ID headers.

### Remote deployment

Remote binding is disabled by default. A non-loopback `server.address` causes startup to fail unless remote access is explicitly enabled, TLS is enabled, and credentials are present. Remote mode uses HTTP Basic authentication for API and documentation requests. Keep the username and password in environment variables or a secret manager, not in source control. Supply a TLS keystore through Spring Boot's standard `server.ssl.*` properties.

Example environment setup (replace the values and keystore location with deployment secrets):

```sh
export NETSCOPE_API_REMOTE_ACCESS_ENABLED=true
export NETSCOPE_API_USERNAME=netscope-reader
export NETSCOPE_API_PASSWORD='use-a-long-secret-from-your-secret-manager'
export NETSCOPE_API_CORS_ALLOWED_ORIGINS='https://console.example.test'
mvn -pl netscope-api spring-boot:run \
  -Dspring-boot.run.arguments='--server.address=0.0.0.0 --server.ssl.enabled=true --server.ssl.key-store=file:/secure/path/netscope.p12 --server.ssl.key-store-password=... --server.ssl.key-store-type=PKCS12'
```

The application refuses non-loopback binding if any of those requirements is missing. CORS origins must be explicit HTTP(S) scheme and host values without paths, credentials, query strings, or fragments. CORS is a browser policy; it does not replace authentication or TLS. No actuator or management endpoints are enabled. The SSE endpoint `/api/v1/events` is intentionally unavailable when remote mode is enabled (authenticated requests receive `403`), because native `EventSource` cannot attach HTTP Basic credentials; see [Live event stream (SSE)](#live-event-stream-sse).

### API settings

| Setting | Environment variable / property | Default |
| --- | --- | --- |
| Bind address | `server.address` | `127.0.0.1` |
| Port | `server.port` | `8080` |
| Remote access opt-in | `NETSCOPE_API_REMOTE_ACCESS_ENABLED` / `netscope.api.remote-access-enabled` | `false` |
| Remote username | `NETSCOPE_API_USERNAME` / `netscope.api.username` | unset |
| Remote password | `NETSCOPE_API_PASSWORD` / `netscope.api.password` | unset |
| CORS origins, comma-separated | `NETSCOPE_API_CORS_ALLOWED_ORIGINS` / `netscope.api.cors.allowed-origins` | empty (CORS disabled) |
| OpenAPI and Swagger | `NETSCOPE_API_OPENAPI_ENABLED` / `netscope.api.openapi.enabled` | `true` |
| Health and diagnostic history limit | `limit` query parameter | `20`, range 1–100 |
| SSE heartbeat interval | `NETSCOPE_API_SSE_HEARTBEAT_INTERVAL_MILLIS` / `netscope.api.sse.heartbeat-interval-millis` | `15000` ms |
| SSE async connection timeout | `NETSCOPE_API_SSE_TIMEOUT_MILLIS` / `netscope.api.sse.timeout-millis` | `1800000` ms (30 min) |
| SSE shared delivery threads | `NETSCOPE_API_SSE_DELIVERY_THREADS` / `netscope.api.sse.delivery-threads` | `4` |
| SSE shared delivery queue capacity | `NETSCOPE_API_SSE_DELIVERY_QUEUE_CAPACITY` / `netscope.api.sse.delivery-queue-capacity` | `256` |
| SSE per-connection outbound queue capacity | `NETSCOPE_API_SSE_CONNECTION_QUEUE_CAPACITY` / `netscope.api.sse.connection-queue-capacity` | `64` |

For a React development server, set `NETSCOPE_API_CORS_ALLOWED_ORIGINS=http://localhost:3000` (or the actual exact origin used by the development server). With credentials enabled in remote mode, the configured origins remain explicit; wildcard values are rejected. Local API access does not require authentication because the listener is loopback-only. Remote mode requires HTTP Basic credentials, TLS, and explicit opt-in, and it protects API, OpenAPI, and Swagger requests. The API adds no management endpoints. Exposing network inventory on a LAN or public network reveals device names, addresses, and health state, so use a trusted TLS termination/deployment and strong managed credentials.

### Measurement limitations

Internet connectivity and latency use TCP connection attempts to configured numeric IP targets on port 443, so they reflect usable TCP connectivity without relying on ICMP reachability; TCP connect latency is not ping/ICMP round-trip time. A target that accepts TCP on port 443 but blocks ICMP is therefore still reported healthy. Conversely, a firewall that blocks outbound port 443 will be reported unavailable even if the host answers ICMP. These checks do not complete a TLS handshake or HTTP request, so they do not prove application-level service health. DNS is measured separately.

Gateway packet-loss diagnostics and the separate internet packet-loss diagnostic use Java `InetAddress.isReachable()`, which is platform-dependent and is not guaranteed to use ICMP exclusively. Packet loss therefore describes failed Java reachability checks, not guaranteed wire-level ICMP loss. A failed check can reflect host policy, local permissions, routing, or timeout behavior as well as an actual outage; internet diagnostic failures without any reachable response are treated as unavailable rather than 100% loss. DNS timings may include operating-system resolver caching. Health checks run continuously on a dedicated scheduler (default every 10 seconds) and each run appends a snapshot; stale snapshots can still occur if checks or persistence fail or the service is paused. The overall status is explainable heuristic classification, not a numeric score or a guarantee of application-level availability.

## React dashboard

Feature 11 adds a standalone React and TypeScript Vite app under `frontend/` in this repository. It uses React Router, TanStack Query, Recharts, Lucide React, and custom responsive CSS. The overview consumes the existing `/api/v1` endpoints through one typed client; each panel can show loading, empty, partial, and request-failure states independently.

Batch 2 replaces the feature placeholders with real pages:

- **Devices (`/devices`)** — inventory from `GET /api/v1/devices` with status summaries derived only from returned monitoring statuses, search by hostname/IP/MAC/UUID, status and discovery-source filters, sortable columns, and an accessible expanded detail panel. No device-detail endpoint exists, so none is faked.
- **Network health (`/health`)** — latest persisted health snapshot with connectivity overview, quality classification, measurement cards, gateway/external/DNS details, snapshot age/staleness, and continuous-assessment context. Measurement cards and history tables label external latency as TCP connect latency (port 443) and external packet loss as a separate reachability diagnostic so the two are not confused. The page polls the latest snapshot every 5 seconds while retaining its retry policy. Recharts latency and packet-loss history charts use persisted snapshots only.
- **Sentinel (`/sentinel` and `/sentinel/:reportId`)** — latest diagnostic report, finding counts by severity, finding explanations/actions/evidence, recent reports, and a detail route backed by `GET /api/v1/diagnostics/{id}`. Empty findings, missing reports, invalid IDs, and missing evidence have distinct states.
- **History (`/history`)** — combined persisted health and diagnostic history, newest first, with client-side All/Health/Diagnostic tabs, finding counts, highest severity, and links to Sentinel report detail. This does not imply server-side date filtering or pagination, which the API does not provide.
- **Routing** — real 404 page for unknown routes, dynamic page titles, correct sidebar active states (including Sentinel detail), and working back/forward navigation.

Batch 3 builds on those pages:

- **Live snapshot freshness** — the dashboard polls the latest `/health` snapshot every 5 seconds (with a 2-second stale time) while the health page and overview also update snapshot age on a client-side timer; snapshots older than a centralized 5-minute threshold show a stale warning that distinguishes health snapshot freshness from the backend's separate ~30-second device monitoring schedule. The recorded snapshot timestamp is always shown.
- **History limit and URL state** — a 10/20/50/100 (default 20) records-per-endpoint selector sends `limit` to the API and is included in query keys. `limit` and `tab` are synchronized to URL query parameters, so views are shareable and browser back/forward works; tab switches do not duplicate requests, and the UI states when fewer records exist than the selected limit. No fake server-side date filtering or pagination is implied.
- **Accessible chart alternatives** — Recharts charts (still lazy-loaded) expose accessible names/descriptions and line-style distinctions, and are backed by eager latency/packet-loss data tables showing oldest→newest timestamps, actual measurements, and `Not measured` for missing values.
- **Mobile drawer accessibility** — at ≤ 960px the navigation drawer is a modal dialog with focus moved in, Tab trapping, Escape/close/scrim/navigation-link/route-change closing, focus return to the trigger, background `inert`/`aria-hidden`, scroll lock, and proper trigger state attributes. Desktop sidebar behavior is unchanged, and a skip-to-content link was added.
- **Overview refinements** — recent activity links directly to `/sentinel/:reportId`; health metrics render independently of history loading/failure; failed requests, missing measurements, and 404 “nothing persisted yet” states are distinguished; network path rows fail independently.
- **Performance** — pages except the 404 route are lazy-loaded route chunks with an accessible `Loading page…` fallback. The main entry bundle dropped from ~422 kB to ~371 kB in the production build, with page chunks and Recharts loaded on demand.
- **Testing** — expanded Vitest coverage and mocked-API Playwright browser tests at 1440×900, 768×1024, and 390×844, including loading/API-unavailable/404 states, history URL/back-forward behavior, freshness timers, chart tables, navigation keyboard behavior, lazy chunk loading, horizontal-overflow checks, console-error checks, and automated axe accessibility scans.

Feature 12 Batch 3 connects the dashboard to the live stream:

- **Shared SSE client** — `NetScopeEventsProvider` under `QueryClientProvider` owns exactly one native `EventSource` per mounted app for `${apiBaseUrl}/events`, registers listeners once, cleans up on unmount, and is StrictMode-safe. It listens for `device.status.changed`, `sentinel.report.published`, and `resync.required` and validates the versioned JSON envelope (`version: 1`); malformed frames, unknown event types, mismatched envelopes, and unsupported versions are ignored without closing the stream.
- **Targeted query updates** — device events invalidate device queries; Sentinel events invalidate latest diagnostics and all diagnostic history limits without invalidating immutable report detail; `resync.required` invalidates all cached queries and refetches active authoritative REST resources. Every successful open/reconnect invalidates the event-driven queries to recover missed changes, and bursts are coalesced in a short bounded 150 ms window. Existing REST polling remains the fallback.
- **Status and recovery** — a compact accessible topbar chip shows Connecting/Connected/Reconnecting/Disconnected for the live transport, separate from API connectivity and from the health polling cadence. Native `EventSource` reconnection is used without manual retry loops; remote mode intentionally disables the endpoint (`401`/`403`), so remote deployments keep REST polling and show Disconnected rather than bypassing authentication.
- **Verification** — Vitest covers the shared connection, listener cleanup, StrictMode, event-to-query invalidation, detail protection, reconnect/resync, malformed/unknown/version handling, coalescing, active refetch, and status UI with a controllable `EventSource` mock. Playwright covers no-reload device and Sentinel updates, connection loss/reconnection recovery, resync, coalescing, console errors, overflow, and axe checks across all three viewports. The mocked browser suite uses an in-browser `EventSource` mock; live SSE behavior is additionally verified against the real local backend with a disposable database.

Shared frontend infrastructure centralizes typed API access, parameterized query keys, normalized history limits, query factories, retry behavior (no retries for 404/other 4xx responses), diagnostic detail caching, timestamp/age formatting and freshness scheduling, event parsing/coalescing, and reusable search, filter, badge, confidence, evidence, detail-panel, measurement, and query-state components. Existing overview behavior is preserved.

The dashboard reflects backend behavior honestly: network health is checked continuously on the backend (default every 10 seconds) and the health page polls the latest snapshot about every 5 seconds, device monitoring runs on the existing ~30-second schedule, Sentinel runs after the first monitoring cycle and on device status transitions, and history endpoints are limited to newest-first results with `limit` 1–100 (no date filters or arbitrary pagination).

Start the API and dashboard in separate terminals:

```sh
mvn -pl netscope-api spring-boot:run
cd frontend
npm install
npm run dev
```

Open `http://127.0.0.1:5173`. Vite proxies `/api` to `http://127.0.0.1:8080`, so local development does not need a permissive CORS policy. The proxy streams `GET /api/v1/events` as server-sent events without buffering; keep compression middleware away from that path, and apply the same no-buffering rule to any production reverse proxy. In local mode the dashboard opens one shared `EventSource` for live device-status and Sentinel updates and shows Connected/Reconnecting/Disconnected in the topbar; in remote mode the endpoint is disabled, the indicator shows Disconnected, and existing REST polling remains the fallback without bypassing authentication. `frontend/.env.example` documents `VITE_API_BASE_URL`; it defaults to `/api/v1` and can be set to an API base URL for another deployment. Do not place credentials in frontend environment variables. See `frontend/README.md` for routes, real-time behavior, architecture, accessibility/responsive notes, and test coverage.

Run the dashboard checks from `frontend/`:

```sh
npm test          # Vitest + Testing Library (jsdom, mocked API)
npx tsc -b        # strict TypeScript check
npm run build     # production build
npm audit         # dependency audit
npm run test:e2e  # Playwright + axe browser tests (production build, mocked API)
```

`npm run test:e2e` builds and serves the dashboard with `vite preview` and mocks every `/api/v1/**` request plus the `EventSource` transport, so it does not require a running Java backend. Live SSE integration is verified separately against the real local backend with a disposable database; never point it at the original `data/netscope.db`. It auto-detects an installed Brave/Chrome browser on macOS; set `PLAYWRIGHT_CHROMIUM_EXECUTABLE` to choose another Chromium-family binary or to an empty string to use Playwright's bundled browser. See `frontend/README.md` for details.
