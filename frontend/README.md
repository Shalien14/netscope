# NetScope Dashboard

Standalone React + TypeScript dashboard for NetScope. It reads the existing `/api/v1` endpoints, subscribes to the local-mode server-sent event stream for live device/Sentinel updates, and presents network overview, device inventory, network health, Sentinel diagnostics, and persisted history.

## Stack

- React 19, TypeScript, Vite
- React Router (client-side routes, including lazy-loaded pages, diagnostic report detail, and a real 404 page)
- TanStack Query for shared fetching, caching, cancellation, and retry policy
- Native browser `EventSource` for the shared `GET /api/v1/events` live stream (no extra SSE library)
- Recharts for health latency and packet-loss history (lazy-loaded chart chunks)
- Lucide React icons
- Custom responsive CSS in `src/styles/index.css` (Tailwind tooling is installed, but the dashboard styling is custom CSS)
- Vitest, Testing Library, and jsdom for deterministic mocked-API unit/component tests
- Playwright and `@axe-core/playwright` for mocked-API browser tests and automated accessibility checks

No backend business logic is duplicated in the frontend, and no authentication or remote-deployment features are added here.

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

Open `http://127.0.0.1:5173`. The Vite dev server proxies `/api` to `http://127.0.0.1:8080`, including the streaming `GET /api/v1/events` response without buffering.

`.env.example` documents `VITE_API_BASE_URL`. It defaults to `/api/v1`; set it to an absolute API base URL only when that API permits the dashboard origin. The live stream URL is `${VITE_API_BASE_URL}/events` (default `/api/v1/events`). Never put credentials or secrets in frontend environment variables.

Live updates require the default local-mode backend, where `/api/v1/events` is available without authentication on the loopback listener. When the backend runs in remote mode (`netscope.api.remote-access-enabled=true`), the endpoint is disabled (unauthenticated `401`, authenticated `403 EVENT_STREAM_UNAVAILABLE`) because native `EventSource` cannot send HTTP Basic credentials; the dashboard shows Disconnected and falls back to REST polling without weakening auth. The live stream is verified against the real local backend with a disposable database; the mocked browser suite uses a controllable in-browser `EventSource` stand-in.

## Routes

| Route | Page | Data source |
| --- | --- | --- |
| `/` | Network overview | Shared system, network path, devices, health, and diagnostics endpoints |
| `/devices` | Devices inventory | `GET /api/v1/devices` |
| `/health` | Network health | `GET /api/v1/health` and `GET /api/v1/health/history?limit=20` |
| `/sentinel` | Sentinel latest report and recent reports | `GET /api/v1/diagnostics` and `GET /api/v1/diagnostics/history?limit=20` |
| `/sentinel/:reportId` | Diagnostic report detail | `GET /api/v1/diagnostics/{id}` |
| `/history` | Combined health and diagnostic history | Health and diagnostic history endpoints with the selected `limit`; optional `limit` and `tab` query parameters |
| `/settings` | Foundation placeholder | No API (configuration is environment based) |
| `*` | Not found page | None |

The sidebar keeps Sentinel active on `/sentinel/:reportId`, and the layout heading shows `Diagnostic report` for detail routes and `Page not found` for unknown routes.

All pages except the not-found page are lazy-loaded route chunks (`src/app/router.tsx`). `DashboardLayout` wraps the routed outlet in a `Suspense` boundary with an accessible `Loading page…` status fallback. The not-found page remains in the main bundle so unknown routes render immediately.

## Feature behavior

### Overview

