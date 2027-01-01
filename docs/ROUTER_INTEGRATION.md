# Router gateway integration framework

`netscope-collector` contains a vendor-neutral, read-only contract for future router and gateway traffic adapters. The classes are compiled and covered by unit tests, but **no concrete vendor adapter or protocol client is included, and the framework is not wired into the running collector or runtime.**

This document describes the extension point that exists today and the pieces that a future integration would still need. For the implemented local traffic collectors, see [Traffic intelligence](TRAFFIC_INTELLIGENCE.md).

## Current status

- `RouterGatewayAdapter` extends `TrafficSourceAdapter` and adds adapter metadata, declared capabilities, connection establishment, and runtime capability detection.
- `RouterGatewayAdapterRegistry` supports explicit registration and `ServiceLoader` discovery.
- `RouterGatewayPollingCoordinator` can poll registered adapters and convert adapter failures into ordinary `TrafficSourceHealth` results.
- No `META-INF/services/com.netscope.collector.RouterGatewayAdapter` provider file exists in the repository.
- `NetScopeRuntimeFactory` and `TrafficCollectorRuntime` do not instantiate the registry or polling coordinator. There is no runtime property, REST endpoint, credential store, or dashboard control for adding a router adapter, and none of the router framework is scheduled automatically.
- The protocol, authentication, and failure enums below describe contract values. Their presence does not implement SNMP, SSH, HTTPS, or any vendor API.

## Adapter contract

`RouterGatewayAdapter` inherits `TrafficSourceAdapter`, so every adapter provides:

| Method | Contract |
| --- | --- |
| `TrafficSource source()` | Immutable metadata describing the traffic source. The coordinator uses `source().sourceId()` when reporting source health. |
| `TrafficSourceBatch collect(Instant attemptedAt)` | Collects raw counter snapshots for one cycle. The inherited interface says expected platform, privilege, or data problems should be reported in source health rather than thrown. |
| `RouterGatewayAdapterMetadata metadata()` | Stable adapter identity and descriptive information. |
| `RouterGatewayCapabilities declaredCapabilities()` | Capabilities the adapter claims to support. Declaration is not proof of runtime support. |
| `RouterGatewayConnection connect(RouterGatewayConnectionConfig configuration, RouterGatewayCredentials credentials, Instant attemptedAt)` | Opens an adapter-owned, read-only connection and returns it; failures use `RouterGatewayConnectionException`. |
| `RouterGatewayCapabilityDetection detectCapabilities(RouterGatewayConnection connection, Instant detectedAt)` | Detects capabilities at runtime over an existing connection; kept separate from declared capabilities. |

The framework does not enforce that `metadata().adapterId()` equals `source().sourceId()`. Keep them consistent so registry lookup, source metadata, and health reporting refer to the same adapter.

### Metadata and capabilities

`RouterGatewayAdapterMetadata` is a record with `adapterId`, `displayName`, `description`, `protocols`, and `readOnly`:

- `adapterId` and `displayName` must be non-blank.
- `protocols` is copied; a null set becomes empty.
- `readOnly` must be `true`; constructing metadata with `false` throws `IllegalArgumentException`.

`RouterGatewayCapabilities` is a record with `scopes`, `directional`, `ipv6`, `cumulativeCounters`, `identityAttribution`, and `readOnly`:

- `scopes` is copied; a null set becomes empty.
- `readOnly` must be `true`.
- `DEVICE_ACCOUNTING` requires `identityAttribution=true`; otherwise construction throws `IllegalArgumentException`.
- `RouterGatewayCapabilities.unsupported()` returns an empty-scope, all-false capability record with `readOnly=true`.

`RouterGatewayCapabilityDetection` carries the detected `RouterGatewayCapabilities`, a required `detectedAt` instant, and an optional `detail` string. Both the capabilities and timestamp are required.

### Protocols, authentication, and failures

Contract enums:

| Enum | Values |
| --- | --- |
| `RouterGatewayProtocol` | `HTTPS`, `HTTP`, `SNMPV2C`, `SNMPV3`, `SSH` |
| `RouterGatewayAuthenticationMethod` | `NONE`, `USERNAME_PASSWORD`, `TOKEN`, `SNMP_COMMUNITY`, `SNMP_USM` |
| `RouterGatewayFailureReason` | `CONNECTION_TIMEOUT`, `AUTHENTICATION_FAILED`, `ROUTER_UNAVAILABLE`, `MALFORMED_RESPONSE`, `UNSUPPORTED_PROTOCOL`, `CONFIGURATION_ERROR` |

`RouterGatewayConnectionConfig` is an ephemeral, non-secret record with `host`, `port`, `protocol`, `connectTimeout`, `readTimeout`, `pollingInterval`, and `authenticationMethod`:

- `host` must be non-blank and contain no whitespace.
- `port` must be between `1` and `65535`.
- `protocol` and `authenticationMethod` must be non-null.
- `connectTimeout`, `readTimeout`, and `pollingInterval` must be non-null and positive.
- `readOnly()` always returns `true`.
- The record accepts any combination of protocol and authentication enum values; whether a combination is supported is left to the adapter, which can fail with `UNSUPPORTED_PROTOCOL`.

