# Traffic intelligence

NetScope traffic accounting is intentionally scoped. Sources report what they can observe and which traffic scope they cover; the API and dashboard keep host, network-total, per-device, and unattributed values separate rather than presenting one universal "network usage" number.

## Scopes and value kinds

| Scope | Meaning |
| --- | --- |
| `HOST_TRAFFIC` | Traffic measured on the collector host's network interfaces. It cannot identify remote devices or establish whole-network totals. |
| `NETWORK_TOTAL` | An aggregate network measurement from a configured source/domain. The built-in Linux interface adapter can label its host interface counters `NETWORK_TOTAL` when configured, but that still describes only the collector host's interfaces. |
| `DEVICE_ACCOUNTING` | Per-device counters tied to a reliable identity source and time-bounded bindings. This requires an explicitly configured per-device source; host interface counters do not qualify. |

API values carry a `valueKind`: `MEASURED`, `ESTIMATED`, `UNATTRIBUTED`, or `UNSUPPORTED`. Missing or unsupported data is reported with null/absent values, zero measurement counts, explicit detail text, and the appropriate kind/status; it is never converted to a zero-byte measurement. Staleness and source health are reported separately from value kind.

## Implemented collectors

The embedded collector starts with the runtime when `netscope.traffic.enabled=true` (the default). Collection runs serially on the dedicated `netscope-traffic-collector` scheduler, starting immediately and then using a fixed delay (default 2 seconds). Each adapter's failure is converted into that source's `UNAVAILABLE` (or `UNSUPPORTED`) health without blocking other adapters, and later cycles continue.

| Source | Source ID | Scope | Platform and behavior |
| --- | --- | --- | --- |
| Linux interface counters | `linux-proc-net-dev` | Configured scope: `HOST_TRAFFIC` (default) or `NETWORK_TOTAL` | Reads cumulative RX/TX byte counters from `/proc/net/dev`. Reads are local filesystem reads and require no elevation. Non-loopback interfaces are included by default; loopback is included only if explicitly named in `netscope.traffic.interfaces`. |
| macOS interface counters | `macos-netstat` | `HOST_TRAFFIC` | Runs the fixed read-only command `netstat -ibn` without a shell, with a bounded timeout. Parses the first numeric row per interface; loopback is skipped unless explicitly configured. Advertises no per-device or identity capability. |
| Linux nftables named counters | `linux-nftables` | `DEVICE_ACCOUNTING` | Added only when at least one counter binding is configured. On Linux runs strictly read-only `nft -j list counters`; parses only configured counter names and reports missing names, ambiguity, missing binary, non-Linux platforms, or insufficient privileges as source health. |

Source health has status `ACTIVE`, `UNAVAILABLE`, or `UNSUPPORTED` with attempt/success timestamps and safe detail. Network interface counters are directional (`UPLOAD`/`DOWNLOAD`), support IPv6 and cumulative counters, do not require elevation, and never expose per-device/identity-attribution capability.

### Linux nftables counters

The nftables adapter is opt-in and read-only:

- It never installs, modifies, or flushes rules and never creates counters. The operator must provision the named counters separately.
- It never elevates privileges or invokes a privileged helper. The collector process must already have permission to run the configured `nft` binary and read counters (typically root or `CAP_NET_ADMIN`). Insufficient privileges are surfaced in source health.
- It executes only `nft -j list counters` using the configured command and timeout, only when bindings are configured. Each binding selects one counter name and direction; `UPLOAD` maps to the counter's transmit (`tx`) bytes and `DOWNLOAD` maps to receive (`rx`) bytes.
- Only configured names are emitted. A missing or ambiguous counter is skipped; if no configured counters are found, the source is `UNAVAILABLE` with details. A partial match can be `ACTIVE` with skipped-counter detail.

Binding property format (`netscope.traffic.nftables.counters`):

```text
counterName,DIRECTION[,ip][,mac][,deviceId];counterName2,DIRECTION2,...
```

- `counterName` must match `[A-Za-z0-9_.-]+` and must be unique.
- `DIRECTION` is `UPLOAD` or `DOWNLOAD` (`BOTH` is rejected for a single counter binding).
- At least one of `ip` or `mac` is required. `deviceId` is an optional UUID.
- Addresses and MACs are normalized where present.

### Source types not implemented

`TrafficSourceType` contains enum names for `LINUX_CONNTRACK`, `SNMP_INTERFACE`, `ROUTER_API`, `FLOW_EXPORT`, `PCAP`, `EBPF`, and `ENDPOINT_AGENT`, but no adapters for them are implemented or started. In particular, **no SNMP collector exists**. SNMP appears only as an enum/protocol value and in the router framework contract. If an SNMP IF-MIB integration were added, interface counters would still be interface-level totals unless actual per-device counters and identity attribution were available; they would not by themselves establish `DEVICE_ACCOUNTING`.

