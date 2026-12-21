# agent-history · Agent 会话历史与冷启动行为（R1）

> 阶段：S1 设计（Codex） · 2026-12-22
> 需求源：`PROJECT.md §12.31 R1`（用户逐条确认）。
> 本 spec 是 R1 的唯一实现合同。本项不新增任何视觉 token / 色值 / 字体 / 依赖，不出 OpenMotion 稿与截图；§5 只记录「复用既有 token」。

## 0. 硬约束

1. **基准视口 390×844**，360dp 宽沿用既有布局；双主题只经 `T.color.*` / `T.font.*` / `T.space.*` / `T.radius.*` / `T.size.*` 取值。
2. **零新增**：色值、token、字体、依赖、资源文件、SharedPreferences 新文件。不新增表；`agent_session(id=1)` 继续作为当前指针 + profile/model/effort。
3. **不改范围**：`versionCode` / `versionName`、`package`、R8、Gradle、`AndroidManifest.xml`、`app/assets/**`、`docs/**`、`PROJECT.md`、`AGENTS.md`、`ReaderScreen.kt`、`SettingsPage.kt`、`BottomSheet.kt`、`T.kt`、`tokens.xml`。
4. **只改 §8.1 白名单文件**；新测试断言必须在旧代码上失败（红），在新代码上通过（绿）。
5. **不做**：重命名、置顶、删除会话（已记 `PROJECT.md §11` 待办）。
6. **脱敏**：spec / 派单 / 消息 / 提交不含本机绝对路径、用户名、密钥（`AGENTS.md §10`）。

### 0.1 基线现状（行号按 `d0f75c6`）

- `Schema.USER_VERSION = 5`；`agent_run(id, started_at, ended_at, stop, in_tokens, out_tokens, ctx_tokens, tools_json)`；`agent_msg(id, run_id, role, content, tool_json, created_at)`；`agent_session(id=1, session_id, profile_id, model, effort, updated_at)`；`agent_queue`。
- `SessionStore.recent(limit)`（`agent/SessionStore.kt:51`）取全库最近消息，不按会话过滤；`SessionStore.start(runId, at)`（:22）不记会话。
- `AgentPrefs.session()`（`agent/AgentPrefs.kt:289`）在无行时**立刻写库**；`newSession()`（:325）立刻写库；冷启动恢复上次 `agent_session.session_id`。
- `AgentLoop.send()`（`agent/AgentLoop.kt:63`）→ `execute()`（:99）调 `svc.sessionStart(run.id, startedAt)` 与 `ctxb.history()`（无会话参数）。
- `AgentWiring` 持有 `private val prefs = AgentPrefs(appCtx, ds)`；`AgentScreen` 另建 `private val prefs by lazy { AgentPrefs(...) }`（`ui/AgentScreen.kt:63`）——**两个实例**，必须收敛为一个（见 §8.2）。
- `AgentScreen` 顶栏 `topBar`（:294）现有 `[title][statusDot][spacer][newChatBtn]`；`meterSheet` 用 `BottomSheet(this, "这一轮", content) { meterSheet = null }`（:1104）是现成弹层模式。
- `AgentUiState.loadHistory(json, older)`（`ui/AgentUiState.kt:313`）首屏在 `historyLoaded || messages.isNotEmpty()` 时直接返回 0；`newConversation()`（:609）清消息但不重置 `seenHistory/historyLoaded`。

### 0.2 设计定稿（裁决，实现照此）

