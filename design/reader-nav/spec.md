# reader-nav · 底部导航 4 格 → 5 格（书架）

> 版本基线：0.39.1（`versionCode 41` / `versionName 0.39.1`）。本 feature 属于「阅读器」，
> **本轮只出设计，不写生产代码**；版本号不在本轮改动（`AGENTS.md` §2.5）。
> 父契约：`docs/agent/split/20261214-reader.md`（本 spec 是其中的 **A 块**，由协调者负责）。
> 预览：`design/reader-nav/mock/nav-5.html`（可交互：可横拖、可点、可切深浅、可切 360/390）。

## 0. 硬约束（先读）

1. 基准视口 390×844；360 宽不得横向滚动、不得裁切。
2. 深浅双份：素纸为默认，墨夜由既有 `html[data-scheme="dark"]` 驱动；**不新增任何十六进制色值**。
3. 动效 160–320ms，曲线 `--spring`；**本 feature 不改任何动效数值**（240ms 两段式胶囊原样保留）。
4. 不新增依赖：不加字体、不加图标库、不加框架。
5. 素纸风：无圆角、无投影；**胶囊是唯一破例**（`.wheel-blob` 的 `border-radius:19px`），本轮不动它。
6. 不动 `S` / `save()` / `lilcount.*` 键 / `migrateKey()` / 导入导出结构 / `I` 图标表（只**新增**一个键）。
7. **不改 `versionCode` / `versionName` / `package`**。
8. 本 spec 只动「导航的格数与几何」，**不动**任何手势逻辑（拖动阈值、纵向交还、90ms 限流、甩动、pointerId 判定、
   `heldPtr` / `warmNext` / `cancelDrag` 全部原样）。0.39 在这块连续打回 6 轮（r1–r7），本轮的唯一目标是**把 `/4` 换成按项数算**，
   任何手势语义变更都属越界。

## 1. 入口与页面

| 项 | 内容 |
|---|---|
| 入口 | 底部常驻导航带（`.tabbar > .wheel#tabWheel`），由 4 格变 5 格 |
| 新增格 | 第 5 格 `data-tab="shelf"`，文案「书架」，位于最右（`me` 之后） |
| 页面 | 新增 `<section class="page" id="p-shelf">`；**本 spec 不定义页内内容**（属 `design/reader-view/spec.md`） |
| 页内占位 | `#p-shelf` 本轮只放一个 `.large-title`「书架」，其余由 reader-view 补 |
| 返回键 | `window.__back()` 语义**不变**：先关弹层 → 非账本则回账本 → 否则退出。5 格后仍然只有「账本」是根 |
| 快捷方式 | `open=ledger` 冷启动仍 `resetView()` → `wheelSetIndex(0,false)`，不变 |

**为什么书架放第 5 格（最右）而不是插在中间**：中间插入会让**所有既有页的落位下标整体右移**，
`TAB_ORDER.indexOf()` / `tabIndex()` / 吸附目标全部跟着变，0.39 那 6 轮回归的每一条断言都要重写；
放最右则 index 0–3 的几何完全不变，既有四页的行为可逐条对拍。

## 2. 结构

### 2.1 `index.html`：5 条定位规则（替换第 205–208 行那 4 条）

```css
.tab[data-tab="ledger"]{left:0;width:20%}
.tab[data-tab="stats"]{left:20%;width:20%}
.tab[data-tab="fund"]{left:40%;width:20%}
.tab[data-tab="me"]{left:60%;width:20%}
.tab[data-tab="shelf"]{left:80%;width:20%}
```

- **不许**用 `flex:1` 或 `width:calc(100%/5)` 重写 `.tab` 的定位：`.tab` 是 `position:absolute`，
  现有 JS 的 `cellOf()` 用 `host.clientWidth / N` 算格子宽，CSS 必须与之**同源**（都按等分）。
  两边只要有一边不是 20%，胶囊就会与文字错位。

