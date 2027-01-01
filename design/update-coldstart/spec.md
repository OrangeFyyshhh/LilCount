# S1 设计规范（R2 修订版）· 更新链路两条修复（t-033 / update-coldstart）

> 净减核算基线：**`5a475ed`**（R1 spec 入库提交）。当前代码基线：`5dfa16b`（含 R1 实现 `8d4ebb2` 与评审文档；0.41.3，`versionCode=46` / `versionName=0.41.3`）。本批次**不改版本号、不改包名、不发版**。
> 需求来源：`PROJECT.md §12.33` + S3 评审 `design/update-coldstart/review-20270101.md`（`changes-required`）+ 用户 R2 硬约束（允许改 `app.js`；修全部 B1/M1/M2/N1；合并后相对 `5a475ed` 的 `app/**` numstat 净减；优先删除旧 WebView 更新逻辑）。
> 实现唯一依据：本文件。凡标注「**已作废**」的 R1 条款不再执行；正文未推翻的 R1 语义继续有效。只允许改 §8.1 列出的文件。

---

## R2 修订记录（B1 / M1 / M2 / N1 处置与被推翻条款对照）

### 1. B1 [blocker] 旧 WebView 双弹 + `updateIgnored` 双存储 → 按用户裁决**删除旧界面更新逻辑**

- **处置**：整段删除 `app/assets/app.js` 旧更新状态机与 UI 代码（`upd` 块、`UPDATE_JSON_URL` / `UPDATE_IGNORE_KEY` / `HEX64_RE`、`updateIgnoredRecord`、`window.__updateIgnored`、`fmtSize` / `parseUpdateJson` / `localVersionName` / `localVersionCode` / `paintVersionHints` / `upd*` 文案与渲染函数、`checkUpdate` / `window.__updateCheck` / `settleCheck` / `applyUpdateJson`、`beginDownload` / `cancelUpdate` / `doInstall` / `ignoreVersion` / `restoreNotice` / `applyNativeState` / `syncUpdateState` / `window.__updateProgress` / `bindUpdate` / `coldStartUpdateCheck` 及启动尾全部更新调用），同时删 `$("icoUpdate").innerHTML = I.update;` 和 `I.update` 图标定义、`rowClear` 里的 `lilcount.updateIgnored` 清理注释与代码、`__resume` 里的 `syncUpdateState()` 及其注释；删除 `index.html` 的 `#sheetUpdate`、`#rowUpdate` 所在 `<ul>` 和更新 CSS（**保留 `#versionHint`**，它是 `bindRollbackGesture` 长按回滚入口，版本文字改由 `bindRollbackGesture` 内 1 行填充，继续调 `Bridge.appVersion()`）；删除 `MainActivity.Bridge` 仅服务旧 JS 的 **7 个**更新桥接方法（`checkUpdate` / `appVersionCode` / `startDownload` / `downloadState` / `cancelDownload` / `installApk` / `openInstallPermission`；**保留 `appVersion`**），删 `onUpdateIgnored` 回调实参、`SidebarDeps.onUpdateIgnored` 字段（`PageKit.kt`）与 `UpdatePage` 里两处 `deps.onUpdateIgnored(...)` 调用。
- **旧界面可达性核查（结论：不标 `Q`）**：
  - `UiFlags` 五个开关默认全开，`UiFlags.set` 只供本地验证、设置页无入口。`MainActivity.boot()` 仍 `web.loadUrl(...)`，底层 WebView 作为常驻壳会执行 `app.js` IIFE；删除旧更新块后，IIFE 里再没有任何发起更新检查或 `openSheet("sheetUpdate")` 的代码。
  - 应用内更新唯一入口收敛到原生 **`SettingsPage` →「更新」行 → `SidebarPageId.UPDATE` → `UpdatePage`（`SidebarDeps.update*` → `UpdateManager`）**。即便本地用 `UiFlags.set` 关掉 `sidebar` 或 `ledger` 回退旧壳，也只是没有旧更新入口（冷启动 `sidebar == null` 走 `forceDegraded` 写 `updateHint`），不存在「旧界面仍可达且必须保留旧应用内更新弹层」的路径，故无需 `Q`。
  - 不破坏原生下载/校验/安装/清理：`UpdateManager.java` **零改动**（下载线程末尾 `notifyJs` 执行 `window.__updateProgress && window.__updateProgress(...)` 在 JS 删除后安全短路）；`MainActivity` 保留 `updater = new UpdateManager(this, web)`、`onResume` 的 `updater.syncInstalled()`、`onActivityResult` 的 `REQ_INSTALL` 转发和 `mountSidebar` 的 6 个 `updateCheck/Download/State/Cancel/Install/Permission` lambda。
- **忽略语义单一存储 + 一次性迁移**：唯一权威存储 = SQLite `pref` 表 `updateIgnored`（原生 `UpdatePage`、冷启动、`seedAvailable`、`readHint` 共读）。存量 `localStorage["lilcount.updateIgnored"]` 在 `MainActivity.boot()` `web.loadUrl` 后由原生异步读出字符串（不跨线程访问 WebView），`maybeStartColdStartUpdate` 后台线程等 `ds.isReady` 和该值返回后做**幂等判重迁移**（`pref` 无该键才写，已有 `"null"` 也视为原生已恢复提醒、不覆盖）；写入成功后才清 `localStorage` 旧键。时序上迁移先于冷启动读 `updateIgnored` 与 `fetchJson`，零竞态（详见 §3.3）。

**R1 作废条款（保留原文编号/语义对照，不静默删除）**：
- **R1 §0.5「不碰旧 WebView 更新路径：`app/assets/app.js`、`app/assets/index.html` 零改动；旧 WebView 冷启动与手动检查零变化」——已作废。** 用户授权改 `app.js` / `index.html` 删除旧更新逻辑；A5「手动检查更新」指原生 `UpdatePage.check()`（函数体与文案零变化）。
- **R1 §1.1 第 3 点「旧 WebView 常驻底层，`app.js` 自己的 `coldStartUpdateCheck()` 照旧运行、不改」——已作废。** 旧冷启动自弹层与双检彻底删除。
- **R1 §3.3「`UpdatePage` 忽略/恢复经 `deps.onUpdateIgnored` 同步回写 `localStorage`（`window.__updateIgnored`）」——已作废。** 删除该桥与回调，只写 `pref` 表。

### 2. M1 [major] `openUpdateFromColdStart` 先压栈后判定 + `seedAvailable` 覆盖 `need_permission`

