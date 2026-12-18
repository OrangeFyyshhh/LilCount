# ASCII 双主题（D1）：token / 全局换肤 / 账本视觉 / 外观页

> 阶段：S1 设计（Codex） · 任务 `t-20261218-theme` · 2026-12-19
> 需求源：`PROJECT.md §12.27` A + F（默认主题 = 电子蓝/黑）；拆分与文件所有权：
> `docs/agent/split/20261218-ascii-redesign.md` D1。
> 视觉参考：OpenMotion 项目 `4f45d1bb-82df-4538-83fd-3e75a858c413`（8 屏、两套配色可切换，本地预览不入库）
> 与主工作区 `.orca-outbox/ascii-theme-req/index.html`（未入库）。**本文是 D1 的唯一实现合同**：
> 颜色 / 字体 / 圆角 / 间距 / 动效一律取自 §5 的 token 表；其它 spec 只能引用 token 名。

## 0. 硬约束

1. **基准视口 390×844**；360dp 宽不截断、不重叠；刘海/挖孔交给 `safeTop / safeBottom`（既有 insets 机制）。
2. **两套主题、同一版式**：`blue`（电子蓝/黑，**默认**）与 `amber`（琥珀橘/黑）；只换 token，不改结构。
   旧「浅色 / 深色 / 跟随系统」与 0.40 素纸色板（`#F7F4EE` / `#15140F` / serif 宋体）**全部废弃**。
3. **不做过去式配色**：页面背景统一 `T.color.bg`（近黑），删掉纸色底、纸面纹理、宋体数字与 18–24dp 大圆角。
4. **动效 160–320ms**（`T.motion.*`），曲线用 `T.motion.spring` / `T.motion.ease`；系统「移除动画」时全部时长降为 0。
5. **不引依赖、不加字体文件、不用 Compose / WebView 新页**：等宽字体用系统 `monospace` 族。
6. **账本页功能 / 结构 / 交互口径保留 `§12.22` 与 `spec-s3-ledger-parity.md`**，本轮只换配色、字体、圆角与质感。
7. **全 app 换肤只靠 token**：所有原生页面已走 `T.*`，换 `tokens.xml` + `T.kt` + `applyFont` 即全局生效；
   需要逐项点名的硬编码见 §8.1。WebView 降级路径（`flag.* = false`）**不在本轮换肤范围**。
8. **金额 / 日期格式一律不变**（`Money.format`、`yyyy-MM-dd`、`M月D日` 等沿用 `§12.22`）。

## 1. 入口与页面

- **外观**：菜单浮层 → 系统 → 外观（`SidebarPageId.APPEARANCE`，全屏页，标题「外观」）。由 D2 的菜单浮层路由，
  返回回到进入前的 tab 并重开菜单浮层（D2 负责）。**只有这一处能切主题**；设置页不放主题项。
- **默认主题**：`blue`。首装、`scheme` 缺失、旧值 `light/dark/auto`、任何未知值一律视为 `blue`（§3.2 迁移）。
- **切主题即时生效**：沿用既有「写偏好 → `UiModeManager` / `recreateForScheme()`」链路（§3.3），
  重建后保留当前 tab 与侧边栏栈（`MainActivity` 现有机制），**不新建页面、不新增导航**。
- **账本页**：底部 tab 第一项（默认落点），结构不变；视觉按 §2.5 与 §5 重绘。
- 全 app 范围：账本、智能体、菜单浮层、设置与全部全屏页、tab 栏（D2）、所有弹层 / 确认卡 / 仪表条 / 降级条 /
  空态 / Toast / 阅读器 / 分享卡 —— 全部只取 `T.*` token（自动换肤；无需逐页改代码）。

## 2. 结构

### 2.1 主题资源与切换

- `app/res/values/tokens.xml` = **blue（默认）**；`app/res/values-night/tokens.xml` = **amber**。
  `values-night` 从此只表示「amber 主题」，不再表示系统深色。
- `ui/Scheme.kt`（D1）：
  - `const val THEME_BLUE = "blue"`、`THEME_AMBER = "amber"`、`DEFAULT_THEME = "blue"`。
  - `fun normalizeTheme(raw: String?): String`：`raw == "amber"` → `"amber"`，否则 `"blue"`。
  - `fun themeNightMode(theme: String, baseUiMode: Int): Int`：清 `UI_MODE_NIGHT_MASK` 后
    `blue → UI_MODE_NIGHT_NO`、`amber → UI_MODE_NIGHT_YES`（保留其它位）。删除旧 `schemeNightMode`。
- `MainActivity.attachBaseContext`（D2 接缝）：**无条件**按 `themeNightMode` 生成 `Configuration` 上下文
  （即使 blue 也要覆盖，否则系统深色会把 blue 读成 amber）。

### 2.2 Token 对象（`ui/T.kt`）与兼容层

```
object T
├ color: bg surface surface2 surface3 line line2 sep scrim highlight glow selectedWash scanline
│         ink ink2 ink3 accent accent2 onAccent expense income save warn danger
│         cat1 cat2 cat3 cat4 cat5
│         （别名不变：paper→surface text→ink bubble→surface2 cat→ink2 diff→accent negative→danger；
│           selectedWash 是 glow 的别名 get() = glow，不新增 color 资源）
├ font:  FontToken(sizeSp, weight) 表 + family = "monospace"；新增 mono、tiny、button
├ track: section = 0.14f, label = 0.06f（letterSpacing em）
├ deco:  tag ":: " · comment "// " · chipL "[" · chipR "]" · barFull "▓" · barEmpty "░"
│        branchV "│" branchT "├" branchL "└" branchH "─" branchMark "▮"
│        dot "·" chevron "›" prompt ">" · progressCells = 10
├ radius: xs 2 · chip 4 · card 6 · sheet 8 · pill 6（兼容名，不再 999）
├ space:  xs 4 · s 8 · m 12 · l 16 · xl 24 · xxl 32（不变）
├ size:   既有项不变；新增 scanline = 3f（扫描线周期 dp）
└ motion: 既有项不变；新增 ease = SpringToken(0.32f, 0.72f, 0f, 1f)、blink = 1000L、breathe = 1600L
```

- `ui/Ui.kt` `applyFont`（见 §8.2 接缝）：字体族取 `T.font.family`；API 28+ 用
  `Typeface.create(family, token.weight, false)`，API < 28 时 `weight >= 600 ? BOLD : NORMAL`。
  数字仍 `fontFeatureSettings = "tnum"`。`T.font.mono` 与 `T.font.family` 的分工见 §5.2：
  `mono` 是可传给 `applyFont()` 的 `FontToken`（= `body` 15/400，D2/D5 引用），`family` 是字族名；
  两者不冲突，`Ui.kt` / `LedgerScreen.kt` / `TabBar.kt` 不再出现 `"sans-serif"` / `"serif"` 字族字面量。