| # | 裁决 | 理由 |
|---|---|---|
| D1 | 会话归属列放 `agent_run.session_id`（`TEXT NOT NULL DEFAULT 'legacy'`）；`agent_msg` 经 `run_id` 关联，不改表 | 最小迁移，只加一列 |
| D2 | 冷启动（新进程 = 新 `AgentPrefs` 实例）**永远从空白草稿开始**，不读旧 `agent_session.session_id`；`session()` 不写库 | 满足「冷启动空白新会话、不发消息不建记录」 |
| D3 | 当前会话状态为**进程内**三元：未初始化 → 草稿（draft）→ 已落库（active）。`AgentPrefs` 单实例（经 `AgentWiring` retained 跨 Activity recreate）持有，切 tab / 返回不丢 | 进程存活期间保持；进程重启重置 |
| D4 | 只有**首次发送消息**（`AgentLoop.send` 校验通过后、建 `Run` 前）把草稿写入 `agent_session`（`commitDraft`）；建 run 时把 `session_id` 写进 `agent_run` | 「只有发消息才创建记录」 |
| D5 | 会话标题 = 该会话**首条 `role='user'` 消息**：`trim` → 连续空白压成一个空格 → ≤30 字原样，>30 字取前 30 字 + `…`；空则「新对话」 | 可判定、稳定 |
| D6 | 会话列表只列**有消息**的 session，按 `updated_at DESC, session_id DESC` 排；每页 20，`limit/offset` 分页 | 空会话不出现；长列表不卡 |
| D7 | 每会话的模型/思考强度 override 存 `pref` 表键 `agent.sess.model.<sessionId>` / `agent.sess.effort.<sessionId>`（空串 = 无 override），切会话时恢复；`agent_session.model/effort` 仍是当前会话的即时值 | 满足「会话级设置随会话保存/恢复」，且不新增表 |
| D8 | 旧数据全部归 `legacy` 会话（`agent_session.session_id` 不重映射）：旧 `agent_run` 行迁移后 `session_id='legacy'`，历史里出现一条旧会话，消息不丢 | 旧版本只有一个会话，归并即等价 |
| D9 | 历史弹层复用 `BottomSheet(this, "历史", content)`；不改 `BottomSheet.kt`；返回键先关弹层 | 既有模式 |
| D10 | 会话上下文按当前 session 过滤（`recentMessages(limit, sessionId)` / `ContextBuilder.history(limit, sessionId)`），避免串上下文 | 多会话必需 |

## 1. 入口与页面

- **页面**：Agent 对话页 `ui/AgentScreen.kt`（既有 tab），无新页面。
- **入口**：顶栏 `topBar` 在「+ 新对话」左侧新增文字按钮「历史」（`contentDescription = "历史"`）。
- **弹层**：`BottomSheet("历史")`，会话列表 + 分页加载更多；点遮罩 / 下滑 / 返回键关闭。
- **返回栈**：`registerBack()` 的 `LEVEL_OVERLAY` 里，`activeConfirm` 之后、`meterSheet` 之前（或并列）增加 `historySheet?.isOpen == true → dismiss(); true`。
- **「+ 新对话」**：切到空白草稿（不落库）；旧会话仍在历史里。
- **点历史项**：成为当前会话（指针持久化到 `agent_session`），关闭弹层，加载该会话消息并显示；可继续对话。
- **冷启动**：进程冷启动后首次进 agent tab → 空白草稿（`session()` 返回新 sessionId，不写库）。

## 2. 结构

### 2.1 数据模型（schema v6，幂等）

- `Schema.USER_VERSION = 6`；新增 `Schema.DDL_V6 = listOf("CREATE INDEX IF NOT EXISTS idx_run_session ON agent_run(session_id, started_at)")`。
- `Migration.migrateV6InTx(db)`：
  1. `PRAGMA table_info(agent_run)` 检查 `session_id` 列，不存在才 `ALTER TABLE agent_run ADD COLUMN session_id TEXT NOT NULL DEFAULT 'legacy'`；
  2. `UPDATE agent_run SET session_id='legacy' WHERE session_id IS NULL OR session_id=''`；
  3. 建 `idx_run_session`（`Schema.DDL_V6.forEach`）。
  连跑两次结构与行数不变。
- `Migration.migrateTo(db, from)` 末尾追加 `if (from < 6) migrateV6InTx(db)`。
- 新库（0 → 6）走 `migrateV2InTx … migrateV6InTx`，同样带该列。

### 2.2 `SessionStore`（`agent/SessionStore.kt`）

```kotlin
data class SessionSummary(val sessionId: String, val title: String, val updatedAt: Long, val count: Int)

fun start(runId: String, at: Long, sessionId: String = "legacy")   // INSERT agent_run(id, started_at, session_id)
fun recent(limit: Int, sessionId: String? = null): String          // 原 JSON 形状 {"messages":[{role,content,tool,created_at}]}
fun sessions(limit: Int, offset: Int): String                      // {"sessions":[{"sessionId","title","updatedAt","count"}],"total":N}
```

