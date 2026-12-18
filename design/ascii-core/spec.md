# S1 设计 · ascii-core（D3 非视觉核心）

> 任务：`t-20261218-core`（D3）。需求源：`PROJECT.md §12.27` D/E/F#4–#7。
> 拆分与所有权：`docs/agent/split/20261218-ascii-redesign.md` D3。
> 本文只覆盖数据 / 协议 / 持久化 / 状态机；PromptBar、QueueCards、ThoughtLine 的视觉与绘制归 D5 / D4。
> 实现约束：最小改动，复用现有 `AgentPrefs` / `SessionStore` / `AgentLoop` / 三协议 Provider；不新增 Gradle 依赖。

## 0. 硬约束与假设

1. 只改 §8.1 列出的文件（含协调者裁决归 D3 的 `Schema.kt` / `Migration.kt` v5 迁移）；新增文件全部在 `app/src/com/orangefish/lilcount/agent/`。
2. 不改 `versionCode/versionName/package`、`AndroidManifest.xml`、Gradle、`MainActivity.java`、`AgentWiring.kt`、`AgentServices*.kt`、`LibraryStore.kt`、`app.js`。
3. API Key 只存 `SharedPreferences("agent")`；任何新 JSON / 日志 / 消息 / 单测输出不得出现明文 key（沿用 `AgentProfile.toString()` 掩码）。
4. 旧数据不删、不改语义：`profiles` JSON 缺字段按默认值读；`agent_run` / `agent_msg` 结构不动；旧 `key.<id>` / `baseUrl.<id>` / `proto.<id>` 保留。
5. 假设：当前仍是“单活跃会话”模型（`agent_msg` 全局历史、`newConversation()` 清空内存）；本设计只新增“当前会话的模型 / 档位 override”单行状态，不引多会话列表。
6. 假设：`AgentPrefs` 与 `AgentLoop` 拿到的 `DataStore` 指向同一实例（`DataStore.agentHost()`），都读写同一张 `agent_session` 行。
7. 假设：`newConversation()` 只重置会话模型 / 档位，不清空尚未发出的队列；重启后队列不自动发送（见 §6）。
8. 假设：五档到协议的取值是设计默认值（§3.2），不需要用户选协议；不支持的厂商直接不发思考字段。
9. 本设计不需要视觉稿；PromptBar 内弹层 / 卡片外观由 D5 依 D1 token 落视觉，本文只给数据与交互语义。

## 1. 入口与页面

- **设置页 → 模型配置**（`SettingsPage.kt`）：每个配置新增“默认思考强度”；现有“模型”字段改称“默认模型”（存储仍是 `AgentProfile.model`）。入口、弹层结构沿用现有 `BottomSheet("模型配置")`，不新增页面。
- **设置页 agent 卡片**：`模型配置` 行值改为 `<配置名> · <默认模型或"未配置"> · 思考 <档位>`；`contentDescription` 保持 `agent 模型配置`。
- **智能体页 PromptBar（D5 绘制）**：模型选择 / 思考强度弹层只读写当前会话状态；无缓存时给出“拉取模型”。
- **智能体页输入框（D5 绘制）**：`/` 命令补全与 `@` 书列表只消费本 spec 的数据接口；发送、停止、排队卡片交互全部经 §8.3 的 `AgentScreen` 公开方法，不直接碰存储。
- **不新增页面 / 不碰 D2 的顶栏与 D1 的视觉 token**。

## 2. 结构与数据模型

### 2.1 配置级默认（`AgentProfile`）

```kotlin
data class AgentProfile(
    val id: String, val name: String, val proto: String, val baseUrl: String,
    val key: String, val model: String, val ctxWindow: Int,
    val defaultEffort: String = EffortLevel.DEFAULT.key   // 新增，末尾带默认值保持调用兼容
)
```

- `model` 即该配置的**默认模型**（新会话使用）；不另设 `defaultModel` 字段，避免同一配置出现两个“模型”。
- `defaultEffort` 存稳定 key：`low|medium|high|xhigh|max`；缺省 / 非法 → `medium`。
- `parseProfiles` 读 `o.optString("defaultEffort", "medium")` 并规范化；`writeProfiles` 写回。**旧 `profiles` JSON 无需重写**：读时缺省即 `medium`，下次保存自然补齐（幂等）。
- `ensureMigrated` 重建 3 个基础 profile、`addProfile`、`saveProvider` 新建 profile 时写 `defaultEffort = "medium"`。
- `saveProfile`：`p.defaultEffort` 非法时沿用 `old.defaultEffort`（无则 `medium`）。

### 2.2 会话级状态（新表 `agent_session`，单行；模型 / 档位为 nullable override）

```sql
CREATE TABLE IF NOT EXISTS agent_session (
  id         INTEGER PRIMARY KEY CHECK (id = 1),
  session_id TEXT    NOT NULL,
  profile_id TEXT    NOT NULL,
  model      TEXT,              -- NULL = 跟随当前配置默认模型
  effort     TEXT,              -- NULL = 跟随当前配置默认档位（low|medium|high|xhigh|max）
  updated_at INTEGER NOT NULL
)
```

