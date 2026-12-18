# S1 设计 · Agent 模型配置 + P1 功能修复（2026-12-18）

> 任务：`task_0e5080e3c205`（Phase 1）。需求源：`PROJECT.md §12.23`。
> 执行约束：最少代码、复用现有组件、不新增 Gradle 依赖；不重写 `AgentLoop` / `Provider*` / `AgentHttp` 既有能力。
> 本文是唯一实现依据；与旧 spec 冲突处以本文为准。

## 0. 硬约束

1. 不改 `versionCode/versionName/package`、不改 `AndroidManifest.xml`、不改 `app/build.gradle.kts`、不改 `app/res/xml/network_security_config.xml`、不改 `backup_rules*.xml`。
2. 明文 key **只**存 `SharedPreferences("agent")`（已被备份规则排除）；任何 JSON 输出、日志、toast、`agentSettings()`、`settingsJson()`、`profilesJson()` 一律不得出现明文 key，只允许 `sk-****` + 后 4 位（空 key 输出空串）。
3. 视觉沿用现有 `T` token / `SidebarPage` / `BottomSheet` / `segmented` / `toggleRow` / `primaryButton` 等组件；**不改 `T` 与其它页面视觉**。不新增依赖。
4. 不暴露「局域网/Ollama」开关；`AgentPrefs.allowLan` 保持既有偏好读写（仅作兼容/测试通道，不渲染到界面）。
5. 除 §8 列出的文件外不改；`app/assets/app.js` 只允许 §8 列出的 2 处最小增量。

## 1. 入口与页面

- 入口：侧边栏 → 设置（`SettingsPage`）。在设置页 **最顶部**新增 `sectionLabel("agent")` 分组（在「反馈」之前），内含一行 `keyValueRow("模型配置", <当前配置名> · <模型名 或 未配置>)`，点击打开「模型配置」`BottomSheet`；下方一行状态文案（`configured=false` → 「未配置 · 去设置」；`keyInvalid=true` → 「key 失效 · 去设置」，`T.color.danger`），点击同样打开配置弹层。`contentDescription` 分别为 `agent 模型配置` / `agent 配置状态`。
- `AgentScreen` 的「去设置」本来就打开 `SidebarPageId.SETTINGS`（已实现，不改）；因 agent 分组在最顶部，打开即直达。
- `AgentScreen.onShown()` 增加一次 `loadSettings()`（后台线程，已有实现），确保从设置返回 agent tab 时立即刷新 `configured` / `keyInvalid` / 模型显示。
- `AgentUiState` 增加 `var model: String = ""`，`applySettings` 增加参数 `model` 从 `settingsJson` 的 `"model"` 读取；空态（已配置）副文案下加一行 `"当前模型：<model>"`（`T.font.caption` / `T.color.ink3`；model 为空则不显示）。

## 2. 数据模型与迁移（`agent/AgentPrefs.kt`）

### 2.1 存储

- 全部配置存 `SharedPreferences("agent")`：
  - `profiles`：JSON 数组，元素 `{"id","name","proto","baseUrl","key","model","ctxWindow"}`；
  - `active`：当前 profile id；
  - `models.<profileId>`：缓存的模型列表 JSON `{"at":<ms>,"models":[{"id","ctx"}],"truncated":false}`。
- 全局高级偏好仍走 `pref` 表（既有 key 不变）：`agent.timeoutMs` / `agent.maxTokens` / `agent.vector` / `agent.proactive` / `agent.consent` / `agent.allowLan` / `agent.keyInvalid` / `agent.callName` / `agent.currency` / `agent.embedUrl` / `agent.embedModel` / `agent.embedBatch`。
- 旧键 `key.<id>` / `baseUrl.<id>` / `proto.<id>` **保留不删除**（迁移后不再作为读源，但 `saveProvider()` 可继续写一份保持兼容）。

### 2.2 迁移（惰性、一次、幂等）

