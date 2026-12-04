# review: tab-wheel · Gooey 经典胶囊（C 稿）· 2026-12-04 · Codex（S3 只读 · 新会话）

结论：changes-required

评审对象：主分支 `<repo>` HEAD `a6dcd6e`（`c5b3169` 实现 + `f306b51` 文档合并），只评本轮两处改动：
`app/assets/index.html`（`.tabbar / .wheel / .wheel-blob / .tab` 与底部 `nav#tabbar` DOM）与
`app/assets/app.js`（`mountTabWheel()` / `paintTabState()` / `switchTab()` / `wheelSetIndex()` / `wheelCancelDrag()`）。
依据：`design/tab-wheel/spec-gooey-c.md`（形态 / 几何 / 动效覆盖）+ `design/tab-wheel/spec.md` §0
（0.3 时长、0.5 不新增色值、0.7 无圆角仍有效）+ `AGENTS.md` §5 / §10 + `docs/agent/review-checklist.md` A–H。

分级计数：**0 blocker / 1 major / 2 minor / 2 nit**。

本轮只读：未改 `app/**`、`design/**`（本文件除外）、`docs/**`、`AGENTS.md`、`PROJECT.md`；未做 git 写操作；
未构建 APK；探针只写在仓库外 `%TEMP%\lc-test`。本文件路径已脱敏。

---

## 1. 复跑与实测（本会话自己跑，不照抄 pi 数字）

| 项 | 结果 |
|---|---|
| `node --check app/assets/app.js` | exit 0 |
| jsdom `%TEMP%\lc-test\{wheel,smoke,scrub,share}.test.js`（`NODE_PATH=%TEMP%\lc-jsdom\node_modules`，argv[2]=`<repo>`） | wheel 71 / smoke 18 / scrub 43 / share 45，共 **177 条全 PASS** |
| headless Chrome + CDP，390×844 / 360×800（`dispatchMouseEvent` / `dispatchTouchEvent` / 键盘） | 见 §2 逐条 |
| `index.html` 6 位十六进制 | **43**（未变） |
| `app.js` 本轮新增行十六进制 | **0**（`git diff f306b51 a6dcd6e -- app/assets/app.js` 的 `+` 行无 `#RRGGBB`） |
| `data-far` / `.tab-mark` / `--mk` / `filter:blur` | 两文件均 **0**（`app.js:2252` 分享卡 canvas 的 `g.filter="blur(7px)"` 属旧功能，与本轮无关） |
| 脱敏 §10.6 三条 `git grep` | 仅命中 `AGENTS.md` 规则自身示例行；`git status` 干净 |

---

## 2. 派单必核 15 条 · 逐条结论