- **`seedAvailable` 保护 `need_permission`**：首行拒绝改为 `phase in setOf("downloading", "verifying", "ready", "need_permission")`；`UpdatePage.load()` 消费 hint 的 guard 同步加 `phase != "need_permission"`。避免「去设置安装已下好的包」被降级成「重新下载」。
- **`openUpdateFromColdStart` 先判定再压栈 + 失败回退**（§3.5 精确代码级合同）：
  1. **无 UI 预检**（解析 `raw`、`code > deps.versionCode`、`pref.updateIgnored` 未忽略该 `code`），不通过直接 `return false`，**零压栈、零 `load()`**。
  2. 若栈顶已是 `UpdatePage`（`top != null`）：直接 `top.seedAvailable(raw)`，false 时不改动现有页面、返回 false。
  3. 否则 `openPage(UPDATE)` 后取栈顶 `UpdatePage` 调 `seedAvailable(raw)`；若返回 false（`load()` 内 `syncNativeState` 同步到了原生 `ready`/`need_permission` 或 hint），立即 `popPage()` 回退本次压栈并返回 false。
  4. 只有 `seedAvailable` 返回 true 才写 `updatePrompt`（`{"code":code,"at":now}`）并返回 true。
- **调用方处理返回值**：`MainActivity` 经 `decide` 调用 `openPage` 回调（`sidebar != null && sidebar.openUpdateFromColdStart(raw)`），返回 false 时 `decide` 落入写 `updateHint` 降级分支，**提示不静默丢失、不弹 toast**。

**R1 作废条款**：
- **R1 §3.5「`openUpdateFromColdStart` 先 `openPage` 再 `seedAvailable`、false 不回退」及「`MainActivity` 不检查其返回值」——已作废。**
- **R1 `seedAvailable` / `load()` 只保护 `downloading / verifying / ready` 三态——已作废**，增加 `need_permission`。

### 3. M2 [major] 测试补真实私有接缝、24h 落盘闭环与精确权限断言，并在净减下容纳

- **真实接缝调用**（全部在 `UpdateColdStartTest.kt` 中落地）：
  - 反射调用 `MainActivity.isColdStartBusy(boolean)`：验证 `sidebar == null` 时 true、反射塞入非空 `Sidebar` 后默认 false 且 `forceIme = true` 时 true。
  - 反射调用 `MainActivity.maybeStartColdStartUpdate()`：`coldStartRestore = true` 时不消耗进程闸门；`coldStartRestore = false` 且 `rootView` 就位时调用后进程闸门立即被消费（测试后递增 `coldStartGen` 作废回调，不等网络）。
  - 把 `maybeStartColdStartUpdate` 主线程回调里的「读 `updatePrompt`/`updateIgnored` → `shouldPrompt` → busy 写 hint / 非 busy 开页（false 也写 hint）」抽成 **`ColdStartUpdate.decide(raw, installedCode, store, busy, now, openPage): Boolean`**（无网络、无 Android View，回调注入）。真实网络 `fetchJson` 留在 `MainActivity` 后台线程里，测试直接对真实 SQLite `DataStore` 调 `decide` 验证：`busy=true` 只写 `updateHint` 不开页不写 `updatePrompt`；24h 内已落 `updatePrompt` 不写 `updateHint` 不开页（满 24h 放行）；已忽略不提示；`openPage` 返回 false 时写 `updateHint`。
- **`permissionOnPageResumeApi34` 精确断言**：用 Robolectric 4.14.1 自带 `shadowOf(pm).setCanRequestPackageInstalls(Boolean)`（已用 `javap` 核实该方法存在且控制 `canRequestPackageInstalls()` 返回值，零新增依赖）。先把 `phase` 固定到 `need_permission`（「去设置」）出发，`setCanRequestPackageInstalls(true)` 后调 `onPageResume()` **精确断言 `btnText == "安装"`**，再设 `false` 调 `onPageResume()` **精确断言 `== "去设置"`**。补 `verifying` 不被 `applyInstallPermission` 覆盖的断言。
- **净减容纳方式**：`UpdateColdStartTest.kt` 在 `5a475ed` 不存在，全文都算 `added`（R1 为 197 行）。R2 压缩反射样板（统一一个 `m` 帮助函数）并去掉与 `decide` 重复的旧纯函数真值表行，把测试文件压到 **≤ 185 行**（硬上限 185），比 R1 少 ≥12 行新增，同时覆盖上述全部新测试点。

### 4. N1 [nit] `updateHint` 写了 `at` 从不读 → **读取 `at`，TTL = 7 天**

- **定稿**：保留 `at` 字段并读取，`HINT_TTL_MS = 7L * 24 * 60 * 60 * 1000`（7 天）。新增 `ColdStartUpdate.readHint(store, installedCode, now): JSONObject?` 统一校验：`at > 0 && now - at < HINT_TTL_MS`（时钟回拨 `now < at` 时差为负视为未过期）、`code > installedCode`、`name` 非空白、未被 `updateIgnored` 忽略。`SettingsPage.updateSummary()` 和 `UpdatePage.load()` 都改调 `readHint`。
- **理由**：删字段会让降级标记无限期挂副标题（用户不点进更新页就一直显示旧提示），7 天覆盖「忙时稍后再看」的真实周期又自动失效。过期 hint 在设置页自然回落「检查更新」；下次写入新 hint 会覆盖旧 `at`，不堆积脏数据。

### 5. 本轮删除清单与净减测算（基线 `5a475ed`，范围 `app/**` 全部文件）

硬指标：`git diff --numstat 5a475ed -- app` 全部行 **`sum(added) - sum(deleted) < 0`**（严格净减，文档不计）。下表基于当前文件实际行号核对，实现以符号/块匹配为准：