- `data class SessionState(val sessionId: String, val profileId: String, val modelOverride: String?, val effortOverride: String?)`（public）；`effortOverride` 为 §3.1 `EffortLevel.key`，null 表示未覆盖。
- **语义（协调者 2026-12-19 裁决）**：会话级只存 override；未设置（null）一律跟随当前配置默认值（`activeProfile().model` / `activeProfile().defaultEffort`）。输入框展示用 `override ?: 默认值` 解析；「新会话回默认」靠 override=null 实现。
- 读取规则（`AgentPrefs.session()`）：
  1. 无行 → 建行 `sessionId = "s" + 32位UUID`、`profileId = active.id`、`model = NULL`、`effort = NULL`，写回。
  2. `row.profileId != active.id`（当前配置已切换）→ 换新 `sessionId`、`profileId = active.id`、override 全部置 NULL，写回。
  3. `row.model` 非空但为空白 → 规范化为 NULL；`row.effort` 非空但不在五档 → 规范化为 NULL（视为未覆盖，不报错）。
  4. DB 未就绪（`ds == null` / `withDb` 返回 null）→ 只在内存返回计算结果（新 `sessionId` + null override），不崩、不写。
- 读接口（均以 `sessionId` 参数定位；默认参数 = 当前会话 id）：
  - `currentSessionId(): String`（无行时按规则 1 产生并持久化）。
  - `sessionModel(sessionId: String = currentSessionId()): String?` —— 返回 override，未设置为 **null**。
  - `sessionEffort(sessionId: String = currentSessionId()): String?` —— 返回 override key，未设置为 **null**。
  - 便捷解析：`effectiveModel(sessionId: String = currentSessionId()): String` = `sessionModel(sessionId)?.takeIf { it.isNotBlank() } ?: activeProfile().model`；`effectiveEffort(sessionId: String = currentSessionId()): String` = `sessionEffort(sessionId)?.takeIf { EffortLevel.parse(it) != null } ?: activeProfile().defaultEffort.key`。
  - `defaultModel(): String` = `activeProfile().model`；`defaultEffort(): String` = `activeProfile().defaultEffort`（key）。
- 写接口：
  - `setSessionModel(model: String?): SessionState` —— `null` 清除 override（跟随默认）；非空 trim 后写入 override；空白串等同清除。
  - `setSessionEffort(effort: String?): SessionState` —— `null` 清除 override；合法 key 写入；非法值忽略（保持原值）。
  - `clearSessionOverrides()` / `newSession(): SessionState` —— 新 `sessionId` + 两个 override 置 NULL。
- 默认值变更：`AgentProfile` 默认模型 / 默认档位改动后，**未 override（null）的会话立即跟随新默认**；已 override 的会话保持自己的值。
- **请求如何使用**：`AgentLoop.send()` 开始时快照一次 `effectiveModel()` 与 `effectiveEffort()`，本轮所有轮次使用该 `model` 与 `effort`（中途改输入框不影响已开始的一轮）。

### 2.3 排队（新表 `agent_queue`）

```sql
CREATE TABLE IF NOT EXISTS agent_queue (
  id         INTEGER PRIMARY KEY AUTOINCREMENT,
  text       TEXT    NOT NULL,
  created_at INTEGER NOT NULL
)
```

- `data class QueuedMessage(val id: String, val text: String, val createdAt: Long)`（public；`id = "q" + 数据库自增 id`，与 D5 `QueueCardsView.Listener` 的 `id: String` 对齐）。
- 规则：`text.trim()` 为空不入队；按 `id ASC` 顺序发送；仅当该条**真正被 `AgentLoop.send` 接受并返回 runId** 后才 `DELETE`（发送失败保留原行，不丢消息）。
- 未发出前一直留在表里：切页、切 tab、杀进程重启后 `queue(): List<QueuedMessage>` 仍返回原顺序。

### 2.4 迁移（幂等）

- `Schema.USER_VERSION`: `4 → 5`；新增 `Schema.DDL_V5 = listOf(agent_session, agent_queue 的 CREATE TABLE)`；`Migration.migrateV5InTx(db)` 逐条 `execSQL`；`Migration.migrateTo` 末尾加 `if (from < 5) migrateV5InTx(db)`。
- 全部 `CREATE TABLE IF NOT EXISTS`，连跑两次结构 / 行数不变；`uv<5` 的旧库就地补表，不动旧表。
- `agent_session` / `agent_queue` **不加入** `Schema.TABLES`（模型 `sql` 工具不可见）。
- 现有断言 `Schema.USER_VERSION == 4` 的两个测试（`S4MemoryV4Test`、`S2MigrationV2Test`）改期望为 5；`migrateTo(db, 3)` 等幂等用例保持通过。
- 迁移必测：① v4 旧库（含 `ledger` / `pref` / `agent_msg` / `agent_run` / `memory` 等旧行）升 v5 后旧表结构与行数据逐行不变；② `migrateV5InTx` 在 v5 库上连跑两次不抛错、行数不变；③ 新库 0→5 建两张新表；④ 两表不在 `Schema.TABLES`。

### 2.5 模型缓存（复用既有 `models.<profileId>`）

既有格式：`{"at":<ms>,"models":[{"id":"…","ctx":0}],"truncated":false}`，由 `AgentPrefs.modelsCache(profileId)` / `putModelsCache` 存取。

```kotlin
data class CachedModel(val id: String, val ctx: Int)   // D5 可 typealias ModelOption = CachedModel
fun AgentPrefs.cachedModels(profileId: String = activeProfile().id): List<CachedModel>
fun AgentPrefs.pullModels(profileId: String = activeProfile().id, cancel: Cancel? = null): String
```

- `cachedModels(profileId)`：解析失败 / 无缓存 → `emptyList()`；过滤空 id、去重保序。
- `pullModels(profileId, cancel)`：取 `profiles().firstOrNull { it.id == profileId } ?: activeProfile()`，用其 `proto/baseUrl/key` 与 `allowLan()` 调既有 `AgentModels.fetchModels(...)`；若返回 `ok==true`，把 `models` / `truncated` 连同 `at=now` 写回 `putModelsCache(id, …)`；失败**不清旧缓存**，原样返回错误 JSON（`kind/status/message`，无 key）。阻塞，调用方放后台线程。
- 缓存按 `profileId` 隔离：切换生效配置后，`cachedModels()` 读新配置自己的缓存。
- 设置页“拉取模型”按钮继续用既有 `startFetch()`（未动）；PromptBar 的“拉取模型”走 `pullModels(profileId, cancel)`。

