# S2 修复轮复审 · agent 运行时（合并后的 main）

> 2026-12-17 · Codex **新会话**，只读 · 对象：**合并后的 main** `cb7eab5`
> （`merge(S2-fix)`；修复提交 `7592bb5 fix(S2): 评审 B1-B7`，上一轮评审 `22db4e8`）
> 上一轮：`design/agent/review-s2-20261217.md`（changes-required：B1–B4 阻塞，B5–B7 观察）
> 合同：`design/agent/spec-s2-runtime.md`（r2）· 拆分：`docs/agent/split/20261216-s2-runtime.md`
> 只读边界：除本文件外未改动任何文件；临时探针全部放在 `out/`（gitignore）并已删除。

## 结论

**approve**

B1–B7 全部关闭，未见新阻塞。2 条观察（不阻塞，见 §5）：
`AgentWiring.kt` 不在修复派单 §3 的路径清单里（+6 行，必要且低风险）；
`MainActivity.deleteBook` 的 `catch (Throwable ignored)` 会把索引清理失败静默吞掉。

| 编号 | 上轮 | 本轮判定 | 证据 |
|---|---|---|---|
| **B1** | 阻塞 | **关闭** | §3.1 自造探针：片段 `账本 · 2026-12` / `支出 123.45`；设备飞行模式实拍同格式 |
| **B2** | 阻塞 | **关闭** | §3.2 建书→索引→删书：0 命中，四表 0 行；`dropBookIndex` 经 `MainActivity.deleteBook` 生产路径调用 |
| **B3** | 阻塞 | **关闭** | §3.3 id 晚到只发一次调用、参数完整；畸形参数返回 `E_SYNTAX`，不再是空命令 |
| **B4** | 阻塞 | **关闭** | §3.4 jsdom 探针：`− 2026-12-17 · 餐饮 · ¥12.50`，无 `¥¥` |
| **B5** | 观察 | **关闭** | §3.5 `book_vec` 空或 dim 不符 → `vec:"off"`；测试断言已由 `"on"` 改 `"off"` 并加空表用例 |
| **B6** | 观察 | **关闭** | §3.6 溢出后清空缓冲，再喂数据 `flush()` 不增长 |
| **B7** | 观察 | **关闭** | §3.7 `MAX_ROUNDS` 已删；仍受 `deadline` 与 `ToolRunner.MAX_CALLS=12` 约束 |

G 项（脱敏）：**通过**，见 §6。

---

## 1. 独立重跑（§5.1）

```
$ git rev-parse HEAD
cb7eab519db750641d04fc15c604ad1ca6d18dd9
$ git log --oneline -3
cb7eab5 merge(S2-fix): 评审 B1-B7
7592bb5 fix(S2): 评审 B1-B7（降级片段 / 删书索引 / 工具 id 晚到 / 双 ¥ / vec off / SSE 溢出 / 轮次上限）
22db4e8 docs(S2): 评审 changes-required（B1–B4）+ S3 拆分（按波次）
$ git status --short
（评审开始时干净；探针期间只有 out/ 下的临时文件与本文件）
$ node --check app/assets/app.js
node_check_exit=0
$ node <toolchain>/jsdomtest/s1import.js <repo>
20 PASS / 0 FAIL
$ node <toolchain>/jsdomtest/s2agent.js <repo>
77 PASS / 0 FAIL
```

```
$ .\gradlew.bat testDebugUnitTest --no-daemon --rerun-tasks
BUILD SUCCESSFUL in 57s
```

各 XML（`--rerun-tasks` 后全部重写，`LastWriteTime` 均为本轮 `14:33:24`）：

| 测试类 | tests | failures | errors | LastWriteTime |
|---|---:|---:|---:|---|
| S1 各套（Ledger/Money/Migrate/Import… 既有） | 78 | 0 | 0 | 14:33:24 |
| S2AgentLoopTest（新增） | 3 | 0 | 0 | 14:33:24 |
| S2ContextTest | 3 | 0 | 0 | 14:33:24 |
| S2LibraryTest | 12 | 0 | 0 | 14:33:24 |
| S2ProviderTest | 20 | 0 | 0 | 14:33:24 |
| S2SseTest | 10 | 0 | 0 | 14:33:24 |
| **合计** | **123** | **0** | **0** | |