| 文件 | 精确删除清单 | 相对 5a475ed `deleted` | 相对 5a475ed `added`（预估 / 上限） | 净变化（上限口径） |
|---|---|---:|---:|---:|
| `app/assets/app.js` | ① `I.update`（:27，1 行）；② `$("icoUpdate").innerHTML = I.update;`（:1159，1 行）；③ `rowClear` 忽略清理注释与代码（:1573-1574，2 行）；④ `__resume` 里更新注释与 `syncUpdateState();`（2 行）；⑤ 原 :4037–4513 整个「更新」块 **477 行**（`coldStartUpdateCheck` 结束于 :4513，`bindRollbackGesture` 在 :4515 不动）；⑥ 启动尾 `bindUpdate(); syncUpdateState(); paintVersionHints(); coldStartUpdateCheck();` 及前注（5 行）。合计删 **488** 行 | **488** | **3**（`bindRollbackGesture` 内 `vh.textContent = ...` 1 行 + 替换上下文至多 2 行） | **−485** |
| `app/assets/index.html` | ① 更新 CSS（:364–376，13 行）；② `#rowUpdate` 所在外层 `<ul class="list">`（:625–634，10 行）；③ `#sheetUpdate` 块（:805–825，21 行）。保留 `#versionHint` | **44** | **0** | **−44** |
| `MainActivity.java` | 相对 `5a475ed`：`Bridge` 删 `checkUpdate`（含注释约 27 行）+ `appVersionCode`（10 行）+ `startDownload`/`downloadState`/`cancelDownload`/`installApk`/`openInstallPermission`（26 行）= **63** 行（保留 `appVersion`）+ `onUpdateIgnored` lambda（4 行）= **67** 删行；R1 既有冷启动代码相对 `5a475ed` 的新增在 R2 精简改写（含 `legacyIgnored` 读取与迁移触发、`decide` 调用） | **67** | **58**（上限 64） | **−9**（最坏 −3） |
| `ColdStartUpdate.kt` | `5a475ed` 不存在；在 R1 50 行基础上加 `HINT_TTL_MS`、`readHint`、`migrateLegacyIgnored`、`decide`，精简注释与空行，整文件 ≤ 88 行 | **0** | **88**（硬上限 88） | **+88** |
| `ui/Sidebar.kt` | `5a475ed` 无 R1 新增；R2 `openUpdateFromColdStart`（约 14 行）+ `onTopPageResume`（1 行）+ `isOverlayBusy`（1 行）+ import（1 行） | **0** | **17** | **+17** |
| `ui/pages/UpdatePage.kt` | 相对 `5a475ed`：`load`/`seedAvailable` 等约 26 行新增（因加 `need_permission`/`readHint` 有少量删旧加新，按上限计 26 加），另删基线已有的 2 行 `deps.onUpdateIgnored(...)` | **2** | **26** | **+24** |
| `ui/pages/SettingsPage.kt` | 相对 `5a475ed`：改 `else -> "检查更新"`（1 删），加 `tag`（1 加）+ import（1 加）+ else 分支（≤4 加） | **1** | **6** | **+5** |
| `ui/pages/PageKit.kt` | 删 `SidebarDeps.onUpdateIgnored` 声明与上方注释（:99–100） | **2** | **0** | **−2** |
| `ui/TabBar.kt` | 保留 R1 `isAnyOpen()`（1 行），R2 零改动 | **0** | **1** | **+1** |
| `app/src/test/.../UpdateColdStartTest.kt` | `5a475ed` 不存在；重写精简至 **≤ 185 行** | **0** | **185**（硬上限 185） | **+185** |
| **合计（相对 `5a475ed`）** | | **≈ 604** | **典型 ≈ 358，逐项硬上限 ≈ 391** | **典型 ≈ −246，硬上限合计 ≈ −213** |

安全边际 > 200 行。worker 交回前必须实测 `git diff --numstat 5a475ed -- app` 汇总，若 `added - deleted >= 0` 立即 `escalation`（不得删除 §8.4 必测断言凑净减）。

---

## 0. 硬约束（R2 版）

1. **无新视觉 / 新依赖**：不新增色值、字体、间距 token、图标、布局、动效、依赖、环境变量、URL、权限。`UpdatePage` 沿用 `T.*` 与既有 `WindowInsets`，390×844 / 360 宽 / 深浅色与现状一致，无需 `shots/`。
2. **删 UI 必清引用（AGENTS.md §5 防白屏）**：按 R2 记录 §5 清单精准删。完成后：
   - `node --check app/assets/app.js` exit 0；
   - `rg -n 'rowUpdate|icoUpdate|sheetUpdate|updPrimary|updSecondary|updClose|updNotes|updError|updBar|updPct|updSize|updProgressWrap|updTitle|updSub|coldStartUpdateCheck|__updateCheck|__updateProgress|__updateIgnored' app/assets/app.js app/assets/index.html` 无输出；
   - `rg -n 'lilcount\.updateIgnored' app/assets/app.js` 0 命中（旧键迁移读取与清理由原生 `MainActivity` 经 `evaluateJavascript` 完成，JS 不再碰该键）；
   - `#versionHint` 与 `bindRollbackGesture()` 完整保留。
3. **原生核心不动**：`UpdateManager.java` **零 diff**；`UpdatePage.check()` 函数体**零 diff**（A5 手动检查文案/语义不变）；`UpdatePage` 忽略/恢复写 `pref.updateIgnored` 与 toast（`已忽略` / `已恢复提醒` / `写不进去`）逻辑保留（仅去掉 `deps.onUpdateIgnored(...)` 那一行调用）。
4. **禁止事项**：不改 `versionCode`/`versionName`/`package`/`AndroidManifest.xml`/Gradle 文件/`build.ps1`/`PROJECT.md`/`AGENTS.md`/`docs/**`/其它测试文件/M1/M2/`AgentMarkdown`；不做任何 git 写操作；不拆并行、不用 subagent。
5. **净减门禁**：相对 `5a475ed` 的 `app/**` `numstat` 满足 `added - deleted < 0`。

---

## 1. 入口与页面

### 1.1 冷启动新版提示 = 原生 `UpdatePage`

| 入口 | 行为 |
|---|---|
| 冷启动（进程首启，非 `coldStartRestore`，拿到 `tryAcquireProcess()` 闸门） | 后台线程等 `ds.isReady` 与存量忽略迁移后，`UpdateManager.fetchJson(UPDATE_JSON_URL)` 一次 → `mainHandler.post` 生命周期守卫 → `ColdStartUpdate.decide`；非 busy 且 `sidebar.openUpdateFromColdStart(raw)` 成功 → `UpdatePage` 显示 `phase="available"`（按钮「下载」，不自动下载/安装，不发二次 `check()`）并落 `updatePrompt` |
| busy 或 `openUpdateFromColdStart` 返回 false | `decide` 写 `updateHint`（带 `at`），7 天内 `SettingsPage`「更新」行显示 `有新版本 v<versionName>`；进 `UpdatePage` 且非 `downloading/verifying/ready/need_permission` 时消费并清 `updateHint` |
| 设置 →「更新」→ 手动点「检查更新」 | 走原生 `UpdatePage.check()`，**一字不改**（`已是最新版本` / `连不上更新服务器` / `恢复提醒` 等原样），不读写 `updatePrompt` |
| 返回 | `Sidebar.popPage()` 回原 tab，不退出 App |

### 1.2 权限返回触发点（沿用 R1）

唯一触发点 `MainActivity.onResume()` → `Sidebar.onTopPageResume()` → `UpdatePage.onPageResume()`（`isAttachedToWindow` 守卫后按 `canInstallNow()` 与 `deps.updateState()` 调 `applyInstallPermission`）。`openPermission()` 非 `startActivityForResult`，不接 `onActivityResult`、不加轮询/去抖变量。

---

## 2. 结构（View / tag / 持久化）

- `UpdatePage` 视图树、文案模板与 `phase` → 按钮 label 映射完全同 R1 §2.1；不新增 `phase` 值。冷启动注入后是 `available`（「下载」）。
- `SettingsPage`「更新」行保留 `row.getChildAt(1).tag = "settings-update-value"` 与 `contentDescription = "打开更新"`，点击 `open(SidebarPageId.UPDATE)`。`updateSummary()` 顺序：① 原生 `state` 为 `downloading`→`下载中`、`verifying`→`校验中`、`ready`→`待安装`、`failed`→`上次失败`；② `ColdStartUpdate.readHint(deps.store, deps.versionCode, System.currentTimeMillis())` 非 null → `"有新版本 v" + h.optString("name")`；③ `"检查更新"`。
- `index.html` 删 `#sheetUpdate`、更新 CSS 与 `#rowUpdate` 外层 `<ul>`；保留 `<p class="hint" style="margin-top:18px;text-align:center" id="versionHint">LilCount · 记账</p>`。

