# ledger-week-center · 账本柱状图今日居中

> 阶段：S1 设计（Codex） · 版本：0.35 基线 · 2026-11-30
> 现象：主页「账本」在 11/30 打开时，柱状图窗口被压成 `11/24 – 11/30`，
> 今天只能落在第 7 格（最右），与既有「选中日居中」的设计意图不符。
> 根因：`app.js` 的 `ensureWindow()` 把窗口强制收在当月内（`n - WIN + 1`）。

---

## 0. 硬约束

1. 基准视口 **390×844**；同时保证 360 宽、刘海/挖孔屏下 7 格等宽且今天格水平居中。
2. 深色 + 浅色双份验收；`prefers-color-scheme` 与手动切换两种入口结果一致。
3. 动效沿用既有 `.day` 的 `opacity .2s` 过渡；不新增逐条入场动画，时长不超过 320ms。
4. 不引入新依赖、新字体、新图标库、新色值、新圆角。
5. 不改变 `#weekWrap` 的 `overflow:hidden`；不恢复横向滚动/轮播手势。
6. 只改 `app/assets/app.js` 的账本窗口逻辑；不改 `S` / `save()` / `localStorage` 键 / `I` 图标表 / Manifest / 版本号 / 包名。

---

## 1. 入口与页面

- 入口：底部「账本」tab → `#p-ledger` → `.card.hero` 内的柱状图。
- 默认模式：`ledgerMode = "day"`，`selDay = 今天`，`followToday = true`。
- 返回行为不变：`window.__back()` 仍是「关弹层 → 回账本 → 退出」。
- 不新增页面、tab、弹层或滚动容器。

---

## 2. 结构

保持现有 DOM，不新增节点：

```
#weekWrap.chart-wrap
  #weekChart.chart
    .day[data-ts] × 7          // 选中日固定第 4 格（index 3）
      .amt                     // 仅 .center 可见
      .bars
        i.bar.exp | i.bar.inc | i.bar.sav
      .x                       // 「今天」或「一…日」
      .n                       // M/D
```

- 7 格恒等宽，沿用 `.chart .day{flex:1 1 0}`。
- 选中日：`.day.center`；其余：`.day.dim`。
- 今天：额外 `.day.today`，`.x` 文案固定「今天」（`--blue`，600 字重）。
- **未来日**（如 11/30 右边的 12/1–12/3）：仍渲染 `.day.dim`，但**不写 `data-ts`**，点击不产生选中。
- `#wkRange`、`#wkPrev`、`#wkNext`、`#weekNote`、`#weekLegend` 均保留，不改 id。

---

## 3. 交互与状态

### 3.1 窗口定义

- 窗口 = **选中日 −3 天 … 选中日 +3 天**，共 7 格，允许跨月、跨年。
- 选中日恒为第 4 格（`children[3]`），不再依赖「窗口最左边是几号」的 `winStart`。
- 删除 `winStart`、`winFollow`、`ensureWindow()`；新增：
  - `addDays(d, n)`：返回本地零点的新 `Date`；
  - `weekWindow()`：返回 `{ start: addDays(selDay, -3), end: addDays(selDay, 3) }`。
- `renderWeek()` 直接按 `weekWindow()` 的 7 个日期累加 `S.ledger`，不再把范围裁到 `view` 当月。

### 3.2 点选日期

- 点任一有 `data-ts` 的 `.day` → `selectDay(date)`。
- `selectDay` 后该日移到第 4 格；若跨月，`view` 跟到该日所在月；`ledgerMode` 切到 `"day"`；hero 数字、分类、明细同步。
- 点未来日（无 `data-ts`）无效果、无音效。
- `selectDay` 内 `followToday = sameDay(selDay, new Date())`：
  - 点今天 → 仍跟随今天，跨天后自动滚到新今天；
  - 点过去日期 → 停止跟随（与现有「回到今天」语义一致）。

### 3.3 左右翻页

