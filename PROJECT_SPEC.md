# TicketFlow — 完整项目规格 / Complete Project Specification

**产品定位 / Product:** Fair & Reliable Event Ticketing Platform
**范围 / Scope:** V1 → V2 → V3；此文件是设计要求，不是已实现能力或压测报告。
**Status:** This specification covers the implemented V1 core and planned V2/V3 extensions. It is not a completion report; acceptance depends on actual source, executed verification and the delivered revision. V1 completion does not mean the full project goal has been achieved.

**状态：** 本规格同时描述已实现的 V1 核心与计划中的 V2/V3。是否通过验收须核对真实源码、已执行验证和交付版本；V1 完成不代表整个项目目标已达成。
**开发次序 / Sequence:** [ROADMAP.md](ROADMAP.md)。中文与英文段落表达同一规则；冲突时先澄清，不自行选择宽松版本。

## 1. 产品目标与非目标 / Product goals and non-goals

TicketFlow 面向演出、体育赛事和活动的指定座位售票。它解决的不是“增删改查票”，而是用户争抢同一资源时，怎样公平准入、成组锁座、安全结算、过期释放、自动候补，并给用户可靠的状态反馈。主实现语言为 Java；UI 用于演示完整业务，不以复杂页面开发代替后端深度。

TicketFlow sells assigned seats for events. Its engineering problems are controlled admission, all-or-nothing group holds, safe checkout, expiration, waitlist allocation and reliable availability views. Java backend engineering is the focus; a small UI demonstrates the behavior.

原创贡献来自独立的领域规则、算法选择、故障处理、测试和实测取舍，不把排队、Outbox 或幂等这样的通用模式称为首次发明。允许参考官方文档与有合适许可的开源实现；不整仓复制改名，不伪造作者贡献。实际采用的第三方代码必须保留其要求的许可与归属，重要借鉴在正常技术文档中说明。

Originality means independently justified product and engineering choices, not inventing names for standard patterns. Use permitted dependencies and attributed references. Do not relabel a cloned repository or claim other authors' implementation as original work.

**一期不做 / Out of V1:** 真实支付、退款/转售、短信收费接口、动态加价、Kubernetes、服务注册中心、分库分表、事件溯源、跨服务事务。只使用合成用户和活动数据。后续 AI 是可选只读运营增强，不负责定价、扣库存或收款。

## 2. 版本边界 / Version boundaries

| 版本 / Version | 范围 / Scope | 架构与验收重点 / Architecture and evidence |
|---|---|---|
| V1, M0–M9 | 认证、场馆、场次、锁座、订单、模拟支付、票、演示 UI、测试 | 模块化单体；MySQL 本地事务；完整业务和并发正确性 / Modular monolith, local ACID, complete workflow |
| V2, M10–M17 | 公平准入、Redis/Lua 辅助预占、RocketMQ、Outbox、可靠消费、候补、实时座位、压测 | 可保留单体与独立 worker；只让适合的派生处理最终一致 / Keep the core transaction; asynchronous derived work |
| V3, M18–M24 | 观测、Tracing、韧性、选择性拆服务、转让/模拟转售、反滥用、可选 AI | 有证据才拆服务；真实故障演练；明确模拟与生产边界 / Evidence-driven extraction and operational experiments |

产品 V2/V3 不自动改变 HTTP `/api/v1`。API 版本因不兼容接口变化而定。V3 可在有理由并明确决定后延期，不影响展示真实完成的 V1/V2。

Product versions are separate from API versions. A complete V1/V2 is independently demonstrable; advanced V3 work is not a prerequisite for describing verified results.

## 3. 技术基线与版本核验 / Technology and compatibility

| 层 / Layer | 基线 / Baseline | 约束 / Constraint |
|---|---|---|
| Language/build | Java 21, Maven Wrapper | 固定 Java 基线；Windows 与 POSIX 命令都可复现 / Reproducible wrapper commands |
| Web | Spring Boot, MVC, Validation | 起初讨论的 Boot 3.5.x 为待核验候选，不是长期维护承诺 / Previously proposed series is a candidate |
| Security | Spring Security, JWT, PasswordEncoder | 优先受维护的 JWT decoder/resource-server 配置；不手写密码学 / Use maintained primitives |
| Persistence | MyBatis, MySQL InnoDB, Flyway | 显式 SQL，固定兼容版本；不混用 JPA 重写数据层 / Explicit transaction-sensitive SQL |
| Cache/admission | Redis | V1 非库存权威；V2 辅助层 / Not the sole inventory authority |
| Messaging | RocketMQ, from M12 | 默认仅一个 MQ；更换需要明确理由和批准 / One approved broker |
| Verification | JUnit/Jupiter, Mockito, MockMvc, Testcontainers | 版本服从经核实的 Spring 依赖组合；真实 MySQL 并发测试 / Compatible test stack |
| Demo | React + TypeScript | 最小可用前端；无多套前端框架 / Minimal product UI |
| Delivery | Docker Compose, GitHub Actions | 本地与 CI 都有可复现路径 / Reproducible local and CI runs |
| V3 | OpenTelemetry, Prometheus, Grafana, justified Resilience4j | 到对应 Unit 才加入 / Introduce only when due |

