# S1 设计规范 · 更新链路两条修复（t-033 / update-coldstart）

> 版本基线：`main` HEAD `7f67070`（0.41.3，`versionCode=46` / `versionName=0.41.3`，本批次**不改版本号、不改包名、不发版**）。
> 需求来源：协调者 S1 派单（`t-033-update-coldstart`，派单内嵌 `PROJECT.md §12.33` 用户已定案原文；注：本设计 worktree 的 `PROJECT.md` 当前只到 §12.32，以派单内嵌需求原文为准，非 `Q`）。
> 实现唯一依据：本文件。生产代码只改本文件 §8.1 点名的文件。

---

## 0. 硬约束（先读）

1. **基准视口 390×844**，同时说明 360 宽与刘海/挖孔下的表现：本设计**不新增任何界面与布局**，提示落地后完全沿用 `UpdatePage`（继承 `SidebarPage`）既有骨架——`content` 水平内边距在屏宽 ≤360dp 时取 `T.space.m`（12dp）、否则 `T.space.l`（16dp），`maxContent = T.size.contentMax`（640dp）居中，`safeTop` / `safeBottom` 已吃系统 `WindowInsets`；360 宽与挖孔表现与现状逐像素一致。
2. **深浅色双份**：本设计不新增视图、不改任何配色，复用 `UpdatePage` 既有 `T.color.*`（跟随 `uiMode` 与 `recreateForScheme` 主题重建），无新增颜色且属纯状态刷新类改动，因此**不需要 `shots/` 截图**（派单已豁免）。
3. **动效时长 160–320ms**，曲线 `T.motion.spring`：本设计不新增动画，`UpdatePage` 保持即时 `render()` 现状。
4. **不新增任何依赖 / token / 环境变量 / 权限 / URL / 图标库**：颜色只用 `T.color.*`（`T.kt`），字体只用 `T.font.*`，圆角只用 `T.radius.*`，间距只用 `T.space.*`，辅助函数只用 `Ui.kt` 既有 `color` / `dp` / `rounded`。
5. **不碰旧 WebView 更新路径**：`app/assets/app.js`、`app/assets/index.html` 零改动；旧 WebView 冷启动路径（`app.js` `coldStartUpdateCheck()`）与手动「检查更新」路径、文案、回调签名零变化。
6. **下载 / 校验 / 安装 / 清理 / 忽略写入逻辑不改**：不改 `UpdateManager.java` 任何内容；不改 `UpdatePage` 忽略/恢复写 `pref` 表 `updateIgnored` 的代码与 toast 文案；不改 `UpdatePage.check()` 手动检查函数体。
7. **M1 / M2 与 `AgentMarkdown` 零改动**；不改 `build.ps1`、`build.gradle.kts`、`settings.gradle.kts`、`gradle.properties`、`AndroidManifest.xml`。
8. **改动规模上限**：生产代码累计新增 **≤ 150 行**，测试代码累计新增 **≤ 200 行**（`git diff --numstat` 新增列分生产与测试分别核算；单 worker 串行，不拆并行）。

---

## 1. 入口与页面

### 1.1 需求 1：冷启动新版提示 = 复用既有原生「更新」页（`UpdatePage`）

**决定**：不新增底部弹层、不新增悬浮条、不发系统通知、不新增菜单入口。冷启动后台检查命中“可提示的新版本”时，**通过 `Sidebar.openUpdateFromColdStart(raw)` 推入既有原生 `UpdatePage`**，初始 `phase = "available"` 并注入已解析的远端 JSON（`info`），使页面一打开就是「有新版本 vX.Y.Z」+ 既有「下载」主按钮（**绝不自动下载、不自动安装**）。

理由（对照代码事实）：

- 原生导航默认开启（`UiFlags.sidebar()` 默认 `true`，`MainActivity.mountSidebar` 挂 `Sidebar` 并接 `SidebarDeps`）。用户日常看到的「更新」页就是 `UpdatePage`（入口：设置 →「更新」行 → `UpdatePage` →「检查更新」）。若弹独立新弹层，反而出现两套下载/忽略/安装 UI。
- 复用 `UpdatePage` 天然满足：主按钮「下载」由用户点才走 `download()`；「忽略这个版本」/「恢复提醒」沿用既有 `writePrefs(updateIgnored)` 与 `deps.onUpdateIgnored` 写回链；返回键经既有 `SidebarNav` 弹栈回到原 tab，不新增导航状态。
- 与旧 WebView 的关系：旧 WebView 常驻在原生页底层（`app.js` 启动时自己的 `coldStartUpdateCheck()` 照旧运行、不改）。本设计的原生冷启动检查独立判定，不读也不改 JS 弹层。`Sidebar` 挂载在 `web` 之后，`UpdatePage` 背景为不透明 `T.color.bg`；`openPage` 置 `notifyOverlay()` → `overlayOpen=true` → 底部 tab 栏隐藏（既有 `onOverlayChanged` 接线）。

| 入口 | 行为 |
|---|---|
| 冷启动（进程首次创建 `MainActivity`，非主题 `recreate`、非状态恢复重建） | 首帧后（`rootView.post`）后台线程调一次 `UpdateManager.fetchJson(UPDATE_JSON_URL)`；满足 §3.2 条件且主线程无在途干扰 → `sidebar.openUpdateFromColdStart(raw)`，打开即 `phase="available"`，**不触发 `check()` 网络请求**，不自动下载 |
| 冷启动检查返回但**有在途干扰**（弹层/菜单/确认卡/键盘/输入焦点/已有覆盖页在途），或 `open=ledger` / `page` 深链启动，或 `sidebar == null` | **降级为入口标记**：写 `pref` 表新键 `updateHint`（§2.3），设置页「更新」行右侧副标题显示 `有新版本 v<versionName>`（复用 `keyValueRow` 既有 `TextView`）；用户从「设置 → 更新」进入 `UpdatePage` 时，若原生未在下载/待安装，自动消费标记注入 `phase="available"`，并清除 `updateHint` |
| 设置 →「更新」行 → `UpdatePage` → 手动点「检查更新」 | **零变化**：仍走既有 `check()`（`deps.updateCheck()`），各 `phase` 文案、`已是最新版本`、失败文案与 toast 一字不改；手动检查**不读也不写** `updatePrompt` 频次记录 |
| 返回行为 | `UpdatePage` 作为普通二级页压入 `SidebarNav`：左上返回或系统返回（`BackDispatcher` `LEVEL_PAGE`）→ `Sidebar.popPage()`，回到冷启动前所在 tab（默认账本），**不退出 App、不弹二次确认** |

### 1.2 需求 2：授权安装权限返回后的触发点

**决定（单选 `onResume`）**：唯一触发点为 **`MainActivity.onResume()` → `Sidebar.onTopPageResume()` → `UpdatePage.onPageResume()`**。不接 `onActivityResult`、不接 `onWindowFocusChanged`、不加定时轮询，也不加去抖状态变量。

理由：

- `openPermission()` 用 `activity.startActivity(i)`（非 `startActivityForResult`），系统**不会**回 `onActivityResult`。
- `onResume` 是单一入口，每次从系统设置返回只回调一次，无多入口重复触发，因此**不需要去抖字段**，状态最少。
- 覆盖边界：若用户在更新页上方又压了其它页面，`Sidebar.onTopPageResume()` 只作用于 `pageHost` 栈顶；非栈顶 `UpdatePage` 在窗口上不可见，之后被 pop 回栈顶时走既有 `reload()` → `load()`，`load()` 内已保留 `syncNativeState()` 同步原生状态（并在 `load()` 末尾补一次权限收敛：若 `phase == "ready"` 且未授权则置 `need_permission`，保证任何路径回到更新页按钮正确）。

---

## 2. 结构（原生 View 树 / 节点 tag 命名 / 持久化结构）

本项目 S3 后为原生 View，无 DOM。节点命名以 **`tag` / `contentDescription`** 给出；既有 `UpdatePage` 子 View 不补 tag（避免无意义 diff），仅给 `SettingsPage` 更新行值加 1 个 tag 便于测试定位。

### 2.1 `UpdatePage`（复用，不新增 View 类型）

