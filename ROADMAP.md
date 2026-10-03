# TicketFlow — 完整开发路线 / Complete Development Roadmap

**固定层级 / Hierarchy:** Version → Milestone → Unit。
**覆盖 / Coverage:** V1 / M0–M9；V2 / M10–M17；V3 / M18–M24。
**总计 / Total:** 25 个 Milestone，149 个 Unit；Unit ID、顺序和功能范围保持固定。
**规格 / Specification:** [PROJECT_SPEC.md](PROJECT_SPEC.md)。本文件是静态开发与验收计划，不是学习记录或进度表。

## 如何阅读 / How to read

每个 Unit 明确 Goal / Implement / Learn / Verify。Learn 是当前实现关联的知识，不要求写学习心得、笔记或提交学习记录。
先看版本和里程碑总览，到对应阶段再读该 Milestone 的细项。未来功能列全不代表需要提前实现。

Each unit defines its goal, implementation scope, concepts and acceptance checks. This is a static product plan, not a journal. Introduce future technologies only when the relevant unit is reached. Actual code and verification establish what exists.

## 公共约束 / Common constraints

- **实现粒度与交付粒度分开：Unit 是内部实现和测试子任务；Milestone 是默认审查与提交边界；Version 是完整系统验收边界。**同一已批准 Milestone 内可依次推进 Unit，无需逐个等待。/ Units are implementation tasks; milestones are delivery boundaries; versions are system acceptance boundaries.
- 验证/鉴权/最小幂等/锁从首次暴露相关写接口起存在；M9 是补强。/ Safety starts with the first endpoint, not at hardening.
- U4.2 已是安全单座位流程；U4.3/U4.5 细化和证明其锁行为。/ Reservation must never knowingly expose an unsafe intermediate version.
- U6.3 包含最小内部 Ticket 持久化；M7 在其上完善，不为顺序留下“已付款却无权益”。/ Minimal ticket persistence is a settlement dependency.
- U11.2 只是隔离或影子 Redis 租约；U11.3 完成 DB 确认后再开放可选路径。/ Redis leases are not final booking success.
- U21.2 拆分前先具备最小契约/数据边界，U21.3/U21.4 继续深化；不得先部署不正确服务。/ Minimum contracts precede extraction.
- 单元编号稳定，具体类名与文件由真实实现决定；不可凭标题假设已有类。/ IDs remain stable; concrete symbols follow the actual implementation.
- V3 可明确延期；产品版本不等于 API 版本。/ Advanced extensions may be deferred explicitly; API versioning is separate.

## 总览 / Overview

| Version | Milestones | Units | Outcome / 结果 |
|---|---|---:|---|
| V1 | M0–M9 | 61 | 完整可测试票务闭环 / Correct complete ticketing workflow |
| V2 | M10–M17 | 48 | 公平准入、可靠异步与实测优化 / Fair admission, reliable async work and measured optimization |
| V3 | M18–M24 | 40 | 运营质量、可选服务/业务/AI扩展 / Operational quality and optional extensions |