开工前核验 Spring 官方要求、支持状态与 MyBatis starter、Flyway/MySQL、OpenAPI、测试库的兼容性。官网列出某个“stable”版本不等于它仍有社区支持。精确版本写入实际构建/镜像配置，禁止生产依赖或镜像使用 `latest`。不因为“新版存在”就静默改变主版本；不能联网则明确缺少核验。

Verify current official compatibility and support before selecting exact versions. Pin the approved combination in the build and images. Do not infer support from a documentation selector or silently change a major baseline. See reference links at the end.

## 4. 总体架构与模块职责 / Architecture and ownership

```text
React UI / REST clients
          |
Spring Boot modular monolith
          |
 identity   catalog   reservation   order   payment   ticket   notification
          |                       |
          +------ MySQL ----------+       Redis (supporting cache/limits)

V2: business transaction + outbox -> RocketMQ -> waitlist / realtime / notifications
V3: selected boundary may become a service after a contract and recovery design
```

| 模块 / Module | 拥有的数据与职责 / Responsibility |
|---|---|
| identity | 用户、凭据、认证、授权、刷新会话 / Users, authentication, refresh sessions |
| catalog | 场馆布局、活动、场次、价格、发布 / Physical layout and sellable session definition |
| reservation | 场次座位、临时持有、原子锁定、释放 / Authoritative inventory and holds |
| order | 订单、快照、结算编排 / Orders and checkout orchestration |
| payment | 模拟支付尝试、幂等与结果 / Simulator attempts and idempotency |
| ticket | 票权益、展示凭证、所有权 / Ticket entitlement and credentials |
| notification | 通知投影或 mock；不是交易正确性的一环 / Optional derived notifications |
| shared | 极少量通用基础设施；不得变成杂物间 / Small shared technical primitives |

包按业务组织，模块内部按需要使用 `api/application/domain/infrastructure`。模块只通过明确应用接口协作，不调用另一模块的 Mapper。默认由 `order.application` 的 checkout 编排调用 reservation/payment/ticket 的应用接口，形成无环依赖。若实现需要别的放置方式，先解释；不要引入循环注入或 `@Lazy` 掩盖边界问题。

Use feature packages and narrow application interfaces. The default checkout orchestrator lives in the order application layer and coordinates reservation, payment and ticket interfaces. Repository implementations remain module-owned. Do not use circular injection to conceal a faulty dependency graph.

```text
src/main/java/com/ticketflow/
  TicketFlowApplication.java
  identity/ catalog/ reservation/ order/ payment/ ticket/ notification/ shared/
src/main/resources/
  application.yml
  db/migration/
  mapper/                         # only if XML mappings are chosen
src/test/
frontend/                         # M8
infra/                            # M0.5 and later
load-tests/                       # M17; earlier focused benchmark only as needed
docs/architecture/                # actual product decisions, only when useful
```

模块化单体不意味着之后可以无成本拆服务。V1 共享数据源和事务管理器是明确选择；服务拆分需要重新设计数据所有权、失败补偿与契约。

## 5. 领域关系与约定 / Relationships and conventions

```text
Venue -> Section -> Seat (physical)
Event -> EventSession -> PriceTier
EventSession + Seat -> SessionSeat (sellable inventory)
User -> SeatHold -> SeatHoldItem -> SessionSeat
SeatHold -> Order -> OrderItem -> SessionSeat
Order -> PaymentAttempt
OrderItem -> Ticket
User -> RefreshSession
```

默认每次请求一个场次、1–4 个不重复座位；hold 10 分钟可配置。样例货币 CNY，金额为分；保留货币字段，不在 V1 做汇率转换。所有 ID 在 API 中按稳定约定表达，大整数不得被前端 Number 静默截断。下列字段为语义契约，不强迫不必要的重复列；关联与唯一性必须落实。

The default policy is 1–4 distinct seats in one session and a configurable ten-minute hold. Use CNY minor units in examples, with currency preserved. Avoid JavaScript precision loss for large identifiers. Schema fields below define semantics, not a requirement to duplicate derivable data blindly.

### 5.1 Identity

**User / `users`:** `id`, `email_normalized`, `password_hash`, `display_name`, `role`, `status`, `created_at`, `updated_at`。

