# S1 · 数据层：`localStorage` → SQLite

> 阶段：S1 设计（Codex）· 任务 `agent-001/w2` · 2026-12-15
> 唯一需求源：`PROJECT.md §12.7 / §12.10 / §12.4 / §12.11`。数据层实现不依赖 S0 的目录名，但运行在 S0 的 Gradle 骨架内。
> 本文把 Android 16（API 36）实测结论与 API 24 未验证项分开；后者见 `Q13`，不得写成已验证。

## 0. 硬约束与第一版边界

1. **旧键一个都不删、不自动改写**：迁移只读 `localStorage`；旧键永久保留（S1/S2/S3 都不清理，只有系统清应用数据/卸载才会消失）。
2. **S1 不换 UI**：账本 / 统计 / 查询 / 我的 / 书架仍走 WebView；不新增页面、token、主题或可见布局。
3. **金额以整数分为唯一存储单位**：`amount_cents INTEGER`；只在导入/导出边界换算成元。
4. **SQLite 是查询与写模型，`lilcount.v1` 是回滚镜像**：UI 首屏仍先读 `localStorage`；迁移与 SQLite 写完成后再异步对齐 UI。
5. **第一版必须做**：`ledger / portfolio / pref / meta`、4 个只读视图、全键迁移清单、回滚、导出/导入兼容、只读 SQL 执行器、FTS4 tokenizer 探测。
6. **第一版不做**：不建 `quote`（`Q14`）、不建 memory/proposal/book 表（S2）、不做加密/多用户/云同步、不用 FTS5、不引入自带 SQLite。

## 1. 入口、页面与原生桥

- 无新页面。入口是 `MainActivity.boot()` 启动数据层，以及 `app/assets/app.js` 的启动读取、`save()`、导入、清空、回滚手势。
- 建议类：`DataStore.kt`（连接/事务/回滚）、`Schema.kt`（DDL/版本）、`Migration.kt`、`SqlTool.kt`、`FtsTokenizer.kt`。类名可由 pi 调整，桥语义不变。
- `MainActivity.Bridge` 新增以下 `@JavascriptInterface` 方法；`nativeCall()` 只传 0 或 1 个字符串实参，全部返回字符串：

| 方法 | 方向 | 语义 |
|---|---|---|
| `dataBootstrap(raw)` | JS → 原生 | `raw` 是当前 `lilcount.v1` 原文（空串表示无）；复制后入队并立即返回 `"queued"` |
| `dataApply(opJson)` | JS → 原生 | 一笔写操作；迁移中入队并返回 `"queued"`，就绪后同步提交并返回 `"ok"`/`"error"` |
| `dataRollback()` | JS → 原生 | 切回 `localStorage` 模式、关库、删 db/-wal/-shm；不碰任何 localStorage 键 |
| `dataEnable(raw)` | JS → 原生 | 重新启用 SQLite，从 `raw` 重建并迁移 |
| `dataMode()` | JS → 原生 | 返回 `"sqlite"` 或 `"local"` |
| `sqlQuery(sql)` | JS → 原生 | 执行只读 SQL，返回 §8.1 的 JSON 或 `ERROR E_SQL/E_DENY` 文本 |
| `__dataReady(json)` | 原生 → JS | `{"state":"ready","snapshot":{...}}`；`snapshot` 与导出同形，用于把 UI 对齐到 SQLite |

启动顺序固定：JS 先按 0.40 读完 `S` 并渲染 → 调 `dataBootstrap(raw)`（立即返回）→ 原生单线程 worker 迁移/打开库 → `postJs("__dataReady", ...)`。JS 若在 `__dataReady` 前已有本地新写入（`dataDirty=true`），不得用快照覆盖内存 `S`；写入本身已入队。

## 2. 结构：表、字段与时区

数据库：`getFilesDir()/lilcount.db`；`PRAGMA user_version=1`；`journal_mode=WAL`；`foreign_keys=ON`。

