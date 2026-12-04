# review: tab-wheel · Gooey 经典胶囊 · S3 复审 r3 · 2026-12-04

结论：changes-required

分级计数：**0 blocker / 1 major / 0 minor / 0 nit**。

评审对象：主分支 `<repo>` HEAD `14513a8`（实现 `98123fe`，合并 `14513a8`）。
依据：`design/tab-wheel/spec-gooey-c.md`（§3.1 / §8 十三条）、`design/tab-wheel/spec.md` §0 / §3、
`AGENTS.md` §5 / §10、`docs/agent/review-checklist.md` A–H。

本轮只读：未改 `app/**`、`design/**` 生产内容、`docs/**`、`AGENTS.md`、`PROJECT.md`；未 commit；
未构建 APK、未接触签名材料。探针只写在仓库外 `%TEMP%`，本文件是唯一新增产物。

---

## 1. 复跑

| 项 | 结果 |
|---|---|
| `node --check app/assets/app.js` | exit 0 |
| jsdom `wheel / scrub / share / smoke`（`NODE_PATH=%TEMP%\lc-jsdom\node_modules`，argv[2]=`<repo>`） | 101 / 43 / 45 / 18，共 **207 条全 PASS** |
| `index.html` 6 位十六进制 | **43**（未变） |
| 本次 diff（`e6dac37..14513a8`）新增行十六进制 | **0** |
| 版本 / 包名 | `versionCode=40` / `versionName=0.39` / `com.orangefish.lilcount` 未动 |
| 脱敏 §10.6 三条 `git grep` | 前两条只命中 `AGENTS.md` 规则自身示例，第三条无输出；`git status` 干净 |

---

## 2. r2 五项逐条

| # | 项 | 判定 | 证据 |
|---|---|---|---|
| B1 | 触摸横拖被 `lostpointercapture` 当场取消 | **通过** | 见 §2.1 |
| M1 | 冷启动快速点按首帧 >320ms | **通过** | 见 §2.2 |
| m3 | warm 早退顺序 / 静音门控 / autoplay 警告 | **点按路径通过；拖动路径不通过** | 见 §2.3 与 §3 |
| n3 | 无 JS 静态选中标记 | **通过** | 见 §2.4 |
| n4 | window 兜底不校验 `pointerId` | **通过** | 见 §2.5 |

### 2.1 B1：已修，真实触摸管线 8 组全部通过

方法：每次全新 target，`Emulation.setDeviceMetricsOverride`（390×844 / 360×800），
`Input.dispatchTouchEvent`（真实触摸管线），`touchStart` 落在起点格中心；慢拖 140–150ms/步，
快拖 16ms/步；每步读胶囊 `getComputedStyle(...).transform` 的 `matrix` x；松手后等 700ms 看落位。

| 布局 | 方向/速度 | 胶囊 x 实测 | 落位 |
|---|---|---|---|
| 390 | 左拖慢 | `38.02 → 57.52 → 77.03 → 96.53 → 116.03` | `stats` / `p-stats` |
| 390 | 左拖快 | `38.02 → 57.52 → 77.03 → 96.53`（第 5 次被合帧，末端同） | `fund` / `p-fund`（甩动 +1 格） |
| 390 | 右拖慢（从 fund） | `194.02 → 174.53 → 155.03 → 135.53 → 116.03` | `stats` |
| 390 | 右拖快（从 fund） | `194.02 → 174.53 → 155.03 → 135.53`（末端同） | `ledger`（甩动 −1 格） |
| 360 | 左拖慢（18px/步） | `35.1 → 53.1 → 71.1 → 89.1 → 107.1` | `stats` |
| 360 | 左拖快（18px/步） | `35.1 → 53.1 → 71.1 → 89.1`（末端同） | `fund` |
| 360 | 右拖慢（从 fund） | 镜像序列，末值 `107.1` | `stats` |
| 360 | 右拖快（从 fund） | 镜像序列 | `ledger` |

- 390 第 3 帧 `77.03` 与 spec 的 `77.02` 差 0.01px：`width:60.45px` 的 1/64 px 布局取整，
  仍在 spec §8.2 的 0.5px 误差内。
- 每组拖动都出现 1 次 `lostpointercapture`，`target=svg`（隐式捕获 → host 的转移事件），
  随后 `gotpointercapture target=tabWheel`，拖动继续；没有再被当成取消。
