# review: tab-wheel · Gooey 经典胶囊 · S3 复审 r4 · 2026-12-04

结论：changes-required

分级计数：**0 blocker / 1 major / 0 minor / 1 nit**。

评审对象：主分支 `<repo>` HEAD `6de28bf`（实现 `089beac`，合并 `6de28bf`）。
依据：`design/tab-wheel/spec-gooey-c.md` §3.1 / §5 / §8、`design/tab-wheel/spec.md` §0 / §3、
`AGENTS.md` §10、`docs/agent/review-checklist.md` A–H。

本轮只读：未改 `app/**`、`design/**` 生产内容、`docs/**`、`AGENTS.md`、`PROJECT.md`；未 commit；
未构建 APK、未接触签名材料。探针只写在仓库外 `%TEMP%`，本文件是唯一新增产物。

---

## 1. 复跑

| 项 | 结果 |
|---|---|
| `node --check app/assets/app.js` | exit 0 |
| jsdom `share / wheel / scrub / smoke`（`NODE_PATH=%TEMP%\lc-jsdom\node_modules`，argv[2]=`<repo>`） | 45 / 113 / 43 / 18，共 **219 条全 PASS** |
| `index.html` 6 位十六进制 | **43**（未变） |
| 本次 diff（`e6dac37..6de28bf`）新增行十六进制 | **0** |
| 本次 diff 新增 `border-radius` | **0**（非零圆角仍只有 `.wheel-blob` 19px 与既有 `.switch` 11px/50%） |
| 版本 / 包名 | `versionCode=40` / `versionName=0.39` / `com.orangefish.lilcount` 未动 |
| 脱敏 §10.6 三条 `git grep` | 前两条只命中 `AGENTS.md` 规则自身示例，第三条无输出 |

工作区另有 `PROJECT.md` 未提交改动（0.39 轨迹与踩坑，实现侧写入，非本轮产物）；本轮未触碰。

---

## 2. r3 唯一 major（M1R）复测：通过

r3 写下的验收条件是：冷启动首手势 = 跨格拖动，全新 target + 真实触摸，快拖/慢拖 × 390/360 合计 ≥24 次；
down→up 内 `new AudioContext()` 为 0、落位首帧 ≤320ms、`pointerup` handler ≤60ms、autoplay 条目 0、
首次跨格震动仍在、context 在落位两层 rAF 之后才建且只建一次。

方法：每个样本 `Target.createTarget` 全新 target，`Emulation.setDeviceMetricsOverride`
（390×844 / 360×800）+ `Emulation.setTouchEmulationEnabled`，`Input.dispatchTouchEvent` 走真实触摸管线；
`Page.addScriptToEvaluateOnNewDocument` 在文档创建前注入 AudioContext / vibrate / 控制台计数；
等 `#tabWheel.ready` 后再等 600ms；快拖 8ms 后一次移 60px、8ms 后抬起，慢拖 60ms/步移 100px、停 100ms 再抬起；
每轮结束后再在同一 target 上做第二次手势验证恢复发声。

结果：**24/24 全部通过**。

| 指标 | 实测 | 门槛 |
|---|---|---|
| down→up 窗口内 `new AudioContext()` | **0 次（24/24）** | 0 |
| `pointerup` → `#p-*` active 后首帧 | **285.0–300.7ms** | ≤320ms |
| `pointerup` handler（冒泡阶段完成时间） | **1.8–17.3ms** | ≤60ms |
| `Log.entryAdded` / `Runtime.consoleAPICalled` autoplay 条目 | **0（24/24）** | 0 |
| 首次跨格 `navigator.vibrate` 调用 | **2 次（24/24）** | >0 |
| context 构造次数 | **1（24/24）**，均在落位首帧之后 | 1 |
| 落位页 | 24/24 落到非账本页并切页 | 正确 |
| 第二次手势 | 24/24 `osc` 增加（每次 2 声） | 恢复 |

代码对应：`app.js:103` 模块级 `wheelGesture`，`app.js:115-124` 未建 context 时手势窗口直接返回，
`app.js:524` 在 `pointerdown` 置真，`app.js:573` / `app.js:638` 在 `endDrag()` / `cancelDrag()` 置假。
这条修复确实堵住了 r3 指出的 `pointermove → feedback() → audio.key() → tone() → ac()` 路径。