## 3. 协议适配（五档思考强度）

### 3.1 档位与取值

```kotlin
enum class EffortLevel(val key: String, val label: String) {
    LOW("low", "低"), MEDIUM("medium", "中"), HIGH("high", "高"),
    XHIGH("xhigh", "极高"), MAX("max", "最大");
    companion object {
        val DEFAULT = MEDIUM
        val ORDER = listOf(LOW, MEDIUM, HIGH, XHIGH, MAX)
        fun parse(s: String?): EffortLevel?    // 大小写 / 空白容忍；非法 → null
        fun keyOr(s: String?, def: String = DEFAULT.key): String
        fun labelOf(key: String): String        // 非法 → "中"
    }
}
```

### 3.2 五档映射表（新文件 `agent/Reasoning.kt`）

| 档位 | key | Chat `reasoning_effort` | Responses `reasoning.effort` | Anthropic `thinking.budget_tokens` |
|---|---|---|---|---|
| 低 | `low` | `"low"` | `"low"` | `1024` |
| 中 | `medium` | `"medium"` | `"medium"` | `4096` |
| 高 | `high` | `"high"` | `"high"` | `8192` |
| 极高 | `xhigh` | `"high"` | `"high"` | `16384` |
| 最大 | `max` | `"high"` | `"high"` | `32768` |

- **取舍**：OpenAI 两协议的 `reasoning_effort` 官方枚举只保证 `low/medium/high`，`xhigh/max` 收紧为 `"high"`，避免兼容厂商 400；Anthropic 用预算把五档拉开。
- Anthropic 约束：`budget_tokens ≥ 1024` 且必须 `< max_tokens`。启用 `thinking` 时请求体 `max_tokens = max(configuredMaxTokens, budget + 1024)`（最高档 33792，仅本次请求，不改用户设置），且 `temperature = 1.0`（extended thinking 不允许其它值）。关闭思考时 `max_tokens` / `temperature` 沿用现状。
- Anthropic 流式响应里的 `thinking_delta` / `signature_delta` / `content_block_start.type=="thinking"` 一律忽略，不进正文、不报错（现有 `ProviderAnthropic.onEvent` 只处理 `text_delta` / `input_json_delta`）。

### 3.3 不支持厂商的自动判定（忽略字段、不报错）

```kotlin
object Reasoning {
    fun supported(proto: String, baseUrl: String, model: String): Boolean
    fun chatEffort(key: String): String?           // low/medium/high，非法 null
    fun responsesEffort(key: String): String?      // 同上
    fun anthropicBudget(key: String): Int?         // 1024..32768，非法 null
    fun anthropicMaxTokens(key: String, configured: Int): Int  // max(configured, budget + 1024)
}
```

- `supported` 采用**官方 host 白名单**（host 由 `URL(baseUrl).host` 小写取得，解析失败 → false）：
  - `chat` / `responses`：`api.openai.com`、`*.openai.com`、`*.openai.azure.com`。
  - `anthropic`：`api.anthropic.com`、`*.anthropic.com`。
  - 其它 host（自建 / 聚合 / 任何第三方兼容厂商）→ `false`。
- `supported == false` 时 Provider **完全不写**思考字段（请求体与现状字节一致）；UI 仍可调五档并持久化，不报错。
- `effort` 为空串（旧调用 / 压缩请求 / 未传）→ 不写任何思考字段，保证现有 248 例测试不回归。
- 取舍：宁可漏发也不向未知厂商发其不认识的字段（避免 400）；日后要支持某家，只扩白名单一行。

### 3.4 Provider 改动（三处 `body()`）

- `ChatRequest` 末尾新增带默认值的字段：`val effort: String = ""`、`val baseUrl: String = ""`（不动既有参数顺序）。
- `ProviderChat.body`：`if (req.effort.isNotEmpty() && Reasoning.supported("chat", req.baseUrl, req.model))` → 有值才 `.put("reasoning_effort", …)`。
- `ProviderResponses.body`：同条件 → `.put("reasoning", JSONObject().put("effort", Reasoning.responsesEffort(req.effort)))`。
- `ProviderAnthropic.body`：同条件 → `max_tokens = Reasoning.anthropicMaxTokens(...)`、`temperature = 1.0`、`thinking = {"type":"enabled","budget_tokens": budget}`。
- `AgentLoop` 构造 `ChatRequest` 时：`model = prefs.effectiveModel()`、`effort = prefs.effectiveEffort()`（均在 `send()` 起点快照一次）、`baseUrl = prefs.baseUrl(prefs.provider())`；`compact()` 请求保持 `effort = ""`。

## 4. 交互与状态

### 4.1 设置页：默认模型 / 默认思考强度

- 模型配置弹层编辑区：`editModel` 字段标题改“默认模型”（hint `新会话默认使用`）；新增“默认思考强度” `segmented(EffortLevel.ORDER.map { it.label })`，`loadDraft` 随 profile 载入，保存时通过 `saveProfile` 写 `AgentProfile.defaultEffort`；切换其它配置时重载该配置自己的值。
- 保存后：未 override（null）的会话立即跟随新默认；已 override 的会话保持自己的值。
- 设置页摘要行：`<配置名> · <默认模型或"未配置"> · 思考 <档位 label>`。

### 4.2 会话级切换（PromptBar → 数据）