```
Sidebar (FrameLayout)
└─ pageHost: FrameLayout                       // visibility=VISIBLE（openPage 既有）
   └─ UpdatePage (SidebarPage, FrameLayout)
      └─ column: LinearLayout(VERTICAL)
         ├─ topBar: LinearLayout(HORIZONTAL)    // 既有：返回 ic_left（contentDescription="返回"）+ 标题 "更新"
         └─ body: FrameLayout
            └─ contentScroll: ScrollView        // 既有
               └─ content: LinearLayout         // load() / seedAvailable() 后 render()：
                  ├─ card 1（既有）："当前版本" / "v${deps.versionName} (${deps.versionCode})"
                  └─ card 2（既有，info != null 且 phase 匹配时显示）：
                     ├─ "有新版本 v<versionName>"             // 既有文案模板
                     ├─ notes（JSONArray 逐行 "· xxx"；空则回落字符串或 "这次更新没有写说明"） // 既有
                     ├─ "包大小 <sizeLabel> · SHA <sha256.take(8)>"                 // 既有
                     ├─ "忽略这个版本"（仅 phase=="available"）                    // 既有
                     └─ primaryButton(phaseLabel)             // 既有 primaryButton
```

- 冷启动注入后 `phase = "available"` → 既有 `when (phase)` 给 label `"下载"`，`contentDescription="下载"`；只有用户点击才调 `download()`。
- **不新增 `phase` 枚举值**，只在既有 `"idle" | "checking" | "available" | "downloading" | "verifying" | "ready" | "need_permission" | "failed" | "latest"` 内工作。

### 2.2 `SettingsPage`「更新」入口行（降级标记的唯一视觉）

```
SettingsPage
└─ sectionLabel("更新") 之后的 addCard
   └─ row = keyValueRow("更新", updateSummary())   // 既有 keyValueRow
            └─ row.getChildAt(1)（值 TextView）：tag = "settings-update-value"（新增 1 行设置 tag）
```

- `SettingsPage.updateSummary()` 判定顺序（写死）：
  1. 既有 `deps.updateState()` 的 `state` 为 `"downloading"` → `"下载中"`、`"verifying"` → `"校验中"`、`"ready"` → `"待安装"`、`"failed"` → `"上次失败"`（全部保持既有文案不动）。
  2. 上述都不命中时：若 `ColdStartUpdate.readPrefObject(deps.store, ColdStartUpdate.PREF_HINT)` 返回非 null 的 `h`，且 `h.optInt("code", 0) > deps.versionCode`、`h.optString("name").isNotBlank()`，且未被 `updateIgnored` 忽略（`ig = readPrefObject(deps.store, ColdStartUpdate.PREF_IGNORED)`，`ig == null || ig.optInt("code", 0) != h.optInt("code")`）→ 返回 `"有新版本 v" + h.optString("name")`；否则返回既有 `"检查更新"`。
- 该行点击行为完全不变（`open(SidebarPageId.UPDATE)`）。不改 `PageKit.kt` 的 `keyValueRow`。

### 2.3 持久化存储结构（`pref` 表，无 schema 迁移）

`pref` 表结构既有：`key TEXT PRIMARY KEY, value TEXT`（`value` 存 JSON 文本，`OpParser` 的 `prefs.set` → `Migration.jsonText` 编码，`DataStore.snapshot()` 用 `JSONTokener` 解码）。`DataStore.dataApply({"op":"prefs.set","prefs":{...}})` 返回 `"ok"` 或 `"queued"` 均视为写入已被接受；`"error"` 静默忽略（冷启动路径绝不 toast）。

| 键名（写死） | 存哪 | `value` JSON 形态 | 谁写 | 谁读 / 清 |
|---|---|---|---|---|
| `updateIgnored` | `pref` 表（既有，不改） | `{"code":<Int>,"name":"<String>"}`；恢复提醒写 `JSONObject.NULL`（落库字符串 `"null"`） | 既有 `UpdatePage` 忽略/恢复（不改） | 新增：冷启动、`seedAvailable` 与 `SettingsPage.updateSummary` 判忽略时读 |
| `updatePrompt` | `pref` 表（**新增键**） | `{"code":<Int>,"at":<Long epochMillis>}` | 新增：`openUpdateFromColdStart` 内 `seedAvailable` 返回 true 后写入（先写记录，用户立即按返回也算已提示） | 冷启动检查读；不删除、不随手动检查清除 |
| `updateHint` | `pref` 表（**新增键**） | `{"code":<Int>,"name":"<String>","json":"<远端原文 JSON 字符串>","at":<Long>}` | 新增：冷启动检查命中新版但走降级（在途/快捷方式/深链/无 sidebar）时写入 | `SettingsPage.updateSummary()` 读；`UpdatePage.load()` 消费时清除（写 `updateHint: JSONObject.NULL`） |

- 读写统一走 `DataStore`（读用 `sqlQuery("SELECT value FROM pref WHERE key='...'")` 失败回落 `snapshot()`，写用 `dataApply` 的 `prefs.set`），**不写 SharedPreferences** 存上述业务键。`pref` 表既有键不删不迁移。
- 清空所有数据时既有 `ClearDataOps` 清空 `pref` 表，两新键随之清空，不改 `ClearDataOps`。
- 降级写 `updateHint` **不**写 `updatePrompt`（用户未看到主动弹出页，只多一条轻量设置页副标题；进入 `UpdatePage` 消费标记时也不写 `updatePrompt`，同进程内只消费一次）。
- `JSONObject.NULL` 清除约定：与 `UpdatePage` 恢复提醒写 `updateIgnored` 完全一致（`put("updateHint", JSONObject.NULL)`，库内 `value` 为 `"null"`，`readPrefObject` 读到非 `JSONObject` 返回 `null`）。

---

## 3. 交互与状态

### 3.1 冷启动触发、线程与进程内幂等（写死）

新增 `app/src/com/orangefish/lilcount/ColdStartUpdate.kt`（`package com.orangefish.lilcount`）承载纯判定、频次/忽略/在途纯函数与进程级一次性闸门；`MainActivity` 只写薄接线。

1. **进程级一次性闸门**：`ColdStartUpdate` object 内 `private val lock = Any()` + `private var started = false`；`tryAcquireProcess()` 在 `synchronized(lock)` 中 `if (started) return false; started = true; return true`。`resetForTest()` 仅供单测复位，生产代码严禁调用。
2. **启动入口**：`MainActivity.boot()` 末尾（`web.loadUrl(...)` 之后）调 `maybeStartColdStartUpdate()`。
   - 在 `onCreate` 中（清 `reloadTab = null` 之前）保存字段 `private boolean coldStartRestore = (state != null || reloadTab != null || reloadStack != null || savedStack != null)`（写死公式：`state != null || reloadTab != null || reloadStack != null || savedStack != null`，在 `restoreUiState` 调用前取值）。
   - `maybeStartColdStartUpdate()` **先判 `if (coldStartRestore) return;` 再调 `ColdStartUpdate.tryAcquireProcess()`**，避免重建实例白白消耗进程闸门。保证进程内最多发一次冷启动请求；主题切换 `recreateForScheme()`、旋转/配置重建都不重查、不重弹。
3. **线程模型**：
   - `rootView.post { ... }` 让过首帧后，启动 `Thread(..., "lilcount-coldstart-update")`（`isDaemon = true`）做全部 IO 与偏好读取。
   - 线程内第一步：`DataStore ds = dataStore`；若 `ds != null && !ds.isReady()`，最多等待 1500ms（每 100ms `Thread.sleep(100)` 轮询 `isReady()`），避免 DB 还在迁移时漏读 `updateIgnored` 误弹已忽略版本。
   - `final String raw = UpdateManager.fetchJson(UPDATE_JSON_URL)`（复用既有超时 connect 6s / read 10s，不新增 URL）。
   - 在**后台线程**完成 `ColdStartUpdate.parse(raw)` 与 `pref` `updateIgnored` / `updatePrompt` 读取，调 `ColdStartUpdate.shouldPrompt(...)` 得 `eligible`（`final` 变量供匿名内部类捕获）。
   - 结果回主线程：`mainHandler.post(new Runnable() { ... })`；`run()` 内先检查 `myGen == coldStartGen && active == MainActivity.this && !isDestroyed() && !isFinishing()`。
   - **取消**：`MainActivity` 增实例字段 `private int coldStartGen;`，启动任务时 `final int myGen = ++coldStartGen;`，`onDestroy()` 里 `coldStartGen++;`。`onDestroy` 不阻塞 `join` 网络线程（最多自然超时，纯读请求无副作用）。

### 3.2 远端 JSON 严格解析与冷启动判定（写死）

