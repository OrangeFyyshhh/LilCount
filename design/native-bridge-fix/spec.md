# 原生桥零参方法调用修复（native-bridge-fix）

> 版本基线：0.38（`versionCode 38` / `versionName 0.38`）。本 feature **只修前端调用方式**，
> 不改 Java 方法签名、不改 Manifest、不改包名与版本号。
> 关联：`design/auto-update/spec.md`（自动更新的界面与状态机保持不变，本 spec 只修它依赖的桥调用）。

## 0. 硬约束（先读）

> **修订（2026-12-03）**：§0.3、§7.15、§8.1 中「不改 Manifest / 不新增权限」的表述已由
> `spec-addendum-20261203.md` §3 修订——真机发现 Android 8+ 应用内安装必须声明
> `REQUEST_INSTALL_PACKAGES`，协调者已批准（决策门 `gate_d285975ac490`）。冲突处以 addendum 为准。

1. 只允许改 `app/assets/app.js`。`index.html` **不需要**改：显示逻辑已经读真实版本号，空白是桥调用失败导致的。
2. 不改 `app/src/**`：`@JavascriptInterface` 方法签名（含零参方法）一律保持原样。
3. ~~不改 `app/AndroidManifest.xml`~~（已由 addendum 修订：仅新增 `REQUEST_INSTALL_PACKAGES`）、包名、`versionCode` / `versionName` 不变，不新增其它权限、不引入依赖 / Gradle。
4. 不改 `S`、`save()`、`lilcount.v1` schema、导入导出、`lilcount.updateIgnored` 语义。
5. 无视觉改动：颜色、间距、文案、动效一律不动。因此本 feature 不产出 `shots/`（design-spec §1 的截图要求针对视觉状态）。
6. 基准视口与深浅色规则继续沿用既有页面，本 feature 无新增样式。

## 1. 入口与页面

无新增入口、无新增页面。受影响的是已有入口背后的原生调用：

| 入口 | 触发 | 受影响方法 |
|---|---|---|
| 冷启动 / 手动「检查更新」 | 版本比对、`downloadState()` 同步 | `appVersion`、`appVersionCode`、`downloadState` |
| 更新弹层「下载并安装」 | 开始下载 | `startDownload`（带参，不受影响，需回归） |
| 更新弹层「取消下载」 | 中止下载 | `cancelDownload` |
| 更新弹层「安装」/「去开启」 | 拉起安装器 / 安装权限页 | `installApk`、`openInstallPermission` |
| 返回键 | `window.__back()` 最后一步退出 App | `finishApp` |
| 「我的」底部版本行 / 「检查更新」副标题 | 页面绘制 | `appVersion` |

## 2. 结构

### 2.1 唯一的桥封装

`app/assets/app.js` 内只有一个与原生通信的函数（私有，不导出）：

```js
function nativeCall(method, arg)   // method: 桥方法名；arg: 带参方法的唯一实参
```

所有业务调用点都经过它，没有别处直接访问 `window.Native`。修复范围只此一个函数体加 `__back` 的判定说明。
新增诊断全局 `window.__nativeErrors`：数组，元素 `{ method, message }`，最多保留 20 条，不写入 `localStorage`。

### 2.2 调用点清单（逐个核对）