- `ensureMigrated()`：`profiles` 缺失（或解析失败为空）时创建 3 个 profile：`id = proto = "chat" | "responses" | "anthropic"`；`name = "OpenAI Chat" | "OpenAI Responses" | "Anthropic"`；`key = sp["key.<id>"]`；`baseUrl = sp["baseUrl.<id>"]`（空则 `preset(id)`，去尾部 `/`）；`model` 只给旧 `agent.provider`（默认 `chat`）命中的那个 profile 填 DS `agent.model`（默认空），其余空；`ctxWindow` 给击中者填 DS `agent.ctxWindow`（默认 128000，夹 2000..2000000），其余 128000；`active = 旧 agent.provider`。
- 写回 `profiles` + `active` 后不再覆盖。**任何旧值都不得丢**（3 个 key/baseUrl 都进各自 profile）。
- 新增 profile：`id = "p_" + 8 位十六进制`（随机/时间源均可，需与已有不重复），`name = "新配置 N"`，`proto = "chat"`，`baseUrl = preset(proto)`，key/model 空，`ctxWindow = 128000`。

### 2.3 API（`AgentPrefs`，供 SettingsPage / 测试用）

```kotlin
data class AgentProfile(val id: String, val name: String, val proto: String,
                        val baseUrl: String, val key: String, val model: String, val ctxWindow: Int) {
    override fun toString(): String   // 不含明文 key（只含 hasKey/tail）
}
fun profiles(): List<AgentProfile>          // 触发迁移
fun activeProfile(): AgentProfile
fun setActive(id: String): Boolean          // 写 active；同步 pref 表 agent.provider/agent.model/agent.ctxWindow
fun addProfile(name: String? = null, proto: String = "chat"): AgentProfile
fun saveProfile(p: AgentProfile): Boolean   // 按 id 更新；key 空白字符串=保留原 key；clearKey 用 removeProfileKey(id)
fun clearProfileKey(id: String)
fun deleteProfile(id: String): Boolean      // 仅剩 1 个时返回 false；删 active 时切到剩余第一个；清 models.<id>
fun renameProfile(id: String, name: String)
fun maskKey(key: String): String            // ""→""；否则 "sk-****" + 后4位（len<=4 时 "sk-****"）
fun modelsCache(profileId: String): String  // 原样 JSON 或 ""
fun putModelsCache(profileId: String, json: String)
```

- 旧访问器全部改为「按激活 profile 读」：`provider()` = active.proto；`model()` = active.model；`ctxWindow()` = active.ctxWindow；`configured()` = active.key 非空 && active.model 非空；`keyTail(id)` = proto 匹配 profile（优先 active）的 tail；`hasKey(id)` 同理；`key(id)` / `baseUrl(id)` 返回 proto 匹配 profile（优先 active）的 key/baseUrl（`baseUrl` 空时回 `preset(id)` 并去尾 `/`）；`saveProvider(id, key, baseUrl, clear)` 改 proto 匹配 profile（没有就建一个），另写旧 `key.<id>`/`baseUrl.<id>`。
- `settingsJson()` 保留全部旧字段（`providers`/`active`/`model`/`configured`/`timeoutMs`/`maxTokens`/`ctxWindow`/`vector`/`embedUrl`/`embedModel`/`proactive`/`consent`/`allowLan`/`keyInvalid`/`callName`），`providers` 仍按 `"chat","responses","anthropic"` 三槽由 proto 匹配 profile 派生；**新增** `profiles`（掩码视图，数组元素 `{id,name,proto,baseUrl,hasKey,tail,model,ctxWindow}`，**不含 key 本体**）与 `activeProfileId`。
- `saveSettingsJson(json)`：语义兼容旧 WebView——`provider` 指定 proto：找该 proto 的 profile（优先当前 active），若不存在则新建；并把它设为 active。`key` 非空→写入该 profile；`clearKey=true`→清 key；`baseUrl`（含空串→回默认）→写该 profile；`model`→该 profile；`ctxWindow`→该 profile（并写旧 pref `agent.ctxWindow`）；`provider`/`model` 同步写旧 pref `agent.provider`/`agent.model`。其余偏好字段同旧逻辑。返回 `{"ok":true,"mirror":...}`。
- `baseUrl` 入库一律 `trim().trimEnd('/')`。