`UPDATE_JSON_URL` 在 `MainActivity` 从 `private static final String` 改为包内可见 `static final String`（**字符串字面量一个字符不改**，仍指向既有 Gitee 地址；复用 `UpdateManager.fetchJson`，不新增 URL）。

`ColdStartUpdate.parse(raw: String?): JSONObject?` 返回已补 `"url"` 字段的 `JSONObject`（失败返回 `null`），必须依次满足：

1. `raw != null && !raw.startsWith("__ERR__")`，且 `JSONObject(raw)` 构造成功。
2. `val vcRaw = o.opt("versionCode")`；必须 `vcRaw is Number`（排除 String、Boolean、`JSONObject.NULL`），转 `Double` 后有限（非 NaN/Infinity，`d.isFinite()`）、为整数（`d == Math.floor(d)`）、`d >= 1.0` 且 `d <= Int.MAX_VALUE`。
3. `name = o.optString("versionName", "")`，必须 `name.isNotBlank()`。
4. `sha = o.optString("sha256", "")`，必须 `sha.matches(Regex("[0-9a-fA-F]{64}"))`（大小写 hex 都允许；非 64 位 hex 一律拒绝）。
5. `oss = o.optJSONObject("oss")?.optString("url", "")?.trim().orEmpty()`；`git = o.optJSONObject("github")?.optString("url", "")?.trim().orEmpty()`；`oss` 与 `git` 不能同时为空；选 `if (oss.isNotEmpty()) oss else git` 作为 `url`。
6. 全部满足 → `o.put("url", url)` 并返回 `o`；任何一步失败或抛异常（外层包 `try/catch (_: Throwable)`）→ 返回 `null`。

`ColdStartUpdate.shouldPrompt(raw, installedCode, ignoredCode, lastPromptCode, lastPromptAt, now): Boolean` 判定（**纯函数无副作用**）：

```
val o = parse(raw) ?: return false
val code = o.getInt("versionCode")
if (code <= installedCode) return false
if (ignoredCode > 0 && ignoredCode == code) return false
if (lastPromptCode == code && now - lastPromptAt < INTERVAL_MS) return false   // now < lastPromptAt 时差为负，自然拦截时钟回拨
return true
```

`INTERVAL_MS = 24L * 60 * 60 * 1000`（24 小时；差值 `< INTERVAL_MS` 节流，`== INTERVAL_MS` 满 24h 允许再提示）。任何 `false` 在 `MainActivity` 冷启动侧都意味着**什么都不做**：不调 `openPage`、不写 `updatePrompt`、不写 `updateHint`、不弹 toast、不改 tab、不调用 `postJs`。

### 3.3 `pref` 读取与 `updateIgnored` 忽略语义复用（写死）

`ColdStartUpdate.readPrefObject(store: DataStore?, key: String): JSONObject?`（写死解析顺序，不重复 `JSONTokener` 错解字符串）：

1. `store == null` → `null`。
2. `val rawSql = store.sqlQuery("SELECT value FROM pref WHERE key='" + key + "'")`（`key` 只传内部常量）。若 `!rawSql.startsWith("ERROR")`：解析 `JSONObject(rawSql).optJSONArray("rows")?.optJSONArray(0)`，取 `row?.optString(0)`（`null` 或 `"null"` 字符串 → 返回 null）；`optJSONArray("rows")` 长度为 0 → 返回 null。
3. 否则（`ERROR` 前缀）fallback：`val v = JSONObject(store.snapshot()).optJSONObject("prefs")?.opt(key)`，若 `v is JSONObject` 直接返回 `v`，否则返回 `null`。
4. 对第 2 步拿到的 `valueText`：`try { JSONObject(valueText) } catch (_: Throwable) { null }`（`valueText` 本身即 `pref.value` 列原文，如 `{"code":47,...}` 或 `"null"`，只需解析一次；字符串或数字会被 `JSONObject(...)` 拒绝返回 null）。整体包 `try/catch (_: Throwable)` 兜底返回 `null`。

**`updateIgnored` 复用语义**：

- 既有 `UpdatePage` 忽略写 `pref` `updateIgnored = {"code": N, "name": "..."}` 并同步 `localStorage`；恢复写 `JSONObject.NULL`。冷启动只读 `pref` 表这一份（不读也不写 WebView `localStorage`）。
- `ignoredCode = readPrefObject(store, PREF_IGNORED)?.optInt("code", 0) ?: 0`。
- 只有 `ignoredCode > 0 && ignoredCode == remoteCode` 才算命中忽略（与 `app.js:4307` 及 `UpdatePage` `ig.optInt("code") == code` 完全一致）；忽略了更低版本不影响新版本提示；`"null"` 不是 JSON 对象 → `readPrefObject` 返回 null → `ignoredCode = 0`（未忽略）。
- 冷启动检查**绝不写、不清** `updateIgnored`。

### 3.4 在途干扰判定与降级（条件写死）

主线程采集 `MainActivity.isColdStartBusy(forceIme: Boolean)` 的各分量，并**必须调用** `ColdStartUpdate.isBusy(...)`（6 个 Boolean 入参，逻辑或），不另写第二份公式：

1. `overlayOrSheet` = `sheetOpen || TabBarOverlay.isAnyOpen()`（`TabBarOverlay.isAnyOpen()` 为新增只读 getter 即 `sheets > 0`，涵盖全部 `BottomSheet` / 账本弹层 / `PromptBarView` 弹层；`sheetOpen` 为 Activity 既有字段）。
2. `menuOrConfirm` = `(menuPopover != null && menuPopover.isOpen()) || (confirmCenter != null && confirmCenter.isOpen()) || (sidebar != null && sidebar.isOverlayBusy())`（`Sidebar.isOverlayBusy()` 返回 `confirmSheet?.isOpen == true`）。
3. `pageOrReaderOpen` = `overlayOpen || nativeOverlayOpen || (sidebar != null && sidebar.isPageOpen()) || (readerScreen != null && readerScreen.isReaderOpen()) || (shareScreen != null && shareScreen.isShareOpen())`。
4. `editFocus` = `View f = currentFocus != null ? currentFocus : getWindow().getDecorView().findFocus()`，`f instanceof android.widget.EditText`（覆盖各原生输入框）。
5. `imeOpen` = `forceIme` 或（`rootView != null && rootView.getHeight() > 0` 且 `android.graphics.Rect r = new android.graphics.Rect(); rootView.getWindowVisibleDisplayFrame(r);` 后 `rootView.getHeight() - r.bottom > dp120`），其中 `dp120 = (int) (120 * getResources().getDisplayMetrics().density + 0.5f)`（底部被遮超过 120dp 视为键盘在途，规避导航栏误判）。
6. `forceDegraded` = `pendingLedger || (getIntent() != null && getIntent().getStringExtra("page") != null) || sidebar == null`（`open=ledger` 快捷方式记账意图、`page` 深链直达其它页、原生侧栏关闭）。

`ColdStartUpdate.isBusy` 公式固定为 `overlayOrSheet || menuOrConfirm || pageOrReaderOpen || editFocus || imeOpen || forceDegraded`。

**降级动作**（`busy == true`）：

- 调 `ColdStartUpdate.writePref(ds, ColdStartUpdate.PREF_HINT, new JSONObject().put("code", code).put("name", versionName).put("json", raw).put("at", now))` 持久化 `updateHint`（失败忽略，不重试；在后台线程写入最简）。
- 不弹页、不 toast、不抢焦点、不切 tab、不收键盘、**不启动轮询定时器等 busy 结束**（本次冷启动即以此入口标记收尾，判定口径对应 A3“降级为入口标记”）。

### 3.5 非在途主动提示动作（写死）

当 `eligible && !busy` 时，在 UI 线程执行 `sidebar.openUpdateFromColdStart(raw)`（`sidebar != null` 已由 `forceDegraded` 保证；若仍为空则空安全跳过）。

`Sidebar.openUpdateFromColdStart(raw: String): Boolean` 内部（写死）：

1. 若 `nav.current() == SidebarPageId.UPDATE` 且 `pageHost.childCount > 0`：复用栈顶 child（不重复 push）；否则调既有 `openPage(SidebarPageId.UPDATE)`。取 `val page = pageHost.getChildAt(pageHost.childCount - 1) as? UpdatePage ?: return false`。
2. `val ok = page.seedAvailable(raw)`；若 `ok` 为 true，从 `ColdStartUpdate.parse(raw)?.optInt("versionCode", 0) ?: 0` 取 `code`（>0 时），调 `ColdStartUpdate.writePref(deps.store, ColdStartUpdate.PREF_PROMPT, JSONObject().put("code", code).put("at", System.currentTimeMillis()))`（写失败也返回 true，因为页面已经展示）。
3. 返回 `ok`。既有 `openPage(id: SidebarPageId)` 签名与行为保持不变。