### 2.1 `pref` 表持久化结构（无 schema 变更）

| 键 | 位置 | JSON | 写方 | 读 / 清 |
|---|---|---|---|---|
| `updateIgnored` | `pref` 表（唯一权威） | `{"code":Int,"name":String}`，恢复写 `JSONObject.NULL`（落库 `"null"`） | `UpdatePage` 忽略/恢复（已有代码）；`migrateLegacyIgnored`（仅键不存在时写一次） | 冷启动 `decide`、`seedAvailable`、M1 预检、`readHint`、`UpdatePage.check()` 读；`ClearDataOps` 清空数据时清 |
| `updatePrompt` | `pref` 表 | `{"code":Int,"at":Long}` | `openUpdateFromColdStart` 在 `seedAvailable` true 后写 | `decide` / `shouldPrompt` 读；手动检查不清 |
| `updateHint` | `pref` 表 | `{"code":Int,"name":String,"json":String,"at":Long}` | `decide` 在 busy 或开页 false 时写 | `readHint`（读 `at` 判 7 天 TTL）；`UpdatePage.load()` 消费时写 `JSONObject.NULL` 清；`ClearDataOps` 清 `pref` 表时清 |

- `readPrefObject` / `writePref` 沿用 R1 实现：`readPrefObject` 先 `sqlQuery("SELECT value FROM pref WHERE key='…'")`，非 `ERROR` 解析 `rows`（0 行、`"null"`、空值均返回 null，非空用 `JSONObject(txt)`），`sqlQuery` 返回 `ERROR` 开头时回落 `JSONObject(store.snapshot()).optJSONObject("prefs")?.opt(key) as? JSONObject`，整体 try/catch 返回 null；`writePref` 调 `dataApply({"op":"prefs.set","prefs":{key:value}})` 返回 `"ok"`/`"queued"` 为 true。

---

## 3. 交互与状态（写死合同）

### 3.1 冷启动触发与 `MainActivity` 接线

字段与生命周期保留 R1：`coldStartGen`（`onDestroy` `++`）、`coldStartRestore`（`onCreate` 中 `reloadTab = null` 前赋值 `state != null || reloadTab != null || reloadStack != null || savedStack != null`）、`onResume` 中 `sidebar.onTopPageResume()`、`isColdStartBusy(forceIme)` 六参映射不变。

新增字段 `private volatile String legacyIgnored = null;`。`boot()` 中 `web.loadUrl(...)` 后、`maybeStartColdStartUpdate();` 前加一次旧 localStorage 忽略键读取（页面同源 `https://appassets.local`，无需等 IIFE 完成即可读 `localStorage`）：
```java
web.evaluateJavascript("(function(){try{return localStorage.getItem('lilcount.updateIgnored')||''}catch(e){return ''}})()", v -> {
    try { Object o = v == null ? "" : new org.json.JSONTokener(v).nextValue(); legacyIgnored = o instanceof String ? (String) o : ""; }
    catch (Throwable t) { legacyIgnored = ""; }
});
```
（注意：`evaluateJavascript` 回调的 `v` 是 JSON 编码字面量，例如 `"\"{\\\"code\\\":47}\""` 或 `"\"\""`；用 `JSONTokener(v).nextValue()` 解一次得到 Java 字符串，空串时 `legacyIgnored = ""` 非 null，表示「已读完且没有旧记录」，后台**不会**白等 1500ms。）

`maybeStartColdStartUpdate()` 定稿：
```java
private void maybeStartColdStartUpdate() {
    if (coldStartRestore || !ColdStartUpdate.tryAcquireProcess()) return;
    final int myGen = ++coldStartGen;
    final DataStore ds = dataStore;
    rootView.post(() -> {
        Thread t = new Thread(() -> {
            try {
                for (int i = 0; i < 15 && ((ds != null && !ds.isReady()) || legacyIgnored == null); i++) Thread.sleep(100);
                if (ds != null && ds.isReady() && legacyIgnored != null
                        && ColdStartUpdate.migrateLegacyIgnored(ds, legacyIgnored) && !legacyIgnored.isEmpty()) {
                    web.post(() -> { if (web != null) web.evaluateJavascript("try{localStorage.removeItem('lilcount.updateIgnored')}catch(e){}", null); });
                }
                final String raw = UpdateManager.fetchJson(UPDATE_JSON_URL);
                mainHandler.post(() -> {
                    if (myGen != coldStartGen || active != MainActivity.this || isDestroyed() || isFinishing()) return;
                    ColdStartUpdate.decide(raw, versionCode(), ds, isColdStartBusy(false), System.currentTimeMillis(),
                        r -> sidebar != null && sidebar.openUpdateFromColdStart(r));
                });
            } catch (Throwable ignored) {}
        }, "lilcount-coldstart-update");
        t.setDaemon(true); t.start();
    });
}
```

### 3.2 `parse` / `shouldPrompt`（沿用 R1）

- `parse(raw)`：`raw` 非 null 非 `__ERR__` 开头、可构造 `JSONObject`；`versionCode` 为 `Number`、转 Double 有限且为整数、`1..Int.MAX_VALUE`；`versionName` 非空白；`sha256` 匹配 `[0-9a-fA-F]{64}`；`oss.url` 与 `github.url` 至少一个非空白，补 `"url"`（oss 优先）返回，否则 null。
- `shouldPrompt(...)`：解析失败、`code <= installedCode`、`ignoredCode > 0 && ignoredCode == code`、`lastPromptCode == code && now - lastPromptAt < INTERVAL_MS`（24h，负差即回拨也拦截）→ false。false 时不写 `updatePrompt` / `updateHint`、不开页、不 toast。

### 3.3 `migrateLegacyIgnored`（存量 localStorage → `pref` 幂等迁移）

```kotlin
@JvmStatic
fun migrateLegacyIgnored(store: DataStore?, legacyJson: String?): Boolean {
    if (store == null || !store.isReady || legacyJson.isNullOrBlank()) return false
    return try {
        val r = store.sqlQuery("SELECT value FROM pref WHERE key='" + PREF_IGNORED + "'")
        val exists = if (!r.startsWith("ERROR")) (JSONObject(r).optJSONArray("rows")?.length() ?: 0) > 0
                     else JSONObject(store.snapshot()).optJSONObject("prefs")?.has(PREF_IGNORED) == true
        if (exists) return true
        val o = JSONObject(legacyJson)
        val code = o.optInt("code", 0)
        if (code <= 0) false else writePref(store, PREF_IGNORED, JSONObject().put("code", code).put("name", o.optString("name", "")))
    } catch (_: Throwable) { false }
}
```
- 时机在后台线程 `ds.isReady` 后、`fetchJson` 和主线程 `decide` 读 `updateIgnored` 前，`writePref` 同步事务落库 `"ok"`，所以本轮冷启动 `decide` 必然读到迁移后的值。
- `exists == true` 表示 `pref` 已有忽略记录或 `"null"`（原生已恢复提醒），**绝不覆盖** localStorage 旧值；返回 true 且 `legacyJson` 非空时上方 `MainActivity` 代码会顺手清掉 localStorage 残留副本，单一存储收敛到 `pref`。
- 失败兜底：`ds` 未 ready 或 `legacyIgnored` 超 1500ms 未回、或 `local` 回滚模式 `writePref` 返回 false、或异常 → 返回 false，**不清 localStorage 旧键**，下次冷启动重试，不丢记录；`local` 模式本轮 `pref` 无忽略记录属既有兜底范围。
- `ClearDataOps` 清空数据同时清 `pref` 表与 `localStorage.clear()`，不会把已清除的忽略记录再迁移回来（`ClearDataOps` 零改动）。

