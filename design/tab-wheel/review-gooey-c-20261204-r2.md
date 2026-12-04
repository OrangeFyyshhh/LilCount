# review: tab-wheel · Gooey 经典胶囊 · S3 复审 r2 · 2026-12-04

结论：changes-required

分级计数：**1 blocker / 1 major / 2 minor / 2 nit**。

评审对象：主分支 `<repo>` HEAD `e6dac37`（实现 `21fdd3b`，合并 `8fad738`）。
依据：`design/tab-wheel/spec-gooey-c.md`、`design/tab-wheel/spec.md` §0 / §3、
`AGENTS.md` §5 / §10、`docs/agent/review-checklist.md` A–H。

本轮只读：未改 `app/**`、`design/**` 生产内容、`docs/**`、`AGENTS.md`、`PROJECT.md`；未 commit；
未构建 APK、未接触签名材料。探针只写在仓库外 `%TEMP%\lc-test`，本文件是唯一新增产物。

---

## 1. 复跑

| 项 | 结果 |
|---|---|
| `node --check app/assets/app.js` | exit 0 |
| jsdom `wheel / smoke / scrub / share`（`NODE_PATH=%TEMP%\lc-jsdom\node_modules`，argv[2]=`<repo>`） | 82 / 18 / 43 / 45，共 **188 条全 PASS** |
| `index.html` 6 位十六进制 | **43**（未变） |
| `app.js` 本轮新增行十六进制 | **0**（`git diff a6dcd6e e6dac37 -- app/assets/app.js` 的 `+` 行无 `#RRGGBB`） |
| `data-far` / `.tab-mark` / `--mk` / `filter:blur` | `index.html` 0；`app.js` 仅有 `:2278` 分享卡 canvas 的 `g.filter="blur(7px)"`（旧功能，与本轮无关） |
| 版本 / 包名 | `versionCode=40` / `versionName=0.39` / `com.orangefish.lilcount` 未动 |
| 脱敏 §10.6 三条 `git grep` | 仅命中 `AGENTS.md` 规则自身示例；`git status` 干净 |

---

## 2. 上一轮 5 条逐条

| # | 项 | 判定 | 证据 |
|---|---|---|---|
| 1 | M1 冷启动首击 ≤320ms | **不通过（major）** | 常规鼠标 / 正常按住触摸已达标；**快速点按仍有 330.9–416.1ms**，见 §3 M1 |
| 2 | m1 鼠标残留 drag | **通过** | 见 §2.1 |
| 3 | m2 无 JS 兜底 | **通过** | 见 §2.2 |
| 4 | n1 SVG 22 | **通过** | 四个 `width/height` 属性与计算值均为 22，见 §2.3 |
| 5 | n2 文字过渡 90ms / 30ms | **通过** | 计算值 `color 0.09s cubic-bezier(...) 0.03s`，见 §2.3 |

### 2.1 m1 鼠标残留 drag：已修

CDP 390×844，先点「统计」到 `stats`，再：

1. 在「查询」上 `mousePressed` → `mouseMoved(+3,−3)`（<6px）→ 在导航带外 `(195,200)` `mouseReleased`；
2. 鼠标移回导航带（不按下）→ `wheel` 仍 `wheel ready`，没有残留 `dragging`；
3. 点「我的」→ 切到 `me` / `p-me.active`，没有“第二次才生效”。

普通点按（host 内按下抬起）只触发一次 `endDrag`：`window` 上的兜底监听在 host 的 `endDrag()` 里被
`offDragWindow()` 摘掉（`app.js:540`），不会二次触发；点「我的」只新增 1 个 `oscillator`（`osc` 1→2）。

### 2.2 m2 无 JS 兜底：已修

`Network.setBlockedURLs(["*/app.js"])` + 重新导航，`#tabWheel` 无 `ready` 类：