```sql
CREATE TABLE ledger (
  id           TEXT PRIMARY KEY NOT NULL,
  ts           INTEGER NOT NULL,                 -- epoch ms，原样保留
  day          TEXT    NOT NULL,                 -- 本地时区 YYYY-MM-DD，补零
  month        TEXT    NOT NULL,                 -- 本地时区 YYYY-MM，补零
  amount_cents INTEGER NOT NULL CHECK (amount_cents >= 0),
  kind         TEXT    NOT NULL CHECK (kind IN ('expense','income','save')),
  cat          TEXT    NOT NULL,
  note         TEXT    NOT NULL DEFAULT ''
);
CREATE INDEX idx_ledger_day   ON ledger(day);
CREATE INDEX idx_ledger_month ON ledger(month, kind);

CREATE TABLE portfolio (
  code       TEXT PRIMARY KEY NOT NULL,
  name       TEXT NOT NULL DEFAULT '',
  raw        TEXT NOT NULL,                      -- 原始对象 JSON，逐字段无损保留
  updated_at INTEGER NOT NULL DEFAULT 0
);

CREATE TABLE pref (
  key   TEXT PRIMARY KEY NOT NULL,
  value TEXT NOT NULL                            -- JSON 标量/对象的文本
);

-- 内部状态，不导出、不进入 SQL 白名单
CREATE TABLE meta (
  key   TEXT PRIMARY KEY NOT NULL,
  value TEXT NOT NULL
);
```

- **`portfolio` 的真实数据形状**：0.40 的 `S.portfolio` 只在 `app.js:78` 声明、`:95` 按 `x.code` 过滤载入，全代码没有写入点；`pnl`、`gsz` 在 `app.js` 出现 0 次，`shares` 的 61 次全在分享卡/画布上下文。**`PROJECT.md §5/§6` 的持仓字段（金额/盈亏/成本/份额、`lilcount.quotes` 缓存等）已过时**。因此不按过时文档造列：`portfolio` 只承诺 `code`、`name`、`raw`、`updated_at`；S1 不假设有持仓写入方。S3 重建持仓页时再以新迁移加结构化列。
- **`pref`**：迁移 `S.prefs`（默认 `sound=true,haptic=true`，`scheme` 可缺省）；其他已有键原样保留。值为 `JSON.stringify` 后的文本，导出时 `JSON.parse` 还原。
- **`meta`**：`migrate_skipped`（坏行数）、`fts_tokenizer`（`icu`/`bigram`）。属于内部表；写入失败需要的跨启动标记放 `SharedPreferences("lilcount.data")`，不依赖还能写的数据库。
- **时间口径**：`ts` 是唯一时间事实；`day`/`month` 在写入/迁移那一刻按设备本地时区从 `ts` 计算并冻结。跨时区不改历史行（这是相对 0.40 动态 `dayKey()` 的稳定化）。`day` 一律补零，和 0.40 `ymd()` 一致；**不复制 0.40 不补零的 `dayKey()`**。编辑账单改变日期时，按新日期重建 `ts` 并重算 `day/month`。
- **金额**：迁移/导入 `amount_cents = Math.round(Number(amount) * 100)`；只接受有限、非负且分值为 JS 安全整数的金额。导出 `amount_cents / 100.0`。

**只读视图**（S1 白名单同表可查；视图只读，不建带 `now`/时区的视图）：

```sql
CREATE VIEW v_ledger AS
  SELECT id, ts, day, month, kind, cat, note, amount_cents,
         amount_cents / 100.0 AS amount_yuan FROM ledger;
CREATE VIEW v_month AS
  SELECT month,
         SUM(CASE WHEN kind='expense' THEN amount_cents ELSE 0 END) / 100.0 AS expense_yuan,
         SUM(CASE WHEN kind='income'  THEN amount_cents ELSE 0 END) / 100.0 AS income_yuan,
         SUM(CASE WHEN kind='save'    THEN amount_cents ELSE 0 END) / 100.0 AS save_yuan,
         COUNT(*) AS n
  FROM ledger GROUP BY month;
CREATE VIEW v_cat AS
  SELECT month, kind, cat, SUM(amount_cents) / 100.0 AS amount_yuan, COUNT(*) AS n
  FROM ledger GROUP BY month, kind, cat;
CREATE VIEW v_portfolio AS
  SELECT code, name, raw, updated_at FROM portfolio;
```