- `ui/LedgerPaper.kt`（D1）：**不再存任何色值**，改成 `T.color` 的兼容适配层，保证 D2 落地前的
  `TabBar.kt`（仍引用 `LedgerPaper.of(context)`）能编译且已用新主题：
  `bg→bg surface2→elev2 surface3→elev3 ink→label ink2→label2 ink3→label3 sep→sep`；
  `green→income teal→save pink→danger`；`c1..c5→T.color.cat1..cat5`；`scrim→scrim`；`hairline→sep`；
  `catColor(p,name)` / `slotColor(p,slot)`：slot `0..4 → cat1..cat5`，其余 `ink3`；
  `serif()` 与 `of(c)` 保留签名但返回等宽字体 / T 映射色（新代码禁止再引用 `LedgerPaper`）。

### 2.3 全局质感层 `ui/ThemeOverlay.kt`（D1 新增）

```
object ThemeOverlay { fun install(host: FrameLayout) }   // host.foreground = ThemeOverlayDrawable(host.context)
class ThemeOverlayDrawable(context) : Drawable
  ├ 顶部单色微光：RadialGradient(center = (w/2, 0), radius = w*0.62, T.color.glow → 透明)
  └ 扫描线：1×3dp 的 BitmapShader(REPEAT)，每 3dp 一条 1dp 线，颜色 T.color.scanline
```

- 全局只装一次（`MainActivity.boot()` 的 `root`，见 §8.2）；不接收触摸、不拦截点击、不参与布局测量。
- 绘制为一次性 `drawRect`（离屏 1×3dp tile + shader），页面上不新增逐帧动画或循环。

### 2.4 外观页 `ui/pages/AppearancePage.kt`（D1）

```
AppearancePage（SidebarPage 骨架，标题「外观」）
├ SectionLabel「// THEME」                     T.font.tiny / T.color.accent / T.track.section
├ Segmented 2 项：电子蓝 / 黑 | 琥珀橘 / 黑      PageKit.segmented（圆角改 T.radius.chip）
├ 预览卡（card：T.color.surface + T.color.sep 1dp 边 + T.radius.card）
│   ├ 「:: 预览」                             T.font.tiny / T.color.accent
│   ├ 「今天花了」                              T.font.caption / T.color.ink3
│   ├ 「¥128.00」                              T.font.num / T.color.ink / tnum
│   └ 主按钮「主按钮」                          T.color.accent 底 + T.color.onAccent 字 + T.radius.chip
└ 说明行「主题立即生效，重启保持」+ 既有行「字体大小只在阅读器内生效」  T.font.caption / T.color.ink3
```

- 删掉「跟随系统 / 浅色 / 深色」三项分段、旧 `applyScheme` 的 light/dark/auto 映射；保留页面骨架与错误/空态。
- 选中态：`blue` 选中第 0 项，`amber` 选中第 1 项；`segmented` 的选中底用 `T.color.accent` + 字 `T.color.onAccent`，
  未选中 `T.color.surface2` + 字 `T.color.ink2`（PageKit 内改一次，全 app 分段一致）。

### 2.5 账本页 `ui/LedgerScreen.kt`（D1：只改视觉）

结构 / 状态 / 手势 / 文案口径一律沿用 `spec-s3-ledger-parity.md`（hero-top、seg、monthNav、heroDate、backToday、
heroBig、delta、hero-strip 三格、netHint、wk-nav、5 日柱窗、legend、card-action「＋ 记一笔 ›」、分类构成条与分类行、
listhead、按日分组明细、ledgerHint、编辑器 / 月份 / 详情 / 确认 4 个弹层）。逐项视觉映射：

- **顶栏让位清理（D1）**：删除 `LedgerScreen.kt:126` 附近 `applyMetrics()` 里为旧顶栏 `≡` 让位的 `lead` 计算与
  `UiFlags.sidebar` 分支，`heroTop.setPadding(0, safeTop + T.space.s, 0, 0)`（`pageBody` 左右 20dp 不变，
  `minHeight = safeTop + T.space.s + T.size.touch` 保留）。D2 已删顶栏 `≡`，账本顶行不再左侧缩进、与正文左边对齐；
  侧边栏入口改走 D2 的菜单浮层，不影响账本逻辑。

