# V1 core architecture / V1 核心架构

V1 is a modular monolith with one MySQL datasource and transaction manager. Controllers use application services; a module's mapper stays private to that module. Cross-module application ports join the caller's transaction with `MANDATORY` for critical writes. No network payment call occurs inside settlement: the gateway is an explicitly enabled simulator. Redis supports bounded connectivity/aggregate health; it is never inventory authority in V1.

V1 是共享一个 MySQL 数据源和事务管理器的模块化单体。Controller 调用 application service；Mapper 保留在所属模块。跨模块 application port 的关键写入用 `MANDATORY` 加入调用方事务。结算中没有真实支付网络调用，gateway 是显式启用的模拟器。Redis 用于有界连通/聚合健康检查，在 V1 中不裁决库存。

```mermaid
flowchart LR
  Browser[React demo] --> Identity[identity: authentication]
  Browser --> Catalog[catalog: venues/events/prices/publication]
  Browser --> Order[order: checkout/lifecycle]
  Catalog --> Reservation[reservation: authoritative inventory/holds]
  Order --> Reservation
  Order --> Payment[payment: simulated attempts]
  Order --> Ticket[ticket: owned entitlements/credentials]
  Ticket --> Catalog
  Identity --> DB[(Shared MySQL transaction manager)]
  Catalog --> DB
  Reservation --> DB
  Order --> DB
  Payment --> DB
  Ticket --> DB
```

Arrows between modules are application contracts, not shared repositories. Publication uses venue → session → event locks, validates the bounded layout and complete section pricing, and atomically writes sales/inventory snapshots, freezes geometry and publishes. This configuration protocol is separate from the booking lifecycle.

模块间箭头代表 application 契约，不代表共享 repository。发布锁顺序为场馆 → 场次 → 活动，验证有界布局和完整分区价格，同事务写入销售/库存快照、冻结几何并公开；配置协议与购票生命周期分开。

```mermaid
erDiagram
  USERS ||--o{ SEAT_HOLDS : owns
  VENUES ||--o{ SECTIONS : contains
  SECTIONS ||--o{ PHYSICAL_SEATS : contains
  EVENTS ||--o{ SESSIONS : schedules
  VENUES ||--o{ SESSIONS : hosts
  SESSIONS ||--o{ SESSION_SEATS : publishes
  PHYSICAL_SEATS ||--o{ SESSION_SEATS : snapshots
  SESSIONS ||--o{ PRICE_TIERS : prices
  SEAT_HOLDS ||--|{ SEAT_HOLD_ITEMS : snapshots
  SEAT_HOLDS ||--o| ORDERS : creates
  ORDERS ||--|{ ORDER_ITEMS : snapshots
  ORDERS ||--o{ PAYMENT_ATTEMPTS : attempts
  ORDERS ||--o| SUCCESSFUL_PAYMENTS : settles
  ORDER_ITEMS ||--o| TICKETS : grants
  SESSION_SEATS ||--o| TICKETS : unique_entitlement
  TICKETS ||--|| TICKET_SNAPSHOTS : displays
```

The diagram shows the normal application cardinalities; composite FKs bind order to owned hold/session, order items to both hold snapshot and session inventory, ticket to owned order and exact item/seat, and SOLD inventory to the same order item. Unique constraints enforce one order per hold, one successful settlement per order, and one ticket per order item/session seat. `idempotency_records` is unique by user/scope/key with a canonical request hash and committed result ID. Refresh families/tokens are hashed and coordinated under their family lock. V13 preserves older M6 entitlements and backfills display data; only those older rows can initially lack credentials until first authorized initialization.

图表示正常 application 基数；复合 FK 绑定订单与归属明确的 hold/场次、订单项与 hold 快照及库存、票与归属订单及确切订单项/座位，以及 SOLD 库存与同一订单项。唯一约束保证一 hold 一订单、一订单一次成功结算、一订单项/场次座位一票。幂等记录按 user/scope/key 唯一，保存规范请求哈希和提交后的结果 ID。刷新 family/token 保存哈希并在 family 锁下协调。V13 保留旧 M6 权益并补展示快照；仅这些旧行可在首次授权初始化前缺少凭证。

## Locking, time and failure / 锁、时间与故障

New hold: claim user/scope/key → ascending inventory primary-key point locks → validate entire set/current sales window → write hold, item snapshots, inventory and replay result → commit. It never acquires a previous hold lock after a seat lock. Cancellation/expiry: hold → existing order → ascending seats → guarded release. Order creation: hold → existing order → ascending seats → fresh deadline check → immutable items/total. Settlement: hold → existing order → claim payment replay key → ascending seats → fresh deadline check → attempt/settlement writes. The relative order of shared lifecycle locks remains hold → order → seats.

新 hold：领取幂等记录 → 主键升序逐座位点锁 → 验证整个集合和销售窗口 → 写 hold/快照/库存/结果 → 提交；不在座位锁之后反锁旧 hold。取消/到期：hold → 既有订单 → 升序座位 → 带归属条件释放。下单：hold → 既有订单 → 升序座位 → 新期限校验 → 不可变订单项/总额。结算：hold → 既有订单 → 领取支付幂等记录 → 升序座位 → 新期限校验 → 支付和结算写入；共享生命周期锁的相对顺序保持 hold → 订单 → 座位。