## 3. 迁移、写路径与回滚

### 3.1 全量 `localStorage` 键清单

0.40 实际只有以下键；迁移按白名单逐键处理，不枚举 `lilcount.*` 通配符。

| 键（含旧名） | 0.40 内容/位置 | S1 去向 | 迁不了的处理 |
|---|---|---|---|
| `lilcount.v1` | `{ledger,portfolio,prefs}`，`app.js:77-101` | `ledger` / `portfolio` / `pref` | 解析失败则本次不推进 `user_version`；键原样保留 |
| `strangeluv.v1` | 同形旧备份 | 仅当 `lilcount.v1` 不存在时作为输入（先经 `migrateKey`） | 不删除；键始终保留 |
| `lilcount.reader` | `{v,type,pos}`，`app.js:2703-2726` | **不迁**，仍留 localStorage | S3 再议；不影响账本查询 |
| `lilcount.fundLog` | `[{code,name,at}]`，`app.js:3363-3368` | **不迁**，仍留 localStorage | 查询记录不进入 SQL 视图 |
| `lilcount.fundRecent` | `[code]` 旧标签，`app.js:3379` | **不迁**，仍留 localStorage | 无写入代码，保持原样 |
| `lilcount.updateIgnored` | `{code,name,at}`，`app.js:3510-3854` | **不迁**，仍留 localStorage | 更新状态不属于账本 |
| `lilcount.quotes` | 仅 `app.js:1465` 注释，无读写 | **不迁，不建 `quote` 表** | 见 `Q14` |
| `strangeluv.fundLog` / `strangeluv.fundRecent` | 旧名 | 不迁；`migrateKey` 继续复制到新名 | 旧键永久保留 |

**保留期限**：以上全部 localStorage 键在 S1–S3 永久保留，无自动清理。只有用户明确「清空所有数据」按 0.40 原语义清空账单/`updateIgnored`，或系统清应用数据/卸载时才消失；迁移/回滚本身不删键。

### 3.2 迁移算法（一次性、幂等、可回退）

1. 输入是 `dataBootstrap(raw)` 收到的 `lilcount.v1` 原文；空串表示空数据。`user_version=0` 才迁移；打开库时先设 `journal_mode=WAL` / `busy_timeout`，再开事务。
2. 在一个 `BEGIN IMMEDIATE` 事务内：建表/视图 → 插入 `ledger`、`portfolio`、`pref` → `PRAGMA user_version=1` → `COMMIT`。`user_version` 与数据同事务，不先提交版本。
3. `ledger` 规范化：缺 `kind` 或未知 `kind` 按 0.40 的实际渲染行为归为 `expense`；缺 `cat` 用 `other`；缺 `note` 用空串；缺 `id` 用 `legacy-<index>-<ts>`（重跑稳定）；重复 `id` 后者胜。非对象、`ts` 非有限正整数、金额非法/为负的行跳过，计数写 `meta.migrate_skipped`，其余继续。
4. `portfolio`：只收 `x && typeof x === "object" && x.code`；`raw = JSON.stringify(x)`；`name` 非字符串则空；`updated_at` 取有限的 `x.updatedAt`，否则 0。
5. `pref`：先写入默认 `sound=true,haptic=true`，再用 `S.prefs` 合并覆盖；`JSON.stringify` 存值。
6. **幂等**：重跑（人为把 `user_version` 改回 0）用 `INSERT OR REPLACE`；`meta.migrate_skipped` 覆盖写，不累加，条数不翻倍。
7. **失败**：任意异常回滚事务，`user_version` 保持 0，不删库、不删键；UI 继续用 localStorage，下次启动重试。若库已 `SQLITE_CORRUPT`，关闭并删除 `lilcount.db`/`-wal`/`-shm` 后从旧键重建一次；再失败则停在 localStorage 路径。
8. **性能**：单事务 + 预编译；1 万条目标 < 1 秒，5 万条目标 < 3 秒；超时不算正确性失败，但验收要记实测值。

