# spec · 记忆表补 updated_at（schema v4，W2）

> 需求源：`PROJECT.md §12.25` R3；`docs/agent/split/20261218-parity-fixes.md` W2。
> 本 spec 是唯一实现依据；与既有实现冲突处以本 spec 为准。

## 0. 范围与不变量

- 只改：`app/src/com/orangefish/lilcount/Schema.kt`、`Migration.kt`、`agent/MemoryStore.kt`、`ui/pages/MemoryPage.kt`、必要测试（见 §5）。`DataStore.kt` 预期不改（现有升版路径自动生效）。
- 不改其它源码：`SettingsPage.kt`、`AgentScreen.kt`、`MainActivity.java`、`CardRegistry.kt`、`T.kt`、`res/values*/tokens.xml`、`app/assets/*`、Manifest / Gradle / 版本号 / 包名。
- 不加依赖；不新增 `memory` 以外的列/表/索引；不改 `memory` 既有列语义与 SQL 白名单；不改 recall / decay / 详情文案与视觉。
- 迁移只加列 + 旧行回填，不删行、不动其它表；旧库升级幂等。

## 1. Schema v4：DDL 与迁移

1. `Schema.USER_VERSION = 4`。
2. 新库 DDL：`Schema.DDL_V2` 中 `memory` 的 `CREATE TABLE` 在 `archived_at INTEGER` 之后追加：
   `updated_at INTEGER NOT NULL DEFAULT 0`（最终列序：`id, text, state, source_run, source_turn, created_at, last_hit, hit_count, archived_at, updated_at`）。
   - 新库（v0/v1）走 `migrateInTx` → `migrateTo(db,1)` → `migrateV2InTx` 建表时即带该列。
   - v2 旧库的 `memory` 已存在（无该列），`CREATE TABLE IF NOT EXISTS` 不生效，由 v4 迁移补列。
3. `Migration.migrateV4InTx(db)`（调用方已 BEGIN，不碰 `user_version`）：
   - 用 `PRAGMA table_info(memory)` 检查 `updated_at` 列是否存在；不存在才执行
     `ALTER TABLE memory ADD COLUMN updated_at INTEGER NOT NULL DEFAULT 0`（幂等：重跑不重复 ALTER）。
   - 回填：`UPDATE memory SET updated_at = created_at WHERE updated_at = 0`。
     旧行 `updated_at = created_at`；已有非 0 时间戳的行不被改写；`updated_at = 0` 的导入行重跑时同样回填到 `created_at`。
4. `Migration.migrateTo(db, from)`：在 `if (from < 3) migrateV3InTx(db)` 之后追加 `if (from < 4) migrateV4InTx(db)`。
5. `DataStore.kt` 不改：`Migration.migrateTo(db, uv)` + `PRAGMA user_version = Schema.USER_VERSION` 自动把旧库升到 4；`needsReconcile` 分支同样生效。
6. 不变量：v3 原地升级后 `user_version = 4`、`memory` 行数与 `text/state/source_run/source_turn/created_at/last_hit/hit_count/archived_at` 逐字段不变，仅多 `updated_at`；在同一事务里再跑一次 `migrateV4InTx` 不抛错、列与值不变。

## 2. 写入刷新 `updated_at`

统一口径：`updated_at` = 该行最后一次写入时的 `System.currentTimeMillis()`（毫秒）。各写入点都必须刷新，缺一不可：

| 写入点 | 位置 | 规则 |
|---|---|---|
| 卡片落库 insert | `MemoryStore.insert(..., now)` | `INSERT OR REPLACE ... (id, text, state, source_run, source_turn, created_at, last_hit, hit_count, archived_at, updated_at) VALUES (?,?,?,?,?,?,NULL,0,NULL,?)`，`updated_at = now`（与 `created_at` 同值） |
| 回收命中 | `MemoryStore.recall(id)` | 同一 `now`：`UPDATE memory SET hit_count = hit_count + 1, last_hit = ?, updated_at = ? WHERE id=?`；返回 JSON 字段不变 |
| 衰减状态变更 | `MemoryStore.decay(now)` | 两条归档 `UPDATE` 同时写 `updated_at = ?` = 入参 `now`；`state='archived'` 的 `archived_at` 与 `updated_at` 同值。物理 `DELETE` 不涉及 |
| 编辑正文 | `MemoryPage.saveDetail` | `UPDATE memory SET text=?, updated_at=? WHERE id=?`，`now = System.currentTimeMillis()` |
| 状态切换（启用/丢弃/归档/取出） | `MemoryPage.setStateAsync` | `UPDATE memory SET state=?, archived_at=?, updated_at=? WHERE id=?`；归档时 `archived_at` 与 `updated_at` 同用 `now`，非归档 `archived_at = NULL` |
| 物理删除 | `MemoryPage.confirmDelete` | 不变（`DELETE FROM memory WHERE id=?`） |

