# S3 只读评审：2026-12-18 追加修复（W1 书架 / W2 记忆 updated_at / W3 知识库默认混合 / W4 返回刷新）

> 评审对象：main `ea13dd6`（基线 `2a14e4c`，未 push）
> 需求源：`PROJECT.md §12.25`；规格：`design/agent/spec-bookshelf-parity.md`、`spec-memory-updated-at.md`、`spec-kb-hybrid.md`、`spec-agent-refresh.md`
> 范围说明：任务单引用的 `design/agent/split/20261218-parity-fixes.md` 在当前 main 不存在（路径未找到）；本评审按 `PROJECT.md §12.25` 与上述四份 spec 核对。
> 只读边界：除本文件外未修改任何文件；未做任何 git 写操作；未 push。

## 结论：`approve`

- **0 blocker / 0 major**；4 条 minor（§3，不阻塞）。
- 四个需求逐项通过：R2 书架（W1）、R3 记忆 `updated_at`（W2）、R4 知识库默认混合（W3）、R1 返回刷新（W4）。
- 实跑：`testDebugUnitTest` **29 个测试文件 / 248 例 / 0 失败 / 0 错误 / 0 跳过**；`node --check app/assets/app.js` exit 0；四分支改动均在各自上限内；§10.6 全仓命中均为既有占位 / 历史评审自引用 / 既有假值夹具，**本轮 `2a14e4c..ea13dd6` 新增行 0 命中，G 项通过**。

---

## 1. 实际运行的命令与原始输出

### 1.1 单测

先按任务单命令运行；Gradle 判定任务已缓存：

```text
> Task :app:testDebugUnitTest UP-TO-DATE
BUILD SUCCESSFUL in 29s
30 actionable tasks: 30 up-to-date
```

为避免缓存结果冒充实际执行，另跑同任务强制重跑 `.\gradlew.bat testDebugUnitTest --no-daemon --console=plain --rerun-tasks`：

```text
> Task :app:testDebugUnitTest
BUILD SUCCESSFUL in 2m 46s
30 actionable tasks: 30 executed
```

测试 XML 汇总（`app/build/test-results/testDebugUnitTest/*.xml`，强制重跑后）：

```text
files=29 tests=248 failures=0 errors=0 skipped=0 latest=12/18/2026 21:44:56
```

说明：首次命令的编译警告均为既有 `lateinit` / Java deprecated API 提示，无断言失败；警告中的本机路径按 §10.4 不摘录。

### 1.2 `node --check`

```text
$ node --check app/assets/app.js
EXIT=0
```

### 1.3 工作区与提交

评审开始时（写本文件之前）：

```text
$ git status --short
（空）

$ git log --oneline -8
ea13dd6 merge(W1): 书架补齐 0.40 功能 + m11 多选删书
ba2e5e9 merge(W3): 知识库默认混合检索
4b6c54f merge(W4): agent 页返回刷新（req-agent-refresh）
9c9a2ba merge(W2): 记忆表补 updated_at（schema v4）
8642d1e merge(agent): W4 agent 页返回刷新（req-agent-refresh）
867557c fix(agent): W4 agent 页返回后刷新配置/库状态 + 阅读器关闭刷新书架
8f546b2 merge(agent): W3 知识库默认混合检索（squash-free merge of worker branch）
b7989a3 feat(agent): 知识库默认混合检索（W3）
```

### 1.4 `git diff --numstat 2a14e4c..ea13dd6 -- app/src design/agent/spec-*.md`

