# 应用内自动检查更新（Gitee 主源 + GitHub 兜底）

> 版本基线：0.38。本 spec 只定义更新检查、下载、安装的界面与行为，**不改版本号、不改包名**。
> 发布时由用户决定 `versionCode` / `versionName`；实现阶段不得擅自修改 `AndroidManifest.xml` 的版本行。

## 0. 硬约束（先读）

1. 基准视口 390×844；360×800 下不得出现横向滚动，底部按钮不得被 tabbar 遮挡。
2. 深色 / 浅色同时成立；**不新增任何色值、字体、圆角、依赖**，全部沿用既有 token。
3. 动效时长 160–320ms，曲线 `--spring`（`cubic-bezier(.32,.72,0,1)`）；不做列表逐条入场。
4. **不新增系统权限**。不发系统通知，不做 `POST_NOTIFICATIONS` 申请；更新提示一律用应用内弹层。
5. 不引入 Gradle / 前端框架 / 新构建步骤；不引入 AndroidX（自定义 `ContentProvider` 提供 `content://`）。
6. 不改 `S` / `save()` / `lilcount.v1` schema / 导入导出格式；忽略版本单独存 `lilcount.updateIgnored`。
7. 下载、校验、安装全部在原生完成；网页只负责展示与发指令，不在 JS 里下载 APK。

## 1. 入口与页面

| 入口 | 行为 |
|---|---|
| 冷启动（正常启动，非快捷方式） | 首屏渲染后立即检查；有新版 → 自动弹出更新弹层 |
| 冷启动（`open=ledger` 快捷方式） | **不自动弹**，避免挡住记账；结果只记录，下次正常启动再弹 |
| 「我的」→「检查更新」行 | 手动检查；有新版弹层，无新版 `toast("已是最新版本")`，失败 `toast("检查失败，稍后再试")` |
| 「我的」底部版本文案 | 显示真实版本：`LilCount <versionName> · 记账`（不再写死 0.38） |

- 更新弹层属于「我的」页的附属弹层，不新增 tab、不改变现有页面导航。
- 返回键语义保持 `window.__back()`：弹层打开时先关弹层；关闭弹层**不中断下载**，下载在原生线程继续。

## 2. 结构

### 2.1 「我的」页新增一行

放在「数据」分组之后、版本提示之前：

```html
<ul class="list">
  <li class="row" id="rowUpdate">
    <span class="ico" id="icoUpdate"></span>
    <div class="txt">
      <div class="t1">检查更新</div>
      <div class="t2" id="updateHint">当前 0.38</div>
    </div>
    <span class="chev">›</span>
  </li>
</ul>
```

版本提示改为：

```html
<p class="hint" style="margin-top:18px;text-align:center" id="versionHint">LilCount · 记账</p>
```

### 2.2 更新弹层（页面末尾，与其他 `.sheet` 同级）

```html
<div class="sheet" id="sheetUpdate">
  <div class="grabber"></div>
  <h2 id="updTitle">发现新版本 0.39</h2>
  <p class="sub" id="updSub">235 KB · 2026-12-02</p>

  <div class="upd-notes" id="updNotes"></div>

  <div class="upd-progress" id="updProgressWrap" hidden>
    <div class="upd-track"><i id="updBar"></i></div>
    <div class="upd-meta">
      <span id="updPct">0%</span>
      <span id="updSize">0 KB / 0 KB</span>
    </div>
  </div>

  <p class="upd-error" id="updError" hidden></p>

  <button class="btn btn-primary" id="updPrimary">下载并安装</button>
  <button class="btn btn-secondary" id="updSecondary">本版本不再提醒</button>
  <button class="btn btn-ghost" id="updClose">稍后</button>
</div>
```

节点职责：

| 节点 | 用途 |
|---|---|
| `#updTitle` | `发现新版本 <versionName>` |
| `#updSub` | `<包大小>` · `<发布日期>`；无日期时只显示大小 |
| `#updNotes` | 更新说明，逐行文本，最多 6 行，超出内部滚动 |
| `#updProgressWrap` / `#updBar` / `#updPct` / `#updSize` | 下载进度 |
| `#updError` | 失败原因（网络 / 校验 / 空间不足 / 安装被拒） |
| `#updPrimary` / `#updSecondary` | 随状态换文案与行为（§3） |
| `#updClose` | 关闭，不取消下载 |

