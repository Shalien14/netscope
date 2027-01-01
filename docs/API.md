# REST API and deployment

The `netscope-api` module exposes the NetScope runtime over JSON HTTP endpoints and a local-mode server-sent events (SSE) stream. This document lists the endpoints, system-management contract, traffic query parameters, errors, SSE behavior, and deployment settings. JSON timestamps use ISO-8601 UTC instants. Response DTOs annotated with `@JsonInclude(NON_NULL)` omit absent optional fields; `SystemManagementResponse` is not annotated and returns explicit `null` values for absent timestamps.

## Read endpoints

All read endpoints are under `/api/v1` and use `GET`.

| Endpoint | Parameters | Response and notes |
| --- | --- | --- |
| `/system` | none | `applicationName` (`NetScope`), optional `version`, `apiStatus`, `startedAt`, `serverTime`. `apiStatus` is `UP` for `RUNNING`, `OUT_OF_SERVICE` for `RESTARTING`/`RESETTING`, and `DOWN` for `STOPPED`/`ERROR`. If the runtime delegate is unavailable while a transition is in progress, the request can return `503 RUNTIME_UNAVAILABLE`. |
| `/system/management/status` | none | Current lifecycle status; see [System management](#system-management). |
| `/network/interfaces` | none | Array of startup-discovered interfaces: `name`, `displayName`, optional `macAddress`, `ipAddress`, `status` (`UP`/`DOWN`), `loopback`. Unavailable/unknown MAC values are omitted. |
| `/network/gateway` | none | Cached default gateway: `{available, ipAddress, interfaceName}`. Optional values are omitted when unavailable. |
| `/network/subnet` | none | Cached local subnet: `{available, interfaceName, localIpAddress, networkAddress, broadcastAddress, prefixLength}`. Optional values are omitted when unavailable. |
| `/devices` | none | Array sorted by device UUID string. Each item includes `id`, sorted `ipAddresses`, optional `macAddress`/`hostname`/`interfaceName`, sorted `discoverySources`, `firstSeen`, `lastObserved`, `monitoringStatus`, and optional `lastMonitoringEvaluationTime`. Missing monitoring state is `UNKNOWN`. |
| `/health` | none | Latest health snapshot and assessment. Falls back to the in-memory startup report when no persisted snapshot exists; returns `404 NOT_FOUND` if neither exists. |
| `/health/history` | `limit` default `20`, range `1`–`100` | `{limit, count, snapshots}` newest first, ordered by measured time then persisted ID descending. |
| `/diagnostics` | none | Latest persisted Sentinel report, including findings and evidence. Returns `404 NOT_FOUND` when none exists. |
| `/diagnostics/history` | `limit` default `20`, range `1`–`100` | `{limit, count, reports}` newest first, ordered by generated time then persisted ID descending. |
| `/diagnostics/{id}` | positive integer path ID | One persisted Sentinel report. Invalid/non-positive IDs return `400 INVALID_REQUEST`; unknown positive IDs return `404 NOT_FOUND`. |

`HealthResponse` contains `snapshotId` when persisted, `snapshotTimestamp`, component statuses (`overallStatus`, `gatewayStatus`, `externalConnectivityStatus`, `dnsStatus`), optional DNS/latency/packet-loss measurements, `networkQuality`, `qualityFindings`, assessment explanation/conditions/contributing measurements, and `assessedAt`. External latency is TCP connect latency, not ICMP RTT; absent optional measurements are omitted rather than synthesized. See [Internet and network health](INTERNET_HEALTH.md) for probe semantics.

There are no device-detail or device-monitoring-history endpoints, and health/diagnostic history has no date filters, pagination, or total count.

## System management

System management replaces or resets the in-process runtime; it never restarts the operating-system process or JVM.

### Endpoints

| Method and path | Request | Success response | Failure behavior |
| --- | --- | --- | --- |
| `GET /api/v1/system/management/status` | none | `200` with the current `SystemManagementResponse`. | `503 RUNTIME_UNAVAILABLE` if the runtime cannot supply a status. |
| `POST /api/v1/system/management/restart` | no body | `200` with the final `RUNNING` management status after the replacement runtime starts. Stored data is preserved. | `409 MANAGEMENT_IN_PROGRESS` if another management operation holds the lock; `503 RUNTIME_UNAVAILABLE` during shutdown or if the operation fails. |
| `POST /api/v1/system/management/reset` | required JSON body `{"confirmation":"RESET"}` | `200` with the final `RUNNING` management status after deleting the configured SQLite database (and `-wal`/`-shm` sidecars), initializing a fresh database, and starting the replacement runtime. | `400 INVALID_REQUEST` when `confirmation` is missing or not exactly `RESET`; `409 MANAGEMENT_IN_PROGRESS`; `503 RUNTIME_UNAVAILABLE` during shutdown or if reset fails. |

The reset confirmation comparison is exact and case-sensitive. A JSON body without `confirmation` (for example `{}`) reaches the null check and returns `400 INVALID_REQUEST`. A completely absent or malformed JSON body is rejected by request-body binding rather than treated as an empty confirmation; no reset occurs. The endpoint requires `Content-Type: application/json` for the reset body.

### Management response

`SystemManagementResponse` fields:

| Field | Meaning |
| --- | --- |
| `state` | `RUNNING`, `RESTARTING`, `RESETTING`, `STOPPED`, or `ERROR`. |
| `backendStatus` | Backend state: `RUNNING`, `RESTARTING`, `RESETTING`, `STOPPED`, or `ERROR`, matching `state`. |
| `collectorStatus` | `RUNNING` or `STOPPED` when the runtime is `RUNNING`; `RESTARTING` during `RESTARTING` or `RESETTING`; `STOPPED` when stopped; `ERROR` on error. |
| `startedAt` | Start time of the current runtime, or the previous runtime start while a transition is in progress when one was available; `null` for `STOPPED` and `ERROR`. |
| `lastSuccessfulStartupAt` | Most recent successful runtime start. Preserved through restart/reset transitions and failures; updated to the new start time after a successful replacement. |
| `detail` | Safe human-readable status detail. |

Exact status mapping:

| Runtime state | `state` | `backendStatus` | `collectorStatus` |
| --- | --- | --- | --- |
| Running | `RUNNING` | `RUNNING` | `RUNNING` if the collector exists, otherwise `STOPPED` |
| Restarting | `RESTARTING` | `RESTARTING` | `RESTARTING` |
| Resetting | `RESETTING` | `RESETTING` | `RESTARTING` |
| Stopped | `STOPPED` | `STOPPED` | `STOPPED` |
| Error | `ERROR` | `ERROR` | `ERROR` |

Fixed detail strings produced by the manager include `NetScope runtime is operational.`, `NetScope runtime is restarting.`, `Persistent NetScope data is being reset.`, `NetScope runtime is stopped.`, `NetScope runtime restart failed.`, and `NetScope data reset failed.` A shutdown race while cleaning up a replacement can also produce `NetScope runtime shutdown failed while cleaning up the replacement runtime.`

### Lifecycle and failure semantics

- A restart acquires the operation lock, records `RESTARTING`, closes the previous runtime, starts a replacement against the same database path, and records `RUNNING`. Devices are rediscovered/loaded and in-memory monitoring state begins again; persisted measurements and history remain.
- A reset acquires the operation lock, records `RESETTING`, closes the previous runtime, deletes the configured SQLite database and its `-wal`/`-shm` sidecars, initializes a new database, and starts a replacement runtime. It does not change application configuration, credentials, or unrelated files.
- Concurrent management operations are rejected as busy with `409 MANAGEMENT_IN_PROGRESS`; the request that holds the lock runs synchronously and returns only when it finishes.
- A failed operation closes the replacement or partial runtime where possible, sets state `ERROR` with a safe detail, preserves `lastSuccessfulStartupAt`, and returns `503 RUNTIME_UNAVAILABLE`. Status polling can still expose the `ERROR` state and detail.
- Once shutdown begins, management operations and runtime-delegating endpoints fail with `503 RUNTIME_UNAVAILABLE`.
- The SSE event hub is recreated with the replacement runtime. Existing stream subscriptions terminate when the old hub closes; a reconnecting client with an old cursor can receive `resync.required` on the new hub.

## Traffic endpoints

Traffic endpoints are read-only. There is no ingestion, edit, or delete endpoint; measurements come only from the embedded collector or trusted in-process accounting. See [Traffic intelligence](TRAFFIC_INTELLIGENCE.md) for accounting and domain semantics.

| Endpoint under `/api/v1/traffic` | Parameters | Response and behavior |
| --- | --- | --- |
| `GET /summary` | `period` default `day`; `day`, `week`, `month`, `total` | Totals for `hostTraffic`, `networkTotal`, `perDevice`, and `unattributed`, each with `valueKind`, nullable upload/download bytes, measurement count, last measured time, `stale`, and detail. Scopes are kept separate. |
| `GET /comparison` | `period` default `day`; `day`, `week`, `month` only | Current elapsed window versus the preceding equivalent window, with `timezone`, both windows, and per-scope availability, totals, differences, percentage changes, and detail. `total` is rejected with `400`. |
| `GET /confidence-distribution` | `period` default `day`; `day`, `week`, `month` only | Attribution-confidence buckets for measured volume, with `available`, `availability`, detail, and bucket totals. `total` is rejected with `400`. |
| `GET /rates` | none | `staleAfterSeconds`, scope-level rate cards (`HOST_TRAFFIC`, `NETWORK_TOTAL`, `DEVICE_ACCOUNTING`), and entity rates with source, entity, scope, confidence, upload/download bytes-per-second, interval bounds, duration, computed time, and stale flag. Absent data is `UNSUPPORTED`, not zero. |
| `GET /devices` | `period` default `day` (`day`, `week`, `month`, `total`); `limit` default `10`, range `1`–`100`; `sort` default `total`, values `total`, `upload`, `download` | Devices with actual per-device measurements, ranked by the requested sort. Devices without measurements are omitted. |
| `GET /devices/{deviceId}/usage` | Path `deviceId` UUID; `period` default `day` (`day`, `week`, `month`, `total`) | Usage for one known device. Invalid UUID or period returns `400`; a valid but unregistered device returns `404`. Returns explicit `UNSUPPORTED` detail when no per-device source exists. |
| `GET /history` | `from`, `to` optional ISO-8601 instants; `resolution` default `hour` (`hour`/`day`); `deviceId` optional UUID | Hourly or daily history from UTC hourly rollups. `to` defaults to now; `from` defaults to 24 hours before `to` for hourly or 30 days before `to` for daily. `from` must be earlier than `to`; maximum span is 31 days for hourly and 366 days for daily. The response window is floored/expanded to whole UTC buckets. Absent buckets are gaps. |
| `GET /unattributed` | `period` default `day` (`day`, `week`, `month`, `total`) | Measured unattributed upload/download bytes, measurement count, stale flag, detail, and breakdowns `byReason` and `bySource`. |
| `GET /sources` | none | Registered traffic sources with type, scope, display metadata, capabilities, latest health, and first/last seen times. |
| `GET /coverage` | none | `assessedAt`, `capabilityStatus`, `coverageStatus`, configured measurement domains, `gaps`, and `overlaps`. |
| `GET /attribution/decisions` | Simple mode: `limit` default `100`, range `1`–`1000`. Paged mode: any of `page` (default `1`), `pageSize` (default `100`, range `1`–`100`), or `snapshotAt` (default now, ISO instant) | Simple mode returns a bare JSON array. If any paged parameter is present, returns `{items, page, pageSize, hasMore, snapshotAt}`; `limit` is ignored in paged mode. `snapshotAt` must not be in the future. |
| `GET /attribution/decisions/{measurementKey}` | Path `measurementKey` | One persisted attribution decision, or `404 NOT_FOUND`. Evidence text is redacted for sensitive patterns. |
| `GET /source-selection/decisions` | `domainId` required; same simple/paged parameters as attribution decisions | Simple mode returns a bare array for the domain; paged mode returns the audit page object. |
| `GET /source-selection/decisions/{decisionId}` | Path positive integer `decisionId` | One source-selection decision including its persisted `decisionId`; non-positive/non-integer returns `400`, unknown returns `404`. |
| `GET /reconciliation` | `domainId` optional; `from`/`to` optional ISO instants | Compares one compatible `NETWORK_TOTAL` domain with one matching `DEVICE_ACCOUNTING` domain. `to` defaults to now and must not be in the future; `from` defaults to 24 hours before `to` and must be earlier than `to`. Incompatible or ambiguous domains return `200` with `comparable=false` and a detail; valid identical domains with measurements return aggregate, attributed, unattributed, differences, optional measured coverage, and source IDs. |

### Parameter and validation notes

- `period`, `sort`, and `resolution` are matched case-insensitively after trimming. A missing or blank value for a defaulted enum parameter falls back to its default; an unknown value returns `400 INVALID_REQUEST`.
- Device-ranking `limit` must parse as an integer in `1`–`100`; the default is `10`. Audit simple-mode `limit` must parse as an integer in `1`–`1000`.
- Audit `page` must be at least `1`; `pageSize` must be `1`–`100`; `snapshotAt` must parse as an ISO-8601 instant and must not be later than the current time. `hasMore` is computed from a `pageSize + 1` query and returned items are capped at `pageSize`.
- History and reconciliation `from`/`to` values must parse as ISO-8601 instants (`Instant.parse`). Device history with a `deviceId` requires a registered device; unknown devices return `404`, malformed UUIDs return `400`.
- History selects `DEVICE` scope when `deviceId` is supplied; otherwise it selects `NETWORK_TOTAL` if any network-total source is registered, else `HOST_TRAFFIC`.
- Incompatible reconciliation domains are a successful `200` response with `comparable=false`, not an error. The service reports `uploadDifference`/`downloadDifference` as aggregate minus assigned totals and never redistributes unattributed bytes.
- `GET /traffic/summary`, `/traffic/unattributed`, and `/traffic/devices` accept `total`; comparison and confidence distribution do not. `total` summaries use the window from the Unix epoch through now; day/week/month windows are UTC calendar windows.
- Invalid query values and unknown paths return the JSON error envelope below; unsupported methods return `405`.

## Server-sent events

`GET /api/v1/events` produces `text/event-stream`. It is available only when `netscope.api.remote-access-enabled` is `false` (the default). The controller sets `Cache-Control: no-cache` and `X-Accel-Buffering: no`.

### Framing and replay

- On subscribe, the server sends `:connected` as the first comment, then events in order.
- Named events use standard SSE `id`, `event`, and `data` fields. The `id` is the hub sequence number; `data` is a JSON envelope: `{version, type, sequence, eventId, occurredAt, payload}` with `version: 1`.
- A connection without `Last-Event-ID` receives only events published after subscribing.
- `Last-Event-ID` must be a non-negative integer; an invalid value returns `400 INVALID_REQUEST` in local mode.
- The in-process hub retains the latest 256 events by default. A valid cursor replays retained events after that sequence before live delivery, preserving order without gaps or duplicates.
- If the cursor is newer than the hub's latest sequence or older than the retained history, the server first sends a `resync.required` event with the latest sequence as its ID and payload `{reason: "REPLAY_UNAVAILABLE", requestedLastEventId, oldestRetainedSequence, latestSequence}`, then continues with new live events. Clients should discard event-derived state and refetch REST resources.
- The server emits `:heartbeat` comments on the configured heartbeat interval (default 15 seconds) while a connection is open. Comments are not events and are ignored by the event parser.
- Connections time out after the configured SSE timeout (default 30 minutes), after which the browser `EventSource` reconnects using `Last-Event-ID`.

Named event payloads:

| Event | Payload |
| --- | --- |
| `device.status.changed` | `{deviceId, previousStatus, currentStatus, consecutiveFailures, evaluatedAt}` for actual device status transitions. |
| `sentinel.report.published` | `{reportId, findingCount}` for a Sentinel report only after it is successfully persisted. |
| `resync.required` | `{reason, requestedLastEventId, oldestRetainedSequence, latestSequence}` when replay is unavailable. |

Health snapshots and runtime-lifecycle state are not pushed over SSE. They are obtained through REST polling/refetching.

### Delivery limits and availability

- A single shared delivery executor (default 4 threads, queue 256) drains per-connection outbound queues (default 64 messages each); a shared heartbeat task schedules heartbeats through the same executor. There is no scheduler per connection.
- The hub keeps a bounded pending buffer per subscriber (64 live events by default) and disconnects slow subscribers that fall behind. A non-reading client can be terminated; reconnecting resumes via replay or a `resync.required`.
- In remote mode, an unauthenticated request receives `401` with a Basic challenge; an authenticated request receives `403` JSON with code `EVENT_STREAM_UNAVAILABLE` because native `EventSource` cannot attach HTTP Basic credentials safely. The cursor is not evaluated in remote mode.
- In local mode, a closed/unavailable hub or service returns `503` with code `EVENT_STREAM_UNAVAILABLE`.
- A runtime restart/reset closes the old hub, which terminates existing SSE connections. The replacement runtime has a new hub and event sequence.

## Errors

Application errors use:

```json
{
  "code": "INVALID_REQUEST",
  "message": "The request is invalid.",
  "timestamp": "2027-01-01T12:00:00Z"
}
```

The handler returns fixed safe messages and does not expose internal exception details.

| HTTP status | `code` | Cause |
| --- | --- | --- |
| `400` | `INVALID_REQUEST` | Invalid `IllegalArgumentException` request validation: bad query/path values, history limits, invalid reset confirmation, invalid `Last-Event-ID` in local mode. |
| `401` | — | Remote mode HTTP Basic authentication missing or invalid, and unauthenticated open SSE in remote mode. Handled by Spring Security with a Basic challenge rather than the API error handler. |
| `403` | `EVENT_STREAM_UNAVAILABLE` | Authenticated request to `/events` in remote mode. Other security/CORS denials are handled by Spring Security/CORS and may not use this JSON envelope. |
| `404` | `NOT_FOUND` | Missing resource, health/diagnostic report, device, attribution/source-selection decision, or unknown route. |
| `405` | `METHOD_NOT_ALLOWED` | HTTP method not mapped for an existing path. |
| `409` | `MANAGEMENT_IN_PROGRESS` | Another system-management operation is already running. |
| `500` | `INTERNAL_ERROR` | Unexpected server failure, logged server-side; the client receives `An unexpected error occurred.` |
| `503` | `RUNTIME_UNAVAILABLE` | Management/runtime failure, shutdown, or unavailable runtime delegate. |
| `503` | `EVENT_STREAM_UNAVAILABLE` | Event hub/service is closed or unavailable in local mode. |

## Security, deployment, and API settings

### Local versus remote mode

- The default listener is `127.0.0.1:8080`. Local mode permits all requests without authentication and disables CORS origins by default. It is intended for loopback use.
- Binding to a non-loopback address requires all of: `netscope.api.remote-access-enabled=true`, `server.ssl.enabled=true`, and non-blank `netscope.api.username` and `netscope.api.password`. The deployment guard fails startup otherwise.
- Remote mode requires HTTP Basic authentication on every request except `OPTIONS`, uses stateless sessions and no CSRF token, and creates one in-memory user from the configured credentials. Provide TLS configuration through Spring Boot (`server.ssl.*`); do not expose plain HTTP remotely.
- Remote mode intentionally disables `/api/v1/events` (401 unauthenticated, 403 after authentication) because browser `EventSource` cannot send HTTP Basic credentials. The dashboard then relies on REST polling.
- System-management `POST` endpoints require authentication in remote mode. There is no separate role for destructive reset; any authenticated API user can invoke it.

### CORS

`netscope.api.cors.allowed-origins` is a comma-separated list of exact origins (default empty). Wildcards are rejected, and each origin must be an `http` or `https` scheme and host only, with no path, query, fragment, or userinfo. The policy applies to `/api/v1/**` and `/v3/api-docs/**`:

- Allowed methods: `GET`, `OPTIONS` only. `POST` management calls are not cross-origin-enabled; use a same-origin dashboard or trusted proxy.
- Allowed headers: `Accept`, `Authorization`, `Content-Type`, `Last-Event-ID`, `Cache-Control`.
- Credentials are allowed when remote mode is enabled (`Access-Control-Allow-Credentials: true`); otherwise false.
- Preflight max age is 3600 seconds. Unlisted origins are rejected (for example `403` on preflight).

### OpenAPI

- `/v3/api-docs` and `/swagger-ui/index.html` are enabled by default when `netscope.api.openapi.enabled=true` (env `NETSCOPE_API_OPENAPI_ENABLED`).
- Documentation paths are limited to `/api/v1/**`; standard 401/403/500 error responses are added to operations.
- In remote mode both endpoints require authentication. When disabled, they are unavailable (`404`).
- No Spring Boot Actuator endpoints are included.

### Configuration

| Property | Environment variable | Default | Meaning |
| --- | --- | --- | --- |
| `server.address` | `SERVER_ADDRESS` (Spring standard) | `127.0.0.1` | Listen address; non-loopback requires the remote guard conditions. |
| `server.port` | `SERVER_PORT` (Spring standard) | `8080` | HTTP(S) port. |
| `netscope.api.remote-access-enabled` | `NETSCOPE_API_REMOTE_ACCESS_ENABLED` | `false` | Enables authentication/remote guard and disables SSE. |
| `netscope.api.username` | `NETSCOPE_API_USERNAME` | empty | Remote-mode HTTP Basic username. |
| `netscope.api.password` | `NETSCOPE_API_PASSWORD` | empty | Remote-mode HTTP Basic password; never put it in frontend configuration. |
| `netscope.api.cors.allowed-origins` | `NETSCOPE_API_CORS_ALLOWED_ORIGINS` | empty | Exact comma-separated origins. |
| `netscope.api.openapi.enabled` | `NETSCOPE_API_OPENAPI_ENABLED` | `true` | Enables `/v3/api-docs` and Swagger UI. |
| `netscope.api.sse.heartbeat-interval-millis` | `NETSCOPE_API_SSE_HEARTBEAT_INTERVAL_MILLIS` | `15000` | Heartbeat comment interval. |
| `netscope.api.sse.timeout-millis` | `NETSCOPE_API_SSE_TIMEOUT_MILLIS` | `1800000` | SSE emitter timeout. |
| `netscope.api.sse.delivery-threads` | `NETSCOPE_API_SSE_DELIVERY_THREADS` | `4` | Shared SSE delivery threads. |
| `netscope.api.sse.delivery-queue-capacity` | `NETSCOPE_API_SSE_DELIVERY_QUEUE_CAPACITY` | `256` | Shared delivery executor queue size. |
| `netscope.api.sse.connection-queue-capacity` | `NETSCOPE_API_SSE_CONNECTION_QUEUE_CAPACITY` | `64` | Per-connection outbound queue size. |

## curl examples

Local mode:

```sh
curl -s http://127.0.0.1:8080/api/v1/health
curl -s http://127.0.0.1:8080/api/v1/system/management/status
curl -s -X POST http://127.0.0.1:8080/api/v1/system/management/restart
curl -s -X POST http://127.0.0.1:8080/api/v1/system/management/reset \
  -H 'Content-Type: application/json' \
  -d '{"confirmation":"RESET"}'
curl -N -H 'Accept: text/event-stream' http://127.0.0.1:8080/api/v1/events
```

Remote mode with Basic authentication over HTTPS:

```sh
curl -s -u "$NETSCOPE_API_USERNAME:$NETSCOPE_API_PASSWORD" \
  https://netscope.example:8443/api/v1/system
```

The remote SSE endpoint remains unavailable even with credentials; use REST polling.

## API limitations

- The API is read-only for monitoring, health, diagnostics, and traffic data; only system-management restart/reset mutate runtime state, and reset deletes persisted data.
- There are no traffic ingestion, configuration, credential, router-adapter, device-detail, or device-monitoring-history endpoints.
- History endpoints are bounded; traffic history has resolution-specific maximum ranges; audit pagination uses a snapshot timestamp rather than a long-lived cursor token.
- Remote mode disables live SSE for the bundled dashboard. Local mode has no authentication, so keep it bound to loopback.
- System-management restart/reset replace the runtime synchronously; they do not restart the JVM, operating system process, database server, or network hardware.