```text
24	8	app/src/com/orangefish/lilcount/MainActivity.java
17	0	app/src/com/orangefish/lilcount/Migration.kt
5	3	app/src/com/orangefish/lilcount/Schema.kt
2	2	app/src/com/orangefish/lilcount/agent/AgentPrefs.kt
5	4	app/src/com/orangefish/lilcount/agent/CmdParser.kt
42	43	app/src/com/orangefish/lilcount/agent/LibraryStore.kt
10	8	app/src/com/orangefish/lilcount/agent/MemoryStore.kt
6	5	app/src/com/orangefish/lilcount/agent/ToolRunner.kt
8	3	app/src/com/orangefish/lilcount/ui/AgentScreen.kt
191	30	app/src/com/orangefish/lilcount/ui/pages/BookshelfPage.kt
36	18	app/src/com/orangefish/lilcount/ui/pages/LibraryPage.kt
42	18	app/src/com/orangefish/lilcount/ui/pages/MemoryPage.kt
6	2	app/src/test/java/com/orangefish/lilcount/S2LibraryTest.kt
3	3	app/src/test/java/com/orangefish/lilcount/S2MigrationV2Test.kt
3	3	app/src/test/java/com/orangefish/lilcount/S2ReconcileTest.kt
4	4	app/src/test/java/com/orangefish/lilcount/S3PagesTest.kt
3	3	app/src/test/java/com/orangefish/lilcount/S3ReaderTest.kt
88	0	app/src/test/java/com/orangefish/lilcount/S4AgentRefreshTest.kt
156	0	app/src/test/java/com/orangefish/lilcount/S4BookshelfTest.kt
196	0	app/src/test/java/com/orangefish/lilcount/S4KbHybridTest.kt
160	0	app/src/test/java/com/orangefish/lilcount/S4MemoryV4Test.kt
91	0	design/agent/spec-agent-refresh.md
146	0	design/agent/spec-bookshelf-parity.md
143	0	design/agent/spec-kb-hybrid.md
102	0	design/agent/spec-memory-updated-at.md
```

分支上限核对（spec 改动不计入各分支实现上限；四份 spec 合计 +482 / −0）：

| 分支 | 文件 | 新增 / 删除 | 上限 | 结论 |
|---|---|---:|---:|---|
| W1 书架 | `BookshelfPage.kt`、`S4BookshelfTest.kt` | 347 / 30 | ≤350 / ≤120 | 通过（新增余量 3） |
| W2 记忆 | `Schema.kt`、`Migration.kt`、`MemoryStore.kt`、`MemoryPage.kt` + `S4MemoryV4Test.kt` + 4 个旧测试 | 247 / 42 | ≤250 / ≤120 | 通过（新增余量 3） |
| W3 知识库 | `AgentPrefs.kt`、`CmdParser.kt`、`LibraryStore.kt`、`ToolRunner.kt`、`LibraryPage.kt` + `S4KbHybridTest.kt` + `S2LibraryTest.kt` | 293 / 74 | ≤300 / ≤150 | 通过 |
| W4 刷新 | `AgentScreen.kt`、`MainActivity.java`、`S4AgentRefreshTest.kt` | 120 / 11 | ≤120 / ≤40 | 通过（新增恰好到上限） |

`git diff --name-only 2a14e4c..ea13dd6` 只有上列 21 个 `app/src` 文件 + 4 个 spec；无 `Sidebar.kt`、`SettingsPage.kt`、`T.kt`、`res/**`、assets、Manifest、Gradle、版本号、包名改动。

### 1.5 §10.6 脱敏核查（三条命令原始输出 + G 项）

以下计数在写入本文件**之前**测量；本文件引用命令原文后会按惯例产生 1–2 行规则原文自引用，不是新增真实命中。

```powershell
git grep -n -I -E '([A-Za-z]:[\\/][^\\/]|/Users/|/home/[A-Za-z])' -- . ':!out' ':!dl'
git grep -n -I -E '(sk-[A-Za-z0-9_-]{16,}|sk-ant-|sk-proj-|AIza[0-9A-Za-z_-]{30,}|ghp_[A-Za-z0-9]{30,}|github_pat_|AKIA[0-9A-Z]{16}|LTAI[0-9A-Za-z]{12,}|xox[baprs]-)' -- . ':!out' ':!dl'
git grep -n -I -E '(api[_-]?key|secret|token|passw(or)?d|口令|密钥)\s*[:=]\s*[\x22\x27][^<\x22\x27]{8,}' -- . ':!out' ':!dl'
```

#### 第 1 条（本机绝对路径 / 用户名）

```text
> git grep -n -I -E '([A-Za-z]:[\\/][^\\/]|/Users/|/home/[A-Za-z])' -- . ':!out' ':!dl'
（exit 0，共 2337 行）
```

按文件聚合（全部位于 `AGENTS.md` 与 `design/**` 的历史评审文档）：