### 2.2 `index.html`：新增第 5 个按钮（紧跟 `#tabWheel` 里现有第 4 个 `<button class="tab" data-tab="me">`）

```html
<button class="tab" data-tab="shelf" type="button" role="tab" aria-label="书架" aria-selected="false" aria-current="false">
  <span class="tab-ico">
    <svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M5 4.5h4v15H5z"/><path d="M10.5 4.5h3.5v15h-3.5z"/><path d="M16 5.2l3.4.9-3 14.1-3.4-.9z"/></svg>
  </span>
  <span class="tab-txt">书架</span>
</button>
```

- 图标是**三本竖书**的线性 24 网格：两条直立 + 一本斜靠，与既有 `stroke-width:1.8` / `round` 端点一致。
- **图标 SVG 直接写在 `index.html` 的 tab 里，不进 `app.js` 的 `I` 表**——现有 4 个 tab 的 SVG 也都在 `index.html`，
  保持同一处来源，避免两套图标表。

### 2.3 `index.html`：新增页面容器（放在 `#p-me` 之后、`</main>` 之前）

```html
<section class="page" id="p-shelf">
  <div class="large-title">书架</div>
</section>
```

### 2.4 `app.js`：三处字面量改动 + 一处新增（**不加任何新函数**）

| 位置（现 0.39.1 行号） | 现在 | 改为 |
|---|---|---|
| `:287` `TAB_ORDER` | `["ledger","stats","fund","me"]` | `["ledger","stats","fund","me","shelf"]` |
| `:288` `pages` | `{ledger,stats,fund,me}` | 追加 `shelf: $("p-shelf")` |
| `:360` `cellOf()` | `.../ 4` | `.../ items.length` |
| `:403` `place()` | `var cell = W / 4;` | `var cell = W / items.length;` |

- `applyTab()` 里**新增一行** `if (name === "shelf") renderShelf();`；`renderShelf()` 本轮是**空函数**
  （`function renderShelf() {}`），由 reader-view 的实现接手。理由：留一个确定的接线点，避免「忘了接线 → 切页不刷新」。

### 2.5 接缝

- **A（本 spec）交付**：`data-tab="shelf"` 的按钮、`#p-shelf` 容器、`TAB_ORDER` / `pages` / `cellOf()` / `place()` 的 N 化、`applyTab()` 的 `renderShelf()` 调用。
- **C（`reader-view`）接手**：`#p-shelf` 的**内部结构**与 `renderShelf()` 的**函数体**。
  C **不得**再改 `.tab` 的定位规则、`TAB_ORDER`、`pages` 的键集合、`cellOf()` / `place()`。
- 两边都不得改手势逻辑。

## 3. 交互与状态

**状态机与手势契约完全不变**（继承 `design/tab-wheel/spec-gooey-c.md` §3–§5 与 `spec-gooey-c-addendum-20261205.md`）：

| 项 | 5 格后的值 |
|---|---|
| 格数 N | 5（`items.length`，不再写死） |
| 格子宽 `cell` | 390 宽 → 78px；360 宽 → 72px |
| 胶囊宽 | `cell × 0.62` → 390 宽 48.36px；360 宽 44.64px |
| 胶囊高 / top / 圆角 | 38px / 12px / 19px，**不变** |
| 拖动阈值 / 纵向交还 | 6px / 8px，**不变** |
| 跟手比例 | `pos = start − dx / cell`，**公式不变**，cell 变小后同样距离跨的格更多（符合预期） |
| 吸附 | 两段式 90ms + 168ms = 240ms，**不变** |
| 甩动多走一格 | `|vx| > 0.45 px/ms`，**不变**；夹在 `[0, N−1]` = `[0,4]` |
| 跨格反馈 | 90ms 限流 + `audio.key()` + `haptic(6)`，**不变** |
| 键盘 ←/→ | 夹在 `[0, N−1]`，**不变** |
| 落位提交 | 只在 `land()` → `commit()` → `applyTab()`，**不变** |
| 抢页 | `__back()` / `switchTab()` / `resetView()` 先 `cancelDrag()`，**不变** |

