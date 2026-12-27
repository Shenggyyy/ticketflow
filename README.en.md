<h1 align="center">🎫 TicketFlow</h1>

<p align="center"><strong>Fair & reliable seated event ticketing</strong><br>One winner per contested seat · all-or-nothing group holds · replayed requests never double-charge</p>

<p align="center">
  <a href="https://github.com/Shenggyyy/ticketflow/actions/workflows/ci.yml"><img alt="CI" src="https://github.com/Shenggyyy/ticketflow/actions/workflows/ci.yml/badge.svg?branch=main"></a>
  <img alt="Java 21" src="https://img.shields.io/badge/Java-21-ED8B00?logo=openjdk&logoColor=white">
  <img alt="Spring Boot 4.1" src="https://img.shields.io/badge/Spring%20Boot-4.1-6DB33F?logo=springboot&logoColor=white">
  <img alt="MySQL 8.4" src="https://img.shields.io/badge/MySQL-8.4-4479A1?logo=mysql&logoColor=white">
  <img alt="Redis 8" src="https://img.shields.io/badge/Redis-8-FF4438?logo=redis&logoColor=white">
  <img alt="React 19" src="https://img.shields.io/badge/React-19-149ECA?logo=react&logoColor=white">
  <img alt="TypeScript" src="https://img.shields.io/badge/TypeScript-7-3178C6?logo=typescript&logoColor=white">
  <img alt="Docker Compose" src="https://img.shields.io/badge/Docker-Compose-2496ED?logo=docker&logoColor=white">
</p>

<p align="center"><a href="README.md">中文</a> · <a href="PROJECT_SPEC.md">Product specification</a> · <a href="ROADMAP.md">Development roadmap</a> · <a href="docs/api.en.md">API reference</a></p>

<p align="center"><img src="docs/images/home.jpg" alt="Home: browse events" width="860"></p>

<table>
  <tr>
    <td width="50%"><img src="docs/images/seat-map.jpg" alt="Seat map with stage direction"><p align="center"><sub>Seat map with stage direction</sub></p></td>
    <td width="50%"><img src="docs/images/checkout.jpg" alt="Checkout: 10-minute hold countdown and simulated payment"><p align="center"><sub>Checkout: 10-minute hold countdown and simulated payment</sub></p></td>
  </tr>
</table>

<details>
<summary>Admin: venue layout editor</summary>
<p align="center"><img src="docs/images/admin.jpg" alt="Admin: venue layout editor" width="760"></p>
</details>

<p align="center"><sub>Screenshots come from the Playwright run in the isolated demo script and show synthetic data only (Chinese UI).</sub></p>

## Contents

