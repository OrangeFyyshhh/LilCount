# review: tab-wheel · Gooey 经典胶囊 · S3 复审 r5 · 2026-12-04

结论：changes-required

分级计数：**0 blocker / 1 major / 0 minor / 0 nit**（r4 的 n1 已确认修好，见 §4 的 n1 条目）。

评审对象：主分支 `<repo>` HEAD `769e462`（实现 `0ed6323`，合并 `769e462`）。
依据：`design/tab-wheel/spec-gooey-c.md` §3 / §3.1 / §8、`design/tab-wheel/spec.md` §0，`AGENTS.md` §10，
`docs/agent/review-checklist.md` A–H。

本轮只读：未改 `app/**`、`design/**` 生产内容、`docs/**`、`AGENTS.md`、`PROJECT.md`；未 commit；
未构建 APK、未接触签名材料。探针只写在仓库外 `%TEMP%/r5/`，本文件是唯一新增产物。工作区 `git status` 干净。

---

## 1. 复跑基线

| 项 | 结果 |
|---|---|
| `node --check app/assets/app.js` | exit 0 |
| jsdom `share / wheel / scrub / smoke` | 45 / 123 / 43 / 18，共 **229 条全 PASS**，四个进程 exit 0 |
| `index.html` 6 位十六进制 | **43**（未变） |
| 本次 diff（`de745bf..769e462`）新增行十六进制 | **0** |
| 本次 diff 新增 `border-radius` | **0**（非零圆角仍只有 `.wheel-blob` 19px 与既有 `.switch` 11px/50%） |
| 版本 / 包名 | `versionCode=40` / `versionName=0.39` / `com.orangefish.lilcount` 未动 |
| §10.6 三条 `git grep` | 前两条只命中 `AGENTS.md` 规则自身示例，第三条无输出 |

---

## 2. M1R-2 复测：**已修复**

r4 的判据是：冷启动首次落位后 **2–30ms 内**开始第二次手势，第二次 `pointerdown → pointerup` 内
`new AudioContext()` 必须为 0；首帧 ≤320ms；handler ≤60ms；之后 context 仍只建一次、落位音恢复。

方法：每个样本 `Target.createTarget` 全新 target，`Emulation.setDeviceMetricsOverride`
（390×844 / 360×800）+ `Emulation.setTouchEmulationEnabled`，`Input.dispatchTouchEvent` 走真实触摸管线。
在文档创建前注入 `AudioContext` 包装（记录构造时刻与「构造时是否有触点按下」）、`PerformanceObserver`
（longtask）、rAF 帧时间线、`MutationObserver` 监听 `#p-fund.active`；`pointerup` 用冒泡阶段监听器量 handler 完成时刻。
落位后的第二次手势用两种触发：**MutationObserver 在 active 那一帧立刻按下**，以及**固定延时 120 / 200ms**；
按下后分别保持 8–45ms（快速点按）与 300–340ms（按住不放）。

### 2.1 真实 rAF（不做任何时间线改动）

| 批次 | 样本 | 落位→第二次 down | down→up 内 AC | 首帧 | 备注 |
|---|---|---|---|---|---|
| A（MO / 延时） | 6 | 16.5 / 17.4 / 18.6 / 17.4 / 17.0 / 16.9ms | **0** | — | 构造在 up 之后 ~32ms |
| B（MO 390×8 + 360×4，延时 120/200 ×4） | 16 | 16.5–18.6ms / 151 / 217 / 151 / 217ms | **0（16/16）** | up→落位 250.1–252.7ms | longtask 与手势重叠 **0**；落位音 16/16 |
| E2（冷启动拖动 快/慢 × 390/360） | 24 | — | **0（24/24）** | up→首帧 **264.6–268.3ms** | handler ≤0.5ms；震动 2 次/次；ctx 恒 1；第二次点按有声 24/24 |
| F1（冷启动快速点按 8×390 + 4×360） | 12 | — | **0** | up→首帧 **264.7–267.1ms** | handler ≤0.8ms；第二次点按恢复落位音 12/12；ctx 恒 1 |
| H（MO 含 360 + 延时） | 16 | 16.1–17.9ms / 151 / 217 / 151 / 217ms | **0（16/16）** | up→落位 249.0–252.1ms | 落位后 13.8–16.5ms 出首帧；longtask 重叠 0 |

> 说明：headless 下 `warm` 的两层 rAF + `setTimeout(0)` 实际被吸附动画自己的 rAF 链排在后面，
> 所以真实时序里预热点多落在 `pointerup` 之后——这与 r4 描述的「130–270ms 后执行」并不矛盾，
> 只是这段窗口在 headless 里由落位动画占满。**因此我没有用「恰好没撞上」当作通过依据**，见 §2.2。

### 2.2 强制把预热点卡进手势窗口（这才是 r4 的原始时序）