邮箱标准化策略明确且一致，唯一约束防止并发重复注册；注册永远创建 USER，不采信请求中的角色。管理员通过本地受控引导创建，不在仓库放固定生产密码。

Normalize email consistently and enforce uniqueness. Registration cannot assign ADMIN. Administrator bootstrapping is explicit and local, never a committed production credential.

**RefreshSession / `refresh_sessions`:** `id`, `user_id`, `token_hash`, `family_id`, `expires_at`, `revoked_at`, `replaced_by`, timestamps。

只存刷新令牌哈希；轮换要处理并发/replay，过期与 logout 真正撤销。浏览器使用 HttpOnly refresh cookie 时明确 SameSite/Secure 与 CSRF 方案；本地 HTTP 的例外仅限 local profile。CORS 不是鉴权。

Hash refresh tokens and implement rotation/revocation. Cookie-based refresh needs an explicit CSRF policy. CORS does not establish authorization.

### 5.2 Venue and catalog

**Venue / `venues`:** `id`, `name`, `address`, `timezone`, timestamps。

**Section / `sections`:** `id`, `venue_id`, `name`, `display_order`；`UNIQUE(venue_id,name)`。

**Seat / `seats`:** `id`, `section_id`, `row_label`, `seat_number`, `position_in_row`, `block_key`, `x_coordinate`, `y_coordinate`, `enabled`。唯一性为 `(section_id,row_label,seat_number)`。`block_key` 区分同一排被过道隔开的连续区段；不把主键连续当作物理连座。

Seat describes physical geometry only, never HELD or SOLD. Explicit position and block topology support later adjacency matching.

**Event / `events`:** `id`, `name`, `description`, `category`, `poster_url`, `status`, timestamps。

**EventSession / `event_sessions`:** `id`, `event_id`, `venue_id`, `start_time`, `sales_start_time`, `sales_end_time`, `timezone`, `status`, timestamps。

约束 `sales_start < sales_end <= start_time`，V1 状态 `DRAFT/PUBLISHED/CLOSED`。发布不等于当前已在售，售票必须同时通过时间窗口检查。不承诺有偿订单的活动取消退款流程。

A published session is not necessarily on sale: status and time window both matter. Paid-event cancellation/refund workflows are out of V1.

**PriceTier / `price_tiers`:** `id`, `session_id`, `name`, `amount_minor`, `currency`；`UNIQUE(session_id,name)`。金额非负，订单加总校验溢出；一期场次只用一个货币。公开售票后冻结布局/价格，变更需新设计，不悄悄重定价历史 hold。

### 5.3 Reservation

**SessionSeat / `session_seats`:** `id`, `session_id`, `seat_id`, `price_tier_id`, `status`, `hold_id` nullable, `sold_order_item_id` nullable, `version`, timestamps。

`UNIQUE(session_id,seat_id)`；seat 必须属于场次场馆、price tier 必须属于同一场次。通过应用验证及可行的复合外键/约束保护。AVAILABLE 无活跃 hold；HELD 指向当前 ACTIVE hold；SOLD 不可走普通超时释放。

**SeatHold / `seat_holds`:** `id`, `user_id`, `session_id`, `status`, `expires_at`, timestamps。

**SeatHoldItem / `seat_hold_items`:** `hold_id`, `session_seat_id`, `unit_amount_minor`, `currency`；`PRIMARY KEY(hold_id,session_seat_id)`。历史 item 可多次引用后来再次可售的 seat，不在此表给 seat 设全历史唯一。

A hold item is a historical snapshot. Availability is decided by the current SessionSeat, not by the existence of an old hold item.

**RequestIdempotency / `request_idempotency`（首个需要持久幂等的接口时加入 / when needed）:** `actor_id`, `operation`, `idempotency_key`, `request_hash`, `resource_id`, `state`, timestamps；`UNIQUE(actor_id,operation,idempotency_key)`。

同 key 同请求重放同一逻辑结果；同 key 不同参数返回 409。并发首次请求依靠数据库唯一性与事务仲裁，不能“先查没有，再无保护插入”。失败事务不能遗留假成功结果；保留期和失败重试规则必须说明。

### 5.4 Orders, payments and tickets

**Order / `orders`:** `id`, `user_id`, `hold_id`, `status`, `currency`, `total_amount_minor`, `expires_at`, `paid_at`, timestamps。`UNIQUE(hold_id)`。创建订单不延长 hold；金额从服务器快照求和。

**OrderItem / `order_items`:** `id`, `order_id`, `session_seat_id`, `unit_amount_minor`, `currency`, display snapshot if necessary；`UNIQUE(order_id,session_seat_id)`。