- `#wkPrev`：`selectDay(addDays(selDay, -7))`，不禁用。
- `#wkNext`：目标 `addDays(selDay, 7)`；若目标晚于今天，则夹到**今天**；若夹后与当前选中日相同则不动。
- `#wkNext.disabled = sameDay(selDay, today)`；选中今天时禁用。
- 翻页后窗口仍以新的 `selDay` 为中心，不出现未来选中日。

### 3.4 模式与跨天

- 「今日」分段按钮：`selDay = today`，`followToday = true`，窗口以今天居中。
- 「本月」分段按钮：`selDay = defaultDayForView()`（当前月为今天；过去月为月末），窗口同样以 `selDay` 居中。
- 月份选择器 / `mPrev` / `mNext`：沿用 `defaultDayForView()`，只删除 `winStart` 赋值。
- `catchUpToToday()` / `checkDayRollover()`：`followToday` 为真时把 `selDay` 设为新今天，窗口自动居中。

### 3.5 不做的交互

- 不恢复横向拖拽/滑动轮播。
- 不改变 `#weekWrap` 的吸顶/滚动行为。
- 不新增「未来」标签、不新增 toast。

---

## 4. 文案

逐字定稿，不出现「待定」：

| 位置 | 文案 / 格式 |
|---|---|
| `#wkRange` 同年 | `M/D – M/D`，例：`11/27 – 12/3`；短横线为 en dash `–`（U+2013），两侧各一个半角空格 |
| `#wkRange` 跨年 | `YYYY/M/D – YYYY/M/D`，例：`2025/12/29 – 2026/1/4`；月/日不补零 |
| 日期格 `.n` | `M/D`，不补零，例：`12/3` |
| 星期格 `.x` | `一` `二` `三` `四` `五` `六` `日`；今天固定 `今天` |
| 无数据日 `.amt` | `—`（U+2014），与现有空值一致 |
| `#weekNote` | 沿用现有「刻度上限 ¥X，尖角柱实际更高（最高 ¥Y）」 |

不新增其他用户可见文案。

---

## 5. 视觉

- 只引用既有 token：`--bg` `--bg-elev` `--bg-elev2` `--bg-elev3` `--label` `--label2` `--label3` `--blue` `--green` `--teal` `--radius-l` `--radius-m` `--spring`。
- 柱色不变：支出 `--blue`、收入 `--green`、存钱 `--teal`；零值柱 `--bg-elev3`。
- 今天格：`.today .x` 用 `--blue`；选中格 `.center` 的 `.amt` 可见，其余 `.amt` 透明。
- 未来日：复用 `.dim` 与零值柱，不新增灰色 token、不加虚线框。
- 7 格等宽、间距、字阶、圆角全部不变。
- **无「新增 token」节**：本需求不需要任何新色值/字体/圆角。

---

## 6. 空态 / 异常 / 边缘

- **零数据**：7 格全为零值柱（`--bg-elev3`），`.amt` 为 `—`；不显示「出错」。
- **未来日**：显示 `M/D` 与星期，零柱、`—`、`.dim`；无 `data-ts`，不可点。
- **跨年**：`#wkRange` 带年份；`.n` 仍 `M/D`。
- **月末 31 号**：窗口跨到下月 3 号，今天居中；下月 1–3 号按未来日处理。
- **月首 1 号**：窗口从上月 29/30 号开始；上月日期正常累加历史数据，可点选。
- **超大金额**：沿用 `money()` 与 `robustCap()`，`.amt` 保持 `white-space:nowrap`；不改变截断/尖角逻辑。
- **断网**：柱状图纯本地，不依赖网络；不新增 loading/error。
- **主题**：深色、浅色都验；手动切换与跟随系统结果一致；`Native.setScheme` 不变。
- **跨天**：`followToday` 为真时自动滚到新今天；为假时保持用户选中的过去日期。

---

## 7. 验收标准

以下每条都可判真假，评审逐条打勾：

