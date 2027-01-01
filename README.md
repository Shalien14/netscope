# NetScope — See Your Network. Understand Everything.

NetScope is a local-first network visibility application built as a Java 21 multi-module backend with SQLite persistence, a REST/SSE API, and a React dashboard. It discovers local devices, monitors their reachability, measures gateway/external/DNS health, explains symptoms with deterministic Sentinel diagnostics, and reports measured traffic with explicit coverage boundaries.

## Screenshots

### Dashboard
![NetScope Dashboard](docs/screenshots/dashboard.png)

### Device Monitoring
![Device Monitoring](docs/screenshots/device-monitoring.png)

### Traffic Intelligence
![Traffic Intelligence](docs/screenshots/traffic-intelligence.png)

### Network Health
![Network Health](docs/screenshots/network-health.png)

### Settings
![NetScope Settings](docs/screenshots/settings.png)

## Key features

- **Device discovery and monitoring** — interfaces, default gateway, ARP cache, and IPv4 active subnet scan feed a persistent SQLite device registry. Known devices are monitored continuously with `ONLINE`, `SUSPECTED_OFFLINE`, and `OFFLINE` status tracking.
- **Network health** — a dedicated scheduler records gateway, external connectivity, DNS, and quality assessments. External status and latency use TCP connection attempts to configured numeric IP targets on port 443; separate Java reachability checks provide packet-loss diagnostics only.
- **Sentinel diagnostics** — deterministic, evidence-based findings for gateway, upstream, DNS, quality, and offline-device symptoms. Rules are explainable and use evidence freshness limits rather than inventing root causes.
- **Traffic intelligence** — read-only collection from Linux/macOS host interface counters and optional, explicitly configured Linux nftables named counters. Includes delta accounting, UTC rollups, coverage/gap reporting, attribution and source-selection audit trails, reconciliation, and honest `UNSUPPORTED`/`UNATTRIBUTED` states.
- **REST API and live events** — typed JSON endpoints with OpenAPI documentation plus a local-mode server-sent event stream for device transitions and persisted Sentinel reports.
- **React dashboard** — overview, devices, network health, traffic, Sentinel, history, and settings views, including system management with restart and guarded data reset.
- **System management** — restart the in-process runtime while preserving stored data, or reset all persistent data after typing the exact confirmation `RESET`.

## Architecture