**PaymentAttempt / `payment_attempts`:** `id`, `order_id`, `amount_minor`, `currency`, `status`, `provider`, `provider_reference`, `idempotency_key`, `request_hash`, timestamps。允许失败后新 attempt；相同请求不重复成功。订单行锁协调并发不同 key 的成功确认；可用 `successful_payments(order_id UNIQUE, attempt_id UNIQUE)` 等小型记录作数据库兜底，避免错误地限制“整个订单永远只能有一次失败或成功尝试”。

Use attempts rather than confusing one order with one possible payment call. Different retry keys must still not settle the same order twice. The simulator is not a real acquiring service.

**Ticket / `tickets`:** `id`, `order_item_id`, `session_seat_id`, `owner_user_id`, `ticket_code_hash` or protected credential representation, `status`, `issued_at`。V1 `UNIQUE(order_item_id)`、`UNIQUE(session_seat_id)`，不可预测的唯一凭证。`ISSUED/VOIDED` 为初始状态，使用/核销如实现必须有独立原子接口；二维码只是承载凭证，不天然防重放。

In V1 a ticket represents one entitlement. A QR image is not itself replay protection. M22 separates stable entitlement from versioned credentials and ownership history; it does not simply delete uniqueness to permit duplicate active tickets.

### 5.5 类型、时间与索引 / Types, time and indexes

使用 `BIGINT` 最小货币单位、Java `long` 配合溢出检查；不使用 `double`。UTC 可采用 `DATETIME(6)` + 明确 JDBC/连接时区映射；`Instant` 是 Java 类型，不是 SQL 列类型。存 IANA zone ID 用于展示，API 时间带偏移/UTC。业务时间通过统一 `Clock`/时间源，测试可控制；生命周期截止判断优先一致的数据库时间策略，不能混用漂移客户端时间。

Use explicit UTC conversion and a testable time source. Define the SQL-to-Java mapping rather than relying on machine-local defaults. Currency and deadlines belong to the server.

索引至少评估 `seat_holds(status,expires_at,id)`、`orders(user_id,created_at,id)`、`session_seats(session_id,status,id)` 和关键唯一约束。M9 用 EXPLAIN 实证优化，不在每个字段上机械建索引。Flyway 迁移一旦成为已提交且共享的版本，不回改旧迁移；新增迁移演进。

## 6. 状态机 / State machines

```text
SessionSeat: AVAILABLE -> HELD -> SOLD
                      HELD -> AVAILABLE  (only unpaid cancellation/expiry)
SeatHold: ACTIVE -> CONVERTED | CANCELLED | EXPIRED
Order: PENDING_PAYMENT -> PAID | CANCELLED | EXPIRED
PaymentAttempt: INITIATED -> SUCCEEDED | FAILED
Ticket (V1): ISSUED -> VOIDED (no automatic resale/refund flow)
```

每次状态转换校验当前状态和操作者，非法转换不直接更新。`CONVERTED` 指结算完成，不是刚创建订单。支付失败不自动释放仍有效 hold；允许重新尝试到原 deadline。

Transitions are guarded. CONVERTED means successfully settled, not merely converted into an unpaid order. A failed attempt leaves a valid hold until retry, cancellation or expiry.

## 7. 核心不变量 / Core invariants

1. 一个场次座位最多一个当前 hold，最多一份有效已售权益 / At most one current hold and sold entitlement per session seat.
2. 一组请求全成功或全回滚；缺 seat、混场次、重复 ID 均拒绝 / All-or-nothing holds with complete input validation.
3. 订单、hold、票只能由获准用户访问；价格和身份不由请求覆盖 / Server-side ownership and pricing.
4. 创建订单不续期；支付不得复活过期/取消 hold / Order creation never extends a hold.
5. 过期任务只释放仍属于该 hold 的 HELD 座位 / Stale expiry cannot release a newer owner's seat.
6. 幂等重试不会多建订单、多扣款、多出票 / Replay-safe effects, even with different concurrent payment keys.
7. Redis/UI/消息不是最终售出授权 / Final inventory confirmation is authoritative in MySQL by default.
8. 每个上线的中间 Unit 也遵守必要安全规则；不能等后续“加锁 Unit”才防并发 / No knowingly unsafe intermediate endpoint.

## 8. V1 原子锁座协议 / Atomic reservation protocol

创建 hold：验证身份、场次、数量/去重、售票时间；在同一事务中按 `SessionSeat` 主键的确定顺序锁定全部目标行。1–4 个座位可采用逐个主键点查询 `FOR UPDATE`，使实际加锁顺序可检查；仅排序 Java 数组再发任意 SQL 不构成加锁顺序证明。[R1][R2]