- [V1 at a glance](#v1-at-a-glance)
- [Manual start (hands-on in the browser)](#manual-start-hands-on-in-the-browser)
- [Highlights](#highlights)
- [Architecture](#architecture)
- [Product direction](#product-direction)
- [Intended technical direction](#intended-technical-direction)
- [Core design guarantees](#core-design-guarantees)
- [Running and testing](#running-and-testing)
- [Web demo and synthetic administration](#web-demo-and-synthetic-administration)
- [Optional booking assistant](#optional-booking-assistant)
- [API reference](#api-reference)
- [API, architecture and V1 verification](#api-architecture-and-v1-verification)
- [References and attribution](#references-and-attribution)

## V1 at a glance

TicketFlow is a Java 21 / Spring Boot modular monolith with a bilingual React UI. Administrators publish priced sessions. Authenticated users hold 1–4 seats as a group, order at the server's snapshot price, retry simulated payment and view their own tickets. MySQL owns inventory and commits settlement and ticket issuance together. V1 uses Redis for connectivity and health checks only. Fair admission, distributed reservations and messaging remain planned. The [optional booking assistant](#optional-booking-assistant) runs separately against the V1 API.

### Try the booking flow

From a clean checkout of `main`, use JDK 21, Docker Compose with Linux containers, PowerShell 7, Node 24.19.0 and pnpm 11.25.0. Run from the repository root. The [isolated demo](infra/verify-compose.ps1) generates synthetic credentials and data, runs Playwright on random local ports and removes its own containers and volumes on exit. No `.env` is needed.

```powershell
.\mvnw.cmd -B -ntp -DskipTests package
Push-Location frontend
pnpm install --frozen-lockfile
pnpm exec playwright install chromium
Pop-Location
pwsh -File ./infra/verify-compose.ps1 -Demo
```

On Linux/macOS use `bash ./mvnw` in place of `.\mvnw.cmd`. This script is an automated test that cleans up after itself; it leaves no environment to use by hand. To pick seats and order in the browser yourself, follow [Manual start](#manual-start-hands-on-in-the-browser) to bring up a persistent environment from scratch.

### Verification evidence

[Verified revision `b3663f8`](https://github.com/Shenggyyy/ticketflow/commit/b3663f8738ff8cbe222ab8d94d1f9fcdbddefcb0) on `main` · [Passing GitHub Actions run and logs](https://github.com/Shenggyyy/ticketflow/actions/runs/50044806410)

| Check | Reproduce | Passed on this revision |
|---|---|---|
| Java | `.\mvnw.cmd -B -ntp -Pintegration verify` | 26 unit and 73 integration tests |
| Frontend | `pnpm test` and `pnpm build` in `frontend/` | 37 tests and a production build |
| Browser | Isolated demo above | 17 checks: 8 booking, 9 administration, catalog and assistant shortcuts |
| Python booking assistant | `uv run --locked python -m pytest -q` in `agent/` | 130 offline tests (run locally, not part of the CI run above) |

[HundredUserRaceIT](src/test/java/com/ticketflow/reservation/HundredUserRaceIT.java) released 100 distinct pre-authenticated users from one barrier to request the same available seat through MockMvc, Spring Security and real MySQL. With controlled time and no cancellation or expiry, **1 hold succeeded and 99 requests returned 409 `SEAT_UNAVAILABLE`**. No rate limits, timeouts or system errors occurred. The database contained one hold and one item, with zero sales or tickets. This checks correctness only. It provides no measurements of QPS, TCP throughput, latency percentiles or production capacity.

[FullWorkflowIT](src/test/java/com/ticketflow/order/FullWorkflowIT.java) replays a two-seat hold and order, simulates a failure and submits four concurrent confirmations with different keys. It checks for one successful settlement and two tickets owned by the buyer. See [HoldFlowIT](src/test/java/com/ticketflow/reservation/HoldFlowIT.java) for conflicting requests, [HoldLifecycleIT](src/test/java/com/ticketflow/reservation/HoldLifecycleIT.java) for stale expiry jobs and [SettlementIT](src/test/java/com/ticketflow/payment/SettlementIT.java) for payment versus cancellation or expiry.

## Manual start (hands-on in the browser)

The [quick demo](#try-the-booking-flow) cleans up when it finishes. The steps below bring up a **persistent** local environment from scratch: MySQL, Redis and the backend run in Docker Compose, the frontend runs on the Vite dev server, and data lives in named volumes, so you can use the app in the browser at any time. Everything uses synthetic data and simulated payment only.

Unless stated otherwise, run commands in PowerShell 7 (`pwsh`) from the repository root. Three terminals help: terminal A for the backend and seed scripts, terminal B for the frontend and terminal C for the optional booking assistant. On Linux/macOS use `bash ./mvnw` in place of `.\mvnw.cmd`; the other commands are the same in `pwsh`.

### ① Prerequisites

| Tool | Version | Purpose | Check |
|---|---|---|---|
| JDK | 21 | Packages the backend jar through the Maven Wrapper; no global Maven needed | `java -version` |
| Docker Desktop / Docker Engine | Compose v2 or newer, Linux containers | Runs MySQL 8.4, Redis 8 and the backend container | `docker compose version` |
| PowerShell | 7 | `.env` setup commands and seed scripts | `pwsh --version` |
| Node.js | 24.19.0 (`package.json` requires `>=24.19.0 <25`) | Frontend dev server | `node --version` |
| pnpm | 11.25.0 (`npm install --global pnpm@11.25.0`) | Installs frontend dependencies from the lockfile | `pnpm --version` |
| Python | 3.13 (`pyproject.toml` requires `>=3.12,<3.15`), booking assistant only | Booking agent service | `python --version` |
| uv | A recent release, booking assistant only | Installs Python dependencies from `uv.lock` | `uv --version` |

The first run needs network access for Maven dependencies, container images (`mysql:8.4.11`, `redis:8.10.2`, `eclipse-temurin:21.0.10_7-jre-jammy`), npm packages and PyPI packages. Start Docker Desktop first and make sure `docker info` reaches the daemon. Local ports 3306, 6379, 8080, 5173 and 8000 must be free. If the database or Redis port is taken, change `DB_PORT` or `REDIS_PORT` in `.env`. Changing the backend `PORT` also means pointing the frontend and scripts at the new address, so avoid it on a first run.

### ② Configure `.env`

`.env` is ignored by Git; never commit it. The commands below copy the template, generate five independent random values (the two keys `JWT_KEY` and `TICKET_CREDENTIAL_KEY` plus the database and Redis passwords), **set `ADMIN_BOOTSTRAP_ENABLED` to `true`** and write the synthetic administrator email and password you type:

```powershell
Copy-Item .env.example .env
$adminEmail = Read-Host 'Synthetic admin email (e.g. admin@example.test)'
$adminPassword = Read-Host -MaskInput 'Synthetic admin password (12–128 characters, no $, #, quotes or spaces)'
function New-LocalSecret { [Convert]::ToBase64String([Security.Cryptography.RandomNumberGenerator]::GetBytes(32)) }
$values = [ordered]@{
    JWT_KEY = New-LocalSecret
    TICKET_CREDENTIAL_KEY = New-LocalSecret
    DB_PASSWORD = New-LocalSecret
    MYSQL_ROOT_PASSWORD = New-LocalSecret
    REDIS_PASSWORD = New-LocalSecret
    ADMIN_BOOTSTRAP_ENABLED = 'true'
    ADMIN_BOOTSTRAP_EMAIL = $adminEmail
    ADMIN_BOOTSTRAP_PASSWORD = $adminPassword
}
(Get-Content .env) | ForEach-Object {
    if ($_ -match '^([A-Z_]+)=' -and $values.Contains($Matches[1])) { "$($Matches[1])=$($values[$Matches[1]])" } else { $_ }
} | Set-Content .env
```

You can also edit the file by hand. Change these entries:

| Variable | Value |
|---|---|
| `JWT_KEY` | Output of `[Convert]::ToBase64String([Security.Cryptography.RandomNumberGenerator]::GetBytes(32))`, at least 32 bytes |
| `TICKET_CREDENTIAL_KEY` | Run the command again for a **different** value; never reuse `JWT_KEY` |
| `DB_PASSWORD`, `MYSQL_ROOT_PASSWORD`, `REDIS_PASSWORD` | Local passwords of your choice; Compose refuses to start without them |
| `ADMIN_BOOTSTRAP_ENABLED` | **Set to `true`.** The template defaults to `false`; without it no administrator exists, sessions cannot be published and the seed scripts fail to sign in |
| `ADMIN_BOOTSTRAP_EMAIL` | A synthetic email such as `admin@example.test` |
| `ADMIN_BOOTSTRAP_PASSWORD` | A synthetic password of 12–128 characters |

The administrator is created only on the backend's **first** start, when that email does not exist yet. While the volumes are kept, changing the administrator email or password in `.env` does not change the existing account; if needed, wipe the data with `down -v` from step ⑦ and start again.

### ③ Start the backend

In terminal A:

```powershell
.\mvnw.cmd -B -ntp -DskipTests package
docker compose --env-file .env -f infra/compose.yml up --build -d --wait
docker compose --env-file .env -f infra/compose.yml ps
Invoke-RestMethod http://127.0.0.1:8080/actuator/health
```

The first command builds `target/ticketflow.jar`. The second builds the backend image and starts the `mysql`, `redis` and `app` containers; `--wait` returns only after all three pass their health checks. The first run downloads images and may take a few minutes. The backend is ready when `ps` lists all three services as `healthy` and the health endpoint returns `status` `UP`. If startup fails, read `docker compose --env-file .env -f infra/compose.yml logs app`; the usual causes are a missing `.env` value or a port already in use.

> Do not use `.\mvnw.cmd spring-boot:run` for this step. It uses the default `bootstrap` profile: health check only, no database, no ticketing features. After changing backend code, run `package` and `up` with `--build` again.

### ④ Seed data

All three scripts write synthetic data through the administrator API, never directly into the database:

| Script | Creates | Sale window | Re-running | Use it for |
|---|---|---|---|---|
| `infra/seed-catalog.ps1` | The 10 shows in the [catalog](frontend/src/catalog-shows.json), each with 3 rows × 8 seats and home-page artwork | From now until 15 minutes before the show, which starts 3–20 days out | Skips events that are still on sale; no duplicates | **The general demo (recommended)** |
| `infra/seed-booking.ps1` | Two concerts, “星河 / Starlight” and “海风 / Sea Breeze”, each with shows on the coming Saturday and Sunday at 19:30; section A has 8 seats at CNY 120 split by an aisle, section B has 4 seats at CNY 200 | From now until 15 minutes before the show | Adds a new set every time | The booking assistant's example prompts target this data |
| `infra/demo-synthetic.ps1` | One event, “Synthetic Demo Night”, one row of 8 seats at CNY 128 | **One hour only** | Adds a new set every time | A minimal smoke check; the isolated demo also uses it |

Recommended order: for a general demo run `seed-catalog.ps1` once. To use the booking assistant, also run `seed-booking.ps1` once. `demo-synthetic.ps1` is optional.

`seed-catalog.ps1` and `seed-booking.ps1` read `ADMIN_BOOTSTRAP_EMAIL` and `ADMIN_BOOTSTRAP_PASSWORD` from the current process and otherwise show a credential prompt. Load both values from `.env` first to avoid typing them:

```powershell
Get-Content .env | Where-Object { $_ -match '^ADMIN_BOOTSTRAP_(EMAIL|PASSWORD)=' } | ForEach-Object {
    $name, $value = $_ -split '=', 2
    Set-Item "env:$name" $value
}
pwsh -File ./infra/seed-catalog.ps1
pwsh -File ./infra/seed-booking.ps1   # only needed for the booking assistant
```

Each script prints the IDs of the events and sessions it created or found. `demo-synthetic.ps1` signs in only through its credential prompt or a `-Credential` argument.

### ⑤ Start the frontend

In terminal B, and keep it open:

```powershell
Set-Location frontend
pnpm install --frozen-lockfile
pnpm dev
```

Open `http://127.0.0.1:5173`. The Vite dev server forwards `/api` to `http://127.0.0.1:8080` and `/agent` to `http://127.0.0.1:8000`; the defaults need no configuration.

| Account | How to get it | What it can do |
|---|---|---|
| Administrator | **Sign in** from the header with the synthetic email and password in `.env` | The header shows **Manage events** (`/#admin`) and **API reference** (`/#api`). Create venues, sections and seats, then events, sessions and CNY prices, review them and publish atomically |
| Regular user | On the **Sign in** page choose **New here? Create an account**; any synthetic email, password of 12–128 characters | Browse events and sessions, pick 1–4 seats on the seat map, **Hold selected seats**, **Create order**, **Simulate failure** and then **Simulate success**, and see orders and ticket QR codes under **My orders** and **My tickets** |

One full seat selection and simulated purchase: sign in as a regular user, open an event on sale, choose a session and two adjacent seats, click **Hold selected seats**, then **Create order**. On the order page click **Simulate success** (or **Simulate failure** first and retry), then **View my tickets**. Holds are released automatically after 10 minutes, so pay before the countdown ends. Payment is simulated; no money is charged.

### ⑥ (Optional) Start the booking agent

Run `seed-booking.ps1` from step ④ first. In terminal C:

```powershell
Set-Location agent
uv sync --locked
$env:OPENAI_API_KEY = '<your OpenAI API key>'   # optional; without it no model is called
uv run --locked python -m uvicorn booking.app:app --host 127.0.0.1 --port 8000
```

Check that `Invoke-RestMethod http://127.0.0.1:8000/agent/health` returns `UP`. Back in the browser, sign in as a regular user and expand the **Booking assistant** on the events page.

- Without `OPENAI_API_KEY`: **What can you do?** is answered by the local service; **Suggest one ticket** falls back to a read-only query through the Java API and recommends one ticket; **Hold this option**, **Confirm purchase** and **Release hold** call the Java API directly. None of these calls a model.
- Free-form requests (for example “Two adjacent seats for Starlight on Saturday night, under CNY 300”) need the model and are billed per token. Keep the key in terminal C's process environment only; never put it in frontend configuration or commit it.

See [Optional booking assistant](#optional-booking-assistant) and [docs/booking-agent.en.md](docs/booking-agent.en.md) for details.

### ⑦ Stop and clean up

1. Press `Ctrl+C` in terminals B and C to stop Vite and the booking agent.
2. In terminal A, stop and remove the containers and network:

   ```powershell
   docker compose --env-file .env -f infra/compose.yml down
   ```

   `down` **keeps** the named volumes `infra_mysql_data` and `infra_redis_data` (the Compose project name defaults to `infra`, the directory that holds `compose.yml`). The next `up` from step ③ still has your accounts, events, orders and tickets, so you can continue from step ⑤ without seeding again. `seed-booking.ps1` adds a new set on every run, so do not repeat it.

3. To start from scratch, add `-v` to delete both volumes. **All data is deleted permanently and cannot be recovered:**

   ```powershell
   docker compose --env-file .env -f infra/compose.yml down -v
   ```

   The next `up` recreates the administrator from `.env`, and you need to seed again. The backend image `infra-app` stays; remove it with `docker image rm infra-app` when you no longer need it.

## Highlights

| | Capability | How |
|---|---|---|
| 🎯 | **No overselling** | MySQL is the single inventory authority; seat rows are locked in primary-key order. 100 users racing for 1 seat: 1 success / 99 conflicts |
| 🧩 | **All-or-nothing group holds** | 1–4 seats are held with a price snapshot in one transaction; any unavailable seat rolls back the group |
| 🔁 | **Idempotent, safe retries** | Holds and payments require an `Idempotency-Key`; replays return the original result and concurrent keys settle once |
| ⏱️ | **Automatic expiry** | Holds last 10 minutes by default; a bounded scheduler re-checks under row locks and late payments are rejected |
| 🔐 | **Secure auth** | PBKDF2 passwords, 10-minute JWTs, single-use rotating HttpOnly refresh cookies, CSRF and rate limits |
| 🎫 | **Protected e-tickets** | Ticket codes stored only as SHA-256 hash plus AES-GCM ciphertext; QR codes served to the authenticated owner |
| 🌏 | **Bilingual frontend** | React 19 seat map, countdowns and mobile layout; switching language keeps booking state |
| 🤖 | **Optional AI booking assistant** | LangGraph ReAct tool calls limited to search and holds; purchase needs explicit browser confirmation |

## Architecture

```mermaid
flowchart LR
    U(["👤 User / Admin"]) --> FE["React 19 frontend<br/>bilingual · seat map"]
    FE -- "REST /api/v1<br/>JWT + CSRF" --> APP
    AG["Optional booking assistant<br/>FastAPI + LangGraph"] -- "REST (user token)" --> APP
    FE -. "NDJSON chat" .-> AG
    subgraph APP["Spring Boot 4 modular monolith"]
        direction TB
        ID["identity<br/>accounts · JWT · refresh"]
        CA["catalog<br/>venues · events · pricing · publish"]
        RE["reservation<br/>atomic holds · expiry"]
        OR["order<br/>price-snapshot orders"]
        PA["payment<br/>simulated payment · settlement"]
        TI["ticket<br/>e-tickets · QR"]
    end
    APP --> DB[("MySQL 8.4<br/>authoritative inventory · Flyway")]
    APP --> RD[("Redis 8<br/>V1: connectivity and health only")]
```

### Booking flow

```mermaid
sequenceDiagram
    autonumber
    actor User
    participant API as TicketFlow API
    participant DB as MySQL
    User->>API: POST /holds (1–4 seats + Idempotency-Key)
    API->>DB: Lock seat rows in key order, group AVAILABLE → HELD
    API-->>User: Hold with 10-minute deadline
    User->>API: POST /orders (holdId)
    API->>DB: Copy server price snapshot, order PENDING_PAYMENT
    User->>API: POST /payments/{orderId}/confirm
    API->>DB: One transaction: payment · order PAID · seats SOLD · tickets issued
    API-->>User: Owner's e-tickets and QR codes
    Note over API,DB: Unpaid at deadline: scheduler releases seats and expires order and hold
```

Module boundaries, ER diagram, transactions and lock order are described in [core architecture](docs/architecture/v1-core.md), [inventory publication](docs/architecture/inventory-publication.md) and [query plans](docs/architecture/query-plans.md).

## Product direction

TicketFlow is an independently designed Java backend project for assigned-seat event sales. It focuses on all-or-nothing group holds, safe order settlement, expiration, controlled admission, waitlist allocation and reliable availability views.

The plan has three versions:

| Version | Planned scope |
|---|---|
| V1 | Modular monolith, identity, venues, sessions, MySQL-backed atomic holds, orders, simulated payments, tickets, minimal web demo and tests |
| V2 | Fair admission, Redis-assisted reservation, RocketMQ, transactional outbox, idempotent consumers, smart waitlist, realtime seat map and measured load tests |
| V3 | Observability, tracing, resilience, justified service extraction, transfer/resale simulation, anti-abuse and optional read-only AI operations assistance |

## Intended technical direction

The implemented backend uses Java 21, Spring Boot 4.1.1 and MyBatis Starter 4.0.0. The pinned Boot BOM manages Flyway 12.4.0 (including `flyway-mysql`), Connector/J 9.7.0, Jupiter 6.0.3, Mockito 5.23.0 and Testcontainers 2.0.5. Maven Wrapper 3.3.4 selects Maven 3.9.11 and checks the distribution SHA-256. Container versions are MySQL 8.4.11, Redis 8.10.2 and Temurin 21.0.10_7 JRE.

Spring Security uses the Boot-managed version and its Nimbus JWT resource server. The demo pins React 19.3.0, TypeScript 7.0.2, Vite 8.3.2 and Playwright 1.63.0 with Node 24.19.0 and pnpm 11.25.0. RocketMQ and V3 components remain planned. No JPA data layer is used.

## Core design guarantees

A session seat must not be sold twice. A requested seat group is held in full or not at all. Orders preserve server-side price snapshots and hold deadlines. Replayed requests must not create duplicate settlement effects. Redis views and realtime UI updates do not override authoritative inventory checks.

V1 uses local database transactions. V2 adds reliable asynchronous derived processing without automatically dismantling the core transaction. Selected V3 extensions require separate evidence and boundary design.

## Running and testing

Run commands from the repository root. Requirements: JDK 21; Docker with a reachable Linux daemon and Compose v2 or newer for integration tests/containers. A global Maven install is unnecessary. The first build needs network access to Maven Central; first container runs need registry access.

Windows PowerShell:

```powershell
.\mvnw.cmd -B -ntp test
.\mvnw.cmd -B -ntp -Pintegration verify
.\mvnw.cmd spring-boot:run   # default bootstrap profile: health check only, no ticketing features
```

Linux/macOS:

```sh
bash ./mvnw -B -ntp test
bash ./mvnw -B -ntp -Pintegration verify
bash ./mvnw spring-boot:run   # default bootstrap profile: health check only, no ticketing features
```

`test` runs `*Test` without Docker. `-Pintegration verify` also runs `*IT` through Failsafe against fresh MySQL/Redis containers, including Flyway replay, UTC mapping, rollback, connectivity and dependency failures. Missing Docker fails integration verification; it does not silently skip those tests. Testcontainers removes its own test containers. XML results are under `target/surefire-reports/` and `target/failsafe-reports/`.

With no active profile, `bootstrap` starts at `http://127.0.0.1:8080` without MySQL/Redis. Check `GET /actuator/health`. This is a startup slice with **no ticketing features**: no sign-in, events, seat selection or ordering endpoints. To run the full project, use Docker Compose as described in [Manual start](#manual-start-hands-on-in-the-browser).

For the full local infrastructure:

```powershell
if (-not (Test-Path .env)) { Copy-Item .env.example .env }
# For the hands-on demo set ADMIN_BOOTSTRAP_ENABLED=true and supply synthetic ADMIN_BOOTSTRAP_EMAIL and ADMIN_BOOTSTRAP_PASSWORD.
# Fill DB_PASSWORD, MYSQL_ROOT_PASSWORD, REDIS_PASSWORD, JWT_KEY and TICKET_CREDENTIAL_KEY in .env.
# Generate two independent keys locally (repeat for JWT_KEY and TICKET_CREDENTIAL_KEY): [Convert]::ToBase64String([System.Security.Cryptography.RandomNumberGenerator]::GetBytes(32))
.\mvnw.cmd -B -ntp package
docker compose --env-file .env -f infra/compose.yml up --build -d --wait
docker compose --env-file .env -f infra/compose.yml ps
# Stop the services after the demo
# docker compose --env-file .env -f infra/compose.yml down
```

On POSIX use `test -e .env || cp .env.example .env` and `bash ./mvnw` for the equivalent steps. Compose uses `.env` for interpolation; Maven/Spring do not automatically import that file into the host process. Host-based `local` runs require the same values exported as environment variables. Default host ports are 3306/6379/8080, all published on loopback; override them in `.env` if occupied. Containers use service names and their internal ports. `down` preserves the named data volumes.

| Profile | Behavior |
|---|---|
| `bootstrap` (default) | Starts without infrastructure; health only |
| `local` | Requires MySQL and authenticated Redis; bounded connection/command waits |
| `test` | Same infrastructure wiring; integration fixtures provide random ports and synthetic credentials |
| `production` | Requires explicit infrastructure settings; configuration baseline only |

Required host values: `DB_HOST`, `DB_NAME`, `DB_USERNAME`, `DB_PASSWORD`, `REDIS_HOST`, `REDIS_PASSWORD`, `JWT_KEY`, `TICKET_CREDENTIAL_KEY`. Ports, pool size, Redis timeouts and shutdown grace are documented in `.env.example`; invalid values fail startup. Configuration representations redact credentials. Connections use UTC, and Flyway clean/baseline-on-migrate are disabled. Shared, committed migration versions must be evolved with new migrations.

The runtime Dockerfile copies only `target/ticketflow.jar` and the health probe, runs as UID/GID 10001, and publishes only aggregate health. To reproduce the Compose persistence/image checks after building the jar:

```powershell
pwsh -File ./infra/verify-compose.ps1
```

This verification uses a fresh project, random host ports and synthetic credentials. It restarts MySQL/Redis, verifies data/recovery and removes only its own containers/volumes. PowerShell 7 is required for this helper on Windows and POSIX.

[GitHub Actions](.github/workflows/ci.yml) runs on pushes to `main`, `feat/**` and `codex/**`, on pull requests and on manual dispatch. The `verify` job runs the Java, frontend and browser checks. The `agent` job runs the booking assistant's offline Python tests without paid model calls. Check the run for each new commit before citing results.

## Web demo and synthetic administration

V1 is the first transactional release, not completion of the whole concurrency/distributed/AI project. V2/V3 remain future deliveries.

Sign in with your synthetic bootstrap ADMIN account and open **Manage events** (`/#admin`). The bilingual UI creates venues, sections, seat batches, events, sessions and exact CNY prices through existing APIs, then reviews and confirms atomic publication. The layout editor supports dragging, arrow keys, field editing and deletion of **unsaved drafts only**; saved database seats are read-only. Publication freezes layouts/prices in the backend. Creation APIs are not idempotent: lost or malformed successful responses block writes until the operator refreshes, inspects data and explicitly resumes.

**Fill valid demo times** prepares a fresh open window for a new synthetic session; it never extends an existing session. Replace expired fixtures through normal creation, without database edits or deadline bypasses. `/#api` provides searchable, expandable OpenAPI operations, schemas and placeholder request examples, and sends no write requests. Lists load server pages in batches of 20; search filters loaded events. Administration includes a three-step walkthrough.

Install Node 24.19.0 and pnpm 11.25.0 (`npm install --global pnpm@11.25.0` if needed). From `frontend/` run `pnpm install --frozen-lockfile`, `pnpm test`, `pnpm build`, then `pnpm dev`. Open `http://127.0.0.1:5173`. The Vite development proxy forwards `/api` to `http://127.0.0.1:8080`; copy `frontend/.env.example` to `frontend/.env` to configure the backend URL or public `VITE_API_BASE_URL`. Frontend environment values are public: never put keys or credentials there. A deployed frontend needs an explicit same-origin `/api` reverse proxy or an HTTPS API URL with an exact CORS origin; Vite's proxy is a development facility. Compose CORS can be set with `ALLOWED_ORIGINS`; a host Spring process uses `TICKETFLOW_SECURITY_ALLOWED_ORIGINS` directly.

To create synthetic catalog data, enable the local administrator bootstrap and supply your own synthetic email/password in the root `.env`, then start Compose as above. Run `pwsh -File ./infra/demo-synthetic.ps1`; its credential prompt logs into the ADMIN API. It creates a venue, section, eight physical seats, event, session, CNY price tier and publishes atomically, returning only resource IDs. Running it again creates another independent fixture. It never promotes an existing USER. Do not run this fixture script against real data.

For a fuller catalog, run `pwsh -File ./infra/seed-catalog.ps1` from the repository root. Supply a local synthetic ADMIN account at the prompt or through the process variables `ADMIN_BOOTSTRAP_EMAIL` and `ADMIN_BOOTSTRAP_PASSWORD`. The script publishes ten shows through the local demo API with three rows of eight seats per session. It skips shows with open or upcoming sales. After all sales close, it can add a new session to the same event. The [show list](frontend/src/catalog-shows.json) specifies prices, venues and dates relative to the day of publication.

Register a synthetic USER in the UI, choose a published session, select 1–4 seats, hold, create an order, simulate failure and retry success, then open My tickets. The header's 中文 / English switch defaults to Chinese, or a saved choice. It updates text, document language, session-zone dates and exact CNY amounts without reloading or clearing booking state. Only the language preference is persisted in `localStorage` under `ticketflow.language`; blocked storage still allows switching for the current page. Business names/descriptions retain their original text, except for bilingual display copy for the bundled demo shows. This display copy does not change API values or stored snapshots. The UI localizes music, festival, dance, theatre, family and comedy labels. Custom categories retain their original text. API errors use translated safe code mappings and request IDs, without displaying backend exception messages. Translations and their React context live in `frontend/src/i18n.ts` and `i18n-react.tsx`, with no additional dependency.

The homepage and bundled demo listings use locally stored [Pexels photographs](docs/photo-credits.md). Admin-provided HTTPS posters take priority. Missing or failed images fall back to original artwork. Cards preview an on-sale session and its lowest face value, followed in priority by upcoming and closed sales. Events with all sales closed appear last. The browser loads previews for up to three events concurrently. Preview failures do not block booking. Search loaded events by name, venue or category.

The public session API supplies a venue ID. Featured shows use the bilingual venue names from the show list. Other events use the ID to display a consistent fictional location. Issued tickets show the venue name recorded by the backend. Showtimes and sales windows use the time zone stored for each session, with a single “Venue local time” label above the options. Same-day sales show the date once. Windows that cross midnight show both dates, with years included when needed.

The seat map includes stage direction, separate available/selected/held/sold legends, zoom/reset, horizontal scrolling and keyboard arrow navigation. Selected and held seats have individual prices, with a desktop sidebar and a fixed mobile primary action. Order/payment views show the original deadline, countdown and booking steps. Ticket cards expose no credentials; the authenticated detail panel closes with Escape and restores focus. Layout inspiration comes from [Eventbrite](https://www.eventbrite.com/), [Seats.io](https://demo.seats.io/), [Anchor Tickets](https://www.behance.net/gallery/150832507/Anchor-Tickets-UXUI-Design-Case-Study), [TicketsCandy](https://www.behance.net/gallery/206499565/TicketsCandy-Event-ticketing-and-booking-UI-UX-Design) and [shadcn/ui](https://ui.shadcn.com/examples/dashboard). No reference artwork or source code is copied.

Countdown and seat colors are hints; the server owns deadlines and availability. A lost hold response freezes the original selection and offers a retry with the same idempotency key. Access tokens and replay keys stay in tab memory; refresh uses HttpOnly cookies and masked CSRF. Closing/reloading a tab loses outstanding replay keys; query My orders to recover known orders. Simultaneous independent tabs sharing one refresh cookie can race its one-use rotation; replay revokes the family and requires sign-in.

See [Try the booking flow](#try-the-booking-flow) for the isolated browser commands.

Linux may use `pnpm exec playwright install --with-deps chromium`. If browser download is unavailable and Microsoft Edge is already installed, set `$env:PLAYWRIGHT_CHANNEL='msedge'` for the helper. [Playwright supports installed browser channels](https://playwright.dev/docs/browsers). The helper starts only its own isolated app, MySQL, Redis and Vite process, tests the public admin fixture and runs 17 standard browser checks. The bilingual shortcut test uses simulated responses and makes no paid requests. The other checks cover local photos and venue search, administrator publication through purchase, lost or malformed administrator responses, controlled pagination, localized session cards and sales windows, authored synthetic event copy, search/poster fallback/map controls/long text at mobile widths, checkout and credential focus, competing groups, lost-response replay/mobile and a new purchase after cancellation, bilingual booking/payment/ticket state preservation, saved preferences/loading/empty/error/form states, blocked preference storage, full mobile bilingual purchase, and encoded authentication CSRF/budgets. The helper restarts only its own app between independent browser groups to preserve the default authentication budget, then verifies restart persistence and removes its own resources. Synthetic desktop/mobile screenshots go under ignored `target/`. Credential screenshots and traces are disabled. It requires PowerShell 7, Docker, Node/pnpm on PATH and the browser binary. No Safari/Firefox or production capacity coverage is claimed.

## Optional booking assistant

Use a disposable local environment and synthetic data only. Start the [Java demo](#running-and-testing) with administrator bootstrap and the payment simulator enabled. Use Python 3.13 and uv. The seed command prompts for a synthetic administrator or reads `ADMIN_BOOTSTRAP_EMAIL` and `ADMIN_BOOTSTRAP_PASSWORD` from its process. Run it once per fresh demo. Each run adds two concerts with Saturday and Sunday evening shows, aisles and CNY 120/200 sections.

```powershell
pwsh -File ./infra/seed-booking.ps1
Set-Location agent
uv sync --locked
uv run --locked python -m pytest -q
uv run --locked python -m uvicorn booking.app:app --host 127.0.0.1 --port 8000
```

Set `OPENAI_API_KEY` in the service process environment for live requests. Keep secrets out of frontend configuration. The tests above run offline after dependency installation. Java defaults to `http://127.0.0.1:8080`. For another loopback origin, pass `-BaseUrl` to the seed script and set `TICKETFLOW_BACKEND_URL` in both servers. Start [Vite](#web-demo-and-synthetic-administration) in another terminal. Its `TICKETFLOW_AGENT_URL` defaults to `http://127.0.0.1:8000`.

Sign in as a USER and open **Booking assistant** on Events. Both shortcuts send a question immediately and preserve any draft in the input.

- **What can you do?** explains the assistant’s capabilities locally. It makes no model request and costs nothing.
- **Suggest one ticket** searches on-sale sessions and checks current inventory. In a new conversation, it suggests one available seat with its showtime and price when a match exists. If the model is unavailable, the shortcut can still run the read-only search against Java. A suggestion never holds a seat or places an order.

For a specific request, try “Two adjacent Starlight seats on Saturday evening, 300 yuan total.” Follow up with “Change to Sunday” or “Hold option 1”. Select **Hold this option** to reserve the displayed group directly without a model request. If those seats were taken, search again. After a hold, check the session, seats, total and countdown. **Confirm purchase** sends the order and simulated payment directly from the browser to Java. **Release hold** cancels through Java. Personal order and ticket queries show up to 20 records.

For the terminal client, run `uv run --locked python -m booking.cli` in `agent/`. Enter a short-lived USER access token when prompted. You can hold seats, but checkout requires the browser. Submit an empty line to exit.

### Boundaries and verification

Session isolation, what the model can see, search and adjacency rules, spending caps and the optional paid evaluations are in **[docs/booking-agent.en.md](docs/booking-agent.en.md)**.

## API reference

Request fields, limits and semantics for identity, venues, catalog and publication, reservations, orders, simulated payment and tickets live in **[docs/api.en.md](docs/api.en.md)**. The machine-readable contract is [OpenAPI 3.1.1](docs/openapi.json).

## API, architecture and V1 verification

[OpenAPI 3.1.1](docs/openapi.json) documents the 37 implemented API operations, schemas, example requests/responses, stable errors, JWT/CSRF cookies and simulator restrictions. It is a static contract, without a runtime Swagger dependency. `OpenApiContractIT` compares it with real Spring MVC methods/paths and resolves local references. To validate the document independently from the repository root:

```sh
pnpm --package=@redocly/cli@2.57.0 dlx redocly lint docs/openapi.json --extends=spec
```

The [core architecture](docs/architecture/v1-core.md), [publication protocol](docs/architecture/inventory-publication.md) and [query-plan review](docs/architecture/query-plans.md) explain actual module/ER/transaction/lock/time rules. Request errors distinguish 400/401/403/404/405/409/415/429/500/503 with safe code/message/request ID. 429 includes `Retry-After`; never retry a business write with a new key after an unknown outcome. ECS JSON request logs contain sanitized correlation ID, route template, method, status and duration, with no raw URI/query/headers/body or credential output.

The single-instance fixed-window limiter defaults to 30 auth requests per minute/socket IP, 120 authenticated writes per minute/account and at most 10,000 keys. Configure `AUTH_REQUESTS_PER_MINUTE`, `WRITE_REQUESTS_PER_MINUTE`, `RATE_LIMIT_MAXIMUM_KEYS` with positive bounded values. It resets on restart, is not distributed/fair admission, permits window-edge bursts and may affect shared-NAT authentication traffic. Limits are a protection policy, not measured capacity.

| Verification | Actual scope |
|---|---|
| Maven `test` | Domain/configuration, password/token/credential rules and deterministic concurrent request budgets |
| Maven `-Pintegration verify` | Fresh real MySQL/Redis; publication, hold/order lifecycle, owner checks, integer snapshots, replay, payment/cancel/expiry races, old cleanup versus new owner, real deadlock/whole-transaction retry, injected rollback failures, M6→M7 ticket upgrade and query plans |
| `FullWorkflowIT` | ADMIN HTTP setup → USER registration/login → grouped hold → order → failed/successful concurrent simulation → owned tickets; DB owner/money/status/effect assertions; Redis pause/outage plus overlapping groups/payment/cancel and recovery |
| Frontend `pnpm test` / `pnpm build` | Memory auth/CSRF, single-flight refresh, replay-key preservation, exact money/IDs, 429 delay; TypeScript and production bundle |
| `verify-compose.ps1 -Demo` | Real admin script and Chromium/installed Edge UI workflows, mobile width, unknown-response replay, dependency restart persistence, health and non-root image |

To reproduce the [verification evidence](#verification-evidence), use a clean checkout of the linked `main` revision. Run Maven integration verification, install, test and build the locked frontend, install the Playwright browser, validate OpenAPI, then run `pwsh -File ./infra/verify-compose.ps1 -Demo`. Missing Docker, browser or runtime dependencies cause the corresponding checks to fail.

V1 limits: simulated funds only; no refund, transfer, redemption or credential-key rotation workflow; no fairness queue, waitlist, realtime inventory stream, MQ or distributed rate limiter. The demo loads events/orders/tickets in server pages of 20; it does not provide global server-side search. Credential keys must survive restarts/backups. Firefox/Safari, production deployment, attack-resilience and capacity/load results are unverified. Functional race fixtures are not a throughput benchmark.

## References and attribution

The specification links the primary technical references. Standard patterns are not claimed as new inventions. Attribute any reused third-party code and honor its license. Performance results must be reproducible and actually measured.

QR encoding uses [ZXing](https://github.com/zxing/zxing) under Apache License 2.0; credential storage follows the [Java 21 Cipher contract](https://docs.oracle.com/en/java/javase/21/docs/api/java.base/javax/crypto/Cipher.html). No third-party repository is copied into this project.
