# stats-scrub · 统计折线时间轴拖拽

> 阶段：S1 设计（Codex） · 目标版本：0.39（versionCode 40，已获用户同意）
> 日期：2026-12-04
> 范围：`#p-stats` → `.card.avg-card` → `#trend` 支出折线。只叠加一层交互，
> 不改统计口径、不改任何汇总数字、不改折线本身。

**可打开的演示稿**：`design/stats-scrub/mock/index.html`。它包含 7 天 / 30 天、无记录日、贴左/贴右、最高点翻下、选中钉住六种帧；右上控制条可切深浅色与 390/360 宽，图上可真实拖动/点击。也可用 URL 直达：`index.html?frame=void&range=7&scheme=dark&w=360`（`frame` 取 `idle` / `scrub7` / `scrub30` / `left` / `right` / `void` / `top` / `pinned`）。
**mock 里的 JS 只用于演示，不可直接搬进 `app.js`**；实现以本 spec 与第 7/8 节为准。

---

## 0. 硬约束

1. 基准视口 **390×844**；360 宽下不横向滚动、不裁切；刘海/挖孔安全区沿用现有页面布局。
2. 深浅双份：`html[data-scheme="dark"]` 与系统主题结果一致；mock 里可实时切换。
3. 动效只允许 **160–320ms**、曲线 `--spring`；拖动时的跟手位移**无过渡**，只有气泡的出现/消失（160ms）和选中吸附（240ms）有过渡。
4. 不引入新色值、新字体、新图标库、新依赖、新圆角；第 5 节只引用既有 token。
5. 折线（`--green` 1.6px）、面积（7% 透明度）、`--sep` 虚线网格、`#trendX` 三刻度、`.stats-row`、`#stCats` 全部保持原样。
6. 不改 `S` / `save()` / `localStorage` 键 / 导入导出 / `I` 图标表；不改 `statsRange` 变量名与语义，不改「近 7 天 / 近 30 天」分段按钮的行为。
7. 本任务只写 `design/stats-scrub/**`，不碰 `app/**`、`docs/**`、`AGENTS.md`、`PROJECT.md`；不做任何 git 写操作。
8. 统计口径不变：折线、气泡金额、日均、占比都只算支出（不含收入与存钱）。

---

## 1. 入口与页面

- 入口：底部「统计」tab → `#p-stats` → `.card.avg-card` 内的 `.chartbox`。
- 返回行为不变：`window.__back()` 仍是「先关弹层 → 再回账本 → 最后退出」。
- 不新增页面、tab、弹层、滚动容器；不改变 `#p-stats` 的既有高度与滚动。
- 选中态只存在于统计页：切 tab 离开、切 7/30 天、数据重绘、窗口尺寸变化（仅重新定位）时按第 3.7 节处理。
- 图表纵向不拦截页面滚动：手指纵向拖动时页面正常滚动，图内不出现纵向滚动条或滚动容器。

---

## 2. 结构

只改 `#p-stats` 的 `.chartbox`，其余节点不动：

```html
<!-- app/assets/index.html，替换现有 .chartbox 一行 -->
<div class="chartbox" id="trendBox">
  <svg id="trend" viewBox="0 0 320 132" preserveAspectRatio="none"></svg>
  <div class="trend-bubble" id="trendBubble" aria-hidden="true">
    <span class="d" id="trendBubbleDate"></span>
    <span class="s">·</span>
    <span class="v" id="trendBubbleVal"></span>
    <i class="tail" id="trendBubbleTail"></i>
  </div>
</div>
```

`#trend` 内部由 `renderStats()` 生成，顺序固定：

```
rect.hit                 // 透明命中层，铺满 320×132，必须第一个
path.grid × 3            // 现有 --sep 虚线网格
path.area                // 现有 7% 面积
path.line                // 现有 --green 折线
circle × 7               // 仅近 7 天，现有 r=2.6 数据点
g#trendSel               // 默认 opacity:0；交互层
  line#trendGuide.guide  // x 固定为命中日；y1=14 y2=116
  circle#trendDot.seldot // r=3.2；cx/cy 为命中日数据点
```

- 命名固定：`#trendBox`、`#trendBubble`、`#trendBubbleDate`、`#trendBubbleVal`、`#trendBubbleTail`、`#trendSel`、`#trendGuide`、`#trendDot`。
- `#trendBubble` 是 `#trendBox` 的绝对定位子节点，`#trendBox{position:relative}`；不改变既有高度（SVG 仍 92px）。
- `#trendX` 结构、文案、三刻度数量都不变。
- 气泡 `aria-hidden="true"`：拖动中文字高频变化，不进入读屏队列；交互信息本身是视觉补充。

---

## 3. 交互与状态

### 3.0 五条判定（结论先行）