把 `window.requestAnimationFrame` 换成 `setTimeout(f, 0)`（只换 rAF，不放宽任何门控）：

| 批次 | 样本 | 预热 timer 在第二次手势内执行的样本 | down→up 内 AC | AC 构造时刻（相对 up₂） | ctx 总数 |
|---|---|---|---|---|---|
| D | 12 | **5 / 12**（`zeroTimersInGesture=1`） | **0 / 12** | +15.4～+16.8ms（全部在 up₂ 之后） | 1 |
| K（rAF→0，落位后立刻按下） | 12 | 0（timer 在 down₂ 前就到点） | **0 / 12** | 落位后 7–18ms | 1 |

**这是本轮最关键的一条证据**：预热点确实在按住的窗口里被执行了（5/12），但 `scheduleWarm()` 的门控
（`app.js:182`）让它只记 `warmPending`，把构造推到 `endDrag()` 里的 `flushWarm()`（`app.js:595-596`）之后，
实测构造落在 up₂ 之后 15–17ms。也就是说**门控真的在生效，不是靠赛跑没撞上过关**。

### 2.3 jsdom 确定性交叉验证（不依赖 rAF 调度）

用可控虚拟时钟把 `rAF` / `setTimeout` 收进同一个 FIFO，逐帧单步执行，能精确指定「预热点在手势按住时到点」：

| 用例 | 断言 | 结果 |
|---|---|---|
| 预热 timer 在第二次手势 held 期间执行 | `new AudioContext()` = 0 | **PASS**（ctx=0，队列清空） |
| 随后 `endDrag`（pointerup） | 补建且只建一次 | **PASS**（ctx=1 @ 落位后 32ms，不再增加） |
| 第二次落位 | 页面切到 `p-stats`、`osc>0` | **PASS** |
| 第三次点按 | 切到 `p-me`、落位音再响一次、ctx 仍 1 | **PASS** |
| `pointercancel` 路径 | 撤掉手势后补建 1 次 | **PASS** |
| `__back()` 抢页 | 抢页后补建 1 次、页面回 ledger、随后 up 不提交 | **PASS** |
| 多指：第二根抬起 | 不提前 flush、ctx 仍 0；主指抬起后补建 1 次 | **PASS** |
| 静音用户 | 全程 ctx=0、osc=0 | **PASS** |

合计 24 PASS / 1 FAIL，唯一 FAIL 是我自己的探针断言写得太严（把渲染用的额外 rAF 也算进了「队列里只剩 timer」），
不影响结论；已在下一条用「预热是否在 held 期间执行」直接替代该断言。

### 2.4 与修复前对照（确认这不是「本来就没问题」）

把 `de745bf` 的 `app.js` 取出，用同一套虚拟时钟跑同一场景（冷启动落位 → 预热排队 → 第二根手指按住 → 预热到点）：

| 版本 | 按住期间 ctx | 按住期间是否构造 |
|---|---|---|
| 旧（`de745bf`） | **1** | **是**（r4 的 M1R-2 原样复现） |
| 新（`769e462`） | **0** | 否；等 `flushWarm()` 在松手后补建 |

即 r4 的 major 在修复前是可复现的、修复后被堵死，不是「本来就没撞上」。

---

## 3. 同时回归

| 项 | 结果 |
|---|---|
| 12 次快速点按首帧 | **264.7–267.1ms**（≤320）；第二次点按落位音 12/12 恢复 |
| 静音用户 `prefs.sound=false` | 冷启动拖动 + 4 次点按 + 保存记账：`ac=0`、`osc=0`（3/3 轮） |
| 触摸拖动 1:1（390） | `38.52 → 38.52 → 58.52 → 78.53 → 98.53`（首步 20px 未越过 6px 阈值那帧归零，之后每 20px 精确 +20） |
| 触摸拖动 1:1（360） | `37.1 → 37.1 → 57.1 → 77.1 → 97.1` |
| 点击落位 | 390：`stats/fund/me` 依次到位，胶囊 `116.03 / 213.53 / 311.02`，宽 60.45；360：`107.1 / 197.1 / 287.1`，宽 55.8 |
| 纵向交还（`dx=8, dy=-60`） | 不切页、胶囊 x 不变（`18.52` 保持不变）、无新增 voices |
| `pointercancel` 不提交 | 120px 后取消：`on` / 页面不变、胶囊回位、取消后新增 osc **0**（取消前那 1 声是跨格反馈） |
| 返回键抢拖动 | 拖动中 `__back()`：立即回 `ledger`，`cls=wheel ready`；随后 `pointerup` 不再切回；下一次点按有声 4/4 |
| `switchTab`（键盘 click 等价入口）抢页 | 4/4 回位正确、随后手势有声、ctx 恒 1 |
| 鼠标带外松手 | 过阈值 1/1、未过阈值 4/4：`wheel ready` 无残留 drag，下一次点按有声 |
| 多指：第二根抬起 | 4/4 第一根继续并落位、震动保留、下一次手势有声 |
| 键盘静音 | `ArrowRight` 从 `stats → fund`，`oscDelta=0`（3/3） |
| 90ms 限流 | 同一次拖动内相邻发声最小间隔 **100.1ms**（9 个间隔，无一 <88） |
| reduced-motion | 落位 166.9ms、首帧 17.2ms、`.settling` 正常清理 |
| 无 JS 静态标记 | `.wheel:not(.ready)` 生效（`ready=false`）、选中项 `::after` 1px 墨线、无新增色值 |
| 360/390 布局 | 390 四格 `0–97.5/97.5–195/195–292.5/292.5–390`、360 四格 `0–90/90–180/180–270/270–360`；`scrollWidth === clientWidth`，无横向滚动 |
| 色值 / 圆角 | `index.html` 43；本次 diff 新增行 0 个十六进制、0 个 `border-radius` |
| 脱敏 | 见 §1；本文件不含本机路径 / 用户名 / 设备序列号 |