- Keeps the shared hero, metric cards, network path, and activity panels, all reading from the shared TanStack Query cache so opening the dashboard does not duplicate requests.
- Recent activity entries link directly to `/sentinel/:reportId` for the report they summarize, in addition to the existing “All findings”, “View history”, “Open network health”, “Device inventory”, and “Health details” links.
- Panels load and fail independently: health metrics remain visible while latency history is still loading or has failed, and the diagnostics and history panels each show their own partial warning and retry action.
- A failed health request (`Health data unavailable`, metric value `Health request failed`) is distinct from a persisted snapshot that simply lacks a measurement (`Not reported` / `Not included in this snapshot`) and from a `404` meaning no snapshot exists yet (`No health snapshot yet`). Network path rows distinguish pending and failed interface/gateway/subnet requests.
- If a refresh fails while cached data exists, the cached values stay visible with a partial warning. Snapshot age in the hero updates on a client-side timer.

### Devices

- Summary cards count total, online, suspected offline, offline, and unknown devices strictly from the returned `monitoringStatus` values. `UNKNOWN` and any unrecognised status are counted as unknown.
- The inventory shows hostname, UUID, IP addresses, MAC address, interface, discovery sources, first seen, last observed, monitoring status, and last monitoring evaluation time when present.
- Search matches hostname, IP address, MAC address, and UUID. Monitoring-status and discovery-source filters are derived from returned data. Columns for hostname, IP, status, and last observed time are sortable.
- An accessible expandable detail panel shows the complete returned device record; optional fields display `Not reported` instead of invented values.
- There is no device-detail API endpoint, so the page does not link to a fake device detail page or fetch invented monitoring history.

### Network health

- Shows the latest persisted snapshot: overall assessment, gateway/external/DNS statuses, quality classification, quality findings, assessment conditions, contributing measurements, and measurement timestamps.
- Measurement cards show latency min/avg/max/sample count and packet-loss percentage/failed/successful probe counts for gateway, external connectivity, and DNS when available. External latency is labelled **External TCP connect latency** (time to establish a TCP connection on port 443, not ICMP RTT), and external packet loss is labelled **External packet-loss diagnostic** because it is a separate reachability diagnostic that may be unavailable when no reachability responses are observed.
- Gateway, external connectivity, and DNS information panels expose targets, measurement timestamps, query counts, resolution latency, and failed hostnames. The external panel explains the TCP connect latency versus ICMP diagnostic distinction. Missing optional measurements render explicit empty cards instead of synthesized values.
- **Live snapshot freshness:** the latest health query polls `/health` every 5 seconds (`refetchInterval: 5_000`) with a 2-second stale time while preserving its existing query key and retry policy. Snapshot age is also shown against the current time and refreshed periodically by a lightweight client-side timer (`useSnapshotFreshness` + the isolated `SnapshotFreshness` leaf), scheduled only for the next age-label or staleness boundary, cleaned up on unmount, and supporting an injectable clock and threshold for deterministic tests. The recorded snapshot timestamp is always displayed in a `<time dateTime>` element.
- Snapshots are marked `Stale` only when older than the centralized threshold `HEALTH_STALE_AFTER_MS` (5 minutes / 300,000 ms; exactly 5 minutes is not stale). The warning explains the age, the threshold, and that the backend checks health continuously by default every 10 seconds, so staleness may mean checks or persistence are failing or the service is paused. Device presence monitoring (`DEVICE_MONITORING_INTERVAL_MS`, about 30 seconds) is explicitly described as separate from health snapshot freshness.
- **Charts:** Recharts lines are built only from persisted history snapshots (newest-first API data is plotted chronologically). Latency and packet-loss charts omit snapshots with no measurement and do not connect across missing values; external TCP connect latency is a solid blue line with a dashed green gateway line, and the separate external packet-loss diagnostic is a solid red line with a dashed amber gateway line (names include “(solid)”/“(dashed)”, so series are not distinguished by color alone). Each chart is a labelled `figure`/`img` with a screen-reader description and a “values are never interpolated or filled in” note.
- **Chart data tables:** an eager `Chart data tables` section renders “Latency history data” and “Packet-loss history data” tables listing every persisted snapshot oldest→newest with full `<time dateTime>` timestamps, actual gateway and external values with units, and `Not measured` for missing values. External latency is labelled as TCP connect latency and external packet loss as a separate reachability diagnostic. Each table has a caption and sits in a focusable, horizontally scrollable region (stacked card layout on narrow screens). The tables render even while the lazy chart chunk is loading.