```text
1182  design/agent/review-agent-model-config-20261218.md
575   design/agent/review-s3-r4-20261218.md
283   design/agent/review-s3-r3-20261218.md
140   design/agent/review-s3-r2-20261218.md
70    design/agent/review-s3-20261217.md
19    design/agent/review-s1-20261216.md
19    design/agent/review-s1-independent-20261216.md
11    design/agent/review-ledger-parity-r2-20261218.md
8     design/agent/review-s0-20261216.md
5     design/tab-wheel/review-gooey-c-20261205-r7.md
5     design/agent/review-ledger-parity-20261218.md
4     design/agent/review-s2-20261217.md
3     design/agent/review-s1-fix3-20261217.md
3     design/agent/review-tabbar-parity-20261218.md
3     design/agent/review-s1-fix2-20261217.md
2     design/agent/review-s1-fix-20261217.md
2     design/agent/review-ime-dismiss-20261218.md
2     AGENTS.md
1     design/agent/review-s2-fix-20261217.md
```

非 `AGENTS.md` 且非 `design/**` 的命中：无（`exit 1`）。

判定：`AGENTS.md` 的 2 行是 §10 规则表占位写法与 §10.6 命令原文；`design/**/review-*.md` 全部是历次评审引用同一命令与占位输出。无真实本机路径 / 用户名。

#### 第 2 条（常见密钥前缀）

```text
> git grep -n -I -E '(sk-[A-Za-z0-9_-]{16,}|sk-ant-|sk-proj-|AIza[0-9A-Za-z_-]{30,}|ghp_[A-Za-z0-9]{30,}|github_pat_|AKIA[0-9A-Z]{16}|LTAI[0-9A-Za-z]{12,}|xox[baprs]-)' -- . ':!out' ':!dl'
（exit 0，共 1369 行）
```

按文件聚合：

```text
700   design/agent/review-agent-model-config-20261218.md
331   design/agent/review-s3-r4-20261218.md
161   design/agent/review-s3-r3-20261218.md
79    design/agent/review-s3-r2-20261218.md
39    design/agent/review-s3-20261217.md
10    design/agent/review-s1-20261216.md
10    design/agent/review-s1-independent-20261216.md
7     app/src/test/java/com/orangefish/lilcount/S4AgentConfigTest.kt
6     design/agent/review-ledger-parity-20261218.md
6     design/agent/review-ledger-parity-r2-20261218.md
5     design/agent/review-s0-20261216.md
3     design/agent/review-tabbar-parity-20261218.md
3     design/agent/review-s2-20261217.md
2     AGENTS.md
2     design/tab-wheel/review-gooey-c-20261205-r7.md
1     design/agent/review-s1-fix3-20261217.md
1     design/agent/review-s1-fix-20261217.md
1     design/agent/review-ime-dismiss-20261218.md
1     design/agent/review-s2-fix-20261217.md
1     design/agent/review-s1-fix2-20261217.md
```

非 `AGENTS.md` 且非 `design/**` 的命中（完整，仅列位置）：

```text
app/src/test/java/com/orangefish/lilcount/S4AgentConfigTest.kt:117
app/src/test/java/com/orangefish/lilcount/S4AgentConfigTest.kt:138
app/src/test/java/com/orangefish/lilcount/S4AgentConfigTest.kt:160
app/src/test/java/com/orangefish/lilcount/S4AgentConfigTest.kt:164
app/src/test/java/com/orangefish/lilcount/S4AgentConfigTest.kt:169
app/src/test/java/com/orangefish/lilcount/S4AgentConfigTest.kt:198
app/src/test/java/com/orangefish/lilcount/S4AgentConfigTest.kt:211
```

判定：这 7 行是基线已有的 `S4AgentConfigTest.kt` 假值测试夹具（占位串，非真实凭据），**不在本轮 `2a14e4c..ea13dd6` diff 内**；其余命中全部是 `AGENTS.md` 规则/命令原文与历史评审自引用。

#### 第 3 条（凭据字段被赋真值）

```text
> git grep -n -I -E '(api[_-]?key|secret|token|passw(or)?d|口令|密钥)\s*[:=]\s*[\x22\x27][^<\x22\x27]{8,}' -- . ':!out' ':!dl'
（无输出，exit 1）
```

#### 本轮新增行单独筛选

```text
$ git diff --unified=0 2a14e4c..ea13dd6 → 仅匹配新增行
added_lines=1489
G1（路径）→ 0 命中
G2（密钥前缀）→ 0 命中
G3（凭据字段赋真值）→ 0 命中
```

### G 项结论