- `recent(limit, sessionId)`：`sessionId == null` 保持旧行为（全库，兼容）；非空时
  `SELECT m.role,m.content,m.tool_json,m.created_at FROM agent_msg m JOIN agent_run r ON m.run_id=r.id WHERE r.session_id=? ORDER BY m.id DESC LIMIT ?`，结果反转升序返回（同旧）。
- `sessions(limit, offset)`：
  - `limit` 夹到 `1..100`，`offset >= 0`；
  - 聚合：`SELECT r.session_id, (SELECT m2.content FROM agent_msg m2 JOIN agent_run r2 ON m2.run_id=r2.id WHERE r2.session_id=r.session_id AND m2.role='user' ORDER BY m2.id ASC LIMIT 1) AS first_user, MAX(m.created_at) AS updated_at, COUNT(m.id) AS cnt FROM agent_run r JOIN agent_msg m ON m.run_id=r.id GROUP BY r.session_id ORDER BY updated_at DESC, r.session_id DESC LIMIT ? OFFSET ?`；
  - `total = SELECT COUNT(*) FROM (SELECT r.session_id FROM agent_run r JOIN agent_msg m ON m.run_id=r.id GROUP BY r.session_id)`；
  - `title = sessionTitle(first_user)`（顶层 `internal fun`，D5 规则）。

### 2.3 `AgentPrefs`（`agent/AgentPrefs.kt`）

进程内状态（不落库）：`private class Cur(val state: SessionState, val draft: Boolean)`，`@Volatile private var cur: Cur? = null`，变更加锁（`synchronized(lock)`）。

```kotlin
fun session(): SessionState            // cur 为空 / profile 变了 → 生成新草稿（不写库）；否则返回 cur.state（归一化）
fun currentSessionId(): String = session().sessionId
fun isDraft(): Boolean                 // cur?.draft == true
fun newSession(): SessionState         // cur = Cur(fresh(activeProfile().id), draft = true)（不写库）
fun commitDraft(): SessionState        // draft → 写 agent_session + 写 override 键，cur.draft=false；非 draft 原样返回
fun openSession(sessionId: String): SessionState   // 读该会话 override 键，写 agent_session 指针，cur = Cur(..., draft=false)
fun resetSession()                     // cur = null（C1 清数据后回冷启动语义）
fun sessionModel(sessionId: String = currentSessionId()): String?   // 当前会话读 cur；其它会话读 override 键
fun sessionEffort(sessionId: String = currentSessionId()): String?
fun setSessionModel(model: String?): SessionState      // draft → 只改内存；active → 写 agent_session + override 键
fun setSessionEffort(effort: String?): SessionState    // 同上
fun clearSessionOverrides(): SessionState              // 同上，清空两项
```

- `session()`：`cur == null` → 草稿；`cur.state.profileId != activeProfile().id` → 换新草稿；否则返回 `normSession(cur.state)`（不再读 `agent_session` 行）。
- 草稿 = `SessionState(newSessionId(), activeProfile().id, null, null)`，`newSessionId()` 仍为 `"s" + uuid32`。
- `commitDraft()`：`cur.draft == true` 时 `store.putSession(state)` 并把 `modelOverride/effortOverride` 写入 `agent.sess.model.<id>` / `agent.sess.effort.<id>`（空 = `""`）；然后 `cur = Cur(state, false)`。
- `openSession(id)`：`m = textOrNull("agent.sess.model.$id")`、`e = textOrNull("agent.sess.effort.$id")`（空串 → null；`effort` 经 `EffortLevel.parse` 归一），`s = normSession(SessionState(id, activeProfile().id, m, e))`，`store.putSession(s)`，`cur = Cur(s, false)`。
- `setSessionModel/Effort/clearSessionOverrides` 在 `cur.draft == false` 时同步写 `store.putSession` 与 override 键；`cur.draft == true` 时只改内存。
- `getSession()/putSession()` 保留；`agent_session(id=1)` 仍是「当前指针」。
- `sessionModel(sessionId)`：`sessionId == currentSessionId()` 时返回 `session().modelOverride`；否则读 `agent.sess.model.<sessionId>` 键（空 → null）。