### 3.4 `readHint` 与 `decide`（N1 / M2）

`ColdStartUpdate` 新增：
```kotlin
const val HINT_TTL_MS: Long = 7L * 24 * 60 * 60 * 1000
@JvmStatic fun readHint(store: DataStore?, installedCode: Int, now: Long): JSONObject? {
    val h = readPrefObject(store, PREF_HINT) ?: return null
    val at = h.optLong("at", 0L)
    if (at <= 0L || now - at >= HINT_TTL_MS) return null
    val code = h.optInt("code", 0)
    if (code <= installedCode || h.optString("name").isBlank()) return null
    val ig = readPrefObject(store, PREF_IGNORED)
    return if (ig != null && ig.optInt("code", 0) == code) null else h
}
@JvmStatic
fun decide(raw: String?, installedCode: Int, store: DataStore?, busy: Boolean, now: Long, openPage: (String) -> Boolean): Boolean {
    val p = readPrefObject(store, PREF_PROMPT)
    val ig = readPrefObject(store, PREF_IGNORED)
    if (!shouldPrompt(raw, installedCode, ig?.optInt("code", 0) ?: 0, p?.optInt("code", 0) ?: 0, p?.optLong("at", 0L) ?: 0L, now)) return false
    if (!busy && raw != null && openPage(raw)) return true
    val o = parse(raw) ?: return false
    return writePref(store, PREF_HINT, JSONObject().put("code", o.optInt("versionCode", 0))
        .put("name", o.optString("versionName", "")).put("json", raw).put("at", now))
}
```
- `decide` 逻辑核对：busy=true → 不调 `openPage`、只写 `updateHint`；非 busy 且 `openPage` true → `openUpdateFromColdStart` 已写 `updatePrompt`，`decide` 返回 true 不写 hint；非 busy 但 `openPage` false（M1 并发失败）→ 落到写 hint，降级不丢提示。

### 3.5 `openUpdateFromColdStart` 与 `UpdatePage`（M1）

`Sidebar.openUpdateFromColdStart(raw)`（先判定再压栈，false 回退）：
```kotlin
fun openUpdateFromColdStart(raw: String): Boolean {
    val o = ColdStartUpdate.parse(raw) ?: return false
    val code = o.optInt("versionCode", 0)
    if (code <= deps.versionCode) return false
    val ig = ColdStartUpdate.readPrefObject(deps.store, ColdStartUpdate.PREF_IGNORED)
    if (ig != null && ig.optInt("code", 0) == code) return false
    val top = pageHost.getChildAt(pageHost.childCount - 1) as? UpdatePage
    if (top != null) {
        if (!top.seedAvailable(raw)) return false
    } else {
        openPage(SidebarPageId.UPDATE)
        val page = pageHost.getChildAt(pageHost.childCount - 1) as? UpdatePage
        if (page == null || !page.seedAvailable(raw)) { popPage(); return false }
    }
    ColdStartUpdate.writePref(deps.store, ColdStartUpdate.PREF_PROMPT, JSONObject().put("code", code).put("at", System.currentTimeMillis()))
    return true
}
```
（`top != null` 时直接复用当前栈顶 `UpdatePage`；若栈顶不是 `UpdatePage` 但栈非空，上面 `top` 为 null 走 else 会 `openPage` 压一个 `UpdatePage` 在其上方，`popPage` 也只弹掉这一个新页，安全。）

`UpdatePage`：
- `seedAvailable` 首行：`if (phase in setOf("downloading", "verifying", "ready", "need_permission")) return false`；忽略判断改用 `ColdStartUpdate.readPrefObject(deps.store, ColdStartUpdate.PREF_IGNORED)`（与冷启动读同一 SQLite 源），其余解析、`code <= deps.versionCode`、`info/error/ignoredHit/phase/render` 同 R1。
- `load()` 的 hint 段改为：
  ```kotlin
  if (phase != "downloading" && phase != "verifying" && phase != "ready" && phase != "need_permission") {
      val h = ColdStartUpdate.readHint(deps.store, deps.versionCode, System.currentTimeMillis())
      if (h != null) { seedAvailable(h.optString("json", "")); writePrefs(JSONObject().put("updateHint", JSONObject.NULL)) }
  }
  ```
- 忽略 / 恢复按钮内删掉 `deps.onUpdateIgnored(null)` 和 `deps.onUpdateIgnored(rec.toString())` 两行，`writePrefs`、`toast`、`phase`/`ignoredHit`/`render` 不动。`check()` 零改动。

---

## 4. 文案与视觉（无变化清单）

- 原生 `UpdatePage` 所有文案、`toast` 文案、`SettingsPage.updateSummary()` 原有状态文案全部不变；唯一入口提示文案仍是既有 `"有新版本 v<versionName>"`。
- `#versionHint` 保留：`app.js` `bindRollbackGesture()` 内 `if (!vh) return;` 后加 1 行 `vh.textContent = "LilCount " + String(nativeCall("appVersion") || "") + " · 记账";`，显示与现状一致（`Bridge.appVersion()` 因此保留），1.2s 长按回滚逻辑不变。

---

## 5. 验收标准（R2）