### 3.3 首屏不阻塞与写路径

- 首屏只读 localStorage，不等待数据库；`dataBootstrap` 只入队，原生在工作线程解析/迁移。
- 迁移中 `dataApply` 入内存队列并立即返回；worker 提交前在同一把锁内取空队列、在同一事务中按顺序应用，写入 `user_version=1` 并 `COMMIT`，提交成功后才置 `ready=true`。这样“已入队但未落库”的窗口被事务覆盖；若进程在提交前被杀，`user_version` 仍为 0，下次从 localStorage 重迁。
- 就绪后 `dataApply` 执行单笔事务（单条 upsert/delete 或整包 import），返回 `"ok"`；单条延迟目标 < 50 ms。失败返回 `"error"`，把 `SharedPreferences("lilcount.data").needsReconcile=true`，UI 继续 localStorage，下次启动先从当前快照全量对齐再开放 SQL（不依赖故障库还能写）。
- 写操作（`app.js` 的 `save()` 改为 `save(op)`）：先 `dataApply(opJson)`，无论成功/入队/失败都再写 `lilcount.v1` 镜像；镜像失败不影响内存与 SQLite，下一次写入再试。操作点为：记账/编辑 `ledger.upsert`、删除 `ledger.delete`、导入 `import.apply`（ledger/prefs/portfolio 单事务）、清空 `ledger.clear`、偏好 `prefs.set`。`lilcount.reader/fundLog/fundRecent/updateIgnored` 仍直接写 localStorage。
- 迁移完成后的 `__dataReady(snapshot)` 把 SQLite 作为规范状态回填 `S` 并重绘；仅当 `dataDirty=false` 时覆盖。S1 不改变各页渲染函数。

### 3.4 回滚路径

| 层级 | 触发/做法 | 结果 |
|---|---|---|
| 单次迁移失败 | 自动：事务回滚、`user_version` 不推进 | 继续用 localStorage；下次重试；不弹用户错误 |
| 用户主动回滚 | 在「我的」页隐藏手势：长按版本提示 `#versionHint` 1.2 秒 → 原生确认框 → `dataRollback()` | 先置 `SharedPreferences("lilcount.data").mode=local`，中止/等待 worker 后关闭并删除 db/-wal/-shm；保留全部 localStorage 键；旧 worker 不得再建库/回调；SQL 返回 `E_DENY` |
| 回滚后恢复 | 同一手势再次长按 → 确认 → `dataEnable(当前 raw)` | mode 回 `sqlite`，从当前 localStorage 重建迁移；数据不丢 |
| 数据级回退 | S1 每次写都把同一份 `lilcount.v1` 镜像写回；回退到仍读该键的 0.40 数据目录 | 0.40 可读；只可能丢最后一次镜像失败后的改动 |

隐藏手势不改变默认视觉；正常用户看不到新增控件。若 `Q15` 否决该手势，则用户侧没有回滚入口，只剩工程侧删除数据库文件。

### 3.5 导出 / 导入（兼容 0.40 及 `strangeluv.*` 时代）

- 导出仍是一段 JSON：`{ledger:[…],portfolio:[…],prefs:{…}}`。`ledger` 按 `ts ASC, id ASC` 从 SQLite 组装（`amount` 为元）；`portfolio` 把 `raw` 解析回原对象；`prefs` 解码为对象（排除内部键）。0.40 可直接导入这段 JSON。
- 导入沿用 0.40 门禁：解析结果必须是对象且 `Array.isArray(obj.ledger)`；否则原提示「这串数据看不懂」，不改任何数据。旧备份里的 `foods/picks/lastPick/hits` 直接忽略，缺 `portfolio` 合法。
- 导入在单事务内：整表替换 `ledger`；`prefs` 只合并备份里出现的键（缺省保留现值）；`portfolio` 存在且为数组时整表替换，缺省保留现值。0.40 导入仍会忽略 `portfolio`，但 S1 自身可无损往返。
- 兼容 `strangeluv` 时代：JSON 形状相同，没有 `kind` 的记录按 `expense`，缺 `id` 生成稳定 `legacy-<index>-<ts>`，未知 kind 归 `expense`。导入要求每条都必须能规范化；任意一条非法则整包拒绝，不做部分导入。
- 导入/导出不新增文件选择器；仍用「我的」页现有文本弹层。
- 「清空所有数据」保持 0.40 语义：`ledger.clear` 只清 SQLite 账单并镜像空 `ledger`，prefs/portfolio 不动；现有 `localStorage.removeItem("lilcount.updateIgnored")` 保留（这是用户明确操作，不是迁移清理）。

