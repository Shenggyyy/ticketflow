# Atomic inventory publication / 原子库存发布

Hold creation claims its replay key, then locks selected inventory through ascending primary-key point queries and writes the entire hold/snapshot/result in one transaction. It never locks a previous hold after taking a seat lock. Hold cancellation and expiry are coordinated in `order.application` through `ReservationLifecycle`, taking the hold first and then ordered seats; the existing-order position in that protocol is reserved for checkout. Conditional release checks both HELD status and current hold ownership. Only recognized MySQL 1213/1205 errors retry a fresh complete transaction.

创建 hold 先领取重试 key，再按主键升序逐行锁定库存，同事务写入整组 hold/快照/结果；不会在拿到座位锁后反向锁旧 hold。取消与到期通过 `order.application`、`ReservationLifecycle` 编排，先锁 hold，再锁排序座位；协议中既有订单的位置由 checkout 加入。释放同时检查 HELD 状态和当前 hold 归属，仅识别出的 MySQL 1213/1205 故障会重试一个全新完整事务。

`catalog` owns venue geometry, event/session definitions, pricing and publication. `reservation` owns sellable inventory. `SessionPublisher` supplies a validated immutable definition through `InventoryPublication`; repositories stay in their owning modules. The dependency is `catalog -> reservation`, with no reverse bean or repository dependency.

`catalog` 拥有场馆几何、活动/场次定义、价格与发布，`reservation` 拥有可售库存。`SessionPublisher` 通过 `InventoryPublication` 传递经过校验的不可变定义；repository 保留在所属模块。依赖为 `catalog -> reservation`，没有反向 Bean 或 repository 依赖。

Publication locks venue, session and event in that order. It verifies the sales window, enabled geometry and complete section pricing, writes `inventory_sales` and `session_seats`, freezes venue layout and marks the session/event published in one shared MySQL transaction. Inventory writes require the caller's transaction. Repeat publication returns the existing result. This order is for catalog configuration; hold/order/payment lifecycle operations use their separate documented hold-first lock order.

发布依次锁场馆、场次、活动，验证销售窗口、启用布局与完整分区价格；在同一 MySQL 事务中写入 `inventory_sales`、`session_seats`，冻结场馆布局并标记场次/活动公开。库存写入强制加入调用方事务，重复发布返回已有结果。这是目录配置的锁顺序；hold/order/payment 生命周期使用其独立的 hold 优先锁顺序。

The inventory keeps immutable sales-window, price and geometry snapshots. Reservations can validate eligibility without calling back into catalog, and public inventory never contains holder identity. A venue's geometry freezes after its first publication; draft sessions may still be priced against that frozen layout. Paid cancellation/refunds and mutable published layouts require a later contract.

MyBatis local cache scope is `STATEMENT`. A current locking read must not be followed by reuse of an older nonlocking result cached before waiting for the lock. Configuration writes use READ COMMITTED with explicit root/row locks; inventory transitions retain explicit ordered primary-key locking.

库存保存不可变销售窗口、价格与几何快照；预约可自行验证资格，无需反向调用目录，公开库存也不包含持有人身份。场馆在首次发布后冻结布局；其他草稿场次仍可针对该布局定价。有偿取消/退款与发布后布局修改需要后续契约。

MyBatis 本地缓存范围为 `STATEMENT`，避免锁定读已看到最新状态后，后续又复用等待锁之前的非锁定查询旧结果。配置写入采用 READ COMMITTED 与显式根/行锁；库存转换继续使用明确排序的主键点锁。

`Clock` is replaceable in tests. Infrastructure profiles use `DatabaseClock` and `UTC_TIMESTAMP(6)`; SQL timestamps map explicitly through UTC `LocalDateTime` to Java `Instant`. A deadline check reads fresh database time after required locks, and `now >= deadline` means expired. Bootstrap uses a UTC system clock without infrastructure.

测试可替换 `Clock`。基础设施 profile 使用 `DatabaseClock` 与 `UTC_TIMESTAMP(6)`；SQL 时间通过 UTC `LocalDateTime` 显式映射为 Java `Instant`。截止校验在所需行锁之后读取新数据库时间，`now >= deadline` 表示到期；bootstrap 使用无需基础设施的 UTC 系统时钟。