- 反向确认：先把拖动拖过阈值、确认 host `hasPointerCapture=true`，再从页面 JS 调
  `host.releasePointerCapture(id)`。结果 `lostpointercapture` 的 `target=tabWheel`，
  胶囊立即回 `committed`（`18.52`）并进入 `.settling`，后续 move 不再跟手，`pointerup` 后
  `.tab.on` 仍为 `ledger`、`p-ledger` 仍 active、`osc=0`。说明“真正丢捕获”仍会取消，没有被写死成忽略。

### 2.2 M1：快速点按已达标（20 个全新 target）

方法：每次 `Target.createTarget` + `Target.attachToTarget({flatten:true})` +
`Emulation.setDeviceMetricsOverride`，`Page.navigate` 后等 `#tabWheel.ready` 再等 600ms；
`Input.dispatchTouchEvent` 按住后立即抬起；采集 `pointerup.timeStamp` →
`#p-fund.active` → active 后第一个 rAF，同时记录 app 的 `pointerup` handler
`performance.now() − e.timeStamp` 与 `PerformanceObserver` longtask。

16 次 390×844 + 4 次 360×800；实际按住 **3.6–45.0ms**，全部 ≤45ms。

| 指标 | 实测范围 | 门槛 |
|---|---|---|
| `pointerup.timeStamp` → `#p-fund.active` | **268.9–283.5ms** | ≤320ms |
| → active 后第一个 rAF | **286.1–299.9ms** | ≤320ms |
| handler 延迟 | **3.6–16.8ms** | ≤60ms |
| 10 次鼠标点击 → 首帧 | **274.5–290.4ms**；handler `0.2–0.5ms` | ≤320ms / ≤60ms |

longtask：每次记录到的是页面启动任务（`start 9.7–22.7ms / dur 52–67ms`，结束 ≤90ms），
比本次 `pointerdown`（约 750ms+）早约 700ms；**没有 longtask 落在 down→首次绘制窗口**。
派单文字写“longtask 列表为空”，按“交互窗口为空”判通过；若按整页生命周期字面理解，则启动任务仍在列表里，
记录在此供协调者复核。

### 2.3 m3：点按路径全部通过，拖动路径见 §3

- 启动：`ac=0`、`osc=0`，没有无条件建 context。
- 首次点按「查询」：时间线 `down@771.8 → up@803.8 → p-fund active@1071.0 → new AudioContext@1087.4`，
  即落位帧之后 16.4ms 才建，`state=running`；本次 `osc=0`（首切静音）。
- 第二次点按「统计」：`osc=1`（第二次起恢复落位音）。
- 静音：冷启动前写入 `prefs.sound=false`，点「查询」页面照常到 `p-fund`，`ac=0`、`osc=0`。
- 右键 `mousePressed button=right`：`ac=0`。
- 双指同时按下（第二根 `isPrimary=false`）：`ac=0`。
- 点按路径 `Log.entryAdded` + `Runtime.consoleAPICalled` 全量抓：0 条 autoplay 警告。

### 2.4 n3：无 JS 静态标记通过

`Network.setBlockedURLs(["*app.js*"])` 后重新加载，`#tabWheel` 无 `ready` 类：

| 检查 | 浅色 | 深色 |
|---|---|---|
| 选中项文字 | `rgb(154,148,136)`（`--label3`），与未选中一致，可辨认 | `rgb(154,148,136)` on `rgb(21,20,15)` |
| `::after` 内容/尺寸 | `content:""`，`16px × 1px` | 同 |
| 圆角 | `0px` | `0px` |
| 背景色 | `rgb(92,87,78)`（`--label2`） | `rgb(189,182,166)`（`--label2`） |
| 定位 | `position:absolute; bottom:6px;` 水平居中 | 同 |

规则只来自 `index.html:216` 的 CSS，不依赖 JS，也没有新增十六进制色值。浅色下选中文字对比度仍约 2.75:1
（与 r2 记录一致），但选中状态现在由 1px 墨线承担，满足本轮 n3 的“可读 + 有静态标记”。

### 2.5 n4：多指兜底与带外松手通过

- 真实触摸：第一根手指在 `ledger` 拖到 `x=38.02`（`cls=wheel ready dragging`）；第二根手指按下再抬起，
  第一根仍 `dragging`、x 仍 `38.02`；第一根继续 move 到 `57.52`；第一根抬起才落位。之后点「查询」正常到 `p-fund`。
- 合成 pointerId 对照：`pointerup id=12` 落在 window 时 drag 保持 `dragging`；`pointerup id=11` 落 window
  才进入 `.settling` 并回位。