### 2.4 `AgentServices` / `AgentServicesImpl`（接口只增默认实现，测试桩可不改）

```kotlin
interface AgentServices {
    fun sessionStart(runId: String, at: Long)
    fun sessionStart(runId: String, at: Long, sessionId: String?) = sessionStart(runId, at)
    fun recentMessages(limit: Int): String
    fun recentMessages(limit: Int, sessionId: String?): String = recentMessages(limit)
    fun historySessions(limit: Int, offset: Int): String = "{\"sessions\":[],\"total\":0}"
    // …其余不动
}
```

`AgentServicesImpl` 覆盖三个新方法：`sessionStart(runId, at, sessionId) = session.start(runId, at, sessionId ?: "legacy")`；`recentMessages(limit, sessionId) = session.recent(limit, sessionId)`；`historySessions(limit, offset) = session.sessions(limit, offset)`。

### 2.5 `AgentLoop` / `ContextBuilder`

- `AgentLoop.Run` 增加 `val sessionId: String`。
- `AgentLoop.send()`：所有校验（busy / configured / 空输入 / 截断）通过后，`val sess = prefs.commitDraft()`；`Run(..., sessionId = sess.sessionId)`；模型/强度取 `prefs.effectiveModel(sess.sessionId)` / `prefs.effectiveEffort(sess.sessionId)`。
- `AgentLoop.execute()`：`svc.sessionStart(run.id, startedAt, run.sessionId)`；`val turns = ArrayList(ctxb.history(40, run.sessionId))`。
- `ContextBuilder.history(limit: Int = 40, sessionId: String? = null)`：`sessionId != null` 用 `svc.recentMessages(limit, sessionId)`，否则 `svc.recentMessages(limit)`；其余逻辑不变。

### 2.6 `AgentWiring` / `AgentScreen` / `AgentUiState`

- `AgentWiring`：`private val prefs` 改为 `val prefs: AgentPrefs`（唯一实例）；`history(limit)` 改为 `svc.recentMessages(limit, prefs.currentSessionId())`；新增 `fun historySessions(limit: Int, offset: Int): String`（异常回 `{"sessions":[],"total":0}`）。
- `AgentScreen`：`private val prefs by lazy { wiring.prefs }`（删掉自建实例）；顶栏新增 `historyBtn`；新增 `historySheet: BottomSheet?`、`historyItems: List<HistoryItem>`、`historyTotal: Int`、`historyOffset: Int`、`historyLoading: Boolean`、`historyGen: Int`、`HISTORY_PAGE = 20`；新增 `openHistorySheet()`、`loadHistorySessions(reset: Boolean)`、`renderHistoryList()`、`openHistorySession(sessionId)`；`onDetachedFromWindow` / `resetAll` 里 dismiss `historySheet` 并 `historyGen++`；`registerBack` 关弹层。
- `AgentUiState`（`ui/AgentUiState.kt`，纯 Kotlin）：新增
  ```kotlin
  data class HistoryItem(val sessionId: String, val title: String, val updatedAt: Long, val count: Int)
  fun parseHistorySessions(json: String): List<HistoryItem>
  fun historyTime(ts: Long, now: Long): String
  fun resetForHistory(): Boolean   // busy → false；否则清 messages/seenHistory/historyLoaded=false/historyEmpty=true/meter/degraded/error/streaming/runId/stopRequested，rowsGen++，true
  ```

## 3. 交互与状态

### 3.1 冷启动 / 草稿状态机

| 状态 | 触发 | 结果 |
|---|---|---|
| 新进程（`cur == null`） | 首次 `session()` | 生成草稿（不写库）；`count(agent_session)` 不变；历史无新条目 |
| 草稿 | 切 tab / 进设置 / 书架 / 阅读器再回 | 同一 `AgentPrefs` 实例 → 同一草稿 sessionId，不落库 |
| 草稿 | 改模型 / 思考强度 | 只改内存草稿；不写库 |
| 草稿 | 点「+ 新对话」 | `prefs.newSession()` 新草稿 + 清队列；旧草稿（未发送）丢弃，不进历史 |
| 草稿 | 首次发送成功（`AgentLoop.send` 校验通过） | `commitDraft()` 写 `agent_session`；`agent_run.session_id = 草稿 id`；历史出现该会话 |
| 草稿 | 发送失败（`E_BUSY` / 未配置 / 空输入） | 不 commit，仍是草稿 |
| 已落库 active | 切 tab 再回 | 保持当前会话（`cur` 保留） |
| 已落库 active | 点「+ 新对话」 | 新草稿；旧会话仍在历史 |