## 3. 网络接口（新增 `agent/AgentModels.kt`，最终类名由 pi 定，接口如下）

所有函数返回 **JSON 字符串**（便于直接回 UI / 单测），在后台线程调用；纯解析函数为 `internal`/public 以便单测。`urlAllowed` 复用 `AgentPrefs.urlAllowed(url)`（https 永远放行；http 仅 `allowLan` 且 loopback/局域网）。

### 3.1 结果形状

```
成功（拉取模型）: {"ok":true,"models":[{"id":"…","ctx":128000}],"truncated":false}
成功（测试模型）: {"ok":true,"ms":812,"text":"pong"}            // text 截断 120 字
成功（测试 embedding）: {"ok":true,"ms":812,"dim":1536}
失败（统一）: {"ok":false,"kind":"auth|forbidden|not_found|rate_limit|timeout|network|parse|http|cancelled","status":401,"message":"<provider 原文，截 400 字>"}
```

- 状态码映射：401→`auth`；403→`forbidden`；404→`not_found`；429→`rate_limit`；其它 4xx/5xx→`http`；`E_TIMEOUT`/SocketTimeout→`timeout`；网络异常/被 `urlAllowed` 拒绝→`network`（message 给原因）；2xx 解析不出→`parse`。
- `message` 用 `Provider.jsonError(body)` 抽错误原文；非 JSON 错误体原样截 400 字；`status` 无则 0。
- 取消令牌：`class Cancel { @Volatile var cancelled = false }`；每次请求/翻页前检查，已取消返回 `kind=cancelled`。

### 3.2 拉取模型 `fetchModels(proto, baseUrl, key, allowHttp=false, cancel, maxPages=5, cap=1000)`

- URL：`AgentHttp.joinPath(baseUrl, "/models")`。
- 头：chat/responses → `Authorization: Bearer <key>`（key 非空）+ `Accept: application/json`；anthropic → `x-api-key: <key>` + `anthropic-version: 2023-06-01` + `Accept: application/json`。
- Anthropic 分页：首页 `GET {url}?limit=1000`；响应 `has_more==true && last_id` 时继续 `GET {url}?limit=1000&after_id=<last_id>`，直到 `has_more` 假 / 达 `maxPages` / 达 `cap`（`truncated=true`）。
- 解析 `parseModels(body)`：顶层 `data` 数组（兼容 `models` 数组）；元素对象取 `id`，缺失则 `model` → `name`；去重保序；`ctx` 依次取 `context_length` / `context_window` / `max_context_length` / `max_input_tokens` / `input_token_limit` / `top_provider.context_length`，都没有=0。顶层不是对象或数组都无 → `parse` 失败。
- 超时：connect 15s、read 20s（`AgentHttp.open`）。`allowHttp=false` 时 http URL 直接 `network` 失败。

### 3.3 测试模型 `testModel(proto, baseUrl, key, model, allowHttp, timeoutMs=20000, cancel)`

一次 **非流式**最小请求（不挂 `tools`、不建 run、不写任何表、不推 sink）：

| proto | path | 头 | body |
|---|---|---|---|
| chat | `/chat/completions` | `Authorization: Bearer <key>` | `{"model":m,"messages":[{"role":"user","content":"ping"}],"max_tokens":8,"stream":false}` |
| responses | `/responses` | `Authorization: Bearer <key>` | `{"model":m,"input":"ping","max_output_tokens":16,"stream":false}` |
| anthropic | `/messages` | `x-api-key` + `anthropic-version: 2023-06-01` | `{"model":m,"max_tokens":8,"messages":[{"role":"user","content":"ping"}]}` |

- 成功（2xx 且 JSON 可解析）：取文本——chat `choices[0].message.content`（兼容数组）→ 空则回退 `choices[0].text`；responses `output_text` → 否则扫 `output[].content[].text`；anthropic `content[].text` 拼接。返回 `{"ok":true,"ms":N,"text":…}`（空文本也成功）。
- 失败按 §3.1 分类。`readTimeout = timeoutMs`（≈20s）。

