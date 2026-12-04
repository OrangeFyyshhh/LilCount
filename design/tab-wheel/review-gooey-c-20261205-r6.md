# review: tab-wheel · Gooey 经典胶囊 · S3 复审 r6 · 2026-12-05

结论：changes-required

分级计数：**0 blocker / 2 major / 1 minor / 0 nit**

评审对象：主分支 `<repo>` HEAD `fc61ea5`（含收敛提交 `6265404`；评审时 `main` 已前进到仅改
`PROJECT.md` 的 `6489669`，`app/**` 与 `fc61ea5` 相同）。
依据：`design/tab-wheel/spec-gooey-c.md` §3.1 / §5 / §8、`design/tab-wheel/spec.md` §0，
`docs/agent/coding-standard.md` 第 3–5 条，`AGENTS.md` §10，`docs/agent/review-checklist.md` A–I。

本轮只读：未改 `app/**`、`design/**` 生产内容、`docs/**`、`AGENTS.md`、`PROJECT.md`；未 commit；
未构建 APK、未接触签名材料。探针只写在仓库外 `%TEMP%/lc-r6/`，本文件是唯一新增产物。

---

## 1. 复跑基线

| 项 | 结果 |
|---|---|
| `node --check app/assets/app.js` | **exit 0** |
| jsdom `share / wheel / scrub / smoke` | **45 / 162 / 43 / 18，共 268 条全 PASS**，四个进程 exit 0 |
| 新增行硬指标 `git diff --numstat 0ed6323 HEAD -- app/assets/app.js` | **39 增 / 46 删**（≤45，合格） |
| `index.html` 6 位十六进制 | **43**（未变） |
| 本次 diff（`0ed6323..HEAD`）新增行十六进制 | **0** |
| 本次 diff 新增 `border-radius` | **0** |
| `git diff --check` | 无输出 |
| 版本 / 包名 | `versionCode=40` / `versionName=0.39` / `com.orangefish.lilcount` 未动 |

### 1.1 旧机制逐一 grep（全部 0）

```
PTR_STALE_MS=0   ptrHeld=0   ptrHeldAt=0   ptrActiveAt=0   ptrWatch=0
warmPending=0    scheduleWarm=0   flushWarm=0   wheelGesture=0   requestIdleCallback=0
```

（`rg -F <symbol> app`，逐项计数；`PTR_STALE_MS` 与 `ptrHeldAt` / `ptrActiveAt` 在 `app/**` 内均为 0，
不只是 `app.js`。）

---

## 2. A. M1R-3 本体：已修复

### 2.1 方法

每个样本 `Target.createTarget` 全新 target，390×844；`Emulation.setDeviceMetricsOverride` +
`Emulation.setTouchEmulationEnabled`；`Input.dispatchTouchEvent` 走真实触摸管线；
`Page.addScriptToEvaluateOnNewDocument` 在文档创建前注入 `AudioContext` 包装（记录构造起止与耗时）、
vibrate、pointer 事件时间线。

逐条执行派单要求：

1. 冷启动点「查询」按住 6ms 抬起 → 落位 `p-fund`，`land()` 排下预热；
2. 落位那一帧按住「统计」，横向移 45px 确认成拖动（`.dragging`）；
3. 拖动态下等 200ms，让预热 tick 到点；
4. **手指不抬**，调 `window.__back()`（`switchTab("ledger") → cancelDrag()`）；
5. 继续按住 250ms，读 `AudioContext`；再抬手。

| 样本 | 落位→按下 | 按下→抢页 | 抢页前 `ac` | 按住期间构造 | 抬手后 `ac` |
|---|---|---|---|---|---|
| 1 | 13.9ms | 472.7ms | 1（早于本次 down） | **0** | 1 |
| 2 | 5.1ms | 267.5ms | 1（早于本次 down） | **0** | 1 |
| 3 | 30.7ms | 280.7ms | 1（早于本次 down） | **0** | 1 |
| 4 | 27.0ms | 256.6ms | 1（早于本次 down） | **0** | 1 |
| 5 | 15.0ms | 292.4ms | 1（早于本次 down） | **0** | 1 |
| 6 | 26.7ms | 255.7ms | 1（早于本次 down） | **0** | 1 |
| 7 | 29.0ms | 277.4ms | 1（早于本次 down） | **0** | 1 |
| 8 | 26.5ms | 251.9ms | 1（早于本次 down） | **0** | 1 |