### Sentinel

- Shows the latest report timestamp, summary, total finding count, and counts for `CRITICAL`, `WARNING`, and `INFO` findings.
- Each finding card displays title, severity, confidence, category, explanation, recommended next action, and supporting evidence (source, observation, observed timestamp). Missing optional evidence is shown as an explicit empty message.
- Severity uses distinct critical/warning/info/unknown styling and an accessible text label. Confidence uses an indicator with a text value.
- A 404 from the latest report endpoint is shown as “no report yet”, not as an API failure. Empty findings and API-unavailable states are separate.
- Report detail routes validate the ID client-side, fetch `/diagnostics/{id}` once, and distinguish loading, missing report (404), invalid ID, and request failure states. Diagnostics rules and causes are not reimplemented in the frontend.
- Recent reports in the list and sidebar show a partial warning if a refresh fails while cached reports remain visible.

### History

- Combines persisted health snapshots and Sentinel reports newest first, with timestamps, health status/quality/gateway status, and diagnostic finding counts/highest severity.
- A “Records per endpoint” selector offers 10, 20 (default), 50, and 100 records. The selection is sent to the API as the `limit` query parameter, included in every history query key, and shown in the API summary text.
- Tabs filter the already retrieved records between All history, Health history, and Diagnostic history. Both history queries are fetched once per limit regardless of tab, so switching tabs never triggers duplicate requests.
- **URL state:** `limit` and `tab` are synchronized to URL query parameters (`?limit=50&tab=health`, with `tab=health|diagnostics`; the default `all` tab and default `limit=20` are omitted for clean URLs). Reloading or sharing a URL restores the same limit and tab, and browser back/forward restores previous tab/limit states from cache without extra requests. The tablist supports roving focus with Arrow/Home/End keys.
- Invalid limits in the URL are validated and clamped to the API range 1–100; a valid non-preset limit (for example `?limit=37`) is preserved and offered in the selector. Invalid tab values fall back to All history.
- When fewer records exist than the selected limit, the UI states this explicitly (for example “Fewer records exist than the selected limit of 50, so every snapshot returned by the API is shown.”). Empty tabs have their own empty states.
- This remains client-side filtering of bounded API results only. The API exposes newest-first history (`limit` 1–100, default 20) and no date-range filters, arbitrary pagination, or total counts; the UI does not imply otherwise.
- Opening a diagnostic report detail performs the single `/diagnostics/{id}` request.

### Real-time updates (SSE)

The dashboard connects to the backend server-sent event stream (`GET /api/v1/events`) so device transitions and new Sentinel reports appear without a page reload. The stream URL is derived from the same `apiBaseUrl` configuration as REST requests and is never fetched with `apiGet()`.