### 3.6 `UpdatePage.seedAvailable` 与 `load()` 消费 `updateHint`（状态机写死）

`UpdatePage` 新增公开方法：

```kotlin
/** 冷启动 / 入口标记注入远端 JSON：不发网络检查、不自动下载。返回 true 表示采纳为 available。 */
fun seedAvailable(raw: String): Boolean
```

判定顺序（主线程）：

1. 若 `phase` 为 `"downloading"`、`"verifying"`、`"ready"` → **返回 false**（已有下载进度或已下好待安装包优先，绝不覆盖成 `available`）。
2. `val o = ColdStartUpdate.parse(raw) ?: return false`；`val code = o.optInt("versionCode", 0)`。
3. 若 `code <= deps.versionCode` → 返回 false。
4. 若 `snapshot()?.optJSONObject("prefs")?.optJSONObject("updateIgnored")?.let { it.optInt("code", 0) == code && code > 0 } == true` → 返回 false。
5. 通过：`info = o`、`error = ""`、`ignoredHit = false`、`phase = "available"`、`render()`，返回 **true**（`checkedAt` 保持原值即可，`available` 分支不渲染它）。

**`load()` 末尾追加两段**（紧跟既有 `render(); syncNativeState()` 之后）：

1. 权限收敛：若 `phase == "ready"` 且 `!canInstallNow()`（复用 `onPageResume` 内的权限判定私有 helper `private fun canInstallNow(): Boolean`，异常返回 false），则 `phase = "need_permission"; render()`。
2. 消费 `updateHint`：
   - 若当前 `phase` 为 `"downloading"`、`"verifying"`、`"ready"` → **不读也不清** `updateHint`（保留到安装完或取消下载后再进页面时消费）。
   - 读 `h = ColdStartUpdate.readPrefObject(deps.store, ColdStartUpdate.PREF_HINT)`：为 null → 不做事。
   - `h` 非 null：调 `seedAvailable(h.optString("json", ""))`；随后无论 `seedAvailable` 返回 true（已展示）还是 false（已被忽略 / 已非新版 / JSON 坏的死标记），都调 `writePrefs(JSONObject().put("updateHint", JSONObject.NULL))` 清除标记。**消费过程不写 `updatePrompt`、不弹 toast**。

### 3.7 需求 2：`UpdatePage` 从系统安装权限设置返回的状态机（写死）

`UpdatePage` 新增公开方法：

```kotlin
fun onPageResume()
```

`Sidebar` 新增公开方法 `fun onTopPageResume()`：取 `pageHost.getChildAt(pageHost.childCount - 1) as? UpdatePage`，非 null 且 `isAttachedToWindow` 时调 `it.onPageResume()`。

`MainActivity.onResume()` 在既有 `if (updater != null) updater.syncInstalled();` 之后加 `if (sidebar != null) sidebar.onTopPageResume();`。

`UpdatePage.onPageResume()` 判定顺序（**主线程执行，无去抖、无新字段**）：

1. 若 `!isAttachedToWindow` → return。
2. 调 `applyInstallPermission(canInstallNow(), deps.updateState())`（`deps.updateState()` 外包 try，异常传 `""`）。

私有 `canInstallNow()`：

```kotlin
private fun canInstallNow(): Boolean = try {
    android.os.Build.VERSION.SDK_INT < 26 || context.packageManager.canRequestPackageInstalls()
} catch (_: Throwable) { false }
```

- **API < 26（Android 7.x，minSdk 24）**：恒为 `true`（无按应用安装未知来源开关，与 `UpdateManager.install()` 的 `SDK_INT >= 26` 判断一致）。
- **API ≥ 26**：调 `PackageManager.canRequestPackageInstalls()`；抛 `SecurityException` 或任何异常 → `false`（显示「去设置」，不崩、不 toast）。

公开 `applyInstallPermission(canInstall: Boolean, nativeStateRaw: String)`（写死，幂等，供 `onPageResume` 与单测共用）：

1. 解析 `nativeStateRaw` 得 `st`（失败/空 → `"idle"`）。
2. `st == "downloading" || st == "verifying"` → 调既有 `syncNativeState()` 同步进度与轮询后 return（**权限不改下载/校验态**）。
3. `st == "ready"` → `val target = if (canInstall) "ready" else "need_permission"`；若 `phase != target` 则 `phase = target; error = ""; render()`；return。
   - 这一条同时满足：未授权去设置后未开权限返回 → `phase="need_permission"` 按钮仍「去设置」（A6）；开了权限返回 → `phase="ready"` 按钮变「安装」（A6）；已在 `ready` 但权限被外部撤销后返回 → 也正确变回「去设置」。
4. 其它 `st`（`idle` / `failed`）→ **不改 `phase`**（不触发联网检查、不改写 `available`、不弹 toast），直接 return。

---

## 4. 文案（逐条定稿，不含“待定”）

**新增文案仅 1 条**，其余全部逐字复用既有文案：

| 场景 | 文案 | 样式 token |
|---|---|---|
| 降级标记：设置页「更新」行副标题 | `有新版本 v<versionName>`（例：`有新版本 v0.41.4`，拼接为 `"有新版本 v" + name`） | 既有 `keyValueRow` 值 `TextView`：`T.font.body` + `T.color.ink` |
| 冷启动/消费标记打开 `UpdatePage` 提示标题 | `有新版本 v<versionName>` | 既有 `UpdatePage` 原样（`T.font.body` + `T.color.ink`） |
| 冷启动/消费标记 `UpdatePage` 主按钮 | `下载`（`phase="available"` 既有 label） | 既有 `primaryButton`：`T.font.body`、`T.color.onAccent` 字、`T.color.accent` 底 |
| 忽略入口 | `忽略这个版本` | 既有 `T.font.caption` + `T.color.ink3` |
| 授权返回已授权且原生 `ready` | `安装`（`phase="ready"` 既有 label） | 既有 `primaryButton` |
| 未授权返回（原生 `ready`） | `去设置`（`phase="need_permission"` 既有 label） | 既有 `primaryButton` |

**严禁改动的既有文案（逐字保留）**：`UpdatePage` 全部字符串与 `label` `when` 全表（`"取消"`、`"下载"`、`"取消下载"`、`"正在校验"`、`"安装"`、`"去设置"`、`"重试"`、`"检查更新"`，以及 `"连不上更新服务器"`、`"更新信息不完整"`、`"已是最新版本"`、`"已忽略"`、`"已恢复提醒"`、`"写不进去"`、`"打不开设置"`、`"安装器打不开"`、`"已交给系统安装器"` 等）；`SettingsPage` 的 `"下载中"`、`"校验中"`、`"待安装"`、`"上次失败"`、`"检查更新"`。

**静默规则**：冷启动失败、已最新、已忽略、24h 节流时**不出现任何文案**（无 toast、无弹层、无红字）。`check()` 函数一行不改（保证手动「检查更新」路径与文案绝对零变化）。不新增任何 Android `Toast`、不发声效/震动。

---

## 5. 视觉（只引用既有 token）

本设计不新增界面、不新增色值、不新增字体、不新增圆角、不新增图标、不新增动画：

- 复用 `UpdatePage`（`SidebarPage` 既有 `contentScroll` + `addCard` + `primaryButton`）与 `SettingsPage` 既有 `addCard { keyValueRow(...) }`：卡片背景 `T.color.surface`、圆角 `T.radius.card`、卡片内边距 `T.space.l`、卡片间距 `T.space.m`、主按钮 `T.color.accent` 底 / `T.color.onAccent` 字 / `T.radius.pill` 圆角（全部来自现状）。
- 设置页标记行副标题就是 `keyValueRow` 默认的值 `TextView`（`T.font.body` + `T.color.ink`），不加红点、不加 badge 新 View、不改颜色。
- 深浅色双主题：`T.color.*` 既有资源自动跟随墨黑/纸白与 `uiMode`；`Sidebar` 主题 `recreateForScheme()` 时进程级闸门保证冷启动不重查也不重弹。
- 无新增视觉态，**不需要 `shots/*.png`**，不引入 OpenMotion 工程本体。

---