### 2.3 图标

在 `I` 映射表新增一个键，不散落 SVG：

```js
update: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"><path d="M12 4v10"/><path d="M8 10.5l4 4 4-4"/><path d="M5 19h14"/></svg>'
```

`#icoUpdate.innerHTML = I.update;`，与现有 6 个图标初始化放在同一段。

## 3. 交互与状态

### 3.1 检查时机（严格按此，不得加定时器）

- **只在冷启动检查一次**。App 进程活着（前台 / 后台）期间**不再检查**：不加 `setInterval`、不在 `onResume`、不在 `__resume` 里查更新。
- 冷启动流程：Web 首屏渲染完成 → **让出一帧**（`setTimeout(…, 0)` 或 `requestAnimationFrame`）→ 调 `Native.checkUpdate(giteeUrl)` → 拿到 JSON 后比对 → 有新版弹层。
- **首次绘制之前不得发起任何网络请求**。`checkUpdate` 必须异步（原生线程 + 回调回推），JS 主线程不得被 DNS / 连接 / 读取阻塞；离线冷启动必须立即可交互。
- 手动入口（「检查更新」行）不受上述限制，每次点击都查。
- 请求失败静默：自动检查失败不弹任何东西、不写 `toast`。

### 3.2 版本比对

- 用 `versionCode`（整数）比对：`remote.versionCode > Native.appVersionCode()` 才提示。
- 相同或更低：视为最新。
- `remote.versionCode` 非正整数、JSON 解析失败、字段缺失：一律按失败处理，不弹层。

### 3.3 「本版本不再提醒」

- 点击后写 `localStorage["lilcount.updateIgnored"] = JSON.stringify({code, name, at})`，并关闭弹层。
- 之后自动检查遇到 `remote.versionCode === ignored.code`：静默，不弹。
- 出现更高的 `versionCode`：自动恢复提醒（不清除记录，只是比较不相等）。
- 手动检查时即使命中也弹层，`#updSecondary` 文案改为 `恢复提醒`，点击清除 `lilcount.updateIgnored` 并 `toast("已恢复提醒")`。
- 该键**不进** `lilcount.v1`，不参与导出/导入；清空数据时一并删除（与 `lilcount.quotes` 同处理）。

### 3.4 下载

- 点「下载并安装」→ `Native.startDownload(json)`，`json = {url, sha256, size, name}`。
- `json` 还必须带 `versionCode` 与 `versionName`，原生要把它们与包一起持久化（见 §3.4.1）。
- URL 取 `update.json` 的 `oss.url`（现指向 Gitee 上的 APK）；`oss.url` 缺失才退到 `github.url`。
  字段名沿用 `oss` / `github` 是既定 `update.json` 结构，**不按厂商名硬编码文案**：按钮文案由 URL 主机推导（Gitee / GitHub / 阿里云 OSS）。
- 原生后台线程流式写入 `getFilesDir()/update/LilCount-<version>.apk`，边写边算 SHA-256。
- 原生每 200ms 最多回调一次 `window.__updateProgress({state,done,total})`；网页只更新进度，不反推。
- 网页每次重新打开弹层、或 `window.__resume()` 时调 `Native.downloadState()` 同步一次；**不用定时器轮询**。
- 「取消下载」→ `Native.cancelDownload()`，删除临时文件，回到「可下载」状态。

#### 3.4.1 待安装包元数据（必须与文件一起落地）

原生持久化一条待安装记录，至少含 `file`、`versionCode`、`versionName`、`sha256`、`size`、`at` 六项。

- 只存文件名不够。恢复待安装包时，版本号必须来自**这条记录**，不得从文件名反推，更不得拿远端 `update.json` 冒充。
- `downloadState()` 必须把 `versionCode` / `versionName` 一并回推；`idle` 与 `downloading` 阶段可以为 `0` / 空串。
- **界面一律以包自身版本为准**：标题、`#updateHint` 的「待安装」都用包版本。
- 远端版本高于待安装包时，不得让用户误以为在装新版：主按钮文案必须写明「先装已下载的 <包 versionName>」，或提示已下载的是旧包。
- 安装器成功拉起后，原生清空待安装记录并删除该 APK；用户取消系统安装时保留记录，下次仍可安装。
- **不得只依赖安装器回执**：`ACTION_VIEW` 安装器在多数 ROM 上不回 `RESULT_OK`。必须以「当前已装 `versionCode` ≥ 记录里的 `versionCode`」作为兜底判定，在 App 回到前台时清理；回执只作为加速路径。
- 记录里的 `versionCode` 必须 > 0；`startDownload` 收到缺 `versionCode` 的入参时返回 `__ERR__nover`，不下载、不落记录。