| 方法 | 参数 | 调用点（app.js 行号为修复前基线） | 修复后调用 |
|---|---|---|---|
| `appVersion` | 0 | `localVersionName()` :1811 | `nativeCall("appVersion")` |
| `appVersionCode` | 0 | `localVersionCode()` :1816 | `nativeCall("appVersionCode")` |
| `downloadState` | 0 | `syncUpdateState()` :2139 | `nativeCall("downloadState")` |
| `cancelDownload` | 0 | `cancelUpdate()` :2046 | `nativeCall("cancelDownload")` |
| `installApk` | 0 | `doInstall()` :2059 | `nativeCall("installApk")` |
| `openInstallPermission` | 0 | `bindUpdate()` 主按钮 :2177 | `nativeCall("openInstallPermission")` |
| `finishApp` | 0 | `window.__back` :1404 | `nativeCall("finishApp")` |
| `platform` | 0 | 无调用点 | 不用改；修复后可用 |
| `setScheme` | 1 | `applyTheme()` :958 | 保持 1 参 |
| `saveImage` | 1 | 分享卡 :1335 | 保持 1 参 |
| `updateWidget` | 1 | `pushWidget()` :1361 | 保持 1 参 |
| `httpGet` | 1 | 基金行情 4 处 :1434/:1461/:1483/:1513 | 保持 1 参 |
| `checkUpdate` | 1 | `checkUpdate()` :1950 | 保持 1 参 |
| `startDownload` | 1 | `beginDownload()` :2028 | 保持 1 参（JSON 含 `versionCode`/`versionName`） |

## 3. 交互与状态

### 3.1 根因（已由 WebView DevTools 取证）

当前实现恒按 1 个实参调用：

```js
function nativeCall(method, arg) {
  try {
    if (window.Native && typeof window.Native[method] === "function") return window.Native[method](arg);
  } catch (e) {}
  return null;
}
```

Android WebView 通过反射按**实参个数**匹配 `@JavascriptInterface` 方法。零参方法被传入
`undefined` 后按 1 参查找失败，抛 `Error: Method not found`，又被 `catch (e) {}` 吞掉返回 `null`。

直接证据：`Native.appVersion()` → `"0.38"`；`Native.appVersion(undefined)` → 抛 `Method not found`。

受影响（零参）：`appVersion`、`appVersionCode`、`downloadState`、`cancelDownload`、`installApk`、
`openInstallPermission`、`finishApp`。另有未使用的 `platform()` 同属零参，修复后一并可用。

带参方法（`httpGet`、`startDownload`、`checkUpdate`、`saveImage`、`setScheme`、`updateWidget`、`readText`）
不受影响，但必须回归确认参数仍原样传递。

### 3.2 修复：按实参个数分派 + 错误可观测

`nativeCall` 改为：

1. 桥或方法不存在 → 返回 `null`（保持既有「无原生壳」降级语义，`__back` 的 `history.back()` 兜底依赖它）。
2. 调用方**只传 method** → 用 0 个实参调用：`window.Native[method].apply(window.Native, [])`。
3. 调用方传了第二个实参 → 用 1 个实参调用：`window.Native[method].apply(window.Native, [arg])`。
   判定依据是 `arguments.length >= 2`，**不是** `arg === undefined`——显式传 `undefined` 的带参方法仍按 1 参调用。
4. `void` 方法成功时返回 `undefined`（WebView 的真实语义），失败/桥缺失返回 `null`；调用方据此区分。
5. `catch` 不再静默：把 `{method, message}` 追加到 `window.__nativeErrors`（上限 20 条）并 `console.error`；
   仍返回 `null` 让 UI 降级，但错误可被断言与排查。

约定（写进代码注释）：**零参方法必须只写 `nativeCall("x")`；带参方法必须写 `nativeCall("x", arg)`**。

### 3.3 各入口的状态转移

| 动作 | 修复前 | 修复后 |
|---|---|---|
| 绘制版本行 | `appVersion` 失败 → 返回 `null` → 只显示「LilCount · 记账」「当前」 | 返回 `"0.38"` → 「LilCount 0.38 · 记账」「当前 0.38」 |
| 冷启动检查 | `appVersionCode` 返回 `null` → `parseInt(null)` = `NaN` → 本地码 0 → 任何正整数都算新版 | 本地码 38 → 只有 > 38 才提示 |
| 同步待安装包 | `downloadState` 返回 `null` → 直接 return，界面永远不知道有已下好的包 | 解析 JSON → 恢复 `ready` / 待安装提示 |
| 点「安装」 | `installApk` 返回 `null` → 不匹配 `need_permission` / `__ERR__` → 走 `ok` 分支但**安装器根本没被调用** | 真正调用 → `ok` / `need_permission` / `__ERR__` 三态正确分流 |
| 点「取消下载」 | `cancelDownload` 返回 `null`，原生继续下载 | 原生停止并删临时文件，界面回 `available` |
| 点「去开启」 | `openInstallPermission` 返回 `null`，设置页不打开 | 打开系统「安装未知应用」页 |
| 返回键退出 | `finishApp` 返回 `null` → 误走 `history.back()`（WebView 历史为空，表现为无反应） | 成功返回 `undefined` → 不误兜底；桥缺失/抛错仍走 `history.back()` |