- 浅色：`.tab.on` color `rgb(154,148,136)`（`--label3`），bar bg `rgb(247,244,238)`；**不再是纸色字压纸色底**；
- 深色：`rgb(132,125,111)` on `rgb(21,20,15)`；
- 胶囊静态 `width:0`，四项仍完整可见。

来源：`index.html:214` `.wheel:not(.ready) .tab.on{color:var(--label3)}`。

### 2.3 n1 / n2：已修

- 四个 `.tab-ico svg` 的 `width/height` 属性都是 `22`，`getBoundingClientRect()` 也全是 `22×22`
  （`index.html:550` / `:556` / `:562` / `:568`，`index.html:210`）。
- `.tab` 计算 transition 为 `color 0.09s cubic-bezier(0.32,0.72,0,1) 0.03s`（`index.html:204`）。
  `spec-gooey-c.md:52` 与 `:67` 现在都是 90/30，不再自相矛盾。

---

## 3. 打回项

### M1 [major] 冷启动**快速点按**仍有 330.9–416.1ms；实现端“longtask 落在按下与抬起之间”只对正常按住成立

- 依据：`spec-gooey-c.md:50` / `:47`、`spec.md:13` §0.3、`spec-gooey-c.md` §8.8「点击到 `p-*` 变 active 的实测值 ≤ 320ms」。
- 方法：每次 `Target.createTarget` + `Target.attachToTarget({flatten:true})` 开全新 target，
  `Emulation.setDeviceMetricsOverride`（390×844 / 360×800），`Page.navigate` 到 `<repo>/app/assets/index.html`，
  等 `#tabWheel.ready` 后再等 1.5s，点「查询」；从 `pointerup.timeStamp`（手指/鼠标实际抬起时刻）到
  `#p-fund.active` 后的第一个 `rAF`，同时收 `PerformanceObserver` 的 `longtask`。
- 结果：

  | 组 | 次数 | `pointerup` → `#p-fund.active` | → 首个绘制帧 | longtask |
  |---|---|---|---|---|
  | 鼠标，390×844 ×5 + 360×800 ×2 ×2 轮 | 14 | 257.8–271.9ms | **274.2–289.0ms** | 首个 target 80–82ms，覆盖按下到抬起（终点比 `pointerup` 早约 2ms） |
  | 触摸，长按（60–328ms），390/360 | 21 | 267.4–286.6ms | **284.3–299.8ms** | 首个 target 73–97ms，落位前结束 |
  | 触摸，快速点按（实测按住 2–45ms） | 32 | 271.7–289.5ms（按 handler 计） | **287.7–416.1ms**（按手指抬起计） | 7/32 超 320ms：331.3 / 340.0 / 348.8 / 381.3 / 382.3 / 382.5 / 416.1 |

- 结论：
  - 实现端“首个 target 的 ~73–86ms longtask 落在 pointerdown→pointerup 之间”**大体属实，但要分开说**：
    鼠标首击 80–82ms，严格落在 down→up 之间；触摸首击 73–97ms，可能跨过 up（例如 106ms 按住那一组，
    长任务在 up 后 7.5ms 才结束），但**都在落位前结束**，不是“出现在落位帧之后”。
  - 但**快速点按不成立**：`AudioContext` 构造 43–130ms，手指在构造完成前就抬起；`pointerup` 事件被主线程
    长任务挡在后面，超 320 的 7 次 handler 延迟 **44.8–130.4ms** 才执行
    （`up.now − up.timeStamp`），于是从手指抬起到首帧实测 330.9–416.1ms。这 7 次
    `AudioContext` 构造耗时 43.7–128.6ms，与延迟量级一致。
  - 按派单口径“`pointerup` → 第一个绘制帧”，这是**首帧仍 >320ms**，故仍是 major。按 handler 的
    `performance.now()` 算会得到 271.7–289.5ms，这正是实现端数字看起来达标的原因；请不要只看 handler 时间。