| # | 问题 | 判定 |
|---|---|---|
| 1 | 预演 vs 选中 | 拖动 = 预览（松手即撤，不写任何状态）；点击 = 选中（钉住气泡 + 实心点 + 实线竖线）；阈值 **6px**，水平优先；拖动一开始就放弃旧选中。 |
| 2 | 气泡防溢出 | 气泡在图表舞台内按 `left ∈ [0, stageW-bw]` 夹紧；纵向优先放点的上方，放不下翻到下方；尾巴的 x **跟手指**而不是气泡中心，贴边时仍指向触点。 |
| 3 | 30 天命中 | **取最近的一天**，不做 x 插值：`i = round((x_view - 4) / step)`，`step = 312/(n-1)`；30 天每格约 11.8px（390）/ 10.8px（360）。 |
| 4 | 7 天命中 | 同一公式，最近点吸附；有效命中半径 = 半步长，即 ±28.4px（390）/ ±26.0px（360），横向无死区。 |
| 5 | 拖到图外 | 横向夹到最近端点并继续跟随，退回后恢复；纵向不跟手指 y，气泡锚在数据点 y 上；松手在图外同样只结束预览，不产生选中。 |

### 3.1 状态机

四个状态，任何时刻只处于一个：

| 状态 | 进入 | 画面 | 退出 |
|---|---|---|---|
| `idle` | 初始 / 清理后 | 无气泡、无竖线、无选中点 | `pointerdown` → `armed` |
| `armed` | 主指针落在 `#trend` 内 | 无视觉反馈（按下到抬起通常 <300ms） | 水平位移 ≥6px → `scrub`；抬起且总位移 ≤6px → `selected`；抬起但已移动 >6px（纵向滚动）→ `idle`；`pointercancel` → `idle` |
| `scrub` | `armed` 中 `abs(dx) ≥ 6` 且 `abs(dx) ≥ abs(dy)` | 跟随气泡 + 虚线竖线 + 空心点；汇总数字一个都不变 | 抬起 / `pointercancel` / 失焦 → `idle`（气泡淡出，无残留） |
| `selected` | 点击（抬起时总位移 ≤6px） | 钉住气泡 + 实线竖线 + 实心点 | 点另一天 → 仍 `selected`（吸附过去）；点 `#trendBox` 以外 → `idle`；切档 / 重绘 / 离开统计页 → `idle` |

- 只有主指针（`e.isPrimary`）参与；鼠标只认左键。
- **不做长按**：点击 = 按下到抬起总位移 ≤6px，不设时间上限。
- 拖动一旦进入 `scrub`，若原本有选中，先放弃旧选中（不恢复）；否则「拖动预览 + 松手」会留下一个用户没点过的选中态，违反「松手不留下选中态」。
- `pointercancel`（纵向滚动接管）只结束预览；如果尚未进入 `scrub`，原有选中保留。
- 选中不提供「再点同一天取消」：用户没有要求，且会与「点某一天也能选中」产生歧义；取消入口是点别处 / 切档 / 离开页面。

### 3.2 判定 1：拖动预演 vs 点击选中的互斥

- 阈值常量 `SLOP = 6`（CSS px，用 `clientX/clientY` 差值判断）。
- 判定条件：`Math.abs(dx) >= SLOP && Math.abs(dx) >= Math.abs(dy)` → 进入 `scrub`。
- 纵向优先或斜向以纵向为主时**不**进入 `scrub`；交给浏览器滚动，通常随后收到 `pointercancel`。
- 预览与选中互斥；从选中开始拖动时，在进入 `scrub` 的那一帧把 `trendSel` 置空，并显式移除 `#trendSel` 的 `.on`（`hideTrendBubble()` 只负责气泡，竖线/点归 `#trendSel`）。否则会出现「气泡已消失、竖线还留着」的孤儿选中层。
- `pointerup` 时若从未进入 `scrub`，还要再判一次总位移：`max(abs(dx), abs(dy)) ≤ 6` 才当作点击；否则视为纵向滚动/手势，不选中、不清旧选中。只靠 `pointercancel` 不够——部分 WebView 在滚动后仍会补一个 `pointerup`。
- 预演不改 `trendSel`、不写 DOM 汇总数字、不调用 `renderStats()`、不读写 `localStorage`。
- 选中只写一个内存变量 `trendSel`（索引），不持久化；页面重建即清空。

### 3.3 判定 2：气泡尺寸、定位与防溢出

**尺寸（CSS 实测，非写死）**

- 内容：`日期 · 金额` 单行；日期 9px / `--label2` / `.08em` 字距；金额 `--serif` 15px / `--label` / tabular-nums；分隔点 9px / `--label3`。
- 盒：`padding:5px 8px 6px`，`gap:6px`，`border:1px solid var(--sep)`，`border-radius:0`，无阴影。
- 实测高度约 **28px**（390 与 360 一致）；宽度随金额变化，`12月2日 · ¥128.40` 实测 **122.2px**，常见约 **118–135px**；40px 级别的大额仍在 320 宽内。

**坐标规则（`rect = #trend.getBoundingClientRect()`）**