- 模型弹层列表 = `prefs.cachedModels()`（当前生效配置）；空 → 显示“拉取模型”按钮，触发 `prefs.pullModels(profileId, cancel)`（后台线程，回主线程刷新列表；失败展示 `AgentModels.kindLabel` + message，旧缓存保留）。
- 选模型 → `prefs.setSessionModel(id)` 写入 override → 更新 `AgentUiState.sessionModel`；只影响当前会话，不写配置默认值。
- 选档位 → `prefs.setSessionEffort(level.key)` 写入 override → 更新 `AgentUiState.sessionEffort`；只影响当前会话。
- 弹层展示：模型 = `prefs.effectiveModel()`，档位 = `prefs.effectiveEffort()`（override 为 null 时解析到配置默认）；「回到默认」可调 `setSessionModel(null)` / `setSessionEffort(null)`。
- 冷启动 / 进入智能体页：`AgentScreen.loadSettings()` 回调里追加 `state.applySession(prefs.session(), prefs.effectiveModel(), prefs.effectiveEffort())` 与 `state.setQueue(prefs.queue())`，保证重开同一会话 override 与生效值保持。
- 新对话：`newConversation()` 先 `prefs.newSession()`（override 置 NULL）→ `state.applySession(..., prefs.effectiveModel(), prefs.effectiveEffort())`，再走既有 `state.newConversation()`，界面回到配置默认模型 / 默认档位。

### 4.3 `/` 用户命令（新文件 `agent/UserCmd.kt`，不改 `CmdParser`）

```kotlin
object UserCmd {
    enum class Kind(val cmd: String, val hint: String) {
        LEDGER("查账", "查收支、分类、趋势"),
        SEARCH("搜书", "在知识库书里检索并回答"),
        RECORD("记账", "描述一笔账，生成确认卡")
    }
    data class Parsed(val kind: Kind, val args: String, val raw: String)
    data class Item(val cmd: String, val label: String, val hint: String)   // label = "/查账"
    fun parse(text: String): Parsed?          // 非 "/" 前缀或未知命令 → null（按普通文本发）
    fun validate(text: String): String?       // 给用户看的用法错误；null = 可发送
    fun expand(parsed: Parsed): String        // 实际发给模型的文本
    fun items(): List<Item>                   // 三条，固定顺序：查账、搜书、记账
    fun match(inputAfterSlash: String): List<Item>  // 前缀 / 包含匹配，供 D5 补全
}
```

- 解析：`trim()` 后必须以 ASCII `/` 开头，命令名取 `/` 到首个空白之前；仅识别 `查账` / `搜书` / `记账`，其余 `parse == null`。参数为余下 `trim()` 文本；命令出现在句中不算命令。
- `validate`：`/搜书` 或 `/记账` 无参数 → `"用法：/搜书 <关键词>"` / `"用法：/记账 <内容>"`；`/查账` 无参数允许（默认本月概览）；非命令 → null。
- 语义（`expand` 返回给模型的实际输入，**用户气泡与 `agent_msg` 仍存原文**）：
  - `/查账 <问题>` → `用户通过 /查账 发起查账请求。请用 run 的 sql 只读查询 ledger（可用 v_ledger / v_month / v_cat）后回答，不要修改数据。` 换行 `问题：<问题或"本月收支概览">`。
  - `/搜书 <问题>` → `用户通过 /搜书 发起知识库检索。请用 run 的 book search 检索（必要时 book read 读原文），回答时注明书名与章节。` 换行 `问题：<问题>`；有 `@书名` 时追加 `只检索《书名》。`。
  - `/记账 <描述>` → `用户通过 /记账 记一笔账。请解析下面的描述并调用 run 的 ledger propose 生成确认卡；必须等用户点确认卡才能落库，不要用 sql 直接写。` 换行 `描述：<描述>`。确认卡由既有 `CardRegistry.addLedger` 产生，本设计不新写卡逻辑。
- `AgentLoop` 发送时：请求体里末尾那条 user turn 用 `expand(...)` 文本（仅请求体），`agent_msg` 仍写原文；`/查账` 无参数用默认问题。

### 4.4 `@书名` 引用（新文件 `agent/BookCatalog.kt`）

```kotlin
object BookCatalog {
    data class Ref(val id: String, val title: String, val chapters: Int = 0)   // 对齐 D5 `BookRef(id, title, chapters)`
    data class Citation(val bookId: String, val title: String, val chapter: Int, val snippet: String)
    fun list(ctx: Context): List<Ref>                         // 扫 filesDir/books/*/book.json；id 校验 ^b[0-9a-f]{8,24}$
    fun mentions(text: String, books: List<Ref>): List<Ref>   // "@" 后最长书名匹配；未命中留在原文
    fun stripMentions(text: String, books: List<Ref>): String // 去掉命中的 "@书名" 片段，压缩空白
    fun filter(query: String, books: List<Ref>): List<Ref>    // 标题 / id 包含，最多 20 条
}
fun AgentPrefs.bookRefs(): List<BookCatalog.Ref>              // = BookCatalog.list(ctx)，扫一次即可（D5 弹层用）
fun AgentPrefs.citationSnippets(bookIds: List<String>, query: String, limit: Int = 4): List<BookCatalog.Citation>
fun ContextBuilder.citationBlock(refs: List<BookCatalog.Ref>, hits: List<BookCatalog.Citation>): String
```

