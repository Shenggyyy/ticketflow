# TicketFlow

**公平、可靠的活动票务平台 / Fair & Reliable Event Ticketing Platform**

[English](README.en.md) · [完整项目规格](PROJECT_SPEC.md) · [开发路线](ROADMAP.md)

## V1 概览

TicketFlow 是基于 Java 21 和 Spring Boot 的模块化单体，提供中英双语 React 界面。管理员定价并发布场次，登录用户可一次锁定 1–4 个座位，按服务端价格快照下单，模拟支付失败后重试，再查看本人电子票。MySQL 负责库存裁决，结算和出票在同一事务中提交。V1 的 Redis 仅用于连接和健康检查。公平准入、分布式预占和消息队列仍在计划中。[可选购票助手](#可选购票助手)独立运行，调用 V1 API。

### 快速演示

从 `main` 的干净副本开始，准备 JDK 21、支持 Linux 容器的 Docker Compose、PowerShell 7、Node 24.19.0 和 pnpm 11.25.0。在仓库根目录执行以下命令。[隔离演示脚本](infra/verify-compose.ps1) 自动生成合成凭据与数据，使用随机本地端口运行 Playwright，退出时只清理自己的容器和数据卷。无需配置 `.env`。

```powershell
.\mvnw.cmd -B -ntp -DskipTests package
Push-Location frontend
pnpm install --frozen-lockfile
pnpm exec playwright install chromium
Pop-Location
pwsh -File ./infra/verify-compose.ps1 -Demo
```

Linux/macOS 用 `bash ./mvnw` 替换 `.\mvnw.cmd`。手动演示时，先配置合成 ADMIN 并[启动 Compose](#运行与测试)，再按[网页演示](#网页演示与合成管理员操作)发布场次。切换到 USER 登录，选两座、成组锁座、下单，先模拟失败再模拟成功，最后查看两张本人电子票。

### 验证证据

`main` [验证提交 `37d41f8`](https://github.com/Shenggyyy/ticketflow/commit/37d41f8ad5aaf8eca587be0305be1fc7ee9308f7) · [已通过的 GitHub Actions 运行与日志](https://github.com/Shenggyyy/ticketflow/actions/runs/37110288215)

| 检查 | 复现命令 | 该提交通过的项目 |
|---|---|---|
| Java | `.\mvnw.cmd -B -ntp -Pintegration verify` | 26 项单元测试、73 项集成测试 |
| 前端 | 在 `frontend/` 执行 `pnpm test` 和 `pnpm build` | 22 项测试及生产构建 |
| 浏览器 | 上述隔离演示 | 购票 8 项、管理与目录 6 项 |

[HundredUserRaceIT](src/test/java/com/ticketflow/reservation/HundredUserRaceIT.java) 让 100 个不同的预认证用户在同一起跑屏障后争抢一个可售座位，请求经过 MockMvc、Spring Security 和真实 MySQL。在受控时间、无取消和到期的条件下，**1 次锁座成功，99 次返回 409 `SEAT_UNAVAILABLE`**，限流、超时和系统错误均为 0。数据库仅产生一条 hold 和一条持座明细，售出和出票均为 0。该实验只验证并发正确性，未测量 QPS、TCP 吞吐、延迟分位数或生产容量。

[FullWorkflowIT](src/test/java/com/ticketflow/order/FullWorkflowIT.java) 重放双座锁座与下单请求，模拟一次支付失败，再用不同 key 并发确认 4 次，断言仅成功结算一次、本人获得两张票。请求冲突见 [HoldFlowIT](src/test/java/com/ticketflow/reservation/HoldFlowIT.java)，过期旧任务见 [HoldLifecycleIT](src/test/java/com/ticketflow/reservation/HoldLifecycleIT.java)，支付与取消或到期的竞争见 [SettlementIT](src/test/java/com/ticketflow/payment/SettlementIT.java)。

## 产品方向

TicketFlow 是独立设计的 Java 后端项目，面向指定座位的活动售票。重点是多人全或无锁座、安全结算、到期释放、受控准入、候补分配，以及可靠的座位状态反馈。

| 版本 | 规划范围 |
|---|---|
| V1 | 模块化单体、认证、场馆与场次、MySQL 原子持座、订单、模拟支付、票权益、最小网页演示与测试 |
| V2 | 公平准入、Redis 辅助预约、RocketMQ、Outbox、幂等消费、智能候补、实时座位图与实测压测 |
| V3 | 可观测性、Tracing、韧性、有理由的服务拆分、转让/模拟转售、反滥用、可选只读 AI 运营助手 |

## 技术方向

已实现后端使用 Java 21、Spring Boot 4.1.1、MyBatis Starter 4.0.0。固定 Boot BOM 管理 Flyway 12.4.0（含 `flyway-mysql`）、Connector/J 9.7.0、Jupiter 6.0.3、Mockito 5.23.0 和 Testcontainers 2.0.5。Maven Wrapper 3.3.4 固定 Maven 3.9.11，并校验分发包 SHA-256。容器固定 MySQL 8.4.11、Redis 8.10.2 和 Temurin 21.0.10_7 JRE。

Spring Security 使用 Boot 管理的版本与 Nimbus JWT Resource Server。前端固定 React 19.3.0、TypeScript 7.0.2、Vite 8.3.2、Playwright 1.63.0、Node 24.19.0 和 pnpm 11.25.0。RocketMQ 与 V3 组件仍是计划；不使用 JPA 数据层。

## 核心设计保证

一个场次座位不能重复售出；一组座位全持有或全失败；订单保存服务端价格快照且不延长 hold 期限；请求重放不产生重复结算效果。Redis 缓存与实时 UI 状态不能覆盖权威库存校验。

V1 使用数据库本地事务；V2 为适合的派生处理增加可靠异步机制，不自动拆散核心事务；部分 V3 扩展需要独立的边界设计与证据。

## 运行与测试

从仓库根目录运行命令。需要 JDK 21；集成测试/容器运行需要可连接的 Linux Docker daemon 及 Compose v2 或更新版本。无需全局安装 Maven。首次构建需要访问 Maven Central，首次运行容器需要访问镜像仓库。

Windows PowerShell：

```powershell
.\mvnw.cmd -B -ntp test
.\mvnw.cmd -B -ntp -Pintegration verify
.\mvnw.cmd spring-boot:run
```

Linux/macOS：

```sh
bash ./mvnw -B -ntp test
bash ./mvnw -B -ntp -Pintegration verify
bash ./mvnw spring-boot:run
```

`test` 执行 `*Test`，无需 Docker；`-Pintegration verify` 还通过 Failsafe 执行 `*IT`，使用全新 MySQL/Redis 容器覆盖迁移重放、UTC、回滚、连接与依赖故障。缺少 Docker 会使集成验证失败，不会静默跳过。Testcontainers 清理自己的测试容器。XML 结果位于 `target/surefire-reports/` 和 `target/failsafe-reports/`。

未指定 active profile 时，默认 `bootstrap` 在 `http://127.0.0.1:8080` 启动，不连接 MySQL/Redis。检查 `GET /actuator/health`。这是启动切片，尚无票务业务。

运行完整本地基础设施：

```powershell
if (-not (Test-Path .env)) { Copy-Item .env.example .env }
# 手动演示时设置 ADMIN_BOOTSTRAP_ENABLED=true，填写合成的 ADMIN_BOOTSTRAP_EMAIL 和 ADMIN_BOOTSTRAP_PASSWORD。
# 在 .env 填写 DB_PASSWORD、MYSQL_ROOT_PASSWORD、REDIS_PASSWORD、JWT_KEY、TICKET_CREDENTIAL_KEY。
# 本地分别生成两个独立密钥（JWT_KEY、TICKET_CREDENTIAL_KEY）：[Convert]::ToBase64String([System.Security.Cryptography.RandomNumberGenerator]::GetBytes(32))
.\mvnw.cmd -B -ntp package
docker compose --env-file .env -f infra/compose.yml up --build -d --wait
docker compose --env-file .env -f infra/compose.yml ps
# 演示结束后再停止服务
# docker compose --env-file .env -f infra/compose.yml down
```

POSIX 使用 `test -e .env || cp .env.example .env` 和 `bash ./mvnw` 完成等义步骤。Compose 使用 `.env` 插值；Maven/Spring 不会自动将该文件导入宿主进程。宿主运行 `local` 时，需将同样的值导出为环境变量。默认宿主端口为 3306/6379/8080，均只绑定 loopback；占用时在 `.env` 修改。容器间使用服务名和内部端口。`down` 保留命名数据卷。

| Profile | 行为 |
|---|---|
| `bootstrap`（默认） | 无需基础设施启动；只有健康接口 |
| `local` | 需要 MySQL 和带认证的 Redis；连接/命令等待有上限 |
| `test` | 相同基础设施配置；集成 fixture 提供随机端口及合成凭据 |
| `production` | 必须显式提供基础设施配置；仅为配置基线 |

宿主必填值：`DB_HOST`、`DB_NAME`、`DB_USERNAME`、`DB_PASSWORD`、`REDIS_HOST`、`REDIS_PASSWORD`、`JWT_KEY`、`TICKET_CREDENTIAL_KEY`。端口、连接池、Redis 超时与关闭宽限期见 `.env.example`；非法配置启动失败。配置对象输出会隐藏凭据。连接使用 UTC，Flyway 禁止 clean 和 baseline-on-migrate。已提交并共享的迁移通过新增版本演进。

运行时 Dockerfile 只复制 `target/ticketflow.jar` 和健康探针，使用 UID/GID 10001，健康接口只显示聚合结果。构建 jar 后，可复现 Compose 持久性/镜像检查：

```powershell
pwsh -File ./infra/verify-compose.ps1
```

该验证使用全新项目、随机宿主端口和合成凭据；重启 MySQL/Redis，检查数据与恢复，只清理自己创建的容器/数据卷。此 helper 在 Windows 和 POSIX 均要求 PowerShell 7。

[GitHub Actions](.github/workflows/ci.yml) 覆盖 `main`、`feat/**` 和 `codex/**` 上的 push，以及 pull request 和手动运行。新提交的结果以对应 SHA 的运行记录为准。

## 网页演示与合成管理员操作

V1 是第一个事务闭环版本，不代表整个高并发、分布式及 AI 项目目标已完成。V2/V3 仍是后续独立交付。

使用自己的合成 bootstrap ADMIN 账户登录，进入**管理活动**（`/#admin`）。中英管理网页通过现有 API 创建场馆、分区、座位批次、活动、场次及精确 CNY 价格，再检查并确认原子发布。布局编辑器支持拖动、方向键、表单编辑和删除**未保存草稿**；数据库中已有座位只读。发布仍由后端冻结布局和价格。创建接口并非幂等：响应丢失或成功响应格式损坏时阻止写操作，须刷新、核对服务器数据并明确恢复。

**填入有效演示时间**为新合成场次准备开放销售窗口，不延长已有场次。过期示例须通过正常创建流程另建，不能直接改数据库或绕过截止规则。`/#api` 可筛选和展开 OpenAPI 操作、schema 与占位请求示例，不发送写请求。列表按每批 20 条加载服务器分页，搜索作用于已加载活动。管理页面提供三步演示路线。

安装 Node 24.19.0 和 pnpm 11.25.0（需要时执行 `npm install --global pnpm@11.25.0`）。在 `frontend/` 执行 `pnpm install --frozen-lockfile`、`pnpm test`、`pnpm build`、`pnpm dev`，打开 `http://127.0.0.1:5173`。Vite 开发代理将 `/api` 转发到 `http://127.0.0.1:8080`；复制 `frontend/.env.example` 为 `frontend/.env` 可配置后端地址或公开的 `VITE_API_BASE_URL`。前端环境变量公开，不能放密钥或凭证。部署前端需要同源 `/api` 反向代理，或 HTTPS API 与精确 CORS origin；Vite 代理只用于开发。Compose 的 CORS 通过 `ALLOWED_ORIGINS` 配置，宿主 Spring 进程直接使用 `TICKETFLOW_SECURITY_ALLOWED_ORIGINS`。

在根 `.env` 启用本地管理员 bootstrap，填写自己的合成邮箱/密码，按前述方式启动 Compose。执行 `pwsh -File ./infra/demo-synthetic.ps1`，通过凭证提示登录 ADMIN API。脚本创建场馆、分区、八个物理座位、活动、场次、CNY 价格档并原子发布，只返回资源 ID。重复运行创建另一套独立示例，不提升已有 USER 权限。不要对真实数据运行该示例。

要一次填充演出列表，在仓库根目录执行 `pwsh -File ./infra/seed-catalog.ps1`。使用本地合成 ADMIN 凭据，也可通过进程环境变量 `ADMIN_BOOTSTRAP_EMAIL` 和 `ADMIN_BOOTSTRAP_PASSWORD` 提供。脚本在本地演示 API 发布 10 个活动，每场有 3 排、每排 8 座。重复执行会跳过仍有售票计划的活动，售票全部结束后可为原活动新增场次。票价、场馆和相对演出日期见[演出清单](frontend/src/catalog-shows.json)。

在 UI 注册合成 USER，选择公开场次和 1–4 座，持座、下单、模拟失败后重试成功，再查看“我的票”。页头提供 中文 / English 切换，默认中文，已有语言选择时优先恢复。切换更新文案、页面语言、按场次时区显示的日期和精确 CNY 金额，不刷新页面、不清空预订状态。仅语言偏好通过 `localStorage` 的 `ticketflow.language` 保存；存储受限时仍可在当前页面切换。业务名称和描述保留原文。内置演示活动使用双语展示文案，API 值和已存快照保持原样。自定义分类保留原文，音乐、音乐节、舞蹈、话剧、亲子和喜剧标签提供译文。API 错误根据错误码显示安全译文和 request ID，不显示后端异常消息。翻译与 React 上下文集中在 `frontend/src/i18n.ts` 和 `i18n-react.tsx`，未增加依赖。

首页和内置演出使用随站点分发的 [Pexels 摄影作品](docs/photo-credits.md)。自定义活动优先显示管理员提供的 HTTPS 海报，缺图或加载失败时显示原创图形。活动卡片优先预览在售场次和对应最低票面价，其次是未开售和已结束的场次。售票已全部结束的活动排在列表末尾。预览最多并行查询三个活动，查询失败不阻断购票。可以在已加载的活动中按名称、场馆或类别搜索。

公开场次接口提供场馆 ID。演出清单中的活动按清单显示双语场馆名。其他活动根据场馆 ID 显示一致的模拟地点。已出票的电子票仍显示后端记录的场馆名。演出和售票时间按各场次设定的时区换算，在场次列表上方统一标注“场馆当地时间”。同日售票只显示一次日期，跨日时显示起止日期，需要时补全年份。

座位图提供舞台方向、可选/已选/已持有/已售图例、缩放与重置、横向滚动和方向键导航。所选与已持座位逐项显示价格，桌面使用右侧摘要，手机固定主要操作。订单与模拟支付展示原截止时间、倒计时和购票步骤。票卡不包含凭证；鉴权后的详情面板支持 Escape 关闭并恢复焦点。布局参考 [Eventbrite](https://www.eventbrite.com/)、[Seats.io](https://demo.seats.io/)、[Anchor Tickets](https://www.behance.net/gallery/150832507/Anchor-Tickets-UXUI-Design-Case-Study)、[TicketsCandy](https://www.behance.net/gallery/206499565/TicketsCandy-Event-ticketing-and-booking-UI-UX-Design) 和 [shadcn/ui](https://ui.shadcn.com/examples/dashboard)，没有复制参考素材或源码。

倒计时和座位颜色只是提示，期限与库存由服务端裁决。持座响应丢失时冻结原选择，使用同一幂等 key 重试。access token 与 key 只保存在当前 tab 内存，refresh 使用 HttpOnly Cookie 和 masked CSRF。关闭或刷新 tab 会丢失未确认请求的 key；已知订单可从“我的订单”恢复。共享同一 refresh Cookie 的独立 tab 同时刷新会竞争一次性轮换；重放会撤销 family，需要重新登录。

隔离浏览器演示的完整命令见[快速演示](#快速演示)。

Linux 可使用 `pnpm exec playwright install --with-deps chromium`。下载不可用且本机已安装 Edge 时，可设置 `$env:PLAYWRIGHT_CHANNEL='msedge'`。[Playwright 支持已安装浏览器 channel](https://playwright.dev/docs/browsers)。helper 仅启动自己的 app/MySQL/Redis/Vite，验证公开管理员脚本并执行 17 项常规浏览器检查。其中，双语快捷提问测试使用模拟响应，不产生付费请求。其余检查涵盖实景封面和场馆检索、管理员创建发布到消费者购票、管理员响应丢失或格式损坏、受控分页、双语场次卡与售票时间、合成活动文案、搜索/海报回退/座位工具/手机长文本、结算与凭证焦点、交叠组竞争、响应丢失重试/移动布局及取消后再次预订、双语预订/支付/票状态保持、语言恢复/加载/空态/错误/表单反馈、偏好存储受限、完整手机双语购票，以及编码认证路径 CSRF/预算。独立浏览器测试组之间仅重启自己的 app，保留默认认证预算。随后验证重启持久化并清理自己的资源。合成桌面/移动截图放在忽略的 `target/`。禁用凭证截图和 trace。需要 PowerShell 7、Docker、PATH 中的 Node/pnpm 和浏览器。没有 Safari/Firefox 或生产容量验证结论。

## 可选购票助手

仅在隔离的本地环境中使用合成数据。按[运行与测试](#运行与测试)启动 Java，启用管理员引导和模拟支付。准备 Python 3.13 和 uv。种子脚本交互读取合成管理员凭据，也可从当前进程的 `ADMIN_BOOTSTRAP_EMAIL` 和 `ADMIN_BOOTSTRAP_PASSWORD` 读取。在新环境里执行一次即可。每次都会新增两个音乐会，各有周六、周日晚场，设过道和 120 元、200 元两个分区。

```powershell
pwsh -File ./infra/seed-booking.ps1
Set-Location agent
uv sync --locked
uv run --locked python -m pytest -q
uv run --locked python -m uvicorn booking.app:app --host 127.0.0.1 --port 8000
```

线上模型调用需要在服务进程环境中设置 `OPENAI_API_KEY`，不要把密钥放入前端配置。安装依赖后，上述测试可离线执行。Java 默认地址为 `http://127.0.0.1:8080`。使用其他回环地址时，给种子脚本传入 `-BaseUrl`，并在两个服务中设置 `TICKETFLOW_BACKEND_URL`。另开终端启动 [Vite](#网页演示与合成管理员操作)。其 `TICKETFLOW_AGENT_URL` 默认为 `http://127.0.0.1:8000`。

以 USER 登录后，在活动页展开**购票助手**。两个快捷按钮都会直接发送问题，并保留输入框中的草稿。

- 点击**你能干什么**，本地服务会介绍助手的功能，不调用模型，也不产生费用。
- **随便来一张**会搜索在售场次并查询实际库存。在新对话中，找到合适的座位就会推荐一张票，显示场次和价格。模型不可用时，这个快捷操作仍可通过 Java 接口执行只读查询。推荐不会自动预留或下单。

有明确需求时，可以输入“星河周六晚上两张连座，总价 300 元以内”，再说“改到周日”或“预留第一个方案”。点击**预留此方案**可直接预留该组座位，全程不调用模型。若座位已被抢，请重新查询。预留后请核对场次、座位、总价和倒计时。点击**确认购买**，浏览器直接向 Java 下单并模拟支付。点击**放弃**会直接向 Java 取消预留。查询本人订单或电子票时最多显示 20 条。

要使用命令行客户端，在 `agent/` 下运行 `uv run --locked python -m booking.cli`，按提示输入短期 USER access token。命令行可以预留座位，购买需在浏览器中确认。输入空行退出。

### 边界与验证

- FastAPI 的 `POST /agent/chat` 接收当前用户的授权头、会话 UUID 和语言 `en` 或 `zh`。请求还需提供最多 500 个字符的消息，或同时提供 `action`（`hold`）和当前卡片的 `optionId`，两种形式互斥。浏览器通过 NDJSON 显示工具进度。Java 每轮验证身份。使用单 worker，会话按账号和 UUID 隔离，空闲 30 分钟或进程重启后失效。服务不持有刷新 Cookie。浏览器刷新会丢失会话 ID，已有预留仍由 Java 到期回收。
- [LangGraph ReAct 循环](agent/booking/flow.py)让模型每次选择一个允许的工具，根据返回数据决定下一步操作或直接回复。自然语言预留和取消由模型判断。服务端校验预留方案来自当前会话最近一组卡片且筛选条件一致，只允许释放本会话中的有效预留。模型没有下单或支付工具。每轮限时 60 秒，最多请求模型 8 次。
- 模型可能收到当前消息、筛选条件、日历、是否有预留、公开场次与座位摘要，以及内存中最近最多 6 轮对话的片段。活动描述按不可信数据处理。服务不会将鉴权头、个人订单和电子票查询结果或票务凭证发给模型。请勿在消息里填写个人信息或密钥。
- 搜索最多检查 500 个活动，读取前 20 个标题匹配活动的场次。模型可以从按开演时间排序的前 4 个匹配场次中选择。星期按上海时区理解，晚场从场馆当地 18 点算起。合适的场次最多返回 3 组座位。总价用整数分求和。连座要求同区、同排、同一过道分块且物理位置连续。自然语言预留遇到库存冲突时排除整组，在同场最多改选两次。预留结果未知时，在同一对话中重发原请求或输入“重试预留”。
- [模型与费率](agent/booking/config.py)一起配置。单次请求体最多 16,000 字节，输出最多 384 token。本地 SQLite 账本在每次模型请求前预扣 0.005 美元额度，每轮最多预扣 0.04 美元，单库封顶 5 美元。请求超时仍计入预扣。旧预扣记录保留原费率。费用按模型返回的 token 用量估算，缓存输入单独计价。更换模型前须复核费率。
- 在 `agent/` 运行 `uv run --locked python -m booking.trace`，可查看轮次 ID、模型请求数、缺失用量的请求数、预扣额度和估算费用。追加轮次 ID 可在本地回放脱敏后的工具参数和结果。请保护 `agent/runtime/`，删除数据库会重置预算计数。

### 可选付费验证

可查看[脱敏评测结果](agent/eval-results.md)。每次运行前请准备新的合成数据并检查剩余额度。在同一份仓库中运行时，两项验证共用本地账本。

- 运行**场景评测**时，显式设置 `TICKETFLOW_BACKEND_URL`，在 `agent/` 下执行 `uv run --locked python evaluate.py --live --confirm-simulated-purchase`。脚本创建两个用户，授权一次模拟购买。22 个场景共 30 轮，包含两种快捷提问和第二位用户抢先占座。按保守上限计算，最多请求模型 240 次，预扣 1.20 美元。每个场景开始前检查余额，若不足以覆盖该场景的最高预扣额，评测将停止。结果包括通过、失败和未运行的场景数，未经确认的订单、释放核验、工具次数、耗时、模型请求数、缺失用量的请求数、token、预扣额度和估算费用。
- 在 `agent/` 下运行 `uv run --locked python -m pytest tests/test_react.py -k natural_choice --live-selection`，可用真实模型和合成座位卡片测试六种预留表达，最多预扣 0.24 美元。默认测试使用模拟回复。
- **浏览器联调**是额外的 1 项 Playwright 测试，包含两轮在线对话、一次释放预留和一次模拟购买。最多请求模型 16 次，预扣 0.08 美元。将 `TICKETFLOW_DEMO_URL` 指向运行中的 Vite、`TICKETFLOW_AGENT_URL` 指向购票服务，在 `frontend/` 下运行 `pnpm exec playwright test assistant.spec.ts`。

## 身份 API

邮箱身份采用去除首尾空白、ASCII 小写策略，不按邮箱提供商改写点号或加号。密码长度 12–128 字符，使用 Spring Security 带版本格式的加盐 PBKDF2 编码器。API 响应中的所有 ID 都是字符串。

浏览器在认证流程前携带 credentials 请求 `GET /api/v1/auth/csrf`，保留其 HttpOnly `XSRF-TOKEN` cookie，并将响应中经过掩码处理的 `token` 放进 `X-XSRF-TOKEN` 请求头；注册、登录、刷新和退出都需要此保护。注册只接受 `email`、`password`、`displayName`，登录只接受 `email`、`password`；未知字段（含 `role`）会被拒绝。

登录与刷新返回有效期 10 分钟的 Bearer access token，并设置 7 天、HttpOnly、SameSite=Strict 的 refresh cookie，路径为 `/api/v1/auth`。除 `local` 外 cookie 均为 Secure。access token 保存在内存，通过 `Authorization: Bearer ...` 调用 `GET /api/v1/me` 等受保护接口。刷新 token 只可轮换一次；重放、过期和退出会撤销 family。退出撤销刷新能力；已签发 access token 保留其短暂有效期，账户禁用则会拒绝后续认证请求。

`JWT_KEY` 必填：在本地生成至少 32 字节的密码学随机值，Base64 编码后从源码之外注入。CORS 只显式允许 local 的 5173 端口 loopback 来源，其他 profile 默认不接受跨域。管理员引导仅可在 `local` 通过 `ADMIN_BOOTSTRAP_ENABLED`、`ADMIN_BOOTSTRAP_EMAIL`、`ADMIN_BOOTSTRAP_PASSWORD` 显式开启；不会将已有 USER 提权，也不会替换已有管理员密码。

## 场馆管理

使用 ADMIN Bearer token 调用 `POST/GET /api/v1/admin/venues`、`GET /venues/{id}`、`POST/GET /venues/{id}/sections`、`POST /sections/{id}/seats`、`GET /venues/{id}/layout`（后续路径均相对 `/api/v1/admin`）。创建场馆接受 `name`、`address`、`timezone`（IANA）；创建分区接受 `name`、`displayOrder`。创建座位接受 `{seats:[...]}`，每项包含 `rowLabel`、`seatNumber`、`positionInRow`、`blockKey`、`xCoordinate`、`yCoordinate`、`enabled`。一批座位只属于路径指定的分区，整批原子写入。

V1 上限：每场馆 100 分区、5,000 物理座位；每批写入 1–100 座位；坐标 0–10,000、最多 3 位小数；场馆列表每页 1–100 项。同分区同排的座号与位置均唯一。`blockKey` 表示由过道隔开的连续区块；物理座位没有销售/持有状态。布局按分区展示顺序/ID、座位排/位置/ID 排序，不论座位数量都只执行两次查询；支持空场馆与空分区。

## 目录与发布

ADMIN 通过 `POST /api/v1/admin/events` 创建活动（`name`、`description`、`category`、可选 HTTPS `posterUrl`），再通过 `POST /admin/events/{id}/sessions` 创建场次（`venueId`、`startTime`、`salesStartTime`、`salesEndTime`、IANA `timezone`）。时间必须带 UTC/offset，满足 `salesStartTime < salesEndTime <= startTime`；创建保持 DRAFT。管理员列表/详情可见草稿，公开 `GET /api/v1/events`、`/events/{id}`、`/events/{id}/sessions` 只显示已发布内容。活动/场馆列表采用从 0 开始的 `page` 与有界 `size`，每活动最多 100 个场次。

`POST /api/v1/admin/sessions/{id}/price-tiers` 接受 `name`、`amountMinor`、`currency: "CNY"`、本场馆内不重复的 `sectionIds`。每分区每场次只有一个价格映射。单价范围 0–2,305,843,009,213,693,951 分，为四座总价预留边界；金额响应使用十进制字符串，避免浏览器精度丢失。同路径 `GET` 查询定价。`/api/v1/admin` 下 `POST /sessions/{id}/publish` 完整校验启用座位与价格，原子生成库存并冻结布局/定价；重复请求返回已发布场次，销售截止后拒绝发布，允许在开售前发布。

`GET /api/v1/sessions/{id}/seats` 返回有序库存、几何、价格与版本，不返回持有人身份。同一物理座位在不同场次有独立库存。基础设施 profile 通过可替换 `Clock` 使用数据库 UTC 时间；保留微秒精度，场次响应提供当地 offset 展示。模块归属、快照与事务边界见[库存发布决策](docs/architecture/inventory-publication.md)。该流程不支持发布后布局编辑或已付费活动退款。

## 预约 API

已认证 Bearer 用户可携带 `{sessionId,seatIds}` 调用 `POST /api/v1/holds`；必须选择 1–4 个不重复的场次库存 ID，并提供由 8–128 个 ASCII 字母、数字或 `. _ : -` 组成的 `Idempotency-Key`。服务端按主键升序逐座位加锁，再检查当前销售窗口；整组持有并写价格快照，或整组回滚。客户端不能指定可信价格或用户身份。同 key 同座位集合返回原 hold/期限，包括已取消/到期结果；同 key 不同请求返回 409。失败事务不保存已完成结果。

`GET /api/v1/holds/{id}` 返回 owner 的 hold、不可变明细价格、原截止时间与服务器时间；`DELETE` 仅取消未结算 hold，重复安全，别人的资源统一 404。hold 默认 10 分钟（`HOLD_MINUTES`，1–30）；下单或客户端倒计时不会续期。已有有效 hold 可晚于新预约销售窗口到期。scheduler 每 15 秒（`HOLD_CLEANUP_DELAY_MS`，10,000–30,000）最多扫描 100 个候选，逐 hold/排序座位加锁复核，只释放仍为该 hold 持有的 HELD 行。测试关闭自动调度并显式调用 worker。清理前过期行可能仍显示 HELD，但不会具备迟到结算资格。

生命周期编排位于 `order.application`，通过 reservation 应用接口协作；每个既有 hold 的生命周期事务依次锁 hold、已有订单（如有）和按主键排序的座位行。写事务使用 READ COMMITTED、显式点锁和 3 秒 InnoDB 等待；只有 MySQL 死锁（1213）与锁等待超时（1205）会整事务重试，最多三次。耗尽争用返回 503，与库存冲突 409 区分。八客户端功能竞争及真实连接锁/死锁验证只证明受控不变量，不代表容量或吞吐结论。

## 订单 API

`POST /api/v1/orders` 仅接受已认证 owner 的 `{holdId}`。服务端检查 ACTIVE 状态、原 deadline 和每个已锁座位的当前归属，复制 hold 价格与座位展示快照，并用整数溢出检查加总。订单为 PENDING_PAYMENT 时 hold 仍为 ACTIVE。唯一 hold/订单关系与 hold 行锁协调并发下单；重复请求返回原订单，包括取消/到期后的状态，不续期。无需另一个请求 key：归属明确的 hold 是该操作的稳定身份。

`GET /api/v1/orders/{id}` 和 `GET /api/v1/me/orders?page=0&size=20` 只展示本人订单；分页大小为 1–100。ID 与最小货币单位金额均为十进制字符串。`DELETE /api/v1/holds/{id}` 在同一事务中取消未付款订单和 hold；原过期任务也统一标记二者到期并安全释放座位。即使清理尚未执行，写入口仍强制检查 deadline。

## 模拟支付 API

在 `local`/`demo`/`test` 中显式设置 `PAYMENT_SIMULATOR_ENABLED=true`，才开放 `POST /api/v1/payments/{orderId}/confirm` 和 `/fail`。示例本地 Compose 显式启用；应用默认关闭。生产 profile 不允许启用，包括与 local 混用时。这些接口要求已认证 owner 和 `Idempotency-Key`；不传 body 或传 `{}`，客户端金额等未知字段被拒绝。没有真实支付提供方、网络调用或资金流动。

每次失败尝试持久化，仍有效的 hold 和座位保持不变，可用新 key 重试到原 deadline。同 key 重放返回原尝试；同 key 改订单/结果返回 409。成功确认在同一事务中写入支付、PAID 订单、CONVERTED hold、SOLD 座位，以及每个订单项唯一的最小票权益。不同 key 并发不能重复结算；已付款后新 key 返回已有成功尝试。最终资格检查在生命周期行锁之后读取新服务端时间，`now >= deadline` 拒绝迟到支付。响应丢失可用原 key 或本人订单查询恢复结果。本人票查询和受保护凭证见下文。

## 票 API 与凭证

`GET /api/v1/me/tickets?page=0&size=20` 展示本人权益和不可变的活动/场次/场馆/座位/价格快照，不包含凭证。`GET /api/v1/tickets/{id}` 返回 owner 的票和不透明 `ticketCode`；`GET /api/v1/tickets/{id}/qr` 以相同 Bearer 鉴权返回 PNG 二维码。他人的票返回 404，停用凭证返回 409，API 响应使用 `Cache-Control: no-store`。二维码只承载凭证；尚未实现核销或防重放服务。

`TICKET_CREDENTIAL_KEY` 必填，是独立的 Base64 编码 32 字节密钥。应与数据库备份安全保管，重启时保持不变；JWT 轮换不影响票凭证。丢失或任意替换该密钥会使既有凭证无法读取，密钥轮换需要另行设计迁移。票码使用 32 随机字节，数据库只保存 SHA-256 哈希和 AES-GCM 密文，使用每次新的 IV 及票/owner 关联数据。票码不进入日志或列表响应。二维码使用 ZXing core 3.5.4，加密使用 Java 21 标准 Cipher。

M7 升级保留 M6 已付款权益的 ID 和订单项/座位唯一关系。既有展示字段在迁移时快照，凭证在首次获授权的详情请求中只初始化一次。新结算在原事务中创建票、展示快照和受保护凭证；失败整体回滚。并发重复出票返回既有权益，不新增另一份。

## API、架构和 V1 验证

[OpenAPI 3.1.1](docs/openapi.json) 描述 37 个真实 API 操作、schema、请求/响应示例、稳定错误、JWT/CSRF Cookie 和模拟器限制。它是静态契约，不增加运行时 Swagger 依赖。`OpenApiContractIT` 与真实 Spring MVC 方法/路径逐项比较并检查本地引用。可从仓库根目录独立校验：

```sh
pnpm --package=@redocly/cli@2.57.0 dlx redocly lint docs/openapi.json --extends=spec
```

[核心架构](docs/architecture/v1-core.md)、[发布协议](docs/architecture/inventory-publication.md)、[查询计划](docs/architecture/query-plans.md) 解释真实模块、ER、事务、锁和时间规则。错误区分 400/401/403/404/405/409/415/429/500/503，返回安全 code/message/request ID；429 含 `Retry-After`。业务响应未知时不要换新 key 盲重试。ECS JSON 请求日志只包含清洗的关联 ID、路由模板、method、状态和耗时，不输出原始 URI/query/header/body 或凭证。

单实例固定窗口默认每 socket IP 每分钟 30 次认证请求、每已认证账户每分钟 120 次写入、最多 10,000 个 key。`AUTH_REQUESTS_PER_MINUTE`、`WRITE_REQUESTS_PER_MINUTE`、`RATE_LIMIT_MAXIMUM_KEYS` 可用正数有界值配置。重启重置，不是分布式/公平准入，窗口边界允许突发，共享 NAT 认证流量可能受影响；默认预算是保护政策，不是容量测量。

| 验证 | 实际范围 |
|---|---|
| Maven `test` | domain/config、密码/token/凭证规则、确定性的并发请求预算 |
| Maven `-Pintegration verify` | 独立真实 MySQL/Redis；发布、hold/订单生命周期、归属、整数快照、幂等、付款/取消/到期竞争、旧任务与新 owner、真实死锁/整事务重试、故障回滚、M6→M7 票升级及查询计划 |
| `FullWorkflowIT` | ADMIN HTTP 建数据 → USER 注册登录 → 成组 hold → 订单 → 模拟失败/并发成功 → 本人票，断言数据库 owner/金额/状态/副作用；Redis 暂停故障下的交叠组/付款/取消及恢复 |
| 前端 `pnpm test` / `pnpm build` | 内存认证/CSRF、单次共享刷新、key 保留、精确金额/ID、429 等待提示；TypeScript 和生产 bundle |
| `verify-compose.ps1 -Demo` | 真实管理员脚本、Chromium/本机 Edge UI、移动宽度、未知响应重放、依赖重启持久化、健康和非 root 镜像 |

要复现[验证证据](#验证证据)，使用表中所对应的 `main` 历史提交。在干净副本上执行 Maven 集成验证、安装并测试和构建锁定的前端、安装 Playwright 浏览器、校验 OpenAPI，再执行 `pwsh -File ./infra/verify-compose.ps1 -Demo`。缺少 Docker、浏览器或运行时会导致相应检查失败。

V1 限制：仅模拟资金；没有退款、转让、核销或凭证密钥轮换流程；没有公平排队、候补、实时库存推送、MQ 或分布式限流。演示 UI 按每批 20 条加载服务器分页；没有全库搜索。凭证密钥须跨重启/备份保留。Firefox/Safari、生产部署、对抗韧性和容量/压测没有验证结论；功能性竞争测试不是吞吐基准。

## 参考与归属

规格末尾列出主要技术依据，不把通用模式说成新发明。实际复用第三方代码要遵循许可并保留归属。性能结论只来自可复现实测。

二维码编码使用 Apache License 2.0 下的 [ZXing](https://github.com/zxing/zxing)；凭证存储遵循 [Java 21 Cipher 契约](https://docs.oracle.com/en/java/javase/21/docs/api/java.base/javax/crypto/Cipher.html)。没有复制第三方完整仓库。