| # | 项 | 判定 | 证据（文件:行 / 实测） |
|---|---|---|---|
| 1 | 点击能切页；捕获只在确认拖动后 | **通过** | `app.js:472`–`:487` `pointerdown` 无 `setPointerCapture`；`:493`–`:497` 仅 `|dx|>6 && |dx|>1.15|dy|` 后捕获；`:519`（up）、`:543`–`:546`（lostcapture）、`:583`（cancelDrag）释放。CDP 鼠标：down 时 `hasPointerCapture=false`，首个成拖动帧起 `true`，up 后 `false`。真实点按「查询」→ `p-fund.active` + `.tab.on=fund` |
| 2 | `pointerup` → `#p-*.active` ≤ 320ms（CDP 实测） | **不通过（冷启动首击）→ M1** | 热态 12 次 262.1–294.8ms；新页面/新 target 首击 338.8–406ms（见 §3 M1） |
| 3 | 1:1 跟手、6px 阈值、横向优先、`|dy|>8` 交还浏览器 | **通过** | `app.js:509` `pos=start−dx/cell`；`:493` / `:498` 阈值。CDP 五步 `dx=-19.5/−39/−58.5/−78/−97.5` → 胶囊 x `38.02/57.52/77.03/96.53/116.03`，与公式逐像素相等；`dx=5` 不成拖动、`dx=7` 成拖动；`dx=8, dy=-60` 保持 `wheel ready`、不切页、胶囊不动、无 `preventDefault` |
| 4 | 拖动后补发 click 被 60ms guard 吞掉 | **通过** | `app.js:521` 写 `clickGuard`，`:569` 判定。CDP：拖一格落 `stats` 后立刻合成 `click{detail:0}` → 仍 `stats`；>60ms 后再发 → 正常切页 |
| 5 | `pointercancel` 只回位、不切页、不发声 | **通过** | `app.js:522`–`:525` 走 `{noCommit:true,silent:true}`。CDP 拉真实 `pointercancel`：`.tab.on` / `.page.active` 不变、`tones` 不增、胶囊回 committed（x=18.52） |
| 6 | 返回键抢拖动：先 `cancelDrag()`，随后松手不提交 | **通过** | `app.js:288`–`:291` → `:578`–`:585`。CDP：在「查询」拖向「我的」时调 `__back()` → 立刻 `on=ledger / p-ledger.active`，随后 `pointerup` 仍 `ledger` |
| 7 | 键盘静音，`silent` 是单次调用参数 | **通过** | `commit(silent)` 读局部参数（`app.js:377`–`:381`、`:405`–`:411`），无共享 `mute`（`grep \bmute\b` = 0）。CDP：←/→ `tones=0`；Enter / Space 的合成 `click{detail=0}` 切页且 `tones=0`；键盘落位后 40–60ms 内点别的页，落位 `tones=1`（无泄漏） |
| 8 | 90ms 限流（跨格与落位共用） | **通过** | `app.js:339`–`:347` 唯一写 `keyAt`。CDP 快速从第 1 项甩到第 4 项：`tones=4`，间隔 `126 / 127 / 92`，最小 **92ms**；震动间隔同值 |
| 9 | 色值红线：43 个 6 位十六进制；`app.js` 新增 0 个 | **通过** | 见 §1 |
| 10 | 圆角破例范围 | **通过（对本轮文件）** | `index.html` 唯一的非 0 圆角是 `.wheel-blob` `border-radius:19px`（`:198`）；`.tabbar / .wheel / .tab` 实测 `0px`。`index.html:272` / `:275` 的 `.switch` 11px / 50% 在 `f306b51` 已存在，不属本轮（见 §5 观察） |
| 11 | 深浅两套；切 `data-scheme` 无需 JS 重绘 | **通过** | CDP `getComputedStyle`：亮色胶囊 `rgb(28,27,24)`、选中文字 `rgb(247,244,238)`；暗色胶囊 `rgb(242,237,225)`、选中文字 `rgb(21,20,15)`；只改 `html[data-scheme]`，胶囊 transform/width 与 `.tab.on` 均不变；`settling` 中途切主题不打断时间线 |
| 12 | 360×800 / 390×844：4 项完整、`scrollWidth===clientWidth`、胶囊不越界 | **通过** | 390：四格各 97.5，`me.right=390`；胶囊 index 0/3 = `18.52..78.96` / `311.02..371.46`。360：四格各 90，`me.right=360`；胶囊 `17.1..72.9` / `287.1..342.9`。两档 `document.documentElement.scrollWidth === clientWidth`（390 / 360） |
| 13 | `prefers-reduced-motion`：跳过拉长、160ms 直线、≤320ms 落位 | **通过** | CDP 模拟 `reduce` 后点「统计」：`aria` 写入 162.8–164.5ms，首个绘制帧 239.6–241ms，全程 `maxWidth=60.45`（= 0.62·cell，无拉长）；jsdom reduce 4 条 PASS |
| 14 | 旧形态残留 = 0 | **通过** | 见 §1 |
| 15 | 回归：`node --check` + 四套 jsdom（基线 177） | **通过** | 见 §1 |

---

## 3. 打回项

### M1 [major] 冷启动后的第一次切页，从 `pointerup` 到新页真正绘制实测 339–406ms，越过 320ms 硬上限

- 依据：`spec-gooey-c.md:41` / `:50`「整段 160–320ms…绝不超过 320ms」+ `spec.md:13` §0.3 + 本轮验收 `spec-gooey-c.md` §8.8「常规路径同样不得超 320ms：点击到 `p-*` 变 active 的实测值 ≤ 320ms」。
- 定位：`app/assets/app.js:281` `applyTab()` 的 `haptic(6)`；`:377`–`:381` `commit()` 在 `applyTab()` 之后调
  `feedback(true)`；`:339`–`:347` `feedback()` 调 `audio.key()`；`app.js:103`–`:108` `ac()` 在首次调用时同步
  `new AudioContext()`。