> 注：上轮评审只有 S1 + 既有 S2 套；本轮新增 `S2AgentLoopTest`（3），`S2LibraryTest` 12、`S2ProviderTest` 20、`S2SseTest` 10 有增量断言。

```
$ .\build.ps1 -Version 0.40.0
OK  LilCount-0.40.0.apk  1031 KB
versionCode=42  versionName=0.40.0
证书 SHA-256 255f63d8c75e579c6c23258b86f475b636aae192449ad1abff8363f328033d28
KEYSTORE <toolchain>\release.<ext> (alias lilcount)
```

证书指纹与上轮 `255f63d8…033d28` 一致；`versionCode` / `versionName` 未变。

---

## 2. 改动范围与越界（§5.4）

```
$ git diff 22db4e8..HEAD --numstat
2	2	app/assets/app.js
5	1	app/src/com/orangefish/lilcount/MainActivity.java
49	17	app/src/com/orangefish/lilcount/agent/AgentLoop.kt
1	0	app/src/com/orangefish/lilcount/agent/AgentServices.kt
13	0	app/src/com/orangefish/lilcount/agent/AgentServicesImpl.kt
6	0	app/src/com/orangefish/lilcount/agent/AgentWiring.kt
8	2	app/src/com/orangefish/lilcount/agent/LibraryStore.kt
37	17	app/src/com/orangefish/lilcount/agent/ProviderChat.kt
7	2	app/src/com/orangefish/lilcount/agent/SseReader.kt
223	0	app/src/test/java/com/orangefish/lilcount/S2AgentLoopTest.kt
1	0	app/src/test/java/com/orangefish/lilcount/S2ContextTest.kt
36	1	app/src/test/java/com/orangefish/lilcount/S2LibraryTest.kt
15	4	app/src/test/java/com/orangefish/lilcount/S2ProviderTest.kt
3	0	app/src/test/java/com/orangefish/lilcount/S2SseTest.kt
1	0	docs/agent/split/20261216-s2-runtime.md
```

- **禁碰路径零改动**：`Schema.kt` / `Migration.kt` / `DataStore.kt` / `SqlTool.kt` / `ContextBuilder.kt` / `AgentHttp.kt` / `ProviderResponses.kt` / `ProviderAnthropic.kt` / `app/res/**` / `AndroidManifest.xml` / Gradle 文件 / `versionCode` / `versionName` / 包名 / `isMinifyEnabled` / `build.ps1` 均不在上表。
- **没有新增 Gradle 依赖**（`build.gradle.kts` 不在 diff 中）。
- **观察 O1（越界）**：`AgentWiring.kt`（+6）不在派单 §3 的允许清单里。内容是 `dropBookIndex(bookId)` 薄封装（空 id 返回、异常捕获），由 `MainActivity.deleteBook` 调用，是实现 B2 生产路径所必需的接线；无对外行为变化，判**观察**，不阻塞。
- **观察 O2（异常吞掉）**：`MainActivity.deleteBook`：
  ```java
  if (!BookStore.delete(MainActivity.this, id)) return "__ERR__io";
  if (agent != null) {
      try { agent.dropBookIndex(id); } catch (Throwable ignored) {}
  }
  return "ok";
  ```
  目录删除成功但索引清理失败时，UI 仍收到 `ok`，索引残留只能等下次重建。影响：书已不在书架，残留 chunk 不会被检索（`bookSearch` 按 `book_index state='done'` 过滤），但会占空间、且 `book_vec` 残留可能让 `hasVec` 误判。判**观察**，建议 S3 或后续轮改为回传 `__ERR__index` 或记录日志。
- 修复质量：B3 的 `ProviderChat` 改为「id 未到不发出临时调用，id 到位时整体补发缓冲」，逻辑正确；`AgentLoop` 的畸形参数分支返回 `E_SYNTAX` 并在 `emitDelta` 里保留原始参数，便于模型自我修正。

---

## 3. B1–B7 逐条（自造探针，不只跑修复者测试）

临时 JVM 探针 `app/src/test/.../ProbeS2FixReview.kt`（跑完已删除，4/4 PASS），jsdom 探针 `out/probe-b4.js`（已删除）。

### 3.1 B1 离线降级账本片段