- **Single shared connection:** `NetScopeEventsProvider` sits under `QueryClientProvider` in `AppProviders` and owns one browser `EventSource` per mounted application. The provider registers each listener once, removes every listener and closes the connection on unmount, and is React StrictMode-safe (the discarded development mount is closed cleanly; it never drives updates).
- **Events consumed:** named SSE frames `device.status.changed`, `sentinel.report.published`, and `resync.required`. Each frame's `data` is parsed as the versioned JSON envelope (`version: 1`); malformed JSON, unknown event types, mismatched envelopes, and unsupported versions are ignored without closing the stream. Heartbeat/connected comments are handled by the browser and do not produce UI notifications.
- **Query invalidation:** `device.status.changed` invalidates the device query (`['devices']`). `sentinel.report.published` invalidates the latest diagnostic report and all diagnostic history limits (`['diagnostics', 'latest']` and the `['diagnostics', 'history']` prefix) while leaving immutable report detail queries (`['diagnostics', 'detail', id]`) untouched. `resync.required` invalidates every cached query and refetches all active queries from authoritative REST resources instead of assuming event history can be replayed.
- **Connection recovery:** every successful open or native reconnect invalidates the event-driven queries (devices, latest diagnostics, diagnostic history) to recover changes missed while the stream was down. On reconnect the browser's `EventSource` sends `Last-Event-ID` automatically; if the backend cannot replay from that cursor it emits `resync.required`, which triggers the full refresh above.
- **Bounded coalescing:** invalidation requests are batched in a 150 ms window anchored to the first event in a burst. Rapid bursts produce at most one devices refetch and one diagnostics summary refresh per window; new events arriving after a window start a new bounded window. Bursts never postpone a refresh indefinitely.
- **Reconnection and fallback:** the frontend does not run a manual retry loop; native `EventSource` handles transient disconnects and server restarts. Existing REST query behavior is preserved as the fallback (including the 30-second `/system` status poll, the 5-second `/health` poll, and stale-time refetching), so pages remain usable when the stream is unavailable.
- **Connection indicator:** a compact accessible chip in the topbar (`role="status"`, polite live region) shows Connecting, Connected, Reconnecting, or Disconnected for the SSE transport only. It is separate from the “API connected/unavailable” REST indicator; health updates are delivered through REST polling, not SSE.
- **Remote-mode limitation:** when the backend runs with `netscope.api.remote-access-enabled=true`, `GET /api/v1/events` is intentionally unavailable (`401` unauthenticated, `403 EVENT_STREAM_UNAVAILABLE` authenticated) because native `EventSource` cannot send HTTP Basic credentials. The dashboard then shows Disconnected and continues using REST polling/refetching; no authentication is bypassed and no credentials are added to frontend configuration. Remote deployments should use REST polling or an existing same-origin authenticated gateway/proxy.
- **Known limitations:** the stream publishes only actual device status transitions and successful Sentinel report publications; health checks and the runtime lifecycle are not pushed as events, and there is no fresh full-data event replay in the client. The frontend keeps its polling fallback rather than synthesizing state from partial event payloads. Reverse proxies must not buffer `/api/v1/events` or compress that path (the bundled Vite dev proxy already streams it correctly).

## Navigation and layout

- Desktop (> 960px) keeps the collapsible `<aside aria-label="Sidebar">` complementary landmark; collapse state persists across client-side route changes.
- At ≤ 960px navigation becomes a modal drawer: the trigger exposes `aria-expanded`, `aria-controls`, and `aria-haspopup="dialog"`; an open drawer uses `role="dialog"`, `aria-modal="true"`, and `aria-label="Navigation menu"`. Opening moves focus to the active navigation link, Tab/Shift+Tab are trapped inside the drawer, Escape closes it, and focus returns to the trigger. The close button, scrim click, choosing a navigation link, and route changes (including browser back/forward) all close the drawer.
- While the drawer is open, background content is `inert` plus `aria-hidden`, body scrolling is locked, and the off-canvas drawer is hidden with `visibility: hidden`. The trigger/toggle controls stay at least keyboard reachable.
- A “Skip to main content” link is the first tab stop and moves focus to `<main id="main-content">` without changing the route.

## Shared frontend infrastructure