- 三条 `git grep`：第 1 条 2337 行、第 2 条 1369 行；排除 `AGENTS.md` 与 `design/**` 后只剩 `S4AgentConfigTest.kt` 的 7 行既有假值夹具（不在本轮 diff）；第 3 条无输出（exit 1）。逐条确认均为规则占位、命令/正则原文、历史评审自引用或既有测试假值，无真实本机指纹、口令或 API Key。
- 本轮 diff 新增 1489 行（21 个 `app/src` 文件 1007 行 + 4 个 spec 482 行）三类模式筛选全部 **0 命中**。
- 本评审正文全部使用相对路径与占位写法，不含本机绝对路径、用户名或真实凭据。
- **G 项通过。**

---

## 2. 逐需求核对

### R2 书架（W1）

| 核对点 | 证据 | 结论 |
|---|---|---|
| 最近阅读排序 | `BookshelfPage.kt:83-95` 每次 `load()` 只查一次 `book_progress`；`:77-81` 先取进度再排序；`ShelfLogic.sortBooks`（`:284-289`）以 `atOf` 倒序 + 原始索引稳定排序，`at<=0`/缺失为 `-1` | 通过 |
| 最近阅读时间 | `BookshelfPage.kt:200-203` 在书名列后、选择符前插入 `T.font.micro` / `T.color.ink3` 文本；`ShelfLogic.dayLabel`（`:304-320`）本地日历日今天/昨天/M月D日；`at<=0` 不显示 | 通过 |
| 进度公式 | `ShelfLogic.pct`（`:291-297`）保留 clamp、章节 chars 回退 `p.chars`、无进度 0；副标题 `:185-191` 逻辑未变 | 通过 |
| 真实封面规则 | `ShelfLogic.hasCover`（`:298`）先判 `isNull("cover")` 再判空串；`coverFile`（`:299-303`）用 `^b[0-9a-f]{8,24}$` 校验并只取 `filesDir/books/<id>/res/cover` | 通过 |
| 异步封面/缓存/回退 | `BookshelfPage.kt:158-184` 保持首字 TextView 在底层，ImageView 默认 GONE；`ShelfCovers`（`:347-405`）后台 `BitmapFactory` + `inSampleSize`、LRU 24、在途回调合并、失败标记；缓存命中/失败回主线程回调，首字兜底 | 通过 |
| 章节预览 | `BookshelfPage.kt:252-261` 仍以 `(id, href, 0, 1200)` 调 `readChapter`；非空 HTML 经 `ShelfLogic.preview`（`:322`）`Html.fromHtml(..., FROM_HTML_MODE_LEGACY)`；空/异常仍显示「这一章读不出来」 | 通过 |
| 0.40 老功能 | 导入（`:34-42`）、空态/错误重试（`:64-76`）、进度/详情/继续阅读/章节/选择态/返回（`:106-268`）均保留；diff 未删除既有入口 | 通过 |
| m11 多选删书 | `BookshelfPage.kt:123-127` 按选择顺序入队并清选择；`:325-345` `DeletePump(cap=2)` 仅在待确认数 <2 时发卡，发卡后待确认数未增加则留队首并停止；`:81` 每次 `load()` 自动续发。确认链为 `MainActivity.java:604` → `AgentWiring.kt:122-130` → `CardRegistry.addBookDelete` → 全局 `ConfirmCenter.onCard`；`MainActivity.java:750-796` 的接受/取消都会刷新侧边栏重载，接受删书、取消保留。`ConfirmCenter` 上限 3，cap=2 预留当前结算卡 1 格；`Sidebar.confirmQueue` 不在本链路（仅保留旧的 `Sidebar.onAgentConfirm`，MainActivity 删书未调用它） | 通过 |
| 文件边界 | W1 仅改 `BookshelfPage.kt` + 新增 `S4BookshelfTest.kt`；`Sidebar.kt`/`MainActivity.java`/`T.kt`/tokens/assets 零改动 | 通过 |

### R3 记忆 `updated_at`（W2）