```
sx = rect.width / 320
sy = rect.height / 132          // 92/132 ≈ .69697
px = clamp(pointerX, 0, rect.width)     // pointerX = clientX - rect.left
py = pts[i][1] * sy
bw = bubble.getBoundingClientRect().width
bh = bubble.getBoundingClientRect().height

left = clamp(px - bw / 2, 0, rect.width - bw)
top  = py - 6 - bh
tailDir = "down"                // 气泡在点上方，尾巴向下
if (top < 0) { top = py + 6; tailDir = "up" }   // 顶部放不下，翻到下方
top = clamp(top, 0, rect.height - bh)           // 兜底，正常情况下不触发
tailX = clamp(px - left, 1, bw - 2)
```

- 气泡**只允许在 350×92（390 视口）或 320×92（360 视口）的舞台内**，左右不越界、上下不裁切。
- 尾巴是 `1px × 6px` 的 `--label3` 细线，`left = tailX`；贴左/贴右时气泡整体被夹紧，但尾巴仍然落在触点 x 上（差异只来自 `px` 本身的夹紧）。
- 左右夹紧时气泡最大偏移为 `bw/2`；按实测 `bw≈122.2`，390 下 `left` 取值 `0…227.8`，360 下 `0…197.8`（实现必须用实时 `bw`，不写死）。
- 纵向：`py` 的实际范围是 `14*sy … 116*sy ≈ 9.8…80.8px`；`bh≈28`、`gap=6` 时，`py≥34` 放上方，`py<34` 放下方，两种位置都完整落在 92px 内。
- 气泡用 `transform: translate3d(left, top, 0)` 定位；拖动中直接写 transform，不加 transition。`#trendBox` 的 `margin-top:12px` 不变，气泡的 y 就是舞台内的 y。

**两套视口的实测基准**

| 项 | 390 宽 | 360 宽 |
|---|---|---|
| 页面内容宽 / 舞台宽 `stageW` | 350 | 320 |
| 舞台高 `stageH` | 92 | 92 |
| 绘图区左端 `4*sx` | 4.4 | 4.0 |
| 绘图区右端 `316*sx` | 345.6 | 316.0 |
| 7 天相邻点距 | 56.9 | 52.0 |
| 7 天命中半径 | ±28.4 | ±26.0 |
| 30 天相邻点距 | 11.77 | 10.76 |
| 30 天命中半径 | ±5.88 | ±5.38 |

### 3.4 判定 3：30 天的命中 / 插值

- **取最近的一天，不插值。** 每天的支出是离散值，插值会造出一个不存在的金额；30 天每格只有约 10–12px，最近邻是唯一稳定且可预期的读法。
- 公式（`x_view` 为视口坐标换算到 320 宽的 viewBox 坐标）：

```
x_view = (clientX - rect.left) / rect.width * 320
step   = (320 - 2*4) / (n - 1)          // n=30 → 10.7586
i      = clamp(Math.round((x_view - 4) / step), 0, n - 1)
```

- 边界：`x_view ≤ 4` → 第 0 天；`x_view ≥ 316` → 第 n-1 天；绘图区左右各 4 个 viewBox 单位（约 4.4px / 4.0px）是死区之外的安全边，仍归到端点日。
- 拖动时每跨过一个 `step/2` 边界才换日；文字只在 `i` 变化时更新，transform 每帧更新。
- 30 天不画基础数据点（沿用现状），只画选中的那一颗点。

### 3.5 判定 4：7 天的命中

- 与 30 天同一公式、同一最近邻规则；有效命中半径就是半步长：
  - 390：`56.9 / 2 ≈ 28.4px`
  - 360：`52.0 / 2 ≈ 26.0px`
- 横向无死区：任意 x 都会落到最近的一天；纵向整块 92px 都可点（不要求点在折线上）。
- 7 天原有 `r=2.6` 的点保留；交互点 `r=3.2` 叠在上面，视觉上略大一圈。
- 点击不要求落在点的 28px 圆内；落在两天中间时按最近的一天处理，避免「点了没反应」。

### 3.6 判定 5：拖到图外

- 横向拖出舞台：`px` 夹到 `[0, rect.width]`，索引自然停在 0 或 n-1，气泡停在左/右边缘，尾巴仍指触点；手指退回舞台后立即恢复跟随。
- 纵向拖出舞台：气泡 y 始终由命中日的 `pts[i][1]` 决定，不跟手指上下跑；只有顶部放不下时才翻到点下方。
- 松手在图外：与图内一致，预览态淡出，不产生选中。
- 纵向滚动开始（浏览器接管）→ `pointercancel`：结束预览；若已进入 `scrub`，旧选中已在进入时放弃，不恢复。
- 不做「拖出后停止更新」：停止会让手指还在动、气泡却冻住，用户会以为卡死；夹端点更符合时间轴语义。

### 3.7 事件、捕获与清理

**挂载点**