For a small seat set, explicit ordered point locking is an acceptable baseline. Inspect the real SQL/index access. Sorting inputs alone does not prove that an arbitrary query acquires locks in that order.

```text
begin transaction
  claim idempotency key (where applicable)
  lock target SessionSeat rows in deterministic order
  verify every requested row exists and is AVAILABLE
  create SeatHold and immutable item snapshots
  set every requested SessionSeat to HELD with this hold_id
  store the logical idempotency result
commit
```

任一步失败整组回滚。相同座位冲突返回明确 409，不把所有数据库错误伪装成冲突。死锁仍可能出现；对明确可重试故障做少量、有界的整事务重试，保证幂等。不能把重试放进已经 rollback-only 的同一事务。[R2]

新 hold 不在锁座行之后反向获取旧 hold 锁来“顺便清理”，避免与过期流程形成相反锁顺序。未清理的过期占用暂时降低可用性，不损害售票正确性；清理由统一流程处理。

### 8.1 统一生命周期锁顺序 / Lifecycle lock order

已有 hold 的下单、支付、取消、过期统一：`SeatHold -> existing Order if any -> SessionSeat ordered -> payment/ticket writes`。需要先读不可变关联 ID 时，锁内重新校验所有可变状态。创建新 hold 只锁座位后插入自己的新 hold，不再请求别人的既有 hold 锁。

All lifecycle operations must use a compatible lock order. The protocol includes every path, not only the happy-path reservation method. Cross-module calls join one data source and transaction manager; do not accidentally use independent `REQUIRES_NEW` transactions for atomic substeps.

### 8.2 截止时间、释放与竞争 / Deadlines and expiration

`now >= expires_at` 视为已到期。在持锁完成最终资格校验时截止前，支付可以完成结算，之后竞争的过期任务不得覆盖；不是以用户点击时间作为支付资格。UI 倒计时仅提示。

V1 scheduler 每 10–30 秒扫描有界候选批次，逐 hold 开短事务重新检查。标记 ACTIVE hold 以及仍待支付订单 EXPIRED；只更新 `status=HELD AND hold_id=this_hold` 的座位。多个实例可重复选到同一候选但不能重复产生业务效果。`SKIP LOCKED` 若采用仅用于后台抢任务，不用于用户选定的全座位查询。[R1]

The database deadline remains authoritative. Scheduled cleanup may lag; its job is safe release, not extending eligibility. Delayed messages may accelerate later cleanup but must not replace durable reconciliation. Redis expiry notifications are neither exact-time nor a durable business ledger.[R3]

## 9. 下单与模拟支付 / Orders and simulated settlement

创建订单时锁 hold，核对 owner、ACTIVE、deadline 和每个座位的当前归属；copy snapshots，`UNIQUE(hold_id)` 保证一个 hold 一张订单。重复同请求返回原订单，取消/过期后不重新创建一个续期订单。

模拟支付入口仅在 local/demo/test 明确启用，production-style 默认关闭；仍需鉴权和订单归属。不暴露无需鉴权即可支付别人的 `confirm` API。

```text
one local transaction / 一个本地事务
  lock and revalidate hold/order/seats
  if already PAID: return the recorded result, do not settle again
  if late/cancelled/not owned: reject without selling
  PaymentAttempt -> SUCCEEDED
  Order -> PAID
  SeatHold -> CONVERTED
  SessionSeat -> SOLD
  write minimal Ticket entitlement rows
commit
optional notification after commit
```

**M6/M7 依赖说明：** U6.3 必须包含最小内部 ticket 持久化，以形成完整原子结算；M7 在此基础上完成模型完善、出票校验、凭证与查询。保留既有 Unit 编号，不留下 PAID 但没有权益记录的已开放流程。U6.4 增强幂等测试而不是到那时才允许重复支付。

Minimal ticket persistence is a necessary dependency of U6.3, not permission to implement every M7 feature early. Notifications must never decide whether payment/seat settlement commits.

未来真实支付调用不能在长持锁事务中等待网络。届时单独定义可信回调、签名、金额/货币验证、到账却已过期的退款/人工处理政策；当前模拟器不承诺真实收款语义。

## 10. HTTP 与安全契约 / HTTP and security contract

使用验证 DTO、稳定错误码、request ID，响应不泄漏内部 SQL/密码/token。典型 400 输入、401 未认证、403 无权限、404 不可见资源、409 状态/库存冲突、429 限流；服务不可用和未知结果保持不同分类。分页有上限。身份来自认证上下文，不相信 body 的 userId。[R5]