The framework does not interpret `pollingInterval` or the timeout durations. Nothing in the current runtime schedules a poll or cancels an adapter call based on them.

### Connections and credentials

`RouterGatewayConnection` is an adapter-owned read-only `AutoCloseable`:

- `adapterMetadata()` identifies the adapter that created it.
- `isOpen()` reports connection state.
- `close()` must release transport resources. The framework does not close connections automatically; callers own them and should use try-with-resources.

`RouterGatewayCredentials` is a short-lived holder that implements `AutoCloseable`:

- `RouterGatewayCredentials.of(username, secret)` requires a non-blank username and a non-empty `char[]`; it copies the secret into private storage.
- `secretCopy()` returns a copy for adapter transport use. The caller must clear that copy. Calling it after `close()` throws `IllegalStateException`.
- `close()` overwrites the stored secret with `'\0'` and clears its reference.
- `toString()` includes the username and `secret=REDACTED`, never the secret.
- The type does not persist credentials. Any future runtime integration would need to define credential supply and storage separately.

`RouterGatewayConnectionException` is a checked exception that retains only a `RouterGatewayFailureReason`. Both constructors accept a `safeDetail` string and an optional cause, but deliberately do not retain either in the exception state: `getMessage()` is the failure-reason name, `getCause()` is `null`, and sensitive adapter detail cannot leak through the exception. Callers should use `reason()`.

## Registry and discovery

`RouterGatewayAdapterRegistry` is immutable after construction:

- The constructor copies the supplied adapters, sorts them by `metadata().adapterId()` in natural string order, and rejects duplicate IDs with `IllegalArgumentException`.
- `adapters()` returns the registration-ordered immutable list.
- `require(adapterId)` returns the matching adapter or throws `UnknownRouterGatewayAdapterException` (an `IllegalArgumentException`).
- `discover()` loads providers through `ServiceLoader.load(RouterGatewayAdapter.class)` and applies the same validation. A future adapter JAR could supply `META-INF/services/com.netscope.collector.RouterGatewayAdapter`, but no such descriptor is bundled today.

Service discovery alone is not activation: the current runtime never calls `discover()` and never builds a polling coordinator.

## Polling coordinator

`RouterGatewayPollingCoordinator` is a standalone helper constructed from a registry and a `TrafficBatchSink`. It owns no scheduler, thread, or timer.

`pollOnce(Instant now)`:

1. Uses an `AtomicBoolean` guard so only one poll runs at a time. If a poll is already in progress it returns `false` immediately; it does not queue another poll.
2. Iterates adapters in registry order and calls `adapter.collect(now)` for each, serially.
3. If an adapter returns `null`, records an `UNAVAILABLE` source-health batch with empty snapshots and detail `Adapter returned no batch`.
4. If an adapter throws a `RuntimeException`, records an `UNAVAILABLE` source-health batch with empty snapshots and a safe detail:
   - If the exception or a cause is a `RouterGatewayConnectionException`, the detail is `Collection failed: router gateway failure (<REASON>)`.
   - Otherwise it is `Collection failed: adapter failure (<SimpleClassName>)`, or `Collection failed: runtime failure` when the simple class name is blank.
   - Adapter exception messages and causes are not copied into the health detail.
5. Continues with remaining adapters after a failure, then sends one `TrafficCollectionBatch` containing all source batches to the sink.
6. Returns `true` after the sink accepts the batch. The in-progress flag is always released in `finally`.

Each unavailable batch uses `TrafficSourceHealth.unavailable(adapter.source().sourceId(), now, null, detail)`, so `lastAttemptAt` is `now`, `lastSuccessAt` is `null`, and snapshots are empty. Expected collection failures for adapters do not abort other adapters. Exceptions from the sink itself and `Error` subclasses are not caught by the per-adapter handler; an exception from the sink propagates after the guard is released.

The coordinator does not call `connect`, `detectCapabilities`, or `close`, does not enforce timeouts, does not retry, and does not schedule subsequent polls. A blocking adapter delays later adapters in the same serial pass.

## Implementing a future adapter

A future integration would need to supply all of the following; none of it is present in NetScope `0.1.0`:

- A concrete `RouterGatewayAdapter` that honors the read-only contract, uses typed failure reasons, keeps credentials short-lived, and returns cumulative counter snapshots consistent with the adapter's actual observation point.
- Accurate source scope and capabilities. Interface-level counters, including SNMP IF-MIB counters, describe interfaces at the observation point and are not per-device accounting. `DEVICE_ACCOUNTING` requires real per-device measurement and identity attribution.
- Explicit lifecycle wiring: registry creation, credential/configuration supply, scheduling of `pollOnce`, a sink connected to the accounting/query path, and appropriate source/coverage reporting. Merely adding a `ServiceLoader` descriptor would not start polling.
- Tests for read-only behavior, safe errors, credential clearing, and the accuracy boundaries of the source. No adapter should modify router configuration, firewall rules, or counters.

## Limitations

- No vendor-specific router, gateway, SNMP, SSH, or flow-export adapter exists.
- No router credentials are read from NetScope configuration or persisted by the framework.
- Router polling is not part of startup, shutdown, system management, the REST API, or the dashboard.
- The framework provides contracts and failure isolation only; it does not establish that any measured source supports per-device traffic.