- `pointerdown` / `pointermove` / `pointerup` / `pointercancel` 全部绑在**静态的 `#trend`** 上，`bindTrendScrub()` 在启动时调用一次。
- `renderStats()` 只替换 `#trend.innerHTML`，不替换 `#trend` 节点本身，因此监听不会悬挂；**不要把监听绑到每次重建的 `#trendSel` / `#trendGuide` / `#trendDot` 上**。
- 若实现选择在 `renderStats()` 内绑定，必须先 `removeEventListener` 上一次的处理器，且保证同一函数引用；本 spec 推荐并默认「只绑一次」。
- `document` 上绑一次 `click`（capture）用于「点别处收起」：`trendSel != null && !$("trendBox").contains(e.target)` → `clearTrendSelection()`。用 `click` 而不是 `pointerdown`，避免页面滚动把选中清掉。
- `window` 上绑一次 `resize`：有选中时 `placeTrendBubble(trendSel, 数据点 x)` 重新吸附；拖动中则取消预览（`resetTrendScrub()`）。
- `window` 上绑一次 `blur`：只在 `trendPress` 存在时结束本次按下；拖动中撤气泡，已钉住的选中保留。

**`setPointerCapture`**

- `pointerdown` 时 `try { svg.setPointerCapture(e.pointerId) } catch (e) {}`；这样手指移出 SVG 仍能收到 `pointermove` / `pointerup`。
- `pointerup` / `pointercancel` 中 `try { svg.releasePointerCapture(id) } catch (e) {}`；释放后可能触发 `lostpointercapture`，处理器必须幂等。
- `lostpointercapture`：若当前仍在 `scrub`，结束预览；若在 `armed`，回到 `idle`；不清除已有选中（除非已进入 `scrub`）。

**`touch-action`**

- `.chartbox { touch-action: pan-y; }` —— 纵向由浏览器滚动，横向留给指针事件；**不要写 `none`**，否则图内纵向滚动会被吃掉。
- `.hit { fill:transparent; pointer-events:all; }`：透明填充也必须参与命中，不依赖浏览器对 `visiblePainted` 的默认判断。
- `.chartbox { user-select:none; -webkit-user-select:none; }`，避免长按选中文字。
- 不在 `pointermove` 里 `preventDefault()`；横向的接管由 `touch-action` 完成，纵向滚动由浏览器完成。

**清理表**

| 时机 | 动作 |
|---|---|
| `renderStats()` 开头 | `resetTrendScrub()`：取消按下状态、`trendSel=null`、隐藏气泡与交互层；随后重建 SVG |
| 切 7/30 天 | 触发 `renderStats()`，同上；旧索引绝不跨档复用 |
| 切 tab 离开统计页 | `switchTab()` 中调用 `resetTrendScrub()` |
| `resetView()`（快捷方式回账本） | 调用 `resetTrendScrub()` |
| 保存 / 编辑 / 删除记录 | 既有 `renderStats()` 自动清理 |
| 窗口 `resize` | 有选中 → 重新定位；预览中 → `resetTrendScrub()` |
| `pointercancel` / `lostpointercapture` / `window blur` | 结束预览；`trendPress=null`；不清未开始的选中 |
| 点 `#trendBox` 以外 | `clearTrendSelection()` |

### 3.8 不改变的东西

- 拖动、预览、选中全过程都**不写** `#avgVal`、`#avgCap`、`#avgSub`、`#stCount`、`#stMax`、`#stStreak`、`#stCats`。
- 不调用 `save()`、不写 `S`、不调用 `renderStats()`（清理路径除外）、不改 `statsRange`。
- 不给拖动加音效；选中点击只允许一次 `haptic(4)`（不发声），拖动跨日不震动。
- 不新增「已选中」提示文字、toast 或图例。

---

## 4. 文案

逐字定稿，气泡内只有这三种形态：

| 情况 | 最终文案 | 说明 |
|---|---|---|
| 有支出 | `12月4日 · ¥128.40` | 日期用现有 `dayName` 格式 `M月D日`，不补零、不带年份；金额用现有 `money()`，保留 2 位小数、千分位逗号、前缀 `¥` |
| 当日支出为 0（无支出记录） | `12月4日 · 无记录` | **不显示 `¥0.00`**；即使当天只有收入或存钱，也按「无支出记录」处理，因为折线只统计支出 |
| 分隔符 | `·` | U+00B7，两侧各一个空格（DOM 里是独立 `.s` span + 6px flex gap） |

- 金额为支出合计，永远非负；不存在负号位置问题。
- 不新增「暂无数据」「0 笔」「点击查看」等文案；原有页面文案全部不变。
- 日期跨年时仍只写 `12月31日` / `1月1日`，与 `#avgSub` 的既有 `M月D日` 口径一致。

---

## 5. 视觉

只引用 `app/assets/index.html` 现有 token：