## 4. 文案

- 默认无新增可见文案。仅回滚隐藏手势使用两个原生确认框：「改用旧存储？本地数据库会被删除，账目仍保留。」与「重新启用本地数据库？会从当前账目重建。」成功 toast 为「已切回旧存储」/「已启用本地数据库」。
- 其余错误不 toast：坏行跳过、迁移重试、导入非法都沿用 0.40 的静默/原有提示。

## 5. 视觉

- N/A。S1 不新增视图、颜色、圆角、间距、动效或 token；不改 `Native.setScheme` / 主题。

## 6. 空态 / 异常 / 边缘

- **空数据**：无 `lilcount.v1` 或空串 → 建空库、`user_version=1`，账本显示 0.40 空态。
- **JSON 损坏**：迁移不推进版本，键不覆盖；UI 沿用 0.40 的解析失败空态。**磁盘满**：迁移失败回退 localStorage。**库损坏**：删库后从旧键重建一次，见 §3.2。
- **金额 0**：允许入库；负数/NaN/Infinity 在迁移时跳过、导入时整包拒绝。**重复 id**：迁移后者胜；导入同样按后者胜。**未来日期**：允许，日期限制只在 UI。
- **时区**：`day/month` 冻结在写入时的本地日期；`ts` 不因时区改变。4 个视图只读存储列，不在查询时重算时区。
- **SQL 字符串里的分号/关键字**：只读执行器必须用能识别引号和注释的扫描器，不得把字符串内容当语句分隔符或关键字。

## 7. 验收标准与失败判定

S0 落地后执行下列命令；任何一条非零退出、崩溃或断言失败都判 S1 未通过：

```powershell
node --check app/assets/app.js
.\build.ps1 -Version <ver>
.\gradlew.bat testDebugUnitTest
```

WebView 侧另用临时 jsdom 脚本（放 `out/`，不入库）加载 `index.html` + `app.js`，跑导入/导出/键保留断言；真机再冷启动一次。数据层 JUnit/Robolectric 必须覆盖：