**8/8 按住期间新增构造为 0**；每次抬手后 `ac === 1` 且不复建；8/8 无 autoplay 警告；8/8 抢页后回
`ledger`。表中「抢页前 `ac=1`」是 headless 下预热 rAF 早于 down 派发，构造时刻早于本次
`pointerdown`（`acAt < g.d`），不属于手势窗口；这是 r5 §2.1 已记录的调度现象，不是修复回退。

对照 r5 的失败形态：r5 时 `cancelDrag()` 先 `flushWarm()`，补排的 tick 落在按住窗口里，8/8 可构造。
现在 `cancelDrag()` 只调 `warmNext()`（`app.js:656`），`warmAudio()` 见 `heldPtr !== null` 早退
（`app.js:109`），随后 `pointerup` 清 `heldPtr` 并补排（`app.js:603-607`）。冷却器与补建都成立。

### 2.2 五条复位路径（真实触摸）

| 路径 | 按住期间 `ac` | 物理结束后 `ac` | 下一次手势有声 |
|---|---|---|---|
| `__back()` 抢页（switchTab → cancelDrag） | **0** | 1 | 是（`osc 0→1`） |
| `pointercancel` | **0** | 1 | 是（`osc 0→1`） |
| 鼠标带外松手 | **0** | 1 | 是（`osc 0→1`） |
| 多指：第二根先抬、主指后抬 | **0** | 1 | 是（`osc 1→2`） |
| `resetView`（`__openLedger()`） | **0** | 1 | 是（`osc 0→1`） |

方法：每条路径都先冷启动点一次再按住（抢在预热 tick 之前），等 250ms，读按住期间 `ac`；
随后完成物理抬手/取消，等 500ms 读总数；再点一次验证 `osc` 增加。原始输出为
`ALL r5 CHECKS PASSED (69 checks)`，其中含 A 的 8 次 × 6 断言 + 一条汇总 + B 的五条 × 4 断言。

`switchTab()` 与 `__back()` 在这个版本里是同一条路径（`__back` 在非账本页直接调 `switchTab`，
`switchTab` 调 `wheelCancelDrag`）；`resetView` 是同一 `cancelDrag` 的另一个入口，故 5 条覆盖了
派单列出的 5 个入口，没有重复计数。

### 2.3 判定

**M1R-3 关闭。** 构造不再落在「外部抢页、手指仍按住」这个物理 `down→up` 窗口里；320ms 硬线未受影响。

---

## 3. B. 删掉看门狗后的「吞 up」边界：不成立

派单要求：

> 只派 `pointerdown`、不派 `pointerup`（模拟系统吞事件），然后：下一次 `pointerdown` 之后抬手，
> `heldPtr` 必须被清掉、能正常发声（覆盖写自愈）；并写出「吞掉一次 up」的代价边界。

### 3.1 实测：`heldPtr` 会被清，但 `drag` 永久残留

代码事实（`app.js:525-529`）：

```js
host.addEventListener("pointerdown", function (e) {
  if (drag) return;                     /* 残留 drag 时，下一次 down 直接返回 */
  ...
  if (heldPtr === null) heldPtr = e.pointerId;
```

`heldPtr` 只在下一次 `pointerup`/`pointercancel` 里清（`app.js:603-613`），但下一次 `pointerup`
之前要先有 `pointerdown`；而有残留 `drag` 时 `pointerdown` 在 `app.js:526` 就 `return` 了，
**新 pointerId 根本不会写入 `heldPtr`，`drag` 也不会被覆盖**。之后的 `pointerup` 虽会清 `heldPtr`
（listener 在 `drag` 非空时 `orphaned=false`，仍执行 `heldPtr=null`），但 `endDrag()` 因
`drag.id` 与新 `pointerId` 不匹配（`app.js:574`）直接返回，旧 `drag` 仍在。