### 3.5 校验与安装

- 下载完成 → 原生比对 SHA-256 与小写化后的 `sha256`；不一致 → 删除文件，状态 `failed`，`#updError` 显示 `安装包校验失败，请重试`。
- **`sha256` 缺失或不是 64 位十六进制时一律拒绝**：前端 `parseUpdateJson` 直接判失败，原生 `startDownload` 返回 `__ERR__nohash`；不得进入下载，更不得进入 `ready`。
- 校验通过 → 自动调 `Native.installApk()` 拉起系统安装器（用户已明确点过「下载并安装」）。
- 未开启「安装未知应用」→ 返回 `need_permission`，弹层显示 `需要允许安装应用`，主按钮变 `去开启`，点击调 `Native.openInstallPermission()`。
- 用户从设置页返回后，`__resume` 重新同步状态，主按钮变回 `安装`。
- 安装器被用户取消：停留在「安装」状态，可再次点击，不报错。

### 3.6 状态机

| 状态 | 触发 | 界面 |
|---|---|---|
| `available` | 检查到更高版本 | 标题/说明/更新说明；主按钮「下载并安装」；次按钮「本版本不再提醒」；关闭「稍后」 |
| `downloading` | 点了下载 | 显示进度条；主按钮禁用，文案 `正在下载 <pct>%`；次按钮「取消下载」 |
| `verifying` | 下载完成 | 进度 100%；主按钮禁用，文案 `正在校验…` |
| `ready` | 校验通过 | 主按钮「安装」；次按钮「本版本不再提醒」 |
| `need_permission` | 安装权限未开 | `#updError` 提示；主按钮「去开启」 |
| `failed` | 网络 / 校验 / 空间失败 | `#updError` 显示原因；主按钮按主源显示「从 Gitee 下载（国内直连）」；次按钮按兜底源显示「从 GitHub 下载（可能无法连接）」，两源同址时隐藏次按钮；关闭「关闭」 |
| `latest` | 手动检查无新版 | 不弹层，`toast("已是最新版本")` |

失败态的主/次按钮直接使用 §4 文案，点击后重新进入 `downloading`，不会跳浏览器。

### 3.7 更新说明渲染

- `notes` 为字符串数组，每项一行；渲染时用 `textContent` 或既有 `esc()`，**禁止 innerHTML 直插**。
- 最多显示 6 行，超出 `overflow-y:auto`；单行过长自然换行，不做省略号。

## 4. 文案（定稿）

| 位置 | 文案 |
|---|---|
| `#updTitle` | `发现新版本 <versionName>` |
| `#updSub` | `<大小> · <YYYY-MM-DD>`；无日期：`<大小>` |
| `#updPrimary`（available） | `下载并安装` |
| `#updPrimary`（downloading） | `正在下载 <pct>%` |
| `#updPrimary`（verifying） | `正在校验…` |
| `#updPrimary`（ready） | `安装` |
| `#updPrimary`（need_permission） | `去开启` |
| `#updPrimary`（failed） | `从 Gitee 下载（国内直连）` |
| `#updSecondary`（未忽略） | `本版本不再提醒` |
| `#updSecondary`（已忽略，手动检查） | `恢复提醒` |
| `#updSecondary`（downloading） | `取消下载` |
| `#updSecondary`（failed） | `从 GitHub 下载（可能无法连接）`；与主源同址时隐藏 |
| `#updClose` | `稍后` / `关闭` |
| `#updError` 网络失败 | `下载失败，请换一个来源重试` |
| `#updError` 校验失败 | `安装包校验失败，请重试` |
| `#updError` 空间不足 | `手机空间不足，清理后再试` |
| `#updError` 权限 | `需要允许安装应用` |
| 手动检查无新版 | `已是最新版本` |
| 手动检查失败 | `检查失败，稍后再试` |
| 已恢复提醒 | `已恢复提醒` |
| `#updateHint` | `当前 <versionName>`；有已下载待安装包时 `待安装 <versionName>` |
| `#versionHint` | `LilCount <versionName> · 记账` |