---

## 3. 打回项

### M1R-2 [major] 落位后 `warmLater()` 仍可能在紧接的第二次手势窗口内构造 `AudioContext`

- 位置：`app.js:419-427`（`warmLater()` 两层 rAF + `setTimeout(0)` → `audio.warm()`）与
  `app.js:524`（只在新 `pointerdown` 置真）。`warmLater()` 只检查 `audio.ready()` 和 `S.prefs.sound`，
  **不检查 `wheelGesture`**。
- 机制：冷启动第一次点按/拖动落位后，`commit()` 调 `warmLater()` 排一个约 130–270ms 后的预热点。
  如果用户在这段窗口内开始第二次手势（快速连点、连拖），预热点在 `pointerdown` 之后、`pointerup` 之前执行，
  就会在第二次手势的 down→up 窗口里 `new AudioContext()`。`tone()` 的门控只挡“由发声触发”的构造，
  挡不住 `audio.warm()` 这个直接入口；`wheelGesture` 在 `endDrag()` 里已经复位为 false。
- 实测（真实触摸，全新 target，390×844）：
  - 落位帧刚出现就立刻按第二下（第二根手指在 `p-fund.active` 轮询命中后马上 `touchStart`）：
    20/20 的 AC 构造仍落在第二次 `pointerdown → pointerup` 内
    （构造时刻 1060.8–1145.7ms，down2 1043.1–1130.1ms，up2 1082.5–1237.7ms）。
    这段窗口非常窄（约 130–270ms 的 warm 预约期），不是“用户停一会儿再点”。
  - 其中 3 次首帧 **321.9 / 327.3 / 313.9ms**（>320 两次），handler 最大 47.6ms（≤60）；
    1 次 `longtask` 78ms 与第二次手势重叠。
  - 同一窗口的 `Log` / console 自动播放警告本轮为 **0**：因为构造发生在 `pointerup` 之前但 `resume()` 后状态已是
    `running`，且该 target 已有一次 user activation；这不代表满足 §3.1 的“绝不构造”。
  - 用 `MutationObserver` 在落位那一帧精确注入第二次手势（`pointerdown` at 1205.5ms、`pointerup` at 1386.4ms）：
    AC 构造 at **1231.8ms**，位于 down2→up2 内。
- 影响：违反 `spec-gooey-c.md:57` 的绝对约束；低端机上 AC 构造 43–130ms 会压住第二次手势的首帧，
  本轮已在 headless 实测到 >320ms。r3 的 24 次矩阵覆盖不到“落位后立刻再来一次手势”，因此没有暴露。
- 可复现：
  1. 全新 target，390×844，真实触摸，等 `#tabWheel.ready` + 600ms；
  2. 点「查询」按住 8ms 抬起；
  3. 在落位后约 1s 内（或直接用 `MutationObserver` 在 `p-fund.active` 时）按下第二根手指，按住 8–45ms 抬起；
  4. 记录 `new AudioContext()` 时刻与第二次 `pointerdown/pointerup` 的 `performance.now()`：
     构造会落在第二次手势窗口内。
- 建议修法：`warmLater()` 的回调里加 `if (wheelGesture) return;`（或把预约延后到手势结束再建），
  并把“是否已建 context”与“是否需要重试”做成一次性状态，避免在手势里建、又不会漏建。
  修完用“落位后立刻第二次手势”补测：down→up 内 AC 为 0，之后 context 仍只建一次。

### n1 [nit] `winCount` / `removeEventListener` 相关注释与实测口径不一致（历史遗留）

- 位置：`app.js:352-367` 的 `dragWinUp/dragWinCancel`，以及 jsdom `wheel.test.js` 里对 `window` 兵底的计数。
- 现象：本轮在真实触摸里看到 `window` 的 `pointerup` 兜底会与 host 的 `pointerup` 同时触发，
  `endDrag()` 第二次进来时 `drag` 已为 null 直接 return；功能正确，但“兜底不依赖 `{ once:true }`”的注释容易被误读成
  “一定只触发一次”。不影响本轮结论，记录给后续清理。