jsdom 确定性复现（`<repo>` HEAD，真实 `pointerdown`/`pointerup` 事件）：

```
base        on=stats page=p-stats ctx=1 tones=0
吞一次 up    on=stats page=p-stats ctx=1 tones=0   (只 down id=22，不 up)
下一次点按   on=stats page=p-stats ctx=1 tones=0   (down+up id=23，被 if(drag)return 吞)
下一次拖动   cls=wheel ready  blob 不变             (id=24，完全不动)
__openLedger() 后 cls=wheel ready                 (外部入口能解除)
```

即：**不会「永久静音」（`heldPtr` 确实会被下一次 up 清掉），但会永久卡住导航（`drag` 残留），
直到用户触发 `resetView` / 重新进入 App。** 这与派单写的「代价只是那一次手势可能没预热，
不会永久静音」不符：吞一次 up 的代价是**整条导航手势失效**，不是一次预热。

真实触摸管线同样复现：只 `touchStart` 不 `touchEnd`，再点一次 / 再拖一次，页面停在
`p-stats`、`cls=wheel ready`、`osc` 不增；随后 `__openLedger()` 才能恢复。

### 3.2 定级

**[major] M1R-4（`app.js:526`）**：`pointerdown` 的 `if (drag) return` 让「系统吞 up」无法靠
覆盖写自愈。

- 与 r5 的 M1R-3 同属「手势状态残留」，但触发前提不同（M1R-3 是抢页，本条是系统吞事件）。
- 用户可在一次异常后彻底无法使用底部导航（拖动、点击都不响应），只能靠返回/重开恢复，
  属于用户可感知的功能失效；按 `docs/agent/review-checklist.md` 的「major = 本版必须修」处理。
- 是否接受「吞一次 up 就整条导航失效」需要用户拍板；评审不单方面放宽。

### 3.3 最小修法方向（不计入本版）

覆盖写要真的覆盖：把 `if (drag) return` 改成**同 pointerId 才 return**（例如
`if (drag && drag.id === e.pointerId) return`），或在新 `pointerdown` 时无条件用新 id 重建
`drag`/`heldPtr`。前者更符合「旧序列已被系统吞掉，新 down 是全新序列」的语义，且不增加状态变量。

---

## 4. C. 多指：`heldPtr` 被第二根手指的抬清算掉

### 4.1 代码事实

`pointerup` / `pointercancel` 的 listener（`app.js:603-613`）不校验 `pointerId`：

```js
host.addEventListener("pointerup", function (e) {
  var orphaned = !drag && heldPtr !== null;
  heldPtr = null;                 /* 第二根手指抬起也执行 */
  if (orphaned) warmNext();
  endDrag(e, false);
});
```

`endDrag()` 有 `drag.id !== e.pointerId` 的保护（`app.js:573-574`），但 `heldPtr = null` 在它之前，
所以「第二根手指抬起、主指仍按住」会提前清掉 `heldPtr`。此时主指仍在屏上，但 `warmAudio()` 与
`tone()` 都已看不到「按住」。

### 4.2 实测（jsdom 确定性，真实事件序列）

```
冷启动落位后：
  主指 down(id=1) → 第二指 down(id=2, isPrimary=false) → 第二指 up(id=2)
  按住期间 ctx=1，tones=1
```

对照：不抬第二指，同样等 120ms，`ctx=0`。即 **`heldPtr` 被第二指抬清，预热在主指窗口内构造**。

更直接的一条：冷启动拖动中，主指已跨一格（`ctx=0`），第二指 down+up，等过 90ms 限流门，
主指再跨一格：

```
after primary move 60px:  ctx=0 tones=0 cls=wheel ready dragging
after second-finger up:   ctx=0 tones=0 cls=wheel ready dragging
after primary move -130:  ctx=1 tones=1 cls=wheel ready dragging   ← 主指窗口内构造
after primary up:         ctx=1 tones=2
```