### 3.4 不改变的行为

- 下载进度回调 `window.__updateProgress`、检查回调 `window.__updateCheck` 的时序与解析逻辑不变。
- 更新弹层的状态机（`available / downloading / verifying / ready / need_permission / failed`）不变。
- 失败重试、忽略版本、`__resume` 同步时机不变。

## 4. 文案（定稿）

无新增文案。修复后既有文案按原 spec 正确显示：

| 位置 | 修复后 |
|---|---|
| `#versionHint` | `LilCount 0.38 · 记账`（真机 0.38） |
| `#updateHint`（无待安装包） | `当前 0.38` |
| `#updateHint`（有 0.39 待安装包） | `待安装 0.39` |
| 更新弹层按钮 | 沿用 `design/auto-update/spec.md` §4，一字不改 |

## 5. 视觉

无改动。不新增色值、字体、圆角、间距、动效；不新增或修改 `shots/`。
唯一的可见变化是版本号从空串恢复为真实值（`#versionHint` / `#updateHint`），文案规则见 §4。

## 6. 空态 / 异常 / 边缘

| 场景 | 修复后行为 |
|---|---|
| 浏览器 / jsdom 无 `window.Native` | `nativeCall` 返回 `null`；版本行为「LilCount · 记账」「当前」，不抛异常 |
| 原生方法抛异常（真实错误，非参数不匹配） | 记录到 `window.__nativeErrors` 并 `console.error`；UI 降级，不中断 IIFE |
| 零参方法被误传参数 | 仍按 1 参调用（调用方错误），但不再被静默吞掉：错误进 `__nativeErrors` |
| `appVersion` 返回空串 / `null` | 维持既有降级：「LilCount · 记账」，不显示 `undefined` |
| `downloadState` 返回非 JSON / `__ERR__*` | `syncUpdateState()` 直接返回，界面状态不变（既有逻辑） |
| `installApk` 返回 `need_permission` | 进入 `need_permission`，主按钮「去开启」，点击调用 `openInstallPermission()`（0 参） |
| `installApk` 返回 `__ERR__*` | 停留 `ready`，`#updError` + toast「无法打开安装器」（既有逻辑） |
| 安装器成功拉起 | `undefined` 不是 `null`，`__back` 不再误触发 `history.back()` |
| 下载中点「取消下载」 | `cancelDownload()` 真正执行，原生删除临时文件，界面回 `available` |
| 原生异常连续发生 | `__nativeErrors` 只保留最近 20 条，不增长、不影响业务 |

## 7. 验收标准（逐条可判真假）

1. `app.js` 中 `nativeCall` 按 `arguments.length` 分派；零参方法调用点全部是 `nativeCall("<method>")`（无第二实参）。
2. 用「参数个数严格」的 jsdom 桩（arity 不匹配即 `throw new Error("Method not found")`）启动页面：
   `#versionHint.textContent === "LilCount 0.38 · 记账"`，`#updateHint.textContent === "当前 0.38"`。
3. 同一严格桩下，`appVersion`、`appVersionCode`、`downloadState`、`cancelDownload`、`installApk`、
   `openInstallPermission`、`finishApp` 均以 0 实参被调用（桩侧计数各 ≥ 1），且 `window.__nativeErrors.length === 0`。
4. 判真/判假分界：测试桩记录每次调用的 `arguments.length`，断言零参方法为 0；修复前该断言必然失败（记录为 1），修复后通过。
   评审须看到这条用例在旧代码上失败、新代码上通过。