| 区域 | 视觉（全取 §5 token） |
|---|---|
| 页面底 | `T.color.bg`；微光 + 扫描线由 `ThemeOverlay` 全局提供 |
| seg 今日/本月 | `T.font.caption`；on = `T.color.accent` + 2dp `T.color.accent` 下划线（`T.radius.xs`）；off = `T.color.ink3` |
| monthNav / heroDate | 箭头 `T.color.ink2`（禁用 alpha .25）；月份 `T.font.body` / `T.color.ink2`；日期 `T.font.micro` / `T.color.ink3` |
| 回到今天 | 方括号芯片 `[ 回到今天 ]`：`T.color.accent` 字、1dp `T.color.line` 边、`T.radius.chip`、`T.font.micro` |
| 支出小标 | `:: {label}`（`T.deco.tag` + `Summary.label`）：`T.font.tiny` / `T.color.accent` / `T.track.section` |
| heroBig | `T.font.display`（超长降 `T.font.amountLong`）/ `T.color.accent` + `T.color.glow` 文字微光（`setShadowLayer`，半径 `T.space.s`）；`¥` 用 `T.font.body` / `T.color.ink3` |
| delta / netHint | `T.font.micro` / `T.color.ink3`，强调段 `T.color.ink2`；netHint 用 `T.font.tiny` |
| hero-strip | 上/下 1dp `T.color.sep`；k `T.font.tiny` / `T.color.ink3` / `T.track.label`；v `T.font.num`；收入 `income`、存钱 `save`、结余 `ink`（负 → `danger`） |
| wk-nav + 柱窗 | 虚线基线 `T.color.sep`；支出柱 `T.color.expense`（今天 `accent`，6dp 宽；其余 5dp）、收入柱 `T.color.income`（alpha 55%）、存钱柱 `T.color.save`；0 值 2dp 基线 alpha 50% `ink3`；超 cap 尖角同色；中心金额 `T.font.caption`（支出 `ink2` / 收入 `income` / 存钱 `save`）；周X `T.font.micro`（中心 `ink` / 其余 `ink3`）；`M/D` `T.font.tiny` / `T.color.ink3` |
| legend | 16×1dp 色条：`expense` / `income` / `save` + `T.font.micro` / `T.color.ink3` 文案（支出 / 收入 / 存钱） |
| 记一笔行 | 上/下 1dp `T.color.sep`；`＋` 与文字 `T.color.ink`（`T.font.body`）；`›` `T.color.ink3`；按压底 `T.color.surface3` |
| 分类区标题 | `:: {catTitle}`：`T.font.tiny` / `T.color.accent` / `T.track.section` |
| 分类构成条 | 5dp 高；分类色 `cat1..cat5`（未知 → `ink3`）；段间 2dp `T.color.bg` 缝；`T.radius.xs` |
| 分类行 | 6dp 圆点分类色；名称 `T.font.caption` / `T.color.ink2`；轨 → 字符进度条 `▓░`（`T.deco.progressCells=10`，`T.font.micro`，满格分类色 / 空格 `T.color.surface3`）；金额 `T.font.body` / `T.color.ink` / tnum；占比 `T.font.micro` / `T.color.ink3` |
| listhead | `// 最近` + 右侧「今日 N 笔 / 本月 N 笔」：`T.font.micro` / `T.color.ink3` |
| 日分组头 | `T.font.micro` / `T.color.ink3`，底 1dp `T.color.sep` |
| 明细行 | 时间 38dp `T.font.micro` / `T.color.ink3`；备注 `T.font.body` / `T.color.ink`；分类 → 方括号芯片 `[分类]`（`T.font.tiny` / `T.color.accent` / 1dp `T.color.line2` 边 / `T.radius.chip`），`· 存入` / `· 收入` 保留 `T.font.micro` / `T.color.ink3`；金额 `T.font.body` / tnum，支出 `expense`、收入 `income`、存钱 `save`、异常 `ink3`；行间 1dp `T.color.sep`；按压 `T.color.surface3` |
| 空行 / ledgerHint | `T.font.caption` / `T.font.micro`，`T.color.ink3`（文案不变） |
| 弹层外壳（④个） | 遮罩 `T.color.scrim`；面板 `T.color.surface` + 顶 1dp `T.color.line` + 上圆角 `T.radius.sheet`；grabber 34×3 `T.color.line`（`T.radius.xs`）；标题 `T.font.title` / `T.color.ink`（等宽、非 serif）；副行 `T.font.micro` / `T.color.ink3` |
| 编辑器 | kind 分段同 seg；金额输入 `T.font.amountInput` / `T.color.ink`、`¥` `T.color.ink3`；分类 chips = 方括号芯片（未选 `ink2` + `line2` 边，选中 `accent` 底 + `onAccent` 字）；备注/日期输入 `T.color.surface2` + 1dp `T.color.sep` + `T.radius.chip`，42dp 高；保存/记收入/存入 = `accent` 底 + `onAccent` 字 + `T.font.button` + `T.radius.chip`，48dp 高；错误行 `T.color.danger` / `T.font.caption`；删除 ghost = `T.color.danger` 字 + `T.color.sep` 边 |
| 月份选择 | 年行同 monthNav；4×3 格 44dp：`T.color.surface2` 底 + `T.radius.chip`；选中 `T.color.accent` 底 + `onAccent` 字；未来月 alpha .25；关闭 `T.color.surface2` 次按钮 |
| 详情 / 删除确认 | 主按钮「编辑」`accent`；「删除」确认主按钮 `T.color.danger` 底 + `T.color.bg` 字；次按钮 `surface2` + `sep` 边；ghost 同上 |

## 3. 交互与状态

### 3.1 外观页

| 元素 | 状态 / 行为 |
|---|---|
| 分段「电子蓝 / 黑」「琥珀橘 / 黑」 | 当前主题对应项为选中态；点击未选中项立即走 §3.3 |
| 写偏好失败 | toast「设置写不进去」，**不**改变选中项、不切主题 |
| 读取快照失败 | 页面既有错误态「外观设置读不出来」+「重试」（不变） |
| `UiModeManager` 抛异常 | 偏好已落盘；toast「下次启动生效」（不变） |

### 3.2 旧偏好迁移（幂等，只迁到 blue）

- `normalizeTheme(raw)`：`light / dark / auto / "" / null / 其它 → blue`；只有 `"amber"` 保持 `amber`。
- 迁移点（三处读同一规则，写回 `lilcount.ui` 的 `scheme` 与数据层 `prefs.scheme`）：
  1. `MainActivity.attachBaseContext`（D2）：`raw = lilcount.ui.getString("scheme", "blue")`；`theme = normalizeTheme(raw)`；若 `raw != theme` 写回 `theme`；按 `themeNightMode(theme, …)` 建上下文。
  2. `MainActivity.mirrorLegacyScheme`（D2）：`lilcount.ui` 无 `scheme` 时，从快照 `prefs.scheme` 读值 → `normalizeTheme` → 写入 `lilcount.ui`；night 位需要时 `recreateForScheme()`。**不改 DB 里的旧值、不删键**（`S2ReconcileTest` 的 `"dark"` 断言保持成立）。
  3. `AppearancePage.load`（D1）：`raw = pref(snap,"scheme","blue")`；`theme = normalizeTheme(raw)`；若 `raw != theme` 写回 `writePrefs({"scheme": theme})` 与 `lilcount.ui`（写失败只记日志，不打断展示）。
- 幂等：旧值 `dark` → 首次读归一化为 `blue` 并写回；第二次读 `raw == "blue"` → 不再写。

### 3.3 切主题链路（即时生效 + 重启保持）

1. 写偏好：`writePrefs({"scheme": theme})`（数据层）+ `lilcount.ui` 的 `scheme`。
2. API 31+：`UiModeManager.setApplicationNightMode(blue → MODE_NIGHT_NO, amber → MODE_NIGHT_YES)`；
   API < 31 跳过。
3. `curMode = cfg.uiMode & UI_MODE_NIGHT_MASK`，`target = themeNightMode(theme, cfg.uiMode) & MASK`；
   API < 31 或 `curMode == target` → `MainActivity.recreateForScheme()`；否则等 `onConfigurationChanged` 重建（沿用现有）。
4. 重建：资源切到 `values/`（blue）或 `values-night/`（amber）；当前 tab / 侧边栏栈由 `onSaveInstanceState` 保留。
5. 重启：`attachBaseContext` 读 `lilcount.ui.scheme` → 得到同一主题。
- 系统深色/浅色切换不应改变所选主题：blue/amber 的 `Configuration` 均被强制为对应 night 位（`onConfigurationChanged` 后
  重新 `attachBaseContext` 仍回到所选主题）。