The backend is a Maven reactor. Arrows below show direct internal module dependencies (from each module's `pom.xml`); `netscope-api` exposes the runtime to HTTP/SSE clients, and `frontend/` is a separate React application consuming that API.

```mermaid
flowchart TD
    api["netscope-api<br/>Spring Boot REST + SSE"]
    discovery["netscope-discovery<br/>composition root + system I/O"]
    storage["netscope-storage<br/>SQLite repositories"]
    collector["netscope-collector<br/>traffic adapters + router framework"]
    monitoring["netscope-monitoring<br/>monitoring + health + Sentinel"]
    traffic["netscope-traffic<br/>traffic domain + accounting"]
    core["netscope-core<br/>models + discovery contracts"]
    frontend["frontend/<br/>React dashboard"]

    frontend -. "HTTP + SSE" .-> api
    api --> discovery
    api --> core
    api --> monitoring
    api --> traffic
    discovery --> core
    discovery --> storage
    discovery --> monitoring
    discovery --> traffic
    discovery --> collector
    storage --> core
    storage --> monitoring
    storage --> traffic
    collector --> traffic
    monitoring --> core
```

The console entry point (`netscope-discovery`) and the REST API (`netscope-api`) share the same `NetScopeRuntimeFactory` composition path. See [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) for runtime startup, scheduling, persistence, and shutdown behavior.

## Technology stack

- **Backend:** Java 21, Maven multi-module project, Spring Boot 3.5.16, Spring Security, springdoc OpenAPI, SQLite via `sqlite-jdbc`.
- **Frontend:** React 19, TypeScript, Vite, React Router, TanStack Query, Recharts, Lucide React, custom responsive CSS.
- **Tests and tooling:** JUnit 5, Vitest, Testing Library, jsdom, Playwright, and `@axe-core/playwright`.

## Quick Start

### Prerequisites

- JDK 21 and Maven
- Node.js and npm (for the dashboard)
- Linux or macOS for the built-in discovery and interface-counter features (see [capability boundaries](#capability-boundaries-and-known-limitations))

### Build and run the backend

From the repository root:

```sh
mvn clean install
mvn -pl netscope-api spring-boot:run
```

The API listens on `http://127.0.0.1:8080` by default, with interactive documentation at `http://127.0.0.1:8080/swagger-ui/index.html`. The console entry point runs the same runtime without HTTP:

```sh
mvn -pl netscope-discovery exec:java
```

### Run the dashboard

In a second terminal:

```sh
cd frontend
npm install
npm run dev
```

Open `http://127.0.0.1:5173`. The Vite development server proxies `/api` to `http://127.0.0.1:8080`, including the streaming `/api/v1/events` endpoint. See [frontend/README.md](frontend/README.md) for routes, real-time behavior, and test commands.

### Configuration references

- **Database path:** resolved in order from Java system property `netscope.database.path`, then environment variable `NETSCOPE_DATABASE_PATH`, then `data/netscope.db` relative to the working directory. Blank values are ignored. For example: `export NETSCOPE_DATABASE_PATH=/var/lib/netscope/netscope.db`.
- **Monitoring and Sentinel:** see [docs/NETWORK_MONITORING.md](docs/NETWORK_MONITORING.md).
- **Network health probes:** see [docs/INTERNET_HEALTH.md](docs/INTERNET_HEALTH.md).
- **Traffic collector and domains:** see [docs/TRAFFIC_INTELLIGENCE.md](docs/TRAFFIC_INTELLIGENCE.md) and [docs/ROUTER_INTEGRATION.md](docs/ROUTER_INTEGRATION.md).
- **API deployment, remote access, and system management:** see [docs/API.md](docs/API.md).

## Release v0.1.0

NetScope `0.1.0` is the current release version for the Maven modules and the frontend package. It includes the monitoring, health, Sentinel, traffic accounting, REST/SSE API, and dashboard functionality documented here. This is an early `0.1` release; APIs and configuration may still change.

## Capability boundaries and known limitations

- **Platform coverage:** gateway and ARP discovery support macOS and Linux. Active subnet scanning is IPv4-only, supports `/1`–`/30` subnets, and caps scans at 1024 candidate hosts. Built-in interface traffic counters exist for Linux (`/proc/net/dev`) and macOS (`netstat -ibn`); Windows and other platforms have no built-in interface counter adapter.
- **Traffic is not magically per-device:** host interface counters describe only the collector host's interfaces and never establish per-device or whole-network totals. Per-device values appear only when a reliable, explicitly configured per-device source and time-bounded identity binding exist. Unmatched bytes remain explicitly `UNATTRIBUTED`.
- **nftables is read-only and opt-in:** on Linux, named nftables counters are read via `nft -j list counters` only when bindings are configured. NetScope does not install or modify firewall rules, create counters, or elevate privileges. Missing binaries or insufficient privileges are reported as source health, not hidden.
- **No SNMP collector or bundled vendor router adapter:** SNMP appears only in source/protocol enums and framework contracts. Any SNMP IF-MIB counters would be interface-level totals, not per-device totals. The vendor-neutral router framework ships with no concrete vendor adapter.
- **Health semantics:** external connectivity and latency use TCP connects to numeric IP targets on port 443. TCP connect latency is not ICMP RTT, and a successful connect does not prove TLS or HTTP application health. Packet-loss diagnostics use platform-dependent Java reachability; failed reachability never turns successful TCP connectivity into an outage, and an internet diagnostic with no reachable response is unavailable rather than 100% loss.
- **Sentinel is rule-based:** findings explain supplied evidence and prioritise symptoms; they do not prove hardware or provider root cause. Sentinel runs after the first completed device-monitoring cycle and on later cycles only when a device status changes. Health checks do not trigger Sentinel runs, and stale evidence is excluded from current-failure diagnoses.
- **Local by default:** the default API binds to `127.0.0.1:8080` without authentication. A non-loopback listener requires explicit remote opt-in, TLS, and HTTP Basic credentials. Remote mode disables the SSE endpoint because native `EventSource` cannot attach credentials.
- **System management is in-process:** "Restart" replaces the in-process NetScope runtime while preserving stored data; it does not restart the operating-system process. "Reset All Data" permanently deletes the configured SQLite database and its `-wal`/`-shm` sidecars and creates a fresh database; it requires the exact confirmation text `RESET`.
- **Bounded history:** health and diagnostic history are newest-first with `limit` 1–100 and no date-range filtering. Traffic history has resolution-specific maximum ranges. Device monitoring status is in memory and is not persisted across restarts.

## Documentation

| Document | Contents |
| --- | --- |
| [Architecture](docs/ARCHITECTURE.md) | Modules, startup and shutdown order, scheduling, persistence, and runtime management |
| [Network monitoring and Sentinel](docs/NETWORK_MONITORING.md) | Discovery, device monitoring state machine, Sentinel rules, correlation, history, and configuration |
| [Internet and network health](docs/INTERNET_HEALTH.md) | TCP connectivity, latency, DNS, quality classification, packet-loss diagnostics, and configuration |
| [Traffic intelligence](docs/TRAFFIC_INTELLIGENCE.md) | Measurement scopes, platform collectors, nftables, accounting, rollups, coverage, reconciliation, and audit |
| [Router integration](docs/ROUTER_INTEGRATION.md) | Vendor-neutral adapter contract, credentials, registry, polling coordinator, and integration limits |
| [REST API and deployment](docs/API.md) | Endpoints, system management, SSE, errors, remote security, CORS, and API settings |
| [Dashboard](frontend/README.md) | Routes, pages, system management UI, real-time updates, accessibility, and test suites |

## License

NetScope is released under the [MIT License](LICENSE). Third-party dependencies and assets remain subject to their own licenses.