### 3.2 历史弹层

1. 点「历史」→ `openHistorySheet()`：新建 `BottomSheet(this, "历史", content) { historySheet = null }`，`show()`，异步 `wiring.historySessions(20, 0)`；返回后 `renderHistoryList()`。
2. 列表行：上行标题（`T.font.body` / `T.color.ink`，单行省略），下行 `historyTime(updatedAt, now)`（`T.font.micro` / `T.color.ink3`）；整行可点，`minHeight = c.dp(T.size.touch)`。
3. 分页：首屏 20；若 `items.size < total` 底部显示「加载更多」行，点它 `wiring.historySessions(20, items.size)` 追加；加载中显示「正在加载…」；加载失败保持已有列表（首屏失败 → 空态）。
4. 空态：`items.isEmpty() && !loading` → 居中「还没有历史对话」。
5. 点一行：
   - `state.busy` → `toast("先停止这一轮")`，弹层不关、不切换；
   - 否则：`historySheet?.dismiss()`；`historyGen++`；`historyPage = 1`；`loadingHistory = false`；`val s = prefs.openSession(sessionId)`；`state.applySession(s, prefs.effectiveModel(s.sessionId), prefs.effectiveEffort(s.sessionId))`；`state.resetForHistory()`；清 `expandedRuns/collapsedRuns/expandedSteps`；`followBottom = true`；`renderAll()`；`loadHistory(1, older = false)`；`scrollToBottom()`。
6. 旧消息分页：既有 `listView` 顶部 `loadHistory(page + 1, older = true)` 走 `wiring.history(page * 30)`（已按当前会话过滤），不改。
7. 关闭：遮罩点击 / 下滑 / 返回键 / `onDetachedFromWindow` / `resetAll` → `historySheet?.dismiss()`，`historyGen++`（丢弃在途结果）。
8. 每次打开弹层都从 offset 0 重新拉取（刚发完的消息立即可见）。

### 3.3 「+ 新对话」

`newConversation()` 既有流程保留（busy → toast「先停止这一轮」；`prefs.newSession()`；`prefs.clearQueue()`；`state.applySession(...)`；`state.newConversation()`；清展开集；`renderAll()`；`clearComposer()`），额外：`historyPage = 1`、`historyGen++`、`loadingHistory = false`。

## 4. 文案

| 位置 | 文案 |
|---|---|
| 顶栏按钮 | `历史`（`contentDescription = "历史"`） |
| 弹层标题 | `历史` |
| 列表空态 | `还没有历史对话` |
| 加载更多 | `加载更多` |
| 加载中 | `正在加载…` |
| 会话标题为空 | `新对话` |
| 标题截断 | 前 30 字 + `…`（单行，连续空白压成一个空格） |
| 时间 | 当天 `HH:mm`；昨天 `昨天 HH:mm`；同年 `MM-dd`；更早 `yyyy-MM-dd`（`Locale.US` 补零） |
| busy 点历史项 | `先停止这一轮`（复用既有文案） |

## 5. 视觉（只引用既有 token）

- **历史按钮**：与「+ 新对话」同款胶囊，位于其左侧，`marginEnd = c.dp(T.space.s)`；`applyFont(T.font.caption, T.color.ink2)`；`padding` 横向 `T.space.m`、纵向 `T.space.s`；背景 `rounded(c.color(T.color.surface2), c.dp(T.radius.pill).toFloat())`；`gravity = Gravity.CENTER`。
- **弹层**：`BottomSheet` 自带 surface / 上圆角 / grabber / 标题 / 遮罩 / 动效（`T.motion.sheet`），不改。
- **列表行**：标题 `T.font.body` + `T.color.ink`，时间 `T.font.micro` + `T.color.ink3`；行内边距 `T.space.s`（纵向）/ `T.space.xs`（横向）；`minHeight = T.size.touch`；无新分隔线（靠行距）。
- **空态**：`T.font.caption` + `T.color.ink3`，居中，内边距 `T.space.xl`。
- **加载更多 / 正在加载**：`T.font.caption` + `T.color.accent`（加载中 `T.color.ink3`），居中，`minHeight = T.size.touch`。
- 深浅色随 `T.color.*` 自动切换；无新增色值/圆角/字体/动效。