## 6. 空态 / 异常 / 边缘

| # | 场景 | 行为（写死） |
|---|---|---|
| E1 | 断网 / 超时 / DNS 失败 / HTTP ≥ 400（`fetchJson` 返回 `__ERR__...`） | 静默结束；不弹页、不 toast、不写 `updatePrompt`、不写 `updateHint`；不阻塞启动 |
| E2 | 返回体非 JSON / 空串 / 非对象 JSON / 超 64KB 截断 | 静默结束（同 E1） |
| E3 | `versionCode` 缺失、`null`、布尔、字符串 `"47"`、`0`、负数、非整数 `46.5`、超 `Int.MAX_VALUE` | 静默结束（严格要求正整数 JSON Number） |
| E4 | `versionName` 缺失或空白字符串 | 静默结束 |
| E5 | `sha256` 缺失、非 64 位、含非 hex 字符（含 `0x` 前缀） | 静默结束；绝不进入下载 |
| E6 | `oss.url` 与 `github.url` 都空（节点缺失/`null`/非对象/url 空白字符串） | 静默结束 |
| E7 | `notes` 缺失 / 非数组 / 空数组 / 超长文本；`versionName` 超长 | **不拦截提示**：`UpdatePage.render()` 既有分支处理，超长文本由既有 `TextView` 换行 + `ScrollView` 自适应，不新增样式 |
| E8 | `versionCode <= deps.versionCode` | 静默结束，不写任何 `pref` |
| E9 | 命中 `updateIgnored.code == code` | 静默结束，不写 `updatePrompt` / `updateHint`；手动「检查更新」仍能看到新版并可恢复提醒（既有 `check()` 不动） |
| E10 | 同版本 24h 内再次冷启动 | 后台仍查一次（进程首启一次），但不弹页；满 24h（含 `elapsed == INTERVAL_MS`）未忽略且未安装可再弹 1 次；远端发更高 `versionCode` 不等 24h 立即弹 |
| E11 | 时钟回拨 `now < lastPromptAt` | `now - lastPromptAt < INTERVAL_MS` 为 true → 节流不弹 |
| E12 | 弹层 / 菜单 / 确认卡 / 键盘 / `EditText` 焦点 / 阅读器 / 分享页 / 任一子页在途 | 走降级：只写 `updateHint`，不抢焦点、不弹页、不写 `updatePrompt` |
| E13 | `open=ledger` 或 `page` 深链启动、`flag.sidebar=false`（`sidebar == null`） | 后台仍查一次，但强制降级只写 `updateHint`；`flag.sidebar=false` 的旧 WebView 界面本身不显示原生标记，也不改旧 JS 行为 |
| E14 | 冷启动回调前 Activity 已销毁或正在重建 | `coldStartGen` / `active` / `isDestroyed` 检查失败直接丢弃，不崩、不弹；`tryAcquireProcess` 已置位故新实例不重发请求 |
| E15 | 用户已在 `UpdatePage`（或其它 `Sidebar` 子页）时冷启动回调到达 | `isPageOpen() == true` → busy → 只写 `updateHint`（不叠页面）；之后手动重进 `UpdatePage` 时若在非下载态自动消费 |
| E16 | 消费 `updateHint` 时原生正在下载 / 已有 `ready` 包 | `load()` 先 `syncNativeState()` 后判 `phase` 为下载/安装中 → 跳过消费与清除；等包处理完后再进更新页自然消费 |
| E17 | 跳系统设置未开权限返回 | `canRequestPackageInstalls()` false → 原生 `ready` 时按钮为「去设置」（A6） |
| E18 | 跳系统设置开启权限返回 | `canRequestPackageInstalls()` true 且原生 `ready` → `phase = "ready"` 按钮「安装」，点击走既有 `install()` |
| E19 | `canRequestPackageInstalls()` 抛 `SecurityException` / 运行时异常 | catch 返回 false → 「去设置」，不崩溃不 toast |
| E20 | API 24 / 25 设备返回更新页 | `canInstall` 恒 true；原生 `ready` 时显示「安装」 |
| E21 | `pref` 表尚未 ready / local 回滚模式 / 读取抛异常 | `readPrefObject` 返回 null（无记录兜底），不崩；`updateIgnored` 读不到视为未忽略（与 `UpdatePage` `snapshot()` 读不到时一致） |
| E22 | 360dp 窄屏 / 挖孔屏 / 深色浅色切换 | 完全沿用 `SidebarPage` 既有边距与 `WindowInsets` 适配，零新增布局 |

---

## 7. 验收标准（可判真假，覆盖 A1–A7）

测试文件统一为 `app/src/test/java/com/orangefish/lilcount/UpdateColdStartTest.kt`（Robolectric `@RunWith(RobolectricTestRunner::class)`，`@SQLiteMode(SQLiteMode.Mode.NATIVE)`（同 `ReaderSettingsTest`），默认 `@Config(sdk = [34])`，API 25 用例单独标 `@Config(sdk = [25])`；不新增测试依赖）。

- **A1（冷启动有新版且未忽略 → 可见提示，绝不自动下载/安装）**：
  合法新版 JSON（`versionCode = 47`、`versionName = "0.41.4"`、64 位 hex `sha256`、`oss.url` 非空、`deps.versionCode = 46`、`updateIgnored` 空、`updatePrompt` 空）：
  - 通过 `Sidebar.openUpdateFromColdStart(raw)` 进入（真实 `Sidebar` + `SidebarDeps`）：断言 `sidebar.isPageOpen() == true`，栈顶是 `UpdatePage` 且渲染出文本 `"有新版本 v0.41.4"` 与主按钮 `TextView`（`text == "下载"`、`contentDescription == "下载"`）；`pref` `updatePrompt` 已写入且 `code == 47`。
  - **断言无任何自动下载/安装**：`updateDownload` 与 `updateInstall` 计数 lambda 均为 **0**，原生下载状态未变（无 `startDownload` 调用）；随后模拟点击该「下载」`TextView` 才使 `updateDownload` 计数变为 1。
- **A2a（远端版本 ≤ 已装 → 零提示）**：`versionCode = 46` 或 `45` 时 `shouldPrompt` false、`seedAvailable` false；不写 `updatePrompt` / `updateHint`、不打开 `Sidebar` 页面、不弹 toast。
- **A2b（已被忽略 → 零提示）**：预写 `updateIgnored = {"code":47,"name":"0.41.4"}` → `shouldPrompt` false、`seedAvailable` false；`updateIgnored` 为 `{"code":46,...}`（只忽略旧版）→ 对 47 恢复 true；`updateIgnored` 写 `JSONObject.NULL`（落库 `"null"`）→ 不视为忽略。手动路径不受影响见 A5。
- **A2c（检查失败与字段缺失/非法 → 全程静默）**：`parse` / `shouldPrompt` 对 E1–E6 全部坏例（`null`、`__ERR__...`、`"not json"`、`"{}"`、缺 `versionCode`、`0`、`-1`、`"46.5"`、`46.5`、布尔 `true`、超 Int 上限、`versionName=""`、`sha256` 63 位或含 `g`、`oss={}` 且 `github={}` 或缺失）返回 null / false；`MainActivity` 冷启动在 `eligible == false` 分支提前 return，不弹页、不 toast、不写 `pref`。
- **A3（有弹层或键盘在途 → 不抢焦点，按降级口径判定）**：
  - `ColdStartUpdate.isBusy` 六参数真值表：全 false → false，每个入参单独为 true → true。
  - 降级落 `updateHint` 后：
    - 构造 `SettingsPage(ctx, deps).apply { attach() }`，断言 View 树中存在 `tag == "settings-update-value"` 且文本为 `"有新版本 v0.41.4"` 的 `TextView`；当原生 `updateState` 为 `"downloading"` 时该行仍显示 `"下载中"`（原生状态优先）。
    - 新建 `UpdatePage(ctx, deps).apply { attach() }`（消费标记）：断言显示「下载」按钮与新版标题，`readPrefObject(ds, "updateHint") == null`；若预先把 `updateIgnored` 设为同 `code`，消费后仍不显示新版卡且死标记被清除。
