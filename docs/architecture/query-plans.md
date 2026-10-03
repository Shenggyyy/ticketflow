# V1 query plans / V1 查询计划

`QueryPlanIT` runs the actual MyBatis mapper SQL with MySQL 8.4.11. It creates a real paid order and tickets, then seeds 1,000 minimal synthetic hold/order rows for plan selectivity. These extra rows are query-plan fixtures, not a history of bookings. `target/query-plans.json` contains the current EXPLAIN JSON; run `./mvnw -Pintegration -Dit.test=QueryPlanIT verify` to reproduce. Estimates depend on data/statistics and are not measured latency or throughput.

`QueryPlanIT` 使用 MySQL 8.4.11 执行真实 MyBatis mapper SQL。先正常结算生成订单和票，再填充 1,000 条用于选择性比较的最小合成 hold/订单行；这些额外行不是业务购票历史。实际 EXPLAIN JSON 保存在 `target/query-plans.json`，可通过上述命令复现。估算受数据和统计信息影响，不代表实测延迟或吞吐。

| Query / 查询 | Evidence and trade-off / 证据与成本 |
|---|---|
| Expiry candidates / 到期候选 | `(status,expires_at,id)` uses `ix_hold_expiry`, serves deadline order and LIMIT 100. Ignoring this index produces a scan/sort baseline. Status changes maintain this secondary index. / 索引按期限读取最多 100 条；忽略索引形成扫描/排序对照，状态转换需要维护索引。 |
| Owned orders / 本人订单 | `(user_id,created_at,id)` uses `ix_order_owner_created`; reverse ordering avoids a filesort. Ignoring it produces the scan/sort baseline. Each order insert adds one index entry. / owner 前缀和逆序读取避免排序，每次订单插入增加索引写入。 |
| Selected seat lock / 选定座位锁 | `WHERE id=? FOR UPDATE` selects `PRIMARY`; application sorts IDs before point locks. The session/status index serves views, not selected-seat locking. / 使用主键点锁，应用先排序 ID；场次/状态索引用于视图，不替代选定座位锁。 |
| Owned ticket projection / 本人票投影 | `(owner_user_id,issued_at,id)` supports owner ordering; snapshot joins use ticket identity. The fixture has only two tickets, so the optimizer may choose a small scan. The test records the real plan without forcing an index. Each issued ticket maintains owner and entitlement uniqueness indexes plus its snapshot. / owner 索引支持排序，快照按票 ID 关联；两票的小表可选择扫描，记录真实计划而不强制索引；出票还维护权益唯一索引和快照。 |

The executed fixture estimated 10 scanned rows for indexed expiry versus 1,001 without the index, and 11 for indexed owned orders versus 1,001 without the index; both ignored-index baselines used filesort. The seat point read estimated one PRIMARY row. The two-ticket projection used the owner index plus a tiny snapshot scan/filesort; this is recorded rather than described as an index-only join.

本次执行中，到期索引路径估算扫描 10 行，对照为 1,001 行；本人订单为 11 行，对照为 1,001 行，两个忽略索引的对照均排序。座位点读估算一条主键行。两票投影使用 owner 索引，同时对极小快照表扫描/排序；如实记录，不称为仅索引关联。

Existing indexes meet these bounded access paths; no additional index migration is justified by this evidence. No locking SQL or transaction semantics were changed. Large OFFSET pages remain bounded at page index 10,000/100 rows and can cost more; keyset pagination would need a later API contract. The compare-without-index plans are read-only hints in EXPLAIN, not production index removal.

现有索引满足这些有界路径，因此没有据此增加索引迁移，也没有改变锁定 SQL 或事务语义。OFFSET 分页虽限制为最多 10,000 页、每页 100 条，深页仍可能更贵；keyset 分页需要后续接口契约。忽略索引只用于只读 EXPLAIN 对照，并未删除生产索引。

Reference / 依据：[MySQL EXPLAIN output](https://dev.mysql.com/doc/refman/8.4/en/explain-output.html).