| 核对点 | 证据 | 结论 |
|---|---|---|
| 新库 DDL | `Schema.kt:14` `USER_VERSION=4`；`:93-97` `memory` 表在 `archived_at` 后追加 `updated_at INTEGER NOT NULL DEFAULT 0` | 通过 |
| v3→v4 迁移 | `Migration.kt:201-210` 用 `PRAGMA table_info(memory)` 判列、幂等 `ALTER`，再 `UPDATE memory SET updated_at=created_at WHERE updated_at=0`；`:216` 在 `from<4` 调用；`DataStore.kt:118-146` 既有升版路径自动以 `Schema.USER_VERSION` 落版，未改 `DataStore.kt` | 通过 |
| 不丢数据 | `S4MemoryV4Test.t2MigratesV3ToV4InPlace` 手工建 v3 旧表并插入非默认 `last_hit`/`hit_count`/`archived_at`，断言升级后行数/其余 9 列逐字段不变、`updated_at==created_at`；`t3MigrationIsIdempotent` 重跑不抛错、结构与非零值不变 | 通过 |
| 写入刷新 | `MemoryStore.kt:23-25` insert 同写 `created_at/updated_at=now`；`:55-57` recall 同 `now` 刷 `last_hit/updated_at`；`:110-118` decay 两条归档同时写 `updated_at=now`；`MemoryPage.kt:26-44` 编辑/状态切换封装均写 `updated_at`；`:310-314` 状态切换传入当前时间；物理删除保持原样 | 通过 |
| 冲突检测 | `MemoryPage.kt:21-23` `conflicts` 只比时间戳；`:74-75` 列表查询含 `updated_at`；`:163` 打开详情存快照；`:229-250` 保存前 `readRow` 比较 `cur.third` 与 `detailUpdatedAt`，冲突走既有 `showConflict`，成功写当前时间并更新快照；`:254-261` 读三列 | 通过 |
| `updated_at=0` 旧/导入行 | `conflicts(0,0)==false`；`saveText` 后写 `now`，旧快照 0 再判冲突（`S4MemoryV4Test.t7`） | 通过 |
| 旧测试同步 | 仅授权的最小同步：`S2MigrationV2Test` / `S2ReconcileTest` / `S3ReaderTest` 的 3→4 断言，`S3PagesTest` 的 conflicts 签名/断言；`S2MemoryTest` 未改 | 通过 |
| SettingsPage 边界 | `SettingsPage.kt` 未改；spec §7 已记录导出/导入不含 `updated_at`（新行 0，首次保存不误报） | 通过（已记录边界） |

### R4 知识库默认混合（W3）

| 核对点 | 证据 | 结论 |
|---|---|---|
| `agent.vector` 缺省 true | 所有读取方一致：`AgentPrefs.kt:283`、`:453`；`LibraryStore.kt:262`、`:387`；`LibraryPage.kt:36`；显式 `false` 仍为 false（`S4KbHybridTest.explicitOffPersistsAndStaysKeyword`） | 通过 |
| `book search` 解析/分发 | `CmdParser.kt:12,19` 新增 `keywordOnly` 默认 false；`:76-82` 解析 `--semantic`/`--keyword`，`--keyword` 优先；`ToolRunner.kt:39` 以 `!keywordOnly` 传 `bookSearch`（默认/`--semantic` 为混合，`--keyword` 为纯关键词）；`DESC` `:77-80` 同步 | 通过 |
| 混合与降级 | `LibraryStore.kt:359-431` 关键词先入 `LinkedHashMap`（score=null），向量仅补足剩余名额、按 chunk_id 去重、≤8；`vec` 恒返回；空 query 返回 `vec:"off"`；显式关闭/未配端点/embedder null/异常/无匹配 dim 向量均自动降级为关键词并 `vec:"off"`，不再产生 `E_NOVEC`（`rg E_NOVEC` 仅剩测试旧注释与断言式否定） | 通过 |
| 建索引降级 | `LibraryStore.kt:260-300` embedder 异常/返回 null/条数不符时立即 return，保留已写批次；`build()` `:255` 之后仍 `markState(done)`；150 MB 守卫仍在事务内抛错（`:300-...` / `hasBudget` 未改），`buildWithRetry` 仍对预算/DB 异常失败 | 通过 |
| 知识库页 | `LibraryPage.kt:36-40` 默认开 + endpointReady/vecActive；`:82-91` 体积卡三态与重建提示；`:92-110` 开关允许无端点开启并持久化，不再 toast 回弹；`:147-165` chip 顺序/颜色（失败、建索引、排队中、仅关键词、已就绪、部分向量）；`:235` 端点变化提示重建 | 通过 |
| 性能/费用 | spec §2.3 已写明默认每次 `book search` 仅在 semantic+pref 开+已配端点时做 1 条 query embedding 与本地 int8 点积，不做缓存/阈值；未新增依赖 | 通过 |
| 旧测试同步 | `S2LibraryTest.kt` 仅两处行为同步：`semanticWithoutVectorIsNoVec` 显式关向量后断言降级；`emptyBookVecDegradesQuietly` 建索引后 `DELETE FROM book_vec` 构造空向量场景，其余断言未改 | 通过 |