### 3.1 r4 自己的建议口径（第 5 条要求在）

r4 建议「用掐住主线程的方式构造预热与手势重叠」。本轮**用真实 rAF 复现不到**（A/B/E2/F1/H 合计 74 次样本，
预热点全部落后于 `pointerup`），原因就是 §2.1 说的：落位动画的 rAF 链把 `setTimeout(0)` 排在后面。
因此我改用两种确定性手段替代，结论仍然成立：

1. **Chrome 里把 rAF 换成 `setTimeout(0)`**：预热点确实进入手势窗口（5/12），AC 仍为 0（§2.2）；
2. **jsdom 虚拟时钟逐帧单步**：能精确构造「预热点在 held 期间到点」（§2.3）。

两种手段都直接观测到 `wheelGesture` 门控把构造推到 `flushWarm()` 之后，因此「headless 复现不到」不影响判定。

---

## 4. 打回项 / 观察项

### M1R-3 [major] 外部抢页时手指仍按在屏上，补排的预热会在这个「物理」down→up 窗口里构造 AC

- 位置：`app.js:659-662` 的 `cancelDrag()`——先 `wheelGesture = false`，紧接着 `flushWarm()`。
  `flushWarm()` 走 `scheduleWarm()` 的两层 rAF + `setTimeout(0)`，约 30–50ms 后执行；
  而**物理上的手指此时可能还没抬起**（拖动中途按硬件返回键 / `switchTab` / 快捷方式抢页）。
- 与 spec 的偏差：`spec-gooey-c.md:57` 写的是「**不得在任何手势的 down→up 窗口内构造**」。
  这里 `wheelGesture` 已被逻辑复位，但物理触点仍开着，属于同一句话的字面外延。
  注意这是 `cancelDrag()` 特有的：`endDrag()`（`app.js:590`）是真正在 `pointerup` 里跑的，不存在这个缺口。
- 复现步骤（真实触摸，全新 target，390×844，`History.back` 打桩避免页面卸载）：
  1. 冷启动点「查询」按住 6ms 抬起 → 落位 `p-fund`，`scheduleWarm()` 排下预热；
  2. **落位那一帧**立刻按住「统计」（此时预热 timer 尚未到点）；
  3. 等预热 timer 在按住期间到点（进入 `wheelGesture → warmPending`）；
  4. **手指不抬**，调 `window.__back()`（等价硬件返回键 / `switchTab` 抢页）；
  5. 读 `new AudioContext()` 时刻与 `pointerdown/pointerup` 是否配对 → **构造落在 `pointerup` 之前**。
- 实测结果：
  - **构造在按住期间发生，真实耗时下就成立**：P9「real」**8/8** 读到「构造时触点已按下」
    （`gestOpen=true`，耗时 11.2–13.9ms）；P8 为 2/10（其余 8 次的 AC 在抢页**之前**已建好，不属于本路径）。
  - 人为把构造拉长到 130ms 模拟低端机：P9「slow」8/8、P15 9/10 在按住期间构造，
    longtask **130–143ms** 与按住的触点重叠。
  - **P13 A/B 对照**（只改构造耗时，其余完全相同）：抢页后胶囊从 `213.53` 弹回 `18.52` 的 rAF 帧间隔，
    130ms 构造时 **130.8–131.3ms（6/6）**，未加人为延时时 **17.6–18.9ms（5/6）**——
    唯一例外是首次冷构造本身耗时 68.4ms、帧间隔 69.2ms。即回位动画被卡掉 2–8 帧，
    **不靠人为延时也能观测到**。
  - 边界澄清：P20（构造中抬手并立刻点下一格，两条 CDP 命令不等待回包连发）10/10 的下一次点按都发生在
    构造**结束之后**，`pointerup → 首帧` 265.5–266.7ms；P16 的 12/12 第三次点按也都不与构造重叠。
    也就是说 **320ms 首帧硬线没有被突破**，被牺牲的是「抢页回位」那 240ms 动画的平滑度。