### 3.4 测试 embedding `testEmbedding(url, key, model, allowHttp, timeoutMs=15000)`

POST `AgentHttp.joinPath(url, "/embeddings")`，`Authorization: Bearer <key>`（非空时），body `{"model":model,"input":["ping"]}`。成功解析 `data[0].embedding` 数组长度 → `{"ok":true,"ms":N,"dim":D}`；不写库/不建索引。失败同 §3.1。

### 3.5 ctxWindow 自动填

纯函数 `ctxWindowForSelection(modelCtx: Int, current: Int): Int = if (modelCtx > 0) modelCtx.coerceIn(2000, 2_000_000) else current`。仅在选择列表项时调用；无元数据保留原值；手填后再选择带元数据的模型才再次覆盖。

## 4. 「模型配置」弹层交互（`SettingsPage`）

一个 `BottomSheet("模型配置", column)`（可滚）：

1. **配置列表**：每个 profile 一行（`keyValueRow` 风格：名称 + proto 名 + 「当前」chip；点击切到编辑该 profile）；尾行「新增配置」。
2. **编辑区**（当前编辑 profile）：
   - 名称 `EditText`；
   - 协议 `segmented(listOf("Chat","Responses","Anthropic"))`；切换时若 baseUrl 为空或等于旧协议预设 → 换成新协议预设并回显，否则不动；
   - baseUrl `EditText`（hint 预设）+ 「恢复默认」；
   - key `EditText`（`TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_VISIBLE_PASSWORD`，输入时可见）；已存 key 时 hint 为 `sk-****<tail>（留空不改）`，框内为空；「清除 key」按钮（点后置 clearKey 标记，hint 变「已清除，保存后生效」）；保存成功即清空输入框；
   - 模型 `EditText`（可手输兜底）+ 「拉取模型」/「测试模型」两按钮 + 状态行（加载中显示 `拉取中…` / `测试中…`，旁边「取消」；完成后显示结果）；
   - 拉取结果区：搜索 `EditText`（hint 搜索模型，只过滤缓存列表）；固定高度 `ScrollView`（约 240dp）列模型行（`id` + 有 ctx 时显示 ` · 128K`），最多渲染前 100 条并提示 `共 N 个，继续输入筛选`；点行 → 模型输入框 = id，ctxWindow 输入框 = `ctxWindowForSelection(info.ctx, 当前值)`；
   - ctxWindow `EditText`（数字，默认 128000）；
   - 「高级」小节：超时(秒) `EditText`（10–300，默认 60）、maxTokens `EditText`（64–32000，默认 2048）、`toggleRow("主动指正", …)`（`agent.proactive`）、`toggleRow("数据外发告知", "回答与账本数据会发送给你配置的模型服务商", …)`（`agent.consent`）；
   - 操作行：`保存`（主） / `设为当前`（次） / `删除`（危险；只剩 1 个时禁用；点击先变「确认删除」再点才删；删除后回到列表第一项）。
3. **使用表单当前值**：拉取/测试读取输入框当前值（含未保存）；key 框为空时用已存 key（已标记清除则视为空）；`allowHttp = prefs.allowLan()`（不暴露 UI）。后台线程执行；关闭弹层 / 点取消 / 切换 profile → 置对应 cancel 并丢弃迟到结果（用递增代号）。
4. **成功/失败展示**：
   - 拉取成功：`共 N 个模型`（truncated 时加 `（已截断）`），写入 `models.<id>` 缓存；失败：`拉取失败 · <分类中文> · <message>`（`auth`→`鉴权失败(401)`、`forbidden`→`无权限(403)`、`not_found`→`不存在(404)`、`rate_limit`→`限流(429)`、`timeout`→`超时`、`network`→`网络错误`、`parse`→`解析失败`、`http`→`HTTP <status>`）；保留缓存列表可继续选。
   - 测试成功：`测试成功 · <ms>ms · <text 截 60 字>`；失败：`测试失败 · <分类> · <message 截 200 字>`。测试结束若 401/403 → `prefs.flag("agent.keyInvalid", true)`；成功 → `false`（全局标记，测试哪个 profile 都写它）。