- 复现（headless Chrome，`Emulation.setDeviceMetricsOverride 390×844`，**新 target 首次导航后不等额外预热**，点第 2 项）：
  - 8 个新 target 首击：`356.4 / 287.7 / 283.1 / 285.4 / 285.2 / 285.0 / 283.7 / 286.9ms`（首击 356.4ms）；
  - 另 3 个新 target 首击：`361.3 / 360.7 / 363.1ms`；先等 1.5s 再点：`405.6 / 361.1 / 362.0ms`；先点当前项再点目标项：`356.5 / 373.7 / 358.8ms`；
  - 打点分离：`aria-selected` 写入稳定在 **262–265ms**（260ms 时间线本身合规），但首个绘制帧被 `applyTab()` 之后同步构造 `AudioContext` 的长任务挡住：
    `AudioContext` 构造耗时 **67.5–68.4ms**、`longtask` 75–112ms、首帧 338.8–406ms；
  - 关闭声音（`prefs.sound=false`，复用 `ac()` 不执行）后首帧 **280.9–281.3ms**、无 longtask；
  - 仅替换 `navigator.vibrate` 的对照仍有 77ms longtask，说明主因是 `AudioContext`，不是振动。
- 归因：`applyTab()` → `haptic()` → `render*()` → `commit()` → `feedback()` → `audio.key()` 的首次构造放在同一帧；
  基线 `f306b51` 同样 411–432ms，属**继承**问题，不是本轮时间线写错。但本轮的 320ms 硬约束与验收条款覆盖这条路径，故计入打回。
- 影响面：仅冷启动后**第一次**切页（含点击/拖动落位）；之后 12 次热态均 262–295ms。
- 建议（改 `app/assets/app.js`，任选）：
  1. `commit()` 里把 `feedback(true)`（落位音）延后到 `requestAnimationFrame` / `setTimeout(…, 0)`，让 `applyTab()` 的页面先绘制；
  2. 或在启动时预热一次 `AudioContext`（零增益、受 `S.prefs.sound` 保护）；
  3. 或首次 `ac()` 构造时跳过当次落位音、下次补齐。
  改完请按「新 target 首击」重测，以 `#p-*.active` 的首个绘制帧为准，不要只看 `aria` 写入时间。

---

## 4. 记录项（minor / nit）

### m1 [minor] 鼠标「按下 → 亚阈值移动 → 移出导航带松手」会残留 `drag`，下一次点击被吞

- 位置：`app/assets/app.js:472`–`:487` 只挂 `pointerdown`；`pointerup / pointercancel / lostpointercapture`
  都挂在 `host`（`:541`–`:546`）。亚阈值不捕获（符合 §5.3），鼠标在 `host` 外抬起时 `host` 收不到 `pointerup`，`drag` 保持非空。
- 复现（CDP 390×844，先正常切两次页）：
  1. 在「统计」上 `mousePressed` → `mouseMoved(+3,−3)`（<6px）→ 在导航带外 `mouseReleased`；
  2. 把鼠标移回导航带（不按下）→ `.wheel` 变 `wheel ready dragging`（残留 `drag` 被重新判定）；
  3. 点「我的」→ **不切页**，第二次点才切。
- 归属：本轮把 `pointerdown` 的捕获去掉后新增的边角（基线在 down 时捕获，能收到 up）。触屏有隐式指针捕获，**仅影响鼠标**，故判 minor。
- 建议：`pointerdown` 时给 `window` 挂一次性 `pointerup / pointercancel`（或在 `pointermove` 发现 `e.buttons===0 && !drag.active` 时 `cancelDrag()`），`endDrag()` 内移除。

### m2 [minor] 无 JS / `app.js` 未执行时，底栏四项已可见，浅色下「账本」是纸色字压在纸色底上

- 位置：`app/assets/index.html:198` 胶囊静态 `width:0`，而 `.tab.on` 的 `color:var(--bg)`（`:212`）在 CSS 阶段即生效；
  本轮同时删除了旧版 `.wheel:not(.ready) .tab{visibility:hidden}`。
- 复现：CDP 用 `Network.setBlockedURLs(["*/app.js"])` + reload（模拟 JS 解析失败/未执行），390×844：
  `.tab.on` 颜色 `rgb(247,244,238)` 与 `.tabbar` 背景 `rgb(247,244,238)` 相同 → 「账本」不可读；其余三项正常。