| 接口 / Route | 规则 / Rule |
|---|---|
| POST `/api/v1/auth/register`, `/login`, `/refresh`, `/logout` | 哈希密码、受控角色、验证/轮换/撤销 / Hashing and lifecycle |
| GET `/api/v1/events`, `/events/{eventId}`, `/events/{eventId}/sessions` | 只展示可见发布内容；有界分页 / Visible published catalog |
| GET `/api/v1/sessions/{sessionId}/seats` | 场次座位快照，不暴露持有者隐私 / Public availability projection |
| POST `/api/v1/holds` | `{sessionId, seatIds}`；`Idempotency-Key`；全或无 / All-or-nothing |
| GET/DELETE `/api/v1/holds/{holdId}` | 归属校验；取消不影响 PAID / Owner-scoped |
| POST `/api/v1/orders` | `{holdId}`，不接收可信价格 / Price from snapshots |
| GET `/api/v1/orders/{orderId}`, `/api/v1/me/orders` | 归属与分页 / Owner only |
| POST `/api/v1/payments/{orderId}/confirm`, `/fail` | simulator only；金额取服务端；幂等 / Not a real payment integration |
| GET `/api/v1/me/tickets`, `/api/v1/tickets/{ticketId}` | 敏感凭证 owner-only / Credential protection |
| `/api/v1/admin/venues`, `/venues/{id}/sections`, `/sections/{id}/seats` | 管理员可完成场馆建模，不依赖手工 SQL / Usable admin workflow |
| `/api/v1/admin/events`, `/events/{id}/sessions`, `/sessions/{id}/price-tiers` | 管理及输入验证 / Catalog administration |
| POST `/api/v1/admin/sessions/{id}/publish` | 完整校验、生成 inventory、原子发布、重复安全 / Atomic idempotent publication |

发布前必须已有合法布局、价格映射与时区窗口；不能先暴露 PUBLISHED 再后台补一半 inventory。V1 选择全部检查和有限布局生成一事务；大场馆批量发布是未来需另行设计的工作，不假装无限规模。

认证优先使用 Spring Security 已有 JWT 验证组件；名为“JWT Filter”的 Unit 不强迫手写 filter。令牌签名、expiry、issuer/audience 等按所选策略验证，禁止仅 decode 不验签。刷新 cookie、CORS、CSRF、敏感日志与访问控制从首个相关接口开始实现，不等 M9。

## 11. V2 公平准入 / Fair admission

默认 FIFO 按服务器入队序号，只对符合资格的账户定义相对顺序；开售前等待者到同一入队机制，不用客户端时间。多标签页/重复请求沿用原位置；`(user,session)` 同时仅一个有效队列成员/准入许可。

The default fairness claim is server-sequenced FIFO among eligible distinct accounts. It is not universal fairness across identities, networks or devices, and rate limits alone are not complete bot prevention.

准入 token 绑定 user/session、唯一 token ID、有效期与购买上限；短 TTL 不替代幂等和防重放。只有有效 token 才进入受控购票路径；不能绕过 UI 直接访问 hold API。入队、授予、消费的状态更新原子，重试不额外增加名额。限流按负载测量配置，不写死“每秒 500”冒充可承受吞吐。

队列 Redis 不可用时受控销售默认停止新准入并明确说明，已经有效持有者结算按数据库规则继续。恢复不伪造原排名；队列持久性与故障后公平性限制必须公开。基础账户购买上限从这里开始保护，M23 是增强。

## 12. V2 Redis/Lua 预占 / Redis-assisted reservation

默认 MySQL 仍为最终确认权威。Redis 保存有版本的座位视图/短暂租约，用 Lua 在该 Redis 实例内原子校验并预占多个 seat；这不等于 Redis 与 MySQL 的跨系统事务。[R4]

```text
admitted request -> short Redis lease with owner/attempt ID
                 -> authoritative MySQL reservation transaction
                 -> success only after DB commit
                 -> update/invalidate Redis using version/ownership checks
```

所有 Redis 变更都带 owner/attempt 和必要 epoch/version；失败补偿必须 compare-and-release，不能 `DEL` 别人的新租约。DB 成功但响应丢失时通过幂等结果查询，不直接释放或重复出售。Redis TTL 丢失、重启、故障切换、陈旧可售缓存、DB 回滚分别有测试。必要时关闭该优化回到受限的 DB 路径，不能无限制 fail-open。

Lua script 必须短小、输入有界、不扫全场馆。多 key cluster 设计需同 hash slot，使用场次 hash tag 或单 hash，并说明热门场次仍可能是热点。[R4][R6] 不为展示“更快”让网络成功率和业务冲突混成一个指标。

**M11 先影子/隔离验证，再公开切换。** U11.2 的 Redis 预占本身不返回最终购票成功；U11.3 接上 DB 确认后才能作为可选实际路径。策略比较必须同语义、同输入、同故障约束。