## 6. 空态 / 异常 / 边缘

1. **零历史**（全新安装或只有草稿）：弹层显示「还没有历史对话」；`total = 0`。
2. **旧数据**：v5 升级 v6 后，旧 `agent_run` 全部 `session_id='legacy'`；历史出现 1 条旧会话，标题取旧消息首条 user；点开可看全部旧消息并继续对话（新 run 也写 `legacy`）。
3. **无 user 消息的会话**（仅 assistant/tool）：标题「新对话」。
4. **标题超长 / 含换行**：空白压成单空格，截 30 字 + `…`。
5. **长列表**：每页 20，`limit` 夹 `1..100`；「加载更多」追加，不重复、不跳。
6. **流式中（busy）**：可打开弹层；点历史项 → toast「先停止这一轮」，不切换、不关闭。
7. **加载失败**：首屏失败显示空态；追加失败保持已有列表；不崩溃、不弹错。
8. **弹层打开时离开页面 / 清空数据**：`onDetachedFromWindow`、`resetAll` 关闭弹层并 `historyGen++`。
9. **`DataStore == null`**（测试 / 未就绪）：`session()` 返回草稿不崩；`historySessions` 回 `{"sessions":[],"total":0}`；`history(limit)` 回 `{"messages":[]}`。
10. **切换模型配置**：`session()` 检测 `profileId` 变化 → 新草稿；旧会话仍在历史，打开时以当前 active profile 记录指针、恢复该会话 override 键。
11. **`updated_at` 相同**：`session_id DESC` 兜底，顺序确定。
12. **时钟偏差**（未来时间戳）：按 `historyTime` 规则落到日期分支，不崩。
13. **消息超过 30 条**：点开旧会话首屏加载最新 30 条（`T.size.historyPage`），上滑加载更早（既有机制，按会话过滤）。

## 7. 验收标准（可判定）

- **A1** 新 `AgentPrefs` 实例上 `session()` 返回 `s` 开头 id，`agent_session` 行数仍为 0，`historySessions` 的 `total == 0`。
- **A2** 同一实例连续两次 `session()` 返回同一 id；`newSession()` 返回不同 id 且 `count(agent_session)` 仍为 0；`isDraft() == true`。
- **A3** `commitDraft()` 后 `count(agent_session) == 1`，行内 `session_id == 草稿 id`，`isDraft() == false`。
- **A4** `AgentLoop.send()` 成功后：`agent_run` 该行 `session_id == 当前会话 id`；`historySessions` 出现该会话且 `title` 等于首条 user 消息按 D5 规则的结果；再次 `send()` 追加到同一会话，不新建会话。
- **A5** 两个会话各有消息时，`recent(limit, sidA)` 只返回 A 的消息；`recent(limit)`（无参）仍返回全库最近消息（兼容）。
- **A6** `historySessions` 只列有消息的 session；按 `updated_at DESC, session_id DESC`；`limit/offset` 分页正确；`total` 等于有消息的 session 数；`title` 超 30 字以 `…` 结尾，空标题为「新对话」。
- **A7** v5 库（有 `agent_run`/`agent_msg` 旧行）升级到 v6 后：`user_version == 6`；旧 `agent_run.session_id == 'legacy'`；`historySessions` 含一条 `sessionId == "legacy"`；旧消息内容不变；`migrateV6InTx` 连跑两次幂等。
- **A8** `openSession(id)` 后 `agent_session.session_id == id`；`sessionModel/effort` 恢复该会话的 override（无则 null，跟随 profile 默认）；`newSession()` 后 `isDraft() == true`。
- **A9** `historyTime`：同天 `HH:mm`、昨天 `昨天 HH:mm`、同年 `MM-dd`、更早 `yyyy-MM-dd`。
- **A10** `AgentUiState.resetForHistory()`：非 busy 时清空消息/`seenHistory`/`historyLoaded=false`/`historyEmpty=true`/仪表/降级/错误，随后 `loadHistory(json, older=false)` 能重新加载；busy 时返回 false 且不动状态。
- **A11** `AgentScreen` 顶栏存在 `contentDescription == "历史"` 的按钮；点它打开 `BottomSheet` 标题「历史」；空列表显示「还没有历史对话」。
- **A12** `AgentScreen` 的 `prefs` 与 `AgentWiring.prefs` 是同一实例（`prefs === wiring.prefs`）。
- **A13** 既有 334 例（含最小更新后的版本断言）全绿；新增 `AgentHistoryTest` 全绿；`node --check` 不适用（未改 assets）。