5. **打开弹层**：默认编辑 active profile；先读 `models.<id>` 缓存渲染列表。
6. **保存**：校验/夹取数值（超时默认 60 秒夹 10–300；maxTokens 夹 64–32000；ctxWindow 夹 2000–2000000；模型名 trim；baseUrl 去尾 `/`，空则回预设）；写 `saveProfile`；若 `clearKey` 标记则 `clearProfileKey`；写高级偏好（`writePrefs`）；若保存的 profile 是 active 则同步 `setActive`（使 `agent.provider`/`agent.model`/`agent.ctxWindow` 同步）；key 被替换/清除时 `agent.keyInvalid=false`；成功后关闭弹层（或留在列表并 toast `已保存`），`SettingsPage.load()` 刷新顶部摘要。
7. 「设为当前」：先保存当前表单，再 `setActive(id)`，toast `已切换`，刷新。

## 5. P1 功能修复

### 5.1 导出权限（API 24–28，m6）— `SettingsPage.kt` / `Sidebar.kt` / `PageKit.kt` / `MainActivity.java`

- `SettingsPage.exportLedger()` / `exportMemory()`：`SDK<29` 且无 `WRITE_EXTERNAL_STORAGE` 时，保存待执行动作并调用 `Activity.requestPermissions(arrayOf(WRITE_EXTERNAL_STORAGE), REQ_EXPORT=4401)`（Activity 从 `ClearDataOps.activityOf(c)` 取）；不启动导出线程。已有权限直接导出（现有路径不变）。
- `SidebarPage` 增加 `open fun onPermissionResult(requestCode: Int, grantResults: IntArray): Boolean = false`；`Sidebar` 增加 `fun onPermissionResult(...)` 转发给 `pageHost` 顶层页面（从后往前第一个返回 true 的）；`MainActivity.onRequestPermissionsResult` 调 `sidebar?.onPermissionResult(...)`。
- `SettingsPage` 覆写：granted → 启动待执行动作；拒绝 → toast `没有存储权限，无法导出到下载目录`，清空状态文案，不崩溃、不阻塞 API≥29。

### 5.2 外观 `pref.scheme` 冷启动（m12）— `AppearancePage.kt` / `MainActivity.java` / `ui/Scheme.kt`

- 事实：`UiModeManager.setApplicationNightMode` 仅 API 31+ 且只在 AppearancePage 调过一次，进程冷启动不会自动按 `pref.scheme` 生效；`setNightMode`（<31）是系统级旧接口，不应用。
- 新增纯函数 `fun schemeNightMode(scheme: String, baseUiMode: Int): Int`（放 `ui/Scheme.kt`）：`light`→清 `UI_MODE_NIGHT_MASK` 后置 `UI_MODE_NIGHT_NO`；`dark`→置 `UI_MODE_NIGHT_YES`；`auto`/其它→原样。
- `AppearancePage` 写 `pref` 的 `scheme` 时**同时**写 `SharedPreferences("lilcount.ui")` 的 `scheme`（auto/light/dark）。切换后：`applyScheme` 仍调 `setApplicationNightMode`（API 31+）；对 API<31 或当前配置未变化时调用 `MainActivity.recreateForScheme()`。
- `MainActivity.attachBaseContext(newBase)`：读 `lilcount.ui` 的 `scheme`（缺省 `auto`）；非 auto 时 `Configuration(newBase.resources.configuration)` 改 `uiMode = schemeNightMode(scheme, uiMode)`，`super.attachBaseContext(newBase.createConfigurationContext(cfg))`；auto 直接 `super.attachBaseContext(newBase)`。这样冷启动（含 recreate）立即按已存 scheme 用 values / values-night。
- `MainActivity.recreateForScheme()`：与 `onConfigurationChanged` 同样的前置（`agentScreen?.retainForRecreate(); keepRuntimeOnDestroy = true`）后 `recreate()`；`onSaveInstanceState` 已保存 tab/侧边栏栈，恢复逻辑复用。
- 兼容旧数据：`onDataReady(json)` 里若 `lilcount.ui` 还没有 `scheme` 键而 `prefs.scheme` 存在（light/dark/auto）→ 写入 SP；若为 light/dark 且当前 `uiMode` 与目标不符 → `recreateForScheme()`（仅一次，避免循环）。
- 单测：`schemeNightMode` 三态。