- 选中书 → D5 向输入框插入 `@书名 `（保留用户已输入文本）。
- 发送时（`AgentLoop`）：`mentions(raw, books)`；`query = stripMentions(raw, books)`；若 `mentions` 非空且 `query` 非空 → `prefs.citationSnippets(ids, query)` 取 ≤4 条（只读 `book_chunk`，`book_id IN (…)` 且 `text LIKE '%关键词%'`，按 chapter / ord 排序，片段窗口 ≤160 字；多关键词逐个匹配并合并去重）。
- 注入方式：`ContextBuilder.citationBlock()` 返回系统文本（`## 引用书籍` + 书名清单 + `- 《书名》第 N 章：<片段>` + “回答优先引用这些书并注明章节”），由 `AgentLoop` 追加到 `system = ctxb.systemText() + citationBlock + gauge`。**不改 `ContextBuilder.description` / `systemText()`**（既有合同逐字校验）。
- 效果：即使模型不调工具，也已带上指定书目的检索上下文；原始 `@书名` 仍留在用户消息里。

### 4.5 排队状态机（新文件 `agent/QueueEngine.kt`，纯逻辑，无 Android 依赖）

```kotlin
class QueueEngine {
    fun onSendRequested(text: String, busy: Boolean): QueueAction
    fun onStopRequested(busy: Boolean): QueueAction
    fun onInterruptRequested(item: QueuedMessage, busy: Boolean): QueueAction
    fun onRunEnded(stop: String, items: List<QueuedMessage>): QueueAction
    fun onSendRejected()
    companion object { val AUTO_ADVANCE = setOf("done", "truncated", "limit") }
}
sealed interface QueueAction {
    data object None : QueueAction
    data object Enqueue : QueueAction
    data class Send(val text: String, val dequeueId: String?) : QueueAction
    data object Cancel : QueueAction
}
```

状态转移（`interruptId: String?` 与 `paused: Boolean` 为内部状态）：

| 触发 | 条件 | 动作 / 新状态 |
|---|---|---|
| `onSendRequested(text)` | 空文本 | `None` |
| 同上 | `busy == false` | `Send(text, null)` |
| 同上 | `busy == true` | `Enqueue`（AgentScreen 写库） |
| `onStopRequested()` | `busy == false` | `None` |
| 同上 | `busy == true` | `paused = true`；`Cancel` |
| `onInterruptRequested(item)` | `busy == false` | `Send(item.text, item.id)` |
| 同上 | `busy == true` | `interruptId = item.id; paused = false`；`Cancel` |
| `onRunEnded(stop, items)` | `interruptId` 命中的项仍在队列 | 清 flags → `Send(item.text, item.id)`（优先于暂停 / 自动） |
| 同上 | 无命中且 `paused == true` | 清 flags → `None`（队列保留，不自动发） |
| 同上 | 无命中且 `stop ∈ AUTO_ADVANCE` 且队列非空 | 清 flags → `Send(items[0].text, items[0].id)` |
| 同上 | 其它（`cancelled` / `degraded` / `timeout` / `error` / 空队列） | 清 flags → `None` |
| `onSendRejected()` | 发送返回 ERROR | 清 `interruptId` / `paused`，队列行保留 |

- 发送成功（返回 runId）后：`dequeueId != null` → `prefs.removeQueued(dequeueId)`；然后 `state.setQueue(prefs.queue())`。
- 发送失败（`E_BUSY` / `E_SYNTAX` / 其它 ERROR）：不删队列行、toast、队列保留，之后由用户操作或下一轮结束推进。
- 队列项“编辑”与“撤回”：直接读 / 删 `agent_queue`；不参与状态机。

## 5. 文案

| 场景 | 文案 |
|---|---|
| 设置页字段 | `默认模型`（hint `新会话默认使用`）、`默认思考强度` |
| 五档标签 | `低` / `中` / `高` / `极高` / `最大` |
| 设置页摘要 | `<配置名> · <默认模型或"未配置"> · 思考 <档位>` |
| 命令补全 | `/查账` `查收支、分类、趋势`；`/搜书` `在知识库书里检索并回答`；`/记账` `描述一笔账，生成确认卡` |
| 用法错误 | `用法：/搜书 <关键词>`、`用法：/记账 <内容>` |
| 加入队列 | `已加入队列` |
| 停止中 | `正在停止…`；“已停止”由 D4 依 `AgentMessage.stopped` 显示 |
| 拉取模型 | `拉取模型`（D5 文案）；失败按既有 `AgentModels.kindLabel` + message |

**视觉**：本 spec 不新增任何视觉值；模型 / 强度弹层、`@` / `/` 弹层、排队卡片的外观与 token 由 D5 依 `design/ascii-theme/spec.md` 落稿，本 spec 只约束数据与交互结果。

## 6. 空态 / 异常 / 边缘