### 3.4 其它

- 账本页全部点击 / 滚动 / 弹层 / 返回逻辑**不改**（`spec-s3-ledger-parity.md §4`）。
- `ThemeOverlayDrawable` 不消费触摸；弹层 / 确认卡之上的点击目标不变。
- 系统「移除动画」：`Context.motionDuration()` 返回 0，动效直接到位，状态机不变。
- 切主题时若账本弹层打开：`recreate` 后弹层关闭（现有行为），数据与选中日/模式由既有状态恢复逻辑处理。

## 4. 文案（定稿）

| 位置 | 文案 |
|---|---|
| 外观页标题 | `外观`（沿用 `SidebarPageId.APPEARANCE.title`） |
| 外观页小节标 | `// THEME` |
| 外观页分段（顺序固定） | `电子蓝 / 黑`、`琥珀橘 / 黑` |
| 外观页预览 | `:: 预览`、`今天花了`、`¥128.00`、`主按钮` |
| 外观页说明 | `主题立即生效，重启保持`；`字体大小只在阅读器内生效`（沿用） |
| 外观页错误 / 提示 | `外观设置读不出来`、`重试`、`设置写不进去`、`下次启动生效`（沿用） |
| 账本小标 | `:: ` + 既有 `Summary.label`（`本月支出` / `今日支出` / `M月D日支出`）；`:: ` + 既有 `catTitleText()`（`本月分类` / `今日分类` / `M/D 分类`） |
| 账本列表头 | `// 最近`（原「最近」加注释前缀）；右侧 `今日 N 笔` / `本月 N 笔` 不变 |
| 账本「回到今天」 | `[ 回到今天 ]`（括号由 `T.deco.chipL/chipR` 拼） |
| 账本明细分类 | `[分类名]`（例 `[餐饮]`），`· 存入` / `· 收入` 不变 |
| 账本其余 | 全部沿用 `spec-s3-ledger-parity.md`（`＋ 记一笔 ›`、`还没有记录`、`数据只在本机，不会上传。`、弹层标题与按钮、`保存支出/记收入/存入` 等）**不改** |

英文装饰字（`THEME`、`SUMMARY`、`DAILY`）只作小标，不参与无障碍朗读；可点控件 `contentDescription`
仍用中文（如「回到今天」「选择月份」）。

## 5. 视觉：Token 表与规则

### 5.1 颜色（`T.color.*` → `res/values*/tokens.xml`）

> Android 用 `#AARRGGBB`（不是 CSS 的 `#RRGGBBAA`）。`values/` = blue（默认），`values-night/` = amber。
> `line` / `line2` 分别对应预览 `--line`（30%）/ `--line2`（14%）；`sep` 是既有分隔线名（15%，与 `line2` 近同值、
> 语义不同）；`selectedWash` 是 `glow` 的别名（`T.color.selectedWash get() = glow`，不新增 color 资源）。

| token | res | blue | amber | 用途 |
|---|---|---|---|---|
| `bg` | `t_bg` | `#05070C` | `#08090A` | 页面底、输入缝、弹层外底 |
| `surface` | `t_surface` | `#0B1018` | `#0E1013` | 卡片 / 面板 / 弹层底 |
| `surface2` | `t_surface2` | `#111826` | `#16181C` | 内块、输入底、次按钮、选中行 |
| `surface3` | `t_surface3` | `#182233` | `#1E2126` | 按压态、轨道、禁用块、空格字符 |
| `line` | `t_line` | `#4D60A6FF` | `#4DFF923A` | 强调 1dp 描边（面板/输入/弹层顶/选中边；accent 30%，两主题统一 30%） |
| `line2` | `t_line2` | `#2460A6FF` | `#24FF923A` | 弱 1dp 描边（分支线/肘线/普通芯片/未选行，accent 14%；D2/D5 引用） |
| `sep` | `t_sep` | `#2660A6FF` | `#24FF923A` | 分隔线 / 虚线 / 分组线（accent 15%；与 `line2` 语义不同，不互相替代） |
| `scrim` | `t_scrim` | `#8C000000` | `#8C000000` | 遮罩（55% 黑） |
| `highlight` | `t_highlight` | `#2E5AA5FF` | `#2EFF8A2A` | 保存后闪底 / 命中底（accent 18%） |
| `glow` | `t_glow` | `#385AA5FF` | `#33FF8A2A` | 单色微光（字号阴影 / 光晕） |
| `selectedWash` | `t_glow`（别名） | 同 `glow` | 同 `glow` | 选中行 / 选中项渐变底起点（`selectedWash → transparent 85%`；`get() = glow`，不新增资源） |
| `scanline` | `t_scanline` | `#06FFFFFF` | `#06FFFFFF` | 扫描线（白 2.2%） |
| `ink` | `t_ink` | `#E9F2FF` | `#F5EAD9` | 主文字 |
| `ink2` | `t_ink2` | `#A8BDDA` | `#BFAB92` | 次文字、标签 |
| `ink3` | `t_ink3` | `#7389A8` | `#92836C` | 说明、占位、禁用（比预览微亮，保证 ≥4.5:1） |
| `accent` | `t_accent` | `#5AA5FF` | `#FF8A2A` | 强调、选中、主按钮、微光基色 |
| `accent2` | `t_accent2` | `#8CC4FF` | `#FFB96E` | 强调亮部（强调数字次色 / 高亮饰线） |
| `onAccent` | `t_on_accent` | `#04101F` | `#170B01` | accent 上的字与图标 |
| `expense` | `t_expense` | `#FF7D8D` | `#FF7A5C` | 支出 |
| `income` | `t_income` | `#59E0B5` | `#8FE0A0` | 收入 |
| `save` | `t_save` | `#A9B7FF` | `#7FA9FF` | 存钱 |
| `warn` | `t_warn` | `#FFC857` | `#FFC857` | 预警 / 限流 / 降级 |
| `danger` | `t_danger` | `#FF5F70` | `#FF5D5D` | 危险 / 失败 / 删除 / 负结余 |
| `cat1` | `t_cat1` | `#5AA5FF` | `#FF8A2A` | 分类 slot 0（餐饮） |
| `cat2` | `t_cat2` | `#59E0B5` | `#8FE0A0` | 分类 slot 1（交通） |
| `cat3` | `t_cat3` | `#A9B7FF` | `#7FA9FF` | 分类 slot 2（好玩） |
| `cat4` | `t_cat4` | `#FFC857` | `#FFC857` | 分类 slot 3（日用） |
| `cat5` | `t_cat5` | `#FF7D8D` | `#FF7A5C` | 分类 slot 4（房租）；slot ≥5 / 其他 → `ink3` |