- 鼠标在导航带外松手（`(195,200)`）：`cls` 回到 `wheel ready`、无 `.dragging`、胶囊回 `18.52`；
  下一次点「查询」正常切到 `p-fund`。

---

## 3. 打回项

### M1R [major] 冷启动首个手势是“跨格拖动”时，跨格反馈仍会在 `down→up` 窗口内 `new AudioContext()`，并产生 autoplay 警告

- 位置：`app.js:553`（pointermove 跨格调 `feedback()`）→ `app.js:366`（`audio.key()`）→
  `app.js:112-114`（`tone()` 调 `ac()`）→ `app.js:103-107`（首次 `new C()`）。
  对应硬约束：`spec-gooey-c.md:57`「不得在任何手势的 down→up 窗口内构造」。
- 机制：`98123fe` 只把 `commit()` 的落位音改成“context 未建就跳过”（`app.js:404`）并把预热推迟到
  `warmLater()`（`app.js:409-419`），但**跨格反馈不复用这个门控**。冷启动第一次拖动只要跨过格中心，
  `feedback()` 就同步走 `audio.key()` → `tone()` → `ac()`，在手指仍按下时构造 `AudioContext`。
- 实测（全新 target，390×844，真实触摸）：
  - 24 次“冷启动首手势 = 快拖（8ms 后移动 60px，2–30ms 后抬起）”：
    **24/24 的 `AudioContext` 构造发生在 down→up 内**，构造耗时 `18.7–77.8ms`，`state=suspended`
    （另一次独立样本最高 87.5ms）；
    日志采样的 10 次每次 2 条 `The AudioContext was not allowed to start...`；
    其中 1 次首帧 **344.9ms**（>320）、handler 延迟 **72.1ms**（>60）；其余 23 次首帧 268.8–306.2ms。
  - 冷启动首手势 = 慢拖：AC 在拖动中构造 `99.7ms`，伴随 `102ms` longtask，2 条 autoplay 警告。
  - 对照（同一脚本每两轮一次零成本 stub，共 8 次）：首帧最大 **282.9ms**、handler 最大 **16.5ms**，
    证明上面的超限来自真实 AC 构造。
  - 首手势为拖动时 `osc=2`：跨格反馈 1 声 + 落位 1 声，也偏离了 §3.1“冷启动后第一次切页没有落位音”的说明。
- 影响：违反 §3.1 的绝对约束；首次拖动会出现 20–100ms 主线程停顿（低端机可能更久），
  最坏一次首帧/ handler 超过 320/60 门槛；控制台 autoplay 警告重新出现（m3 的“无警告”条件在拖动路径不成立）。
- 可复现：
  1. `Target.createTarget` 全新 target，390×844，`Emulation.setTouchEmulationEnabled(true)`；
  2. `Page.navigate` 到 `<repo>/app/assets/index.html`，等 `#tabWheel.ready` 后等 600ms；
  3. 在 `ledger` 中心 `touchStart`；8ms 后 `touchMove` 到 `x−60`；2–30ms 后 `touchEnd`；
  4. 记录 `new AudioContext()` 的调用时刻与 down/up 时间戳，并全量抓 `Log.entryAdded`：
     会看到 AC 在 down/up 之间、`suspended`，以及 2 条 autoplay 警告。
- 建议修法：给 `feedback()`（或 `tone()`）加与 `commit()` 相同的 `audio.ready()` 门控——
  冷启动第一次拖动只做 haptic、不出声，等 `commit()` 后的 `warmLater()` 建好 context；
  不要改成在 `pointerup` 里建（会把长任务重新压到落位路径）。修完用同一套 24 次冷启动拖动复测：
  down→up 内 AC 构造次数为 0、首帧 ≤320ms、handler ≤60ms、autoplay 警告 0。

---

## 4. 回归通过项