### 5.3 更新页（m5）— `UpdatePage.kt` / `Sidebar.kt` / `PageKit.kt` / `MainActivity.java` / `app.js`

- `UpdatePage.check()`：成功后读取 `snapshot().prefs.updateIgnored`（对象 `{code,name}`）；`code == remote.versionCode` 时置 `ignoredHit=true`；仅 `code > 当前 versionCode` 才 available。渲染 available 卡片时：若 `ignoredHit` 次按钮文案为 `恢复提醒`（点击：`writePrefs(JSONObject().put("updateIgnored", JSONObject.NULL))` → `deps.onUpdateIgnored(null)` → `toast("已恢复提醒")` → `ignoredHit=false; render()`）；否则仍为 `忽略这个版本`（写入 pref 后同时 `deps.onUpdateIgnored(json)`）。
- `SidebarDeps` 增加 `val onUpdateIgnored: (String?) -> Unit = {}`；`MainActivity` 传入：`postJs("__updateIgnored", raw ?: "")`。`app.js` 增加：
  ```js
  window.__updateIgnored = function (raw) { try { if (raw) localStorage.setItem(UPDATE_IGNORE_KEY, String(raw)); else localStorage.removeItem(UPDATE_IGNORE_KEY); upd.ignored = updateIgnoredRecord(); } catch (e) {} };
  ```
  （WebView 冷启动自动检查读取 localStorage → 原生写入后即生效；WebView 自己的忽略/恢复提醒仍只写 localStorage 与原生不冲突。）
- 「检查中」可取消：`phase=="checking"` 时主按钮变为可点的 `取消`（或加次按钮），点击 `checkGen++`、`phase="idle"`、`render()`；后台线程回包时 `gen != checkGen` 丢弃；`onDetachedFromWindow` 也 `checkGen++`。

### 5.4 确认卡镜像回写（B4）— `MainActivity.java` / `app.js`

- `MainActivity.onConfirmResult(card, button, raw)`：解析 `raw` 若含非空字符串 `mirror` → `postJs("__agentMirror", mirror)`。
- `app.js` 在 `function agMirror(...)` 定义之后加一行：`window.__agentMirror = function (m) { agMirror(m); renderLedger(); renderStats(); paintSwitches(); };`
- 效果：原生确认卡写库后，WebView 内存 `S` 与 `localStorage["lilcount.v1"]` 同步；切回 WebView（`flag.ledger=false` 重启）数据一致。

### 5.5 声音/震动（m4）

- Phase 1 **不接**（记录在汇报）；Phase 2 账本复刻时接 `LedgerFx`。

### 5.6 测试 embedding — `LibraryPage.kt`

- `openEndpointConfig` 弹层中「保存」旁加 `测试 embedding`（次按钮）：读当前表单 url/model + `AgentPrefs(c.applicationContext, deps.store)` 的 active key + allowLan；后台线程调 `testEmbedding`（15s）；状态行 `测试中…` → 成功 `成功 · <ms>ms · 维度 <dim>` / 失败 `失败 · <分类> · <message 截 200 字>`；不写库、不改开关。关闭弹层丢弃迟到结果。

## 6. 空态 / 异常 / 边缘

- 无 profile（损坏）：`ensureMigrated` 重建 3 个基础 profile。
- 拉取/测试：无 key 仍可发出（不带鉴权头，由服务端 401 分类）；model 空时测试按钮仍可点 → 本地直接返回 `{"ok":false,"kind":"http","status":0,"message":"先填模型名"}`（不联网）。
- baseUrl 为空：显示/使用协议预设；「恢复默认」即写回预设。
- key 占位符：`sk-****` + 后 4 位；≤4 位 key 只显示 `sk-****`；空不显示。
- `profiles` JSON 损坏 → 按缺失重迁移；`models.<id>` 损坏 → 当无缓存。
- 删除 profile：只剩 1 个拒绝；删除后清缓存键；active 被删则切剩余第一个。