- `src/lib/api/client.ts` provides the typed GET client, timeout handling, caller-cancellation safety, safe API error mapping, and invalid-success-response detection. It is not used for SSE.
- `src/lib/api/queries.ts` centralizes parameterized query keys, history limit normalization, query factories, diagnostic detail queries, and retry policy. Normal 4xx responses (including 404) are never retried; other failures receive one retry. The system status query remains non-retrying.
- `src/lib/events/NetScopeEventsProvider.tsx` owns the shared `EventSource` and exposes connection state; `src/lib/events/events.ts` validates versioned event envelopes; `src/lib/events/invalidationQueue.ts` batches and applies TanStack Query invalidations. `src/components/layout/RealtimeConnectionStatus.tsx` renders the topbar SSE indicator.
- `src/lib/utils/format.ts` centralizes timestamp parsing/formatting, snapshot age/staleness calculations, freshness timer delay scheduling, metric formatting, and safe severity ranking.
- `src/lib/hooks/useSnapshotFreshness.ts` owns the freshness clock/timer; `src/components/dashboard/SnapshotFreshness.tsx` is the isolated display component used on the health page.
- Shared UI components cover responsive panels (labelled with `aria-labelledby`), cards, search/filter controls, status/severity badges, confidence, evidence lists, detail panels, loading/error/empty/empty-filter states, finding cards, and measurement cards. Error retry buttons announce their context (`Try again: <title>`).
- Typed API DTOs live in `src/types/api.ts`.

## API endpoints consumed

All requests are read-only `GET` requests against the configured base URL (default `/api/v1`):

- `/system`
- `/network/interfaces`
- `/network/gateway`
- `/network/subnet`
- `/devices`
- `/health`
- `/health/history?limit=20` (the History page uses the selected limit)
- `/diagnostics`
- `/diagnostics/history?limit=20` (the History page uses the selected limit)
- `/diagnostics/{id}`
- `/events` — `GET` server-sent event stream (`text/event-stream`) opened by the native `EventSource`, not by the JSON `apiGet()` client

Query factories normalize configured limits to the API-supported range of 1–100. The default history limit is 20.

## Backend limitations reflected in the UI

- The backend runs initial and recurring health checks on a dedicated scheduler (default every 10 seconds, configurable with `netscope.health.interval-seconds`). The dashboard polls the latest persisted snapshot every 5 seconds with a 2-second stale time; snapshot age can still grow if health checks or persistence fail or the service is paused.
- Device monitoring runs on the backend's existing schedule (about 30 seconds), independent of health snapshot freshness. Traffic collection remains on its separate 2-second interval.
- Sentinel runs once after the first completed monitoring cycle.
- `/health` and `/diagnostics` return `404` when no persisted report exists yet; history endpoints return `200` with an empty collection. The dashboard treats these 404s as “nothing persisted yet”, not as request failures.
- History endpoints accept only a `limit` of 1–100 and return newest-first results. There are no date filters, pagination cursors, total counts, or server-side sorting options.
- There is no device-detail endpoint or device monitoring history endpoint.
- Invalid history limits or malformed diagnostic IDs return `400`; unknown positive diagnostic IDs return `404`.
- Live events cover only device status transitions and Sentinel report publication. Health snapshots are not streamed as SSE events; the dashboard refreshes them through REST polling and also refreshes them on reconnect or resync.
- Remote mode disables the SSE endpoint (see above); the topbar live indicator reflects that transport state independently from API reachability.

## Accessibility and responsive behavior

- Breakpoints: `1120px` (narrower desktop padding/grids), `960px` (mobile drawer navigation replaces the sidebar), `760px` (stacked inventory cards, stacked chart data tables, single-column overview/health details, stacked history toolbar), and `540px` (compact spacing/typography). Inventory rows render as a horizontally scrollable table above `760px` and as labelled stacked cards at `760px` and below; chart data tables switch to labelled stacked rows at `760px` and below; the compact summary/measurement grids reflow down to two columns and one column at the narrowest widths.
- Search/filter controls and the history limit selector have associated labels; sortable headers expose `aria-sort`; the device detail toggle exposes `aria-expanded`/`aria-controls` and the panel is a labelled region with a close button.
- History tabs use `tablist`/`tab`/`tabpanel` roles with roving `tabIndex` and keyboard navigation (Arrow keys, Home, End). Links and buttons have visible text or accessible names.
- Status, severity, trend, and chart series are communicated with text/line style and labels, not color alone. Charts expose accessible names and descriptions and are backed by the data tables described above.
- Visible `:focus-visible` outlines are defined for interactive controls, selects, and focusable regions; `prefers-reduced-motion` support is inherited from the base styles.
- Text colors used for secondary/meta information were raised to meet WCAG AA contrast on the dark surfaces, and automated axe checks run against every page in the browser suite.