`--bg` `--bg-elev2` `--bg-elev3` `--label` `--label2` `--label3` `--sep` `--hairline` `--green` `--blue` `--pink` `--serif` `--sans` `--spring`

**气泡：选 `--bg-elev2` 底 + `--label` 字**

- 理由：纸面下是比页面略深一档的纸片，墨夜下是略亮一档的墨片；两套都靠 `--sep` 1px 边框勾边，既不像 toast 那样用整块反白抢走视线，也不会在深色里出现「亮底浅边」的怪边。
- 浅色：`--bg-elev2` 纸片 + `--label` 墨字 + `--sep` 细边，日期 `--label2`；深色同理反转，日期仍 `--label2`。实测正文对比度 14.5:1（浅）/ 14.6:1（深），日期 6.0:1 / 8.4:1，两者都高于小字号 4.5:1 的门槛。
- 0 圆角、0 阴影、1px `--sep` 边框；无半透明、无模糊、无渐变。
- 预览态边框 `--sep`；选中态边框改 `--label3`，作为「钉住」的微弱提示，不改变气泡尺寸。
- 内边距 `5px 8px 6px`，元素间距 `6px`，行高 1；金额 `--serif` 15px tabular-nums；日期 9px `--sans` `.08em`；分隔点 `--label3`。
- 「无记录」用 `--sans` 10px `--label2`，不加引号、不加图标。

**竖线与点**

- 竖线：`x=pts[i][0]`，`y1=14`，`y2=116`，1px `--label3`，`vector-effect:non-scaling-stroke`。
  - 预览：`stroke-dasharray:2 3`，`opacity:.45`，空心点。
  - 选中：实线，`opacity:.55`，实心点。
- 选中点：`r=3.2`，`vector-effect:non-scaling-stroke`。SVG 用 `preserveAspectRatio="none"`，屏幕上的点会像既有 7 天点一样略呈椭圆；新点不做单独补偿，保持与旧点形状一致。
  - 预览：`fill:var(--bg)`、`stroke:var(--green)` 1.4px（空心）。
  - 选中：`fill:var(--green)`、`stroke:var(--bg)` 1.2px（实心，用底色描边从折线上分离）。
- 尾巴：1px × 6px `--label3`，向上或向下，始终在气泡边缘与触点之间。

**保持不变**

- 折线 `--green` 1.6px、面积 7% `--green`、网格 `--sep` `2 4` 虚线、7 天基础点 `r=2.6` 全部不重画、不改宽。
- 图表高度 92px、`viewBox="0 0 320 132"`、`preserveAspectRatio="none"`、`#trendX` 三刻度与 9px `--label3` 文案不变。
- 不新增任何十六进制色值；不新增圆角 token。

**动效**

| 变化 | 时长 / 曲线 |
|---|---|
| 气泡出现 / 消失（opacity） | 160ms `--spring` |
| 选中吸附（transform，仅从已钉住的一天换到另一天，或 resize 重定位；加 `.trend-bubble.snap`） | 240ms `--spring` |
| 拖动中的 transform | **无过渡**，直接写 `translate3d` |
| 竖线 / 点的出现、消失 | 160ms opacity；十字定位本身不加过渡 |

不缩放、不上浮、不做逐帧动画；拖动中不触发 `renderStats()`。

---

## 6. 空态 / 异常 / 边缘

- **零数据（7 天或 30 天全为 0）**：折线贴底（既有行为），气泡仍可拖、可点；每天显示 `M月D日 · 无记录`；日均 `¥0.00` 等汇总保持既有逻辑，不出现报错/空图占位。
- **当天只有收入或存钱**：该日支出合计为 0 → 气泡「无记录」；不把收入/存钱算进气泡，也不改折线。
- **最高点贴顶**：`py≈9.8`，上方放不下，气泡翻到点下方（`top≈15.8`），完整落在 92px 内；竖线穿过气泡后方，不裁切。
- **最低点贴底**：`py≈80.8`，气泡在上方（`top≈46.8`），底部不越界。
- **贴左 / 贴右**：
  - 390：左端 `px≈4.4`，`left=0`，尾巴 `tailX≈4.4`；右端 `px≈345.6`，`left≈227.8`，尾巴在气泡右缘内。
  - 360：左端 `px=0`（指针在 SVG 左缘被夹紧，`x_view=0`），`left=0`；右端 `px=320`，`left≈197.8`；均不越界。
  - 边界以 `bubble.getBoundingClientRect().width` 实测为准，不写死 122.2；不要用取整的 `offsetWidth`（右缘会越界约 0.2px）。
