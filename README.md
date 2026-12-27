<h1 align="center">🎫 TicketFlow</h1>

<p align="center"><strong>公平、可靠的活动选座票务平台</strong><br>多人抢同一座位只成功一个 · 成组锁座全有或全无 · 重放请求不会重复扣款</p>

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

<p align="center"><a href="README.en.md">English</a> · <a href="PROJECT_SPEC.md">完整项目规格</a> · <a href="ROADMAP.md">开发路线</a> · <a href="docs/api.md">API 参考</a></p>

<p align="center"><img src="docs/images/home.jpg" alt="首页：活动浏览" width="860"></p>

<table>
  <tr>
    <td width="50%"><img src="docs/images/seat-map.jpg" alt="选座：舞台方向与座位图"><p align="center"><sub>选座：舞台方向与座位图</sub></p></td>
    <td width="50%"><img src="docs/images/checkout.jpg" alt="下单：10 分钟倒计时与模拟支付"><p align="center"><sub>下单：10 分钟倒计时与模拟支付</sub></p></td>
  </tr>
</table>

<details>
<summary>管理后台：场馆布局编辑</summary>
<p align="center"><img src="docs/images/admin.jpg" alt="管理后台：场馆布局编辑" width="760"></p>
</details>

<p align="center"><sub>界面截图来自隔离演示脚本自动运行的 Playwright 测试，数据均为合成数据。</sub></p>

## 目录