`CardRegistry` 经 `MemoryStore.insert` 自动生效，不改 `CardRegistry.kt`。

## 3. 冲突检测（MemoryPage）

1. `MemoryOps.conflicts` 只比较时间戳：
   `fun conflicts(currentUpdatedAt: Long, snapshotUpdatedAt: Long): Boolean = currentUpdatedAt != snapshotUpdatedAt`
   理由：所有写路径（insert / 编辑 / 状态切换 / recall / decay）都刷新 `updated_at`，时间戳变化 = 打开详情后该行被写过；只比正文/状态会漏掉同文本重写、只改 `last_hit`/`hit_count`/`archived_at` 等情况。recall 命中也会刷新 `updated_at`，此时偏保守提示冲突、不覆盖（符合「不覆盖他人写入」）。
2. 页面内可测接缝（放 `MemoryOps`，`MemoryPage` 调用它们；`DataStore?` 参数用 `withDb`）：
   - `fun saveText(store: DataStore?, id: String, text: String, now: Long): Boolean`（`UPDATE memory SET text=?, updated_at=? WHERE id=?`；异常吞掉返回 false，与现有 `update()` 一致）
   - `fun setState(store: DataStore?, id: String, state: String, now: Long): Boolean`（`UPDATE memory SET state=?, archived_at=?, updated_at=? WHERE id=?`；归档时 `archived_at = now`，否则 `null`；异常返回 false）
   - `MemoryPage` 的 `saveDetail` / `setStateAsync` 改用上述函数；`update()` 保留给 `confirmDelete`。
3. 列表查询 `load()` 增加 `updated_at`：`SELECT id, text, source_run, source_turn, created_at, hit_count, state, updated_at FROM memory WHERE ...`；点开详情时把它作为快照存入 `detailUpdatedAt`。
4. 保存前 `readRow(id)` 读 `SELECT text, state, updated_at FROM memory WHERE id=?`（返回 text/state/updatedAt）。`MemoryOps.conflicts(cur.updatedAt, detailUpdatedAt)` 为真 → 调用现有 `showConflict(cur.text, next)`（文案与两版展示不变）；为假 → `MemoryOps.saveText(..., now)` 写入并刷新 `updated_at`，成功后更新 `detailText` / `detailUpdatedAt` 并关闭详情。
5. `updated_at = 0` 的旧行/导入行：打开详情快照 = 0；没被改过时当前仍为 0 → 不冲突，保存后写入当前时间；期间被任何路径改过（当前 ≠ 0）→ 提示冲突。
6. 状态切换不经冲突检测（保持现状），写入即刷新 `updated_at`，随后关闭详情或重载列表（现有逻辑不变）。

## 4. 测试（新增 `S4MemoryV4Test.kt` + 旧断言最小同步）

新增 `app/src/test/java/com/orangefish/lilcount/S4MemoryV4Test.kt`（Robolectric，`@Config(sdk=[34])`，`@SQLiteMode(NATIVE)`；可 extends `S2TestBase`，需要 services 时用 `agent.createForTest(appCtx, ds, { null })`）：

- T1 新库 DDL：`openStore(EMPTY)` 后 `PRAGMA table_info(memory)` 含 `updated_at`（`notnull = 1`、`dflt_value = "0"`），`user_version = 4`，`Schema.USER_VERSION == 4`。
- T2 v3→v4 原地迁移：手工建 `user_version = 3` 的库——在 `migrateInTx + migrateV2InTx + migrateV3InTx` 后 `DROP TABLE memory` 并按旧 DDL（无 `updated_at` 的 9 列）重建，插入 2 行不同 `created_at` 的 memory（含 `last_hit/hit_count/archived_at` 非默认值），写 `PRAGMA user_version=3`；再 `openStore(EMPTY)`：`user_version = 4`、`updated_at` 列存在、两行 `updated_at == created_at`、其余 9 列与升级前逐字段相等、行数 = 2。
- T3 迁移幂等：v4 库上事务内再跑 `Migration.migrateV4InTx(db)`（并 `Migration.migrateTo(db, 3)`）：不抛错，列集合、行数、各 `updated_at` 值不变。
- T4 insert 刷新：`MemoryStore(ds).insert("m1", "正文", "active", "run-1", 2, 1700000000000L)` 后 `created_at == updated_at == 1700000000000L`；`svc` 走 `memoryPropose` + `confirmResolve(accept)` 落库的行 `updated_at == created_at > 0`。
- T5 recall 刷新：插入固定旧值行（`updated_at = 1000`），`svc.memoryRecall(id)` 后 `hit_count == 1`、`last_hit == updated_at` 且 `> 1000`。
- T6 编辑/状态切换刷新：`MemoryOps.saveText(ds, id, "新正文", 5000L)` → `text == "新正文"`、`updated_at == 5000L`；`MemoryOps.setState(ds, id, "archived", 6000L)` → `state == "archived"`、`archived_at == 6000L`、`updated_at == 6000L`；再 `MemoryOps.setState(ds, id, "active", 7000L)` → `archived_at IS NULL`、`updated_at == 7000L`。
- T7 冲突判定：`MemoryOps.conflicts(0L, 0L) == false`、`conflicts(5000L, 0L) == true`、`conflicts(5000L, 5000L) == false`；流程断言：插入 `updated_at = 0` 的导入行，快照 0 → 不冲突，`saveText(..., now)` 后 `updated_at == now`，旧快照 0 再判 `conflicts(now, 0) == true`。
- T8 decay 刷新：插入 pending 旧行（`created_at = now - 31 天`，`updated_at = 111`）与未到期行；`svc.memoryDecay(now)` 后旧行 `state == "archived"`、`archived_at == now`、`updated_at == now`，未到期行 `updated_at` 保持 111。