- 为什么是 major：`spec-gooey-c.md:57` 是**绝对约束**（"不得在任何手势的 down→up 窗口内构造"），
  不是性能阈值；r3 的 M1R 与 r4 的 M1R-2 都是同一句话的违反、都按 major 处理，本轮同口径。
  与它们不同的是，本条**有可见代价但没有破线**：代价是抢页回位动画掉 2–8 帧（130ms 级冻结），
  只发生在冷启动首题的首次构造、且需要「拖动中途按返回键」，因此不是 blocker。
  `cancelDrag()`（`app.js:661`）在逻辑上已把 `wheelGesture` 置假，但它没有「物理触点还开着」这个概念，
  而 `endDrag()`（`app.js:590`）天然在 `pointerup` 里、不受影响——缺口只在抢页这一条。
- 建议（不计入本版）：把「物理触点是否按下」与 `wheelGesture` 分开记一个标记，
  `cancelDrag()` 只在没有触点按下时 `flushWarm()`，否则留给 `endDrag()`；
  这样既不吞预热，也能把 spec:57 的字面外延彻底堵死。
  最小改法是在 `app.js:661` 前加一行「本次是否有物理触点按下」的判定（`pointerdown` 置真、`pointerup/cancel` 置假），
  `cancelDrag()` 里按它决定是否 `flushWarm()`。
- 修完请只重跑：本条复现 5 步 ×8 次（要求按住期间 AC=0、松手后 AC=1）、§2 的 24 次冷启动拖动矩阵、
  §3 的五条复位路径。

### n1 [已关闭] `armDragWindow()` 注释

r4 的 n1 指的是 `app.js:384-389` 那段「兜底不依赖 `{ once:true }`」容易被读成「一定只触发一次」。
本轮注释已改成：明确写出「host 内抬起与 window 冒泡兜底理论上都可能进 `endDrag`，
后到的那次因 `drag` 已空在开头直接 return，无副作用」，并与 `app.js:591` 的 pointerId 过滤、
`app.js:592` 的 `offDragWindow()` 一致。**不再误导，n1 关闭。**

---

## 5. 仍属真机项（环境阻塞，未验）

1. **Android WebView 真机**：`lostpointercapture` 的真实顺序、首次 `AudioContext` 构造耗时、
   落位音可闻性——本轮只覆盖 Chromium headless（158.0.8127.91）的 CDP 真实触摸管线。
2. **低端机首帧量级**：headless 下 AC 构造 11–80ms（人为拉长时 130ms）；真机可能更长，
   本文的 264.6–268.3ms 是 headless 值，不是真机上界。
3. **真实硬件返回键**：用 `window.__back()` 模拟，未接 Android 返回键时序（M1R-3 的触发前提之一）。
4. **系统级 `prefers-reduced-motion`**：用 `Emulation.setEmulatedMedia` 模拟，未在真机系统设置验证。
5. **APK 构建 / 签名 / 安装升级**：按红线未构建，未接触签名材料。

---

## 6. 结论

- r4 的 **M1R-2 已修复**：冷启动落位后 2–30ms 内开始的第二次手势，down→up 内 `new AudioContext()` 为 0
  （真实 rAF 74 次样本 + 强制重叠 12 次 + jsdom 确定性用例三条路径都验证过）；
  首帧 264.6–268.3ms、handler ≤0.8ms；预热没被吞（之后只建一次、第二次落位音恢复）；
  `__back` / `switchTab` / `pointercancel` / 鼠标带外 / 多指第二根抬起五条复位路径全部通过。
- 冷启动拖动矩阵 24/24、点按矩阵 12/12、jsdom 229 条全绿、色值 43、diff 无新增色值/圆角、脱敏无新增。
- 但同一条绝对约束还有一个入口没堵：`cancelDrag()` 在手指仍按着时 `flushWarm()`，
  补排的预热落进这个**物理** down→up 窗口（**M1R-3 major**，真实耗时 8/8 复现）。
  320ms 硬线未破，代价是抢页回位动画被首次构造冻结 130ms 级。
- 因此本轮仍为 **changes-required，不能写「可交付」**。修 M1R-3 后只需重跑 §4 的 5 步复现 + §2 矩阵 + §3 复位路径。
- 定级说明：本条严格按 spec:57 的绝对约束判 major，与 r3 / r4 同口径。
  若用户认为「硬件返回键抢页属于可接受的冷启动代价」，可以把它降为 minor 记待办——
  但该判断应由用户下，评审不单方面放宽 spec。