- 归属：仅异常路径（`app.js` 解析失败）可见，正常路径 `mountTabWheel()` 很快补宽度；但 0.16 白屏事故同属该类，建议保留
  `:not(.ready)` 的兜底（藏四项或把 `.tab.on` 反白延后到 `.ready`）。

### n1 [nit] 四枚 SVG 的 `width/height` 属性仍是 26，CSS 覆盖为 22

- `app/assets/index.html:548` 等四处 `svg width="26" height="26"`，`:210` `.tab-ico svg{width:22px;height:22px}`。
  CDP 实测渲染 `iconW/H=22`，无视觉差异；属历史属性残留，可留可清。

### n2 [nit] spec 内部对文字色过渡写了两个值

- `design/tab-wheel/spec-gooey-c.md:52` 写 `90ms/30ms`，同文件 `:67` 写「140ms 过渡 + 160ms 延迟」。
  实现按 `:52`（`index.html:204`、CDP 读到 `0.09s … 0.03s`）。建议下一轮删掉 `:67` 那句，避免照它改动。

---

## 5. 通过项与观察（不计入结论）

- **结构 / 命名**：`nav.tabbar > div.wheel#tabWheel > div.wheel-blob + button.tab×4`（`index.html:543`–`:546`）；
  `role="tablist"` + 四个 `role="tab"` + `aria-selected`/`aria-current`，`paintTabState()` 同步（`app.js:262`–`:273`）。
- **接缝**：`wheelSetIndex()` 是外部唯一同步入口（`app.js:295`）；`switchTab()` 先 `wheelCancelDrag()`（`:288`）；
  `setIndex(i,false)` 清形变与 `.settling`（`:455`–`:461`），冷启动 / `__openLedger()` 无跳变。
- **提交时机**：点按瞬间不切页（CDP 点「查询」后 0ms 仍 `stats`），落位才 `applyTab()`；`land()` 先 `place()` 再 `commit()`（`:405`–`:412`）。
- **落位精度**：0/2/3 项 `err=0px`；`tab.on`、`aria-selected`、`#p-*.active`、`#tabWheel[data-active]` 同帧一致。
- **深浅**：见 §2 #11；亮/暗两套的墨块与反白文字均取既有 token，无新增变量。
- **`#app` 留白（未授权改动，仅记录）**：`index.html:48` 仍 `calc(80px + var(--safe-b))`，底栏实测 63px（62 + 1px 上边线）。
  390×844 / 360×800 滚到底时最低内容距底栏 186.45 / 150.45px，**未遮挡**，本轮无需改。
- **`.switch` 圆角**：`index.html:272` / `:275` 的 `11px` / `50%` 在 `f306b51` 已存在，且不在派单的两处范围内；
  与 §0.7「其余控件仍 0」不一致，但**不计入本轮**，建议另开一单确认是否收口。
- **无新依赖 / 字体 / 构建步骤**：`git diff --name-only f306b51 a6dcd6e` 仅 `app/assets/index.html` 与 `app/assets/app.js`；`node --check` 通过。
- **版本 / 包名未动**：`app/AndroidManifest.xml` `versionCode=40`、`versionName=0.39`、`package=com.orangefish.lilcount`。

---

## 6. 未覆盖 / 环境阻塞

1. **真机 Android WebView**：帧率、首次 `AudioContext` / `navigator.vibrate` 的真实耗时、低端机首击延迟无法在本机验证。
   本文件 M1 的数字全部来自 headless Chrome + CDP（桌面 GPU 关闭），只能证明「存在 >320ms 的路径」，真机量级需另测。
2. **真实壳返回键**：用 `window.__back()` 模拟，未接 Android 硬件返回键时序。
3. **系统级 `prefers-reduced-motion`**：CDP `Emulation.setEmulatedMedia` 模拟，未在真机系统设置验证。

## 7. 给 pi 的修复顺序

先修 **M1**（冷启动首击 >320ms，硬约束）；`m1`（鼠标残留拖动）建议同批修，`m2` / `n1` / `n2` 可并入或记 `PROJECT.md §11`。
改动集中在 `mountTabWheel()` / `commit()` / `feedback()` / `haptic()` 与 `index.html` 的兜底样式，**涉及公共反馈路径，修完请新开会话重评**（不沿用本会话结论）。