旧断言最小同步（协调者 2026-12-18 已授权，只改数字/签名，其余不动）：

- `S2MigrationV2Test.kt`：4 处 `3` → `4`（`user_version` 断言与 `Schema.USER_VERSION`）。
- `S2ReconcileTest.kt`：3 处 `userVersion` 断言 3 → 4。
- `S3ReaderTest.kt`：3 处 `userVersion` 断言 3 → 4。
- `S3PagesTest.kt`：`memoryConflictDetectsConcurrentEditWithoutSchemaChange` 改用 `MemoryOps.conflicts(Long, Long)` 断言（同名保留或改为 updated_at 语义，不改其它用例）。
- `S2MemoryTest.kt`：不强制改；既有断言保持全绿。
- 222 例既有测试必须全绿（含上述同步）。

## 5. 影响面与改动上限

- 源码：`Schema.kt`、`Migration.kt`、`agent/MemoryStore.kt`、`ui/pages/MemoryPage.kt`（`DataStore.kt` 预期不改）。
- 测试：新增 `S4MemoryV4Test.kt`；最小同步 `S2MigrationV2Test.kt`、`S2ReconcileTest.kt`、`S3ReaderTest.kt`、`S3PagesTest.kt`。
- 上限：`git diff --numstat` 总新增 ≤ 250 行 / 总删除 ≤ 120 行（含测试，不含 `design/`，不含 `.orca-outbox/`），超了先 escalation。
- 自测命令（worker 交回前真实跑并贴原始输出）：
  - `.\gradlew.bat testDebugUnitTest --no-daemon`（全绿）
  - `node --check app/assets/app.js`（exit 0）
  - `git diff --numstat`、`git status --short`（只允许上述文件）

## 6. 验收（逐条可判定）

1. `Schema.USER_VERSION == 4`；新库 `memory` 表列含 `updated_at INTEGER NOT NULL DEFAULT 0`，列序在 `archived_at` 之后。
2. 手工 v3 库打开后 `user_version == 4`、`updated_at` 列存在、旧行 `updated_at == created_at`、旧字段与行数不变；再跑 `migrateV4InTx` 不报错、结果不变。
3. `insert` 后 `updated_at == created_at == now`；`recall`、`decay` 归档、编辑正文、状态切换后 `updated_at` 刷新为写入时刻（decay 用入参 `now`）；`CardRegistry` 落库路径自动生效。
4. 详情打开后行被任何路径改过（`updated_at` 变化）→ 保存走既有冲突提示（两版展示不变、不覆盖）；未改过 → 保存成功且 `updated_at` 刷新；`updated_at = 0` 的旧/导入行首次保存不误报，保存后为当前时间。
5. `.\gradlew.bat testDebugUnitTest --no-daemon` 全绿；`node --check app/assets/app.js` exit 0；`git diff --numstat` 在上限内；T1/T2/T7 在旧代码（v3 无 `updated_at`、旧 `conflicts` 签名）上应失败。

## 7. 已知边界（不做，写进报告）

- `SettingsPage.kt` 记忆导出 JSON 不含 `updated_at`；导入 `INSERT OR REPLACE` 未列该列 → 新行 `updated_at = 0`。按任务单不改 `SettingsPage.kt`：这类行首次打开/保存不误报冲突，保存后写入当前时间（§3.5）。
- 时间戳为毫秒 `System.currentTimeMillis()`；同一毫秒内连续两次写不触发冲突（与 `last_hit` 同粒度）。
- 不改 `SqlTool` 白名单、`idx_memory_state` 索引、`memory` 其它列。