- **无缓存**：`cachedModels().isEmpty()` → D5 显示“拉取模型”；拉取失败 / 取消保留旧缓存，不清空。
- **fetch 期间切配置**：结果按调用时捕获的 `profileId` 写缓存，不写错配置。
- **DB 未就绪 / local 模式**：`session()` 返回内存计算结果；队列读写返回空 / no-op；界面不崩。
- **旧会话无行**：首次 `session()` 自动建行（override 均 NULL）；`profileId` 不匹配（切了配置）→ 换新 `sessionId` 且 override 置 NULL，不报错。
- **未 override / 非法 effort**（旧数据 / 手改）：`sessionModel/sessionEffort` 返回 `null` 或非法值被规范化为 `null`，`effectiveModel/effectiveEffort` 回落到配置默认（`defaultEffort` 缺省 `medium`），不崩。
- **不支持思考的厂商**：请求体不出现 `reasoning_effort` / `reasoning` / `thinking`，不报错；五档仍可调、仍持久化。
- **Anthropic max_tokens 过小**：启用 thinking 时临时抬到 `budget + 1024`，不因用户 `maxTokens` 小而静默降档（取舍见 §3.2）。
- **`/搜书`、`/记账` 空参数**：拦截并给出用法提示，**不发送、不清输入框**；`/查账` 允许空参数。
- **未知 `/xxx`**：当普通文本发送。
- **`@` 未匹配到书**：原样当文本发送，不注入引用块；重名书全部匹配；`@` 后书名可含空格，按最长书名优先匹配。
- **长输入**：仍按现有 `MAX_INPUT = 8000` 截断**用户原文**；命令展开 / 引用块在截断之后生成，不计入 8000。
- **发送中取消**：`AgentLoop.cancel` 立即 `close()` 当前连接（见 §8.4），不等下一行 SSE；已生成文本保留为当前消息（`AgentMessage.stopped = true`，D4 显示“已停止”），并在 `agent_msg` 补写本轮已产出的助手文本（仅 `stop=="cancelled"` 且本轮有文本时，避免重开丢失）。
- **打断时当前恰好自然结束**：`interruptId` 优先 → 仍先发被打断那条，再按队列顺序。
- **打断目标在结束前被撤回**：`onRunEnded` 找不到该 id → 不自动发送（`None`）。
- **重启后有队列**：队列卡片仍显示（`queue()`）；不自动发送；用户可编辑 / 撤回 / 点“打断并发送”（空闲时等价立即发送）。
- **新对话时有队列**：`newSession()` 只把模型 / 档位 override 置 NULL（回到配置默认），队列保留。
- **同一时刻只有一个 run**：自动 / 打断发送遇到 `E_BUSY` 不回退、不丢失队列项，toast 后保留。

## 7. 验收标准与测试清单

### 7.1 可判定验收

1. 模型配置弹层能为每个配置分别保存“默认模型”与“默认思考强度”；重开设置仍是各自的值；旧 `profiles` JSON 读取不报错，缺省档位 = `中`。
2. 输入框切模型 / 档位只改当前会话（写入 override）；杀进程重启后 `sessionModel(sessionId)` / `sessionEffort(sessionId)` 返回同一 override；点新对话后两者返回 `null`，`effectiveModel()` / `effectiveEffort()` 回到当前配置默认值。
3. 当前配置无缓存时 `cachedModels().isEmpty()`；`pullModels` 成功后缓存写入且 `cachedModels()` 返回同列表；失败不清旧缓存。
4. 五档在 Chat / Responses / Anthropic 三协议请求体中的字段与 §3.2 表逐格一致；非支持厂商请求体不含任何思考字段；`effort` 为空时请求体与改前一致。
5. Anthropic 启用 thinking 时 `budget_tokens` 为 1024 / 4096 / 8192 / 16384 / 32768，`max_tokens > budget_tokens`，`temperature == 1.0`；流里 `thinking_delta` 不产生正文。
6. `/查账` `/搜书` `/记账` 可解析；`/记账` 的模型指令要求走 `ledger propose` 确认卡；`/搜书` `/记账` 缺参数被拦截并给用法；未知 `/x` 当普通文本。
7. `@书名` 发送时系统提示里出现该书书名与检索片段；未匹配 `@` 不注入、不报错。
8. 流式中输入文字点发送 → 入队且不打断；自然结束 → 按 FIFO 自动依次发送；空输入点停止 → 不自动发下一条；打断并发送 → 当前保留并标“已停止”、目标立即发；编辑 / 撤回生效；重启后队列原序仍在。
9. `./gradlew.bat testDebugUnitTest --no-daemon` 全绿（含新增用例）；`AGENTS.md §10.6` 三条命令无新增命中。

### 7.2 新增单测清单（类名可调，覆盖点必须齐）

| 用例 | 覆盖 |
|---|---|
| `ReasoningTest` | 五档 × 三协议映射表；`supported` 官方 / 非官方 host；Anthropic budget / max_tokens / temperature；非法 key 回退；空 effort 不写字段 |
| `ProviderEffortTest`（或扩 `S2ProviderTest`） | 三协议 `body()` 五档字段；不支持厂商不含字段；Anthropic `thinking_delta` 不产 `Delta.Text`；旧请求体回归 |
| `AgentPrefsV5Test` | 旧 `profiles` JSON 缺 `defaultEffort` → `medium`；保存 / 读取；profile 切换后会话重置（override 清 NULL）；`setSessionModel/Effort` 写 override / `null` 清 override / 非法值忽略；`sessionModel/Effort` 未设置为 null；`effectiveModel/Effort` 回落默认；默认值改动时未 override 会话跟随、已 override 保持；`cachedModels` 解析与容错；`pullModels` 成功写缓存 / 失败不清（本地 `ServerSocket`） |
| `MigrationV5Test` | 新库 0→5 建表；v4 库升 v5；`migrateV5InTx` 连跑两次幂等；旧 `agent_msg` / `agent_run` 行保留；两表不在 `Schema.TABLES` |
| `QueueEngineTest` | §4.5 表格每一行：空闲直发、忙入队、暂停不自动、自然结束依次发、打断优先、目标撤回、失败保留、重启不自动发 |
| `SessionQueueStoreTest`（Robolectric + 真 SQLite） | 会话单行读写、override 为 NULL 的读写、重启读回、`newSession` 清 override；队列追加顺序 / 删除 / 重启保留；`ds=null` 不崩 |
| `UserCmdTest` | 三命令解析 / 参数 / 扩展文本关键句；`validate`；未知命令 null；`items/match` 顺序与匹配 |
| `BookCatalogTest` | 临时 `books` 目录列出 `id/title`；`@` 最长匹配 / 重名 / 未命中 / strip；`snippets` 限书过滤与 4 条上限；`citationBlock` 格式 |
| `AgentLoopCoreTest`（扩 `S2AgentLoopTest`） | 请求用会话 model / effort；会话改档位即时生效；`/查账` 请求为扩展文本而 `agent_msg` 存原文；`@书名` 注入引用块；取消时立即断开并补写已生成文本 |