- **超大金额**：气泡不换行、不省略、不截断；宽度随 `money()` 增长并仍按 `left` 夹紧。`¥9,999,999.99` 在 320 宽舞台内仍有余量；导入的极端位数若使 `bw > stageW`，`left` 取 0 并允许气泡撑满舞台宽度（不裁字），这是唯一允许的退化。
- **360 宽**：`#trendBox` 宽 320，字号、内边距、气泡尺寸都不缩放；横向文档宽度不得增加（`document.documentElement.scrollWidth === 360` 或视口宽）。
- **跨年 30 天**：日期仍 `M月D日`；`#trendX` 首/中/末刻度保持既有 `M/D`。不因跨年加年份。
- **快速拖动 / 反向拖动**：每帧更新 transform，索引可能连续跳多格；文字只显示当前索引，不补间、不排队。
- **手指停在两点之间**：30 天显示最近的一天；不显示平均值、不显示区间。
- **纵向手势**：`touch-action:pan-y`；页面滚动时收到 `pointercancel`，或收起时补发 `pointerup`，都按「未进入横向拖动 → 不选中」处理；气泡立即撤，已有选中不受影响。
- **多点触控**：只处理 `isPrimary`；第二根手指忽略，不切换日期。
- **鼠标**：仅左键；右键/中键不启动。
- **`setPointerCapture` 不可用**：包在 try/catch 内；拖出 SVG 会提前收到 `pointerup` 或停止更新，但不报错、不留下气泡。
- **切主题**：选中态保留，气泡/竖线/点通过 token 自动换色，不重新计算数据。
- **窗口旋转 / 尺寸变化**：有选中 → 先加 `.snap`，再按新 `rect` 重新吸附（240ms）；预览中 → 取消预览。`.snap` 只允许存在于「已钉住」状态，拖动预览不得带过渡。
- **统计页不可见时触发重绘**：`renderStats()` 的 `resetTrendScrub()` 幂等，不访问隐藏元素的尺寸，不抛错。
- **日期翻转（跨天）**：本轮不新增自动重绘；若既有路径触发 `renderStats()`，选中按第 3.7 节清空，不保留旧索引。

---

## 7. 验收标准

实现完成后逐条可判真假：

1. `#p-stats` 内存在 `#trendBox`、`#trendBubble`、`#trendBubbleDate`、`#trendBubbleVal`、`#trendBubbleTail`；`#trend` 仍为 `viewBox="0 0 320 132" preserveAspectRatio="none"`，CSS 高 92px。
2. `renderStats()` 生成的 `#trend` 子节点顺序为：`.hit` → 3×`.grid` → `.area` → `.line` →（7 天）7 个基础点 → `#trendSel`；`#trendSel` 默认不可见。
3. 30 天、390 宽：`pointerdown` 在绘图区左端（`rect.left+4.4`）→ 索引 0；在 `rect.left+4.4+11.767×0.49` → 索引 0；在 `+11.767×0.51` → 索引 1；在 `+11.767×1.51` → 索引 2；最右端 → 索引 29。
4. 7 天、390 宽：点第 4 个点（`i=4`）中心 → 气泡日期为 `12月2日`、金额为 `¥128.40`；点两天正中间 → 取较近的一天，不出现空响应。
5. 在无支出日（如 7 天档的 `11月28日`）点击 → 气泡文字严格为 `11月28日 · 无记录`，页面任何位置不出现该日的 `¥0.00`。
6. 拖动全程记录 `#avgVal`、`#avgCap`、`#stCount`、`#stMax`、`#stStreak`、`#stCats` 的 `textContent`/`innerHTML`：拖动前后完全一致。
7. 拖动中松手：`#trendBubble` 不再有 `.on`，`#trendSel` 不再有 `.on`；1 秒后仍无选中（无 `.pinned`），不存在「松手变选中」。
7a. 先点击某天钉住，再横向拖动：进入拖动的那一帧，`#trendSel` 的 `.on` 立即移除；松手后 `#trendBubble` 与 `#trendSel` 都无 `.on`。
8. 点击选中后：气泡有 `.on.pinned`，竖线实线，点为实心；等待 1 秒仍保持；点 `#trendBox` 以外任意位置后，气泡与交互层在 160ms 内淡出，`trendSel === null`。
9. 选中状态下切「近 7 天 / 近 30 天」、切 tab、保存一笔记录，三种情况都立即清空选中，再回到统计页不恢复旧索引。
10. 在图上纵向拖动（`dy > dx`）：页面 `scrollTop` 发生变化，气泡没有出现，`trendSel` 不变；横向拖动时页面不滚动。
11. 拖到图外：左/右分别停在索引 0 / n-1；气泡 `getBoundingClientRect()` 的左/右边界不超出 `#trendBox` 的左/右边界（误差 ≤0.5px）；尾巴的 `left` 落在 `[1, bw-2]` 内。
12. 最高点日：气泡 `top ≥ 0` 且 `bottom ≤ #trendBox` 的 `top + 92`（误差 ≤0.5px）；此时气泡在点下方，尾巴向上。
13. 390 与 360 两档：`document.documentElement.scrollWidth ≤ 视口宽`；图表宽分别为 350 / 320；气泡左右不越界。
14. 深/浅两套：气泡底色分别为 `--bg-elev2`、文字 `--label`、边框 `--sep`；竖线 `--label3`、选中点 `--green`；`app/assets/index.html` 不出现新增的十六进制色值（grep `#[0-9A-Fa-f]{3,8}` 的结果与改动前一致）。
15. `#trendX` 仍恰好 3 个 `span`，文案格式不变；`.stats-row` 三格、`#stCats` 内容不变。
16. 连续切换 tab 10 次后，拖动一次仍只触发一组回调（无重复气泡、无跳动），证明监听只绑一次。
17. `node --check app/assets/app.js` 退出码 0；`build.ps1` 成功产出 APK；`AndroidManifest.xml` 的 `versionCode=40`、`versionName=0.39`；`S` / `save()` / `localStorage` 键 / `I` 表 / 导入导出均无改动。
18. 深色与浅色各截一张「选中态」和「拖动预览」图；360 宽各一张；截图里不出现本机路径、账号或设备信息。