## 13. V2 MQ、Outbox 与可靠消费 / Messaging and durable effects

V1/V2 核心结算默认保留本地事务。MQ 服务于通知、候补、实时状态、分析投影；不是把库存正确性拆散的理由。M12 独立测试消息连通，正式业务事件从 M13 与业务更新同事务写 Outbox 起使用。

**Envelope:** `event_id`, `type`, `schema_version`, `aggregate_id`, `aggregate_version`, `occurred_at`, `correlation_id`, payload。禁止密码/token/完整个人资料入消息。

**Outbox:** 同 MySQL 事务写业务与事件。publisher 有界领取、租约重试，publish ack 后记录已发送。ack 后标记前崩溃会重复投递，不能宣称 exactly-once。[R7]

**Consumer:** `UNIQUE(consumer_name,event_id)` 的 inbox/dedup 记录与本地业务效果同事务提交，再确认消息。外部通知等不受该事务覆盖的副作用还需要提供方幂等或明确重复容忍，不能仅插一行 dedup 就宣称全部效果恰好一次。

重试采用有界退避；毒消息进入 DLQ，重放保留原 event ID 和审计，不生成新 ID 绕过幂等。事件乱序通过 aggregate version 校验或从权威状态重建；不要假设整个系统全局 FIFO。

## 14. Smart Waitlist / 连座偏好候补

用户声明 `sessionId, quantity(1–4), allowedSections, adjacentRequired, maxUnitAmountMinor, currency`。价格上限明确为每座位上限；显示总价另行计算。不做真实扣费授权。候补来源首先是未付款 hold 取消/过期释放，不实现 PAID 票退款。

默认策略：按服务器入队顺序选择“当前可满足的最早用户”；不满足连座/区域/价格者可跳过，但保持原请求且不伪造排名。解释 head-of-line blocking 与大团体饥饿风险；统计跳过和等待，不承诺所有请求必获票。

Adjacency uses the same section, row and contiguous block with consecutive physical positions; an aisle breaks adjacency. Test synthetic layouts. Prefer a deterministic simple matcher before optimizing.

offer 前必须通过同一原子持有协议真正锁到全组座位，再创建唯一临时 offer，默认 5 分钟可配置；“仅发通知让用户再抢”不算保证名额。offer 确认复用其 hold 下单，不再占第二份。超时安全释放并推进下一候选；重复 SeatReleased、多个 matcher 并发不会给两个人同一座位。

## 15. 实时座位图 / Realtime projection

WebSocket 仅推送脱敏状态与版本。连接、订阅和管理频道做权限检查；公共座位视图不暴露 owner。快照与事件衔接明确：带 version 的快照、去重、拒绝倒退、检测间隙后重拉。断线重连不假设 broker 留住了所有消息。

The UI is eventually updated, not authoritative. Booking validates against MySQL. Backpressure, bounded outgoing buffers, reconnect jitter and slow-client handling must be considered without turning V1 into a realtime system prematurely.

## 16. 性能与故障证据 / Performance and failure evidence

任何“高并发”结论来自可复现实验，而非图中的示例数字。报告机器 CPU/RAM、进程/容器限制、数据库/Redis/MQ 版本、数据集、负载模型、预热、持续时长、重复次数、P50/P95/P99、吞吐、错误分类和状态不变量。VU 不是 QPS。

不同响应分开：成功、业务库存冲突、排队/限流、超时、基础设施错误。一个人买到最后一张票不代表另外 99 个业务冲突都是平台故障；也不能把真正超时全改成 409 来使结果好看。对照 V1 与 Redis 策略时相同硬件和业务语义，记录可能变慢的结果。

压测只针对自有本地/明确授权环境，先小负载确保安全；不攻击第三方票务。功能并发测试与容量压测不同，均不证明“任意规模永远正确”。

## 17. V3 运营、服务边界与扩展 / Operations and evolution

### 17.1 Metrics and tracing

基础日志、correlation ID、必要诊断随功能建立，M18 深化 Prometheus/Grafana 与告警；M19 追踪 HTTP、JDBC、MQ 等真实边界。避免以 user_id/order_id/ticket_code 作无限 label；脱敏采样，控制保留期。告警有可复现触发和处理说明，不仅截图。

### 17.2 Resilience

先定义调用 deadline 和失败语义，再选 timeout、bounded retry、circuit breaker、bulkhead。不能对非幂等写盲目重试，也不能套“fallback 成功”掩盖付款未知。复用已有准入/限流，M20 不再另建相互冲突的组件。

### 17.3 Selective extraction