There is no built-in interface counter adapter for Windows or other operating systems. The vendor-neutral router framework is described in [Router integration](ROUTER_INTEGRATION.md); no concrete vendor adapter is included.

## Accounting pipeline

`TrafficAccountingService` compares consecutive cumulative counter snapshots per source/entity with persisted checkpoints and applies the following rules:

- The first sample establishes a checkpoint only; no byte delta is invented.
- A valid later sample yields upload/download byte deltas from TX/RX counters. Monotonic elapsed time is preferred for interval duration so wall-clock adjustments do not create false rates.
- Missing required directional counters, counter direction changes, decreasing counters without a plausible known 32-bit wrap, and intervals longer than `2.5 ×` the expected collection interval produce no byte measurement. The checkpoint is handled without fabricating traffic; duplicates and out-of-order samples are ignored.
- Only a known 32-bit counter width enables wrap handling. Interface and nftables counters in the built-in adapters are treated as 64-bit.
- Accounting commits checkpoints and measurements atomically through the repository. Missing data is never replaced with zero.
- Raw interval retention is pruned after each batch using `netscope.traffic.raw-retention-hours` (default 168 hours, valid 1–8760).

Source health/state is persisted on every batch. When measurement domains are configured, accounting evaluates source selection for each domain, persists source-selection decisions, and only accounts snapshots from selected sources. Without configured domains, no domain selection is applied.

### Attribution

`DEVICE_ACCOUNTING` snapshots are associated with known persistent device IDs using time-bounded address/identity bindings derived from discovered devices and explicit configured counter bindings. If a configured device UUID is present and known, it is direct evidence; otherwise identity correlation evaluates the candidate bindings and validity interval.

- Ambiguous, conflicting, missing, or otherwise unresolved identity results become explicit `UNATTRIBUTED` measurements with a reason; they are never assigned to an arbitrary device.
- Attribution decisions are persisted with method/confidence and detail, and are queryable through the audit API. Confidence values are `VERIFIED`, `HIGH_CONFIDENCE`, `LOW_CONFIDENCE`, `AMBIGUOUS`, and `UNATTRIBUTED`; measurement quality uses `UNKNOWN`, `LOW`, `MEDIUM`, and `HIGH`.
- The built-in host/macOS interface sources cannot produce per-device measurements. Unattributed bytes remain visible as their own bucket and are not redistributed during reconciliation.

## Rollups, history, and queries

- Accounting writes durable UTC hourly rollups; daily history is derived from hourly buckets. Raw interval measurements are retained only for the configured retention window.
- Period summaries use UTC calendar windows for `day`, `week`, `month`, and `total`, and report host, network-total, per-device, and unattributed scopes separately. They are never combined into a single total.
- Current rates are computed from the latest measured intervals per source/entity and marked stale after the configured stale duration or when the source is inactive.
- Hourly history defaults to the last 24 hours and has a maximum request range of 31 days. Daily history defaults to the last 30 days and has a maximum range of 366 days. Absent buckets are gaps and are not zero-filled.
- History scope is per device when `deviceId` is supplied; otherwise it reports `NETWORK_TOTAL` if a network-total source is registered, else `HOST_TRAFFIC`.
- Per-device ranking returns only devices with actual per-device measurements; devices without measurements are omitted or represented with explicit unsupported/empty detail on detail endpoints.
- Unattributed queries return measured bytes that could not be assigned, with breakdowns by reason and source.
- There is no traffic ingestion endpoint. Measurements come only from the embedded local collector or trusted in-process accounting.