- 归因：`app.js:495` 在 `pointerdown` 里同步 `audio.warm()` → `app.js:103-110` 首次 `new AudioContext()`。
  任务本身仍发生在按下→抬起窗口内，但快速点按时它**跨过抬起**，把 `pointerup` 排队。
- 修复建议（任选，按代价从低到高）：
  1. **首次手势不建 context**：如果 `ac()` 还没建过，跳过本次落位音，落位后的空闲帧再 warm
     （`requestIdleCallback` / 两次 `rAF` 后），第二次手势起就有声音且首击稳定 ≤320ms；
  2. 用 `navigator.userActivation.hasBeenActive` 门控：第一次手势只切页不 warm（也不发声），
     之后手势再 warm；需接受“第一次点击没有落位音”；
  3. 不要试图把 `warm()` 挪到 `pointerup` / `commit()`：那会把 ~100ms 长任务重新压到落位路径
     （上一轮的 338–406ms 就是这条路径）。
- 复测要求：至少 20 次全新 target 的**快速点按**（按住 ≤45ms），同时记录 `pointerup.timeStamp` 与
  handler `performance.now()`，两者都要 ≤320ms。

### B1 [blocker] 触摸横拖被 `lostpointercapture` 当场取消：胶囊不跟手、松手不切页

- 位置：`app.js:521` 确认拖动后 `host.setPointerCapture(drag.id)`；`app.js:568-571` 的
  `host.addEventListener("lostpointercapture", ...)` 没有判断事件目标，直接 `endDrag(e, true)`。
- 机制：触摸的**隐式指针捕获**在按下目标（SVG / span / button）上。`host.setPointerCapture()` 把捕获
  转移给 host 时，浏览器先在旧目标上触发 `lostpointercapture`；该事件**冒泡**，host 的监听器收到后
  把这次拖动当成取消，`settleTo(committed, {noCommit:true})`，`.dragging` 被移除、胶囊回位。
  此时 `drag.captured` 还没有被赋成 `true`（`setPointerCapture()` 返回后才赋值），所以旧目标上的
  lost 事件必然被误判。
- 复现（CDP 390×844，全新 target，`Input.dispatchTouchEvent`，真实输入管线）：
  1. 在「账本」中心 `(48.8, 813)` `touchStart`；
  2. `touchMove` 每次 **−19.5px**（从「账本」`x=48.8` 向左划，选中项向右移向「统计」），5 步
     （慢 25–80ms/步、快 16ms/步各一组）；
3. 期望：前 5 帧胶囊 x `38.02 → 57.52 → 77.02 → 96.53 → 116.03`（pos `0.2 → 1.2`，第 1 项到第 2 项）；
     按位置与甩动规则，松手应至少落 `stats`（同轨迹鼠标实测落 `fund`，见第 5 步）；
  4. 实际：跨过 6px 阈值那一帧（`dx=−19.5`）`lostpointercapture` 同步触发
     `settleTo(committed)`，胶囊只跟到这一帧（`38.02`，pos 0.2），随后带 `.settling` 动画回 `18.52`
     （采样到 `28.89 → 18.85 → 18.53 → 18.52`）；之后所有 move 都不再改胶囊；
     `touchEnd` 后 `.tab.on=ledger`、`p-ledger.active`、`osc=0`；
  5. 鼠标对照完全正常（38.02 / 57.52 / 77.02 / 96.53 / 116.03，落 `fund`）；触摸从「统计」按钮起手、
     向左拖向「查询」同样被取消（起点不同，终点仍回 `ledger`）。
- 跨构建验证：Chrome 158 与 Edge 158 均复现；不是单一构建的怪癖。
- 归属：该写法从 `c5b3169`（`a6dcd6e`）就在，**不是 `21fdd3b` 引入**；上一轮 §2 #3 的“拖动 1:1”证据
  是 `dispatchMouseEvent`，鼠标没有隐式捕获，所以漏掉了触摸路径。本轮回归清单明确要求“拖动 1:1”，
  HEAD 不满足，故按 blocker 计。