### 5.2 字体（`T.font.*`；族 = `T.font.family = "monospace"`）

| token | sp / weight | 用途 |
|---|---|---|
| `display` | 34 / 700 | 账本主金额、统计大数字、分享卡大数字 |
| `amountLong` | 28 / 700 | 超长金额降档 / 次级大额 |
| `amountInput` | 28 / 600 | 记一笔金额输入、基金金额输入 |
| `num` | 20 / 600 | 三格数字、预览金额、卡片数值（tnum） |
| `title` | 18 / 700 | 页面 / 弹层标题、品牌字 |
| `read` | 18 / 400 | 阅读正文 |
| `body` | 15 / 400 | 正文、列表主行、金额行 |
| `caption` | 13 / 400 | 副行、说明、分段文字 |
| `micro` | 11 / 500 | 组标题、小标、小按钮、时间/占比 |
| `tiny`（新） | 9 / 500 | `::` / `//` 小标、面板角标、排队角标（D4/D5 引用） |
| `button`（新） | 14 / 700 | 主 / 次按钮文字（D1 账本与 D2/D4/D5 统一） |
| `mono`（新） | 15 / 400 | 编译契约：`val mono get() = body`，是可直接传给 `applyFont()` 的 `FontToken`（等宽正文档）；D2/D5 引用它做步骤/分支/代码块等显式等宽文本 |
| `family`（新） | `"monospace"` | 字体族名（不是 `FontToken`）：`applyFont` / `Typeface.create` 统一取它；与 `mono` 分工不冲突（`mono` 管字号字重，`family` 管字族）；不引字体文件 |
| `T.track.section` / `label` | 0.14 / 0.06 em | 小标 / 标签字距 |

- 规则：标题与金额用 700/600，正文 400，标签 500；中文与英文都以等宽呈现，不混用 sans / serif。
- 字族硬约束：`applyFont()` 一律 `Typeface.create(T.font.family, token.weight, false)`（API < 28 退 `BOLD/NORMAL`）；
  `Ui.kt` / `LedgerScreen.kt` / `TabBar.kt` 及任何页面都不再写 `"sans-serif"` / `"serif"` 字面量（仅 `LedgerPaper.serif`
  兼容壳保留签名）。需要显式等宽文本时用 `T.font.mono`（或任一 `T.font.*`，全部已是等宽族）。
- 行高：正文行 `lineSpacingMultiplier = 1.45`，阅读正文 1.6（沿用阅读器）。
- 不再使用 0.40 的 serif 宋体数字（`LedgerPaper.serif` 废弃）。

### 5.3 圆角 / 间距 / 尺寸

| 圆角 token | 值（dp） | 用途 |
|---|---|---|
| `T.radius.xs`（新） | 2 | 进度条 / grabber / 构成条 / 小标记 |
| `T.radius.chip` | 4 | 芯片、方括号芯片、输入框、分段、小按钮（原 10） |
| `T.radius.card` | 6 | 卡片、面板、提示容器（原 18） |
| `T.radius.sheet` | 8 | 底部弹层上圆角、全屏页顶部（原 24） |
| `T.radius.pill` | 6 | 兼容名：所有旧 `.pill` 调用点降为低圆角（原 999，不再出现全圆胶囊） |

- 间距 `T.space.*`（4/8/12/16/24/32）不变；榫接用 `T.space.*`，不写裸 dp。
- `T.size.*` 既有项不变（`touch 44 / row 56 / icon 22 / edge 20 / contentMax 640 / meter 3 / categoryBar 8` 等）；
  新增 `T.size.scanline = 3f`（扫描线周期）。
- 图标：沿用 24 网格矢量 `res/drawable/ic_*.xml`，其中 `strokeColor="@color/t_ink"` 自动换色；不新增图标库。
  需要强调的图标用 `setColorFilter(T.color.accent / ink2 / ink3)`。

### 5.4 动效

| token | 值 | 用途 |
|---|---|---|
| `T.motion.fast` | 140ms | 按压、开关 |
| `T.motion.base` | 200ms | 状态切换、主题过渡感（重建后首帧） |
| `T.motion.slow` | 280ms | 大块展开 |
| `T.motion.sheet` | 240ms | 底部弹层进出 |
| `T.motion.drawer` | 260ms | 菜单浮层（D2） |
| `T.motion.counter` | 180ms | 金额切换 |
| `T.motion.listRemove` | 180ms | 删除收合 |
| `T.motion.thinking` | 900ms 循环 | 步骤脉冲（D4） |
| `T.motion.blink`（新） | 1000ms（2 步） | 光标闪烁（D4/D5） |
| `T.motion.breathe`（新） | 1600ms 循环 | ThoughtLine 呼吸图标（D4） |
| `T.motion.spring` | PathInterpolator(.22,1,.36,1) | 默认曲线 |
| `T.motion.ease`（新） | PathInterpolator(.32,.72,0,1) | 弹层 / 页面进出（替代硬编码曲线） |
| `T.motion.settle` | damping .78 / stiffness 420 | 回弹（沿用） |

- 所有时长在 `reducedMotion()` 时归 0；不做逐条入场动画；不在滚 / 拖热路径上新增计算。

### 5.5 ASCII 装饰规则与质感（`T.deco`）