The full read-only HTTP surface, parameter ranges, defaults, and error behavior are listed in [REST API and deployment](API.md#traffic-endpoints). The dashboard view is described in [frontend/README.md](../frontend/README.md#traffic).

## Configuration

Collector and domain settings are Java system properties read at runtime startup:

| Property | Default | Valid values / meaning |
| --- | --- | --- |
| `netscope.traffic.enabled` | `true` | Enables the embedded collector when true; when false no collector adapters are started. |
| `netscope.traffic.interval-seconds` | `2` | 1–3600 seconds between collection cycles. |
| `netscope.traffic.raw-retention-hours` | `168` | 1–8760 hours of raw interval measurement retention. |
| `netscope.traffic.stale-after-seconds` | `3 × interval` | 1–86400 seconds before measurements/source health are stale. |
| `netscope.traffic.interface-scope` | `HOST_TRAFFIC` | `HOST_TRAFFIC` or `NETWORK_TOTAL`; `DEVICE_ACCOUNTING` is rejected. Applies to the Linux interface adapter; the macOS interface adapter remains host-scoped. |
| `netscope.traffic.interfaces` | empty | Comma-separated interface names. Empty means all non-loopback interfaces for the built-in interface adapters; naming an interface includes it even if loopback. |
| `netscope.traffic.nftables.counters` | empty | Semicolon-separated bindings in the format above. No bindings means no nftables adapter is added. |
| `netscope.traffic.nftables.command` | `nft` | Command name/path used for the read-only nft invocation. |
| `netscope.traffic.nftables.command-timeout-seconds` | `5` | 1–60 seconds; command timeout must be at least 100 ms. |
| `netscope.traffic.domains` | absent | Semicolon-separated measurement-domain entries. When the property is present (even if blank), stored domains are replaced at startup; when absent, existing stored domains are left unchanged. |
| `netscope.traffic.expected-segments` | empty | Comma-separated segment identifiers expected to be covered. |

Collector configuration validation rejects invalid intervals/scopes/bindings and duplicate counter names at startup. The fixed accounting constants are `maxGapFactor = 2.5` and `maxPlausibleBytesPerSecond = 12.5 GB/s`; they are not system properties.

### Measurement domains

Domain entries use 8 or 10 pipe-separated fields:

```text
domainId|networkId|segmentId|sourceId|observationPoint|direction|scope|cidr,cidr[|downstreamBehindNat|identityCorrelatable]
```

- `direction` is `UPLOAD`, `DOWNLOAD`, or `BOTH`.
- `scope` is `DEVICE_ACCOUNTING`, `HOST_TRAFFIC`, or `NETWORK_TOTAL`.
- Address scopes are numeric IPv4/IPv6 CIDRs and are normalized. An empty address list is allowed.
- Optional flags default to `downstreamBehindNat=false` and `identityCorrelatable=true`; when supplied they must be `true` or `false`.
- Required textual identifiers must not be blank.

Declaring a domain does not install firewall rules, create counters, or make a source healthy. It describes intended observation coverage so NetScope can report gaps and overlaps. Example:

```sh
-Dnetscope.traffic.domains='lan|home|private|linux-nftables|gateway-forward|BOTH|DEVICE_ACCOUNTING|192.168.1.0/24'
```

A per-device domain is usable only when its configured source exists at `DEVICE_ACCOUNTING` scope with per-device capability, is not marked behind NAT, is identity-correlatable, reports fresh healthy attempts/successes, and covers the requested directions. Operators still need to verify observation point, router/NAT topology, bindings, and actual packet coverage.

### Coverage assessment

`GET /api/v1/traffic/coverage` (backed by `TrafficCoverageService`) combines persisted source state/health with configured domains and expected segments:

- `coverageStatus`: `UNCONFIGURED` when no domains are configured; `UNSUPPORTED` when domains exist but no per-device source exists; `TEMPORARILY_UNAVAILABLE` when no usable device domain exists and a configured source is unavailable/stale; `COMPLETE` when no gaps are detected; otherwise `PARTIAL`.
- `capabilityStatus`: `SUPPORTED`, `PARTIAL`, `UNSUPPORTED`, `UNCONFIGURED`, or `UNAVAILABLE` corresponding to the assessment.
- Gaps identify reasons such as no configured/per-device source, interface counters only, downstream hidden behind NAT, identity not correlatable, stale/unavailable source, direction not covered, or an expected unmonitored segment.
- Overlapping domains (same network/segment with overlapping direction, or overlapping address scopes with overlapping direction) are reported as overlaps. Both remain visible and are **not** automatically combined; reconciliation refuses ambiguous multiple candidates.

## Reconciliation

`GET /api/v1/traffic/reconciliation` compares an authoritative aggregate with attributed and unattributed per-device traffic only when compatible domains can be identified:

- Exactly one matching `NETWORK_TOTAL` domain must exist (filtered by `domainId` when supplied).
- Exactly one `DEVICE_ACCOUNTING` domain must match that aggregate's `networkId`, `segmentId`, `observationPoint`, and `direction`.
- Otherwise the response is not comparable and explains why. If the aggregate has no measurements in the window, it is also not comparable.
- When comparable, the response reports aggregate, device-attributed, and unattributed totals, upload/download differences, optional coverage (clamped to 0–1), and participating source IDs. Unattributed bytes are not redistributed to close the difference.

The default reconciliation window is the last 24 hours and must not extend into the future.

## Capability boundaries

- Host and macOS interface counters describe only the collector machine and cannot identify remote devices.
- Per-device traffic requires an explicitly configured nftables counter setup (or a future verified adapter) plus reliable identity bindings; coverage remains `PARTIAL`/`UNSUPPORTED` until all domain conditions hold.
- nftables collection is Linux-only, opt-in, read-only, and privilege-dependent; NetScope does not provision counter rules or elevate privileges.
- No SNMP, flow, PCAP, eBPF, endpoint-agent, vendor-router, or Windows interface collector is implemented.
- Traffic history is based on retained hourly UTC rollups; absent buckets are gaps, and data outside retention/query ranges is unavailable.
