# NetScope Dashboard

Standalone React + TypeScript dashboard for NetScope. It reads the existing `/api/v1` endpoints and presents network overview, device inventory, network health, Sentinel diagnostics, and persisted history.

## Stack

- React 19, TypeScript, Vite
- React Router (client-side routes, including diagnostic report detail and a real 404 page)
- TanStack Query for shared fetching, caching, cancellation, and retry policy
- Recharts for health latency and packet-loss history
- Lucide React icons
- Custom responsive CSS in `src/styles/index.css` (Tailwind tooling is installed, but the dashboard styling is custom CSS)
- Vitest, Testing Library, and jsdom for deterministic mocked-API tests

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

Open `http://127.0.0.1:5173`. The Vite dev server proxies `/api` to `http://127.0.0.1:8080`.

`.env.example` documents `VITE_API_BASE_URL`. It defaults to `/api/v1`; set it to an absolute API base URL only when that API permits the dashboard origin. Never put credentials or secrets in frontend environment variables.

## Routes

| Route | Page | Data source |
| --- | --- | --- |
| `/` | Network overview | Existing overview panels and links into the feature pages |
| `/devices` | Devices inventory | `GET /api/v1/devices` |
| `/health` | Network health | `GET /api/v1/health` and `GET /api/v1/health/history?limit=20` |
| `/sentinel` | Sentinel latest report and recent reports | `GET /api/v1/diagnostics` and `GET /api/v1/diagnostics/history?limit=20` |
| `/sentinel/:reportId` | Diagnostic report detail | `GET /api/v1/diagnostics/{id}` |
| `/history` | Combined health and diagnostic history | Health and diagnostic history endpoints |
| `/settings` | Foundation placeholder | No API (configuration is environment based) |
| `*` | Not found page | None |

The sidebar keeps Sentinel active on `/sentinel/:reportId`, and the layout heading shows `Diagnostic report` for detail routes and `Page not found` for unknown routes.

## Feature behavior

### Devices

- Summary cards count total, online, suspected offline, offline, and unknown devices strictly from the returned `monitoringStatus` values. `UNKNOWN` and any unrecognised status are counted as unknown.
- The inventory shows hostname, UUID, IP addresses, MAC address, interface, discovery sources, first seen, last observed, monitoring status, and last monitoring evaluation time when present.
- Search matches hostname, IP address, MAC address, and UUID. Monitoring-status and discovery-source filters are derived from returned data. Columns for hostname, IP, status, and last observed time are sortable.
- An accessible expandable detail panel shows the complete returned device record; optional fields display `Not reported` instead of invented values.
- There is no device-detail API endpoint, so the page does not link to a fake device detail page or fetch invented monitoring history.

### Network health

- Shows the latest persisted snapshot: overall assessment, gateway/external/DNS statuses, quality classification, quality findings, assessment conditions, contributing measurements, and measurement timestamps.
- Measurement cards show latency min/avg/max/sample count and packet-loss percentage/failed/successful probe counts for gateway, external connectivity, and DNS when available.
- Gateway, external connectivity, and DNS information panels expose targets, measurement timestamps, query counts, resolution latency, and failed hostnames. Missing optional measurements render explicit empty cards instead of synthesized values.
- Snapshot age is shown relative to the current time. Snapshots older than five minutes are marked stale, with an explanation that NetScope currently runs health assessments only at application startup.
- Recharts lines are built only from persisted history snapshots (newest-first API data is plotted chronologically). Latency and packet-loss charts omit snapshots with no measurement and do not connect across missing values.

### Sentinel

- Shows the latest report timestamp, summary, total finding count, and counts for `CRITICAL`, `WARNING`, and `INFO` findings.
- Each finding card displays title, severity, confidence, category, explanation, recommended next action, and supporting evidence (source, observation, observed timestamp). Missing optional evidence is shown as an explicit empty message.
- Severity uses distinct critical/warning/info/unknown styling and an accessible text label. Confidence uses an indicator with a text value.
- A 404 from the latest report endpoint is shown as “no report yet”, not as an API failure. Empty findings and API-unavailable states are separate.
- Report detail routes validate the ID client-side, fetch `/diagnostics/{id}` once, and distinguish loading, missing report (404), invalid ID, and request failure states. Diagnostics rules and causes are not reimplemented in the frontend.

### History

