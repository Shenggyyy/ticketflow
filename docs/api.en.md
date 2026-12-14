# TicketFlow API reference

[← Back to README](../README.en.md)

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

`GET /api/v1/sessions/{id}/seats` returns ordered availability, geometry, price and version without holder identity. Sessions have separate inventory even when sharing physical seats. Infrastructure profiles use database UTC time through a replaceable `Clock`; timestamps retain microsecond precision and session responses include the local offset display. See [the inventory publication decision](architecture/inventory-publication.md) for module ownership, snapshots and transaction boundaries. Published-layout editing and paid-event refunds are outside this flow.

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