1. 今天是 `11/30` 时，默认打开账本，`#weekChart` 恰好 7 个 `.day`；`11/30` 位于 `children[3]`，同时带 `.center` 与 `.today`。
2. 同一时刻 `#wkRange.textContent === "11/27 – 12/3"`。
3. `children[4..6]` 依次为 `12/1`、`12/2`、`12/3`，均 `.dim`、均无 `data-ts`；点击它们后 `selDay` 不变。
4. 点 `children[1]`（`11/28`）后：`11/28` 变为 `children[3]` 且带 `.center`；`#wkRange` 为 `11/25 – 12/1`；`#heroDate` 为 `11月28日 · 周六`；分类与明细切到 11/28 的数据。
5. 选中 `11/28` 时 `#wkNext.disabled === false`；点一次 `#wkNext` 后选中日变为 `11/30`（今天），`#wkNext.disabled === true`，不会出现未来选中日。
6. 选中 `11/30` 时点 `#wkPrev`，选中日变为 `11/23`，`#wkRange` 为 `11/20 – 11/26`。
7. 通过月份选择器进入 `2026 年 1 月`，选中 `1/1`（非未来月）：`#wkRange.textContent === "2025/12/29 – 2026/1/4"`。
8. 视口 390×844 与 360×800 下，`children[3]` 的中心 x 与 `#weekWrap` 的中心 x 偏差 ≤ 2px；7 格宽度差 ≤ 1px。
9. 深色与浅色下：`.today .x` 的颜色分别为 `#0A84FF`；未来日不抢焦点；页面无新增色值（搜索 `app/assets/index.html` 不应出现新的十六进制色值）。
10. `node --check app/assets/app.js` 退出码 0；`.\build.ps1` 成功产出 APK；`S` / `save()` / `localStorage` 键 / `I` 图标表 / `AndroidManifest.xml` 均无改动。

---

## 8. 影响面

**只改 `app/assets/app.js`**，集中在「首页柱形轮播」段（约 310–503 行）：

- 删除：`var winStart`、`var winFollow`、`ensureWindow()` 及全部赋值/调用。
- 新增：
  - `function addDays(d, n)`；
  - `function weekWindow()`。
- 改写：
  - `renderWeek()`：按 `weekWindow()` 生成 7 天；未来日不写 `data-ts`；`weekNote`/`robustCap` 逻辑不动。
  - `paintWindowNav()`：用 `weekWindow()` 生成 `#wkRange`；`#wkNext.disabled` 改为按 `selDay` 是否今天判断。
  - `selectDay(d)`：加未来日 guard；`followToday` 改为「选中今天才为 true」。
  - `wkPrev` / `wkNext` 点击处理：改为按 `selDay ± 7` 选日，`wkNext` 夹到今天。
  - `renderLedger()`、`mPrev`、`mNext`、`mpGrid` 点击、`backToday`、`segLedger` 的 `"day"` 分支：删除 `winStart` / `winFollow` 赋值。
- 不改 `app/assets/index.html`；如需选择器，复用现有 `.dim` / `.center` / `.today`，不新增 CSS。
- 不涉及持仓 / 外观 / 分享卡的重复段；不涉及 `I` 图标表。
- 接线（接缝）：`renderWeek()` 只通过 `weekWindow()` 取窗口；`selectDay()` 是唯一选中入口；`paintWindowNav()` 是唯一按钮态入口。
- 自测：`node --check app/assets/app.js`；`.\build.ps1`；模拟器 390×844 与 360×800 截图各一张（深色），另补浅色一张。

---

## 9. 交付给 pi 的边界

- 可自由发挥：内部变量名、循环写法、是否抽小函数；只要不改变第 2 节 DOM、第 4 节文案、第 7 节判定结果。
- 不可自由发挥：窗口必须恒 7 格、选中日必须第 4 格、未来日不可点、不得出现未来选中日、不得改 `S` / `save()` / `localStorage` / `I` / Manifest。
- 若实现中发现与本 spec 冲突，先发 `question`，不要自行改契约。