## 8. 影响面、文件所有权与接缝

### 8.1 文件所有权（按 split D3）

| 文件 | 变更 |
|---|---|
| `agent/AgentPrefs.kt` | `AgentProfile.defaultEffort`；`session` / `sessionModel` / `sessionEffort` / `setSessionModel` / `setSessionEffort` / `newSession`；`cachedModels` / `pullModels`；`bookRefs` / `citationSnippets`；`queue` / `enqueue` / `removeQueued` 转发 |
| `agent/SessionStore.kt` | `agent_session` 单行读写；`agent_queue` 增删查；`SessionState`、`QueuedMessage` |
| `Schema.kt`（协调者 2026-12-19 裁决归 D3） | `USER_VERSION = 5`、`DDL_V5`（`agent_session`、`agent_queue`）；两表不加入 `TABLES` |
| `Migration.kt`（协调者 2026-12-19 裁决归 D3） | `migrateV5InTx(db)`、`migrateTo` 加 `from < 5`（幂等、不动旧表） |
| `agent/Reasoning.kt` **新** | `EffortLevel`、`Reasoning` 映射与支持判定 |
| `agent/UserCmd.kt` **新** | `/查账 /搜书 /记账` 解析、校验、扩展、补全 |
| `agent/BookCatalog.kt` **新** | 书目录列表、`@` 解析、片段检索 |
| `agent/QueueEngine.kt` **新** | 纯逻辑排队状态机 |
| `agent/Provider.kt` | `ChatRequest` 末尾追加 `effort` / `baseUrl`（带默认值） |
| `agent/ProviderChat.kt` / `ProviderResponses.kt` / `ProviderAnthropic.kt` | 按 §3.4 写思考字段；Anthropic `max_tokens` / `temperature` |
| `agent/AgentLoop.kt` | 快照会话 model / effort；命令扩展与 `@` 引用注入；取消即时断流 + 补写已生成文本 |
| `agent/ContextBuilder.kt` | 新增 `citationBlock(refs, hits)`；`description` / `systemText` 不动 |
| `ui/pages/SettingsPage.kt` | 默认模型改名、默认思考强度 segmented、摘要行、保存 `defaultEffort` |
| `ui/AgentScreen.kt` **接线函数段** | `sendCurrent` / `stopGeneration` / `onAgentDone` / `newConversation` / `loadSettings` + §8.3 公开方法；不碰 View 构建段 |

### 8.2 迁移归属与验证（已裁决）

- 协调者 2026-12-19 裁决：`Schema.kt` / `Migration.kt` 的 v5 迁移（`agent_session` + `agent_queue`、幂等 `migrateV5InTx`）**归 D3 实现所有权**，已写入 §8.1；不再需要另行确认。
- 同步改两个既有断言 `USER_VERSION` 的测试期望 4→5（`S4MemoryV4Test`、`S2MigrationV2Test`）。
- 新增 `MigrationV5Test` 必须覆盖：旧库 v4→v5 升级（旧表结构 / 旧行数据不丢）、`migrateV5InTx` 两次幂等、新库 0→5 建表、两表不在 `Schema.TABLES`。

### 8.3 接缝签名清单（D3 → D4 / D5）

**D5 / AgentScreen 直接调用的数据面（public，`AgentPrefs`；在 UI 里构造：`AgentPrefs(c.applicationContext, DataStore.agentHost())`，与 `SettingsPage` 现有做法一致，不需改 `AgentWiring` / `MainActivity`）**

```kotlin
fun defaultModel(): String                       // activeProfile().model
fun defaultEffort(): String                      // activeProfile().defaultEffort（key）
fun currentSessionId(): String
fun session(): SessionState
fun sessionModel(sessionId: String = currentSessionId()): String?       // override；未设置 = null
fun sessionEffort(sessionId: String = currentSessionId()): String?      // override key；未设置 = null
fun effectiveModel(sessionId: String = currentSessionId()): String      // override ?: defaultModel()
fun effectiveEffort(sessionId: String = currentSessionId()): String     // override ?: defaultEffort()
fun setSessionModel(model: String?): SessionState        // null/空白 = 清除 override（跟随默认）
fun setSessionEffort(effort: String?): SessionState      // null = 清除 override；非法值忽略
fun clearSessionOverrides(): SessionState
fun newSession(): SessionState                           // 新 sessionId + override 置 NULL
fun cachedModels(profileId: String = activeProfile().id): List<CachedModel>
fun pullModels(profileId: String = activeProfile().id, cancel: Cancel? = null): String  // 后台线程调用；成功写缓存
fun bookRefs(): List<BookCatalog.Ref>
fun queue(): List<QueuedMessage>
fun enqueue(text: String): QueuedMessage
fun removeQueued(id: String): Boolean
```

**纯逻辑 / 数据（public）**：`EffortLevel`、`Reasoning`、`UserCmd`、`BookCatalog`、`QueuedMessage`、`SessionState`、`CachedModel`。

**D5 在 `AgentScreen` 上调用（D3 写实现，D5 只挂监听）**

```kotlin
fun promptSubmit(text: String)                                  // 输入非空：忙→入队，闲→发送；输入空且忙→停止
fun promptSetModel(model: String?)                              // 写 override（null 清除）+ 刷新
fun promptSetEffort(effort: String?)                            // 写 override（null 清除）+ 刷新
fun promptQueueEdit(id: String): String?                        // 移出队列并返回文本（D5 放回输入框）
fun promptQueueWithdraw(id: String)                             // 撤回
fun promptQueueInterrupt(id: String)                            // 打断当前并立即发该条
fun promptPullModels(cancel: Cancel?, onDone: (String) -> Unit) // 后台拉取，主线程回调
fun promptBooks(): List<BookCatalog.Ref>
fun promptCommands(): List<UserCmd.Item>
```

