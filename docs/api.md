# TicketFlow API 参考

[← 返回 README](../README.md)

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

`GET /api/v1/sessions/{id}/seats` 返回有序库存、几何、价格与版本，不返回持有人身份。同一物理座位在不同场次有独立库存。基础设施 profile 通过可替换 `Clock` 使用数据库 UTC 时间；保留微秒精度，场次响应提供当地 offset 展示。模块归属、快照与事务边界见[库存发布决策](architecture/inventory-publication.md)。该流程不支持发布后布局编辑或已付费活动退款。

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