探针注入 `E_NET` 错误后读 `__agentDegraded.snippets`：

```
src  = 账本 · 2026-12
text = 支出 123.45 · 收入 0.0 · 存钱 0.0 · 2 笔
片段数 = 1（≤3）
```

- `SqlTool` 返回 `{columns:[...], rows:[[...]]}`，修复按 `columns` 建列名→下标映射，数组行与对象行两条分支都覆盖。
- **设备实拍**（API 36 模拟器，飞行模式下发 “this month spending”）：
  ```
  离线片段
  账本 · 2026-12
  支出 23.72 · 收入 0.0 · 存钱 0.0 · 3 笔
  连不上模型，只列本地已有的
  ```
  以「账本 · 」开头、含月份与「支出」。**关闭**。

### 3.2 B2 删书清理索引

探针（JVM，内存库）：建书 → 等待 `state=done` → 建索引/向量 → `dropBookIndex(id)`：

```
bookSearch 命中 = 0
book_chunk = 0  book_fts = 0  book_index = 0  book_vec = 0
dropBookIndex("不存在") → 不抛异常
```

- 生产路径：`MainActivity.jsBridge.deleteBook` → `BookStore.delete` 成功后 `agent.dropBookIndex(id)` → `AgentWiring.dropBookIndex` → `svc.dropBookIndex` → `AgentServicesImpl` 以 `beginTransactionNonExclusive` + `library.dropBookRows(db, id)` 同事务删除。
- `dropBookRows` 本身在 `book_chunk` 删除触发器里清 `book_fts`，并显式删 `book_vec` / `book_index`（探针四表均为 0 行）。
- 设备删书 UI 入口属 S3（Q-S2-3），设备上**未验证**；以 JVM 探针 + 代码路径为准。**关闭**。

### 3.3 B3 Chat 流工具 id 晚到 / 畸形参数

探针 1（id 晚到）：服务端先发 `name`+`args` 分片、再发 `id`。

```
ToolStart 次数 = 1
ToolArgs 累计 = {"cmd":"run ..."}（完整、可 JSONObject 解析）
ToolRunner 调用次数 = 1
```

探针 2（畸形参数）：`args = {"cmd": `（截断）。

```
输出 = ERROR E_SYNTAX: run 参数不是合法 JSON：{"cmd": 
提示 = 参数必须是 {"cmd":"…"}
无「空命令」
```

红绿核对（`git show 22db4e8:<file>`）：
- 旧 `AgentLoop`：`try { JSONObject(argsJson).optString("cmd","") } catch { "" }` → `CmdParser` 收到空串抛 `Syntax("空命令")`，即上轮的失败形态。
- 旧 `ProviderChat`：id 晚到时只迁移 `nameOf`，参数分片分别落在 `#0` 与 `call_1`，两次调用各缺一半参数 → 旧断言必然变红。
- 新测试 `lateToolCallIdRunsToolOnceWithCompleteArgs` 断言 `ToolStart` 次数 1 与完整 `argsJson`，确实能在旧提交上失败。**关闭**。

### 3.4 B4 删除卡 diff 双 ¥

`out/probe-b4.js`（jsdom，构造一条 `餐饮 ¥12.50` 记录后点删除）：

```
diff 行 = − 2026-12-17 · 餐饮 · ¥12.50
含 "¥¥" = false
4 PASS / 0 FAIL
```

`money()` 自带 `¥`，代码不再额外拼接；收入/存钱分支为 `+ ` 前缀。**关闭**。

### 3.5 B5 vec 降级

- 代码：`LibraryStore.search` 先查 `book_vec JOIN book_chunk WHERE v.dim = ? AND c.book_id IN (SELECT book_id FROM book_index WHERE state='done')`，`hasVec` 为真才做语义检索并置 `vec="on"`，否则 `vec="off"` 只回关键词。
- 测试：`S2LibraryTest` 原 `assertEquals(..., "on", ...)`（维度不符用例）已改为 `"off"`，并新增 `emptyBookVecDegradesQuietly`（先断言 `book_vec` 为 0）。12 tests 全绿。**关闭**。

### 3.6 B6 SSE 溢出