- **A1 提示与降级**：冷启动非 busy 命中新版 → 原生 `UpdatePage` 显示「有新版本 v…」+「下载」，下载计数 0 直到用户点；busy 或开页返回 false → 只写 `updateHint`，设置行显示提示，不开压栈页。
- **A2 静默与 24h 节流**：版本 ≤ 已装、被 `pref.updateIgnored` 忽略、24h 内同版本已落 `updatePrompt`、解析/网络失败 → 不开页、不写 hint、不 toast；满 24h 可再提示。
- **A3 旧弹层根除**：`app.js` 无 `coldStartUpdateCheck` / `checkUpdate` / `openSheet("sheetUpdate")` / `__updateProgress` 残留，`index.html` 无 `#sheetUpdate` / `#rowUpdate`；`node --check` 通过，无残留 `$("...")` 引用导致 IIFE 中断。
- **A4 忽略单一存储与迁移**：`pref` 无 `updateIgnored` 行且 localStorage 有合法 `{"code":47,...}` → 迁移入库且本轮冷启动即尊重忽略、localStorage 旧键被清；`pref` 已有 `{"code":X}` 或 `"null"` → 不被 localStorage 覆盖；`local` 模式写失败保留 localStorage 下次重试；清空所有数据后 `pref` 与 localStorage 均无残留。
- **A5 手动检查零变化**：`UpdatePage.check()` 函数体 diff 为空；失败提示「连不上更新服务器」/「重试」、已忽略同版本手动查显示「恢复提醒」。
- **A6 权限返回**：API 34 从 `need_permission` 出发，`canRequestPackageInstalls` 变 true 后 `onPageResume()` 精确为「安装」，变回 false 后精确为「去设置」；API 25 恒「安装」；`downloading`/`verifying` 不被覆盖。
- **M1 / M2 / N1 专项**：`need_permission` 下 `seedAvailable` false；`openUpdateFromColdStart` 对低版本/已忽略返回 false 且 `isPageOpen()` 为 false（未压空页）；测试真实反射调用 `isColdStartBusy` 与 `maybeStartColdStartUpdate` 并经 `decide` 落真实 SQLite；`at` 超 7 天或 `<=0` 的 hint 不显示。
- **A7 / 门禁**：先红行为级失败、后绿全量 `--rerun-tasks` 绿、`app/**` 相对 `5a475ed` numstat 净减 `< 0`、§10.6 脱敏自检。

---

## 8. 影响面与实现契约（S2 R2 worker 唯一合同）

### 8.1 文件所有权（只允许改下列 9 个文件；未列出的文件一律 0 diff）

| 文件 | 允许改动范围 |
|---|---|
| `app/assets/app.js` | 按 R2 记录 §5 清单删旧更新块（:4037–4513）、`I.update`（:27）、`$("icoUpdate")...`（:1159）、`rowClear` 忽略清理两行（:1573–1574）、`__resume` 内 `syncUpdateState()` 与注释、启动尾 4 个更新函数调用与注释；在 `bindRollbackGesture` 的 `if (!vh) return;` 后加 1 行 `vh.textContent` 赋值。**其余所有行不动**。 |
| `app/assets/index.html` | 只删更新 CSS（:364–376）、`#rowUpdate` 外层 `<ul class="list">`（:625–634）、`#sheetUpdate`（:805–825）。**保留 `#versionHint`**。 |
| `app/src/com/orangefish/lilcount/MainActivity.java` | ① `Bridge` 删 `checkUpdate`、`appVersionCode`、`startDownload`、`downloadState`、`cancelDownload`、`installApk`、`openInstallPermission` 7 个方法及其更新注释，**保留 `appVersion()`**；② `mountSidebar` 的 `SidebarDeps(...)` 删末尾 `onUpdateIgnored` lambda 实参（及前一个参数后的逗号）；③ 加 `legacyIgnored` 字段、`web.loadUrl` 后读 localStorage 回调、`maybeStartColdStartUpdate` 按 §3.1 定稿改写；④ `isColdStartBusy`、`coldStartRestore`、`onResume`/`onDestroy` 接线保留 R1。 |
| `app/src/com/orangefish/lilcount/ColdStartUpdate.kt` | 在现有实现上加 `HINT_TTL_MS`、`readHint`、`migrateLegacyIgnored`、`decide`（§8.2），其余函数签名/语义不变；压缩空行与注释使全文 ≤88 行。 |
| `app/src/com/orangefish/lilcount/ui/Sidebar.kt` | 只把 `openUpdateFromColdStart` 改为 §3.5 先判定再压栈实现（`top != null` 分支 + `openPage` 后失败 `popPage()` 回退），`onTopPageResume` / `isOverlayBusy` 不动。 |
| `app/src/com/orangefish/lilcount/ui/pages/UpdatePage.kt` | `load()` 的 hint guard 加 `need_permission` 并改调 `readHint`；`seedAvailable` 首行加 `need_permission`、忽略读 `readPrefObject`；删两处 `deps.onUpdateIgnored(...)` 行；`check()` 与 `render`/`download`/`install`/`syncNativeState`/`startPoll` 不动。 |
| `app/src/com/orangefish/lilcount/ui/pages/SettingsPage.kt` | `updateSummary()` 的 else 分支改调 `ColdStartUpdate.readHint(deps.store, deps.versionCode, System.currentTimeMillis())`，命中返回 `"有新版本 v" + h.optString("name")`，否则 `"检查更新"`；保留 `tag` 与 `ClearDataOps` 零改动。 |
| `app/src/com/orangefish/lilcount/ui/pages/PageKit.kt` | 只删 `SidebarDeps` 中 `val onUpdateIgnored: (String?) -> Unit = {},` 及它上面的注释行（:99–100）。其余不动。 |
| `app/src/test/java/com/orangefish/lilcount/UpdateColdStartTest.kt` | 按 §8.4 重写精简至 **≤ 185 行**。 |

**明确 0 diff**：`TabBar.kt`（保留 R1 `isAnyOpen()`）、`UpdateManager.java`、`AndroidManifest.xml`、所有 Gradle / wrapper / `build.ps1`、`PROJECT.md`、`AGENTS.md`、`docs/**`、除上表 9 个文件外其它一切文件、`AgentMarkdown` 与 M1/M2 文件。

### 8.2 接缝签名（逐字合同）

`ColdStartUpdate.kt`（`object ColdStartUpdate`）：
```kotlin
const val PREF_PROMPT = "updatePrompt"
const val PREF_HINT = "updateHint"
const val PREF_IGNORED = "updateIgnored"
const val INTERVAL_MS: Long = 24L * 60 * 60 * 1000
const val HINT_TTL_MS: Long = 7L * 24 * 60 * 60 * 1000
@JvmStatic fun tryAcquireProcess(): Boolean
@JvmStatic fun resetForTest()
@JvmStatic fun parse(raw: String?): JSONObject?
@JvmStatic fun shouldPrompt(raw: String?, installedCode: Int, ignoredCode: Int, lastPromptCode: Int, lastPromptAt: Long, now: Long): Boolean
@JvmStatic fun isBusy(overlayOrSheet: Boolean, menuOrConfirm: Boolean, pageOrReaderOpen: Boolean, editFocus: Boolean, imeOpen: Boolean, forceDegraded: Boolean): Boolean
@JvmStatic fun readPrefObject(store: DataStore?, key: String): JSONObject?
@JvmStatic fun writePref(store: DataStore?, key: String, value: Any?): Boolean
@JvmStatic fun readHint(store: DataStore?, installedCode: Int, now: Long): JSONObject?
@JvmStatic fun migrateLegacyIgnored(store: DataStore?, legacyJson: String?): Boolean
@JvmStatic fun decide(raw: String?, installedCode: Int, store: DataStore?, busy: Boolean, now: Long, openPage: (String) -> Boolean): Boolean
```
测试里对 `ColdStartUpdate` 已存在方法可直接调用；所有 R2 新方法（`readHint` / `migrateLegacyIgnored` / `decide`）必须先经反射 helper 调用（保证先红编译通过）。`decide` 反射参数最后一个类型传 `kotlin.jvm.functions.Function1::class.java`，lambda 作为参数直接传入即可。