## Tests and checks

```sh
npm test          # Vitest + Testing Library (jsdom, mocked DTOs; no Java backend)
npx tsc -b        # strict TypeScript-only check
npm run build     # TypeScript build + Vite production build
npm audit         # dependency audit
npm run test:e2e  # Playwright browser + axe tests against the production build, mocked API
```

### Unit and component tests (Vitest)

Tests cover:

- Devices: inventory rendering, status counts including unknown/unrecognised statuses, search, filters/clear, sorting, accessible detail panel, empty state, API failure.
- Health: latest assessment, optional measurements, persisted history charts, missing history, history failure, stale snapshots, continuous-assessment context, 404 and API errors, snapshot freshness updates on a timer, threshold boundaries (exactly 5 minutes is not stale), timer cleanup, deterministic clock behavior, chart accessible names/descriptions, chart data tables with timestamps and values, and honest `Not measured` rendering for missing values.
- Sentinel: latest report, severity counts, multiple findings, empty findings, evidence fallbacks (including multiple evidence entries sharing a source and timestamp without duplicate-key warnings), missing report, API failure, detail loading, detail 404/invalid ID/retry/empty findings, partial refresh warning.
- History: limit selector, limit-specific query keys and API requests, URL sync for `limit` and `tab`, clamping/invalid values, non-preset limits, browser back/forward via `createMemoryRouter`, no duplicate requests on tab switches, keyboard tab navigation, per-tab empty states and “fewer records than limit” notices, partial failure, navigation to Sentinel detail.
- Overview: report-ID links from recent activity, preserved links, independent panel loading, history failure not hiding health metrics, failed health request vs missing measurement vs 404 snapshot, cached-data partial warning, per-row network path errors, chart description, stale hero freshness.
- Navigation and layout: mobile drawer dialog semantics/inert background/focus move, Escape close and focus return, Tab trap, nav click/scrim/close-button/route-change close, desktop sidebar collapse regression, skip link.
- Real-time updates (Vitest with a controllable `EventSource` mock): single shared connection and listener registration, cleanup/close on unmount, StrictMode discarded-mount cleanup, device event invalidation, Sentinel invalidation of latest + all history limits without touching detail, connect/reconnect invalidation, resync refetch of active resources including health, malformed JSON/unknown event types/mismatched envelopes/unsupported versions ignored, burst coalescing and bounded windows, active React Query refetch with UI update, connection status UI (Connecting/Connected/Reconnecting/Disconnected), and separation from API connectivity status. Envelope parsing and query key boundaries are unit-tested separately.
- Routing and performance: lazy route fallback, on-demand chunk loading, unknown route, invalid detail ID with no fetch, route titles, active navigation, back/forward navigation, 404 handling.
- Shared infrastructure: parameterized query keys, normalized limits, history/detail query URLs and enablement, health polling (`refetchInterval: 5_000`, `staleTime: 2_000`), retry policy (no retry on 404/4xx), client errors/timeouts/cancellation, formatting/age/freshness-delay helpers.

Test QueryClients use mocked DTOs and immediate retry delays; no network calls or Java backend are required.

### Browser and accessibility tests (Playwright)

These tests run against the **production build** served by `vite preview`; every `/api/v1/**` request is intercepted and fulfilled by Playwright routes (fixtures in `e2e/support/api.ts`). `EventSource` is replaced before page scripts run by a controllable in-browser mock (`e2e/support/events.ts`) so stream opening, failures, reconnection, frames, and request counts are deterministic; by default it stays in `CONNECTING` without opening, preserving existing REST count assertions. These tests do **not** require or start the Java backend, and do not exercise live backend integration.