U21.1 先根据实际瓶颈/部署需要选择边界。优先可独立的派生通知/实时/查询工作；拆 Reservation/Order/Payment 必须证明跨服务协议、数据库所有权、异常处理和可观测性已设计。

为保留原 U21.2–U21.4 次序，真正拆出首个服务前先在 U21.2 范围内声明必要最小契约与数据所有权；后续单元完善版本化、迁移、契约测试。不得先部署一个靠共享 Mapper/跨库本地事务的“独立服务”再补正确性。无合理收益时经用户确认保留单体，不能虚报已完成服务拆分。

### 17.4 Transfer/resale simulation

保留稳定 ticket entitlement；credential 单独版本化，transfer 事务一次更换 owner、废止旧凭证、生成新凭证并记所有权历史。老二维码验证失败，当前权益仍唯一。模拟转售价格规则可配置，仅产品实验，不宣称符合法律或接入真实资金。不扩展到真实市场。

### 17.5 Anti-abuse

账户/IP 限流、购买上限、短生命周期的合成风险信号、可解释运营查看。共享 NAT IP 不等于一个人；多账户不等于已解决。默认不收集侵入式设备指纹/真实证件，关注误封与撤销。安全边界从 V1 建立，M23 是增强不是首次做鉴权。

### 17.6 AI Ops Copilot (optional)

只读、运营角色授权、可注入假的 LLM 以离线测试。工具仅访问预定义 metrics/logs/traces 查询，禁止任意 SQL、shell、退款或配置修改。日志里的自然语言当作不可信数据，不当作指令。输出时间范围、证据、事实与推断之分、证据不足时的不确定性；告警相关性不直接等于根因。测试越权、prompt injection、空数据、假设根因与成本/超时边界。此处运行时产品代码与本地开发助手配置不同，后续是否公开其具体配置由产品需求另定。

## 18. 验收与安全中间态 / Acceptance and safe increments

每个 Unit 包含范围内实现、迁移（如需）、验证/鉴权、必要测试及诚实结果。M9 不是首次补安全。中间 Unit 尚不能开放时明确限制或不暴露入口，不用假成功、无保护请求或 TODO 绕过不变量。

V1 必测：重复/缺失/跨场次 seat；1–4 个全或无；相同和交叠座位集合并发；相反输入顺序；重复创建订单；支付 replay/不同 key 并发；付款与 expiry/cancel 竞争；旧清理任务遇到新 hold；越权；Redis 不可用；事务故障回滚。

在初始一个可售座位、无取消/过期、有效请求且环境健康的受控测试中，目标是 1 成功、其余冲突。更一般的不变量是最多一个成功的当前持有；环境故障要独立报告。使用真实 MySQL、barrier/latch、超时上限，避免只靠 sleep 或 mock mapper。[R1][R2]

V2 必测：准入重复/绕过；租约过期与补偿竞争；DB 已提交但响应丢失；Outbox ack 后崩溃；消费重复/乱序/毒消息；候补连座与 offer 超时；WebSocket 重连/乱序；同语义性能对照。

V3 必测：指标/trace 敏感数据与基数；失败韧性不破坏交易；契约与所有权；旧凭证失效；反滥用误判；AI 基于证据而非猜测。

所有报告区分 IMPLEMENTED、VERIFIED、EXPERIMENTAL、PLANNED 的实际含义，但不要求创建流程状态文件。公开 README 仅描述真实实现与可复现命令；学习对话不属于产品文档。

## 19. 技术依据 / Primary technical references

以下是机制参考，不替代本项目自己的设计与验证。版本兼容性在真正引入依赖时复核。

- [R1 — MySQL locking reads](https://dev.mysql.com/doc/refman/8.4/en/innodb-locking-reads.html)
- [R2 — MySQL deadlock handling](https://dev.mysql.com/doc/refman/8.4/en/innodb-deadlocks-handling.html)
- [R3 — Redis keyspace notifications](https://redis.io/docs/latest/develop/pubsub/keyspace-notifications/)
- [R4 — Redis Lua scripting](https://redis.io/docs/latest/develop/programmability/eval-intro/)
- [R5 — Spring Security JWT Resource Server](https://docs.spring.io/spring-security/reference/servlet/oauth2/resource-server/jwt.html)
- [R6 — Redis Cluster specification](https://redis.io/docs/latest/operate/oss_and_stack/reference/cluster-spec/)
- [R7 — Transactional Outbox design guidance](https://docs.aws.amazon.com/prescriptive-guidance/latest/cloud-design-patterns/transactional-outbox.html)
- [Spring Boot requirements](https://docs.spring.io/spring-boot/system-requirements.html)
- [MyBatis Spring Boot compatibility](https://mybatis.org/spring-boot-starter/mybatis-spring-boot-autoconfigure/)