- 修复建议（最小改动）：

  ```js
  host.addEventListener("lostpointercapture", function (e) {
    if (!drag || drag.id !== e.pointerId) return;
    if (!drag.captured || e.target !== host) return; /* 忽略隐式捕获→host 的转移事件 */
    endDrag(e, true);
  });
  ```

  或者把 `drag.captured = true` 放到 `setPointerCapture()` 之前并把判断改成“lost 目标不是 host 就忽略”；
  两种都要保留“host 自己真正丢失捕获时才取消”的语义。
- 复测要求：触摸慢拖 / 快拖、左右两个方向、390 / 360 两档；再在 Android WebView 真机上确认一次。

### m3 [minor] `audio.warm()` 放在 pointerdown：首击会产生 autoplay 警告，静音 / 右键 / 非主指针也会建 context

- 位置：`app.js:495` 在 `isPrimary` / 右键早退**之前**调用 `warm()`；`app.js:496-498` 才做
  `isPrimary === false` 与 `pointerType === "mouse" && button !== 0` 的早退；`app.js:135` `warm` 不判断
  `S.prefs.sound`。
- 实测：
  - 启动：`ac=0`、`osc=0`、无日志（符合“不在启动时无条件建 context”，通过）；
  - 首次点按：Proxy 记录 `new AudioContext()` 时 `state=suspended`、`navigator.userActivation.isActive=false`；
    `ac()` 紧接着 `resume()`，在 pointerdown 被拒绝；Chrome / Edge 控制台各出现 1 条
    `The AudioContext was not allowed to start. It must be resumed (or created) after a user gesture...`。
    空白页校准（只在 pointerdown 里 `new AudioContext()`）：不调 `resume()` 无警告，调 `resume()` 必现同一条警告，
    说明警告来自 `app.js:109` 的 `resume()`，不是 headless 噪声；
  - Pointer Events 的 activation triggering input 是 **pointerup**，pointerdown 里 `isActive=false` 是规范行为；
    校准页把同一段 `new AudioContext(); resume()` 挪到 `pointerup` 执行：`state=running`、`isActive=true`、无警告。
    所以 warm 出来的 context 在首次手势里必然 `suspended`，真正出声要等 `commit()` 里（pointerup 之后）
    再次 `ac()` → `resume()`；
  - 基线 `a6dcd6e` 没有这条警告（它的 AC 在落位后创建，activation 已为 true）；
  - 静音（`prefs.sound=false`）：`ac=1`、`osc=0`，确实不发声，但仍建了一个永不使用的 context，
    并同样承担 25–130ms 的冷启动代价；
  - 右键（button 2）：`ac=1`、`osc=0`，即右键也会建 context（早退发生得太晚）；
  - 非主指针（第二根手指）同样会走到 `warm()`。
- 影响：警告本身不是用户可见；但这条路径意味着“warm 出来的 context 在首次手势里是 suspended”，
  与“预热”的语义不完全一致。首次落位音是否真能出声，headless 无法验证，**标环境阻塞**。
  另：`warm()` 调到的 `resume()` 在 pointerdown 里被拒绝；`ac()` 没接 `.catch()`，本轮在
  `unhandledrejection` 监听里没有捕获到（Chromium 这里只给 warning，不产生页面级 rejection），
  Android WebView 上是否另有一条 console 记录无法验证，标环境阻塞。
- 建议：
  - `warm()` 放到两个早退之后（`isPrimary` / 右键）；`S.prefs.sound` 也建议门控——静音用户本来就不会走
    `tone()`，没必要为一个永不发声的 context 付 25–130ms；
  - 若要保留“提前建 context”，应在**上一次 pointerup 之后**的激活态里建（校准页在 pointerup 里建是
    `running` 且无警告），而不是 pointerdown 里；首击的时序问题按 §3 M1 的方案处理；
  - 修 M1 的“首击不 warm”方案会顺带消掉这条警告。