- Viewport projects: `desktop` 1440×900, `tablet` 768×1024, and `mobile` 390×844 (`isMobile`, `hasTouch`, `deviceScaleFactor: 2`).
- Browser selection: by default the config auto-detects an already-installed Brave (`/Applications/Brave Browser.app/...`) then Google Chrome on macOS, so no browser download is needed. Set `PLAYWRIGHT_CHROMIUM_EXECUTABLE=/path/to/chrome` to point at another binary, or set it to an empty string (`PLAYWRIGHT_CHROMIUM_EXECUTABLE=`) to use Playwright's bundled browser (install it once with `npx playwright install chromium`).
- Server: `playwright.config.ts` runs `npm run build && npm run preview -- --host 127.0.0.1 --port 4173 --strictPort` (reused outside CI if already running). Set `PLAYWRIGHT_BASE_URL` to test an already-running server (for example a deployed preview); the config then reuses it instead of building.
- Failure artifacts: screenshots and traces are kept on failure under `test-results/`; the HTML report is written to `playwright-report/` (both ignored by git).
- Coverage:
  - Every page (Overview, Devices, Health, Sentinel, Sentinel detail, History, Settings, 404) at all three viewports: renders with content, produces zero console/page errors, and has no document-level horizontal overflow.
  - Loading states: delayed API responses show loading placeholders before content; a delayed lazy route chunk on initial load shows the `Loading page…` status fallback.
  - API unavailable states: aborted requests show explicit per-page error states and retry controls; 404 states are distinct from failures; mocked resource console errors are filtered only in those failure-state tests.
  - History: selector changes update URL, query parameters, summaries, and API request counts; shared URLs restore limit/tab; back/forward restores state from cache; tab switches make no duplicate requests; keyboard tabs; clamping/non-preset limits; empty tabs.
  - Snapshot freshness: uses Playwright's fake clock (`page.clock.install/pauseAt/runFor`) to step from 2m old to exactly 5m (not stale) to 5m01s (stale with explanation) while asserting `/health` polling remains active and history is fetched once; pre-stale snapshots render the warning with the recorded timestamp.
  - Chart alternatives: charts have accessible names/descriptions, data tables list timestamps oldest→newest with actual values and `Not measured` for missing measurements; a snapshot with no measurements shows an empty chart/table state.
  - Overview: activity links, preserved links, health metrics visible while history hangs or fails, retry behavior, failed vs missing vs 404, stale hero freshness.
  - Navigation: visiting every page via navigation and checking active state/heading/overflow; skip link; desktop collapsible sidebar regression; mobile drawer dialog semantics, initial focus, focus trap, Escape/focus return, close button, scrim, navigation-link close, route-change close, scroll lock.
  - Route-level code splitting: initial load only fetches the current route chunk (and lazy chart chunk); each route chunk is requested once on first navigation.
  - Live updates: a `device.status.changed` event updates the device inventory without a reload; `sentinel.report.published` refreshes the latest report and history without refetching immutable detail; malformed/unknown frames are ignored and bursts coalesce; connection loss shows Reconnecting/Disconnected while API status stays independent; native reconnection recovers missed data; `resync.required` refreshes every authoritative resource shown on the overview; single EventSource instance persists across SPA navigation.
  - Accessibility: axe scans (`wcag2a`, `wcag2aa`, `wcag21a`, `wcag21aa`, `best-practice`) on every page at every viewport, plus filtered History, the Overview API-unavailable state, the open mobile drawer at tablet/mobile, the collapsed desktop sidebar, and the live-update indicator in Connected/Reconnecting/Disconnected states.

Current counts: Vitest **17 files / 119 tests**; Playwright **141 project-tests** (134 passing, 7 intentionally skipped because desktop-only tests do not run on tablet/mobile and drawer tests do not run on desktop).