---

## 8. 影响面（实现接缝）

### 8.1 要改的文件

| 文件 | 改动 |
|---|---|
| `app/assets/index.html` | `.chartbox` 加 `id="trendBox"`、`position:relative`、`touch-action:pan-y`；加气泡节点与样式；`#trend` 内新增 `.hit` / `#trendSel`（由 JS 生成）；不改 `#trendX`、`.stats-row`、`#stCats` |
| `app/assets/app.js` | 统计段新增交互函数与模块级几何缓存；`renderStats()` 末尾写入 `statsDays/statsPts/statsN`；`renderStats()` 开头与 `switchTab` / `resetView` 调清理；初始化调用 `bindTrendScrub()` |
| `app/AndroidManifest.xml` | 版本号：`versionCode` 39 → **40**，`versionName` 0.38.1 → **0.39**（用户已同意；只改这两处，不动包名） |

不新增其他登录点、不新增文件、不新增构建步骤。

### 8.2 `index.html` 节点与样式

- 新增 id：`trendBox`、`trendBubble`、`trendBubbleDate`、`trendBubbleVal`、`trendBubbleTail`；SVG 内部 id：`trendSel`、`trendGuide`、`trendDot`。
- 新增 class：`.trend-bubble`、`.trend-bubble .d`、`.trend-bubble .s`、`.trend-bubble .v`、`.trend-bubble .v.void`、`.trend-bubble .tail`、`.trend-bubble.tail-up`、`.trend-bubble.pinned`、`.trend-bubble.snap`；SVG 内 `.hit`、`.guide.preview`、`.guide.pinned`、`.seldot.preview`、`.seldot.pinned`。
- 样式插入位置：现有 `.chartbox` 规则（`app/assets/index.html` 第 281 行附近）之后；不改任何已有选择器。
- 气泡是 `#trendBox` 的绝对定位子节点，不参与文档流；`.chartbox` 的 12px 上边距和 SVG 的 92px 高度不变。

### 8.3 `app.js` 函数签名与复用

模块级（统计段顶层，靠近 `var statsRange = 30;`）：

```js
var statsDays = [];      // 复用 renderStats 的 days: [{ d: Date, v: number }]
var statsPts  = [];      // 复用 renderStats 的 pts:  [[xView, yView], ...]
var statsN    = 30;      // 复用 renderStats 的 n
var trendSel  = null;    // 选中索引；null = 未选中
var trendPress = null;   // { id, x0, y0, scrubbing }
```

函数（全部只读 `statsDays/statsPts/statsN`，**不重新累加 `S.ledger`**）：

```js
function bindTrendScrub()                       // 启动时一次：pointer* / document click / resize
function trendRect()                            // return $("trend").getBoundingClientRect()
function trendHitTest(clientX)                  // -> 0..statsN-1；第 3.4 节公式
function showTrendBubble(i, mode, pointerX)     // mode: "preview" | "pinned"；写文字 + 定位
function placeTrendBubble(i, pointerX)          // 第 3.3 节坐标/夹紧；纯 DOM
function hideTrendBubble()                      // 气泡 .on 移除；#trendSel .on 移除
function selectTrendDay(i)                      // trendSel = i；show(... "pinned")；haptic(4)
function clearTrendSelection()                  // trendSel = null；hideTrendBubble()
function resetTrendScrub()                      // trendPress = null；释放捕获；clearTrendSelection()
```

- `showTrendBubble` 读取 `statsDays[i].v`：`v > 0 ? money(v) : "无记录"`；不调用 `renderStats()`，不写汇总节点。
- `placeTrendBubble` 读取 `statsPts[i]`；`sx/sy` 由 `trendRect()` 现算，不缓存跨 resize 的尺寸。
- 把 `renderStats()` 内的 `dayName` 提升为统计段顶层函数（同名同实现），气泡复用它；**不新增第二套日期格式**。
- `renderStats()` 末尾追加：

```js
statsDays = days; statsPts = pts; statsN = n;
```