## 7. 验收标准（逐条可判真假）

1. `.\gradlew.bat testDebugUnitTest --no-daemon` 全绿；新增测试 `S4AgentConfigTest`（Robolectric）覆盖：迁移不丢 + 多 profile 读写/切换/删除 + `settingsJson` 兼容（providers/active/model/configured 且无明文 key）+ `saveSettingsJson` 三种协议槽映射 + 模型解析（`data[].id`、`models[].id`、ctx 字段）+ Anthropic 分页（`has_more`/`last_id`→`after_id`）+ 本地 mock HTTP 三协议拉取/测试请求形状与 401/403/404/429/解析失败/超时分类 + `testModel` 不写任何表（`agent_msg`/`agent_run` 计数不变）+ `maskKey`/占位符不泄露 + `ctxWindowForSelection`。
2. `node --check app/assets/app.js` exit 0；`git grep` 无明文 key / 本机路径入库（G 项）。
3. 模拟器 `emulator-5554` + 本地 mock HTTP（`10.0.2.2`，临时 `agent.allowLan=true`）：设置→agent→新增配置→填 key/baseUrl→拉取模型（列表出现）→选模型（ctxWindow 自动填）→测试模型成功 / 401 失败分类→保存→回 agent 页 configured=true；三协议各验一次请求路径与头；拒绝导出权限路径（API<29 不可得则代码走查 + 高版本不弹）；外观浅/深切后冷启动保持；更新忽略→WebView 冷启动不提示 / 手动检查显示恢复提醒；确认卡接受后 `lilcount.v1` 镜像一致。
4. 其它页面视觉 diff 为零（未改共享 `T` / 其它页样式）。

## 8. 影响面与改动上限

| 文件 | 改动 |
|---|---|
| `agent/AgentPrefs.kt` | profile 存储/迁移/访问器/`settingsJson`/`saveSettingsJson`/掩码/缓存（核心） |
| `agent/AgentModels.kt`（新） | `ModelInfo`、`Cancel`、解析/分类/`fetchModels`/`testModel`/`testEmbedding`/`ctxWindowForSelection` |
| `ui/pages/SettingsPage.kt` | agent 分组 + 模型配置弹层 + 导出权限 |
| `ui/pages/PageKit.kt` | `SidebarPage.onPermissionResult` 默认实现；`SidebarDeps.onUpdateIgnored` 默认空 |
| `ui/Sidebar.kt` | 转发 `onPermissionResult` |
| `MainActivity.java` | `onRequestPermissionsResult`、`attachBaseContext`/`recreateForScheme`/`onDataReady` scheme 镜像、`onConfirmResult` mirror、`SidebarDeps.onUpdateIgnored` |
| `ui/pages/UpdatePage.kt` | 读取 `updateIgnored` + 恢复提醒 + 检查可取消 |
| `ui/pages/AppearancePage.kt` | SP 镜像 + <31 recreate |
| `ui/AgentScreen.kt` | `onShown()` 调 `loadSettings()`；空态模型显示 |
| `ui/AgentUiState.kt` | `model` 字段 |
| `ui/pages/LibraryPage.kt` | 「测试 embedding」 |
| `ui/Scheme.kt`（新，可并入 UiFlags） | `schemeNightMode` 纯函数 |
| `app/assets/app.js` | `window.__agentMirror`、`window.__updateIgnored` 两处各 1–3 行 |
| 测试 | `S4AgentConfigTest.kt`（新）、`S4SchemeTest.kt`（新，可并入） |

- **改动上限**：单波 `git diff --numstat` ≤ 1200 新增 / ≤ 250 删除（超了先 escalation 说明）。
- **不改**：`T.kt`、`res/values*/tokens.xml`、`AndroidManifest.xml`、`app/build.gradle.kts`、`res/xml/*`、其它 `ui/pages/*` 视觉、`LedgerScreen.kt`。