- [V1 概览](#v1-概览)
- [手动启动（在浏览器中自己操作）](#手动启动在浏览器中自己操作)
- [核心亮点](#核心亮点)
- [系统架构](#系统架构)
- [产品方向](#产品方向)
- [技术方向](#技术方向)
- [核心设计保证](#核心设计保证)
- [运行与测试](#运行与测试)
- [网页演示与合成管理员操作](#网页演示与合成管理员操作)
- [可选购票助手](#可选购票助手)
- [API 参考](#api-参考)
- [API、架构和 V1 验证](#api架构和-v1-验证)
- [参考与归属](#参考与归属)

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

Linux/macOS 用 `bash ./mvnw` 替换 `.\mvnw.cmd`。该脚本是自动化测试，跑完即清理，不会留下可以手动操作的环境。想在浏览器里自己选座、下单，请按[手动启动](#手动启动在浏览器中自己操作)从零启动一套常驻环境。

### 验证证据

`main` [验证提交 `b3663f8`](https://github.com/Shenggyyy/ticketflow/commit/b3663f8738ff8cbe222ab8d94d1f9fcdbddefcb0) · [已通过的 GitHub Actions 运行与日志](https://github.com/Shenggyyy/ticketflow/actions/runs/50044806410)

| 检查 | 复现命令 | 该提交通过的项目 |
|---|---|---|
| Java | `.\mvnw.cmd -B -ntp -Pintegration verify` | 26 项单元测试、73 项集成测试 |
| 前端 | 在 `frontend/` 执行 `pnpm test` 和 `pnpm build` | 37 项测试及生产构建 |
| 浏览器 | 上述隔离演示 | 17 项：购票 8 项，管理、目录与助手快捷提问 9 项 |
| Python 购票助手 | 在 `agent/` 执行 `uv run --locked python -m pytest -q` | 130 项离线测试（本地运行，上述 CI 记录不含此项） |

[HundredUserRaceIT](src/test/java/com/ticketflow/reservation/HundredUserRaceIT.java) 让 100 个不同的预认证用户在同一起跑屏障后争抢一个可售座位，请求经过 MockMvc、Spring Security 和真实 MySQL。在受控时间、无取消和到期的条件下，**1 次锁座成功，99 次返回 409 `SEAT_UNAVAILABLE`**，限流、超时和系统错误均为 0。数据库仅产生一条 hold 和一条持座明细，售出和出票均为 0。该实验只验证并发正确性，未测量 QPS、TCP 吞吐、延迟分位数或生产容量。

[FullWorkflowIT](src/test/java/com/ticketflow/order/FullWorkflowIT.java) 重放双座锁座与下单请求，模拟一次支付失败，再用不同 key 并发确认 4 次，断言仅成功结算一次、本人获得两张票。请求冲突见 [HoldFlowIT](src/test/java/com/ticketflow/reservation/HoldFlowIT.java)，过期旧任务见 [HoldLifecycleIT](src/test/java/com/ticketflow/reservation/HoldLifecycleIT.java)，支付与取消或到期的竞争见 [SettlementIT](src/test/java/com/ticketflow/payment/SettlementIT.java)。

## 手动启动（在浏览器中自己操作）

[快速演示](#快速演示) 跑完就清理。下面的步骤从零启动一套**常驻**的本地环境：MySQL、Redis 和后端运行在 Docker Compose 中，前端使用 Vite 开发服务器，数据保存在命名数据卷里，可以随时打开浏览器操作。全程只使用合成数据和模拟支付。

除特别说明外，命令都在仓库根目录的 PowerShell 7（`pwsh`）中执行。建议开三个终端：终端 A 运行后端和造数据脚本，终端 B 运行前端，终端 C 运行可选的购票助手。Linux/macOS 用 `bash ./mvnw` 替换 `.\mvnw.cmd`，其余命令在 `pwsh` 中相同。

### ① 环境依赖

| 工具 | 版本 | 用途 | 检查命令 |
|---|---|---|---|
| JDK | 21 | 通过 Maven Wrapper 打包后端 jar，无需全局安装 Maven | `java -version` |
| Docker Desktop / Docker Engine | Compose v2 或更新，Linux 容器 | 运行 MySQL 8.4、Redis 8 和后端容器 | `docker compose version` |
| PowerShell | 7 | `.env` 配置命令和造数据脚本 | `pwsh --version` |
| Node.js | 24.19.0（`package.json` 要求 `>=24.19.0 <25`） | 前端开发服务器 | `node --version` |
| pnpm | 11.25.0（`npm install --global pnpm@11.25.0`） | 按锁文件安装前端依赖 | `pnpm --version` |
| Python | 3.13（`pyproject.toml` 要求 `>=3.12,<3.15`），仅购票助手 | 购票 Agent 服务 | `python --version` |
| uv | 近期版本，仅购票助手 | 按 `uv.lock` 安装 Python 依赖 | `uv --version` |

首次运行需要联网，用于下载 Maven 依赖、容器镜像（`mysql:8.4.11`、`redis:8.10.2`、`eclipse-temurin:21.0.10_7-jre-jammy`）、npm 包和 PyPI 包。开始前先启动 Docker Desktop，确认 `docker info` 能连上 daemon。本机端口 3306、6379、8080、5173 和 8000 需要空闲。数据库和 Redis 端口被占用时，可在 `.env` 修改 `DB_PORT`、`REDIS_PORT`。修改后端端口 `PORT` 还要同步前端和脚本的地址，第一次启动不建议改。

### ② 配置 `.env`

`.env` 已被 Git 忽略，不要提交。下面的命令复制模板，生成五个独立的随机值（`JWT_KEY` 和 `TICKET_CREDENTIAL_KEY` 两个密钥，以及数据库、Redis 密码），**把 `ADMIN_BOOTSTRAP_ENABLED` 改成 `true`**，并写入你输入的合成管理员邮箱和密码：

```powershell
Copy-Item .env.example .env
$adminEmail = Read-Host '合成管理员邮箱（例如 admin@example.test）'
$adminPassword = Read-Host -MaskInput '合成管理员密码（12–128 个字符，不含 $、#、引号和空格）'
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

也可以用编辑器手动修改，需要改的项如下：

| 变量 | 填写内容 |
|---|---|
| `JWT_KEY` | 用 `[Convert]::ToBase64String([Security.Cryptography.RandomNumberGenerator]::GetBytes(32))` 生成的值，至少 32 字节 |
| `TICKET_CREDENTIAL_KEY` | 再运行一次上面的命令生成**另一个**值，不要和 `JWT_KEY` 相同 |
| `DB_PASSWORD`、`MYSQL_ROOT_PASSWORD`、`REDIS_PASSWORD` | 自己设定的本地密码，缺少时 Compose 拒绝启动 |
| `ADMIN_BOOTSTRAP_ENABLED` | **改成 `true`**。模板默认为 `false`，不改就不会创建管理员，无法发布场次，造数据脚本也会登录失败 |
| `ADMIN_BOOTSTRAP_EMAIL` | 合成邮箱，例如 `admin@example.test` |
| `ADMIN_BOOTSTRAP_PASSWORD` | 合成密码，12–128 个字符 |

管理员只在后端**首次**启动、该邮箱不存在时创建。数据卷保留期间修改 `.env` 中的管理员邮箱或密码不会改动已有账户；需要时用第 ⑦ 步的 `down -v` 清空数据后再启动。

### ③ 启动后端

在终端 A 执行：

```powershell
.\mvnw.cmd -B -ntp -DskipTests package
docker compose --env-file .env -f infra/compose.yml up --build -d --wait
docker compose --env-file .env -f infra/compose.yml ps
Invoke-RestMethod http://127.0.0.1:8080/actuator/health
```

第一条生成 `target/ticketflow.jar`；第二条构建后端镜像，启动 `mysql`、`redis`、`app` 三个容器，`--wait` 会等到三个容器的健康检查都通过才返回。首次运行要下载镜像，可能需要几分钟。就绪的标志是：`ps` 中三个服务都显示 `healthy`，健康接口返回 `status` 为 `UP`。启动失败时用 `docker compose --env-file .env -f infra/compose.yml logs app` 查看日志，常见原因是 `.env` 漏填或端口被占用。

> 不要用 `.\mvnw.cmd spring-boot:run` 代替这一步。它默认使用 `bootstrap` 模式，只有健康检查接口，不连接数据库，不含票务功能。修改后端代码后，重新执行 `package` 和带 `--build` 的 `up` 即可。

### ④ 造数据

三个脚本都通过管理员 API 写入合成数据，不直接改数据库：

| 脚本 | 创建的内容 | 售票窗口 | 重复执行 | 适用场景 |
|---|---|---|---|---|
| `infra/seed-catalog.ps1` | [演出清单](frontend/src/catalog-shows.json)中的 10 个演出，每场 3 排 × 8 座，首页配图齐全 | 从现在到开演前 15 分钟，开演在 3–20 天后 | 跳过仍在售票的活动，不会重复 | **一般演示首选** |
| `infra/seed-booking.ps1` | 两个音乐会“星河 / Starlight”“海风 / Sea Breeze”，各有最近周六、周日 19:30 两场；A 区 8 座 120 元（过道分左右），B 区 4 座 200 元 | 从现在到开演前 15 分钟 | 每次都新增一套 | 购票助手的示例问题针对这批数据 |
| `infra/demo-synthetic.ps1` | 1 个活动 “Synthetic Demo Night”，一排 8 座，128 元 | **只有 1 小时** | 每次都新增一套 | 最小冒烟检查，隔离演示脚本也用它 |

推荐顺序：一般演示只运行一次 `seed-catalog.ps1`；要使用购票助手，再运行一次 `seed-booking.ps1`。`demo-synthetic.ps1` 可以不运行。

`seed-catalog.ps1` 和 `seed-booking.ps1` 会先读取当前进程的 `ADMIN_BOOTSTRAP_EMAIL`、`ADMIN_BOOTSTRAP_PASSWORD`，没有就弹出凭据提示。可以先从 `.env` 载入这两个值，避免重复输入：

```powershell
Get-Content .env | Where-Object { $_ -match '^ADMIN_BOOTSTRAP_(EMAIL|PASSWORD)=' } | ForEach-Object {
    $name, $value = $_ -split '=', 2
    Set-Item "env:$name" $value
}
pwsh -File ./infra/seed-catalog.ps1
pwsh -File ./infra/seed-booking.ps1   # 仅在使用购票助手时需要
```

每个脚本都会输出新建或已有的活动和场次 ID。`demo-synthetic.ps1` 只通过凭据提示登录，或者传入 `-Credential`。

### ⑤ 启动前端

在终端 B 执行，保持窗口打开：

```powershell
Set-Location frontend
pnpm install --frozen-lockfile
pnpm dev
```

在浏览器打开 `http://127.0.0.1:5173`。Vite 开发服务器把 `/api` 转发到 `http://127.0.0.1:8080`，把 `/agent` 转发到 `http://127.0.0.1:8000`，默认值无需配置。

| 账户 | 获取方式 | 可以做什么 |
|---|---|---|
| 管理员 | 用 `.env` 中的合成邮箱和密码，在页头**登录** | 页头出现**管理活动**（`/#admin`）和 **API 文档**（`/#api`）。可以创建场馆、分区和座位，创建活动、场次和 CNY 票价，检查后原子发布 |
| 普通用户 | 在**登录**页点击**还没有账户？注册**，使用任意合成邮箱，密码 12–128 个字符 | 浏览活动和场次，在座位图中选 1–4 个座位，**持有所选座位**，**创建订单**，**模拟失败**后再**模拟成功**，在**我的订单**和**我的票**中查看订单和电子票二维码 |

完整的一次选座和模拟购买：用普通用户登录，打开一个在售活动，选择场次和两个相邻座位，点击**持有所选座位**，再点击**创建订单**。在订单页点击**模拟成功**（也可以先点**模拟失败**再重试），然后点击**查看我的票**。持座 10 分钟后自动释放，倒计时结束前需要完成支付。支付只是模拟，不会扣款。

### ⑥（可选）启动购票 Agent

先完成第 ④ 步的 `seed-booking.ps1`。在终端 C 执行：

```powershell
Set-Location agent
uv sync --locked
$env:OPENAI_API_KEY = '<你的 OpenAI API key>'   # 可选；不设置时不会调用模型
uv run --locked python -m uvicorn booking.app:app --host 127.0.0.1 --port 8000
```

用 `Invoke-RestMethod http://127.0.0.1:8000/agent/health` 确认服务返回 `UP`。回到浏览器，用普通用户登录，在活动页展开**购票助手**。

- 不设置 `OPENAI_API_KEY` 时：**你能干什么**由本地服务直接介绍功能；**随便来一张**改用 Java 接口做只读查询并推荐一张票；**预留此方案**、**确认购买**和**放弃**都直接调用 Java 接口。这些操作都不调用模型。
- 自由输入的对话（例如“星河周六晚上两张连座，总价 300 元以内”）需要模型，会按 token 计费。密钥只放在终端 C 的进程环境变量中，不要写进前端配置或提交到仓库。

更多说明见[可选购票助手](#可选购票助手)和 [docs/booking-agent.md](docs/booking-agent.md)。

### ⑦ 停止和清理

1. 在终端 B、C 中按 `Ctrl+C` 停止 Vite 和购票 Agent。
2. 在终端 A 停止并删除容器和网络：

   ```powershell
   docker compose --env-file .env -f infra/compose.yml down
   ```

   `down` **保留**命名数据卷 `infra_mysql_data` 和 `infra_redis_data`（Compose 项目名默认取 `compose.yml` 所在目录名 `infra`）。下次执行第 ③ 步的 `up` 时，账户、活动、订单和电子票都还在，可直接从第 ⑤ 步继续，不必再造数据。`seed-booking.ps1` 每次运行都会新增一套，不需要重复执行。

3. 需要从零开始时，加上 `-v` 删除这两个数据卷，**所有数据会被永久删除，无法恢复**：

   ```powershell
   docker compose --env-file .env -f infra/compose.yml down -v
   ```

   删除后再次 `up` 会按 `.env` 重新创建管理员，需要重新造数据。后端镜像 `infra-app` 会保留，不再需要时可用 `docker image rm infra-app` 删除。

## 核心亮点

| | 能力 | 实现方式 |
|---|---|---|
| 🎯 | **不超卖** | MySQL 是库存唯一裁决者；按主键升序逐座位行锁，100 人抢 1 座实测 1 成功 / 99 冲突 |
| 🧩 | **成组锁座全有或全无** | 1–4 座在同一事务内持有并写入价格快照，任一座位不可用则整组回滚 |
| 🔁 | **幂等与安全重试** | 持座、支付均要求 `Idempotency-Key`；同 key 重放返回原结果，不同 key 并发只结算一次 |
| ⏱️ | **到期自动释放** | hold 默认 10 分钟，调度器有界扫描并在行锁下复核，迟到支付一律拒绝 |
| 🔐 | **安全认证** | PBKDF2 密码、10 分钟 JWT、一次性轮换的 HttpOnly refresh Cookie、CSRF、限流 |
| 🎫 | **受保护电子票** | 票码仅存 SHA-256 哈希与 AES-GCM 密文，二维码按本人鉴权下发 |
| 🌏 | **中英双语前端** | React 19 选座图、倒计时、移动端适配，语言切换不丢预订状态 |
| 🤖 | **可选 AI 购票助手** | LangGraph ReAct 工具调用，只能查询与预留，下单必须用户在浏览器确认 |

## 系统架构

```mermaid
flowchart LR
    U(["👤 用户 / 管理员"]) --> FE["React 19 前端<br/>中英双语 · 选座图"]
    FE -- "REST /api/v1<br/>JWT + CSRF" --> APP
    AG["可选购票助手<br/>FastAPI + LangGraph"] -- "REST（用户授权）" --> APP
    FE -. "NDJSON 对话" .-> AG
    subgraph APP["Spring Boot 4 模块化单体"]
        direction TB
        ID["identity<br/>账户 · JWT · 刷新会话"]
        CA["catalog<br/>场馆 · 活动 · 定价 · 发布"]
        RE["reservation<br/>原子持座 · 到期释放"]
        OR["order<br/>价格快照订单"]
        PA["payment<br/>模拟支付 · 结算"]
        TI["ticket<br/>电子票 · 二维码"]
    end
    APP --> DB[("MySQL 8.4<br/>权威库存 · Flyway")]
    APP --> RD[("Redis 8<br/>V1 仅连接与健康检查")]
```

### 购票流程

```mermaid
sequenceDiagram
    autonumber
    actor 用户
    participant API as TicketFlow API
    participant DB as MySQL
    用户->>API: POST /holds（1–4 座 + Idempotency-Key）
    API->>DB: 按主键顺序锁座位行，整组 AVAILABLE → HELD
    API-->>用户: hold + 10 分钟截止时间
    用户->>API: POST /orders（holdId）
    API->>DB: 复制服务端价格快照，订单 PENDING_PAYMENT
    用户->>API: POST /payments/{orderId}/confirm
    API->>DB: 同一事务：支付成功 · 订单 PAID · 座位 SOLD · 出票
    API-->>用户: 本人电子票与二维码
    Note over API,DB: 超时未支付：调度器释放座位，订单与 hold 标记过期
```

模块边界、ER 图、事务与锁顺序详见 [核心架构](docs/architecture/v1-core.md)、[库存发布](docs/architecture/inventory-publication.md) 和 [查询计划](docs/architecture/query-plans.md)。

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
.\mvnw.cmd spring-boot:run   # 默认 bootstrap 模式：仅健康检查，不含票务功能
```

Linux/macOS：

```sh
bash ./mvnw -B -ntp test
bash ./mvnw -B -ntp -Pintegration verify
bash ./mvnw spring-boot:run   # 默认 bootstrap 模式：仅健康检查，不含票务功能
```

`test` 执行 `*Test`，无需 Docker；`-Pintegration verify` 还通过 Failsafe 执行 `*IT`，使用全新 MySQL/Redis 容器覆盖迁移重放、UTC、回滚、连接与依赖故障。缺少 Docker 会使集成验证失败，不会静默跳过。Testcontainers 清理自己的测试容器。XML 结果位于 `target/surefire-reports/` 和 `target/failsafe-reports/`。

未指定 active profile 时，默认 `bootstrap` 在 `http://127.0.0.1:8080` 启动，不连接 MySQL/Redis。检查 `GET /actuator/health`。这是启动切片，**不含票务功能**：没有登录、活动、选座和下单接口。要运行完整项目，请按[手动启动](#手动启动在浏览器中自己操作)使用 Docker Compose。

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

[GitHub Actions](.github/workflows/ci.yml) 覆盖 `main`、`feat/**` 和 `codex/**` 上的 push，以及 pull request 和手动运行。`verify` 任务运行 Java、前端和浏览器检查，`agent` 任务运行购票助手的离线 Python 测试，不调用付费模型。新提交的结果以对应 SHA 的运行记录为准。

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

会话隔离、模型可见数据、搜索与连座规则、费用上限和可选付费评测见 **[docs/booking-agent.md](docs/booking-agent.md)**。

## API 参考

身份、场馆、目录与发布、预约、订单、模拟支付、票与凭证各接口的请求字段、上限和语义见 **[docs/api.md](docs/api.md)**；机器可读契约见 [OpenAPI 3.1.1](docs/openapi.json)。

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