| 规则 | 写法 | token / 用法 |
|---|---|---|
| 中文小标 | `:: 文本`（例 `:: 本月支出`） | `T.deco.tag` + `T.font.tiny` + `T.color.accent` + `T.track.section` |
| 注释小标 / 分组 | `// 文本`（例 `// THEME`、`// 最近`） | `T.deco.comment` + `T.font.tiny` + `T.color.accent`（页内分组）或 `ink3`（列表头） |
| 方括号芯片 | `[ 文本 ]`（例 `[ 回到今天 ]`、`[ 餐饮 ]`、`[ HIGH ]`、`[ 拉取模型 ]`） | `T.deco.chipL/R` + `T.font.micro`（小号 `tiny`）+ 1dp `T.color.line`（强调）或 `T.color.line2`（普通）边 + `T.radius.chip`；默认字 `T.color.ink2`，强调 `T.color.accent`，选中/实底 `T.color.accent` + `onAccent` |
| 字符进度条 | `▓▓▓▓▓▓░░░░`（10 格，`T.deco.progressCells`） | `T.deco.barFull/barEmpty`；`ui/Ascii.kt` 提供 `fun asciiBar(frac: Float, cells: Int = T.deco.progressCells): String`（纯函数，可单测）；满格 `T.color.accent`（或分类色 / `warn` / `danger` 按状态），空格 `T.color.surface3`；`T.font.micro` 等宽 |
| 分支树线 | 菜单浮层 / 步骤列表：`├` `└` `─` `│` + 亮标记 `▮` | D2 / D4 用 `T.deco.branch*` / `branchMark`；线 `T.color.line2`，选中分支 `T.color.accent`；间距用 `T.space.*` |
| 单色微光 | 仅用当前主题 `accent` 一色 | 文字：`setShadowLayer(T.space.s, 0, 0, T.color.glow)`；面：`RadialGradient(T.color.glow → 透明)`；选中行/选中项：横向 `T.color.selectedWash → 透明 85%`（等价 `glow`）；禁止多色渐变或彩色阴影 |
| 扫描线 | 每 3dp 一条 1dp 线（白 2.2%） | `T.color.scanline` + `T.size.scanline`；`ThemeOverlay` 全局绘制 |
| 面板 | `T.color.surface` 底 + 1dp `T.color.sep` 边 + `T.radius.card`（账本 Summary / 柱窗） | 可叠加顶部 `bg` 色遮断的英文角标（`SUMMARY` / `DAILY`：`T.font.tiny` / `T.color.accent` / `T.track.section`） |

### 5.6 对比度与使用规则

- 文本在 `bg / surface / surface2` 上：`ink` ≥ 14:1，`ink2` ≥ 7:1，`ink3` ≥ 4.7:1（blue 5.64 / amber 5.40 @bg）；
  `accent` / `expense` / `income` / `save` / `warn` / `danger` 均 ≥ 6:1。
- `ink3` **不要**放在 `surface3` 上做正文（blue 4.45 / amber 4.5 边缘）；`surface3` 上改用 `ink2`。
- `onAccent` 只放在 `accent`（或 `danger`，取 `bg` 字）上，不放在深色面上。
- `line`（30%）只作强调 1dp 描边；`line2`（14%）只作弱 1dp 描边（分支线/肘线/普通芯片/未选行）；`sep`（15%）只作分隔 / 虚线 /
  分组线；三者不用于大面积填充。选中行 / 选中项底色用横向 `selectedWash → 透明 85%` 渐变，`selectedWash` 与 `glow` 同值。
- 语义色不得混用：支出 `expense`、收入 `income`、存钱 `save`、强调/选中 `accent`、警示 `warn`、危险 `danger`。
- 其它 spec（nav / core / thoughtline / promptbar）**只能引用** §5 的 token 名：颜色 `T.color.*`、字体 `T.font.*`、
  圆角 `T.radius.*`、间距 `T.space.*`、动效 `T.motion.*`、装饰 `T.deco.*`；**禁止**在 spec 或代码里再写 `#RRGGBB` / dp 字面量。

### 5.7 新增 token 清单（本轮 D1 显式决定；依据 §12.27 A 与已确认预览）

| 新增 | 为什么既有不够 |
|---|---|
| `T.color.line` / `line2` / `sep` / `glow` / `selectedWash` / `scanline` / `accent2` | 0.40 无扫描线、微光、强/弱两级描边；`line` 覆盖预览 `--line`，`line2` 覆盖 `--line2`，`sep` 为既有分隔线名；`selectedWash` 是 `glow` 的别名（不新增资源） |
| `T.color.cat1..cat5` | 旧分类色在 `LedgerPaper` 硬编码纸色板，需随双主题切换且归到公共 token |
| `T.radius.xs` + `chip/card/sheet/pill` 降值（2/4/6/8/6） | 旧 10/18/24/999 是全圆角的素纸语言；ASCII 主题统一低圆角 4–8dp |
| `T.font.mono` / `tiny` / `button` / `family` / `T.track` | 旧字体栈无显式等宽正文档名（D2/D5 引用）、无 9sp 小标与按钮字重、无等宽族与字距 token |
| `T.motion.blink` / `breathe` / `ease` | 预览的光标 1s、呼吸 1.6s 与弹层曲线在旧表里是硬编码 |
| `T.size.scanline` + `T.deco` | ASCII 装饰（`::`/`//`、方括号、`▓░`、分支线）需要统一字形与常量，不能散落在各页 |

## 6. 空态 / 异常 / 边缘

| 场景 | 行为 |
|---|---|
| 首装 / 无 `scheme` | 默认 `blue`；不弹任何提示 |
| 旧值 `light/dark/auto` | 归一化为 `blue` 并写回（`lilcount.ui` 与 `prefs.scheme`），幂等；DB 旧键不删 |
| 外观偏好读取失败 | 既有错误态「外观设置读不出来」+「重试」；不崩溃、不猜主题 |
| 写偏好失败 | toast「设置写不进去」，选中项保持原主题，不切色 |
| API < 31 无 `setApplicationNightMode` | 跳过 `setApplicationNightMode`，直接 `recreateForScheme()` |
| 系统深色 / 浅色切换 | 不改用户所选主题（两套均为固定 night 位资源）；重建后仍回所选主题 |
| 切主题时页面 / 弹层打开 | 重建后回原 tab 与侧边栏栈；账本弹层关闭（既有行为），账本数据与选中日/模式保持 |
| 360dp 宽 | 分段两项不换行不截断（文字 12sp/13sp 等宽可容）；账本三联 / 分类行沿用既有自适应；金额仍走 `AutoFitTextView` / 降档 |
| 大字号（系统字体放大） | 标签允许两行；等宽字号随 `sp` 缩放，不裁切金额；`T.font.tiny` 不用于必须可读的正文 |
| 超大金额 / 负结余 | 账本沿用 `amountLong` 降档与 `danger` 负值；微光阴影不裁剪（容器 `clipChildren=false` 或留 8dp 内边距） |
| 长文案 | 明细备注 / 书名单行省略（沿用）；`::` 小标与方括号芯片不省略，超宽换行 |
| 无动画 | `reducedMotion()` 时所有动效时长 0，状态直接到位；扫描线与微光为静态绘制，不受影响 |
| 空数据账本 | 沿用 §12.22（Summary 全 0、柱窗基线、分类区隐藏、行内「还没有记录」）；新配色下 `ink3` 仍 ≥4.5:1 |
| 未知分类 slot | 颜色回退 `T.color.ink3`，不崩、不显示空色 |
| `flag.*` 关闭（WebView 降级） | 旧 WebView 页保持旧素纸视觉，不纳入本轮换肤；`MainActivity` 的 WebView 背景取 `R.color.t_bg` 避免启动闪白（§8.2） |
| CrashActivity / 桌面小组件 | 不在本轮范围（沿用现色；`widget.xml` 与 `widget_bg.xml` 不改） |