| 项 | 结果 |
|---|---|
| 点击落位时间线 | 冷启动快速点按 active 268.9–283.5ms、首帧 286.1–299.9ms；普通鼠标点击首帧 274.5–290.4ms，均 ≤320ms |
| `pointerdown` 不捕获 | 按下及 6px 阈值前 `hasPointerCapture=false`；确认成拖动后才出现 `gotpointercapture target=tabWheel` |
| 拖动 1:1 | 390 慢拖 `38.02/57.52/77.03/96.53/116.03`；360 慢拖 `35.1/53.1/71.1/89.1/107.1`，与 `cell×(i+0.5)−0.31·cell` 一致 |
| 纵向交还浏览器 | 触摸 `dx=8, dy=−60`：不切页、胶囊 x 不变、无 `.dragging`；`touch-action:pan-y` 保留 |
| `pointercancel` 不提交 | 60px 拖动后 `touchCancel`：页面仍 `p-me`、`.on` 仍 `me`、`osc` 不增，胶囊回位 |
| 返回键抢拖动 | `stats` 拖向 `ledger` 途中 `window.__back()`：立刻 `p-ledger`；随后 `pointerup` 仍 `ledger`，`osc=0` |
| 键盘 `silent` 单次参数 | `ArrowRight`：`stats→fund`、`osc=0`；聚焦「查询」按 Enter：`fund`、`osc=0`；随后指针点按 `osc=1`，没有泄漏 |
| 90ms 限流 | 快速跨两格：两个振荡器间隔 **93.9ms**（≥90） |
| `prefers-reduced-motion` | `Emulation.setEmulatedMedia(reduce)` 点「查询」：192.4ms 后 active，≤320ms；不拉长 |
| 360 / 390 布局 | 390：四格 `0–97.5/97.5–195/195–292.5/292.5–390`，`scrollWidth=clientWidth=390`；360：`0–90/90–180/180–270/270–360`，`scrollWidth=clientWidth=360` |
| 胶囊停靠位 | 390 `18.52–78.96 / 116.03–176.47 / 213.53–273.97 / 311.02–371.46`；360 `17.10–72.90 / 107.10–162.90 / 197.10–252.90 / 287.10–342.90`；均在带内 |
| 居中误差 | 390 中心 `48.74/146.25/243.75/341.24` vs `48.75/146.25/243.75/341.25`；360 全为 `45/135/225/315`；≤0.01px |
| 胶囊宽度 | 390 `60.44px`、360 `55.80px`，与 `0.62×cell` 误差 <0.02px |
| 色值红线 | `index.html` 43 个 6 位十六进制；本次 diff 新增行 0 个十六进制 |
| 圆角 | 新增规则无圆角；非零圆角仍只有 `.wheel-blob` 的 `19px` 与 **既有 m4** `.switch` 的 `11px/50%`（见 §5 已知例外，不计本轮） |
| 脱敏 | §10.6 三条 grep 只命中 `AGENTS.md` 规则示例，第三条为空；本文件不含本机绝对路径/用户名/设备序列号 |
| 版本 / 构建 | 未构建 APK；`versionCode=40` / `versionName=0.39` / 包名未动 |

---

## 5. 已知例外（不计入本轮）

| 项 | 说明 |
|---|---|
| `.switch` 11px / 50% 圆角（r2 m4） | `index.html:276` / `:279` 既有，`spec-gooey-c.md` §9 已列为本轮不改。因此“除 `.wheel-blob` 外无圆角”按字面仍不成立，但**本轮没有新增圆角** |
| 首次切页无落位音 | 点按路径成立（`osc=0`）；拖动路径见 §3 的 M1R，属于需要修的残留 |

---

## 6. 环境阻塞

1. **Android WebView 真机**：触摸拖动、首次 `AudioContext` 耗时、落位音可闻性仍需真机复验；本轮只覆盖 Chromium 158 的 CDP 真实触摸管线。
2. **低端机首帧量级**：headless 下 AC 构造 18.7–99.7ms，低端机可能明显更慢；§3 的 344.9ms 是单次实测，不是上界。
3. **真实硬件返回键**：用 `window.__back()` 模拟，未接 Android 返回键时序。
4. **系统级 `prefers-reduced-motion`**：用 `Emulation.setEmulatedMedia` 模拟，未在真机系统设置验证。

---

## 7. 修复顺序

1. **M1R（major）**：给跨格 `feedback()` 加 `audio.ready()` 门控（或把首次拖动的声音整体推迟到 `warmLater()` 之后），
   保证冷启动第一次拖动期间不构造 `AudioContext`。
2. 复测：24 次全新 target 的冷启动拖动（含快拖/慢拖），down→up 内 AC 构造 0 次、首帧 ≤320ms、
   handler ≤60ms、autoplay 警告 0；再重跑 §2.2 的 20 次点按，确认没有回退。
3. 修完后按 `docs/agent/review-checklist.md` §4 回 S3 复审；本轮改动点在 `mountTabWheel()` 的公共反馈路径，
   建议再开新会话复评。