**没有新状态变量**。`items` 本来就是 `mountTabWheel()` 从 DOM 读出来的数组，N 化之后它就是唯一真相。

## 4. 文案

| 位置 | 文案 |
|---|---|
| 第 5 格 tab 文字 | `书架` |
| 第 5 格 `aria-label` | `书架` |
| `#p-shelf` 页标题 | `书架` |
| 其余四格 | 一字不改（账本 / 统计 / 查询 / 我的） |

## 5. 视觉

**零新增 token、零新色值**。全部沿用既有：

| 用途 | token |
|---|---|
| 导航带底 | `--bar-bg` |
| 上沿细线 | `--sep` |
| 胶囊 | `--label` 墨块，选中文字反白 `--bg` |
| 未选中文字/图标 | `--label3` |
| 无 JS 时的静态选中标记 | `--label2` 1px 细线（既有 `.wheel:not(.ready)` 规则，不变） |

**Q1 结论（5 格后 360 宽可读性）**：cell 72px、胶囊 44.64px；图标 22px + 文字 11px（两个字 ≈ 22px 宽），
`gap:3px`、`padding-bottom:4px`，胶囊 38px 高容得下 22+3+11+4 = 40px 的内容高度吗？——**容不下 40，容得下 36**：
现有 4 格下内容高度同样是 40px 且被 `justify-content:center` 居中，胶囊 38px 上下各溢出 1px，
因为 `.wheel` 高 62、胶囊 top 12 → 12+38 = 50，底部留 12px，视觉上一直成立（0.39 已验收）。
5 格只改**宽度**不改高度，所以纵向不变；宽度方向 72px 装 22px 图标 + 22px 文字，**左右各余 25px**，不裁切。
360 宽下五格全部可见，`scrollWidth === clientWidth`。

## 6. 空态 / 异常 / 边缘

| 边缘 | 行为 |
|---|---|
| `#p-shelf` 为空（本轮占位） | 只显示 `.large-title`「书架」，不显示空态文案（属 reader-view） |
| 无 JS（屏蔽 `app.js`） | 5 个 tab 仍按 20% 定位静态排开；选中项由 `:not(.ready)` 的 1px 细线标记，文字不反白（不变） |
| 缺 `.wheel-blob` | 退化纯换色，不抛错（既有行为，不变） |
| 窗口 resize / 转屏 | `relayout()` → `place()` 重算 cell，**不变** |
| `prefers-reduced-motion` | 160ms 线性，**不变** |
| 5 格下最右格胶囊右缘 | `cell × (4+0.5) + w/2` = 360 宽 → `324 + 22.32 = 346.32 ≤ 360`；390 宽 → `351 + 24.18 = 375.18 ≤ 390`。不越界 |
| 5 格下最左格胶囊左缘 | `cell × 0.5 − w/2` = 360 宽 → `36 − 22.32 = 13.68 ≥ 0`。不越界 |

## 7. 验收标准（可判真假）