## 7. 验收标准（可判定）

1. **两套主题**：外观页只有「电子蓝 / 黑」「琥珀橘 / 黑」两项，无「浅色 / 深色 / 跟随系统」残留；
   选中段与 `lilcount.ui.scheme` 一致；首装/旧值归一化后为 `blue`。
2. **全局同步**：切到 amber → 账本、智能体、菜单浮层、tab 栏、设置与全部全屏页、弹层、确认卡、仪表条、降级条、
   空态、Toast 的页面底/文字/强调/描边/圆角/字体全部变为 amber 值（抽查 `tokens.xml` 全部 25+ 色一致）；切回 blue 同理。
3. **即时 + 持久**：点击分段后同一帧产出的重建完成即换色（不重启 app）；杀掉进程重开仍是同主题；
   切换后当前 tab 与侧边栏栈不丢。
4. **旧视觉清除**：`rg` 检索 `#F7F4EE|#15140F|#1C1B18|#F2EDE1|serif` 在 `ui/`、`res/values*` 无主题残留
   （`LedgerPaper.serif` 兼容壳除外且不再被账本调用）；`T.radius.pill` 不再产生 999dp 全圆；
   `LedgerScreen.kt` 内 `rg 'UiFlags\.sidebar|lead'` 无命中（顶栏 ≡ 让位已删，`heroTop` paddingStart = 0）。
5. **字体**：app 内正文 / 标题 / 金额 / 按钮 / 芯片全部为等宽——`applyFont` 取 `T.font.family`；
   `rg '"sans-serif"|"serif"'` 在 `Ui.kt` / `LedgerScreen.kt` / `TabBar.kt` 无命中（`LedgerPaper.serif` 兼容壳除外）；
   `T.font.mono` 存在且等于 `body`（15/400），`T.color.line2` 与 `T.color.selectedWash`（= `glow`）存在于 `T.color`；
   无新增字体文件。
6. **账本结构回归**：对照 `spec-s3-ledger-parity.md` 逐项走查：今日/本月切换、月份选择、5 日柱窗 ±5 天与点选、
   分类构成条与分类行、记录列表、记一笔/编辑/删除/详情/确认弹层、音效震动触发点全部不变；
   仅颜色/字体/圆角/面板与装饰变化。
7. **账本视觉**：heroBig 为 `accent` + `glow` 微光（无 serif）；Summary / 柱窗为 1dp `sep` 边面板；
   `:: 本月支出` 类小标存在；分类行显示 `▓░` 字符进度条；明细分类为 `[分类]` 方括号芯片；
   「回到今天」为 `[ 回到今天 ]`；弹层为 `surface` + 8dp 上圆角 + `line` 顶边。
8. **全局质感**：任意页顶部可见 `glow` 单色微光与 3dp 周期扫描线（放大截图可辨）；不拦截任何点击与滚动。
9. **对比度**：`ink3` 在 `bg/surface/surface2` 上 ≥ 4.5:1；`onAccent` 在 `accent` 上 ≥ 7:1；`surface3` 上无 `ink3` 正文。
10. **迁移幂等**：预置 `scheme=dark`（`lilcount.ui` 与 `prefs`）→ 启动后为 blue 且 `lilcount.ui` 写成 `blue`；
    再次启动不再写；预置 `amber` 保持 amber；`S2ReconcileTest` 既有 `"dark"` 快照断言不被破坏。
11. **单测**：新增/更新用例（`themeNormalizeAndNightMode`、迁移幂等、`catColor` slot 映射、`asciiBar` 分格）全绿；
    既有全部单测全绿；`build.ps1` 出签名包可覆盖安装。
12. **脱敏**：`AGENTS.md §10.6` 三条命令无新增命中；spec / shots 不含本机绝对路径、用户名、Key、真实账单。

## 8. 影响面

### 8.1 文件所有权

**D1 直接修改（split 列表内）**

| 文件 | 改动 |
|---|---|
| `app/res/values/tokens.xml` | 全部替换为 §5.1 blue 值 + 新增 `t_line/t_line2/t_glow/t_scanline/t_accent2/t_cat1..5`（`selectedWash` 复用 `t_glow`，不加资源） |
| `app/res/values-night/tokens.xml` | 全部替换为 §5.1 amber 值（同上键集） |
| `app/res/values/styles.xml` | `windowBackground/statusBarColor/navigationBarColor → @color/t_bg`，`colorAccent → @color/t_accent`（不新增 colors/themes.xml） |
| `app/src/.../ui/T.kt` | 按 §2.2 增补 `T.color/track/deco/radius/size/motion` 与 `font.mono/family/tiny/button`（保留既有字段名；`selectedWash get() = glow`） |
| `app/src/.../ui/Scheme.kt` | 用 `THEME_*` / `normalizeTheme` / `themeNightMode` 替换 `schemeNightMode` |
| `app/src/.../ui/LedgerPaper.kt` | 改为 T 映射兼容层（§2.2），不存色值 |
| `app/src/.../ui/ThemeOverlay.kt`（新） | `ThemeOverlay.install` + `ThemeOverlayDrawable`（微光 + 扫描线） |
| `app/src/.../ui/Ascii.kt`（新） | `asciiBar(frac, cells)` 等纯函数装饰工具（`T.deco` 常量来源） |
| `app/src/.../ui/pages/AppearancePage.kt` | 双主题页 + 迁移 + 新链路（§2.4、§3） |
| `app/src/.../ui/LedgerScreen.kt` | 仅视觉：`p.*`/serif → `T.*`/等宽/低圆角/面板/装饰（§2.5）；删 `applyMetrics` 的 `UiFlags.sidebar` / `lead` 顶栏让位；不改结构、状态、手势、文案口径 |
| `app/src/test/.../S4AgentConfigTest.kt` | `schemeNightModeThreeStates` 改为 `themeNormalizeAndNightMode`（新语义） |
| `app/src/test/.../`（新增） | `AsciiThemeTest`：归一化/夜间位、迁移幂等、`asciiBar`、分类 slot 映射 |

**跨所有权接缝（D1 不直接改；由对应 owner 或协调者合并时落）**