5. 带参方法仍传 1 参：`startDownload` 收到可解析 JSON，含 `versionCode` / `versionName` / `sha256`；`checkUpdate` 收到 `update.json` URL。
6. 真实异常不被吞：让 `appVersion` 抛一条普通异常（参数个数正确），`window.__nativeErrors` 记录 1 条且含方法名与消息，
   同时 `#versionHint` 仍渲染为「LilCount · 记账」，页面不白屏。
7. 无桥场景（不注入 `window.Native`）：页面正常启动，`#versionHint === "LilCount · 记账"`，`__nativeErrors.length === 0`。
8. `node --check app/assets/app.js` 退出码 0。
9. 既有 jsdom 套件不改断言：`update.js` 116 PASS / 0 FAIL，`updatekeys.js` 20 PASS / 0 FAIL。
10. `.\build.ps1 -Version 0.38` 退出码 0；`aapt dump badging` 仍为 `com.orangefish.lilcount` / `versionCode 38` / `versionName 0.38`。
11. 模拟器真机（Android 14 / API 36）：安装新 0.38 后「我的」显示 `LilCount 0.38 · 记账` 与 `当前 0.38`。
12. 真机：下载完成后点「安装」能拉起系统安装器；安装成功重进 App 后 `versionCode = 39`，待安装记录清空、APK 删除。
13. 真机：下载中点「取消下载」立即停止，`filesDir/update/` 无残留 APK，界面回可下载态。
14. 真机：已下载待安装包时冷启动，界面显示「待安装 0.39」，弹层可进入「安装」态并再次拉起安装器。
15. `git diff --stat` 只含 `app/assets/app.js`、`design/native-bridge-fix/**`，以及 addendum §3 批准的两处（`AndroidManifest.xml` +1 行权限、`UpdateManager.install()` 的 `try`/`SecurityException`），无其它夹带。
16. 脱敏：`AGENTS.md §10.6` 三条扫描无本机路径 / 密钥输出。

## 8. 影响面

### 8.1 代码

| 文件 | 改什么 | 不改什么 |
|---|---|---|
| `app/assets/app.js` | 仅 `nativeCall()` 函数体（按 arity 分派 + `__nativeErrors` + `console.error`）；`window.__back` 的注释/判定说明 | 所有调用点签名、其余业务逻辑、`S` / `save()` |
| `app/assets/index.html` | 不改 | — |
| `app/src/**`、`AndroidManifest.xml`、`build.ps1` | 不改 | — |

### 8.2 测试

| 位置 | 内容 |
|---|---|
| `<toolchain>/jsdomtest/nativebridge.js`（仓库外） | §7 第 2–7 条；arity 严格桩 + 异常可观测 + 无桥降级 |
| `<toolchain>/jsdomtest/update.js`、`updatekeys.js` | 既有套件，**不许改断言**；必须原样全绿 |

### 8.3 不涉及

`lilcount.v1` schema、`save()`、导入导出、`S`、`app/res/**`、版本号、包名、权限、构建脚本、
自动更新的界面与状态机（`design/auto-update/spec.md` 仍然有效）。

## 9. 回滚方式

单文件、单函数回滚：`git checkout -- app/assets/app.js`（或还原 `nativeCall` 一个 hunk）+ 删除
`design/native-bridge-fix/`。无数据迁移、无 schema 变更、无版本号变更，回滚后即为当前 0.38 行为。

## 10. 已知风险

1. `arguments.length` 分派要求调用方严格遵守「零参不传第二实参」。新增桥方法时若传 `undefined`，
   会以 1 参调用并在 `__nativeErrors` 留痕，不会再静默失败。
2. `window.__nativeErrors` 是诊断用全局，上限 20 条，不参与业务逻辑、不写入 `localStorage`。
3. 本修复不改变 Java 侧对未知方法的处理；WebView 仍会对真正不存在的方法抛错，现由 `__nativeErrors` 记录。