1. 360 / 390 两档：`#tabWheel` 内 **5** 个 `.tab` 全部可见，`scrollWidth === clientWidth`。
2. 胶囊在 index = 0..4 时：左缘 ≥ 0、右缘 ≤ `clientWidth`，误差 ≤ 0.5px。
3. 点第 5 项：`on` / `aria-selected="true"` / `#p-shelf.active` 同时切换；胶囊落位误差 ≤ 1px；**页面在落位那一刻才切**。
4. 点第 1–4 项：切页、落位、反馈与 0.39.1 逐字一致（回归护栏）。
5. 拖动 120px 后 `pointercancel`：页面不切、`.on` 不变、无新增 `audio.key()`。
6. 拖动中 `__back()`：立刻回账本，随后 `pointerup` 不再切回。
7. 纵向手势（`dy=60, dx=8`）：不切页、不产生胶囊位移。
8. 键盘 → 键连按 5 次：停在第 5 格不越界；← 键连按 5 次：停在第 1 格不越界；全程 `tones === 0`。
9. `prefers-reduced-motion` 下无拉长动画，位置仍在 320ms 内落位。
10. 点击到 `#p-*.active` 的实测值 ≤ 320ms（冷启动全新 target，按住 ≤45ms，≥20 次）。
11. **写入式验证**：把 `cellOf()` / `place()` 改回 `/ 4` 时，第 2、3 条必须**变红**（胶囊与文字错位）。
12. `git diff --numstat`：新增行 ≤ 40，删改只落在 §2.1–§2.4 点名的 4 处 CSS + 1 个 `<button>` + 1 个 `<section>` + 4 处 JS 字面量 + 1 行 `applyTab`。
13. `node --check app/assets/app.js` exit 0。
14. `index.html` 十六进制色值数量与改动前**相同**（不新增）。
15. 深浅两套下胶囊分别为 `--label` 墨块 / 反白 `--bg` 文字，切换 `html[data-scheme]` 后无需重绘 JS。
16. 无 JS 时 5 格仍可读且有静态选中标记。

## 8. 影响面

| 文件 | 位置 | 改动 |
|---|---|---|
| `app/assets/index.html` | `:205–208` 四条 `.tab[data-tab=…]` 定位规则 | 4 条改 20% × 5 条（§2.1） |
| `app/assets/index.html` | `#tabWheel` 内第 4 个 `<button class="tab">` 之后 | 新增第 5 个 `<button class="tab" data-tab="shelf">`（§2.2） |
| `app/assets/index.html` | `#p-me` 之后、`</main>` 之前 | 新增 `<section class="page" id="p-shelf">`（§2.3） |
| `app/assets/app.js` | `:287` `TAB_ORDER` | 追加 `"shelf"` |
| `app/assets/app.js` | `:288` `pages` | 追加 `shelf: $("p-shelf")` |
| `app/assets/app.js` | `:360` `cellOf()` | `/ 4` → `/ items.length` |
| `app/assets/app.js` | `:403` `place()` | `W / 4` → `W / items.length` |
| `app/assets/app.js` | `applyTab()`（约 `:308–314`） | 新增一行 `if (name === "shelf") renderShelf();` |
| `app/assets/app.js` | 任意位置 | 新增 `function renderShelf() {}` 空函数（reader-view 接手函数体） |

**明确不动**：`mountTabWheel()` 的任何手势代码、`heldPtr` / `warmAudio()` / `warmNext()` / `cancelDrag()` /
`endDrag()` / `settleTo()` / `commit()`、`S` / `save()` / `localStorage` 键 / `migrateKey()` / 导入导出 /
`I` 图标表 / `AndroidManifest.xml` / `build.ps1` / 任何 `.sheet` 弹层 / `#p-ledger` `#p-stats` `#p-fund` `#p-me` 的页内内容。

**串行约束**：`index.html` 结构与其对应 `app.js` 逻辑必须**同一个 pi 会话**改（`AGENTS.md` §4）。

## 9. 假设与未决问题

**假设**（错了就停手发消息）：
1. 假设 `items`（`mountTabWheel()` 从 DOM 读的 `.tab` 数组）就是格子数的唯一真相，`cellOf()` / `place()` 读它不会引入时序问题
   （`items` 在 `mountTabWheel()` 开头就填好，`place()` 只在其后调用）。
2. 假设第 5 格放最右，不要求插在中间（理由见 §1）。
3. 假设 `#p-shelf` 本轮只需要占位，内容由 reader-view 提供。

**未决问题**：无（Q1 已在 §5 结论；Q2 = 书架；Q3 = 返回键语义不变）。