## 5. 视觉（只用既有 token）

| 元素 | 规则 |
|---|---|
| 弹层 | 复用 `.sheet` / `.grabber` / `.backdrop`，不改圆角（`--radius-l: 0`）、不加投影 |
| `#updNotes` | `background:var(--bg-elev2)`；`padding:12px 14px`；`font-size:13px`；`line-height:1.6`；`color:var(--label2)`；`max-height:132px`；`overflow-y:auto` |
| `.upd-track` | `height:4px`；`background:var(--sep)`；`overflow:hidden` |
| `#updBar` | `height:100%`；`width:0%`；`background:var(--blue)`；`transition:width .2s linear` |
| `.upd-meta` | `display:flex`；`justify-content:space-between`；`margin-top:6px`；`font-size:11px`；`color:var(--label3)`；数字用 `.num` |
| `#updError` | `font-size:12px`；`color:var(--pink)`；`margin:10px 0 0`；`line-height:1.5` |
| 按钮间距 | 与 `#sheetShare` 一致：主按钮后 `margin-top:10px`，关闭按钮 `margin-top:10px` |
| 底部留白 | 弹层 `padding-bottom` 至少 `calc(20px + var(--safe-b))`，且内容总高不超过 `88vh` 内部滚动，保证三个按钮在 360×800 下完整可见 |

- 不新增色值；进度条填充用 `--blue`，失败文案用 `--pink`，其余沿用 `--label*` / `--sep` / `--bg-elev2`。
- 深浅色自动跟随现有 `html[data-scheme]`，不写 `@media` 分支。

## 6. 空态 / 异常 / 边缘

| 场景 | 行为 |
|---|---|
| 无网络 / 超时 | 自动检查静默；手动检查 `toast("检查失败，稍后再试")` |
| `update.json` 404 / 非 JSON / 字段缺失 | 同上，不弹层 |
| `versionCode` 相同或更低 | 不弹；手动检查显示「已是最新版本」 |
| 已忽略该版本 | 冷启动静默；手动检查弹层且次按钮为「恢复提醒」 |
| 快捷方式「记一笔」冷启动 | 不自动弹层，结果照常缓存 |
| 下载中关闭弹层 / 切到其他 tab | 下载继续；重新打开弹层显示当前进度 |
| 下载中杀进程 | 临时文件残留，下次启动时清理 `filesDir/update/*.apk` 中非当前版本的临时文件 |
| 下载中断网 | 状态 `failed`，错误文案「下载失败，请换一个来源重试」，两个来源按钮保留 |
| SHA-256 不一致 | 删除文件，`failed` +「安装包校验失败，请重试」 |
| 磁盘空间不足 | `failed` +「手机空间不足，清理后再试」 |
| 系统安装器被取消 | 保持 `ready`，可再次点「安装」 |
| 「安装未知应用」未开启 | `need_permission`，引导到系统设置；返回后恢复可安装 |
| 更新说明为空 | 隐藏 `#updNotes`，不留空白块 |
| 更新说明超长 | 区块内滚动，最多 6 行高度 |
| 超大版本号 / 非数字 | 按失败处理，不弹层 |
| Gitee 与 GitHub 都失败 | `failed` 态保留两个按钮，用户可反复重试或关闭 |
| 横竖屏切换 | 弹层随 `configChanges` 保持打开；进度不丢（以原生状态为准） |

## 7. 验收标准（逐条可判真假）