这次构造来自 `pointermove → feedback() → audio.key() → tone()`；`tone()` 的 `heldPtr` 门控已被第二指
抬清，于是直接 `ac()`。它不是「预热 timer 到点」，而是用户下一次跨格音自己建 context。

真实触摸管线里同一路径也复现过（`cdp-mt.js` 记录 `acAt` 落在主指 down 与 up 之间）；
但 CDP 的部分抬指偶尔会取消整段 touch 序列，所以以 jsdom 的确定性序列为准，CDP 仅作交叉。

### 4.3 定级

**[major] M1R-5（`app.js:603-613`）**：多指时第二根手指的 `pointerup` / `pointercancel` 必须只清
自己对应的 `heldPtr`，不能无条件清。

依据：`spec-gooey-c.md:57` 是「**任何手势**的 down→up 窗口」的绝对约束；多指同样是手势窗口，
且这不是「检测 + 修复」问题，而是主指还在屏上却被另一根手指改写状态。

最小修法：两个 listener 加 `if (e.pointerId !== heldPtr) { endDrag(e, false); return; }`（或等价地只在
`heldPtr === e.pointerId` 时清 `heldPtr`），仍不增加状态变量。第二根手指的 `up` 仍会进 `endDrag`，
但 `drag.id` 不匹配会自然返回，语义不变。

### 4.4 与派单「多指第二根手指抬起」的关系

派单 A.3 要求「同口径跑多指第二根手指抬起」，但 A.3 的口径是「抢页后主指仍按住 + 第二指抬起」。
本轮该口径下 `heldPtr` 是主指 id，第二指 `pointerup` 同样会把它清掉，因此这条也属于
本 major 的覆盖范围；r5 的 69 条之所以全部 PASS，是因为其 `held.n` 判定把「已经早于本次 down
构造」视为允许，且没有检查第二指抬起后 `heldPtr` 的值。

---

## 5. D. 性能与行数

### 5.1 24 次冷启动拖动矩阵：通过

`cdp-metrics.js` 的 24 次矩阵（快拖/慢拖 × 390/360，每次全新 target，全在同一 Chrome 进程内；
`upToActive` 与 `firstFrame` 分开记录）：

| 指标 | 实测 | 门槛 |
|---|---|---|
| 手势窗口内构造 | **0（24/24）** | 0 |
| `pointerup.timeStamp` → `#p-fund.active`（`upToActive`） | **267.4–283.1ms** | ≤320ms |
| 落位后第一帧绘制（`firstFrame`） | **283.1–487.6ms** | 无 spec 门 |
| handler 延迟 | **1.3–16.8ms** | ≤60ms |
| context 构造 | **1（24/24）**，均在 up 之后 264.2–266.9ms | 1 |
| 震动 | 快拖 2 次 / 慢拖 3 次，24/24 | >0 |
| autoplay 警告 | **0（24/24）** | 0 |

`firstFrame` 的 487.6ms 只出现在同进程**第一个 target**（该 target 的 AC 冷构造 227.5ms；
其余 target 的 AC 10.8–15.3ms、`firstFrame` 283.1–298.1ms）。这再次说明 430–480ms 是
「新进程首 target + 冷构造」的量级，不是常规路径。

### 5.2 12 次快速点按 + 冷构造口径

`cdp-metrics.js` 的 12 次（按住 8ms 命令间隔，全新 target）：

| 指标 | 实测 |
|---|---|
| `pointerup` → `#p-fund.active`（`upToActive`） | **262.7–292.7ms**（≤320） |
| 落位后第一帧绘制（`firstFrame`） | **267.0–305.1ms** |
| handler 延迟 | **1.3–16.8ms** |
| 首击窗口内构造 | **0（12/12）** |
| `ac` | 1（12/12） |
| 第二次点按恢复落位音 | 12/12（`osc 0→1`） |

这一批 12 次都没有出现 430–480ms 的 `firstFrame`，因为所有 target 都在同一 Chrome 进程里，
AC 构造已变成 9.4–15.9ms。派单提到的 430–480ms 属于「新进程第一个 target」的口径（见下节）。

### 5.3 静音用户（真实触摸）