### m4 [minor] `.switch` 的 11px / 50% 圆角仍违反“除 `.wheel-blob` 外无圆角”（既有问题）

- `index.html:274` `.switch{border-radius:11px}`、`:277` `.switch::after{border-radius:50%}`；
  本轮实测非 0 圆角集合为 `{11px, 19px}`，`19px` 是 `.wheel-blob`，`11px` 是开关。
- 这两处在 `a6dcd6e` 已存在，`21fdd3b` 未触碰；上一轮也把它列为“不计入本轮”的观察。
  本轮回归清单把“除 `.wheel-blob` 外无圆角”列为硬约束，故**字面检查不通过**，记 minor；
  是否本版收口请协调者/用户决定（`PROJECT.md §11` 已有同类待办）。

### n3 [nit] 无 JS 兜底可读，但选中项与未选中项同为 `--label3`，没有选中提示

- `index.html:214` 把 `.tab.on` 降为 `--label3` 后，浅色对比度约 **2.75:1**（11px 文本，低于 WCAG AA 4.5:1），
  深色约 **4.52:1**；四项颜色一致，用户无法仅凭颜色判断当前页。
- 本轮 m2 的要求只是“不出现纸色字压纸色底”，因此**通过**；若要保留“选中可辨”，可加静态下划线/静态墨块
  （不依赖 JS），或接受“无 JS 时只保证可读”。

### n4 [nit] `armDragWindow()` 的 window 兜底不校验 `pointerId`，第二根手指抬起会摘掉第一根手指的兜底

- `app.js:345-346` 的 `dragWinUp / dragWinCancel` 都直接 `endDrag(ev, true)`；`endDrag` 在 `:540`
  先 `offDragWindow()`，`:541` 才检查 `drag.id !== e.pointerId`。因此第二根手指的 `pointerup`
  会先把兜底监听摘掉，再因 id 不匹配返回；第一根手指随后在 host 外抬起时就没有兜底了。
- 触屏有隐式捕获，主路径不受影响；仅“多点触控 + 鼠标/混合指针”的边角。建议在 window 回调里先
  `if (!drag || ev.pointerId !== drag.id) return;`，或把 `offDragWindow()` 移到 id 检查之后。

---

## 4. 回归通过项