### R1 返回刷新（W4）

| 核对点 | 证据 | 结论 |
|---|---|---|
| 侧边栏 overlay 开→关 | `MainActivity.java:637-647` 记录 `was`，更新 `overlayOpen`/tab 栏后按 `shouldRefreshAgent` 调用 `refreshStatus`；`shouldRefreshAgent`（`:652-654`）真值表仅 `(true,false,true)` 为 true | 通过 |
| `postImport` 刷新 | `MainActivity.java:287-305` 先 enqueue，再在 `importUi.afterImport` 主线程 runnable 中 `postJs`、`sidebar.onContentChanged()`、`agentScreen.refreshStatus()` | 通过（见 m1 窄竞态） |
| `onResume` 兜底 | `MainActivity.java:236` 仅当 `agentScreen != null && isShowing()` 刷新 | 通过 |
| 阅读器关闭刷新书架 | `MainActivity.java:663-669` `ReaderScreen.onClosed` 调 `sidebar.onContentChanged()`；`ReaderScreen.kt:606-625` 先 `saveProgress()` 再 `onClosed()`，`ReaderProgress.save` 同步写 `book_progress.at` | 通过 |
| 只刷新状态 | `AgentScreen.kt:479-492` `refreshStatus()` → `loadSettings()`，后台读 settings/index、主线程 `applySettingsJson` + `renderStatus`；`renderStatus`（`:593-600`）只跑 top/meter/degrade/composer/empty，不调 `adapter.notifyDataSetChanged`、不调 `loadHistory/onTabOpen/showNextConfirm/scrollToBottom`，不清输入 | 通过 |
| 竞态保护 | `loadSettings` `:481` 每次 `++settingsGen`，回调 `:486` 丢弃旧代结果；`retainForRecreate`/`resetAll` 仍推进代号 | 通过 |
| 不重建页面 | `MainActivity` 未改 AgentScreen 创建；`onShown` 保持原语义（仅切 tab / 首次显示走 `onTabOpen`） | 通过 |

---

## 3. Minor 记录（不阻塞）

| 编号 | 内容 | 说明 / 可选修法 |
|---|---|---|
| m1 | `postImport` 的 enqueue 与新线程竞态：`MainActivity.java:295` 调 `agent.enqueueBook(id)`，而 `AgentWiring.kt:95-100` 内部另起线程执行 `svc.enqueueBookIndex`；紧接的主线程 `refreshStatus()`（`:304`）可能在 `book_index` pending 行落库前读到空索引，导致「导入完成时」当次提示仍暂留；正常从侧边栏返回时 overlay 关闭会再刷新，通常已修正 | 非阻塞；可选把 `book_index` pending 行改为调用线程同步落库后再后台构建，或让刷新等待 enqueue 完成通知 |
| m2 | 两处既有文案/命名未随本轮语义更新：`S2LibraryTest.kt:13` 头注释仍写「`--semantic` 关闭时 `E_NOVEC`」；`S3PagesTest.kt:185` 测试名仍为 `memoryConflictDetectsConcurrentEditWithoutSchemaChange`（v4 已加列） | 仅注释/命名；不影响断言与行为，可顺手改 |
| m3 | 新测试覆盖以纯逻辑/服务层为主：W3 `LibraryPage` 的开关不回弹、chip/重建提示/端点 toast，以及 W4 `MainActivity` 四个触发点（onResume/overlay/postImport/reader onClosed）没有 UI/壳级自动断言；本次已代码走查确认 | 可选的后续单测补强；当前无功能缺口 |
| m4 | spec 文字小矛盾：`spec-memory-updated-at.md §1.3` 明确「`updated_at=0` 的导入行重跑 v4 同样回填 `created_at`」，§1.6 又写「再跑一次 `migrateV4InTx` 值不变」；实现对 0 值行执行 `WHERE updated_at=0` 回填（符合 §1.3），真实 `DataStore` 只在 `uv<4` 时调用，运行期无影响 | 建议只修 spec 措辞（把 §1.6 限定为「非 0 行」），代码无需改 |

---

## 4. 验收结论

`approve` —— 四个需求均满足 `PROJECT.md §12.25` 验收标准与各自 spec；无 blocker / major；§10.6 G 项通过。可进入用户验收。