预置 `prefs.sound=false`、`prefs.haptic=false`，真实触摸点「查询」→ 再拖动「统计」：

```
MUTE: 点按切页但 ac/osc 为 0   [{"ac":0,"osc":0,"vib":0,"on":"fund","page":"p-fund"}]
MUTE: 拖动也不建 context、不发声，且仍能切页   [{"ac":0,"osc":0,"vib":0,"on":"me","page":"p-me"}]
ALL MUTE CHECKS PASSED (4 checks)
```

`ac === 0` 成立；用户静音时既不为 context 付构造成本，也不发声。

### 5.4 新进程第一个 target 的冷构造口径

另开新进程逐次跑（`cdp-fresh.js`，每次全新 Chrome 进程 +
全新 target，390×844，点「查询」按住 8ms）：

| 进程 | `upToActive` | 落位后第一个 rAF | 落位后第二个 rAF | AC 构造起→止 | AC 耗时 | longtask |
|---|---|---|---|---|---|---|
| 1 | **255.8ms** | 270.9ms | 454.2ms | 272.9→454.4ms | 181.5ms | 1151.8ms/181ms |
| 2 | **264.9ms** | 280.7ms | 330.7ms | 282.8→343.1ms | 60.3ms | 1059ms/60ms |
| 3 | **251.7ms** | 266.4ms | 316.4ms | 267.7→328.4ms | 60.7ms | 1048.9ms/61ms |
| 4 | **267.3ms** | 281.6ms | 331.7ms | 282.5ms→347.5ms | 65.0ms | 1064.2ms/65ms |

结论：

- **`upToActive` 251.7–267.3ms，全部 ≤320ms。** 这是 spec-gooey-c §8.8 的字面判据
  （「点击到 `p-*` 变 active 的实测值 ≤320ms」）。
- 落位后**第二个** rAF 在进程 1 达 454.2ms、其余 316.4–331.7ms；它对应「落位后第一帧绘制」。
  进程 1 超 320ms 的唯一原因是 181.5ms 的首次 `AudioContext` 冷构造，且该构造**发生在 active 之后**
  （落位后 17ms 才开始），不在 `pointerup → active` 窗口里。
- 因此**不违反** `spec-gooey-c` 的 320ms：spec §8.8 的判据是 `upToActive`，§3.1 的约束是
  「不得在任何手势 down→up 窗口内构造」；两者都满足。`firstFrame` 430–480ms 是「落位后的绘制」，
  不属于切页延迟，也不属于手势窗口。
- 需要说明的代价：冷启动第一次切页后，第一帧绘制会被 60–180ms 的 AC 构造推迟；这是 spec
  §3.1 已接受的设计（首次切页静音，换取 `upToActive` 稳定 ≤320ms），本轮未改变。

### 5.5 5 秒长拖动：通过（且不再误杀）

`cdp-watchdog.js` 的真实 5 秒拖动（390×844，每 100ms 一步，50 步）：

```
B 5s: 真实按住时长 5465.9ms
B 5s: 全程 .dragging（firstDrag=1, lost=0/49）
B 5s: 胶囊 x 18.52 → 224.52，最大单步回退 0.00px
B 5s: 松手后落位切页 fund
```

停住 2.6s 不再触发看门狗（`cls` 保持 `wheel ready dragging`、胶囊停在 78.52），这正是收敛后的预期：
没有时间启发式，就不会在正常长拖动/停住时误杀。

### 5.6 行数 / 符号

| 项 | 结果 |
|---|---|
| 新增行 `git diff --numstat 0ed6323 HEAD -- app/assets/app.js` | **39**（≤45） |
| 删除行 | 46 |
| 旧符号（10 个） | **全部 0**（见 §1.1） |
| 新增状态变量 | 1 个（`heldPtr`）——能回答「不加它会怎样」：手势窗口内会构造 AC |
| `warmNext` 调用点 | 4 处：`land()`（464）、两个 `orphaned` 分支（606/612）、`cancelDrag()`（656）；注释「只有 land() 调它」与代码不符 |