其余签名保持：
- `MainActivity` 私有：`private void maybeStartColdStartUpdate()`、`private boolean isColdStartBusy(boolean forceIme)`。
- `Sidebar`：`fun openUpdateFromColdStart(raw: String): Boolean`、`fun onTopPageResume()`、`fun isOverlayBusy(): Boolean`。
- `UpdatePage`：`fun seedAvailable(raw: String): Boolean`、`fun onPageResume()`、`fun applyInstallPermission(canInstall: Boolean, nativeStateRaw: String)`。

### 8.3 wiring 归属（单 worker 串行，同一 pi 完成全部接线）

`app.js` / `index.html` 负责纯删除与 `#versionHint` 1 行填充；`MainActivity` 负责读 localStorage → 后台等 ready 与迁移 → 成功后清旧键 → 网络请求 → 回主线程守卫 → `ColdStartUpdate.decide`；`ColdStartUpdate` 负责纯函数/存储/迁移/`decide`（无网络、无 View）；`Sidebar` 负责先预检与压栈回退；`UpdatePage` 负责状态机与权限/hint 消费；`SettingsPage` 负责副标题；`PageKit` 只删回调字段。`onUpdateIgnored` 在 `SidebarDeps` 中位于 `onOpenShare` 之后、`pendingCards` 之前，而 `MainActivity` 位置参数原本传到最后一个就是 `onUpdateIgnored`，删掉末尾 lambda 与前一个实参后的逗号即可。

### 8.4 测试设计与「先红后绿」方案

**先红不编译失败的机制**：R2 新增的 3 个方法（`readHint` / `migrateLegacyIgnored` / `decide`）在测试源码里统一经反射 helper 调用，找不到方法时 catch 包成 `AssertionError("seam missing or failed", cause)`；旧行为不满足的新断言（如 `need_permission` 不被 `seedAvailable` 覆盖、过期 `at` 的 hint 不显示、低版本 `openUpdateFromColdStart` 不留压栈页）在 R2 前生产代码上直接以 JUnit `AssertionError` 失败。先红时 `compileDebugKotlin` / `compileDebugUnitTestKotlin` 必须成功，**≥ 6 个 `@Test` 以 `AssertionError` 失败**。

`UpdateColdStartTest.kt` 硬上限 **185 行**（相对 `5a475ed` 全部计入 added，务必精简行数），`@RunWith(RobolectricTestRunner::class)` `@Config(sdk = [34])` `@SQLiteMode(SQLiteMode.Mode.NATIVE)`。用精简 helper（一个 `m(target, name, types, vararg args)` 反射包装、`cs` 复用 `m`、`tvs` 递归找 TextView、`btnText`、`store()` 复用真实 `DataStore`、`deps` 构造器、`good`/`hint` 单行构造）压行数，保留下列 **9–10 个 `@Test` 全部行为覆盖点**：

1. **解析 + 进程闸门合并**：合法 oss / github fallback 补 `url`；精简坏例集（null、`__ERR__`、字符串 versionCode、非整数 code、坏 sha256、空 url 等）全 null 且 `shouldPrompt` false；`tryAcquireProcess` 首次 true、二次 false、`resetForTest` 后 true（`setUp`/`tearDown` 复位 `ColdStartUpdate.resetForTest()`）。
2. **真实私有接缝 `isColdStartBusy`**：反射构造 `MainActivity()`（不跑 onCreate）→ `isColdStartBusy(false)` 因 `sidebar==null` 返回 true；用 Robolectric Activity context 创建真实 `Sidebar(ctx, deps())` 并反射塞入 `MainActivity.sidebar` 字段 → `isColdStartBusy(false)` 为 false、`isColdStartBusy(true)` 为 true（`tearDown` 调 `TabBarOverlay.reset()` / `BackDispatcher.reset()`）。
3. **真实私有接缝 `maybeStartColdStartUpdate` 进程闸门**：`val act = MainActivity()`，反射设 `coldStartRestore = true` 后调私有 `maybeStartColdStartUpdate()`，断言随后 `tryAcquireProcess()` 为 true（未提前占闸门）；`resetForTest()` 后反射设 `coldStartRestore = false` 与 `rootView = FrameLayout(appCtx)`，再调 `maybeStartColdStartUpdate()`，立即断言 `tryAcquireProcess()` 为 false；随即反射把 `act` 的 `coldStartGen` 字段加 1 作废旧回调（不等待网络返回）。
4. **B1 `migrateLegacyIgnored` 迁移 / 不覆盖 / 失败兜底**：空 `pref` 时迁移合法 `{"code":47,"name":"0.41.4"}` 返回 true、`pref.updateIgnored` code=47、`shouldPrompt(good(47), 46, 47, 0, 0, now)` false；`pref` 先写 `JSONObject.NULL`（原生已恢复提醒）后迁移 legacy code=47 返回 true 但 `readPrefObject(updateIgnored)` 仍为 null（不复活旧忽略）；`pref` 写别的版本后不被覆盖；坏 JSON 返回 false 且不写库。
5. **`decide` busy → 只写 `updateHint` 不开页 + 调用方 false 降级**：用 `Function1` lambda 计数开页次数。`busy=true` 调 `decide` → 返回 true、开页计数 0、`updateHint` 非 null、`updatePrompt` 为 null；写 `updateHint = NULL` 后非 busy 且 `openPage` 返回 false → 仍写入 `updateHint`；非 busy 且 `openPage` 返回 true → 返回 true 且不写 `updateHint`；写 `updateIgnored={code:47}` 后非 busy 调 `decide(good(47))` 不开页不写 hint。
6. **24h 节流真实落盘闭环**：用真实 `Sidebar`（挂到 Robolectric Activity contentView）调 `openUpdateFromColdStart(good(47))` → 返回 true、`isPageOpen` true、`pref.updatePrompt` 落库 `code=47` 且 `at>0`；以库内 `at` 为基准调 `decide(good(47), 46, store(), false, at + INTERVAL_MS - 1, spyOpenPage)` → false、spy 未调用、无 `updateHint`；`at + INTERVAL_MS` 满 24h 调 `decide` → spy 被调用放行。
7. **M1 `need_permission` 保护与无残留压栈**：`UpdatePage(appCtx, deps(readyRaw))` 挂入窗口 `attach()` 后用 `perm(p, false, readyRaw)` 固定为「去设置」→ `seed(p, good())` 为 false 且按钮仍为「去设置」；原生 `verifying`（`deps("{\"state\":\"verifying\"}")` 的 `applyInstallPermission` 调用后按钮仍为「正在校验」且不被权限改态）不被覆盖；`Sidebar` 新实例对 `openUpdateFromColdStart(good(45))`（低于已装 46）和已忽略版本返回 false 且 `isPageOpen()` 为 false（**不残留空压栈页**）。
8. **N1 `updateHint` 7 天 TTL 与消费**：`at = now - 7天` 或 `at = 0` 的 hint → `readHint` 返回 null，`SettingsPage` 显示「检查更新」；`at = now - 1小时` 的合法 hint → `readHint` 非 null、Settings 显示「有新版本 v0.41.4」、正常 `UpdatePage.attach()` 后消费清除 `updateHint` 且按钮「下载」。
9. **API 34 精确权限返回 `onPageResume` + API 25**：页面对象 `UpdatePage(act, deps(readyRaw))` 经 `act.setContentView(p); p.attach()` 确保 attached；`shadowOf(act.packageManager).setCanRequestPackageInstalls(false)` 并 `perm(p, false, readyRaw)` 固定「去设置」（从 `need_permission` 出发）→ 设 `true` 调 `onPageResume()` **精确 `assertEquals("安装", btnText(p))`** → 设 `false` 再调 `onPageResume()` **精确 `assertEquals("去设置", btnText(p))`**。`@After` 复位 `setCanRequestPackageInstalls(false)`。另加一个 `@Test @Config(sdk = [25])` 短方法（≤5 行）断言 API 25 `onPageResume` 后为「安装」。
10. **手动 `check()` 语义不变（A5）**：`UpdatePage` 点击「检查更新」→ stub `updateCheck` 先返回 `__ERR__offline` → `pumpUntil` 出现「连不上更新服务器」与「重试」；写 `updateIgnored` code=47 后 stub 返回 `good(47)` → 点击「重试」后显示「恢复提醒」与「下载」。

