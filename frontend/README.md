# NetScope dashboard

Standalone React + TypeScript dashboard for NetScope. It reads the `/api/v1` endpoints, subscribes to the local-mode server-sent event stream for live device/Sentinel updates, and presents network overview, device inventory, network health, traffic intelligence, Sentinel diagnostics, persisted history, and system management. The only mutating requests it sends are the system-management restart and reset `POST` calls.

## Stack

- React 19, TypeScript, Vite
- React Router (client-side routes, lazy-loaded pages, diagnostic report detail, and a real 404 page)
- TanStack Query for fetching, caching, cancellation, polling, and retry policy
- Native browser `EventSource` for the shared `GET /api/v1/events` live stream (no SSE library)
- Recharts for health and traffic charts (lazy chart chunks)
- Lucide React icons
- Custom responsive CSS in `src/styles/index.css` (Tailwind tooling is installed, but dashboard styling is custom CSS)
- Vitest, Testing Library, and jsdom for mocked-API unit/component tests
- Playwright and `@axe-core/playwright` for mocked-API browser tests and accessibility checks

Backend business logic is not duplicated in the frontend. There is no login form or remote-deployment implementation here.

## Run locally

Start the API from the repository root:

```sh
mvn clean install
mvn -pl netscope-api spring-boot:run
```

Start the dashboard in another terminal:

```sh
cd frontend
npm install
npm run dev
```

Open `http://127.0.0.1:5173`. The Vite dev server binds `127.0.0.1:5173` and proxies `/api` to `http://127.0.0.1:8080`, including the streaming `/api/v1/events` response.

`.env.example` documents `VITE_API_BASE_URL`. It defaults to `/api/v1`; set it to an absolute API base URL only when that API permits the dashboard origin. The live stream URL is `${apiBaseUrl}/events` (default `/api/v1/events`). Never put credentials or secrets in frontend environment variables.

Live updates require the default local-mode backend, where `/api/v1/events` is available without authentication on the loopback listener. In remote mode (`netscope.api.remote-access-enabled=true`), the stream endpoint is disabled (unauthenticated `401`, authenticated `403 EVENT_STREAM_UNAVAILABLE`) because native `EventSource` cannot send HTTP Basic credentials. The dashboard then does not receive live updates and relies on REST polling/refetching without weakening authentication; the live indicator reflects the browser's EventSource error state (`Reconnecting` while it retries, or `Disconnected` if the browser closes the stream).

## Routes

| Route | Page | Data source |
| --- | --- | --- |
| `/` | Network overview | Shared system, network path, devices, health, and diagnostics endpoints |
| `/devices` | Devices inventory | `GET /api/v1/devices` |
| `/health` | Network health | `GET /api/v1/health` and `GET /api/v1/health/history?limit=20` |
| `/traffic` | Traffic intelligence | Traffic summary, rates, device usage, history, sources, coverage, reconciliation, comparison, confidence, and audit endpoints |
| `/sentinel` | Sentinel latest and recent reports | `GET /api/v1/diagnostics` and `GET /api/v1/diagnostics/history?limit=20` |
| `/sentinel/:reportId` | Diagnostic report detail | `GET /api/v1/diagnostics/{id}` |
| `/history` | Combined health and diagnostic history | History endpoints with the selected `limit`; optional URL `limit` and `tab` parameters |
| `/settings` | System Management | `GET /system/management/status`; `POST /system/management/restart` and reset with confirmation |
| `*` | Not found page | None |

The sidebar includes Overview, Devices, Network Health, Traffic, Sentinel, History, and Settings. It keeps Sentinel active on `/sentinel/:reportId`; the layout heading shows `Diagnostic report` for detail routes and `Page not found` for unknown routes. The `/settings` route heading is `Settings` with the existing subtitle `Dashboard connection preferences.`; the page content is the System Management panel described below.

All pages except the not-found page are lazy-loaded route chunks (`src/app/router.tsx`). `DashboardLayout` wraps the routed outlet in a `Suspense` boundary with an accessible `Loading page…` status fallback. The not-found page remains in the main bundle. The topbar Refresh button refetches all active queries.

## Overview