1. 迁移后 `COUNT(*)`、`SUM(amount_cents)` 与输入 JSON 逐条相等（含 `expense/income/save`、缺 kind、金额 0、重复 id、坏行跳过计数）。
2. 迁移前后实际存在的 `lilcount.*` 键（含 `v1/reader/fundLog/fundRecent/updateIgnored/quotes`）与 3 个 `strangeluv.*` 键内容不变（仅 `user_version=0` 的首次迁移，不含后续 `save` 镜像）。
3. 将 `user_version` 改回 0 重跑迁移：条数、金额、`migrate_skipped` 不翻倍/不累加。
4. 导出 JSON 喂给 0.40 导入逻辑成功；0.40 式备份（缺 `portfolio`、含 `foods`、缺 `kind`）导入成功且 ledger/prefs 正确；非法 ledger 整包拒绝。
5. `v_ledger` 每行与源记录 id/ts/day/month/kind/cat/note/分金额一致；`v_month` 抽 3 个月与 0.40 账本页逐分相等；`v_cat` 与分类汇总一致。
6. 只读 SQL：`SELECT`、`v_month` 可通过；`INSERT/UPDATE/DELETE/DROP/ATTACH/PRAGMA`、`WITH`、表别名、`FROM (…) AS t`、`SELECT * FROM sqlite_master`、`SELECT * FROM sqlite_master AS ledger`、`FROM pragma_table_info(...)`、`load_extension(...)`、`fts3_tokenizer(...)` 全部 `E_DENY`；拒绝后再执行合法查询仍成功。
7. 行数上限：插 300 行后查询返回 200 行且 `truncated=true`；201 行探测不泄漏第 201 行；单格 > 8 KB 被截断。
8. 超时：用 `SELECT count(*) FROM ledger, ledger, ledger` 对足够大的账本制造慢查询，5 秒定时器触发后返回 `E_SQL`（保留原始消息）且 6 秒内结束；紧接着的合法查询可用。
9. 原始报错：故意写错列名，返回 `ERROR E_SQL: <SQLiteException.message>` 原样文本并附白名单 hint，不得吞掉。
10. FTS 探测：临时 `temp.__fts_probe` 成功时 `meta.fts_tokenizer=icu`；注入不存在的 tokenizer 时仅因 `unknown tokenizer` 自动切换 `bigram` 并落库；bigram 下 `基金持仓成本` 查 `持仓` 命中、单字 `苹` 为 0（已知限制）。**必须在 API 24 真机/等价镜像执行同一探测 SQL 并记原始结果；未执行判未验证，不算通过（见 `Q13`）。**
11. 回滚：`dataRollback()` 后 db/-wal/-shm 不存在、mode=`local`、localStorage 未变、`dataBootstrap` 不再建库、`sqlQuery` 返回 `E_DENY`；`dataEnable(raw)` 后库重建且条数一致。隐藏长按手势在 jsdom/真机调到同一桥方法。
12. 首屏：慢迁移 fixture（人为延时）下账本首屏先出现，迁移中记一笔且进程在提交前被杀 → 重启后该笔仍在（localStorage 里）；提交后 `__dataReady` 快照与写入一致。
13. `node --check`、`.\build.ps1 -Version <ver>`、`.\gradlew.bat testDebugUnitTest` 全成功；APK 包名/显示名/Manifest 版本号未被 S1 改动（版本号需用户另行批准）。

## 8. 影响面与接缝

**新增**：`DataStore.kt`、`Schema.kt`、`Migration.kt`、`SqlTool.kt`、`FtsTokenizer.kt`（名称可等价）；`app/src/test/...` 下数据层单测。
**修改**：`MainActivity` 启动初始化与 `Native` 桥；`app/assets/app.js` 的启动 `dataBootstrap`、`save()` 写操作、导出/导入、清空、回滚手势。
**不改**：`BookParser` / `BookStore` / `BookServer` / `UpdateManager` / `WidgetProvider` / `CrashActivity` 的既有逻辑；S1 不创建 S2 表。

### 8.1 只读 SQL 执行器（`SqlTool`）

**连接**：每次执行新建 `SQLiteDatabase.openDatabase(dbPath, null, OPEN_READONLY | NO_LOCALIZED_COLLATORS)`，立即 `PRAGMA query_only=1`、`PRAGMA busy_timeout=1000`，`finally` 关闭。WAL 下已验证只读连接能读到已提交数据。数据层 `local` 模式或迁移未就绪时直接返回 `E_DENY`。Android 公开 SDK **没有** `setAuthorizer`（`android.jar` 实测无此 API），因此不能写授权回调。

**静态边界（缺一不可）**：

1. 只接受一条 `SELECT`；去掉唯一可选的末尾 `;`，字符串/注释之外再出现分号即拒绝。拒绝 `WITH`、`VALUES`、`EXPLAIN`、`PRAGMA`、`ATTACH/DETACH` 及任何 DDL/DML。`sql` 工具不支持 CTE、表别名、schema 限定名、表值函数和 `INDEXED BY`，报错时提示模型改写。
2. 用带引号/注释状态的扫描器在每层括号内提取 `FROM` / `JOIN` / FROM 列表逗号后的表源；表源只允许裸标识符或 `(SELECT …)`；裸标识符必须小写后命中白名单。S1 白名单：`ledger, portfolio, pref, v_ledger, v_month, v_cat, v_portfolio`；S2 按自身 spec 追加 `memory, proposal, proposal_rev, book_chunk, book_fts, book_index`（`agent_run`/`agent_msg` 默认不开放）。`meta`、`sqlite_master`、`sqlite_schema`、`pragma_*` 永不在白名单；`load_extension`、`fts3_tokenizer`、`readfile`、`writefile`、`edit` 等函数名拒绝。
3. 再把原 SQL 交 `EXPLAIN QUERY PLAN`，收集所有列文本，匹配 `(SCAN|SEARCH)\s+(?:TABLE\s+)?([A-Za-z_][\w$]*)`（兼容 API 24 的旧格式），忽略 `SUBQUERY` / `CONSTANT ROW` / `(subquery-n)`；其余名字必须仍在白名单。视图会在计划里展开为底层表（`v_month` → `ledger`），这是预期的第二层。**不能只靠计划名**：实测 `SELECT * FROM sqlite_master AS ledger` 的计划显示 `SCAN ledger`，所以第 2 层静态表源检查是主门，计划检查是防回归。