---

## 4. 复位路径（本轮新增重点）

全部使用“先点一次让 context 建好”的基线，再做打断手势，随后下一次真实手势必须 `osc` 增加。

| 路径 | 结果 | 证据 |
|---|---|---|
| 拖动中 `window.__back()` 抢页 | **通过** | 抢页后 `on=ledger`、`cls=wheel ready`；下一次拖 `osc 1→3` |
| 拖动中 `window.__openLedger()`（`resetView()` → 切页 + 弹层） | **通过** | 抢页后 `on=ledger`；关弹层后下一次拖 `osc 1→3` |
| `pointercancel`（120px 后） | **通过** | 页面/选中项不变、`cls=wheel ready`；下一次拖 `osc 1→3` |
| 鼠标确认拖动后在导航带外松手 | **通过** | 2/2 次 `cls=wheel ready`、落位 `fund`；下一次点「账本」`osc 0→1` |
| 鼠标未过阈值、带外松手 | **通过** | 4/4 `cls=wheel ready`、不切页；下一次点「统计」`osc 0→1`，声音恢复 |
| 多指：第一根在 `ledger` 拖动，第二根按下再抬起，第一根继续 | **通过** | 胶囊最终落 `stats`、`vib` 2 次；下一次拖 `osc 0→2` |
| 冷启动 `pointercancel` 后再手势 | **通过（按“下一次跨格”计）** | 取消后 `ac=0`、`osc=0` 符合“首次切页前不预热”；下一次跨格落位 `ac=1`，再下一次 `osc 0→2`，flag 没卡住 |

关于“多指第二根手指抬起”：CDP 的 `Input.dispatchTouchEvent` 对部分抬起有协议限制
（`touchEnd` 只能把所有点一起结束，`touchCancel` 不能带点），所以本轮用两种方式覆盖：
①真实 `touchStart` 两点 → `touchEnd` 只带第二点（Chrome 把它解释为“第二根抬起、第一根保留”）；
②在 host 上合成 `pointerup`（`pointerId=3, isPrimary=false`）模拟非主指针抬起。
两种都验证了 `endDrag()` 按 pointerId 过滤、第一根手指继续、下一次手势正常发声。

---

## 5. 非手势 / 点按 / 静音

| 项 | 结果 |
|---|---|
| 记账保存音（`#addBtn` → 填 12.5 → `#saveBtn`，冷启动） | **通过**：`ac 0→1`，`osc 2`，sheet 关闭，记录写入；click 之后仍能隐式建 context |
| 冷启动快速点按（全新 target，12 次：8×390 + 4×360） | **通过**：首帧 **285.0–300.6ms**、handler **1.8–17.3ms**、down→up 内 AC **0**、autoplay **0** |
| 第二次点按恢复落位音 | **通过**：12/12 `osc 0→1`，`ac` 保持 1 |
| 静音用户 `prefs.sound=false` | **通过**：冷启动拖动 + 4 次点按 + 保存记账，`ac=0`、`osc=0` 全程成立 |

---

## 6. 同时回归