## 8. 影响面

### 8.1 白名单文件（唯一允许改动）

| 文件 | 改动 |
|---|---|
| `app/src/com/orangefish/lilcount/Schema.kt` | `USER_VERSION = 6`；`DDL_V6` |
| `app/src/com/orangefish/lilcount/Migration.kt` | `migrateV6InTx`；`migrateTo` 追加 `from < 6` |
| `app/src/com/orangefish/lilcount/agent/SessionStore.kt` | `start(+sessionId)`、`recent(limit, sessionId?)`、`sessions(limit, offset)`、`SessionSummary`、`sessionTitle` |
| `app/src/com/orangefish/lilcount/agent/AgentPrefs.kt` | `cur` 草稿/active 状态机；`session/newSession/commitDraft/openSession/resetSession/isDraft`；override 键读写；`sessionModel/sessionEffort/setSessionModel/setSessionEffort/clearSessionOverrides` 适配 |
| `app/src/com/orangefish/lilcount/agent/AgentServices.kt` | 新增 3 个默认实现方法（`sessionStart` 3 参、`recentMessages` 2 参、`historySessions`） |
| `app/src/com/orangefish/lilcount/agent/AgentServicesImpl.kt` | 覆盖上述 3 个方法 |
| `app/src/com/orangefish/lilcount/agent/AgentLoop.kt` | `Run.sessionId`；`send` 里 `commitDraft`；`execute` 传 sessionId |
| `app/src/com/orangefish/lilcount/agent/ContextBuilder.kt` | `history(limit, sessionId?)` |
| `app/src/com/orangefish/lilcount/agent/AgentWiring.kt` | `val prefs`；`history` 按当前会话；`historySessions` |
| `app/src/com/orangefish/lilcount/ui/AgentScreen.kt` | `prefs = wiring.prefs`；历史按钮；历史弹层与分页；`openHistorySession`；返回栈/清理 |
| `app/src/com/orangefish/lilcount/ui/AgentUiState.kt` | `HistoryItem`、`parseHistorySessions`、`historyTime`、`resetForHistory` |
| `app/src/test/java/com/orangefish/lilcount/AgentHistoryTest.kt` | 新增（见 §8.4） |
| 既有测试最小更新 | `SessionQueueStoreTest.kt`、`AgentPrefsV5Test.kt`、`AgentLoopCoreTest.kt`、`MigrationV5Test.kt`、`S2MigrationV2Test.kt`、`S2ReconcileTest.kt`、`S3ReaderTest.kt`、`S4MemoryV4Test.kt`（版本断言 5→6；草稿语义相关断言按 §8.5） |

**不碰**：`ReaderScreen.kt`、`SettingsPage.kt`、`BottomSheet.kt`、`T.kt`、`tokens.xml`、Gradle、`AndroidManifest.xml`、`app/assets/**`、`docs/**`、`PROJECT.md`、版本号、包名、`ClearDataOps`。

### 8.2 接缝与 wiring（谁写）

- **唯一 wiring 点**：`AgentWiring` 持唯一 `AgentPrefs` 实例并暴露 `val prefs`；`AgentScreen` 改用它，不再自建。
- **桥**：`AgentWiring.history(limit)`（当前会话）、`AgentWiring.historySessions(limit, offset)`；`AgentScreen` 经 `wiring` 取数据，经 `wiring.prefs` 改会话状态。
- **发送接缝**：`AgentLoop.send` → `prefs.commitDraft()` → `Run.sessionId` → `svc.sessionStart(run.id, at, sessionId)` → `ctxb.history(40, sessionId)`。
- **接口兼容**：`AgentServices` 新方法带默认实现，既有测试桩（`S2AgentLoopTest`、`S2ContextTest`、`S4KbHybridTest`）无需改动。