并在函数开头调用 `resetTrendScrub()`；这两处是该函数唯一的新增接线。`resetTrendScrub()` / `hideTrendBubble()` 必须空值安全：初始化时 `renderStats()` 可能早于 `#trendSel` 的第一次绘制，此时节点不存在；只操作已有节点，不抛错。

### 8.4 事件接线

```js
// 绑在静态的 #trend 上，只绑一次
svg.addEventListener("pointerdown", onTrendPointerDown);
svg.addEventListener("pointermove", onTrendPointerMove);
svg.addEventListener("pointerup", onTrendPointerUp);
svg.addEventListener("pointercancel", onTrendPointerCancel);
svg.addEventListener("lostpointercapture", onTrendLostCapture);
document.addEventListener("click", onDocClickClearTrend, true);
window.addEventListener("resize", onWindowResizeTrend);
```

- `pointerdown`：只认 `isPrimary` 与鼠标左键；记录 `x0/y0`；`try { setPointerCapture(id) } catch {}`；此时不显示气泡。
- `pointermove`：未进入 `scrub` 时按第 3.2 节判定；进入后立即 `showTrendBubble(i, "preview", clientX-rect.left)`，之后每次移动更新索引与 transform；不 `preventDefault()`。
- `pointerup`：`scrub` → `hideTrendBubble()` + `trendPress=null`；`armed` → `selectTrendDay(trendHitTest(clientX))`；最后 `releasePointerCapture`。
- `pointercancel` / `lostpointercapture`：幂等结束预览；不清除未开始的选中。
- 所有 handler 用同一个 `trendPress` 状态机，防止多指/重复事件并发。

### 8.5 清理接线

- `switchTab(name)`：在 `currentTab = name` **之前**判断，若 `currentTab === "stats" && name !== "stats"`，调用 `resetTrendScrub()`。`switchTab` 本身已声明在统计段之前，函数声明提升可调用。
- `resetView()`：调用 `resetTrendScrub()`（快捷方式回账本时清空）。
- `renderStats()`：开头 `resetTrendScrub()`，覆盖切档、保存、编辑、删除、清空。
- `window resize`：`trendSel != null` → `placeTrendBubble(trendSel, statsPts[trendSel][0] * trendRect().width / 320)`；否则 `resetTrendScrub()`。
- `window blur`：只在 `trendPress` 存在时结束本次按下；拖动中撤气泡，已钉住的选中保留。
- `applyTheme()` 不改交互状态；只让 CSS token 自然换色。

### 8.6 不改的公共区

`S`、`save()`、`localStorage`、`migrateKey()`、`I`、`renderCatBars`、`streakDays`、`#stCats`、`.stats-row`、`#trendX`、7/30 分段按钮、`statsRange` 语义、导入导出、更新检查、原生桥、构建脚本均不改。

### 8.7 实现自测（pi 交回前）

1. `node --check app/assets/app.js`，退出码 0。
2. `.\build.ps1 -Version 0.39` 成功；确认 Manifest 已改 40 / 0.39。
3. 390×844 与 360×800 各跑一遍：拖动、点击、无记录、左右贴边、纵向滚动。
4. 深/浅各截「拖动中」「选中」两张；确认气泡、竖线、点颜色分别来自第 5 节 token。
5. 按第 7 节 1–18 条逐条打勾，把真实输出/截图路径贴回 orchestration 回执。

---

## 9. 交给 pi 的边界

- 可自由发挥：内部变量名（除第 2、8 节点名的 id/class/函数名外）、循环写法、是否把 pointer handler 拆小、注释措辞。
- 不可自由发挥：第 2 节 DOM 命名与顺序、第 3 节阈值/公式/状态机、第 4 节文案、第 5 节 token、第 7 节判定结果、第 8 节不改的公共区。
- 若实现中发现与本 spec 冲突（例如 WebView 的 `touch-action` 行为不支持），先发 orchestration `question`，不要自行改契约；确认后由 Codex 改 spec 再实现。

---

## 10. 设计决定（2026-12-04，Codex 补记）

### 10.1 S4 补充（2026-12-04）

- `.snap`（transform 240ms）只在「已有钉住索引、且换到另一天」时添加。首次钉住只做 160ms opacity，
  transform 直接写终值；resize 重定位同样直接写终值（不加 `.snap`）。

### 10.2 worker 待拍板点（已定）

1. **选中态气泡边框**：用 `--sep`，与预览态一致。钉住的提示只靠「实线竖线 + 实心圆点 + 气泡常驻」，不再加深边框。理由：素纸风里边框是唯一的分隔手段，两侧都加深会让气泡看起来像输入框。
2. **取消选中**：不提供「再点同一天取消」。取消入口仍是「点别处 / 切档位 / 离开统计页」。理由：与账本页柱状图的点选语义一致，少一个隐藏手势。
3. **版本号**：`versionCode 40` / `versionName 0.39`，用户已同意，写进 Manifest 是 S2 的一部分。