**资源边界**：

- 外层包 `SELECT * FROM (\n<sql>\n) LIMIT 201`（换行避免尾部 `--` 注释吞掉右括号）；读满 201 行只返回前 200 行并置 `truncated=true`。
- `rawQuery(..., CancellationSignal)`；单个 `ScheduledExecutorService` 在 5000 ms 后 `cancel()`，`finally` 移除定时任务。超时返回 `E_SQL`，保留原始消息，并注明 `timeout 5000 ms`。
- 单格 UTF-8 最多 8192 字节，按字符边界截断并加 `…[truncated]`；BLOB 返回 `<blob N bytes>`；整包最多 256 KB。成功格式固定为 `{"ok":true,"columns":[...],"rows":[[...]],"rows_returned":N,"truncated":bool}`。
- 失败原文回传：策略拒绝 `ERROR E_DENY: <原因>\nhint: 可用表/视图清单`；SQLite 异常 `ERROR E_SQL: <SQLiteException.message>\nhint: 可用表/视图清单`。除加固定前缀/hint 外不改写、不翻译原始消息。S2 §6 的 `E_SQL`/`E_DENY` 直接复用这两行格式。

### 8.2 FTS4 + ICU：实测结论与落地指令

| 证据 | 结论 |
|---|---|
| AOSP `external/sqlite/dist/Android.mk`（android-7.0.0_r1 至 android15-release）只开 FTS3/FTS3_BACKWARDS/FTS4，**没有 `SQLITE_ENABLE_FTS5`** | Android 系统 SQLite 不含 FTS5 |
| API 24（Android 7.0）的 `dist/version` 是 3.8.6；FTS5 从 3.9.0（2015-10-14）才有 | minSdk 24 连版本门槛都不到 |
| API 36 镜像 `create virtual table t using fts5(x)` → `no such module: fts5`；fts4 正常 | 新 Android 也没有；不要写 SDK 分支 |

**采用 FTS4，不引自带 SQLite**。中文分词实测（同一 API 36 设备，文本 `基金持仓成本`，查 `持仓`）：

| tokenizer | 命中 | 结论 |
|---|---|---|
| 默认 `simple` | 0（整串 CJK 被当成一个 token） | 不可用 |
| `unicode61` | 0 | 不可用 |
| `tokenize=icu zh_CN`（不带引号） | 1（单字查 `苹` 为 0） | 首选 ICU |
| 预切 bigram + 默认 tokenizer | 1（单字查 `苹` 为 0） | 兜底 |

- **建表原文**（与 `spec-s2-runtime.md §7.1` 一致）：
```sql
CREATE VIRTUAL TABLE book_fts USING fts4(chunk_id UNINDEXED, text, tokenize=icu zh_CN);
```
  实测 `tokenize=` 的值**不能加双引号**，加了会报 `unknown tokenizer`。S1 不建 `book_fts`，但必须把下面探测和 bigram 工具做成 S2 可直接调用的接口。