- **A4（同版本不重复骚扰 + 进程内只查一次）**：
  - 进程闸门：`tryAcquireProcess()` 首次 true、第二次 false；`resetForTest()` 后恢复 true。
  - 24h 频次：同 `code` 在 `lastAt + INTERVAL_MS - 1` 时 `shouldPrompt` false，在 `lastAt + INTERVAL_MS` 时为 true；`now < lastAt`（回拨）为 false；不同更高 `code` 即使间隔 < 24h 也为 true。
  - 冷启动重入/重建：生产代码先判 `coldStartRestore` 再调 `tryAcquireProcess()`，`Activity.recreate()` 不触发第二次 `fetchJson`（由单测断言 `tryAcquireProcess` 语义 + 代码走查确认原生后台请求只在 `maybeStartColdStartUpdate` 一处且受该闸门保护）。
- **A5（手动「检查更新」路径与文案零变化）**：
  - 源码核对：`UpdatePage.check()` 在 `git diff` 中 0 改动；`UpdateManager.java` 与 `app/assets/**` 0 改动。
  - 行为单测：无 `updateHint` 时 `SettingsPage`「更新」行副标题仍为 `"检查更新"`；新建 `UpdatePage` 主按钮初始为 `"检查更新"`，点击后调用 `deps.updateCheck()` stub（返回 `"__ERR__offline"`）并驱动主线程 idle 后，UI 显示 `"连不上更新服务器"`、按钮变 `"重试"`；手动检查返回已被 `updateIgnored` 忽略的远端版本时仍进入 `phase="available"` 且显示 `"恢复提醒"`（既有手动语义不变）。
- **A6（授权安装权限返回自动刷新 `phase`）**：
  - 直接调用 `applyInstallPermission(canInstall, nativeRaw)` 验证幂等映射：`applyInstallPermission(false, readyRaw)` → `phase == "need_permission"`、主按钮文本 `"去设置"`；`applyInstallPermission(true, readyRaw)` → `phase == "ready"`、主按钮文本 `"安装"`；反向再切回 `false` → 回到 `"去设置"`。原生 `downloading` 时任意 `canInstall` → 不被覆盖为非下载态。
  - 验证 `onPageResume()` 真实接线（`@Config(sdk=[34])`）：把 `UpdatePage` 加进 Robolectric Activity 的 contentView（`isAttachedToWindow == true`），`deps.updateState` 返回 `readyRaw` 且原生尚未显示 `need_permission`；调用 `onPageResume()` 断言内部读取 `deps.updateState()` 与当前权限后落到 `"ready"` 或 `"need_permission"` 二者之一（具体取决于 PackageManager 权限值），再用反射把权限路径固定或断言 `onPageResume` 后按钮文本 ∈ `{"安装", "去设置"}` 且与随后一次 `applyInstallPermission(权限值, readyRaw)` 一致。
  - API 口径：API 25（`@Config(sdk=[25])`）下把 `UpdatePage` attach 后调用 `onPageResume()`，`ready` 时按钮必为 `"安装"`（`canInstallNow()` 恒 true）；API 34 下 `canRequestPackageInstalls()` 异常时 catch 为 false（代码审查确认 `canInstallNow` 的 catch 分支）。
- **A7（全量单测绿 + 行为级先红）**：
  - **先红**（只含新测试文件、生产代码未改）：运行 `.\gradlew.bat :app:testDebugUnitTest --tests "com.orangefish.lilcount.UpdateColdStartTest" --no-daemon --console=plain --max-workers=1` → **`compileDebugUnitTestKotlin` 编译成功**，测试执行期至少 **5 个** `@Test` 失败（`AssertionError`，含测试把缺失接缝包装成的 `AssertionError("seam missing", cause)`），而非编译错误或测试类初始化失败。贴原始失败输出。
  - **后绿**：全量 `.\gradlew.bat :app:testDebugUnitTest --rerun-tasks --no-daemon --console=plain --max-workers=1` 退出码 0，解析 `app/build/test-results/testDebugUnitTest/TEST-*.xml` 汇总 `failures="0" errors="0"`，贴原始输出与 XML 统计。
- **A8（范围与脱敏门禁）**：`git diff --name-only` 与 `git status --short` 仅含 §8.1 允许的 7 个文件；`git diff --numstat` 生产新增 ≤150 行、测试新增 ≤200 行；`app/assets/**`、`UpdateManager.java`、`AndroidManifest.xml`、Gradle 配置零 diff；`AGENTS.md §10.6` 三条命令原始输出贴回执（本任务新增行 0 命中）。

---

## 8. 影响面与实现契约（S2 worker 唯一合同）

### 8.1 文件所有权（只允许改/建这 7 个文件）

| 文件 | 操作 | 允许改动范围（精准修改，不顺手改格式与无关注释） |
|---|---|---|
| `app/src/com/orangefish/lilcount/ColdStartUpdate.kt` | 新建（pi） | `object ColdStartUpdate`（签名见 §8.2）：闸门、`parse`、`shouldPrompt`、`isBusy`、`readPrefObject`、`writePref`（建议 ≤50 行） |
| `app/src/com/orangefish/lilcount/MainActivity.java` | 修改（pi） | ① `UPDATE_JSON_URL` 去 `private`（字面量不变）；② 字段 `coldStartGen`、`coldStartRestore` 及 `onCreate` 赋值；③ `boot()` 末尾 `web.loadUrl` 后加 `maybeStartColdStartUpdate();`；④ `onResume()` 加 `if (sidebar != null) sidebar.onTopPageResume();`；⑤ `onDestroy()` 加 `coldStartGen++;`；⑥ 私有 `maybeStartColdStartUpdate()` 与 `isColdStartBusy(boolean forceIme)`（生产总新增 ≤42 行） |
| `app/src/com/orangefish/lilcount/ui/Sidebar.kt` | 修改（pi） | 新增 `openUpdateFromColdStart`、`onTopPageResume`、`isOverlayBusy`（≤14 行；不改既有 `openPage`） |
| `app/src/com/orangefish/lilcount/ui/pages/UpdatePage.kt` | 修改（pi） | 新增 `seedAvailable`、`onPageResume`、`canInstallNow`、`applyInstallPermission` 与 `load()` 末尾两段；**`check()`、`render()`、`download()`、`install()`、`syncNativeState()`、`startPoll()`、`onDetachedFromWindow()` 一行不改**（≤34 行） |
| `app/src/com/orangefish/lilcount/ui/pages/SettingsPage.kt` | 修改（pi） | `updateSummary()` 增加 `updateHint` 回落判断 + 「更新」row 的 `getChildAt(1).tag = "settings-update-value"`（≤9 行） |
| `app/src/com/orangefish/lilcount/ui/TabBar.kt` | 修改（pi） | `object TabBarOverlay` 内加 `@JvmStatic fun isAnyOpen(): Boolean = sheets > 0`（1 行，不改计数逻辑） |
| `app/src/test/java/com/orangefish/lilcount/UpdateColdStartTest.kt` | 新建测试（pi） | §8.4 测试集（新增 ≤200 行） |

生产新增预算合计约 `50 + 42 + 14 + 34 + 9 + 1 = 150`（硬上限 **≤150 行新增**）。`check()` 不动可省去共用解析重构，控制行数；若实现时确会超 150 行，先 `escalation` 说明归因，不自行超写。

**明确不改**：`PageKit.kt`（`SidebarDeps` 构造参数与字段完全不动，`MainActivity:647` 的位置参数列表不动）、`UpdateManager.java`、`app/assets/**`、`AndroidManifest.xml`、所有 Gradle 文件、`build.ps1`、`PROJECT.md`、`docs/**`、`AGENTS.md`、M1/M2 与 `AgentMarkdown` 相关文件。

### 8.2 接缝签名（逐字合同）

`app/src/com/orangefish/lilcount/ColdStartUpdate.kt` 顶层声明 **`object ColdStartUpdate`**（Java 侧一律以 `ColdStartUpdate.xxx(...)` 静态调用，`@JvmStatic` 全加）：