最后一行不是行数问题，是注释与事实不一致，列为 **[minor] m1**（见 §7）。

---

## 6. D. 回归

| 项 | 结果 |
|---|---|
| `node --check` | exit 0 |
| jsdom 4 套 | **268 / 268 PASS**（45 / 162 / 43 / 18） |
| 触摸拖动 1:1 | 390：`38.52 → 58.52 → 78.52 → 98.53`（每步 +20）；360：`37.1 → 57.1 → 77.1 → 97.1` |
| 点击落位 | `stats/fund/me` 正常；fund 胶囊 `213.53`，宽 60.45，误差 ≤1px |
| 纵向交还（dx=8, dy=-60） | 不切页（`ledger → ledger`）、无 `dragging`/`settling` 残留 |
| `pointercancel` | 60px 后取消：`fund` 不变、`osc` 不增、胶囊回位 `213.53` |
| 键盘静音 | `ArrowRight`：`stats → fund`，`osc` 0→0 |
| 90ms 限流 | 同一次拖动跨格的最小间隔 **184.5ms**（≥90） |
| reduced-motion | 落位 196–200ms（≤320），`.settling`/`.dragging` 已清 |
| 360/390 布局 | jsdom 断言 `scrollWidth === clientWidth`；胶囊宽 55.8/60.45，均在带内 |
| 色值 / 圆角 / diff 空白 | 43 / 0 / `git diff --check` 无输出 |

脱敏 §10.6：

- 第 1 条（本机绝对路径 / 用户名）：只命中 `AGENTS.md` 规则自身示例（2 行）；
- 第 2 条（密钥前缀）：只命中 `AGENTS.md` 规则自身示例（2 行）；
- 第 3 条（凭据字段真值）：**无输出**。

本文件不含本机路径、用户名、设备序列号、keystore 或口令。

---

## 7. 打回 / 观察项

### M1R-4 [major] 系统吞掉一次 `pointerup` 后，`drag` 永久残留，底部导航整条失效

- 位置：`app/assets/app.js:525-529`（`if (drag) return;`）。
- 复现（jsdom 确定性；真实触摸同构）：
  1. 正常冷启动点一次到 `stats`；
  2. 在「我的」上派 `pointerdown`（id=22），**不派 `pointerup`**（模拟系统吞事件）；
  3. 在「查询」上派完整的 `pointerdown` + `pointerup`（id=23）；
  4. 读状态：`on`/`page` 仍为 `stats`/`p-stats`，`cls=wheel ready`，胶囊不动；
  5. 再拖一次（id=24，4 步 × 40px）：`blob` 不动、页面不切；
  6. 只有 `__openLedger()` / `resetView()` 后下一次手势才恢复。
- 实测：`heldPtr` 会被下一次 `pointerup` 清掉，所以**不会永久静音**；但 `drag` 残留使
  `pointerdown` 永远在 `app.js:526` 返回，点击/拖动全部失效。
- 与派单口径的偏差：派单接受「那一次手势可能没预热」，不接受「之后整条导航失效」。
- 最小修法：`if (drag && drag.id === e.pointerId) return;`（或新 down 无条件重建 `drag`/`heldPtr`），
  不增加状态变量；修完用本节的 6 步 + 真实触摸复测「吞一次 up → 下一次点击/拖动恢复正常」。

### M1R-5 [major] 第二根手指的 `pointerup`/`pointercancel` 无条件清 `heldPtr`，主指仍按住时手势窗口内会构造 AC

- 位置：`app/assets/app.js:603-613`（两个 listener 都 `heldPtr = null`，未校验 `pointerId`）。
- 复现 A（预热）：冷启动点「查询」落位 → 按住「统计」（id=1）→ 第二指按下（id=2,
  `isPrimary=false`）并抬起 → 等 120ms → 主指仍按住时 `ac === 1`。不抬第二指的对照是 0。
- 复现 B（跨格音）：冷启动冷拖（id=1）跨一格（`ctx=0`）→ 第二指 down+up → 等 120ms 过 90ms 门
  → 主指再跨一格 → `ctx=1`、`tones=1`，且 `cls` 仍为 `wheel ready dragging`。