- 代码：`SseReader` 在 `data:` 分支开头 `if (overflow) return null`；超过 1 MB 时置 `overflow=true` **并清空 buf、丢弃 event**。
- 测试：`S2SseTest` 溢出后再喂 4096 字节，断言 `flush()` 为 `null` 或 ≤1 MB。探针复现：`after = null`。**关闭**。

### 3.7 B7 轮次上限

- 代码：`MAX_ROUNDS` 常量与 `if (round++ >= MAX_ROUNDS)` 已删除，`turnNo = ++round`；`deadline` 检查仍在循环开头；`ToolRunner.MAX_CALLS = 12` 仍在，超出返回 `E_LIMIT` 并映射 `stop="limit"`。
- 测试：`S2AgentLoopTest` 的 9 轮对话用例不因轮数提前结束（`stop` 不是 `"limit"`）。**关闭**。

---

## 4. 设备记录（§5.5）

API 36 模拟器 `Orca_API_36`（1080×2400，density 420），安装本轮 `LilCount-0.40.0.apk`。

- **数据备份/还原**：探针前备份 `/data/data/<pkg>`（63 文件，5.1 MB）到外部目录；结束时 `am force-stop` 后还原 `files/`、`shared_prefs/`，并恢复 `app_webview/`、`code_cache/`、`app_textures/`（修复 `chown` / `chcon` 到应用 uid 与 SELinux 类别）。
  还原后启动复核：`netVal = -¥11.22`，与备份前一致；`lilcount.db` SHA-256 与备份 `71CF18E5…CEC75` 相同。
- **冷启动**：`MainActivity` 前台，无 `AndroidRuntime` 错误。
- **agent tab + 飞行模式**：见 §3.1，只出片段且含账本片段。
- **删书后 book search 不再命中**：删书 UI 入口属 S3（Q-S2-3），设备上**未验证**；JVM 探针见 §3.2。
- **五页行为不变**（截图逐一核对）：
  - 账本：`¥12.50`、今日 1 笔、分类条、最近记录；
  - 统计：近 30 天 `¥11.86`、3 笔、单笔最高 `¥12.50`、餐饮 100%；
  - 查询：基金代码输入与空态文案；
  - 我的：声音/震动开关、外观、年度总结、分享卡、导出/导入、清空、检查更新（当前 0.40.0）；
  - 书架：选文件与空态。
- 三协议真机联调：**未验证**（无端点）。

> 说明：截图里曾出现的「sk-****abcd」是设备上既有的设置页掩码显示（只露后 4 位），符合 §10.2 的占位写法；未截取完整 key。

---

## 5. 观察项汇总

| 编号 | 内容 | 建议 |
|---|---|---|
| O1 | `AgentWiring.kt` 不在派单 §3 路径清单 | 协调者知悉即可；属必要接线 |
| O2 | `deleteBook` 的 `catch (Throwable ignored)` 静默吞掉索引清理失败 | S3/后续轮改为返回错误码或记日志 |

---

## 6. 脱敏（§10.6，G 项）

```
$ git grep -n -I -E '([A-Za-z]:[\\/][^\\/]|/Users/|/home/[A-Za-z])' -- . ':!out' ':!dl'
…65 行（与 22db4e8 基线完全一致：AGENTS.md 内的示例路径、历史文档占位符、build.gradle.kts 的 sdk.dir 注释等）
$ git grep -n -I -E '(sk-[A-Za-z0-9_-]{16,}|sk-ant-|sk-proj-|AIza[0-9A-Za-z_-]{30,}|ghp_[A-Za-z0-9]{30,}|github_pat_|AKIA[0-9A-Z]{16}|LTAI[0-9A-Za-z]{12,}|xox[baprs]-)'
…35 行（与基线一致，均为正则本身/文档占位符）
$ git grep -n -I -E '(api[_-]?key|secret|token|passw(or)?d|口令|密钥)\s*[:=]\s*[\x22\x27][^<\x22\x27]{8,}'
（无输出）
```

本轮 diff 单独筛查（`git diff 22db4e8..HEAD` 的新增行按同样三条规则）：**0 命中**。

结论：三条命令的命中与基线完全相同，均为既有文档/正则/占位符，不含真实凭据或本机信息；本轮没有新增命中。**G 项通过。**

---

## 7. 未决问题

无。`Q-S2-3`（删书 UI 入口属 S3）维持上一轮定案。