```kotlin
package com.orangefish.lilcount

import org.json.JSONObject

object ColdStartUpdate {
    const val PREF_PROMPT = "updatePrompt"
    const val PREF_HINT = "updateHint"
    const val PREF_IGNORED = "updateIgnored"
    const val INTERVAL_MS: Long = 24L * 60 * 60 * 1000

    @JvmStatic fun tryAcquireProcess(): Boolean
    @JvmStatic fun resetForTest()

    /** 严格校验通过返回已补 "url" 字段的 JSONObject；任何字段不合格或异常返回 null。 */
    @JvmStatic fun parse(raw: String?): JSONObject?

    @JvmStatic
    fun shouldPrompt(
        raw: String?,
        installedCode: Int,
        ignoredCode: Int,
        lastPromptCode: Int,
        lastPromptAt: Long,
        now: Long
    ): Boolean

    /** 6 个在途布尔任一为 true 即返回 true。 */
    @JvmStatic
    fun isBusy(
        overlayOrSheet: Boolean,
        menuOrConfirm: Boolean,
        pageOrReaderOpen: Boolean,
        editFocus: Boolean,
        imeOpen: Boolean,
        forceDegraded: Boolean
    ): Boolean

    /** 读 pref 表 JSON 对象值：不存在 / "null" / 非对象 / 出错一律返回 null，不抛异常。 */
    @JvmStatic fun readPrefObject(store: DataStore?, key: String): JSONObject?

    /** 经 DataStore.dataApply 写 prefs.set；store 为 null 或异常静默返回 false。 */
    @JvmStatic fun writePref(store: DataStore?, key: String, value: Any?): Boolean
}
```

`Sidebar.kt` 新增公开方法：

```kotlin
fun openUpdateFromColdStart(raw: String): Boolean
fun onTopPageResume()
fun isOverlayBusy(): Boolean
```

`UpdatePage.kt` 新增公开方法（仅 `canInstallNow` 为私有，其余公开，无构造参数变化）：

```kotlin
fun seedAvailable(raw: String): Boolean
fun onPageResume()
fun applyInstallPermission(canInstall: Boolean, nativeStateRaw: String)
```

`TabBarOverlay` 新增：

```kotlin
@JvmStatic fun isAnyOpen(): Boolean
```

`MainActivity` 新增私有接缝（测试可用反射调用）：

```java
private void maybeStartColdStartUpdate()
private boolean isColdStartBusy(boolean forceIme)
```

**`isColdStartBusy(forceIme)` → `ColdStartUpdate.isBusy` 六参映射**：严格按 §3.4 第 1–6 条表达式逐个传入（`forceIme` 只并入第 5 个参数 `imeOpen`）。

**谁写 wiring（接线归属）**：全部由本单 worker 一人完成（单 worker 串行）。`MainActivity` 负责 `maybeStartColdStartUpdate`（`rootView.post` → daemon 线程等 `store.isReady` ≤1500ms → `UpdateManager.fetchJson(UPDATE_JSON_URL)` → 后台读 `ignoredCode` / `lastPromptCode` / `lastPromptAt`（经 `ColdStartUpdate.readPrefObject`）算 `shouldPrompt` → `mainHandler.post` 校验 `myGen` 与生命周期 → `!eligible` return → `isColdStartBusy(false)` 为 true 写 `updateHint`（后台或主线程写均可）、为 false 调 `sidebar.openUpdateFromColdStart(raw)`）；`Sidebar` 负责导航、页面实例与 `onResume` 栈顶转发；`UpdatePage` 负责页面状态机与权限判定；`SettingsPage` 负责副标题读取。**不碰 `SidebarDeps`**。

### 8.3 `lastPrompt` 与 `ignoredCode` 在 `MainActivity` 的读取约定

- `lastPromptObj = ColdStartUpdate.readPrefObject(ds, ColdStartUpdate.PREF_PROMPT)`；`lastPromptCode = lastPromptObj != null ? lastPromptObj.optInt("code", 0) : 0`，`lastPromptAt = lastPromptObj != null ? lastPromptObj.optLong("at", 0L) : 0L`（`lastPromptCode == 0` 不命中 `lastPromptCode == code`，故 0 默认值安全）。
- `ignoredCode`：`JSONObject ig = ColdStartUpdate.readPrefObject(ds, ColdStartUpdate.PREF_IGNORED)`，`ig != null ? ig.optInt("code", 0) : 0`。
- `installedCode`：调 `MainActivity` 既有 `versionCode()` 方法。
- 写 `updateHint` 的 JSON 键名严格为 `code`、`name`、`json`、`at`（`json` 放原始 `raw` 字符串，`JSONObject.put` 自动转义；`name` 从 `parse(raw)` 结果取 `optString("versionName", "")`）。
- `writePref(store, key, value)` 实现公式：`store?.dataApply(JSONObject().put("op", "prefs.set").put("prefs", JSONObject().put(key, value)).toString())` 返回值 `in setOf("ok", "queued")`，异常或 null 返回 false。

### 8.4 测试设计与“行为级先红”方案（A7 硬约束）

**禁止用“引用不存在的新类/新方法导致编译失败”来冒充先红。** 项目已有反射先例（`ReaderWorkspaceTest.kt:377`）。测试文件**只直接引用既有类型**（`UpdatePage`、`SettingsPage`、`Sidebar`、`SidebarDeps`、`TabBarOverlay`、`DataStore` 等），所有对 `ColdStartUpdate` 的调用与对 `UpdatePage` 新方法/`Sidebar` 新方法的调用都经测试内辅助函数用 `Class.forName` / `getMethod` 反射，并用 `try/catch (Throwable t) { throw AssertionError("seam missing or failed", t) }` 包成 `AssertionError`（或内层 `InvocationTargetException` 的 target 是 `AssertionError` 则直接抛出）。生产实现完成后同样跑这些测试即转绿。

测试用例最低覆盖（控制在 8–10 个 `@Test`，≤200 行）：

1. `parseStrictGoodAndBad`：反射调 `ColdStartUpdate.parse(String)` → 好 JSON 返回非 null 且 `optString("url")` 为 oss（或 git fallback）地址；E1–E6 坏例全部返回 null（未实现 → `AssertionError`）。
2. `shouldPromptTruthTable`：反射调 `shouldPrompt`（参数类型 `String::class.java, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, Long::class.javaPrimitiveType, Long::class.javaPrimitiveType`）→ A1/A2a/A2b/A4/E10/E11 全部断言。
3. `isBusyTruthTable`：反射调 `isBusy`（6 个 `Boolean::class.javaPrimitiveType` 参数）→ 6 个位置轮流 true 均 true，全 false 为 false（A3）。
4. `seedAvailableOpensAvailableWithoutAutoDownload`：构造 `SidebarDeps`（`updateDownload` / `updateInstall` 计数 lambda）与 `UpdatePage`，反射调 `seedAvailable` → 返回 true，递归找 `"下载"` 与 `"有新版本 v0.41.4"` `TextView`，下载计数为 0；点击「下载」`TextView` 后下载计数为 1（A1）。再测原生 `updateState` 为 `ready` 且 `attach()` 已同步后 `seedAvailable` 返回 false（E16）。另用真实 `Sidebar`（挂到 Robolectric Activity 的 contentView）反射调 `openUpdateFromColdStart` 验证 `isPageOpen() == true` 与 `readPrefObject(ds, "updatePrompt")?.optInt("code") == 47`（覆盖 A1 集成路径）。
5. `hintShownInSettingsAndConsumedByUpdatePage`：`ds.dataApply` 写 `updateHint` → `SettingsPage` `attach()` 后遍历找 `tag == "settings-update-value"` 且文本 `"有新版本 v0.41.4"`（A3 入口标记）；再新建 `UpdatePage` 并 `attach()` 消费后 `readPrefObject(ds, "updateHint") == null` 且显示「下载」（A3 消费）。另测 `updateState = downloading` 时 `SettingsPage` 仍显示 `"下载中"`。
6. `permissionRefreshBothDirectionsAndOnResume`：反射或直接调 `applyInstallPermission`（参数 `Boolean::class.javaPrimitiveType, String::class.java`）→ `ready + false` 主按钮 `"去设置"`；`ready + true` 主按钮 `"安装"`；`downloading` 任意权限保持下载态（A6）。另测 `onPageResume`（把 `UpdatePage` 加进 Robolectric Activity 的 contentView 确保 `isAttachedToWindow` 为 true）在 API 25（`@Config(sdk=[25])`）下 `ready` 变为「安装」；API 34 下调用后按钮为 `"安装"` 或 `"去设置"` 且不崩。
7. `processGateAndManualCheckUnchanged`：反射 `tryAcquireProcess` / `resetForTest`（A4 进程一次）；`UpdatePage` 初始按钮 `"检查更新"`，点击后 `deps.updateCheck` stub 返回 `"__ERR__offline"`，等待后台 `lilcount-update-check` 线程完成并 `ShadowLooper.runUiThreadTasksIncludingDelayedTasks()` 后 UI 显示 `"连不上更新服务器"` 与按钮 `"重试"`；手动返回被忽略同版本仍显示 `"恢复提醒"`（A5）。