| 项 | 结果 |
|---|---|
| 触摸拖动 1:1（390） | `38.02 → 57.52 → 77.03 → 96.53 → 116.03`（r3 同值，误差 ≤0.01px） |
| 触摸拖动 1:1（360） | `35.1 → 53.1 → 71.1 → 89.1 → 107.1`（与 `spec-gooey-c` 一致） |
| 落位 | 390/360 左拖均落到 `stats` / `p-stats`；右拖（`stats→ledger`）落到 `ledger` |
| 点击落位 | 390/360 均 ≤320ms（本轮点按矩阵 285–301ms，reduced-motion 190–211ms） |
| `pointerdown` 不捕获 | jsdom 断言通过；真实触摸在确认拖动后才出现 `gotpointercapture target=tabWheel` |
| 纵向交还 | `dx=8, dy=-60`：不切页、胶囊 x 不变、`cls=wheel ready` |
| `pointercancel` 不提交 | 120px 后取消：`on` / 页面不变，胶囊回位，不新增 voices |
| 返回键抢拖动 | `stats` 拖向 `ledger` 途中 `__back()`：立即回 `ledger`；随后 `pointerup` 不再切回 |
| 键盘静音 | jsdom 113 条通过（`ArrowRight` / Enter 均 `tones===0`，`silent` 不泄漏） |
| 90ms 限流 | 实测相邻发声间隔 ≥90ms（jsdom 断言 `gaps ≥88` 通过；真实拖动 `osc` 间距同量级） |
| `prefers-reduced-motion` | 390：active 194.7ms / 首帧 211.2ms；360：190.1ms / 206.3ms；无拉长、`.settling` 清理正常 |
| 无 JS 静态标记 | jsdom 断言通过：`.wheel:not(.ready) .tab.on::after` 1px 墨线，无新增色值 |
| 360/390 布局 | 390 四格 `0–97.5/97.5–195/195–292.5/292.5–390`，`scrollWidth=clientWidth=390`；360 `0–90/90–180/180–270/270–360`，`scrollWidth=clientWidth=360`；无横向滚动 |
| 胶囊停靠位 | 390 `18.52/116.03/213.53/311.02`；360 `17.1/107.1/197.1/287.1`；均在带内 |
| 胶囊宽度 | 390 `60.45`、360 `55.8`，与 `0.62×cell` 误差 <0.01px |
| 色值 | `index.html` **43** 个 6 位十六进制；本次 diff 新增行 **0** 个 |
| 圆角 | 本次 diff 新增 `border-radius` **0**；非零仍只有 `.wheel-blob` 与既有 `.switch`（r2 m4 例外） |
| 脱敏 | §10.6 三条 grep 只命中 `AGENTS.md` 规则示例；本文件不含本机路径 / 用户名 / 设备序列号 |
| 版本 / 构建 | 未构建 APK；`versionCode=40` / `versionName=0.39` / 包名未动 |

---

## 7. 已知例外（不计入本轮）

| 项 | 说明 |
|---|---|
| `.switch` 11px / 50% 圆角（r2 m4） | `index.html:276` / `:279` 既有，`spec-gooey-c.md` §9 已列为本轮不改 |
| 首次切页无落位音 | 按 §3.1 的设计代价，仍成立；冷启动取消未切页时也不预热，属于同一设计边界，不计 bug |
| CDP 部分抬指 | `touchEnd` 无法只抬指定点，已用“只带第二点”的协议行为和合成 `pointerup` 双路径覆盖 |

---

## 8. 环境阻塞（未验项）

1. **Android WebView 真机**：真实触摸的 `lostpointercapture` 顺序、首次 `AudioContext` 构造耗时、
   落位音可闻性仍需真机复验；本轮只覆盖 Chromium headless 的 CDP 真实触摸管线。
2. **低端机首帧量级**：headless 下 AC 构造 40–80ms，低端机可能更长；M1R-2 的 327.3ms 是单次实测，不是上界。
3. **真实硬件返回键**：用 `window.__back()` 模拟，未接 Android 返回键时序。
4. **系统级 `prefers-reduced-motion`**：用 `Emulation.setEmulatedMedia` 模拟，未在真机系统设置验证。
5. **APK 构建 / 签名 / 安装**：按红线未构建，未接触签名材料。

---

## 9. 结论

- r3 的 **M1R 已修复**：24/24 冷启动跨格拖动满足“down→up 内 0 次 AC、首帧 ≤320ms、handler ≤60ms、
  autoplay 0、震动保留、落位后只建一次、第二次手势恢复声音”。
- 但同一条绝对约束仍有一个相邻入口未堵死：`warmLater()` 不检查 `wheelGesture`，
  落位后立刻第二次手势会在该手势窗口内构造 AC（**M1R-2 major**）。
- 因此本轮结论仍为 **changes-required**，不能写“可交付”。
- 修复顺序：先给 `warmLater()` 的手势窗口加门控并补测“落位后立刻第二次手势”；
  n1 可记入待办。修完只需重跑本轮 24 次矩阵 + 12 次点按 + 复位路径。