### 8.3 性能

- 会话列表聚合单条 SQL + 索引 `idx_run_session(session_id, started_at)`；每页 20，`LIMIT/OFFSET`。
- 弹层列表只建当前页行（≤20 行/页），滚动交给 `BottomSheet` 内置 `ScrollView`。
- 消息仍按会话 `ORDER BY m.id DESC LIMIT n` + 反转，走 `idx_msg_run(run_id, id)`。

### 8.4 新增测试（`AgentHistoryTest.kt`，Robolectric + `SQLiteMode.NATIVE` + `S2TestBase`）

1. v5→v6 迁移：`user_version == 6`、旧 `agent_run.session_id == 'legacy'`、旧消息进 `legacy` 会话、幂等。
2. 冷启动草稿：`session()` 不写 `agent_session`、`historySessions.total == 0`；`newSession()` 新 id 仍不写。
3. 草稿跨调用保持 + `commitDraft()` 落库 + `historySessions` 出现且标题为 D5 规则。
4. `historySessions` 排序（`updated_at DESC, session_id DESC`）、只列有消息的会话、分页 `limit/offset`、`total`、标题截断 30 + `…`、空标题「新对话」。
5. `recent(limit, sessionId)` 过滤；`recent(limit)` 兼容全库。
6. `openSession` 恢复指针与 override；`setSessionModel/Effort` 在草稿上不落库、在 active 上落库。
7. `historyTime` 四分支；`parseHistorySessions` 解析与容错。
8. `resetForHistory()`：busy 返回 false；非 busy 清状态并可重新 `loadHistory`。
9. `AgentScreen` 与 `AgentWiring` 共享同一 `prefs` 实例（`prefs === wiring.prefs`）；顶栏存在 `contentDescription="历史"` 按钮（可用 `AgentScreen` 挂载 + 遍历 View 或 Robolectric 断言）。

### 8.5 既有测试最小更新说明

- **版本 5 → 6**：`MigrationV5Test`、`S2MigrationV2Test`、`S2ReconcileTest`、`S3ReaderTest`、`S4MemoryV4Test` 中 `userVersion == 5` / `Schema.USER_VERSION == 5` 改为 6；`MigrationV5Test.schema()` 比较排除 `agent_run`（v6 新增列）与 `idx_run_session`（v6 新增索引），并加断言 `agent_run` 含 `session_id`。
- **单实例 prefs 语义**：`AgentLoopCoreTest.requestUsesSessionModelAndOverrideChangesImmediately` 通过 `runLoop` 内新建 `AgentPrefs` 来模拟同进程，与 D2/D3/D7（新实例 = 冷启动草稿；草稿 override 只改内存）冲突；最小更新为给 `runLoop` 增加可选 `ap: AgentPrefs = AgentPrefs(appCtx, ds)` 参数，该用例传入已设置 override 的同一 `ap`（模拟 `AgentWiring` 唯一实例），其余用例不变。
- **草稿语义**：`SessionQueueStoreTest.sessionSingleRowNullOverridesRestartAndNewSession` 改为：`ap.session()` 后 `count(agent_session) == 0`；`ap.commitDraft()` 后 `== 1`；其余不变。`AgentPrefsV5Test.sessionOverridesFallbackRestartAndProfileReset` 改为：首行 `val s0 = ap.commitDraft()`；重启后 `re.effectiveModel(s0.sessionId)` / `re.effectiveEffort(s0.sessionId)` 断言 override；`re.effectiveModel()`（新草稿）断言等于 profile 默认。
- 其余测试不改；`S2AgentLoopTest` / `S2ContextTest` / `S4KbHybridTest` 桩因默认实现保持编译通过。

### 8.6 改动上限

生产新增 ≤ 300 行 / 删除 ≤ 80 行；含测试新增 ≤ 500 行；超限逐项解释或先 escalation。