- **自动探测**：写连接上执行
```sql
CREATE VIRTUAL TABLE temp.__fts_probe USING fts4(x, tokenize=icu zh_CN);
DROP TABLE temp.__fts_probe;
```
  （API 36 实测 `temp` 虚拟表可建可删）。成功 → `meta.fts_tokenizer="icu"`；仅当 `SQLiteException.message` 含 `unknown tokenizer` → 置 `"bigram"`；其他异常不静默切 bigram，记日志并留待 S2 重试。库已存在该值时复用，不再探测。`icu` 分支在 API 24 是否实际编入仍是 `Q13`，**验证不得跳过**：API 24 真机/等价镜像跑上面的探测 SQL，把成功或 `unknown tokenizer` 的原始结果写进自测记录；没有设备则标“未验证”，不得宣布 minSdk 24 已验证。
- **bigram 规则**：`FtsTokenizer.prepareText(text)` 把连续 CJK（U+3400–4DBF、U+4E00–9FFF、U+F900–FAFF）切成重叠二元组，单字保留原字；非 CJK 连续字母/数字按小写词输出；词间以单空格连接。bigram 模式建表省略 `tokenize=`，把预切文本写入索引列 `text`；查询侧对每个空白分隔词用同一函数预切，二元组用双引号包成 FTS4 phrase，多词用 `AND` 连接。S2 的“查询侧不额外切词”在 bigram 下解释为把查询串交给本 helper 处理，调用方不手工切。`snippet()` 在 bigram 下返回预切文本，S2 展示原文时按 `chunk_id` 回到 `book_chunk.text`。单字查询在两种 tokenizer 下都可能为 0，属已知限制，不伪装命中。

### 8.3 与 S2 的接缝

- S2 只把 `user_version` 从 1 升到 2，追加自己的表，**不改 S1 表/视图**；迁移框架复用 S1 的单事务 + 版本推进。
- S2 的 `book_fts` 列固定 `(chunk_id UNINDEXED, text)`；ICU 失败时按 §8.2 切 bigram，不改调用方接口。
- `SqlTool` 的白名单按 §8.1 追加 S2 表；`sqlQuery` 的错误格式保持 `E_SQL` / `E_DENY`，S2 不再包一层翻译。
- 导出/导入仍是账本 JSON；S2 的记忆/书籍导出另起文件，不塞进 `lilcount.v1`。

## 9. 假设

1. S1 在 S0 的 Gradle 骨架上实现；模块名以 S0 的 `settings.gradle.kts` 为准，DDL 不依赖目录结构。
2. 单用户、十年内账本不超过 5 万条；不做加密和多用户。
3. `lilcount.v1` 是 S1 的持久化镜像与回滚源；`strangeluv.v1` 只在 `lilcount.v1` 缺失时经既有 `migrateKey` 补位。
4. 只读连接每次独立打开/关闭；同一进程内 WAL 可读已验证，不需要多进程同步。

## 10. 未决问题（需用户拍板）

- **`Q12`（已修正前提）**：0.40 实际有 5 个 tab：`ledger / stats / fund / me / shelf`（`app.js:290`，`index.html:616-640`）；`data-tab="fund"` 的 `aria-label` 是「查询」，页面是基金代码估值查询（`index.html:528`），**不是持仓录入页**。`S.portfolio` 只有声明与载入，没有写入点；`PROJECT.md §5/§6` 的持仓字段描述已过时。S3 要重建持仓页、保留查询页，还是拿掉「查询」？S1 只按旧数据原样承接 `portfolio`，不造持仓功能。
- **`Q13`**：API 24 的 FTS4 ICU 分词器是否可用需要 API 24 真机或等价镜像（Google 已停发 24–29 x86 镜像）。是用户提供设备补做验证，还是接受“先按 ICU 写，运行时捕获 `unknown tokenizer` 自动切 bigram，上线后按真机结果补记”？
- **`Q14`**：`lilcount.quotes` 在 0.40 只有一条注释、没有任何读写代码（`app.js:1465`）。S1 默认**不建 `quote` 表**；S3 基金页是否还需要它？
- **`Q15`**：用户侧回滚采用「我的」页版本提示的 1.2 秒长按 + 原生确认框（默认视觉不变）。若不接受这个隐藏手势，则回滚只剩工程侧删库，用户侧无入口。