**先红验证命令（worker 必须先跑并贴原始输出）**：

```powershell
# 仅当前 PowerShell 会话临时设置（规避本机 JDK17 Robolectric C2 崩溃），不 setx、不写 profile
$env:JAVA_TOOL_OPTIONS = "-XX:TieredStopAtLevel=1"
# 第 1 步：只新建测试文件（生产零改动），跑目标测试类
.\gradlew.bat :app:testDebugUnitTest --tests "com.orangefish.lilcount.UpdateColdStartTest" --no-daemon --console=plain --max-workers=1
# 期望：compileDebugUnitTestKotlin / compileDebugUnitTestJavaWithJavac 成功，测试执行后 BUILD FAILED，
# XML 中 >=5 个 testcase 含 <failure>（AssertionError: seam missing or failed），非 compile 失败。

# 第 2 步：实现生产代码，跑全量
.\gradlew.bat :app:testDebugUnitTest --rerun-tasks --no-daemon --console=plain --max-workers=1
```

### 8.5 假设（实现前必须复述；错了停手 `escalation`）

1. 基线 `main` HEAD（`7f67070` + 协调者合入的本 spec）上既有单测全绿；本机若遇 JDK17 Robolectric C2 崩溃，允许在运行测试的**当前 PowerShell 会话临时**设 `$env:JAVA_TOOL_OPTIONS="-XX:TieredStopAtLevel=1"`（不 `setx`、不写 `$PROFILE`、不写项目文件、不新增其它变量名）。
2. `MainActivity` 中 `open=ledger` 由 `handleIntent` 设置 `pendingLedger`；`coldStartRestore` 在 `onCreate` 里 `savedStack` 局部变量定义之后、`restoreUiState` 调用前后均可，但必须在 `reloadTab = null; reloadStack = null;` **之前**读取 `reloadTab`/`reloadStack`（写死位置：`restoreUiState(savedTab, savedStack);` 之前加一行赋值）。
3. `DataStore` 在 `boot()` 早期创建（`MainActivity` 内 `dataStore = reusedDs ?: new DataStore(...)`），后台线程在首次 `rootView.post` 后运行；`sqlQuery` 在 `local` 模式或未 ready 返回 `"ERROR..."` 字符串，`snapshot()` 在 DB 连接未建立时返回空 `prefs`。
4. `Migration.jsonText` 将 `JSONObject.NULL` 写成 `"null"`；`pref` 表 `value` 列存的是 JSON 文本。`SqlTool.run` 把 `value` 列原样放进 `JSONArray` 字符串元素，故 `row.optString(0)` 拿到的就是 `pref.value` 原文（如 `{"code":47,"at":...}` 或 `"null"`），直接 `JSONObject(valueText)` 解析一次即可。
5. `UpdatePage` 在 `applicationContext` 下 `context.packageManager.canRequestPackageInstalls()` 在 API 25 分支不会执行（`Build.VERSION.SDK_INT < 26 || ...` 短路），API 25 测试稳定 true；`isAttachedToWindow` 需把 View 加入 Activity 窗口层级才为 true。
6. Robolectric 4.14.1 `sdk = [34]` 与 `sdk = [25]` 可用，不新增测试依赖，不改 `testOptions`。测试 `Sidebar` 挂窗口时注意 `Sidebar` 内部 `post { registerBack() }` 与 `BackDispatcher` 全局状态，测试 `@After` 中调 `BackDispatcher.reset()` 与 `TabBarOverlay.reset()` 清理避免污染其它测试。
7. 需要就绪 `DataStore` 的测试复用 `ReaderSettingsTest` 模式：类上加 `@SQLiteMode(SQLiteMode.Mode.NATIVE)`，`@Before` 删除 `filesDir/lilcount.db` 及 `-wal`/`-shm`，用 `CountDownLatch(1)` 构造 `DataStore(appCtx) { latch.countDown() }`，`ds.dataBootstrap("{\"ledger\":[],\"portfolio\":[],\"prefs\":{}}")`（或直接等 `onReady` 回调，参考 `ReaderSettingsTest.openStore` 前 15 行原样写法），确保 `latch.await(10, TimeUnit.SECONDS)` 且 `ds.isReady` 后再读写 `pref`；`@After` 调 `ds.shutdown()`。若 `DataStore` 初始化未就绪写 `prefs.set` 会返回 `"queued"` 而非立即落库，测试写 `updateHint`/`updateIgnored` 必须确认 `ds.isReady == true` 后调 `dataApply`（返回 `"ok"`）。

### 8.6 未决问题

**无（Q = 无）**。七个「必须由设计回答的点」均已写死：

1. 提示形态：复用原生 `UpdatePage`（进入方式 `Sidebar.openUpdateFromColdStart(raw)`，初始 `phase="available"`，`info` 直接注入已校验 JSON，不发二次请求、不自动下载/安装）；不引入新界面，无 `shots/`。
2. 频次口径：同一 `versionCode` 24 小时最多主动弹出 1 次（满 24h 可再弹，时钟回拨仍节流）；存 `pref` 表新键 **`updatePrompt`**（JSON `{"code":Int,"at":Long}`）。
3. 在途降级：降级为入口标记（不延后弹窗、不轮询）；判定条件 = `ColdStartUpdate.isBusy` 六布尔（弹层/侧栏覆盖、菜单或确认卡、已有页面/阅读器/分享覆盖、EditText 焦点、键盘遮挡 >120dp 或 `forceIme`、`open=ledger`/`page` 深链/`sidebar==null` 强制降级）；标记存 `pref` 新键 **`updateHint`**，映射到设置页「更新」行副标题 `"有新版本 v<versionName>"`，进 `UpdatePage` 自动消费并清为 `JSONObject.NULL`。
4. 忽略语义：读 `pref` 表既有 **`updateIgnored`** 对象（`UpdatePage` 写入同一份），仅当 `code > 0 && code == 远端versionCode` 视为忽略；`"null"`（`JSONObject.NULL`）不算忽略。
5. 线程/取消/幂等：`rootView.post` 后开 daemon 线程 `lilcount-coldstart-update` 跑 `UpdateManager.fetchJson(UPDATE_JSON_URL)`，`mainHandler.post` 回主线程，`coldStartGen` + `active` + `!isDestroyed` 取消旧实例回调；进程级 `tryAcquireProcess` CAS + 非 `coldStartRestore` 保证进程内只查一次，recreate/旋转不重查不重弹。
6. 需求 2 触发点与 API：单选 `MainActivity.onResume` → `Sidebar.onTopPageResume` → `UpdatePage.onPageResume()`；权限 API = `PackageManager.canRequestPackageInstalls()`，API < 26 恒 true，异常 false；原生 `ready` 时按权限幂等映射 `phase`（`ready` ↔ `need_permission`），下载/校验态不打扰。
7. 失败与边界：`versionCode` 非正整数 Number、`versionName` 空白、`sha256` 非 64 位 hex、`oss.url` 与 `github.url` 皆空、网络错/坏 JSON → 一律静默不提示、不写 `pref`。

### 8.7 S2 worker 交回要求（写进派单正文）

1. 单 worker 串行，不拆并行、不用 subagent；不做任何 git 写操作（`commit` / `merge` / `rebase` / `push` 全禁）。
2. **先红**：只新增 `UpdateColdStartTest.kt`、不改任何生产文件时跑 §8.4 第 1 步命令，确认测试**编译成功**且 **≥5 个行为断言以 `AssertionError` 失败**，把原始失败输出贴回执（或保存 `.orca-outbox/<task>/` 并在回执引述关键原始日志）。
3. **后绿**：实现生产代码后跑全量 `.\gradlew.bat :app:testDebugUnitTest --rerun-tasks --no-daemon --console=plain --max-workers=1` 必须绿（exit 0，XML `failures=0` `errors=0`），贴原始输出与 XML 汇总统计。
4. **脱敏与规模**：跑 `AGENTS.md §10.6` 三条 `git grep` 自检并贴原始输出；贴 `git diff --numstat` 与 `git status --short`；生产累计新增 ≤150 行、测试累计新增 ≤200 行；只改 §8.1 的 7 个文件。
5. **冻结交接**：先 `worker_done`（`--files-modified` 填实际改动文件，正文含先红/后绿/§10.6/numstat 摘要与原始日志路径），紧接着发 `merge_ready`，随后冻结，不自行合并。若假设被推翻或需改接缝，先用 `orchestration ask` 或 `escalation` 找派发者，不自行改合同。