```mermaid
sequenceDiagram
  participant UI as Browser
  participant O as CheckoutService
  participant DB as MySQL transaction
  UI->>O: confirm owned order + stable key
  O->>DB: BEGIN READ COMMITTED
  O->>DB: lock hold, order, replay claim, ascending seats
  O->>DB: SELECT UTC_TIMESTAMP(6)
  alt now >= original deadline or invalid ownership/status
    O->>DB: ROLLBACK
    O-->>UI: classified error + request ID
  else eligible simulated success
    O->>DB: attempt SUCCEEDED, seats SOLD, hold CONVERTED
    O->>DB: order PAID, unique success, tickets/snapshots/credentials
    O->>DB: replay result + COMMIT
    O-->>UI: committed attempt
  end
```

`DatabaseClock` reads UTC MySQL time after required locks; `now >= deadline` is expired even if the 15-second cleanup has not run. Ordering/cancel/payment never renew the hold. SQL `DATETIME(6)` maps explicitly through UTC to `Instant`; IANA zones are display metadata. MyBatis local cache is `STATEMENT`, avoiding reuse of pre-lock snapshots. Bounded expiry selects up to 100 candidates and handles each in a separate short transaction; release requires `status=HELD AND hold_id=this_hold`, so stale cleanup cannot release a new owner or SOLD seat.

`DatabaseClock` 在必要行锁后读取 UTC 数据库时间，`now >= deadline` 即到期，不依赖 15 秒清理任务是否已执行。下单/取消/付款不续期。SQL `DATETIME(6)` 显式按 UTC 转成 `Instant`，IANA 时区用于显示。MyBatis `STATEMENT` 缓存避免复用锁前旧读。到期任务每批最多 100 条、每 hold 独立短事务；释放要求 HELD 且仍归本 hold，旧任务不能释放新 owner 或 SOLD 座位。

Only translated lock failures containing real MySQL 1213/1205 retry the whole outer transaction, at most three attempts with 10/20 ms backoff. Exhaustion returns 503, not a fabricated stock conflict. Any settlement write failure rolls back attempt, inventory, hold, order, successful-payment marker, ticket snapshots/credentials and replay claim together. Unknown network responses do not prove rollback: replay the same request key or query the owned order. Failed simulation records a failed attempt while retaining the original hold; no real funds are touched.

仅包含真实 MySQL 1213/1205 的锁异常会重试完整外层事务，最多三次、退避 10/20 ms；耗尽返回 503，不伪造库存 409。任一结算写入失败会整体回滚支付、库存、hold、订单、成功标记、票快照/凭证和幂等领取。网络响应未知不代表回滚：复用 key 或查询本人订单。模拟失败保留失败尝试和原 hold，不涉及真实资金。

## Credentials and diagnostics / 凭证与诊断

Maintained Spring Security components verify JWT signature/expiry/issuer/audience and current account status. Authentication writes require masked CSRF plus HttpOnly Cookie; local HTTP exceptions are rejected when production is active. Ticket credentials use 32 random bytes, SHA-256 plus AES-GCM storage with a fresh 96-bit nonce and ticket/owner AAD. Keep the independent 32-byte credential key with database backups; changing or losing it makes existing credentials unreadable. QR output is owner-authorized and no-store, without a redemption promise.

Spring Security 组件验证 JWT 签名/期限/issuer/audience 和当前账户状态。认证写入需要 masked CSRF 与 HttpOnly Cookie；激活 production 时拒绝本地 HTTP 例外。票凭证用 32 随机字节，保存 SHA-256 与 AES-GCM 密文，每次使用新 96 位 nonce 和票/owner AAD。独立 32 字节凭证密钥须与数据库备份安全保管，丢失或任意替换会使旧凭证不可读。QR 只供 owner、禁止缓存，没有核销承诺。

ECS JSON request logs include sanitized request ID, server route template, method, status and nanosecond duration. They omit raw URI, query, headers, bodies, user IDs and credentials; pre-controller failures use `/api/unmatched`. Logging retention/production collection remain deployment work. The in-memory fixed-window limiter protects auth by socket IP and authenticated writes by verified account, bounds its key map, and returns 429/Retry-After. It resets on restart, is not shared across replicas, can affect shared NAT auth traffic and allows window-edge bursts. Do not treat its defaults as capacity measurement or fair admission.

ECS JSON 请求日志包含清洗的 request ID、服务器路由模板、method、状态和纳秒耗时，不记原始 URI/query/header/body、用户 ID 或凭证；controller 前拒绝记为 `/api/unmatched`。生产日志采集与保留期属于部署工作。内存固定窗口限流按 socket IP 保护认证、按已验证账户保护写入，有界 key 表并返回 429/Retry-After。重启重置、多实例不共享、共享 NAT 认证可能受影响、窗口边界允许突发；默认值不是容量测量或公平准入。

Evidence / 证据：`FullWorkflowIT`, `SettlementIT`, `HoldFlowIT`, `HoldLifecycleIT`, `RowLockingIT`, `TicketIT`, `TicketUpgradeIT`, `ErrorContractIT`, `OpenApiContractIT`, `QueryPlanIT` and the real Playwright/Compose demo. Redis pause tests keep the fixture endpoint fixed; Compose separately checks dependency restart/recovery. All are synthetic functional checks, not load or production validation. See [query plans](query-plans.md) and [OpenAPI](../openapi.json).