- Shares the hero, metric cards, network path, and activity panels through the TanStack Query cache so opening the dashboard does not duplicate requests.
- Recent activity links directly to `/sentinel/:reportId`, alongside links to “All findings”, “View history”, “Open network health”, “Device inventory”, and “Health details”.
- Panels load and fail independently: health metrics stay visible while latency history is loading or failed, and diagnostics/history panels each show partial warnings and retry actions.
- A failed health request is distinct from missing data: the hero shows `Health data unavailable` and metric cards show `Unavailable` with helper `Health request failed`; a persisted snapshot lacking a measurement shows `Not reported` / `Not included in this snapshot`; and a `404` meaning no snapshot exists yet shows `No health snapshot yet`. Network path rows distinguish pending and failed interface/gateway/subnet requests.
- If a refresh fails while cached data exists, cached values remain visible with a partial warning. Hero snapshot age updates on a client-side timer.

## Devices

- Summary cards count total, online, suspected offline, offline, and unknown devices from `monitoringStatus`; `UNKNOWN` and unrecognised values count as unknown.
- Inventory shows hostname, UUID, IP addresses, MAC address, interface, discovery sources, first seen, last observed, monitoring status, and last monitoring evaluation time when present.
- Search matches hostname, IP address, MAC address, and UUID. Status and discovery-source filters are derived from returned data. Hostname, IP, status, and last-observed columns are sortable.
- An expandable accessible detail panel shows the complete returned record; optional fields display `Not reported`.
- There is no device-detail API endpoint, so the page does not link to a fake detail page or fetch invented monitoring history.

## Network health