1. 冷启动后，`update.json` 的 `versionCode` 高于本机时，自动弹出 `#sheetUpdate`，`#updTitle` 为 `发现新版本 <versionName>`。
2. 冷启动进入后**没有**任何定时器继续请求 `update.json`；App 切后台再回前台（不重启进程）不触发第二次检查。
3. 通过「记一笔」快捷方式启动且存在新版时，不自动弹层；下次正常启动会弹。
4. 点「我的 → 检查更新」，无新版时只出现 `已是最新版本` toast，不弹层。
5. `versionCode` 等于本机时不弹层。
6. 点「本版本不再提醒」后，写入 `lilcount.updateIgnored` 且冷启动不再弹；把远端 `versionCode` 调高 1 后冷启动会再次弹。
7. 已忽略状态下手动检查：弹层出现，`#updSecondary` 文案为 `恢复提醒`；点击后该键被删除并提示 `已恢复提醒`。
8. 点「下载并安装」后弹层显示进度条，`#updPct` 单调递增到 `100%`，`#updBar` 宽度随 `#updPct` 变化。
9. 下载中关闭弹层，再打开「检查更新」（或等 `__resume`）时进度仍在，且没有重新从 0 开始。
10. 下载中点「取消下载」后，`filesDir/update/` 内对应临时文件不存在，界面回到 `available`。
11. 篡改 `update.json` 的 `sha256` 后下载，状态为 `failed`，文案为 `安装包校验失败，请重试`，且临时文件被删除。
12. 下载失败时，弹层只显示两个来源按钮：主按钮 `从 Gitee 下载（国内直连）`、次按钮 `从 GitHub 下载（可能无法连接）`；点击不会打开浏览器。
13. 校验通过后自动拉起系统安装器；未开启安装权限时显示 `需要允许安装应用`，主按钮为 `去开启`。
14. 「我的」底部显示真实 `versionName`，与 `AndroidManifest.xml` 一致；不再出现写死的 `0.38`。
15. 深浅色下弹层背景、进度条、失败文案颜色分别取自 `--bg`、`--blue`、`--pink`，无新增色值。
16. 390×844 与 360×800 下弹层无横向滚动，三个按钮全部可见且不被 tabbar 遮挡。
17. 打开更新弹层时按返回键只关弹层，不退出 App；下载不中断。
18. `node --check app/assets/app.js` 退出码 0；`build.ps1` 出包成功，包名仍为 `com.orangefish.lilcount`。
19. 未新增任何 `uses-permission`；`git diff` 中 `AndroidManifest.xml` 只有 `<provider>` 一处新增。
20. 更新说明含 HTML 片段时按纯文本显示，不执行、不注入。
21. 已有 0.39 待安装包、远端为 0.40 时：标题同时出现两个版本号，主按钮为「安装已下载的 0.39」；点击安装的是 0.39，不得出现「发现新版本 0.40」配「安装」的组合。
22. 安装器成功拉起后，`downloadState()` 回到 `idle`，`filesDir/update/` 下不再有该 APK；用户取消安装则包与记录都保留。
25. 不经过任何安装器回执（模拟 `RESULT_CANCELED` 或无回调），只要当前已装 `versionCode` 达到记录值，回到前台后 `downloadState()` 即为 `idle`。
26. 当前已装 `versionCode` 仍低于记录值时，回到前台后记录与 APK 都保留，界面仍显示「待安装 <包版本>」。
23. `update.json` 缺少 `sha256`、长度不足 64 或含非十六进制字符时，不进入 `downloading`，也不出现「安装」按钮。
24. 断网冷启动：首屏出现后 1 秒内点击 tab 与「记一笔」均有响应；更新检查不得阻塞主线程，超时后静默失败。

## 8. 影响面

### 8.1 前端

| 文件 | 位置 | 改什么 |
|---|---|---|
| `app/assets/index.html` | 「我的」页「数据」分组后 | 新增 `#rowUpdate` / `#icoUpdate` / `#updateHint` |
| | 版本提示行 | 改为 `#versionHint`，去掉写死版本 |
| | `.sheet` 集合末尾 | 新增 `#sheetUpdate` 及其子节点 |
| | `<style>` | 新增 `.upd-notes` / `.upd-track` / `#updBar` / `.upd-meta` / `.upd-error`，只用既有 token |
| `app/assets/app.js` | `var I = {…}` | 新增 `update` 图标 |
| | 图标初始化段 | `$("icoUpdate").innerHTML = I.update;` |
| | 新增独立区块 `// 更新` | `checkUpdate()` / `renderUpdate(state)` / `startDownload()` / `bindUpdate()` |
| | `window.__resume` | 追加一次 `syncUpdateState()`（只同步下载状态，不查更新） |
| | `__back()` | 复用现有 `dismiss()` 即可，无需新分支 |
| | 清空数据 | 一并删除 `lilcount.updateIgnored` |