- Combines persisted health snapshots and Sentinel reports newest first, with timestamps, health status/quality/gateway status, and diagnostic finding counts/highest severity.
- Tabs filter the already retrieved records between All history, Health history, and Diagnostic history. Diagnostic entries link to `/sentinel/:reportId`.
- This is client-side filtering only. The API exposes newest-first bounded history (`limit` 1–100, default 20) and no date-range filters, arbitrary pagination, or total counts.
- History pages use only the history endpoints; opening a diagnostic report detail performs the single `/diagnostics/{id}` request.

## Shared frontend infrastructure

- `src/lib/api/client.ts` provides the typed GET client, timeout handling, caller-cancellation safety, safe API error mapping, and invalid-success-response detection.
- `src/lib/api/queries.ts` centralizes parameterized query keys, history limit normalization, query factories, diagnostic detail queries, and retry policy. Normal 4xx responses (including 404) are never retried; other failures receive one retry. The system status query remains non-retrying.
- `src/lib/utils/format.ts` centralizes timestamp formatting, snapshot age/staleness, metric formatting, and safe severity ranking.
- Shared UI components cover responsive panels and cards, search/filter controls, status/severity badges, confidence, evidence lists, detail panels, loading/error/empty/empty-filter states, finding cards, and measurement cards.
- Overview keeps its Batch 1 behavior while using the shared query factories and parameterized history keys.

## API endpoints consumed

All requests are read-only `GET` requests against the configured base URL (default `/api/v1`):

- `/system`
- `/network/interfaces`
- `/network/gateway`
- `/network/subnet`
- `/devices`
- `/health`
- `/health/history?limit=20`
- `/diagnostics`
- `/diagnostics/history?limit=20`
- `/diagnostics/{id}`

The frontend uses a default history limit of 20; query factories normalize configured limits to the API-supported range of 1–100 if changed later.

## Backend limitations reflected in the UI

- Health checks run once at application startup only; there is no continuous health scheduler.
- Device monitoring runs on the backend's existing schedule (about 30 seconds).
- Sentinel runs once after the first completed monitoring cycle.
- `/health` and `/diagnostics` return `404` when no persisted report exists yet; history endpoints return `200` with an empty collection.
- History endpoints accept only a `limit` of 1–100 and return newest-first results. There are no date filters or pagination cursors.
- There is no device-detail endpoint or device monitoring history endpoint.
- Invalid history limits or malformed diagnostic IDs return `400`; unknown positive diagnostic IDs return `404`.

## Accessibility and responsive behavior

- Inventory rows render at tablet/desktop as a horizontally scrollable table and at narrower widths as labelled stacked cards via CSS-only layout changes.
- Search/filter controls have associated labels; sortable headers expose `aria-sort`; the device detail toggle exposes `aria-expanded`/`aria-controls` and the panel is a labelled region with a close button.
- History tabs use `tablist`/`tab`/`tabpanel` roles. Links and buttons have visible text or accessible names.
- Status and severity are communicated with text and icons, not color alone. Charts include role/label text and accompanying headings; tables supply a screen-reader caption.
- Layouts adapt across desktop, tablet, and mobile breakpoints, with reduced-motion support inherited from the base styles.

## Tests and checks

```sh
npm test          # Vitest + Testing Library, mocked DTOs, no Java backend required
npm run build     # TypeScript build + Vite production build
npm audit         # dependency audit
```

For a strict TypeScript-only check, run `npx tsc -b`.

Tests cover:

- Devices: inventory rendering, status counts including unknown/unrecognised statuses, search, filters/clear, sorting, accessible detail panel, empty state, API failure.
- Health: latest assessment, optional measurements, persisted history charts, missing history, history failure, stale snapshots, startup-only notice, 404 and API errors.
- Sentinel: latest report, severity counts, multiple findings, empty findings, evidence fallbacks, missing report, API failure, detail loading, detail 404/invalid ID/retry/empty findings.
- History: combined ordering, tabs, per-tab empty states, partial failure, navigation to Sentinel detail.
- Shared infrastructure: parameterized query keys, normalized limits, history/detail query URLs and enablement, retry policy (including no retry on 404/4xx), client errors/timeouts/cancellation, formatting/age helpers, Overview regression, route titles, active navigation, back/forward navigation, and 404 handling.

Test QueryClients use mocked DTOs and immediate retry delays; no network calls or Java backend are required.