- Shows the latest persisted snapshot (or the backend's startup-report fallback): overall assessment, gateway/external/DNS statuses, quality classification, quality findings, assessment conditions, contributing measurements, and timestamps.
- Measurement cards show latency min/avg/max/sample count and packet-loss percentage/failed/successful probe counts when available. External latency is labelled **External TCP connect latency** (port 443 connection establishment, not ICMP RTT), and external packet loss is labelled **External packet-loss diagnostic** because it is a separate reachability diagnostic that may be unavailable when no reachability responses are observed.
- Gateway, external, and DNS information panels expose targets, timestamps, query counts, resolution latency, and failed hostnames. External panel text explains the TCP connect latency versus ICMP diagnostic distinction. Missing optional measurements render explicit empty cards rather than synthesized values.
- **Live freshness:** the latest health query polls `/health` every 5 seconds (`refetchInterval: 5_000`) with a 2-second stale time. Snapshot age is shown against the current time and refreshed by a lightweight client-side timer (`useSnapshotFreshness` + `SnapshotFreshness`), scheduled only for the next age or staleness boundary and cleaned up on unmount.
- Snapshots are marked `Stale` only when older than `HEALTH_STALE_AFTER_MS` (5 minutes; exactly 5 minutes is not stale). The warning explains the age, threshold, and that backend health checks default to every 10 seconds, while device presence monitoring is separate (about 30 seconds).
- **Charts and data tables:** Recharts lines use only persisted history snapshots (newest-first API data plotted chronologically). Latency and packet-loss charts omit snapshots with no measurement for that chart and do not connect across missing values; series use text descriptions and solid/dashed styles, not color alone. Labelled `Chart data tables` list the same plotted snapshots oldest→newest with full timestamps and values, marking an absent gateway or external value within a plotted snapshot as `Not measured`; snapshots with no measurement for a chart are omitted from that chart and its table. Charts expose accessible names/descriptions.

## Sentinel

- Shows the latest report timestamp, summary, finding count, and counts for `CRITICAL`, `WARNING`, and `INFO`.
- Each finding card shows title, severity, confidence, category, explanation, recommended next action, and supporting evidence (source, observation, timestamp). Missing optional evidence shows an explicit empty message.
- Severity and confidence use distinct styling plus text labels.
- A `404` from the latest-report endpoint is shown as `No diagnostic report available` with a note that no report has been persisted yet, not as an API failure. Empty findings and API-unavailable states are separate.
- Report detail routes validate the ID client-side, fetch `/diagnostics/{id}` once, and distinguish loading, missing report (`404`), invalid ID, and request failure. Diagnostic rules are not reimplemented in the frontend.
- The latest-report panel and recent-report list show a partial warning if a refresh fails while cached reports remain visible.

## History

- Combines persisted health snapshots and Sentinel reports newest first, with timestamps, health status/quality/gateway status, and finding counts/highest severity.
- A “Records per endpoint” selector offers 10, 20 (default), 50, and 100. The value is sent as `limit`, included in query keys, and shown in the API summary.
- Tabs filter already retrieved records between All history, Health history, and Diagnostic history. Both queries are fetched once per limit regardless of tab, so switching tabs does not duplicate requests.
- URL state: `limit` and `tab` sync to `?limit=50&tab=health` (`tab=health|diagnostics`; default `all` and limit `20` are omitted). Reload/share restores state, and back/forward restores previous tab/limit from cache without extra requests. Tabs support roving focus and Arrow/Home/End keys.
- Invalid URL limits clamp to 1–100; valid non-preset limits (for example `limit=37`) are preserved and offered. Invalid tabs fall back to All history.
- Fewer returned records than the selected limit is stated explicitly. Empty tabs have their own empty states.
- This is client-side filtering of bounded API results. The API has newest-first history (`limit` 1–100, default 20) without date ranges, arbitrary pagination, or total counts.

## Traffic

The `/traffic` page is read-only and starts with a limitation note: traffic values come only from configured sources; host interface counters describe the collector machine, not every LAN device; per-device values require a reliable source and binding; ARP, ping, and monitoring never fabricate usage.

- **Current rates** — scope cards from `/traffic/rates` show measured host, network-total, and per-device rates or an explicit `UNSUPPORTED` detail, with stale markers.
- **Traffic summaries** — Today, This week, and This month cards separately show Host traffic, Per-device, Network total, and Unattributed totals using UTC calendar windows. `MEASURED`, `UNSUPPORTED`, `UNATTRIBUTED`, and `STALE` badges remain distinct.
- **Historical comparisons** — day/week/month cards compare the current window with the previous equivalent window, falling back from `NETWORK_TOTAL` to `HOST_TRAFFIC`/first scope and showing unavailable detail when either window lacks data.
- **Attribution confidence** — a pie chart and list show measured volume by existing confidence category, including `UNATTRIBUTED` and unavailable/empty states.
- **Per-device historical usage** — selects a device from the current top per-device ranking and a period (Today/This week/This month), then shows usage totals and a daily history chart; devices without measurements are not invented.
- **Decision audit history** — paged attribution decisions and domain-filtered source-selection decisions, with a source-selection detail lookup. The UI pages with size 10 and keeps a stable `snapshotAt` for each audit list.
- **Device ranking** — period (Today/This week/This month), sort (Total/Upload/Download bytes), and a fixed limit of 10. Only devices with actual per-device accounting intervals appear; the empty state explains that host interface counters cannot identify devices.
- **Unattributed traffic** — shows measured unassigned bytes and interval count; unmatched traffic stays explicit and is never assigned to an arbitrary device.
- **Traffic history** — hourly UTC rollups for the last 24 hours as a chart and table; absent buckets are gaps, not zero-filled values.
- **Traffic sources** — source cards show health status, detail, per-device/directional/privilege capabilities, last attempt, and last success or `never`.
- **Network measurement coverage** — capability and coverage status, configured domains, gaps, and overlapping sources. Overlaps remain visible with a note that both sources stay visible and totals are not automatically combined.
- **Traffic reconciliation** — shows aggregate, device-attributed, and unattributed totals, measured coverage, sources, and detail when comparable; otherwise an explicit “Reconciliation unavailable” empty state with the API detail.

Each panel loads/errors independently with its own retry action. Traffic history and rates poll while other views refresh less often (see the polling table below).

## System management

The `/settings` page contains the **System Management** panel (`Backend lifecycle and persistent data`), not a connection-preferences form. Configuration remains environment/Java-property based.

- **Status display** — polls `GET /api/v1/system/management/status` every 3 seconds with a 2-second stale time and normal retry policy. Cards show Backend status and Collector status; a separate line shows Last successful startup (`Not available` when absent). Initial loading shows `Loading system management status`; an initial status failure shows `System status unavailable` with Retry.
- **Status detail and busy state** — a status region shows `Applying system-management operation…` while a mutation is pending, otherwise the latest mutation result detail or current status detail.
- **Restart** — the Restart button opens a confirmation dialog titled “Restart the NetScope backend?”, explaining that stored data is preserved but the API will be briefly unavailable. “Confirm restart” sends `POST /api/v1/system/management/restart` with no body. This restarts the in-process runtime, not the operating-system process.
- **Reset all data** — the danger button opens “Reset all NetScope data?”, warning that stored data is permanently deleted. The user must type exactly `RESET` in the “Reset confirmation” field; “Confirm reset” stays disabled until the value matches exactly. Submitting sends `POST /api/v1/system/management/reset` with `{"confirmation":"RESET"}`. The panel text states that configuration and credentials are not changed.
- **Dialogs and pending state** — dialogs use `role="dialog"`, `aria-modal="true"`, and the heading as their accessible name. While either mutation is pending, both page action buttons and the dialog Cancel/confirm buttons are disabled and the confirm button text is `Working…`; Cancel cannot close a pending dialog.
- **Success handling** — a successful restart/reset response is written directly into the shared management-status query cache (`setQueryData`), so the returned RUNNING state and detail appear immediately without waiting for the next poll. The confirmation dialog remains open until cancelled.
- **Failure handling** — a failed mutation shows the accessible alert “The operation could not be completed. The backend may still be recovering; check the status again.”, invalidates the management-status query, and triggers a refetch so recovered/error state becomes visible. This applies to both restart and reset errors.

## Real-time updates (SSE)

The dashboard opens `GET /api/v1/events` so device transitions and newly persisted Sentinel reports appear without a page reload. The stream URL uses the same `apiBaseUrl` as REST requests and is never fetched with `apiGet()`.

- **Single shared connection:** `NetScopeEventsProvider` sits under `QueryClientProvider` in `AppProviders` and owns one browser `EventSource` per mounted application. It registers listeners once, removes them and closes the connection on unmount, and handles React StrictMode's discarded development mount.
- **Events consumed:** named frames `device.status.changed`, `sentinel.report.published`, and `resync.required`. Each frame's `data` is parsed as the versioned JSON envelope (`version: 1`); malformed JSON, unknown event types, mismatched envelopes, and unsupported versions are ignored without closing the stream. Connected/heartbeat comments produce no UI notifications.
- **Query invalidation:** `device.status.changed` invalidates `['devices']`. `sentinel.report.published` invalidates the latest diagnostic report and all diagnostic history limits while leaving immutable report detail queries untouched. `resync.required` invalidates every cached query and refetches active queries from authoritative REST resources.
- **Connection recovery:** every successful open or native reconnect invalidates the event-driven queries (devices, latest diagnostics, diagnostic history) to recover changes missed while the stream was down. The browser sends `Last-Event-ID` on reconnect; if the backend cannot replay it, `resync.required` triggers a full refresh.
- **Bounded coalescing:** invalidations are batched in a 150 ms window anchored to the first event in a burst. Rapid bursts cause at most one devices refetch and one diagnostics refresh per window; later events start a new bounded window, so bursts never postpone refresh indefinitely.
- **Reconnection and fallback:** no manual retry loop is used; native `EventSource` handles transient disconnects and runtime restarts. REST polling and stale-time refetching remain usable when the stream is unavailable, including the 30-second `/system` status poll, 3-second system-management poll, 5-second `/health` poll, and traffic polls.
- **Connection indicator:** a compact accessible chip in the topbar (`role="status"`, polite live region) shows Connecting, Connected, Reconnecting, or Disconnected for the SSE transport only. It is separate from the REST “API connected/unavailable” indicator. Health updates arrive through REST polling, not SSE.
- **Remote-mode limitation:** with `netscope.api.remote-access-enabled=true`, `GET /api/v1/events` is unavailable (`401` unauthenticated, `403 EVENT_STREAM_UNAVAILABLE` authenticated). The dashboard never reports Connected and continues with REST polling; the indicator shows Reconnecting while the browser retries or Disconnected if the browser closes the stream. No authentication is bypassed and no credentials are added to frontend configuration.
- **Known limitations:** only actual device status transitions and successfully persisted Sentinel reports are published; health checks and runtime lifecycle are not pushed as events, and the client does not synthesize full state from partial event payloads. Reverse proxies must not buffer or compress `/api/v1/events`.

## Polling and refresh behavior

TanStack Query defaults are `staleTime: 20s`, `gcTime: 5 minutes`, `refetchOnWindowFocus: false`, and one retry for non-4xx failures; `systemQuery` disables retries. Component query options override these as follows:

| Data | Poll interval | Stale time |
| --- | --- | --- |
| System status (`/system`) | 30 s | 10 s |
| System management status | 3 s | 2 s |
| Latest health (`/health`) | 5 s | 2 s |
| Current traffic rates | 2 s | 1 s |
| Traffic summaries, device ranking, unattributed, sources, reconciliation | 30 s | 15 s |
| Traffic coverage | 30 s | 10 s |
| Traffic history (hourly and selected-device daily) | 60 s | 30 s |
| Interfaces, gateway, subnet, devices, health history, diagnostics latest/history, diagnostic detail | no interval | 20 s |
| Traffic comparison, confidence distribution, per-device usage, audit pages/details | no interval | 30 s (per-device usage: 15 s) |

SSE invalidation refreshes devices and diagnostic data independently of their timers. The topbar Refresh button refetches active queries immediately.

## Navigation and layout

- Desktop (> 960px) keeps the collapsible `<aside aria-label="Sidebar">` complementary landmark; collapse state persists across client-side route changes.
- At ≤ 960px navigation becomes a modal drawer: the trigger exposes `aria-expanded`, `aria-controls`, and `aria-haspopup="dialog"`; the open drawer uses `role="dialog"`, `aria-modal="true"`, and `aria-label="Navigation menu"`. Opening moves focus to the active navigation link, Tab/Shift+Tab are trapped, Escape closes, and focus returns to the trigger. Close button, scrim click, choosing a link, and route changes all close it.
- While the drawer is open, background content is `inert` and `aria-hidden`, body scrolling is locked, and the off-canvas drawer is hidden with `visibility: hidden`.
- A “Skip to main content” link is the first tab stop and moves focus to `<main id="main-content">` without changing the route.

## Shared frontend infrastructure

- `src/lib/api/client.ts` provides the typed GET/POST client, JSON body support, 12-second timeout, caller-cancellation safety, safe API error mapping, and invalid-success-response detection. It is not used for SSE.
- `src/lib/api/queries.ts` centralizes parameterized query keys, history/limit normalization, query factories, diagnostic detail queries, system-management status/restart/reset, traffic queries, and retry policy. Normal 4xx responses (including 404) are never retried; other failures get one retry. System status remains non-retrying.
- `src/lib/events/NetScopeEventsProvider.tsx` owns the shared `EventSource` and connection state; `src/lib/events/events.ts` validates versioned envelopes; `src/lib/events/invalidationQueue.ts` batches TanStack Query invalidations. `src/components/layout/RealtimeConnectionStatus.tsx` renders the topbar SSE indicator.
- `src/lib/utils/format.ts` centralizes timestamp formatting, snapshot age/staleness calculations, freshness timer scheduling, metric formatting, and severity ranking.
- Shared UI components cover responsive panels, cards, search/filter controls, status/severity badges, confidence indicators, evidence lists, detail panels, loading/error/empty states, finding cards, measurement cards, and confirmation dialogs. Error retry buttons announce their context.
- Typed API DTOs live in `src/types/api.ts`.

## API endpoints consumed

- **System:** `GET /system`, `GET /system/management/status`, `POST /system/management/restart`, `POST /system/management/reset` with `{"confirmation":"RESET"}`.
- **Network:** `GET /network/interfaces`, `/network/gateway`, `/network/subnet`.
- **Devices, health, Sentinel:** `GET /devices`, `/health`, `/health/history?limit=…`, `/diagnostics`, `/diagnostics/history?limit=…`, `/diagnostics/{id}`.
- **Traffic:** `GET /traffic/summary?period=…`, `/traffic/rates`, `/traffic/devices?period=…&limit=…&sort=…`, `/traffic/devices/{deviceId}/usage?period=…`, `/traffic/history?…`, `/traffic/unattributed?period=…`, `/traffic/sources`, `/traffic/coverage`, `/traffic/reconciliation`, `/traffic/comparison?period=…`, `/traffic/confidence-distribution?period=…`, `/traffic/attribution/decisions?page=…&pageSize=10&snapshotAt=…`, `/traffic/source-selection/decisions?domainId=…&page=…&pageSize=10&snapshotAt=…`, `/traffic/source-selection/decisions/{decisionId}`.
- **Live stream:** `GET /events` (`text/event-stream`), opened by native `EventSource`, not the JSON client.

Query factories normalize history limits to 1–100 (default 20) and traffic ranking limits to 1–100 (default 10). Audit pages use snapshot pagination with page size 10. There are no traffic-ingestion or configuration-editing requests.

## Backend limitations reflected in the UI

- Backend health checks run initially at startup and then on a dedicated scheduler (default every 10 seconds, `netscope.health.interval-seconds`). The dashboard polls the latest snapshot every 5 seconds with a 2-second stale time; snapshot age still grows if checks or persistence fail or the service is paused.
- Device monitoring runs on its own backend schedule (default 30 seconds), independent of health freshness. Traffic collection defaults to a separate 2-second interval.
- Sentinel runs after the first completed device-monitoring cycle and on later cycles only when a device status changed. It is not triggered by health checks.
- `/health` returns `404` only when neither a persisted snapshot nor an in-memory startup report exists; `/diagnostics` returns `404` when no persisted report exists. History endpoints return `200` with an empty collection. The dashboard treats these 404s as “nothing persisted yet”, not request failures.
- History endpoints accept only `limit` 1–100 and return newest-first results. There are no date filters, pagination cursors, total counts, or server-side sorting options.
- There is no device-detail endpoint or device-monitoring-history endpoint.
- Invalid enum/query values and malformed IDs return `400`; unknown positive diagnostic IDs, unknown devices, and missing reports return `404`.
- Traffic has no ingestion endpoint, and host interface counters cannot identify LAN devices. Per-device states stay empty or `UNSUPPORTED` unless a reliable per-device source and binding exist.
- Live events cover only device status transitions and successfully persisted Sentinel reports. Health snapshots and runtime lifecycle are not streamed; the dashboard refreshes them through REST polling/refetching and also refreshes on reconnect or resync.
- Remote mode disables the SSE endpoint; the topbar live indicator reflects transport state independently from API reachability.
- System-management restart/reset are in-process operations; reset permanently deletes persisted NetScope data and creates a new database. Neither restarts the JVM or operating-system process.

## Accessibility and responsive behavior

- Breakpoints: `1120px` (narrower desktop padding/grids), `960px` (mobile drawer replaces sidebar), `760px` (stacked inventory/chart tables and single-column layouts), and `540px` (compact spacing/typography).
- Search/filter controls and the history limit selector have labels; sortable headers expose `aria-sort`; device detail toggles expose `aria-expanded`/`aria-controls`; dialogs use `aria-modal` and labelled headings; status/error messages use live regions.
- History tabs use `tablist`/`tab`/`tabpanel` roles with roving focus and Arrow/Home/End keys. Links and buttons have visible text or accessible names.
- Status, severity, trend, and chart series are communicated with text/line style and labels, not color alone. Charts expose accessible names/descriptions and are backed by data tables.
- Visible `:focus-visible` outlines are defined for interactive controls, selects, and focusable regions; `prefers-reduced-motion` support is inherited from base styles.
- Automated axe scans run in the browser suite against every page and key UI states.

## Tests and checks

```sh
npm test          # Vitest + Testing Library (jsdom, mocked DTOs; no Java backend)
npm run test:watch
npx tsc -b        # TypeScript build check (also run by npm run build)
npm run build     # tsc -b && vite build
npm run test:e2e  # Playwright browser + axe tests against the production build, mocked API
```

Current verified counts at this revision:

- **Vitest:** 19 test files / 124 tests passing. Coverage includes system management (status display, reset confirmation gating, restart cancellation, failed-mutation status refetch), traffic (measured host rates and explicit unsupported per-device state), health freshness/labels/charts/tables, overview/device/Sentinel/history pages, SSE provider/invalidation/coalescing, query keys and polling options, routing/lazy loading, client error/timeout handling, and formatting.
- **Playwright:** `npx playwright test --list` reports 147 project-tests in 5 spec files across the desktop/tablet/mobile projects. Specs cover every route (including `/traffic` and `/settings`) at all three viewports, loading/API-unavailable/404 states, feature interactions, history URL state, snapshot freshness with a fake clock, chart alternatives, navigation/drawer behavior, route-level code splitting, live update/reconnect/resync flows, and axe accessibility scans.

### Browser suite details

- Tests run against the **production build** served by `vite preview`; every `/api/v1/**` request is intercepted and fulfilled by Playwright routes (`e2e/support/api.ts`). `EventSource` is replaced before page scripts run by a controllable in-browser mock (`e2e/support/events.ts`). These tests do not require or start the Java backend and do not replace backend integration testing.
- Viewport projects: `desktop` 1440×900, `tablet` 768×1024, and `mobile` 390×844 (`isMobile`, `hasTouch`, `deviceScaleFactor: 2`).
- Browser selection auto-detects installed Brave then Google Chrome on macOS. Set `PLAYWRIGHT_CHROMIUM_EXECUTABLE=/path/to/chrome` for another binary, or set it to an empty string (`PLAYWRIGHT_CHROMIUM_EXECUTABLE=`) to use Playwright's bundled Chromium after installing it.
- `playwright.config.ts` runs `npm run build && npm run preview -- --host 127.0.0.1 --port 4173 --strictPort` unless `PLAYWRIGHT_BASE_URL` points at an existing server, or a local server is reused outside CI. Failure screenshots/traces go under `test-results/`; the HTML report goes to `playwright-report/`.
- `npm test` and the TypeScript/build commands use mocked data and make no network calls to a Java backend.