**D3 要求 D5 在 `AgentUiState` 提供的字段 / 方法**（D5 拥有该文件）

```kotlin
var sessionModel: String = ""       // 生效值（effectiveModel()）
var sessionEffort: String = ""      // 生效值（effectiveEffort()，EffortLevel.key）
var queue: List<QueuedMessage> = emptyList()   // D5 §8.3 已留该字段
fun applySession(s: SessionState, effectiveModel: String, effectiveEffort: String)
fun setQueue(items: List<QueuedMessage>)
```

> D5 弹层 / chip 展示取 `prefs.effectiveModel()` / `prefs.effectiveEffort()`（非 null 字符串）；需要判断“当前是否 override”时调 `prefs.sessionModel()` / `prefs.sessionEffort()`（nullable）。

**D3 → D4**：消息上的 `AgentMessage.stopped`（已有）即“已停止”数据源；本轮取消时 `AgentLoop` 的 done JSON 仍为 `stop="cancelled"`，D4 据此渲染。无需新字段。

### 8.4 `AgentScreen.kt` 唯一接线函数（D3 写，不碰 View 构建段）

- 输入读取 / 清空收口为两个私有函数，D5 换 `PromptBarView` 时只改这两处：`private fun composerText(): String`、`private fun clearComposer()`。
- `private fun sendCurrent()`（保留原签名）：读 `composerText().trim()`；空返回；`state.busy` → `engine.onSendRequested(text, true)` 为 `Enqueue` → `prefs.enqueue(text)`、`clearComposer()`、`state.setQueue(prefs.queue())`、toast `已加入队列`；空闲 → 配置校验（原逻辑）→ `UserCmd.validate(text)`（错误 toast 并返回）→ `val raw = wiring.send(text)` → 成功 `state.beginSend(text, runId)`、`clearComposer()`、刷新；`ERROR` 沿用原 toast 逻辑并 `engine.onSendRejected()`。
- `private fun stopGeneration()`：`engine.onStopRequested(state.busy)` 为 `Cancel` → `state.requestStop()`、`wiring.cancel(state.runId ?: "")`、`toast("正在停止…")`。
- `private fun dispatchQueueSend(item: QueuedMessage)`：先同配置校验；`val raw = wiring.send(item.text)`；成功 → `prefs.removeQueued(item.id)`、`state.beginSend(item.text, runId)`、`state.setQueue(prefs.queue())`；失败 → `engine.onSendRejected()`、保留行、toast。
- `private fun onAgentDone(json: String)`：先走现有 `state.onDone(json)`（`stop=="cancelled"` 已置 `stopped=true`，并已把 `busy=false`）；再 `when (val a = engine.onRunEnded(stop, prefs.queue()))`：`Send` 且 `dequeueId != null` → 从队列找到该项调 `dispatchQueueSend`；`Send` 且 `dequeueId == null` → 取队首项调 `dispatchQueueSend`；刷新队列。
- `private fun newConversation()`：先 `prefs.newSession()`（override 置 NULL）→ `state.applySession(prefs.session(), prefs.effectiveModel(), prefs.effectiveEffort())`，再走既有 `state.newConversation()`；“忙时禁用”不变。
- `private fun loadSettings()` 回调内追加 `state.applySession(prefs.session(), prefs.effectiveModel(), prefs.effectiveEffort())`、`state.setQueue(prefs.queue())`。
- `private fun promptSetModel(model: String?)` / `promptSetEffort(effort: String?)`：写 override（null 清除）后 `state.applySession(prefs.session(), prefs.effectiveModel(), prefs.effectiveEffort())` 并刷新 chip。
- `AgentLoop` 内取消提速：`Run` 保存当前 `AgentHttp.Open?`；`cancel()` 置 `cancelled=true` 并 `open.close()`；`lines` 回调首行检查 `run.cancelled.get()` 提前退出；`streamOnce` 退出后优先返回 `Failure("cancelled")`；`execute` 在 `stop=="cancelled"` 且本轮 `res.text` 非空时补写 `svc.appendMessage(run.id, "assistant", res.text, null, now)`。

## 9. 未决问题与取舍说明

- 无阻塞 `Q`。
- 取舍 1：`AgentProfile.model` 即“默认模型”，不新增 `defaultModel` 字段（旧数据零迁移、UI 不出现两个模型名）。
- 取舍 2：会话状态是单行 `agent_session`，模型 / 档位为 **nullable override**（未设置 = null = 跟随配置默认）；与现单会话模型 / `newConversation` 一致，不做多会话列表。
- 取舍 3：OpenAI 两协议的 `xhigh/max` 收紧为 `"high"`（官方枚举兼容优先）；Anthropic 五档全区分。
- 取舍 4：厂商是否支持思考用 baseUrl host 白名单自动判定，不新增用户可见开关；新厂商只需扩 `Reasoning` 白名单一行。
- 取舍 5：`@书名` 的检索上下文直接读 `book_chunk` 做限书 `LIKE`（最多 4 条），不改 `LibraryStore` / `AgentServices` 既有检索接口。
- 取舍 6：重启后队列不自动发送（避免无人在场时消耗额度）；用户点“打断并发送”在空闲时等价立即发送该条。
- 取舍 7：`/记账` 把“生成确认卡”的责任交给模型经 `ledger propose` 完成，复用既有确认卡与三工具链，不新写自然语言金额解析器。
