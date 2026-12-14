# TicketFlow

**Fair & Reliable Event Ticketing Platform**

[中文说明](README.zh-CN.md) · [Product specification](PROJECT_SPEC.md) · [Development roadmap](ROADMAP.md)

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

On Linux/macOS use `bash ./mvnw` in place of `.\mvnw.cmd`. For a hands-on demo, [start Compose](#running-and-testing) with a synthetic ADMIN, then follow the [web demo](#web-demo-and-synthetic-administration). Publish a session, sign in as a USER, hold two seats, create an order, simulate failure then success and open both tickets.

### Verification evidence

[Verified revision `37d41f8`](https://github.com/Shenggyyy/ticketflow/commit/37d41f8ad5aaf8eca587be0305be1fc7ee9308f7) on `main` · [Passing GitHub Actions run and logs](https://github.com/Shenggyyy/ticketflow/actions/runs/37110288215)

| Check | Reproduce | Passed on this revision |
|---|---|---|
| Java | `.\mvnw.cmd -B -ntp -Pintegration verify` | 26 unit and 73 integration tests |
| Frontend | `pnpm test` and `pnpm build` in `frontend/` | 22 tests and a production build |
| Browser | Isolated demo above | 8 booking checks and 6 administration/catalog checks |

[HundredUserRaceIT](src/test/java/com/ticketflow/reservation/HundredUserRaceIT.java) released 100 distinct pre-authenticated users from one barrier to request the same available seat through MockMvc, Spring Security and real MySQL. With controlled time and no cancellation or expiry, **1 hold succeeded and 99 requests returned 409 `SEAT_UNAVAILABLE`**. No rate limits, timeouts or system errors occurred. The database contained one hold and one item, with zero sales or tickets. This checks correctness only. It provides no measurements of QPS, TCP throughput, latency percentiles or production capacity.

[FullWorkflowIT](src/test/java/com/ticketflow/order/FullWorkflowIT.java) replays a two-seat hold and order, simulates a failure and submits four concurrent confirmations with different keys. It checks for one successful settlement and two tickets owned by the buyer. See [HoldFlowIT](src/test/java/com/ticketflow/reservation/HoldFlowIT.java) for conflicting requests, [HoldLifecycleIT](src/test/java/com/ticketflow/reservation/HoldLifecycleIT.java) for stale expiry jobs and [SettlementIT](src/test/java/com/ticketflow/payment/SettlementIT.java) for payment versus cancellation or expiry.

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
.\mvnw.cmd spring-boot:run
```

Linux/macOS:

```sh
bash ./mvnw -B -ntp test
bash ./mvnw -B -ntp -Pintegration verify
bash ./mvnw spring-boot:run
```

`test` runs `*Test` without Docker. `-Pintegration verify` also runs `*IT` through Failsafe against fresh MySQL/Redis containers, including Flyway replay, UTC mapping, rollback, connectivity and dependency failures. Missing Docker fails integration verification; it does not silently skip those tests. Testcontainers removes its own test containers. XML results are under `target/surefire-reports/` and `target/failsafe-reports/`.

With no active profile, `bootstrap` starts at `http://127.0.0.1:8080` without MySQL/Redis. Check `GET /actuator/health`. This is a startup slice, not a functioning ticketing service.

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

[GitHub Actions](.github/workflows/ci.yml) runs on pushes to `main`, `feat/**` and `codex/**`, on pull requests and on manual dispatch. Check the run for each new commit before citing results.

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

- FastAPI accepts `POST /agent/chat` with the current access header, a conversation UUID, and language `en` or `zh`. Supply either a message of up to 500 characters or the fields `action` (`hold`) and `optionId` from a current card. The browser requests NDJSON tool progress. Java verifies the account on every turn. Run a single worker. Conversations are scoped by account and UUID, expire after 30 idle minutes and disappear on restart. The service holds no refresh cookie. Reloading the browser loses its conversation ID. Existing holds remain subject to Java expiry.
- The [LangGraph ReAct loop](agent/booking/flow.py) lets the model choose one permitted tool at a time. It uses the returned data to choose the next action or reply. For natural language, the model decides when to request a hold or release. The server checks that the option belongs to the latest set and matches the current filters. Only the active hold in that conversation can be released. The model has no order or payment tool. Each turn allows up to eight model requests within 60 seconds.
- The model can receive the current message, filters, calendar, hold presence, public session and seat summaries, and excerpts from up to six recent exchanges kept in memory. Catalog descriptions are untrusted data. The service keeps authorization headers, personal order and ticket results, and ticket credentials out of model requests. Keep personal information and secrets out of your messages.
- Search checks up to 500 events and fetches sessions for up to 20 title matches. The model can choose among the first four matching sessions by start time. Weekdays use Asia/Shanghai and evening starts at 18:00 venue time. A suitable session yields up to three groups. Prices are summed in integer fen. Adjacency requires the same section, row and block and consecutive positions. For natural language, a seat conflict excludes the whole rejected group and allows two new attempts in the same session. An unknown hold result requires retrying the original request or sending “retry hold” in the same conversation.
- [Model and rates](agent/booking/config.py) are fixed together. Each request allows up to 16,000 bytes of input and 384 output tokens. The local SQLite ledger reserves USD 0.005 before every request, up to USD 0.04 per turn and USD 5 per database. Timeouts still consume a reservation. Earlier reservations keep their original rate. Estimated costs use reported token counts, with cached input priced separately. Recheck rates before changing the model.
- In `agent/`, run `uv run --locked python -m booking.trace` to inspect turn IDs, request counts, missing usage, reserved budget and estimated costs. Append a turn ID to replay sanitized tool arguments and results locally. Protect `agent/runtime/`. Deleting the database resets its budget counter.

### Optional paid checks

See the [sanitized evaluation results](agent/eval-results.md). Use fresh synthetic fixtures for each run and check the remaining budget first. Both checks share the local database when run from the same checkout.

- For the **scenario evaluation**, set `TICKETFLOW_BACKEND_URL` explicitly and run `uv run --locked python evaluate.py --live --confirm-simulated-purchase` in `agent/`. The script creates two users and authorizes one simulated purchase. Its 22 scenarios cover 30 turns, including both shortcuts and a second customer taking selected seats. The conservative ceiling is 240 model requests (USD 1.20 reserved). The evaluator checks the remaining budget before each scenario and stops if it cannot cover that scenario’s maximum. It reports passed, failed and skipped scenarios, unexpected orders, verified releases, tool calls, latency, model requests, missing usage, tokens, reserved budget and estimated cost.
- To test six follow-up messages with a paid model and synthetic seat cards, run `uv run --locked python -m pytest tests/test_react.py -k natural_choice --live-selection` from `agent/`. The maximum reservation is USD 0.24. The default tests use scripted responses.
- The **live browser check** is a separate Playwright test. It runs two live turns, releases one hold and completes one simulated purchase. Allow up to 16 model requests (USD 0.08 reserved). Set `TICKETFLOW_DEMO_URL` to the running Vite origin and `TICKETFLOW_AGENT_URL` to the booking service origin. Run `pnpm exec playwright test assistant.spec.ts` in `frontend/`.

## Identity API

Email identity uses trimmed, lowercase ASCII addresses without provider-specific dot/plus rewriting. Passwords have 12–128 characters and use salted PBKDF2 through Spring Security's versioned encoder. All identifiers in API responses are strings.

Fetch `GET /api/v1/auth/csrf` with browser credentials before every authentication flow. Preserve its HttpOnly `XSRF-TOKEN` cookie and send the returned masked `token` in `X-XSRF-TOKEN` on register, login, refresh and logout. Registration accepts only `email`, `password`, `displayName`; login accepts only `email`, `password`. Unknown properties (including `role`) are rejected.

Login and refresh return a 10-minute Bearer access token and set a 7-day HttpOnly, SameSite=Strict refresh cookie scoped to `/api/v1/auth`. Cookies are Secure except in `local`. Keep access tokens in memory and send `Authorization: Bearer ...` to `GET /api/v1/me` and protected APIs. Refresh rotates once; replay, expiration and logout revoke the family. Logout revokes refresh access; previously issued access tokens retain their short lifetime unless the account is disabled. Disabled accounts are rejected on authenticated requests.

`JWT_KEY` is required: locally generate at least 32 cryptographically random bytes, Base64 encode them, and supply the value outside source control. CORS permits explicit local loopback origins on port 5173; other profiles default to no cross-origin access. Administrator bootstrap is opt-in in `local` through `ADMIN_BOOTSTRAP_ENABLED`, `ADMIN_BOOTSTRAP_EMAIL`, `ADMIN_BOOTSTRAP_PASSWORD`; it never promotes an existing USER or replaces an existing administrator's password.

## Venue administration

Use an ADMIN Bearer token for `POST/GET /api/v1/admin/venues`, `GET /venues/{id}`, `POST/GET /venues/{id}/sections`, `POST /sections/{id}/seats` and `GET /venues/{id}/layout` (all relative to `/api/v1/admin`). Venue creation accepts `name`, `address`, `timezone` (IANA); section creation accepts `name`, `displayOrder`. Seat creation accepts `{seats:[...]}` with `rowLabel`, `seatNumber`, `positionInRow`, `blockKey`, `xCoordinate`, `yCoordinate`, `enabled`. A seat batch belongs only to the path's section and is atomic.

V1 bounds: 100 sections and 5,000 physical seats per venue, 1–100 seats per write, coordinates 0–10,000 with at most 3 decimals, venue list pages 1–100 items. Seat numbers and row positions are unique within a section/row. `blockKey` identifies contiguous blocks separated by aisles; physical seats carry no sale/hold status. Layout returns sections ordered by display order/ID and seats by row/position/ID using two queries regardless of seat count. Empty venues and sections are supported.

## Catalog and publication

ADMIN creates `POST /api/v1/admin/events` (`name`, `description`, `category`, optional HTTPS `posterUrl`), then `POST /admin/events/{id}/sessions` (`venueId`, `startTime`, `salesStartTime`, `salesEndTime`, IANA `timezone`). Dates require UTC/offset timestamps and satisfy `salesStartTime < salesEndTime <= startTime`; creation stays DRAFT. Admin list/detail routes expose drafts; public `GET /api/v1/events`, `/events/{id}`, `/events/{id}/sessions` expose published content only. Event/venue lists use zero-based `page`, bounded `size`; an event has at most 100 sessions.

`POST /api/v1/admin/sessions/{id}/price-tiers` accepts `name`, `amountMinor`, `currency: "CNY"`, and distinct `sectionIds` from that venue. Each section has one price per session. Unit price is 0–2,305,843,009,213,693,951 minor units, bounded for four-seat totals; monetary responses use decimal strings to preserve browser precision. `GET` on the same route lists pricing. `POST /sessions/{id}/publish` under `/api/v1/admin` validates all enabled seats and prices, generates complete inventory and freezes layout/pricing atomically. Replay returns the published session; publishing after the sales deadline fails. Publication before sales open is allowed.

`GET /api/v1/sessions/{id}/seats` returns ordered availability, geometry, price and version without holder identity. Sessions have separate inventory even when sharing physical seats. Infrastructure profiles use database UTC time through a replaceable `Clock`; timestamps retain microsecond precision and session responses include the local offset display. See [the inventory publication decision](docs/architecture/inventory-publication.md) for module ownership, snapshots and transaction boundaries. Published-layout editing and paid-event refunds are outside this flow.

## Reservation API

An authenticated Bearer caller can `POST /api/v1/holds` with `{sessionId,seatIds}` (1–4 distinct session-inventory IDs) and an `Idempotency-Key` of 8–128 ASCII letters/digits or `. _ : -`. The server checks the current sale window after locking each seat by ascending primary key. Every seat is held and snapshotted in one transaction, or none are. Prices and user identity cannot be supplied by the client. Reusing the same key and seat set returns the original hold/deadline, including after cancellation/expiry; changing the request with that key returns 409. Failed transactions do not retain a completed result.

`GET /api/v1/holds/{id}` returns the owner's hold, immutable item prices, original deadline and server time. `DELETE` cancels only unpaid holds, is replay safe, and hides another user's hold with 404. Holds default to 10 minutes (`HOLD_MINUTES`, 1–30); no order creation or client timer extends this deadline. An existing valid hold can outlast the sale-creation window. The scheduler scans at most 100 candidates every 15 seconds (`HOLD_CLEANUP_DELAY_MS`, 10,000–30,000), rechecks each under hold/ordered-seat locks, and only releases rows still HELD by that hold. Tests invoke workers explicitly with scheduling disabled. Expired rows may remain visibly HELD until cleanup; they are never eligible for late settlement.

Hold lifecycle orchestration lives in `order.application`, using reservation application ports. Every existing-hold lifecycle transaction locks the hold, its existing order if present, and ordered seat rows. Write transactions use READ COMMITTED, explicit point locks and a 3-second InnoDB lock wait. Only MySQL deadlock (1213) and lock-timeout (1205) failures retry the complete transaction, at most three attempts. Exhausted contention returns 503 separately from a 409 seat conflict. Eight-client functional races and real connection lock/deadlock tests establish bounded invariants, not capacity or throughput claims.

## Order API

`POST /api/v1/orders` accepts only `{holdId}` from an authenticated owner. It checks ACTIVE status, the original deadline and current ownership of every locked seat, copies hold prices and seat display snapshots, and uses checked integer addition. The hold remains ACTIVE while the order is PENDING_PAYMENT. A unique hold-to-order relationship and the hold lock arbitrate concurrent creation; repeated requests return the original order even after cancellation/expiration, without extending its deadline. No separate request key is needed: the owned hold is the operation's stable identity.

`GET /api/v1/orders/{id}` and `GET /api/v1/me/orders?page=0&size=20` expose only owned orders; page size is 1–100. IDs and minor-unit amounts are decimal strings. `DELETE /api/v1/holds/{id}` cancels both the unpaid order and hold in one transaction. The existing expiry worker likewise expires both and safely releases seats. Deadline eligibility is enforced on writes even before scheduled cleanup catches up.

## Simulated payment API

Set `PAYMENT_SIMULATOR_ENABLED=true` explicitly in `local`/`demo`/`test` to expose `POST /api/v1/payments/{orderId}/confirm` and `/fail`. The example local Compose configuration opts in; the application default is disabled. Production cannot enable the simulator, including when combined with a local profile. These routes require the authenticated owner and `Idempotency-Key`; omit the body or send `{}`. Unknown fields such as client amounts are rejected. No real payment provider, network call or funds are involved.

Each failed attempt is persisted, leaves the valid hold/seat reservation intact, and can be retried with a new key until the original deadline. Same-key replay returns that attempt; a changed order/outcome with the key returns 409. Successful confirmation atomically writes the payment, PAID order, CONVERTED hold, SOLD seats and one minimal ticket entitlement per order item. Concurrent distinct keys cannot settle twice; after payment a new key returns the recorded successful attempt. The final eligibility check uses fresh server time after lifecycle locks; `now >= deadline` rejects late settlement. The original key and owned order reads recover a lost response. Owned ticket queries and protected credentials are documented below.

## Ticket API and credentials

`GET /api/v1/me/tickets?page=0&size=20` lists owned entitlements and immutable event/session/venue/seat/price display snapshots, with no credential. `GET /api/v1/tickets/{id}` returns the owner's ticket and opaque `ticketCode`; `GET /api/v1/tickets/{id}/qr` returns its PNG representation with the same Bearer authorization. Another user's ticket returns 404, inactive credentials return 409, and API responses use `Cache-Control: no-store`. A QR image carries a credential; no redemption or anti-replay service is implemented.

`TICKET_CREDENTIAL_KEY` is a required, independent, Base64-encoded 32-byte key. Keep it securely with database backups and retain it across restarts; JWT rotation does not affect ticket credentials. Losing or arbitrarily replacing it makes existing credentials unreadable. Key rotation requires a separately designed migration. Ticket codes use 32 random bytes; the database stores SHA-256 hashes and AES-GCM ciphertext, with a fresh IV and ticket/owner associated data. Codes are never emitted in logs or list responses. ZXing core 3.5.4 provides QR encoding; Java 21's standard Cipher provides encryption.

M6 paid entitlements keep their IDs and unique order-item/seat relationships during the M7 upgrade. Existing display fields are snapshotted at migration time, and their credentials initialize once on the first authorized detail request. New settlement creates the ticket, display snapshot and protected credential within the original transaction; failures roll back settlement. Concurrent repeated issuance returns the existing entitlement rather than creating another.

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