| 项 | 结果 |
|---|---|
| 点击切页 / `pointerdown` 不捕获 | 通过。鼠标与触摸点按「查询」→ `p-fund.active` + `.tab.on=fund`；`pointerdown` 时 `hasPointerCapture=false`，确认拖动后才捕获（鼠标） |
| 鼠标拖动 1:1 | 通过。390：`dx=-19.5…-97.5` → 胶囊 x `38.02 / 57.52 / 77.02 / 96.53 / 116.03`；360：`dx=-18…-90` → `35.1 / 53.1 / 71.1 / 89.1 / 107.1`，与 `cell=W/4` 逐像素一致 |
| 纵向交还 | 通过。鼠标 `dx=8, dy=-60`：`.abandon`，不切页、胶囊不动；触摸 `touchMove(8,-60)`：浏览器 `pointercancel`（Chromium 在 `touch-action:pan-y` 下会把纵向滚动判定为取消），不切页、胶囊回 committed；`wheel` 在取消后回 `ready` |
| `pointercancel` 不提交 | 通过。鼠标合成 `pointercancel`、触摸 120px 后 `touchCancel`：`.tab.on` / `.page.active` 不变，`osc` 不增，胶囊回位 |
| 返回键抢拖动 | 通过。鼠标/触摸在「统计」拖向「查询」途中 `__back()` → 立刻 `ledger`；随后 `pointerup` 仍 `ledger` |
| 键盘静音 | 通过。`ArrowRight` → `stats`、`osc=0`；合成 `click{detail:0}` → `fund`、`osc=0`；随后指针点按 → `osc=1`（`silent` 没有泄漏） |
| 90ms 限流 | 通过。鼠标从 `me` 快速拖到 `ledger`，三声间隔 `137 / 111ms`（均 ≥90ms） |
| 拖动后补发 click | 通过。jsdom `wheel` 的 60ms guard 用例 PASS |
| 360 / 390 布局 | 390：四格 `0–97.5 / 97.5–195 / 195–292.5 / 292.5–390`，`scrollWidth=clientWidth=390`；360：`0–90 / 90–180 / 180–270 / 270–360`，`scrollWidth=clientWidth=360`；胶囊 390 `18.52–78.96 / 311.02–371.46`，360 `17.10–72.90 / 287.10–342.90`，不越界 |
| 胶囊几何 | `.wheel-blob` `top:12 / height:38 / border-radius:19px`；390 宽 `60.4375`，360 宽 `55.7969`，与 `0.62·cell` 的误差 <0.02px |
| 深浅两套 | `html[data-scheme]` 切换后胶囊 / 文字 token 跟着变，无需 JS 重绘；亮色胶囊 `--label`、选中文字 `--bg`，暗色反之 |
| `prefers-reduced-motion` | jsdom `wheel` 的 4 条 reduce 用例 PASS；本轮未重跑 CDP reduce（上一轮已验，非本轮改动） |
| 启动侧效应 | 启动时 `ac=0`、`osc=0`、无日志；只有首次手势才建 context（但见 m3 的警告） |
| 静音 | `prefs.sound=false` 点按：`osc=0`，不发声；页面正常切到 `stats` |
| 构建 / 版本 | 未构建 APK；`AndroidManifest.xml` 的 `versionCode=40` / `versionName=0.39` / 包名未动 |
| 流程 / 脱敏（G/H） | 实现提交 `21fdd3b` 只改两个文件；`8fad738` 由协调者合并；§10.6 三条 grep 仅剩 `AGENTS.md` 示例；本文件无绝对路径 / 凭据 / 设备序列号 |

---

## 5. 环境阻塞

1. **Android WebView 真机**：本轮触摸拖动缺陷在 Chrome 158 / Edge 158（均为 Chromium 内核）稳定复现，
   机制是 Pointer Events 标准的隐式捕获转移；但真机 WebView 的最终确认仍无法在本机完成，标环境阻塞。
2. **真机冷启动量级**：`AudioContext` 构造实测 23–130ms（headless），低端机可能更慢；真机首击是否
   能稳定 ≤320ms 需真机测。本轮只能证明“快速点按存在 >320ms 的路径”。
3. **首次落位音是否可闻**：headless 只能读到 `state=suspended` 与 autoplay 警告，不能验证扬声器输出。
4. **真实硬件返回键**：用 `window.__back()` 模拟，未接 Android 返回键时序。
5. **系统级 `prefers-reduced-motion`**：用 jsdom 模拟，未在真机系统设置验证。

---

## 6. 修复顺序

1. **B1（blocker，先修）**：`lostpointercapture` 只在 host 自己真正丢失捕获时取消；触摸慢拖/快拖、
   左右方向、390/360 全部重测。
2. **M1（major）**：首次手势不要把 `AudioContext` 构造压在 down→up 之间；按 `pointerup.timeStamp`
   重测 20 次快速点按。修 M1 时一并处理 m3（静音门控、早退顺序、autoplay 警告）。
3. **m4 / n3 / n4**：可并入本版或记 `PROJECT.md §11`；`m4` 若要本版收口，需用户确认“开关也改 0 圆角”。
4. 改完仍按 `docs/agent/review-checklist.md` §4 回到 S3；本轮涉及 `mountTabWheel()` 公共反馈路径，
   建议**再开新会话**复评，不沿用本文件结论。
