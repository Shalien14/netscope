# Architecture

NetScope is a Java 21 Maven reactor with a standalone React dashboard. The console entry point and the REST API build the same runtime graph through `NetScopeRuntimeFactory`, so discovery, monitoring, health assessment, Sentinel diagnostics, traffic accounting, and persistence behave the same in both modes.

## Modules

| Module | Responsibility |
| --- | --- |
| `netscope-core` | Core models and discovery contracts (`DeviceRegistry`, `GatewayResolver`, `SubnetResolver`, `ActiveHostScanner`, and related types). |
| `netscope-traffic` | Traffic domain model, delta accounting, UTC rollups, coverage assessment, queries, attribution audit, and reconciliation. |
| `netscope-collector` | Embedded traffic collector lifecycle, Linux/macOS interface counter adapters, optional read-only Linux nftables counter adapter, and the vendor-neutral router adapter framework. |
| `netscope-monitoring` | Device monitoring state machine, network health probes/assessment/quality classification, Sentinel rules and engine, and in-process event contracts. |
| `netscope-storage` | SQLite initialization, path resolution, and repositories for devices, health history, diagnostics, and traffic data. |
| `netscope-discovery` | System discovery I/O, runtime composition, runtime manager, in-process event hub, and platform-specific health probes. |
| `netscope-api` | Spring Boot REST/SSE layer, security/CORS policy, API DTOs, and system management endpoints. |

Direct internal dependencies are shown in the root [README](../README.md#architecture). `netscope-traffic` has no compile-time internal module dependency; `netscope-collector` depends on `netscope-traffic`; `netscope-storage` depends on `core`, `monitoring`, and `traffic`; and `netscope-discovery` composes all backend modules.

## Startup composition

`NetScopeRuntimeFactory.start(...)` performs the following before returning a runtime:

1. Discovers network interfaces, then resolves the default gateway. Discovery failures are logged and startup continues with empty/absent snapshots where possible.
2. Resolves the SQLite database path, initializes the additive schema, and constructs device, health, diagnostic, and traffic repositories.
3. Runs ARP-cache discovery and registers observations in the device registry. If a gateway and usable subnet are present, runs the active subnet scan and registers responsive hosts.
4. Loads health configuration and performs the initial network health check synchronously, attempting to persist it. The scheduler is not started yet.
5. Loads Sentinel configuration and, when enabled, attempts to load the latest persisted diagnostic report for the console summary.
6. Loads traffic collector configuration. If `netscope.traffic.domains` is present, replaces stored measurement domains; creates traffic query, coverage, accounting, audit, and reconciliation services. If the collector is enabled, registers discovered-device bindings and explicit nftables device bindings, creates platform adapters, and starts collection.
7. Creates the in-process event hub and `NetworkMonitoringService`, wires Sentinel to completed monitoring cycles when enabled, and starts device monitoring.
8. Starts the recurring network health scheduler.

The API serves requests through a `NetScopeRuntimeManager` that owns the replaceable runtime graph. The console entry point closes its runtime with a JVM shutdown hook. Partial startup failures close already-created resources in traffic collector, device monitoring, network health runtime, and event hub order.

## Scheduling and threads

| Work | Scheduler/thread | Default cadence and trigger | Details |
| --- | --- | --- | --- |
| Traffic collection | `netscope-traffic-collector` single-thread daemon scheduler | Starts immediately, then fixed delay after each cycle; default interval `2s` | Serial cycles; adapter failures become source health. See [Traffic intelligence](TRAFFIC_INTELLIGENCE.md). |
| Device monitoring | `netscope-monitoring` single-thread scheduler | Starts immediately, then fixed delay; default interval `30s` | Probes registered devices serially and publishes actual status transitions. |
| Sentinel diagnostics | No separate scheduler; runs on the monitoring thread after a completed cycle | After the first cycle and then only when at least one device status changed | At most once per cycle; health checks do not trigger it. See [Network monitoring and Sentinel](NETWORK_MONITORING.md). |
| Network health | `netscope-health` single-thread scheduler | Initial check at startup, then fixed delay of one full interval; default `10s` | Non-overlapping cycles; failed assessment/persistence is isolated and later cycles continue. See [Internet and network health](INTERNET_HEALTH.md). |

The three schedulers are independent, so a slow health, monitoring, or traffic cycle does not directly block the others. Each scheduler catches/handles cycle failures so later cycles continue.

## Persistence

One SQLite database is shared by all repositories. `DatabasePathResolver` resolves the path in this order:

1. Java system property `netscope.database.path`
2. Environment variable `NETSCOPE_DATABASE_PATH`
3. `data/netscope.db` relative to the process working directory

Blank values are ignored, and parent directories are created. Existing databases are kept and schema changes are additive.

| Data | Persistence behavior |
| --- | --- |
| Device registry | Device identity, addresses, hosts/interfaces, discovery sources, first/last seen, and observations. |
| Health history | Each persisted assessment appends a snapshot, component measurements, assessment conditions, and evidence in a transaction. Latest API response falls back to the startup report when no stored snapshot exists. |
| Diagnostic history | Persisted Sentinel reports, findings, and evidence in one transaction. Only persisted reports are published as live events. |
| Traffic data | Source state/health, raw interval measurements (pruned by retention), checkpoints, hourly UTC rollups, attribution decisions, source-selection decisions, measurement domains, and bindings. |

Device monitoring status and consecutive-failure counts are in memory and reset to `UNKNOWN` when a runtime starts. Health and diagnostic latest/history behavior, limits, and missing-resource responses are documented in [REST API and deployment](API.md#read-endpoints).

## Shutdown and cleanup

Closing a runtime stops components in this order:

1. Traffic collector
2. Device monitoring
3. Network health runtime
4. Event hub

Schedulers wait briefly (5 seconds) for in-flight work, then interrupt if needed. The network health scheduler delays closing the DNS probe until any blocked active assessment has actually finished, rather than closing the probe while it may still be in use. If an initial startup fails, resources created earlier are closed in the same overall order with the event hub last.

## Runtime management

`NetScopeRuntimeManager` owns the current runtime and exposes system-management operations to the API:

- **Restart** acquires a non-blocking operation lock, marks the runtime `RESTARTING`, closes the current runtime, starts a replacement against the same database, and returns the runtime to `RUNNING`. Stored data is preserved. It does not restart the operating-system process or JVM.
- **Reset all data** requires the exact confirmation string `RESET`. It marks the runtime `RESETTING`, closes the current runtime, deletes the configured SQLite database plus its `-wal` and `-shm` sidecars, initializes a fresh database, and starts a replacement runtime. Application configuration and credentials are untouched.
- Concurrent management operations are rejected as busy (`409 MANAGEMENT_IN_PROGRESS`). Shutdown or an unavailable runtime produces `503 RUNTIME_UNAVAILABLE`. Invalid reset confirmation produces `400 INVALID_REQUEST`.
- If an operation fails, status becomes `ERROR` with a safe detail message, the replacement/partial runtime is closed where possible, and callers receive `503 RUNTIME_UNAVAILABLE`. The manager preserves `lastSuccessfulStartupAt` in management status so the last successful start remains visible after failures.

The API mapping, response fields, frontend confirmations, and error handling are documented in [REST API and deployment](API.md#system-management) and [frontend/README.md](../frontend/README.md#system-management).