接缝函数（pi 必须按此命名，便于评审核对）：

```js
function checkUpdate(manual)            // manual=true 时失败要 toast
function renderUpdate()                 // 依据 upd.state 刷新弹层
function beginDownload(url, sha256, size)
function syncUpdateState()              // 只调 Native.downloadState()
window.__updateProgress = function (json) {}
```

### 8.2 原生

| 文件 | 改什么 |
|---|---|
| `app/src/com/orangefish/lilcount/UpdateManager.java`（新增） | 下载、SHA-256、临时文件清理、`ContentProvider` 授权、拉起安装器 |
| `app/src/com/orangefish/lilcount/MainActivity.java` | `Bridge` 新增 §8.3 的方法；`onResume` 不新增检查逻辑 |
| `app/AndroidManifest.xml` | 只新增一个 `<provider>`（见下），**不加权限、不改版本号** |

```xml
<provider
    android:name=".UpdateProvider"
    android:authorities="com.orangefish.lilcount.updates"
    android:exported="false"
    android:grantUriPermissions="true" />
```

`UpdateProvider` 继承 `android.content.ContentProvider`，只实现 `openFile()` 返回 `ParcelFileDescriptor`，`query/insert/update/delete` 返回空或 0。不引 AndroidX。

### 8.3 Bridge 接口（签名固定）

| 方法 | 入参 | 返回 |
|---|---|---|
| `checkUpdate(String url)` | `update.json` 地址 | 原文；失败 `__ERR__<原因>` |
| `appVersion()` | — | `versionName`，如 `0.38` |
| `appVersionCode()` | — | `versionCode` 整数 |
| `startDownload(String json)` | `{url,sha256,size,name,versionCode,versionName}` | `ok` / `__ERR__nohash` / `__ERR__<原因>` |
| `downloadState()` | — | `{state,done,total,err,versionCode,versionName}` JSON |
| `cancelDownload()` | — | `ok` |
| `installApk()` | — | `ok` / `need_permission` / `__ERR__<原因>` |
| `openInstallPermission()` | — | `ok` |

`state` 只能是：`idle | downloading | verifying | ready | failed`。

`versionCode` / `versionName` 来自 §3.4.1 的待安装记录，非 `ready` 时允许为 `0` / 空串。

`checkUpdate` 独立实现，**不复用 `httpGet`**（后者的 `Referer` 写死了东财）。

### 8.4 发布侧（不在代码内）

`update.json` 放在 Gitee 仓库根（`master` 分支），结构固定：

```json
{
  "versionCode": 39,
  "versionName": "0.39",
  "date": "2026-12-05",
  "size": 240000,
  "notes": ["新增检查更新", "修复若干问题"],
  "oss":    { "url": "https://gitee.com/<owner>/lil-count/raw/master/dl/LilCount-0.39.apk" },
  "github": { "url": "https://github.com/OrangeFyyshhh/LilCount/releases/download/v0.39/LilCount-0.39.apk" }
}
```

`sha256` 由构建后生成并写进 `update.json`；`url` 与 `sha256` 必须指向同一个 APK。
客户端默认请求 `https://gitee.com/<owner>/lil-count/raw/master/update.json`；GitHub 只作为备用下载源。
阿里云 OSS 暂不上传，`oss.url` 将来换回 OSS 时无需改代码（按钮文案按 URL 推导）。

### 8.5 不涉及

`lilcount.v1` schema、`save()`、导入导出、`S` 的既有字段、`app/res/**`、版本号、包名、构建脚本。

## 9. 自测要求（交回前必须贴真实输出）

1. `node --check app/assets/app.js` → exit 0。
2. `.\build.ps1 -Version <ver>` → 出包成功，贴包名 / `versionCode` / `versionName` 行。
3. jsdom 用例覆盖 §7 第 1、3、4、5、6、7、14、17、19 条（原生接口用桩），贴 PASS/FAIL 计数。
4. 真机或模拟器验证：下载进度、取消、断网失败、SHA 校验失败、安装权限引导；贴截图或录屏说明。
5. `git diff --stat` 只应出现 `index.html`、`app.js`、`MainActivity.java`、`UpdateManager.java`、`AndroidManifest.xml`。
6. 贴出 `git diff app/AndroidManifest.xml`，确认只有 `<provider>` 一处新增。