若实现自测发现超 185 行，优先精简字符串重复构造与测试内局部变量声明，不得删 1–10 的行为断言点。

### 8.5 假设与已知事实（worker 开工前核对；不符则 `escalation`）

1. `MainActivity.sidebar` 是实例字段（类型 `Sidebar`），`coldStartRestore` 是 `boolean` 字段，`coldStartGen` 是 `int` 字段，`rootView` 是 `FrameLayout` 字段，均可用 `getDeclaredField(...).apply { isAccessible = true }` 读写。私有方法 `maybeStartColdStartUpdate` / `isColdStartBusy` 用 `getDeclaredMethod` + `isAccessible = true` 反射调用。
2. 反射调未 boot 的 `MainActivity()` 的 `maybeStartColdStartUpdate()` 时，`ds` 为 null（`dataStore` 未初始化），测试断言的是**同步在方法首行完成的进程闸门获取**（不依赖后台线程跑完），断言完递增 `coldStartGen` 后即使后台醒来回主线程也会因 `myGen != coldStartGen` 直接 return；`active` 静态字段在未 boot 实例上可能为 null，`active != MainActivity.this` 守卫也会拦掉回调，双重安全。
3. `ShadowPackageManager.setCanRequestPackageInstalls(boolean)` 在 Robolectric 4.14.1 中已核实存在（写静态字段 `canRequestPackageInstalls`）；静态字段跨测试共享，`@After` 必须复位 false。
4. `evaluateJavascript` 回调的 `value` 是 JSON 字面量：`localStorage` 返回字符串时回调参数形如 `"{\"code\":47}"`（带 JSON 字符串外层引号与转义），`JSONTokener(v).nextValue()` 返回 Java `String`（内部即原始 JSON 文本）；返回空串 `""` 时解出 `""`，`legacyIgnored` 赋为非 null 空串让后台不等超时。
5. `Migration.jsonText` 将 `JSONObject.NULL` 落库为字符串 `"null"`，`pref` 中 `value="null"` 的行在 SQLite `rows` 查询中 `length()` 为 1，`migrateLegacyIgnored` 用 `rows.length() > 0` 判「已存在」能把 `"null"` 正确识别为已恢复提醒、不覆盖。
6. 允许测试命令仅在当前 PowerShell 会话临时设 `$env:JAVA_TOOL_OPTIONS = "-XX:TieredStopAtLevel=1"`（不 setx、不写 profile、不改项目文件、不新增其它环境变量名）。

### 8.6 未决问题

**Q = 无**。旧界面更新逻辑删除边界、忽略单一存储与迁移、M1/M2/N1 均按用户拍板定稿，无需缩减范围或新增裁决。

### 8.7 S2 R2 worker 交回要求（原样纳入派单）

1. **范围与 git 红线**：只改 §8.1 列出的 9 个文件；`TabBar.kt`、`UpdateManager.java`、`AndroidManifest.xml`、`UpdatePage.check()` 函数体零 diff；不做任何 git 写操作（`add`/`commit`/`merge`/`rebase`/`push`/`checkout`/`restore`/`reset` 全禁）；不拆并行、不用 subagent；不改 `versionCode`/`versionName`/`package`；不新增环境变量/依赖/URL/色值/字体/图标。
2. **先红**：先只改 `UpdateColdStartTest.kt`（其它文件不动），当前 PowerShell 会话设 `$env:JAVA_TOOL_OPTIONS="-XX:TieredStopAtLevel=1"` 后跑 `.\gradlew.bat :app:testDebugUnitTest --tests "com.orangefish.lilcount.UpdateColdStartTest" --no-daemon --console=plain --max-workers=1`，要求测试编译成功、≥6 个 `@Test` 以 `AssertionError` 失败，贴原始输出尾部与 XML `tests/failures/errors` 统计。
3. **后绿**：实现完成后跑 `.\gradlew.bat :app:testDebugUnitTest --rerun-tasks --no-daemon --console=plain --max-workers=1` 全量，exit 0 且 XML 汇总 `failures=0 errors=0`，贴原始输出尾部与 XML 统计；贴 `node --check app/assets/app.js` 与 `rg` 旧标识零残留检查输出。
4. **净减硬指标**：跑 `git diff --numstat 5a475ed -- app`、`git status --short`、`git diff --name-only`（相对开工 HEAD）贴原始输出；用 PowerShell 汇总 `app/**` `added - deleted` 必须 **< 0**（预期约 −200 或更低）。若 `>= 0`，停下 `escalation` 报告，不得删必测断言凑数。
5. **`AGENTS.md §10.6` 三条脱敏自检**：按原正则跑三条 `git grep -n -I -E ... -- . ':!out' ':!dl'` 贴原始输出（全库既有 `AGENTS.md`/`design/` 自引用命中说明归因，并另贴 `git grep ... -- app` 本批代码路径 0 命中的结果）。日志和回执里不得出现 keystore 路径、口令、用户名或本机绝对路径（输出若含本机路径需按 §10.4 抹成 `<repo>` / `<toolchain>`）。
6. **交接冻结**：完成后发一次 `worker_done`（`--files-modified` 填实际改动文件，正文含先红/后绿结果、`numstat` 净减实测值、`node --check` 与 §10.6 结果、遗留问题），紧接发一次 `merge_ready`，随后冻结，不自行合并；遇到范围矛盾或假设被推翻用 `escalation` / `ask` 联系派发者或协调者。