- 与 spec 的偏差：`spec-gooey-c.md:57` 要求「**任何手势**的 down→up 窗口内不得构造」；多指下主指
  的窗口仍在，构造却发生。
- 最小修法：listener 里只清自己的 id，例如
  `if (e.pointerId === heldPtr) { heldPtr = null; }`；`orphaned` 判定同步改为
  `!drag && heldPtr !== null && e.pointerId === heldPtr`（或先判 id 再清）。
  第二指的 up 仍进 `endDrag`，由 `drag.id` 不匹配自然返回，语义不变。
- 复测：上面的 A/B 两条 + 派单 A.3 的「多指第二根抬起」+ 24 次矩阵 + 5 秒长拖动。

### m1 [minor] `warmNext()` 注释与调用点不一致

- 位置：`app/assets/app.js:113-114`。
- 注释写「只有落位函数 `land()` 调它」，实际调用点有 4 处：`land()`（464）、两个 `orphaned`
  分支（606/612）、`cancelDrag()`（656）。
- 这是 `9b5b9a5` 的注释修正，但只改了一半：原文「只有静默落位后的 land() 调它」也是错的，
  修正后仍只覆盖 1/4 个调用点。注释不影响行为，但会误导下一位维护者，按 minor 记。
- 建议：改成「落位 / 抢页 / 吞 up 补排都调它；函数内部按 `heldPtr` 决定是否真构造」。

### n1 [已关闭] `armDragWindow()` 注释

r5 的 n1 已修（`app.js:369-372`），本轮未发现新问题。

---

## 8. 仍属真机项（环境阻塞，未验）

1. **Android WebView 真机**：`lostpointercapture` 的真实顺序、首次 `AudioContext` 构造耗时、
   落位音可闻性；本轮只覆盖 Chromium headless 158.0.8127.91 的 CDP 真实触摸管线。
2. **低端机首帧量级**：headless 下 AC 构造 11–229ms（新进程首 target 60–181ms）；
   真机可能更长。本文的 `upToActive` 251.7–299.7ms 是 headless 值，不是真机上界。
3. **真实硬件返回键**：用 `window.__back()` 模拟，未接 Android 返回键时序。
4. **系统级「多指 + 返回键」组合**：本轮多指只在 jsdom + CDP 部分抬指下验证；真机 WebView 的
   多指指针序列需复验。
5. **系统级 `prefers-reduced-motion`**：用 `Emulation.setEmulatedMedia` 模拟，未在真机系统设置验证。
6. **APK 构建 / 签名 / 安装升级**：按红线未构建，未接触签名材料。

---

## 9. 结论

- **r5 的 M1R-3 已修复**：8/8 真实触摸「拖动 → 抢页时手指仍按住」在按住期间 0 构造；
  抬手后 1 次且不复建；五条复位路径全部通过；24 次拖动矩阵 24/24、12 次点按 12/12、
  268 条 jsdom 全绿、39 增行、旧符号 0、5 秒长拖动正常。
- **但本轮仍不能写「可交付」**：有 **2 个 major**——`M1R-4`（吞一次 up 后 `drag` 永久残留，
  整条底部导航失效）与 `M1R-5`（第二根手指抬清 `heldPtr`，主指窗口内构造 AC）。两者都是
  `heldPtr` / `drag` 的「谁清、什么时候清」边界，均可用同一类 pointerId 判定修掉，不需要增加状态变量。
- **`upToActive` 251.7–267.3ms 不违反 320ms**（spec §8.8 判据是 `upToActive`）；
  `firstFrame` 430–480ms 是冷构造落在落位后的绘制里，按 spec §3.1 已接受的代价处理，
  不作为 blocker/major，但建议记入 `PROJECT.md §10`（已有记录）。
- 修 M1R-4 / M1R-5 后重跑：M1R-4 的 6 步、M1R-5 的 A/B 两条、派单 A.1 的 8×、
  24 次矩阵、五条复位路径、5 秒长拖动、268 条 jsdom。
- 结论：**changes-required**。