| 文件 / 位置 | 需要的一行 / 小段 | owner |
|---|---|---|
| `ui/Ui.kt` `applyFont` | 字体族取 `T.font.family`；API 28+ `Typeface.create(family, weight, false)`，低版本 `weight>=600 → BOLD`（§2.2） | 协调者 / D1 合并时 |
| `MainActivity.java` `attachBaseContext` | 读 `lilcount.ui.scheme` → `normalizeTheme` → 写回归一化值 → 按 `themeNightMode` 建 Configuration 上下文（无条件覆盖） | D2 |
| `MainActivity.java` `applySystemBars` | 两主题均为深底：状态栏/导航栏色 = `R.color.t_bg`，**恒清** `LIGHT_STATUS_BAR/LIGHT_NAVIGATION_BAR` | D2 |
| `MainActivity.java` `mirrorLegacyScheme` | 用 `normalizeTheme` 写 `lilcount.ui`，不删 DB 旧值 | D2 |
| `MainActivity.java` `boot()` | `ThemeOverlay.install(root)`（`setContentView(root)` 之后一行）；`web.setBackgroundColor(getColor(R.color.t_bg))` | D2 |
| `MainActivity.java` `Bridge.setScheme` | 统一取 `R.color.t_bg` 并清 light flags（旧 WebView 不换肤，但系统栏不闪纸色） | D2 |
| `ui/TabBar.kt` | 改用 `T.color.* / T.font.mono / T.font.micro / T.font.family / T.radius.chip`（D2 重做 tab 时一并替换 `LedgerPaper`） | D2 |

**不改**：`app/assets/**`、`AndroidManifest.xml`、`build.gradle.kts` / `settings.gradle.kts` / `gradle.properties`、
`AGENTS.md`、`PROJECT.md`、`docs/**`、其它 `design/**`、`AgentScreen.kt` / `Sidebar.kt` / `SettingsPage.kt` 等
（它们通过 `T.*` 自动换肤）。

### 8.2 接缝签名（D1 产出，供 D2 / 协调者调用）

```kotlin
// ui/Scheme.kt
const val THEME_BLUE = "blue"; const val THEME_AMBER = "amber"; const val DEFAULT_THEME = "blue"
fun normalizeTheme(raw: String?): String
fun themeNightMode(theme: String, baseUiMode: Int): Int

// ui/ThemeOverlay.kt
object ThemeOverlay { fun install(host: android.widget.FrameLayout) }

// ui/Ascii.kt
fun asciiBar(fraction: Float, cells: Int = T.deco.progressCells): String

// ui/T.kt
object T { /* 见 §2.2 / §5；含 T.color.line2 / selectedWash(=glow) 与 T.font.mono(=body) / T.font.family */ }
```

- 其它 spec 只引用 `T.*` 与 `T.deco.*`；不新增第二套 token。
- `LedgerPaper` 仅为过渡兼容层；D2 的 `TabBar` 落地后不得再引用它。
- `LedgerScreen.kt` 已不再为顶栏 `≡` 留位（`applyMetrics` 的 `lead` / `UiFlags.sidebar` 删除，见 §2.5）；D2 删 `≡` 后两边无需再协调顶部 inset。
  D2 的 `TabBar` / 菜单浮层用 `T.color.line`（顶边/描边）、`T.color.line2`（分支线/肘线）、`T.color.selectedWash`（选中行底）、`T.font.mono` / `T.font.micro`。

### 8.3 测试与截图验收

- 单测：`.\gradlew.bat testDebugUnitTest --no-daemon` 全绿；新增用例覆盖 `normalizeTheme`（`light/dark/auto/""/null/amber/blue`）、
  `themeNightMode`、迁移写回仅一次、`asciiBar` 边界（0 / 0.5 / 1 / >1 夹取）、分类 slot → `cat1..cat5/ink3`。
- 资源核对：`values/tokens.xml` 与 `values-night/tokens.xml` 键集完全一致且值对应 §5.1 两列。
- 构建冒烟：`build.ps1 -Version <ver>` 出签名包，覆盖安装后按 `acceptance-20261218.md §3` 开 `flag.*` 冒烟。
- 截图验收（`shots/`，390×844，blue/amber 成对）：账本（月/日/空态）、外观页（blue 选中 / amber 选中）、
  账本编辑器弹层（amber）、token 板（blue/amber）。抽查：无纸色 / 无 serif / 无大圆角；扫描线与微光可见；
  `ink3` 可读；`::` 小标 / `[ ]` 芯片 / `▓░` / 面板角标存在。
- 脱敏自检（提交前）：`git grep` 三条（`AGENTS.md §10.6`）；`shots/` 为 gitignore 本地留存。

### 8.4 对 `§12.27 F` 的逐条映射

| §12.27 F | D1 覆盖 |
|---|---|
| F1 外观页只有 amber/blue，全 app 同步换肤、重启保持、无旧素纸残留 | §2.1 / §2.4 / §3.2–3.3 / §5.1 / 验收 1–4 |
| F2 三 tab 与分支浮层 | D2 负责结构与交互；D1 供 token（tab 底 `surface`、顶线 `line`、分支线 `line2`、选中 `accent` + `glow`、选中底 `selectedWash`、未选 `ink3`、字 `T.font.micro` / `T.font.mono` + `T.font.family`） |
| F3 ThoughtLine | D4 负责；D1 供 `T.font.*` / `T.color.*` / `T.motion.blink/breathe` / `T.deco` |
| F4–F7 PromptBar / @ / / / 排队 / 打断 | D5（与 D3）负责；D1 供 `T.color.line/line2/glow/selectedWash/sep`、`T.font.mono`、`T.radius.chip/card/sheet`、`T.deco.chip*` 与 `asciiBar` |
| F8 旧 248 例全绿 + 新增测试 + 签名包可覆盖 + 仪表条/确认卡/降级条不回归 | §8.3（更新 `S4AgentConfigTest` 的 1 例 + 新增用例）；这些组件走 `T.*` 自动换肤、行为零改动 |

### 8.5 截图清单（`design/ascii-theme/shots/`，本地留存不入库）

| 文件 | 状态 |
|---|---|
| `01-ledger-month-blue.png` | 账本 · 本月（blue，默认） |
| `02-ledger-month-amber.png` | 账本 · 本月（amber） |
| `03-ledger-day-blue.png` | 账本 · 今日模式（含 `[ 回到今天 ]`） |
| `04-ledger-empty-blue.png` | 账本 · 空数据（blue） |
| `05-appearance-blue.png` | 外观页 · 选中电子蓝/黑 |
| `06-appearance-amber.png` | 外观页 · 选中琥珀橘/黑 |
| `07-ledger-editor-amber.png` | 记一笔弹层（amber） |
| `08-tokens-blue.png` / `09-tokens-amber.png` | Token 板（色板 / 字阶 / 圆角 / 装饰） |