- [M0 — 工程启动 / Bootstrap](#m0)
- [M1 — 身份与权限 / Identity](#m1)
- [M2 — 场馆 / Venue](#m2)
- [M3 — 活动目录 / Event Catalog](#m3)
- [M4 — 预约 / Reservation](#m4)
- [M5 — 订单 / Order](#m5)
- [M6 — 支付 / Payment](#m6)
- [M7 — 票权益 / Ticket](#m7)
- [M8 — 前端演示 / Frontend Demo](#m8)
- [M9 — V1补强 / V1 Hardening](#m9)
- [M10 — 公平准入 / Fair Admission Queue](#m10)
- [M11 — Redis/Lua辅助预占 / Redis / Lua Reservation Hot Path](#m11)
- [M12 — 消息基础设施 / Messaging Foundation](#m12)
- [M13 — Transactional Outbox / Transactional Outbox](#m13)
- [M14 — 可靠消费 / Consumer Reliability](#m14)
- [M15 — 智能候补 / Smart Waitlist](#m15)
- [M16 — 实时座位图 / Real-Time Seat Map](#m16)
- [M17 — 负载测试 / Load Testing](#m17)
- [M18 — 可观测性 / Observability](#m18)
- [M19 — 分布式追踪 / Distributed Tracing](#m19)
- [M20 — 韧性 / Resilience](#m20)
- [M21 — 选择性服务拆分 / Selective Service Extraction](#m21)
- [M22 — 票转让与受控模拟转售 / Ticket Transfer / Controlled Resale](#m22)
- [M23 — 反滥用 / Anti-Abuse](#m23)
- [M24 — 可选AI运营助手 / Optional AI Ops Copilot](#m24)

---

# V1 — 完整票务业务 / Core Ticketing

<a id="m0"></a>
## M0 — 工程启动 / Bootstrap

### U0.1 — 最小 Spring Boot 应用 / Minimal Spring Boot application

**Goal / 目标：** 建立不依赖业务组件的可启动入口 / Start a minimal application

**Implement / 实现：** 核验依赖组合，生成 Maven Wrapper、入口类和最小健康/启动测试；不接 DB 或认证 / Approve versions; wrapper, entry point and startup test only

**Learn / 理解：** Maven、自动配置、组件扫描、启动流程 / Maven, auto-configuration, scanning, startup

**Verify / 验证：** wrapper 编译与最小测试真实运行；无数据库也能启动 / Compile and test through the wrapper without a database

### U0.2 — 环境配置 / Environment-based configuration

**Goal / 目标：** 分离代码与环境差异 / Separate code from environment

**Implement / 实现：** local/test/production-style 配置、环境变量、类型化属性校验、无密钥 .env.example / Profiles, environment values and validated configuration

**Learn / 理解：** Profile、优先级、ConfigurationProperties / Profiles, precedence, typed properties

**Verify / 验证：** 缺必填配置安全失败，日志不泄密，环境覆盖有测试 / Test overrides, safe validation failures and redaction

### U0.3 — MySQL 与 Flyway / MySQL + Flyway

**Goal / 目标：** 建立可迁移的数据底座 / Establish reproducible persistence

**Implement / 实现：** 固定 MySQL/JDBC/Flyway 兼容版本、连接池和首个真实迁移；可用隔离测试容器，不提前造用户表 / Configure compatible persistence and a real initial migration

**Learn / 理解：** DataSource、连接池、迁移历史 / DataSource, pooling, migration history

**Verify / 验证：** 空库可迁移，重跑不重复；本机缺 Docker 时明确未验证 / Verify fresh and repeated migrations, or report blockers

### U0.4 — Redis 接入 / Redis integration

**Goal / 目标：** 建立辅助连接而非库存权威 / Add a supporting connection

**Implement / 实现：** 最小 Redis 配置、超时与健康诊断；不用 Redis 实现未来库存逻辑 / Configuration, timeouts and diagnostics only

**Learn / 理解：** Redis 客户端、连接模型、依赖故障 / Client connection model and failures

**Verify / 验证：** 能验证连接及失败行为；不声称已实现缓存业务 / Verify connectivity and failure behavior, not nonexistent caching

### U0.5 — 本地 Docker 基础设施 / Docker Compose local infrastructure

**Goal / 目标：** 支持可复现的本地运行 / Make local execution reproducible

**Implement / 实现：** MySQL/Redis Compose、healthcheck、volume、最小应用 Dockerfile；.dockerignore 排除本地私有配置/密钥 / Compose, healthchecks, app image and private-file exclusions

**Learn / 理解：** 容器网络、端口、数据卷、host/container 配置 / Networks, ports, volumes and addressing

**Verify / 验证：** 启动、健康检查、重启保留数据；镜像不包含私有配置 / Verify startup, persistence and safe image contents

### U0.6 — 测试底座 / Test foundation with JUnit / Testcontainers

**Goal / 目标：** 统一真实依赖的测试方式 / Establish integration testing

**Implement / 实现：** JUnit/Jupiter、MockMvc、Testcontainers fixture；明确 unit/integration 运行命令与隔离 / Separate unit and integration tests with real containers

**Learn / 理解：** 测试分层、容器生命周期、配置隔离 / Test levels and isolated lifecycles

**Verify / 验证：** 实际启动 MySQL 的测试通过；不能把未运行集成测试写成通过 / Run actual database tests and classify skipped/blocked runs

### U0.7 — 持续集成 / CI foundation

**Goal / 目标：** 在干净环境验证工程 / Verify clean-environment builds

**Implement / 实现：** GitHub Actions 的编译/测试；Linux runner 执行容器测试；合理缓存；不依赖本地忽略文件 / CI build and container tests independent of private files

**Learn / 理解：** Workflow、runner、依赖缓存、CI 与开发环境差异 / Workflows, runners and caching

**Verify / 验证：** 配置可检查、本地命令可运行；只有实际 CI 成功才报告绿色 / Distinguish local validation from an actual successful CI run

<a id="m1"></a>
## M1 — 身份与权限 / Identity

### U1.1 — 用户持久化 / User persistence

**Goal / 目标：** 建立账户数据与唯一身份 / Persist unique account identities

**Implement / 实现：** users 迁移、MyBatis mapper/repository、标准化邮箱和唯一约束 / User schema, mapping and normalized unique email

**Learn / 理解：** 关系约束、参数绑定、数据层职责 / Constraints, parameter binding and ownership

**Verify / 验证：** 重复与并发重复邮箱被拒，禁止裸密码字段 / Test duplicate identities and safe schema

### U1.2 — 密码哈希 / Password hashing

**Goal / 目标：** 不保存可还原密码 / Store password hashes only

**Implement / 实现：** Spring PasswordEncoder 的受支持算法与配置；编码/匹配封装，不自制密码算法 / Use supported password encoding and matching

**Learn / 理解：** 哈希、salt、工作因子、Bean / Hashes, salt, work factor and beans

**Verify / 验证：** 匹配正确/错误密码；不把 hash 相等作为验证方法 / Test matching without assuming deterministic hashes

### U1.3 — 注册 API / Registration API

**Goal / 目标：** 安全开放账户注册 / Expose safe registration

**Implement / 实现：** 校验 DTO、服务、注册接口、默认 USER、基础错误映射；拒绝客户端提权 / Validated registration, safe role defaults and errors

**Learn / 理解：** DTO、Validation、Controller-Service 边界 / DTOs, validation and application boundaries

**Verify / 验证：** 正常/非法/重复/并发重复注册、role 注入测试 / Test validation, races and role injection

### U1.4 — 登录认证 / Login authentication

**Goal / 目标：** 验证身份但不绕过安全层 / Authenticate credentials

**Implement / 实现：** 登录凭据验证、禁用账户处理、统一失败信息；令牌签发留 U1.5 / Credential checks and safe failures; token issuance follows

**Learn / 理解：** AuthenticationManager 或等效受支持机制 / Supported authentication mechanisms

**Verify / 验证：** 正确/错误/禁用用户覆盖，日志无密码 / Test valid, invalid and disabled accounts without leaking secrets

### U1.5 — JWT 访问令牌 / JWT access token

**Goal / 目标：** 给后续请求可验证身份 / Issue verifiable access tokens

**Implement / 实现：** 安全密钥注入、claims、expiry、issuer/audience 策略；禁止自写签名算法 / Configured signing, claims and validity policy

**Learn / 理解：** JWT 签名与解码区别、声明、过期 / Signing versus decoding, claims and expiry

**Verify / 验证：** 篡改签名、过期与错误受众被识别；无提交私钥 / Validate tampering, expiry and audience; no committed keys

### U1.6 — JWT 请求认证链 / JWT authentication filter / security chain

**Goal / 目标：** 将有效身份接入每个受保护请求 / Authenticate protected requests

**Implement / 实现：** 配置 SecurityFilterChain 与受维护 JWT decoder/resource-server；仅确有必要才自写 filter / Prefer supported resource-server verification

**Learn / 理解：** Filter chain、SecurityContext、401 / Filters, security context and unauthorized requests

**Verify / 验证：** 有效/无效/缺 token 请求正确区分，不存在只 decode 放行 / Test authenticated and rejected requests

### U1.7 — USER 与 ADMIN 授权 / USER / ADMIN authorization

**Goal / 目标：** 限制资源操作权限 / Enforce operation permissions

**Implement / 实现：** 管理员路径与用户路径授权；资源归属检查模式用于后续业务 / Role rules and reusable ownership checks

**Learn / 理解：** Authentication vs Authorization、RBAC、403/404 / Roles, ownership and denial responses

**Verify / 验证：** 普通用户不能管理场馆或提权；默认拒绝非公开路径 / Test role escalation and deny-by-default behavior

### U1.8 — 刷新与退出 / Refresh token flow

**Goal / 目标：** 令牌续期可控且可撤销 / Rotate and revoke refresh sessions

**Implement / 实现：** refresh_sessions 存 token hash；轮换/replay/logout；浏览器 cookie 与 CSRF/CORS 策略 / Hashed sessions, rotation, logout and browser security

**Learn / 理解：** 刷新会话、重放、cookie、CSRF / Rotation, replay and browser protections

**Verify / 验证：** 过期/撤销/重放/并发轮换覆盖，不能无限复用旧 token / Test expiry, revocation, replay and concurrent rotation

<a id="m2"></a>
## M2 — 场馆 / Venue

### U2.1 — 场馆管理 / Venue model and admin API

**Goal / 目标：** 建立活动举办地点 / Model venues

**Implement / 实现：** Venue schema、admin 创建/查询、字段与时区输入验证 / Venue persistence and validated administrator APIs

**Learn / 理解：** CRUD、应用权限、聚合边界 / CRUD, authorization and model boundaries

**Verify / 验证：** 管理员成功、用户拒绝、非法时区/字段拒绝 / Test permissions and invalid inputs

### U2.2 — 分区建模 / Section model

**Goal / 目标：** 表达一个场馆多个区域 / Model sections within a venue

**Implement / 实现：** Section schema、场馆关联、display order、同场馆名称唯一、管理 API / Section ownership, ordering and uniqueness

**Learn / 理解：** 一对多、外键、作用域唯一性 / One-to-many relations and scoped uniqueness

**Verify / 验证：** 不存在的场馆、重复名称和越权均有测试 / Verify referential integrity, duplicates and authorization

### U2.3 — 物理座位与坐标 / Seat model and coordinates

**Goal / 目标：** 保存布局及真实连座语义 / Model physical layout and adjacency

**Implement / 实现：** Seat、行/座号/位置/连续区块/坐标、唯一约束、批量管理校验；无售票状态 / Geometry, row positions, aisle blocks and management

**Learn / 理解：** 物理资源与场次库存、自然键 / Physical versus sellable resources and natural keys

**Verify / 验证：** 重复座位、混分区、过道区块和非法坐标验证 / Test uniqueness, ownership and layout validation

### U2.4 — 布局读取 API / Seat layout API

**Goal / 目标：** 给前端结构化布局 / Expose a renderable layout

**Implement / 实现：** 按分区/排返回有界座位布局与坐标，不泄露内部凭据 / Structured ordered layout response

**Learn / 理解：** 响应 DTO、查询组合、展示模型 / Read models and query composition

**Verify / 验证：** 输出稳定、空布局可处理、无 N+1 式逐座位查询 / Verify stable output and bounded query behavior

<a id="m3"></a>
## M3 — 活动目录 / Event Catalog

### U3.1 — 活动目录 / Event model and APIs

**Goal / 目标：** 表达活动而非具体时间场次 / Model event definitions

**Implement / 实现：** Event schema、管理 API、公开列表/详情、状态过滤和分页 / Event management and paginated visible catalog

**Learn / 理解：** Event/Session 区分、可见性 / Event versus session and visibility

**Verify / 验证：** 未发布内容不泄露、分页有界、非法输入被拒 / Test visibility, pagination and validation

### U3.2 — 活动场次 / EventSession

**Goal / 目标：** 为活动关联场馆与售票窗口 / Define scheduled sessions

**Implement / 实现：** EventSession schema、场馆/活动关联、时间字段、状态和管理接口 / Session relationships, windows, status and APIs

**Learn / 理解：** 一次活动实例、时间窗口约束 / Occurrences and temporal constraints

**Verify / 验证：** 缺关联、反向时间窗口拒绝；创建不自动发布 / Validate references and windows without accidental publication

### U3.3 — UTC 与时区 / Timezone / UTC handling

**Goal / 目标：** 避免机器时区改变业务含义 / Make time semantics explicit

**Implement / 实现：** Instant/ZoneId 映射、UTC 数据库连接约定、可替换 Clock、展示转换 / UTC mapping, clock injection and display conversion

**Learn / 理解：** 时刻与当地时间、夏令时、时区偏移 / Instants, local times and daylight-saving changes

**Verify / 验证：** 跨时区往返、DST 边界和可控时间测试 / Test round trips, daylight-saving boundaries and deterministic time

### U3.4 — 价格档与金额 / PriceTier and safe money representation

**Goal / 目标：** 用精确金额描述场次定价 / Represent exact session pricing

**Implement / 实现：** PriceTier、CNY 分、currency、非负/溢出校验、管理接口与区域价格映射 / Minor-unit pricing and validated price mapping

**Learn / 理解：** 整数金额、快照来源、币种 / Monetary representation and currency

**Verify / 验证：** 错误币种、负值/溢出、跨场次价格引用拒绝 / Reject invalid money and cross-session pricing

### U3.5 — 场次座位库存 / SessionSeat inventory model

**Goal / 目标：** 区分物理座位与可售权益 / Create per-session inventory

**Implement / 实现：** SessionSeat schema、session+seat 唯一性、关联/状态约束、mapper；发布时生成 / Inventory schema and validation before publication

**Learn / 理解：** 库存建模、唯一键、状态所有权 / Inventory identity and ownership

**Verify / 验证：** 同座位不同场次允许，同场次重复拒绝 / Test per-session uniqueness and correct references

### U3.6 — 原子发布场次 / Session publishing and SessionSeat generation

**Goal / 目标：** 只有完整可售布局才对外开放 / Publish only complete inventory

**Implement / 实现：** 检查布局/价格/窗口，同事务生成 SessionSeat 并发布；重复请求安全 / Validate and atomically generate/publish inventory

**Learn / 理解：** 事务性发布、不可变售票快照 / Atomic publication and frozen sale configuration

**Verify / 验证：** 失败不留半发布；重复不多生成；公开座位 API 可读 / Test rollback, replay and usable seat reads

<a id="m4"></a>
## M4 — 预约 / Reservation

### U4.1 — SeatHold 数据模型 / SeatHold and SeatHoldItem model

**Goal / 目标：** 保存临时持有与价格快照 / Model temporary ownership

**Implement / 实现：** SeatHold/Item 迁移、状态/截止时间/owner、快照、不变量测试 / Hold schema, state, ownership and snapshots

**Learn / 理解：** 生命周期与历史记录 / Lifecycles and historical references

**Verify / 验证：** 跨场次 item 拒绝，快照不可随当前价格漂移 / Verify consistent references and immutable snapshots

### U4.2 — 安全单座位持有 / Single-seat hold flow

**Goal / 目标：** 跑通第一个可用预约切片 / Build a safe first reservation slice

**Implement / 实现：** 单座位流程从首次暴露就包含事务/并发保护、owner/时间校验与必要幂等 / First endpoint includes locking and essential replay safety

**Learn / 理解：** 请求链、事务边界、业务检查 / Request flow and transaction boundaries

**Verify / 验证：** 两请求争同座位最多一成功；不能先写明知不安全版本 / Verify exclusive holding from the first implementation

### U4.3 — MySQL 行锁 / MySQL row locking

**Goal / 目标：** 明确验证实际数据库锁行为 / Validate database locking semantics

**Implement / 实现：** 在现有安全实现上审查 FOR UPDATE、索引、隔离级别、等待/超时 / Inspect real SQL, isolation and lock waits

**Learn / 理解：** 排他锁、阻塞、隔离、事务结束 / Exclusive locks, waiting and transaction completion

**Verify / 验证：** 两个真实连接受控交错；锁随事务释放 / Use real connections to verify blocking and release

### U4.4 — 多座位全或无持有 / Atomic multi-seat hold

**Goal / 目标：** 把成组座位作为一次原子请求 / Reserve a whole seat set atomically

**Implement / 实现：** 1–4 去重 ID、全行存在/可售校验、同事务持有/快照、失败回滚 / Validate and reserve the entire set in one transaction

**Learn / 理解：** ACID、集合冲突、回滚 / Atomicity, overlapping requests and rollback

**Verify / 验证：** 交叠集合、缺座、其中一座不可用时无任何部分持有 / Test overlaps, missing rows and all-or-nothing effects

### U4.5 — 统一锁顺序 / Deterministic lock ordering / deadlock reduction

**Goal / 目标：** 降低跨流程死锁并处理残余故障 / Reduce and handle deadlocks

**Implement / 实现：** 显式主键锁顺序、预订/过期兼容协议、有界整事务重试 / Ordered point locking and bounded transaction retry

**Learn / 理解：** 死锁、执行计划、重试安全 / Deadlocks, query plans and retry safety

**Verify / 验证：** 反向输入顺序可控；死锁/超时真实分类，不能伪造409 / Test reversed inputs and honest failure classification

### U4.6 — 预约冲突与取消 / Reservation conflict handling

**Goal / 目标：** 给失败和取消明确业务语义 / Define conflict and cancellation semantics

**Implement / 实现：** 稳定错误码、owner GET/DELETE、幂等取消、条件释放；保留基础安全 / Owner-scoped reads, cancellation and conditional release

**Learn / 理解：** 领域错误、HTTP、幂等状态转换 / Domain errors, HTTP and state transitions

**Verify / 验证：** 别人的 hold 不可读/取消；重复取消安全；已售不可释放 / Test ownership, replay and sold-seat protection

### U4.7 — 持有过期释放 / SeatHold expiration

**Goal / 目标：** 截止后安全回收未支付库存 / Reclaim expired unpaid seats safely

**Implement / 实现：** 有界 scheduler、持锁复核、只释放该 hold 当前所有座位；统一 Clock / Bounded cleanup with owner-checked updates

**Learn / 理解：** 调度、竞争、数据库时间 / Scheduling, races and deadline semantics

**Verify / 验证：** 重复 worker、旧任务与新 hold、截止边界覆盖 / Test concurrent workers, stale cleanup and deadlines

### U4.8 — 预约并发验证 / Reservation concurrency tests

**Goal / 目标：** 用真实数据库证据检验不变量 / Verify invariants under concurrency

**Implement / 实现：** barrier/latch、多连接、单座/交叠组/超时取消组合、有限等待 / Controlled contention and lifecycle integration tests

**Learn / 理解：** 并发测试可重复性与证明边界 / Reproducibility and limits of testing

**Verify / 验证：** 健康受控场景1成功，其余冲突；无超卖或半组；错误单列 / Report successful, conflicting and infrastructure outcomes separately

<a id="m5"></a>
## M5 — 订单 / Order

### U5.1 — 订单与订单项 / Order and OrderItem model

**Goal / 目标：** 为持有生成可结算记录 / Persist orders and line items

**Implement / 实现：** orders/items schema、UNIQUE(hold_id)、owner、期限与金额字段 / Unique hold-to-order relationship and persistence

**Learn / 理解：** 订单聚合、外键、业务唯一性 / Order aggregates and uniqueness

**Verify / 验证：** 迁移/关联正确；并发不能生成同 hold 两张订单 / Verify constraints and concurrent uniqueness

### U5.2 — 不可变订单价格 / Price snapshot rules

**Goal / 目标：** 结算不依赖后来目录变更 / Preserve checkout prices

**Implement / 实现：** 从 hold item 复制金额/币种；受检查加总；订单禁止接收可信 client price / Copy server snapshots with checked totals

**Learn / 理解：** 快照与引用、服务端权威 / Snapshots and server authority

**Verify / 验证：** 修改目录不改旧订单金额；伪造价格无效 / Test historical amounts and client-price tampering

### U5.3 — 从有效持有下单 / Create order from valid hold

**Goal / 目标：** 只接受有效且属于自己的 hold / Create orders from valid owned holds

**Implement / 实现：** hold-first 加锁、ACTIVE/deadline/seat owner 验证、重复返回原订单 / Locked validation and replay-safe order creation

**Learn / 理解：** TOCTOU、幂等、资源归属 / Time-of-check races, idempotency and ownership

**Verify / 验证：** 过期/他人/取消持有拒绝；重复并发下单不重复 / Test invalid states and concurrent replay

### U5.4 — 订单状态机 / Order state transitions

**Goal / 目标：** 禁止任意跳转订单状态 / Guard order transitions

**Implement / 实现：** 封装 pending/paid/cancelled/expired 转换与条件更新，建立查询 API / Guarded transitions and owner-scoped order reads

**Learn / 理解：** 状态机、不可变条件、条件更新 / State machines and conditional writes

**Verify / 验证：** 非法转换被拒；重复转换与跨用户查询安全 / Verify transitions, replay and ownership

### U5.5 — 订单与持有统一过期 / Order expiration

**Goal / 目标：** 让订单期限与库存回收一致 / Unify order and hold expiration

**Implement / 实现：** 订单沿用 hold deadline；统一取消/expiry 原子更新，不建立相互冲突任务 / Shared lifecycle transaction and no deadline extension

**Learn / 理解：** 跨模块本地事务、资源释放 / Cross-module local transactions

**Verify / 验证：** 下单对过期、取消对清理竞争，无悬空可支付订单 / Test creation/expiration races and consistent release

<a id="m6"></a>
## M6 — 支付 / Payment

### U6.1 — 支付尝试记录 / Payment model

**Goal / 目标：** 区分订单与支付尝试 / Model attempts separately from orders

**Implement / 实现：** PaymentAttempt schema、provider/ref/key/fingerprint、允许失败后新尝试 / Attempt history and scoped uniqueness

**Learn / 理解：** attempt vs settlement、审计语义 / Attempts versus successful settlement

**Verify / 验证：** 重复键约束和失败后新 attempt 行为正确 / Test replay constraints and permitted retries

### U6.2 — 模拟支付适配器 / PaymentGateway abstraction + simulator

**Goal / 目标：** 可控演练收款结果而不动真资金 / Simulate payment outcomes

**Implement / 实现：** PaymentGateway 窄接口、local/demo/test 启用策略、成功/失败模拟 / Narrow adapter with explicit simulator profiles

**Learn / 理解：** 依赖反转、adapter、环境边界 / Dependency inversion, adapters and profiles

**Verify / 验证：** 生产式配置关闭接口；仍需鉴权和归属 / Verify disabled production path and ownership checks

### U6.3 — 原子结算 / Successful payment transaction

**Goal / 目标：** 支付成功与库存/权益不可分离 / Settle payment and entitlement atomically

**Implement / 实现：** 统一锁顺序，更新 payment/order/hold/seats 和最小内部 Ticket 行；不提前做完整 M7 UI / One local transaction including minimal ticket persistence

**Learn / 理解：** 事务传播、编排、跨模块一致性 / Transaction propagation and orchestration

**Verify / 验证：** 任一步注入失败全部回滚；成功必有权益；不访问真实支付 / Verify complete rollback and entitlements on success

### U6.4 — 支付重放保护 / Payment idempotency

**Goal / 目标：** 重复请求不重复结算 / Prevent repeated settlement

**Implement / 实现：** 增强 key+payload 指纹、不同 key 同订单成功仲裁、重复结果查询 / Payload-bound idempotency and order-level settlement control

**Learn / 理解：** 幂等作用域与数据库兜底 / Idempotency scope and constraints

**Verify / 验证：** 同 key 不同参数409；不同 key 并发也只结算一次 / Test mismatched payloads and concurrent distinct keys

### U6.5 — 失败与迟到支付 / Failure / duplicate / late-payment cases

**Goal / 目标：** 定义截止和未知结果的行为 / Define failure and late-confirmation behavior

**Implement / 实现：** 失败可重试至原deadline、迟到拒绝、与取消/expiry竞争；响应丢失后可查 / Deadline-safe retries, races and lost-response recovery

**Learn / 理解：** 失败分类、线性化点、可恢复结果 / Failure classes, decision points and recovery

**Verify / 验证：** 截止前后、支付/取消交错、不覆盖已售、无新续期 / Test deadline boundaries and lifecycle races

<a id="m7"></a>
## M7 — 票权益 / Ticket

### U7.1 — 票权益模型完善 / Ticket model

**Goal / 目标：** 完善而不是重复创建 M6 最小模型 / Refine the minimal ticket model

**Implement / 实现：** 梳理 entitlement、状态、owner 与唯一键；必要新增迁移不破坏已付款记录 / Refine ownership and constraints compatibly

**Learn / 理解：** 权益与展示凭证、迁移演进 / Entitlement versus credential and migrations

**Verify / 验证：** 既有结算测试保持通过，一座一权益约束有效 / Preserve settlement behavior and uniqueness

### U7.2 — 出票保证 / Ticket issuance guarantees

**Goal / 目标：** 让重放无法多发有效票 / Make issuance replay-safe

**Implement / 实现：** 统一出票应用接口、订单项/座位唯一、失败传播到结算事务 / Idempotent issuance and transactional error propagation

**Learn / 理解：** 幂等写入、唯一约束、原子性 / Idempotent writes and atomicity

**Verify / 验证：** 并发重复调用只一有效权益，失败不留 PAID 无票 / Test duplicate issuance and rollback

### U7.3 — 票码与二维码 / Ticket code / QR representation

**Goal / 目标：** 提供可展示的安全凭证 / Provide a displayable credential

**Implement / 实现：** 不可预测票码、受控输出、二维码生成、不在日志泄露；不虚报防重放 / Unguessable credentials and QR representation

**Learn / 理解：** 熵、凭证泄露、表示与验证分离 / Entropy, secrets and representation versus validation

**Verify / 验证：** 码唯一/不可顺序枚举、他人不可取；二维码不是核销保证 / Test access and uniqueness without overclaiming redemption

### U7.4 — 我的票接口 / My Tickets API

**Goal / 目标：** 用户查看自己购买的票 / Expose owned tickets

**Implement / 实现：** 分页列表与详情、event/session/seat 显示快照、归属检查 / Owner-scoped list/detail and display data

**Learn / 理解：** 查询投影、分页、访问控制 / Read projections, pagination and authorization

**Verify / 验证：** 跨用户 ID 访问被拒；票与订单座位关系正确 / Verify ownership and consistent ticket details

<a id="m8"></a>
## M8 — 前端演示 / Frontend Demo

### U8.1 — 前端启动 / Frontend bootstrap

**Goal / 目标：** 创建最小业务演示壳 / Bootstrap the demo UI

**Implement / 实现：** React/TypeScript、依赖锁文件、基础路由/API配置；不先做所有页面 / Minimal frontend with reproducible dependencies

**Learn / 理解：** 浏览器/后端边界、构建环境 / Browser-backend boundaries and tooling

**Verify / 验证：** 构建成功、API地址可配置、无 token/密钥硬编码 / Verify build and safe configuration

### U8.2 — 认证页面 / Authentication UI

**Goal / 目标：** 把真实认证接口接到 UI / Connect authentication

**Implement / 实现：** 注册/登录/退出、内存 access token 与既定 refresh 策略、错误展示 / Authentication screens and approved token storage

**Learn / 理解：** cookie、CORS、过期会话 / Cookies, CORS and expiry

**Verify / 验证：** 登录后可请求、失效可恢复、错误不暴露敏感信息 / Test login, expiry and safe errors

### U8.3 — 活动与场次浏览 / Event / session browsing

**Goal / 目标：** 用户找到可购买场次 / Browse sellable sessions

**Implement / 实现：** 列表/详情/场次选择、时区/货币展示、加载/空态 / Catalog screens with time and money display

**Learn / 理解：** UI 状态与服务器售票状态 / UI state versus server authority

**Verify / 验证：** 只展示合法公开数据；时间与后端一致 / Verify visibility and correct temporal display

### U8.4 — 选座与持有界面 / Interactive seat map + hold flow

**Goal / 目标：** 演示成组预约和冲突 / Demonstrate grouped holds

**Implement / 实现：** 座位坐标图、选1–4座、hold倒计时、409提示与重拉；先非实时 / Interactive seat map, hold flow and conflict refresh

**Learn / 理解：** 乐观展示、过期提示、服务器裁决 / UI feedback versus authoritative decisions

**Verify / 验证：** 两个窗口抢同座，仅一成功；不显示部分组成功 / Demonstrate contention and all-or-nothing feedback

### U8.5 — 结算与订单页面 / Checkout / orders

**Goal / 目标：** 形成可操作支付闭环 / Provide a checkout flow

**Implement / 实现：** 从 hold 下单、模拟成功/失败、订单查询；复用 idempotency key / Checkout screens with replay-safe retries

**Learn / 理解：** 重复点击、异步状态、错误恢复 / Duplicate actions and asynchronous UI states

**Verify / 验证：** 重复点击不多下单/付款，过期后不能继续支付 / Test double-clicks, retries and expiry

### U8.6 — 票展示与演示整理 / Tickets + demo polish

**Goal / 目标：** 让完整流程可看可讲 / Finish an end-to-end demo

**Implement / 实现：** 我的票、二维码、中英消费者与管理员网页、场馆/分区/活动/场次/定价/发布、保存前座位草稿编辑器、分页和可浏览 API 契约；数据库已有座位保持只读，继续提供文档化 API 演示；使用合成数据 / Bilingual consumer and administrator pages, unsaved seat-draft editing, pagination, browsable API contracts and synthetic fixtures. Existing saved seats remain read-only.

**Learn / 理解：** 产品演示与技术证据 / Demonstration versus evidence

**Verify / 验证：** 从建场馆到出票完整走通，空态/错误有解释 / Run the full demo and verify error states

<a id="m9"></a>
## M9 — V1补强 / V1 Hardening

### U9.1 — 错误处理补强 / Global error handling

**Goal / 目标：** 统一已有错误语义 / Harden existing error handling

**Implement / 实现：** 整理异常映射/ProblemDetail等既定响应格式、稳定code、request ID；不是首次加鉴权 / Consistent error contracts and redaction

**Learn / 理解：** 错误分类、边界转换 / Error taxonomy and HTTP mapping

**Verify / 验证：** 400/401/403/404/409/429/5xx正确区分，异常无敏感栈 / Test classification and safe responses

### U9.2 — 日志与关联标识 / Logging and request correlation

**Goal / 目标：** 按请求定位问题 / Correlate requests safely

**Implement / 实现：** SLF4J结构化字段、correlation ID、级别与敏感值脱敏 / Structured correlated logs without secrets

**Learn / 理解：** 日志上下文、诊断、隐私 / Logging context and privacy

**Verify / 验证：** 单请求可关联，密码/token/票码不出现 / Verify correlation and redaction

### U9.3 — 索引与执行计划 / Database indexes / EXPLAIN review

**Goal / 目标：** 用查询证据优化数据访问 / Optimize from real query plans

**Implement / 实现：** 检查热点 SQL/EXPLAIN、必要组合索引、过期批次查询；保留写成本比较 / Plan-based indexing with write-cost trade-offs

**Learn / 理解：** B-tree、选择性、复合索引 / Selectivity and composite indexes

**Verify / 验证：** 真实查询对比，锁范围/事务语义不被破坏 / Compare plans without weakening locking semantics

### U9.4 — 完整业务集成测试 / End-to-end integration tests

**Goal / 目标：** 从 HTTP 到 DB 覆盖结算 / Verify the complete workflow

**Implement / 实现：** 真实 MySQL、模拟支付、owner/金额/状态断言；测试隔离与清理 / End-to-end application tests with state assertions

**Learn / 理解：** 集成测试范围、事务验证 / Integration scope and transaction verification

**Verify / 验证：** 正常流/关键失败流通过；外部服务不假装真实接入 / Run success and failure flows honestly

### U9.5 — 并发与竞争补强 / Concurrency hardening

**Goal / 目标：** 覆盖跨模块交错而非只抢一座 / Harden lifecycle concurrency

**Implement / 实现：** 付款/取消/expiry、交叠座位、死锁重试、Redis故障组合；补 100 个预认证不同用户、同一起跑屏障、单个可售座位的正确性实验，分类成功/库存冲突/限流/超时/系统错误并断言数据库不变量 / Cross-module races and dependency failures, plus a barrier-started 100-actor single-seat correctness experiment with separately classified outcomes and database invariants.

**Learn / 理解：** 并发不变量与可观测失败 / Invariants and observable failures

**Verify / 验证：** 无超卖/半组/旧任务误释放，失败类别可解释；健康隔离环境、无取消/过期、所有请求有效时，100 用户应为 1 成功/99 库存冲突。MockMvc HTTP 过滤链 + 真实 MySQL 的功能实验不等于真实网络容量压测 / Verify invariants and classified failures; under controlled valid conditions expect 1 success and 99 inventory conflicts. The MockMvc HTTP-filter/real-MySQL experiment is not a network capacity benchmark.

### U9.6 — API 文档 / OpenAPI documentation

**Goal / 目标：** 公开真实可用接口契约 / Document actual APIs

**Implement / 实现：** OpenAPI、请求/响应/错误与认证例子、模拟支付标记 / Current API contracts and simulator labeling

**Learn / 理解：** 契约文档、schema 与实现同步 / Contract consistency

**Verify / 验证：** 文档反映实际接口，不提前显示未实现路由 / Check documentation against implemented routes

### U9.7 — 架构说明 / Architecture documentation / ADRs where justified

**Goal / 目标：** 记录真正影响产品的取舍 / Explain important architecture choices

**Implement / 实现：** 正常技术架构/ER/时序说明与必要 ADR / Product architecture and justified decisions

**Learn / 理解：** 边界、取舍、设计证据 / Boundaries, trade-offs and evidence

**Verify / 验证：** 图与真实实现相符，关键锁/事务/时间规则明确 / Reconcile diagrams with actual behavior

### U9.8 — V1 README 与演示验收 / README and V1 demo documentation

**Goal / 目标：** 发布真实完成的 V1 / Present an honest V1

**Implement / 实现：** 中英 README、可复现启动/测试、截图或演示、已实现与计划区分 / Bilingual product documentation and reproducible demo

**Learn / 理解：** 技术表达、可复现性 / Technical communication and reproducibility

**Verify / 验证：** 干净 clone 按公开文档可验证；不依赖任何本地提示词 / Verify a public checkout without private helper files

# V2 — 高并发与可靠性 / Concurrency and Reliability

<a id="m10"></a>
## M10 — 公平准入 / Fair Admission Queue

### U10.1 — 公平准入契约 / Admission model and API contract

**Goal / 目标：** 定义公平的具体含义 / Define the fairness policy

**Implement / 实现：** 明确服务器 FIFO、账户/场次身份、队列状态、API、异常恢复限制 / Server FIFO, identity, state and failure policy

**Learn / 理解：** 排队公平、准入与库存区别 / Fairness, admission and inventory distinctions

**Verify / 验证：** 策略例子可判定；不把限流等同完全公平或反机器人 / Verify policy examples without overclaiming fairness

### U10.2 — Redis 等待队列 / Redis waiting queue

**Goal / 目标：** 对同一账户保持一个位置 / Maintain one position per account/session

**Implement / 实现：** Redis 队列/成员索引、服务器序号、原子加入/离开、重复请求返回原位置 / Atomic queue membership and server sequencing

**Learn / 理解：** ZSet、唯一成员、原子更新 / Sorted sets, identity and atomic updates

**Verify / 验证：** 并发/多标签页不多占位，不使用客户端时间插队 / Test duplicates and server-ordered admission

### U10.3 — 准入令牌 / Admission token + TTL

**Goal / 目标：** 让购票资格可验证且限时 / Verify time-bounded admission

**Implement / 实现：** 绑定 user/session/jti/expiry、服务端状态、重放/过期校验 / Actor-bound token and authoritative admission state

**Learn / 理解：** 签名、租约、身份绑定 / Signatures, leases and identity binding

**Verify / 验证：** 偷换用户/场次、过期/重放被拒；token 不等于库存预留 / Test binding and expiry separately from seat ownership

### U10.4 — 受控放行 / Controlled admission rate

**Goal / 目标：** 按容量逐批准入 / Admit at a controlled rate

**Implement / 实现：** 原子发放许可、配置放行速度/活跃窗口、重试不重复授予 / Atomic grants and bounded active admission

**Learn / 理解：** 背压、速率与并发窗口 / Backpressure, rate and concurrency windows

**Verify / 验证：** 多放行 worker 不超额；配置变化不乱序 / Verify concurrent grant correctness and ordering

### U10.5 — 限流与购票上限 / Rate limits and purchase limits

**Goal / 目标：** 保护直接 API 而非只有页面 / Protect the actual purchase API

**Implement / 实现：** 入口强制 token 校验、账户/IP基线限流、1–4座与场次购买上限 / Enforce admission, rate and purchase policies

**Learn / 理解：** 准入、限流、配额、fail-closed / Admission, quotas and controlled failure

**Verify / 验证：** 绕过 UI 不能绕准入，重复请求不多扣配额，拒绝原因明确 / Test bypasses and replay-safe quotas

### U10.6 — 队列并发测试 / Queue correctness / concurrency tests

**Goal / 目标：** 检验排序、恢复和授权 / Verify queue guarantees

**Implement / 实现：** FIFO、重复加入/放行、过期、Redis故障、多实例受控测试 / Ordering, replay, expiry and outage tests

**Learn / 理解：** 并发队列不变量、故障后的公平范围 / Queue invariants and recovery limitations

**Verify / 验证：** Redis不可用停止新准入；既有合法hold结算不被误删 / Verify controlled outage behavior and preserved holds

<a id="m11"></a>
## M11 — Redis/Lua辅助预占 / Redis / Lua Reservation Hot Path

### U11.1 — Redis 座位视图 / Redis seat availability model

**Goal / 目标：** 加速读取而非改变权威 / Add an availability projection

**Implement / 实现：** 定义 session/seat 键、version、过期、回源和可选开关；设计热场次边界 / Versioned cache, fallback and feature flag

**Learn / 理解：** Cache-aside、陈旧视图、热点 / Cache-aside, staleness and hotspots

**Verify / 验证：** 缓存不存在/陈旧均不导致售出越权；回源有界 / Test safe cache misses and stale reads

### U11.2 — Lua 原子辅助预占 / Atomic Lua multi-seat reservation

**Goal / 目标：** 在 Redis 内成组领取短租约 / Acquire atomic Redis-side leases

**Implement / 实现：** 检查并预占全组、owner/attempt/epoch、同slot约束；仅影子/隔离路径 / Bounded all-or-none lease script with ownership

**Learn / 理解：** Lua 原子范围、hash slot、租约 / Script atomicity, cluster slots and leases

**Verify / 验证：** 其中一座冲突整组无改动；不把 Redis 成功当最终成功 / Test all-or-nothing leases without claiming DB settlement

### U11.3 — MySQL 权威确认 / MySQL confirmation / authoritative persistence

**Goal / 目标：** 只在数据库确认后返回成功 / Confirm reservations in MySQL

**Implement / 实现：** 接入既有事务与幂等结果；Redis预占只是筛选，DB失败作owner条件补偿 / Authoritative DB commit with conditional compensation

**Learn / 理解：** 跨系统边界、双写、最终裁决 / Cross-system boundaries and authority

**Verify / 验证：** 陈旧缓存、DB冲突、响应丢失不超卖或重建hold / Test conflicts and lost responses with stable logical results

### U11.4 — 失败与对账恢复 / Redis/MySQL failure and reconciliation strategy

**Goal / 目标：** 清理失败尝试而不误释放别人 / Recover safely from partial failures

**Implement / 实现：** compare-release、未知结果查询、版本重建、Redis重启与有限降级策略 / Ownership-checked repair and bounded degradation

**Learn / 理解：** 租约过期、fencing、对账 / Lease expiry, fencing and reconciliation

**Verify / 验证：** 旧补偿遇新lease不删除；DB已成功不能回滚成可售 / Test stale cleanup against newer owners and committed sales

### U11.5 — 优化路径并发验证 / High-concurrency reservation tests

**Goal / 目标：** 比较正确性再谈速度 / Verify before optimizing

**Implement / 实现：** 多实例、重叠组、TTL竞争、Redis断连/重启、DB回滚测试 / Multi-instance race and fault tests

**Learn / 理解：** 故障注入、策略等价性 / Fault injection and semantic equivalence

**Verify / 验证：** 与DB策略保持相同库存不变量；基础设施失败单列 / Verify equivalent invariants and classified errors

### U11.6 — 局部策略基准 / V1 vs V2 reservation benchmark

**Goal / 目标：** 用小实验决定是否启用优化 / Decide from a focused experiment

**Implement / 实现：** 同数据/语义/硬件的DB与Redis辅助路径对照；不做全平台容量报告 / Controlled strategy comparison, not global capacity claims

**Learn / 理解：** 延迟分位数、冲突率、额外成本 / Latency, contention and overhead

**Verify / 验证：** 保存可复现脚本和真实结果；若变慢诚实报告 / Publish reproducible results including regressions

<a id="m12"></a>
## M12 — 消息基础设施 / Messaging Foundation

### U12.1 — MQ 基础设施 / MQ infrastructure

**Goal / 目标：** 加入一个可本地运行的 broker / Add one runnable broker

**Implement / 实现：** RocketMQ 固定版本、Compose 配置与可达地址；核实客户端兼容 / Pinned broker and compatible client setup

**Learn / 理解：** broker、topic、部署网络 / Broker topology, topics and networking

**Verify / 验证：** 连通性真实验证；不同时引入多个 MQ / Verify connectivity without adding competing brokers

### U12.2 — 事件信封 / Event envelope / schema

**Goal / 目标：** 给消息稳定身份与版本 / Define stable event identity

**Implement / 实现：** event_id/type/schema_version/aggregate/version/time/correlation/payload / Versioned envelope with correlation

**Learn / 理解：** 事件与命令、schema演进、敏感数据 / Events, schemas and data minimization

**Verify / 验证：** 序列化兼容、缺字段拒绝、无token/密码入消息 / Test envelope validation and safe payloads

### U12.3 — 基础生产者 / Producer

**Goal / 目标：** 验证消息发送而不制造业务双写 / Verify publication safely

**Implement / 实现：** 独立样例topic生产者、ack/timeout分类、稳定event ID；尚不直连结算 / Isolated producer demonstration with delivery outcomes

**Learn / 理解：** 确认与未知结果、重发 / Acknowledgement, ambiguity and replay

**Verify / 验证：** 发送成功/超时区分，业务关键事件等待 Outbox / Verify outcomes before enabling business publication

### U12.4 — 基础消费者 / Consumer

**Goal / 目标：** 明确消费与业务效果的边界 / Understand consumption boundaries

**Implement / 实现：** 独立样例消费者、反序列化、处理结果与ack边界；不伪报一次性处理 / Isolated consumer and explicit acknowledgement

**Learn / 理解：** 消费组、重投递、处理结果 / Consumer groups and redelivery

**Verify / 验证：** 消费异常可观察；重投递在测试中被识别 / Observe failures and identify repeated delivery

### U12.5 — 确认与重试语义 / acknowledgement / retry semantics

**Goal / 目标：** 确定所选客户端真实行为 / Verify client-specific delivery semantics

**Implement / 实现：** 核实 RocketMQ 模式的ack/retry规则、超时/重平衡场景；不照搬别的MQ API / Verify chosen broker/client behavior

**Learn / 理解：** at-least-once、offset/ack、重平衡 / Delivery semantics and rebalancing

**Verify / 验证：** 进程失败后行为可重现，不宣称全局exactly-once / Reproduce failure outcomes without exactly-once claims

### U12.6 — 消息集成测试 / messaging integration tests

**Goal / 目标：** 给正式业务接入打基础 / Establish broker test evidence

**Implement / 实现：** 隔离topic/consumer group、发送消费回环、失败和清理 / Isolated messaging integration tests

**Learn / 理解：** 外部依赖测试与环境隔离 / Testing external dependencies

**Verify / 验证：** 实际broker测试与mock测试区分；不留污染数据 / Run real broker tests and clean isolated resources

<a id="m13"></a>
## M13 — Transactional Outbox / Transactional Outbox

### U13.1 — Outbox 数据模型 / Outbox schema

**Goal / 目标：** 持久记录待发布事件 / Persist publication intent

**Implement / 实现：** outbox schema、唯一event ID、状态/attempt/next_retry/lease、索引 / Durable event state, retry and lease fields

**Learn / 理解：** 业务意图、持久重试、查询索引 / Durable intent and retry indexing

**Verify / 验证：** 迁移与约束正确；不以缓存代替持久事件 / Verify durable schema and constraints

### U13.2 — 业务事务写 Outbox / Business transaction + outbox write

**Goal / 目标：** 业务与事件同成同败 / Commit state and event together

**Implement / 实现：** 适当领域操作在本地事务写业务和outbox；首用释放/座位/通知事件 / Transactional business and outbox writes

**Learn / 理解：** dual-write problem、本地原子性 / Dual-write failure and local atomicity

**Verify / 验证：** 业务失败无事件，事件插入失败业务回滚 / Test both rollback directions

### U13.3 — Outbox 发布器 / Outbox publisher

**Goal / 目标：** 可重试地交付持久事件 / Publish durable events reliably

**Implement / 实现：** 有界领取、lease、多实例协调、ack后标记发送；不长时间持DB锁等网络 / Bounded leased publication and ack-based marking

**Learn / 理解：** 领取/发送/确认、崩溃窗口 / Claiming, sending and crash windows

**Verify / 验证：** DB提交后broker失败可恢复；发送中断不丢待处理事件 / Verify recovery after broker and publisher failures

### U13.4 — 重复发布与幂等边界 / Publication idempotency

**Goal / 目标：** 承认重复并确保可安全消费 / Handle duplicate publication

**Implement / 实现：** 重发保留event_id，ack与标记之间崩溃测试，消费者契约不依赖恰好一次 / Preserve event identity across replay

**Learn / 理解：** at-least-once 与业务幂等区别 / Delivery versus effect guarantees

**Verify / 验证：** ack后崩溃会重复而非丢事件；同ID可去重 / Reproduce duplicates and preserve deduplication identity

### U13.5 — 发布恢复与清理 / Recovery / cleanup strategy

**Goal / 目标：** 防止永久卡住或无限增长 / Recover stuck work and control retention

**Implement / 实现：** 过期lease回收、有界退避、poison隔离、只清理安全历史 / Lease recovery, retry and safe retention

**Learn / 理解：** 生命周期、retention、运维恢复 / Retention and operational recovery

**Verify / 验证：** 挂起publisher恢复后可继续，未发布事件不被清理 / Test recovery without deleting pending work

### U13.6 — Outbox 故障测试 / Outbox integration tests

**Goal / 目标：** 证明关键崩溃窗口的行为 / Verify crash-window behavior

**Implement / 实现：** 事务回滚、broker不可用、ack丢失、多publisher、重复发布测试 / Transaction and delivery failure matrix

**Learn / 理解：** 故障模型、重试边界 / Failure models and retry boundaries

**Verify / 验证：** 每个已提交业务事件可恢复；重复有明确下游处理要求 / Verify recoverability and explicit duplicate handling

<a id="m14"></a>
## M14 — 可靠消费 / Consumer Reliability

### U14.1 — 幂等消费者 / Idempotent consumer

**Goal / 目标：** 重复消息只生一次本地业务效果 / Deduplicate local effects

**Implement / 实现：** consumer+event唯一inbox，与派生业务更新同事务，提交后ack / Atomic inbox and business effects before acknowledgement

**Learn / 理解：** 去重事务、外部副作用限制 / Transactional deduplication and external-effect limits

**Verify / 验证：** 并发重复只生一个效果；处理回滚不留下已消费假记录 / Test concurrent replay and rollback

### U14.2 — 有界消费重试 / Retry policy

**Goal / 目标：** 短暂故障可恢复且不压垮下游 / Retry transient failures safely

**Implement / 实现：** 区分可重试/永久错误、指数或合理退避、最大尝试/时间预算 / Classified bounded retry policy

**Learn / 理解：** 退避、抖动、重试风暴 / Backoff, jitter and retry amplification

**Verify / 验证：** 短故障恢复；永久错误不无限重试；原event ID保持 / Test recovery and bounded permanent failures

### U14.3 — 死信队列 / Dead-letter queue

**Goal / 目标：** 保留不可自动处理的消息 / Preserve failed events for inspection

**Implement / 实现：** DLQ路由、错误摘要、权限受控的查看/重放入口或命令 / Dead-letter routing and controlled replay

**Learn / 理解：** 失败隔离、诊断、人工介入 / Isolation, diagnostics and intervention

**Verify / 验证：** 达到阈值进入DLQ，重放不换ID绕过幂等 / Test DLQ transition and identity-preserving replay

### U14.4 — 毒消息治理 / Poison-message handling

**Goal / 目标：** 防单条坏消息阻塞整条消费 / Isolate poison messages

**Implement / 实现：** schema错误/缺字段/永久业务拒绝处理策略、脱敏诊断 / Invalid schema and permanent-error isolation

**Learn / 理解：** 可恢复故障与数据缺陷 / Recoverable errors versus bad data

**Verify / 验证：** 毒消息隔离，后续好消息继续处理 / Verify poison isolation and healthy-message progress

### U14.5 — 可靠性诊断 / Reliability metrics / diagnostics

**Goal / 目标：** 能看见积压与失败 / Expose messaging health

**Implement / 实现：** outbox age、retry/DLQ/inbox统计与结构化日志；M18再完整dashboard / Minimal lag, retry and failure diagnostics

**Learn / 理解：** 业务指标、积压年龄、误报 / Lag age, diagnostics and interpretation

**Verify / 验证：** 注入失败后诊断可定位；不放高基数身份标签 / Verify useful diagnostics without high-cardinality identity labels

### U14.6 — 消费故障路径测试 / Failure-path tests

**Goal / 目标：** 检验重复、乱序与重放 / Verify replay and ordering behavior

**Implement / 实现：** 重复/乱序/回滚/进程失败/外部通知不确定性测试 / Deduplication, ordering and side-effect failure tests

**Learn / 理解：** 事件版本、重建投影、ack顺序 / Versions, projections and acknowledgement order

**Verify / 验证：** 最终派生状态正确；明确不覆盖的外部效果 / Verify local effects and disclose external-effect limits

<a id="m15"></a>
## M15 — 智能候补 / Smart Waitlist

### U15.1 — 候补偏好模型 / Waitlist preference model

**Goal / 目标：** 表达用户可接受的座位组 / Define acceptable seat groups

**Implement / 实现：** 数量、相邻、区域、每座最高价、货币、服务端入队顺序、状态 / Preferences, per-seat price cap and ordering

**Learn / 理解：** 约束满足、价格语义、队列模型 / Constraints and queue modeling

**Verify / 验证：** 数量/币种/跨场次偏好校验；总价与单价不混淆 / Test preference validity and clear price semantics

### U15.2 — 加入与退出候补 / Join / leave waitlist API

**Goal / 目标：** 用户可控地维护一个请求 / Manage waitlist membership

**Implement / 实现：** owner join/leave/read、重复请求复用身份、取消不误放已付票 / Owner-scoped idempotent membership APIs

**Learn / 理解：** 幂等、取消、资源归属 / Idempotency, cancellation and ownership

**Verify / 验证：** 多标签不多占位，别人不能取消我的候补 / Test duplicate membership and authorization

### U15.3 — 释放事件触发匹配 / SeatReleased event integration

**Goal / 目标：** 只用真实释放触发候补 / Trigger matching from committed releases

**Implement / 实现：** 接入Outbox的未付款取消/过期SeatReleased；重复事件只触发安全尝试 / Consume committed release events with safe retries

**Learn / 理解：** 事件驱动与当前权威状态 / Events versus current authoritative state

**Verify / 验证：** 过期旧事件不抢已售/已被持有座位；不引入真实退款 / Test stale events without refund scope expansion

### U15.4 — 连座与偏好匹配 / Adjacent-seat / preference matcher

**Goal / 目标：** 选最早可满足的候补组 / Select the earliest satisfiable request

**Implement / 实现：** 按section/row/block/position找连续组，满足数量/价格；确定性tie-break / Topology-aware deterministic matching

**Learn / 理解：** 扫描/索引、队头阻塞、饥饿trade-off / Matching algorithms, blocking and starvation trade-offs

**Verify / 验证：** 过道断开、不同排、价格上限、多人数量组合测试 / Test adjacency, aisles, prices and group sizes

### U15.5 — 限时购买 offer / Temporary purchase offer

**Goal / 目标：** 先实际持座再保证名额 / Hold inventory before offering it

**Implement / 实现：** 统一原子hold、唯一offer、默认5分钟、确认复用hold、超时安全释放 / Atomic offers with bounded validity and reuse

**Learn / 理解：** 分配原子性、租约、并发matcher / Atomic allocation and competing matchers

**Verify / 验证：** 两matcher不重复分配，重复确认不多下单，offer超时可再匹配 / Test allocation races, replay and offer expiry

### U15.6 — 候补端到端测试 / Waitlist tests

**Goal / 目标：** 验证释放到购买的完整链路 / Verify release-to-purchase behavior

**Implement / 实现：** release/匹配/offer/下单/超时/取消，重复事件与多worker / Full waitlist lifecycle under duplicate delivery

**Learn / 理解：** 事件一致性、公平范围 / Eventual processing and fairness scope

**Verify / 验证：** 无超卖、无半组、owner正确；记录策略无法保证的公平性 / Verify invariants and acknowledge policy limits

<a id="m16"></a>
## M16 — 实时座位图 / Real-Time Seat Map

### U16.1 — WebSocket 接入 / WebSocket infrastructure

**Goal / 目标：** 建立受控实时连接 / Establish controlled realtime connections

**Implement / 实现：** 选定协议、连接生命周期、认证/Origin校验、消息大小上限 / Connection lifecycle and security boundaries

**Learn / 理解：** HTTP升级、连接状态、Origin / Upgrade, connection state and origin checks

**Verify / 验证：** 允许/拒绝连接可测试；不是任意跨域广播 / Test authorized connections and bounded inputs

### U16.2 — 座位状态事件 / Seat-state events

**Goal / 目标：** 向UI传递可识别的新状态 / Deliver versioned seat changes

**Implement / 实现：** 脱敏SeatChanged事件、session/seat/version、按已提交状态发布 / Versioned committed changes without owner data

**Learn / 理解：** 投影、事件顺序、数据最小化 / Projections, ordering and minimal payloads

**Verify / 验证：** 失败事务不广播成功座位；事件不含owner/token / Test commit boundaries and privacy

### U16.3 — 场次订阅 / Session subscription model

**Goal / 目标：** 只接收订阅范围内的消息 / Scope event subscriptions

**Implement / 实现：** session级订阅、权限、退订、连接/订阅数量上限、慢客户端策略 / Scoped bounded subscriptions and slow-client handling

**Learn / 理解：** 广播扇出、资源管理、背压 / Fan-out, resource management and backpressure

**Verify / 验证：** 无跨频道私密泄漏，退订/断连释放资源 / Test scope enforcement and resource cleanup

### U16.4 — 前端实时更新 / Frontend real-time updates

**Goal / 目标：** 让多个窗口看到变化 / Update seat views live

**Implement / 实现：** 在现有Seat Map合并versioned events，重复/旧版本忽略 / Apply monotonic seat updates to the existing UI

**Learn / 理解：** 一致性视图、去重、状态归并 / View consistency and deduplication

**Verify / 验证：** A锁座后B更新，旧事件不回退已售状态 / Verify multi-window updates and no stale rollback

### U16.5 — 重连与重同步 / reconnect / resync behavior

**Goal / 目标：** 断线不会永久保留过期视图 / Recover from missed events

**Implement / 实现：** 退避重连、快照与订阅衔接、gap检测与重拉、缓冲上限 / Reconnect, snapshot handover and gap recovery

**Learn / 理解：** 事件流与快照、丢消息、重同步 / Streams, snapshots and resynchronization

**Verify / 验证：** 断网期间变更重连后收敛，仍由hold API最终裁决 / Test convergence after disconnects

### U16.6 — 实时系统测试 / WebSocket tests

**Goal / 目标：** 检验连接故障与状态一致性 / Verify realtime failure behavior

**Implement / 实现：** 重复/乱序/gap、慢连接、大量订阅有限压测、授权负例 / Event ordering, slow-client and authorization tests

**Learn / 理解：** 连接资源、最终一致与正确性边界 / Connection resources and consistency limits

**Verify / 验证：** 无无限buffer、错误订阅被拒、座位不因UI状态超卖 / Verify bounded resources and authoritative booking safety

<a id="m17"></a>
## M17 — 负载测试 / Load Testing

### U17.1 — k6 基线 / k6 baseline

**Goal / 目标：** 建立可复现负载工具 / Establish reproducible load tooling

**Implement / 实现：** 脚本、合成数据seed、目标地址保护、结果输出约定；只压自有环境 / Safe load harness with synthetic data

**Learn / 理解：** VU、arrival rate、预热、测量 / Virtual users, arrivals and warm-up

**Verify / 验证：** 低负载脚本可跑且清楚分类响应；默认不压外站 / Verify safe targets and classified responses

### U17.2 — 真实流量场景 / realistic traffic scenarios

**Goal / 目标：** 区分读多与热门抢票 / Model representative workloads

**Implement / 实现：** 浏览/查询/排队/锁座/支付混合、hot seat、非热点、超时取消 / Read, admission, reservation and settlement mixes

**Learn / 理解：** 热点分布、业务成功与冲突 / Hotspot distribution and business outcomes

**Verify / 验证：** 数据量/seat pool/用户流明确；不是全请求硬打单接口 / Validate realistic scenarios and data setup

### U17.3 — 容量与延迟指标 / latency / throughput / error metrics

**Goal / 目标：** 度量完整服务表现 / Measure performance honestly

**Implement / 实现：** P50/P95/P99、吞吐、等待/冲突/失败类别、CPU/RAM/连接池 / Latency, throughput and resource metrics

**Learn / 理解：** 百分位、错误分母、瓶颈 / Percentiles, denominators and bottlenecks

**Verify / 验证：** 统计口径可复现，不把409等同系统崩溃或反向掩盖超时 / Verify consistent and honest classification

### U17.4 — 两种策略正式对照 / V1 DB-lock vs V2 optimized benchmark

**Goal / 目标：** 检验 Redis 优化是否值得 / Evaluate the optimization fairly

**Implement / 实现：** 相同环境/语义/数据、预热/重复次数、策略开关；复用U11.6基础 / Controlled repeated benchmark with equivalent semantics

**Learn / 理解：** 实验控制、方差、性能取舍 / Experimental control and variance

**Verify / 验证：** 公布两边实际值及限制，无虚构大QPS / Report actual comparisons without invented capacity

### U17.5 — 瓶颈分析与改进 / bottleneck analysis

**Goal / 目标：** 用证据定位一次可解释优化 / Make an evidence-driven improvement

**Implement / 实现：** 关联锁等待/连接池/CPU/MQ积压，选一个瓶颈做小改动与回归 / Diagnose and improve one measured bottleneck

**Learn / 理解：** 因果假设、性能回归、饱和 / Hypotheses, regressions and saturation

**Verify / 验证：** 同条件复测，正确性测试不退步；失败改进也记录 / Retest under controls without weakening invariants

### U17.6 — V2 结果发布 / publish measured benchmark results

**Goal / 目标：** 形成可信高并发展示 / Present verified V2 behavior

**Implement / 实现：** 中英README、benchmark说明/图、运行拓扑与限制、实际demo / Bilingual results, topology and reproducible demonstration

**Learn / 理解：** 可复现报告、范围限定 / Reproducible reporting and scoped claims

**Verify / 验证：** 未测不写数，V2全部核心功能可验证；不要求先做V3 / Publish only measured results and a runnable V2

# V3 — 运营工程与智能扩展 / Operations and Intelligent Extensions

<a id="m18"></a>
## M18 — 可观测性 / Observability

### U18.1 — 应用指标基线 / application metrics baseline

**Goal / 目标：** 将现有诊断统一成指标 / Standardize application metrics

**Implement / 实现：** 整合已有计数/耗时，定义业务成功/冲突/失败与命名单位 / Metric names, units and outcome taxonomy

**Learn / 理解：** counter/gauge/histogram、基数 / Metric types and cardinality

**Verify / 验证：** 重复事件不重复增加业务成功数，敏感ID不作label / Verify meaningful counts and bounded labels

### U18.2 — Prometheus 接入 / Prometheus integration

**Goal / 目标：** 可持续抓取本地指标 / Scrape operational metrics

**Implement / 实现：** Micrometer兼容配置、受控指标端点、Prometheus Compose与保留期 / Secure metric endpoint and local scraping

**Learn / 理解：** pull采样、scrape、retention / Scraping and retention

**Verify / 验证：** 真实请求产生指标，管理端点不公开敏感信息 / Verify scraping and access restrictions

### U18.3 — Grafana 看板 / Grafana dashboards

**Goal / 目标：** 把指标变成可解释状态 / Visualize operational behavior

**Implement / 实现：** 请求/延迟/冲突/队列/DB资源dashboard，提供可重建配置 / Reproducible dashboards for traffic and dependencies

**Learn / 理解：** 聚合、窗口、图表误读 / Aggregation, windows and interpretation

**Verify / 验证：** 同一次测试图与底层值一致，不使用伪造截图 / Validate dashboards against real metrics

### U18.4 — 业务指标 / business metrics

**Goal / 目标：** 识别技术健康但业务失败 / Observe business outcomes

**Implement / 实现：** hold成功、支付失败、offer接受/超时、库存不变量诊断 / Ticketing and waitlist business metrics

**Learn / 理解：** 技术指标vs业务指标、幂等计数 / Technical versus business signals

**Verify / 验证：** 重复请求不膨胀售出票数，能区分无库存和服务故障 / Verify deduplicated counts and meaningful outcomes

### U18.5 — 可行动告警 / practical alerts

**Goal / 目标：** 让告警对应实际故障 / Create actionable alerts

**Implement / 实现：** 少量阈值/持续窗口、outbox积压年龄、资源饱和，附正常处理说明 / Focused alerts with practical response guidance

**Learn / 理解：** 告警噪声、窗口、操作判断 / Alert noise and operational judgment

**Verify / 验证：** 注入故障可触发且恢复后清除，阈值有测量理由 / Test firing and recovery with justified thresholds

<a id="m19"></a>
## M19 — 分布式追踪 / Distributed Tracing

### U19.1 — OpenTelemetry 采集 / OpenTelemetry instrumentation

**Goal / 目标：** 为真实执行路径建立trace / Instrument actual execution boundaries

**Implement / 实现：** 选择兼容instrumentation、HTTP/JDBC/worker边界，避免重复埋点 / Compatible HTTP, DB and worker instrumentation

**Learn / 理解：** span、trace、上下文 / Spans, traces and context

**Verify / 验证：** 一次请求能看到真实调用，耗时不是虚构层级 / Inspect real traces and avoid invented spans

### U19.2 — 跨边界上下文传播 / trace-context propagation

**Goal / 目标：** 将HTTP和消息处理关联 / Correlate HTTP and messaging work

**Implement / 实现：** traceparent/correlation envelope、线程切换、MQ异步链路或links / Propagation across threads and broker boundaries

**Learn / 理解：** 异步因果、parent与link / Asynchronous causality and links

**Verify / 验证：** 发送到消费能追溯；无串号/跨请求上下文污染 / Verify correlation and isolation

### U19.3 — 采样与敏感数据 / sampling and sensitive-data redaction

**Goal / 目标：** 控制成本与隐私泄露 / Bound telemetry cost and exposure

**Implement / 实现：** 采样策略、字段白名单、token/票码/个人信息脱敏 / Sampling and attribute allowlists

**Learn / 理解：** 采样偏差、数据最小化 / Sampling bias and minimization

**Verify / 验证：** 敏感输入不出现在导出trace，采样限制诚实说明 / Verify redaction and explain sampling limits

### U19.4 — Trace 可视化 / trace visualization

**Goal / 目标：** 通过观测定位真实慢请求 / Inspect real slow requests

**Implement / 实现：** 选一个兼容collector/backend、本地配置、日志/指标关联 / One tracing backend with correlation

**Learn / 理解：** 跨信号定位、延迟分解 / Correlated diagnosis and latency decomposition

**Verify / 验证：** 注入延迟能定位到实际边界，无全局任意查询权限 / Diagnose injected latency with scoped access

### U19.5 — Tracing 验证 / tracing verification

**Goal / 目标：** 防止观测破坏主业务 / Verify tracing reliability

**Implement / 实现：** trace连续性、采样、脱敏、collector不可用时的边界测试 / Continuity, redaction and telemetry-outage tests

**Learn / 理解：** 观测依赖的失败隔离 / Telemetry failure isolation

**Verify / 验证：** collector故障不导致重复结算或无限阻塞请求 / Verify bounded effects and intact business invariants

<a id="m20"></a>
## M20 — 韧性 / Resilience

### U20.1 — 调用超时 / timeouts

**Goal / 目标：** 为等待建立时间预算 / Bound waits with deadlines

**Implement / 实现：** 盘点外部调用/DB/MQ等待，配置分层budget，timeout结果分类 / End-to-end and dependency timeout budgets

**Learn / 理解：** deadline vs timeout、未知结果 / Deadlines, timeouts and ambiguous results

**Verify / 验证：** 慢依赖请求及时结束；未知支付不回报假成功 / Verify bounded waits and honest outcomes

### U20.2 — 安全重试 / bounded retries

**Goal / 目标：** 只重试可安全重复的操作 / Retry only safe operations

**Implement / 实现：** 统一退避/次数/总预算，写请求依赖幂等，不多层指数放大 / Bounded idempotent retries without amplification

**Learn / 理解：** retry storm、幂等与预算 / Retry amplification and budgets

**Verify / 验证：** 短暂故障恢复；非幂等效果不重复；上层deadline生效 / Test recovery without duplicate effects

### U20.3 — 熔断 / circuit breaker

**Goal / 目标：** 隔离持续故障依赖 / Isolate persistently failing dependencies

**Implement / 实现：** 对有实际远程边界的调用配置breaker；没有理由则先说明 / Circuit breaker for a real justified dependency

**Learn / 理解：** open/half-open/closed、fallback语义 / Breaker states and honest fallback

**Verify / 验证：** 故障打开、探测恢复；fallback不绕过库存/结算 / Verify transitions without violating correctness

### U20.4 — 隔舱与并发隔离 / bulkhead isolation

**Goal / 目标：** 限制单依赖耗尽资源 / Bound dependency resource consumption

**Implement / 实现：** 有界并发/队列或线程隔离，保护结算与派生通知 / Bulkheads with bounded concurrency and queues

**Learn / 理解：** bulkhead、线程池、背压 / Resource isolation and backpressure

**Verify / 验证：** 慢通知不拖垮核心，饱和明确拒绝而非无限排队 / Test isolation and explicit saturation behavior

### U20.5 — 限流联动 / rate-limit integration

**Goal / 目标：** 整合而不是重复建立限流 / Integrate existing traffic controls

**Implement / 实现：** 复用M10/M23前已有政策，联动超时/饱和信号，保持配额语义 / Reuse admission controls and consistent quotas

**Learn / 理解：** 限流/熔断/准入区别 / Rate limiting, circuit breaking and admission

**Verify / 验证：** 降级不让绕过购票限制，错误码/重试提示一致 / Verify policy continuity under degradation

### U20.6 — 韧性故障演练 / failure / resilience tests

**Goal / 目标：** 测清恢复而非只配组件 / Validate failure and recovery behavior

**Implement / 实现：** 延迟、短断连、长故障、资源耗尽组合测试与恢复 / Controlled latency, outage and saturation experiments

**Learn / 理解：** 恢复时间、级联故障、边界 / Recovery and cascading failures

**Verify / 验证：** 业务不变量保持，观测能解释，恢复无重试风暴 / Verify invariants, diagnosis and bounded recovery

<a id="m21"></a>
## M21 — 选择性服务拆分 / Selective Service Extraction

### U21.1 — 拆分分析与决策 / extraction analysis and ADR

**Goal / 目标：** 证明独立服务有收益 / Justify service extraction

**Implement / 实现：** 从真实负载/故障/部署要求选一个边界，正常ADR记录代价；可明确延期 / Evidence-based boundary choice or explicit deferral

**Learn / 理解：** 服务边界、自治、成本 / Boundaries, autonomy and cost

**Verify / 验证：** 说明不拆与拆的差异；不能凭技术清单决定 / Compare alternatives using actual evidence

### U21.2 — 首个独立服务切片 / extract the first justified service

**Goal / 目标：** 安全落地最小可独立部署单元 / Extract a safe deployable slice

**Implement / 实现：** 先声明最小契约/数据所有权/失败语义，再移动选定边界；后两Unit进一步完善 / Define minimal contracts before extraction

**Learn / 理解：** 进程边界、数据权限、部署 / Process boundaries, ownership and deployment

**Verify / 验证：** 独立启动可验证，不跨服务直接访问Mapper或假本地事务 / Verify genuine isolation and transactional boundaries

### U21.3 — 服务契约 / explicit service contract

**Goal / 目标：** 明确兼容演进与调用责任 / Formalize service contracts

**Implement / 实现：** API/事件schema、版本策略、错误/超时/幂等、契约测试 / Versioned interfaces and failure semantics

**Learn / 理解：** 契约兼容、调用方责任 / Compatibility and caller responsibilities

**Verify / 验证：** 旧/新schema场景测试，超时重试语义一致 / Test compatibility and retry behavior

### U21.4 — 数据所有权 / data ownership boundary

**Goal / 目标：** 消除隐藏共享数据库写入 / Enforce data ownership

**Implement / 实现：** 完成迁移/权限/回填/回滚设计；核心跨服务流程另定Saga等协议或不拆 / Ownership migration and explicit consistency protocol

**Learn / 理解：** 本地事务边界、补偿、数据迁移 / Transactions, compensation and migration

**Verify / 验证：** 原服务不能写新owner数据；恢复路径可执行 / Verify ownership enforcement and recovery

### U21.5 — 跨服务集成测试 / cross-service integration tests

**Goal / 目标：** 验证网络失败后的业务结果 / Test cross-service failure behavior

**Implement / 实现：** 服务不可用/消息重复/部分成功/契约变更的真实集成测试 / Outage, replay and partial-failure scenarios

**Learn / 理解：** 分布式故障、收敛、契约 / Distributed failures and convergence

**Verify / 验证：** 不会超卖/双重结算，未知/补偿状态可查询 / Verify invariants and observable recovery states

### U21.6 — 部署与操作更新 / local deployment / operations update

**Goal / 目标：** 让新拓扑可复现运行 / Reproduce the extracted topology

**Implement / 实现：** Compose/CI/健康检查/trace/公开文档更新；无强制Kubernetes / Deployment and documentation for the actual topology

**Learn / 理解：** 独立发布、依赖顺序、诊断 / Deployment ordering and diagnostics

**Verify / 验证：** 干净环境按文档可启动，原有测试契约保持 / Verify reproducible startup and preserved contracts

<a id="m22"></a>
## M22 — 票转让与受控模拟转售 / Ticket Transfer / Controlled Resale

### U22.1 — 权益与凭证分离 / ticket ownership model

**Goal / 目标：** 为转让保存唯一权益和历史 / Separate entitlement from credentials

**Implement / 实现：** 稳定Ticket权益、credential版本、owner历史、唯一当前凭证约束 / Stable entitlement and versioned credentials

**Learn / 理解：** 资源身份、历史与当前状态 / Stable identity and history

**Verify / 验证：** 不能靠删除唯一键允许两张有效票 / Verify one entitlement and one current credential

### U22.2 — 转让流程 / transfer flow

**Goal / 目标：** 一次性转移合法用户的权益 / Transfer an owned entitlement

**Implement / 实现：** 发起/接受/取消的明确状态与owner校验，使用合成账户 / Authorized transfer state machine

**Learn / 理解：** 状态转换、双边动作、授权 / Two-party transitions and authorization

**Verify / 验证：** 别人不能转我的票；并发转让只有一条合法结果 / Test ownership and competing transfers

### U22.3 — 旧凭证失效与重发 / old-ticket invalidation + reissue

**Goal / 目标：** 转让后旧二维码不可继续有效 / Invalidate old credentials atomically

**Implement / 实现：** 同事务owner更新、旧credential废止、新版本发行、并发验证 / Atomic ownership and credential rotation

**Learn / 理解：** 凭证生命周期、TOCTOU / Credential lifecycles and validation races

**Verify / 验证：** 旧码失败，新码唯一，事务失败不半转让 / Verify invalidation, uniqueness and rollback

### U22.4 — 受控模拟转售 / simulated resale pricing rules

**Goal / 目标：** 演示价格政策而非真实交易市场 / Simulate a controlled resale policy

**Implement / 实现：** 明确定价上限规则与模拟结算，限本地合成数据，不承诺法律合规 / Configurable simulated pricing and settlement

**Learn / 理解：** 规则边界、费用语义、模拟限制 / Policy boundaries and simulation limits

**Verify / 验证：** 超限/币种错误拒绝，未接真实资金仍明确标记 / Test policy violations with honest simulation labeling

### U22.5 — 所有权审计 / ownership audit trail

**Goal / 目标：** 追踪产品权益变更 / Audit entitlement changes

**Implement / 实现：** 只记录必要的业务所有权事件/时间/操作者，访问与保留期 / Minimal access-controlled ownership audit

**Learn / 理解：** 所有权审计的完整性、保留期与隐私 / Ownership audit integrity, retention and privacy

**Verify / 验证：** 原始/当前owner可核对，无敏感凭证写日志 / Verify traceability without leaking credentials

### U22.6 — 转让与转售测试 / transfer/resale tests

**Goal / 目标：** 覆盖重放与并发资产转移 / Test replay-safe transfers

**Implement / 实现：** 双重转让、旧码、取消/接受竞争、模拟价格违规、回滚 / Transfer, validation and settlement races

**Learn / 理解：** 资产不变量、失败恢复 / Entitlement invariants and recovery

**Verify / 验证：** 一权益不多卖，旧码不可用；结果可解释 / Verify unique ownership and invalid credentials

<a id="m23"></a>
## M23 — 反滥用 / Anti-Abuse

### U23.1 — 账户与IP限流增强 / IP/account rate limits

**Goal / 目标：** 保护入口同时考虑误伤 / Refine abuse controls

**Implement / 实现：** 复用既有限流器，分路由/账户/IP预算、共享NAT例外与错误说明 / Refine existing controls with explicit shared-IP considerations

**Learn / 理解：** 风险信号、误封、限流键 / Signals, false positives and rate-limit keys

**Verify / 验证：** 同IP多正常账户不会默认被判同一人，阈值可测试 / Test shared-IP behavior and configured limits

### U23.2 — 累计购买上限 / per-user purchase limits

**Goal / 目标：** 防分多次请求绕过配额 / Enforce cumulative purchase limits

**Implement / 实现：** 在事务中协调hold/paid配额、取消/到期释放、重试不重复计数 / Transactional quotas with replay-safe lifecycle updates

**Learn / 理解：** 配额并发、已购与暂持区别 / Concurrent quotas and committed versus held capacity

**Verify / 验证：** 多实例并发不能超购，过期释放正确 / Test concurrent limits and safe quota release

### U23.3 — 最小风险信号 / account/device risk signals

**Goal / 目标：** 增加可解释且克制的风险依据 / Use minimal explainable risk signals

**Implement / 实现：** 默认合成/短期session信号，不侵入式指纹，不采真实证件 / Synthetic or short-lived signals without invasive fingerprinting

**Learn / 理解：** 隐私最小化、信号不等于事实 / Data minimization and uncertainty

**Verify / 验证：** 信号过期清理可验证，不把设备/IP当唯一身份 / Test retention without equating signals to identity

### U23.4 — 异常行为规则 / suspicious-behavior rules

**Goal / 目标：** 将风险判断变成可测试政策 / Define testable abuse policies

**Implement / 实现：** 有限规则、阈值/理由、明确限制动作、误判回退 / Bounded explainable rules and reversible restrictions

**Learn / 理解：** 规则引擎取舍、精确率/召回 / Rule trade-offs and false-positive costs

**Verify / 验证：** 正常/异常/边界样本都有预期；不是黑盒全封 / Test normal, abusive and boundary cases

### U23.5 — 运营查看 / operator visibility

**Goal / 目标：** 让限制可审查而不泄露隐私 / Enable controlled operator review

**Implement / 实现：** 权限受控查看聚合规则结果、脱敏原因、必要撤销动作 / Authorized inspection of minimized risk outcomes

**Learn / 理解：** 最小权限、操作审计 / Least privilege and operational auditing

**Verify / 验证：** 普通用户不可看风险后台；操作边界可测 / Test operator authorization and scoped actions

### U23.6 — 反滥用验证 / anti-abuse tests

**Goal / 目标：** 用合成对抗测试评估限制 / Evaluate controls with synthetic cases

**Implement / 实现：** 绕过准入/换key/重复重试/共享IP/并发配额等负例 / Synthetic bypass and false-positive scenarios

**Learn / 理解：** 防护局限、可解释性 / Defense limitations and explainability

**Verify / 验证：** 列出已挡和未覆盖威胁，不承诺彻底防机器人 / Report covered and uncovered threats honestly

<a id="m24"></a>
## M24 — 可选AI运营助手 / Optional AI Ops Copilot

### U24.1 — 只读运营工具契约 / Ops tool contracts and permission boundaries

**Goal / 目标：** 先限定AI能访问什么 / Bound AI operations capabilities

**Implement / 实现：** metrics/logs/traces白名单工具、运营角色、输入schema、脱敏与时间上限 / Read-only scoped tool contracts

**Learn / 理解：** 权限边界、工具输入、不可信数据 / Permissions, schemas and untrusted content

**Verify / 验证：** 无任意SQL/shell/退款/写配置工具；越权拒绝 / Verify absence of arbitrary write or execution tools

### U24.2 — 指标查询工具 / metrics query tool

**Goal / 目标：** 从真实指标提供有依据结果 / Query evidence from real metrics

**Implement / 实现：** 固定/受限查询模板、时间窗口、单位和数据缺口标记 / Bounded metric queries with units and gaps

**Learn / 理解：** 时序数据、查询范围、证据 / Time series, query scope and evidence

**Verify / 验证：** 空数据不编造数值，越界查询被拒 / Test missing data and query restrictions

### U24.3 — 日志与Trace查询工具 / logs / traces query tools

**Goal / 目标：** 取证而不把日志当指令 / Retrieve logs and traces as data

**Implement / 实现：** 受限过滤/条数/时间、脱敏、结果引用ID；日志文本不执行 / Scoped redacted evidence retrieval

**Learn / 理解：** prompt injection、检索边界 / Injection risk and retrieval boundaries

**Verify / 验证：** 恶意日志指令无效，秘密不泄露，查询有界 / Test injected instructions and secret redaction

### U24.4 — LLM 工具编排 / LLM/tool-calling orchestration

**Goal / 目标：** 将工具证据组织为解释 / Produce grounded operational explanations

**Implement / 实现：** 可替换模型adapter、离线fake、tool loop次数/超时/成本预算、事实与推断区分 / Bounded orchestration with offline testing

**Learn / 理解：** tool calling、上下文、根因不确定性 / Tool calling, context and causal uncertainty

**Verify / 验证：** 回答引用实际证据，相关性不伪称确定根因 / Verify evidence grounding and qualified inferences

### U24.5 — 权限与安全护栏 / guardrails / access controls

**Goal / 目标：** 让模型无法扩大工具权限 / Enforce permissions outside the model

**Implement / 实现：** 服务端授权、schema校验、输出脱敏、提示注入/越权拒绝、无自主变更 / Server-enforced access and data controls

**Learn / 理解：** 模型建议vs系统强制策略 / Model suggestions versus enforced policy

**Verify / 验证：** prompt诱导不能退款/查他人敏感数据；安全边界可测试 / Test unauthorized and injected requests

### U24.6 — 评估与演示 / evaluation and demo

**Goal / 目标：** 证明助手在限定范围内有用 / Evaluate the bounded assistant

**Implement / 实现：** 故障/无数据/注入/权限/成本样本；正确性/证据/拒绝指标与只读demo / Offline evaluation and read-only demonstration

**Learn / 理解：** Evaluation、证据质量、局限 / Evaluation, grounding and limitations

**Verify / 验证：** 真实与mock验证分开；README不虚报自主诊断或生产能力 / Separate mocked and live evidence and disclose limits

---

## 版本完成条件 / Version exit criteria

### V1
管理员可通过中英网页建场馆、分区、座位草稿、活动、价格和场次并原子发布；API 演示同样有公开说明，已有数据库座位只读。用户能登录、浏览、成组持座、下单、模拟支付、取票。截止/取消/重试/越权/并发不破坏规格中的不变量。真实 MySQL 测试及 100 用户单座竞争有执行证据，干净 clone 不依赖任何本地助手文件也能按 README 构建和验证。V1 验收不代表 V2/V3 目标完成。

A V1 release includes bilingual administrator creation/publication and consumer booking pages, an unsaved-seat draft editor with existing database seats read-only, tested lifecycle invariants, executed 100-user single-seat competition and reproducible public setup instructions. V1 acceptance does not complete the V2/V3 project goals. Design claims and unexecuted tests are not completion evidence.

### V2
准入/Redis优化/MQ/Outbox/可靠消费/候补/实时视图与既有交易整合；错误/重复/故障恢复有测试。性能报告列出真实环境与口径，优化结果可复现，不能为了数字改变正确性。

A V2 release integrates the new mechanisms without weakening booking invariants, and provides repeatable failure and performance evidence.

### V3
逐项展示真实实现和限制；服务拆分基于证据；转售为模拟；AI只读、受控、可评估。未做或经决定延期的工作明确标为计划/延期，不假报完成。

V3 capabilities are described independently and honestly. Deferred or unimplemented extensions remain planned, not completed. No special progress file or learning report is required to use this roadmap.
