# 黑白单色双主题（BW）：token / 全局换肤 / 外观页 / 系统栏

> 阶段：S1 设计（Codex） · 2026-12-19
> 需求源：`PROJECT.md §12.29`（用户已确认预览 `.orca-outbox/bw-preview/index.html`，入库副本 `design/bw-theme/mock/index.html`，两者字节一致）。
> 本轮替代 `design/ascii-theme/spec.md §5.1` 的 blue / amber 两列色值；结构 / 字体 / 圆角 / 间距 / 动效 / 装饰 /
> 账本与智能体交互一律沿用该 spec，**只换颜色值与主题名**。

## 0. 硬约束

1. **零色相**：全 app 只允许黑 / 白 / 灰阶（含 alpha 灰）。`res/values*/tokens.xml` 的每个值必须满足
   `R == G == B`（或纯黑 / 纯白 + alpha）；`ui/**`、`res/**` 不再出现任何彩色 hex / RGB 常量。
2. **两套主题、同一版式**：`ink`「墨黑 / 白」（**默认**，`res/values/tokens.xml`）与 `paper`「纸白 / 黑」（反相，
   `res/values-night/tokens.xml`）；只换 token 值，不改布局 / 交互 / 手势 / 文案口径。
3. **不改既有 token 名与 `T.*` 语义层**：`T.color.*` 全部保留（含 `selectedWash get() = glow` 别名、语义别名
   `paper/text/bubble/cat/diff/negative`）；不新增 color 资源、不新增 `T.*` 字段。
4. **不改范围外**：`versionCode/versionName`、`package`、R8、Gradle 依赖、`AndroidManifest.xml`、`app/assets/**`、
   `T.dex` 装饰、`T.font` / `T.radius` / `T.space` / `T.size` / `T.motion`、桌面小组件、`CrashActivity`、
   `flag.*` 关闭时的 WebView 降级页（沿用 `design/ascii-theme/spec.md §6`）。
5. **基准视口 390×844**；360dp 宽与刘海 / 挖孔沿用既有 `safeTop / safeBottom` 与 `AutoFitTextView`，本轮不改。
6. **系统栏**：状态栏 / 导航栏色恒取 `R.color.t_bg`；`ink`（night = NO）清 light flags，`paper`（night = YES）
   置 `SYSTEM_UI_FLAG_LIGHT_STATUS_BAR`（API 26+ 同时置 `SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR`），否则纸白底上的
   白色图标不可见（§3.4）。
7. **不改 `T.kt` / `LedgerPaper.kt` / `LedgerScreen.kt` / `AgentScreen.kt` / `TabBar.kt` / `ThemeOverlay.kt`**：
   它们只经 `T.color.*` 取色，换 `tokens.xml` 即自动换肤。
8. **脱敏**：spec / 派单 / 提交不含本机绝对路径、用户名、密钥；预览只以相对路径引用。

## 1. 入口与页面

- **外观**：菜单浮层 → 系统 → 外观（`SidebarPageId.APPEARANCE`，全屏页，标题「外观」）；入口与返回行为不变。
  **只有这一处能切主题**；设置页不放主题项。
- **默认主题**：`ink`（墨黑 / 白）。首装、`scheme` 缺失、旧值 `blue / amber / light / dark / auto`、任何未知值
  一律归一化为 `ink`（§3.2）。
- **切主题即时生效**：沿用既有「写偏好 → `UiModeManager` / `recreateForScheme()`」链路（§3.3），重建后保留当前
  tab 与侧边栏栈，不新建页面、不新增导航。
- **全 app 范围**：账本、智能体、菜单浮层、设置与全部全屏页、tab 栏、弹层、确认卡、仪表条、降级条、空态、
  Toast、阅读器、分享卡、`ThemeOverlay` 微光与扫描线 —— 全部经 `T.color.*` 自动换肤。

## 2. 结构

### 2.1 主题资源与切换（`ui/Scheme.kt`）

- `app/res/values/tokens.xml` = **ink（墨黑 / 白，默认）**；`app/res/values-night/tokens.xml` = **paper（纸白 / 黑）**。
  `values-night` 从此只表示「paper 主题」，不再表示系统深色。
- `ui/Scheme.kt` 常量与纯函数（替换 blue / amber）：
  - `const val THEME_INK = "ink"`、`const val THEME_PAPER = "paper"`、`const val DEFAULT_THEME = THEME_INK`。
  - `fun normalizeTheme(raw: String?): String`：`raw == THEME_PAPER` → `"paper"`，**其余一切**（`ink` / `blue` /
    `amber` / `light` / `dark` / `auto` / `""` / `null` / 未知）→ `"ink"`。
  - `fun themeNightMode(theme: String, baseUiMode: Int): Int`：清 `UI_MODE_NIGHT_MASK` 后
    `paper → UI_MODE_NIGHT_YES`、`ink → UI_MODE_NIGHT_NO`（保留其它位）。
  - `fun migrateTheme(raw: String?, write: (String) -> Unit): String`：**签名与行为不变**（归一化后仅在值变化时写回一次，幂等）。
- `MainActivity.attachBaseContext`（已存在，**无需改**）：读 `lilcount.ui.scheme` → `normalizeTheme` → 写回 → `themeNightMode`。
  `MainActivity.mirrorLegacyScheme`（已存在，**无需改**）：用 `normalizeTheme` 镜像，不删 DB 旧值。
- 外观页 `ui/pages/AppearancePage.kt`：分段两项文案与常量换成 §4；`applyScheme` 的 `THEME_PAPER → MODE_NIGHT_YES`，
  其余 `MODE_NIGHT_NO`；预览卡与说明行不动。

### 2.2 Token 对象（`ui/T.kt`）

**不改**。`T.color` 的 25 个资源键与 `selectedWash get() = glow`、6 个语义别名全部保留；只改 `tokens.xml` 的值。

### 2.3 全局质感层 `ui/ThemeOverlay.kt`

**不改**。微光取 `T.color.glow`（ink = 白 22%，paper = 黑 16%），扫描线取 `T.color.scanline`
（ink = 白 2.4%，paper = 黑 2.4%），与预览 `--glow` / `--scan` 一致；仍为静态一次性绘制、不拦截触摸。

### 2.4 外观页 `ui/pages/AppearancePage.kt`

```
AppearancePage（SidebarPage 骨架，标题「外观」）
├ SectionLabel「// THEME」                    T.font.tiny / T.color.accent / T.track.section（不变）
├ Segmented 2 项：墨黑 / 白 | 纸白 / 黑          PageKit.segmented（不变）
├ 预览卡（card）                              不变
└ 说明行「主题立即生效，重启保持」+「字体大小只在阅读器内生效」   不变
```

- 选中态：`ink` 选中第 0 项「墨黑 / 白」，`paper` 选中第 1 项「纸白 / 黑」；`segmented` 选中底 `T.color.accent` +
  字 `T.color.onAccent`，未选中 `T.color.surface2` + 字 `T.color.ink2`（PageKit 不改）。
- 注释行「电子蓝/黑 · 琥珀橘/黑」更新为「墨黑/白 · 纸白/黑」。

## 3. 交互与状态

### 3.1 外观页

| 元素 | 状态 / 行为 |
|---|---|
| 分段「墨黑 / 白」「纸白 / 黑」 | 当前主题对应项为选中态；点击未选中项立即走 §3.3 |
| 写偏好失败 | toast「设置写不进去」，**不**改变选中项、不切主题 |
| 读取快照失败 | 既有错误态「外观设置读不出来」+「重试」（不变） |
| `UiModeManager` 抛异常 | 偏好已落盘；toast「下次启动生效」（不变） |

### 3.2 旧偏好迁移（幂等，全部归一化到 ink）

- `normalizeTheme(raw)`：`"paper"` 保持 `"paper"`；`"ink" / "blue" / "amber" / "light" / "dark" / "auto" / "" / null / 其它`
  一律 → `"ink"`。
- 迁移点（沿用现有三处，规则同源）：
  1. `MainActivity.attachBaseContext`：`lilcount.ui.scheme` 归一化并写回；按 `themeNightMode` 建上下文。
  2. `MainActivity.mirrorLegacyScheme`：`lilcount.ui` 无 `scheme` 时从快照 `prefs.scheme` 归一化写入；
     **不改 DB 旧值、不删键**（`S2ReconcileTest` 的 `"dark"` 断言保持成立）。
  3. `AppearancePage.load`：`migrateTheme(raw)` 写回 `prefs.scheme` 与 `lilcount.ui`（写失败只记日志，不打断展示）。
- 幂等：`dark → ink` 首次写回一次；第二次 `raw == "ink"` 不再写；`paper` 不写。

### 3.3 切主题链路（即时生效 + 重启保持）

1. 写偏好：`writePrefs({"scheme": theme})` + `lilcount.ui.scheme`。
2. API 31+：`UiModeManager.setApplicationNightMode(ink → MODE_NIGHT_NO, paper → MODE_NIGHT_YES)`；API < 31 跳过。
3. `curMode = cfg.uiMode & MASK`，`target = themeNightMode(theme, cfg.uiMode) & MASK`；API < 31 或 `curMode == target`
   → `MainActivity.recreateForScheme()`；否则等 `onConfigurationChanged` 重建。
4. 重建：资源切到 `values/`（ink）或 `values-night/`（paper）；当前 tab / 侧边栏栈由 `onSaveInstanceState` 保留。
5. 重启：`attachBaseContext` 读 `lilcount.ui.scheme` → 同一主题。
- 系统深色 / 浅色切换不改变所选主题（两主题的 `Configuration` 都被强制为对应 night 位）。

### 3.4 系统栏（`MainActivity.java` 小改，必须）

`applySystemBars()` 现有实现「恒清 light flags」只适用于深底。paper 的 `t_bg = #F5F5F5` 是浅底，必须改用**按当前
主题**设 light flags：

```java
// applySystemBars()
boolean paper = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
        == Configuration.UI_MODE_NIGHT_YES;      // values-night = paper
int lightFlags = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
if (Build.VERSION.SDK_INT >= 26) lightFlags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
flags = paper ? (flags | lightFlags) : (flags & ~lightFlags);
```

- `Bridge.setScheme(String)` 不再重复实现，直接调用 `applySystemBars()`（已在 UI 线程；参数仍可忽略，避免 WebView
  旧路径传 `light/dark` 干扰）。方法签名与 `@JavascriptInterface` 保持不变。
- `onConfigurationChanged` 已先 `applySystemBars()` 再 `recreate()`；`onCreate` 已调用 `applySystemBars()`，无需新增调用点。

### 3.5 其它

- 账本 / 智能体 / 菜单浮层 / 全屏页 / 弹层 / 手势 / 音效震动 / 动效时长**全部不改**。
- `DatePickerDialog` 与 `AlertDialog`（平台 Material 深色）不在本轮换肤范围（§6）。

## 4. 文案（定稿）

| 位置 | 文案 |
|---|---|
| 外观页标题 | `外观`（不变） |
| 外观页小节标 | `// THEME`（不变） |
| 外观页分段（顺序固定） | `墨黑 / 白`、`纸白 / 黑` |
| 外观页预览 | `:: 预览`、`今天花了`、`¥128.00`、`主按钮`（不变） |
| 外观页说明 | `主题立即生效，重启保持`；`字体大小只在阅读器内生效`（不变） |
| 外观页错误 / 提示 | `外观设置读不出来`、`重试`、`设置写不进去`、`下次启动生效`（不变） |
| 其余全 app | 全部沿用 `design/ascii-theme/spec.md §4` 与既有实现，**一字不改** |

## 5. 视觉：Token 表与规则

### 5.1 颜色（`T.color.*` → `res/values*/tokens.xml`）

> Android 用 `#AARRGGBB`；`values/` = **ink（墨黑 / 白，默认）**，`values-night/` = **paper（纸白 / 黑）**。
> 两列均为纯灰阶（R = G = B）。`selectedWash` 仍是 `glow` 的别名，不新增资源。
> 「来源」列：`预览` = 与 `design/bw-theme/mock/index.html` 的 CSS 变量一致；`校正` = 为对比度 / 三阶明度做的显式偏差（见 §5.2）。

| token | res | ink（墨黑 / 白） | paper（纸白 / 黑） | 来源 | 用途 |
|---|---|---|---|---|---|
| `bg` | `t_bg` | `#050505` | `#F5F5F5` | 预览 | 页面底、弹层外底、输入缝 |
| `surface` | `t_surface` | `#0C0C0C` | `#FFFFFF` | 预览 | 卡片 / 面板 / 弹层底 |
| `surface2` | `t_surface2` | `#141414` | `#ECECEC` | 预览 | 内块、输入底、次按钮、选中行 |
| `surface3` | `t_surface3` | `#1E1E1E` | `#E0E0E0` | 预览 | 按压态、轨道、禁用块、空格字符 |
| `line` | `t_line` | `#57FFFFFF` | `#57000000` | 预览 | 强调 1dp 描边（34% 前景色） |
| `line2` | `t_line2` | `#26FFFFFF` | `#26000000` | 预览 | 弱 1dp 描边（15%） |
| `sep` | `t_sep` | `#29FFFFFF` | `#29000000` | 预览 | 分隔线 / 虚线 / 分组线（16%） |
| `scrim` | `t_scrim` | `#8C000000` | `#52141414` | 预览 | 遮罩（ink 55% 黑；paper 32% 深灰） |
| `highlight` | `t_highlight` | `#2EFFFFFF` | `#1A000000` | 预览 | 按压 / 命中底（ink 白 18%；paper 黑 10%） |
| `glow` | `t_glow` | `#38FFFFFF` | `#29000000` | 预览 | 单色微光 / 文字阴影（ink 白 22%；paper 黑 16%） |
| `selectedWash` | `t_glow`（别名） | 同 `glow` | 同 `glow` | — | 选中行 / 选中项渐变底起点 |
| `scanline` | `t_scanline` | `#06FFFFFF` | `#06000000` | 预览 | 扫描线（2.4%） |
| `ink` | `t_ink` | `#F2F2F2` | `#0A0A0A` | 预览 | 主文字 |
| `ink2` | `t_ink2` | `#B6B6B6` | `#4A4A4A` | 预览 | 次文字、标签 |
| `ink3` | `t_ink3` | `#808080` | `#6A6A6A` | ink 预览 / paper 校正 | 说明、占位、禁用 |
| `accent` | `t_accent` | `#FFFFFF` | `#0A0A0A` | 预览 | 强调、选中、主按钮、微光基色 |
| `accent2` | `t_accent2` | `#D6D6D6` | `#333333` | 预览 | 强调渐变亮部（PromptBar 满档渐变 / `LedgerPaper.purple`） |
| `onAccent` | `t_on_accent` | `#050505` | `#FFFFFF` | 预览 | accent 上的字与图标 |
| `expense` | `t_expense` | `#EDEDED` | `#111111` | 预览 | 支出（三阶第 1 阶） |
| `income` | `t_income` | `#A6A6A6` | `#4A4A4A` | ink 预览 / paper 校正 | 收入（三阶第 2 阶） |
| `save` | `t_save` | `#7E7E7E` | `#666666` | 校正 | 存钱（三阶第 3 阶） |
| `warn` | `t_warn` | `#CFCFCF` | `#5E5E5E` | ink 预览 / paper 校正 | 预警 / 限流 / 降级 |
| `danger` | `t_danger` | `#FFFFFF` | `#000000` | 预览 | 危险 / 失败 / 删除 / 负结余（最高对比） |
| `cat1` | `t_cat1` | `#F2F2F2` | `#111111` | 预览 | 分类 slot 0（餐饮） |
| `cat2` | `t_cat2` | `#C2C2C2` | `#4A4A4A` | 预览 | 分类 slot 1（交通） |
| `cat3` | `t_cat3` | `#949494` | `#757575` | 预览 | 分类 slot 2（好玩） |
| `cat4` | `t_cat4` | `#6A6A6A` | `#9C9C9C` | 预览 | 分类 slot 3（日用） |
| `cat5` | `t_cat5` | `#454545` | `#C4C4C4` | 预览 | 分类 slot 4（房租）；slot ≥ 5 → `ink3` |

### 5.2 与预览的显式偏差（仅 5 个值，均为对比度 / 明度三阶）

预览的 CSS 变量是基线；下列 5 个值在预览基础上**只改明度**（仍为纯灰阶），原因是对比度不足或三阶被压平：

| 主题 | token | 预览 | 采用 | 原因（实测对比度） |
|---|---|---|---|---|
| ink | `save` | `#6F6F6F` | `#7E7E7E` | 预览在 bg/surface/surface2 上 4.06 / 3.89 / 3.67，低于 4.5:1；`#7E7E7E` → 5.02 / 4.82 / 4.54 |
| paper | `ink3` | `#767676` | `#6A6A6A` | 预览 4.17 / 4.54 / 3.84；`#6A6A6A` → 4.96 / 5.41 / 4.58 |
| paper | `save` | `#8A8A8A` | `#666666` | 预览 3.17 / 3.45 / 2.92；`#666666` → 5.27 / 5.74 / 4.86 |
| paper | `income` | `#5A5A5A` | `#4A4A4A` | `save` 提到 `#666666` 后与 `#5A5A5A` 只差 12 级；改 `#4A4A4A` 保持三阶 17.3 / 8.1 / 5.3（与 ink 的 17.4 / 8.4 / 5.0 对称） |
| paper | `warn` | `#6E6E6E` | `#5E5E5E` | 预览在 surface2 上 4.32（< 4.5）；`#5E5E5E` → 5.95 / 6.48 / 5.49 |

`cat1..cat5`、`expense`、`warn`(ink)、`accent2`、全部 alpha 灰一律取预览原值。

### 5.3 语义规则（灰阶下如何区分）

- **强调 / 选中**：`accent` = 纯白（ink）/ 墨黑（paper）+ `glow` 微光；`onAccent` 恒为底色（`#050505` / `#FFFFFF`）。
- **支出 / 收入 / 存钱**：明度三阶 `expense > income > save`（§5.1），配合既有柱宽（支出 6dp / 收入 4dp 55% alpha /
  存钱 4dp）、图例与文字位置区分；`save` 不再是蓝色、`income` 不再是绿色。
- **warn / danger**：`danger` = 最高对比（纯白 / 纯黑），`warn` = 次高对比（`#CFCFCF` / `#5E5E5E`）；不再用红色 / 黄色。
  `BTN_DANGER` 用 `danger` 底 + `bg` 字（20.4:1 / 19.3:1），其余危险文案用 `danger` 字。
- **分类**：`cat1..cat5` 为 5 级灰阶（ink 由亮到暗，paper 由暗到亮），仍配 6dp 圆点、构成条与 `▓░` 字符进度条、
  分类名与占比文本；`cat` 只用于圆点 / 条 / `▓` 字形，**不得**用于正文文字。
- **描边层级**：`line`（34%）> `sep`（16%）≈ `line2`（15%）；不互相替代；不用于大面积填充。
- **微光 / 扫描线**：ink 用白 alpha，paper 用黑 alpha（与预览一致），`ThemeOverlay` 不改。
- **Toast**：`ink` 底 + `bg` 字（ink 主题为浅底深字，paper 主题为深底浅字），`T.color` 自动成立。

### 5.4 对比度（实测 WCAG，全部按 `bg / surface / surface2`）

| 主题 | ink | ink2 | ink3 | accent | expense | income | save | warn | danger | onAccent/accent |
|---|---|---|---|---|---|---|---|---|---|---|
| ink | 18.2 / 17.5 / 16.5 | 10.1 / 9.7 / 9.1 | 5.16 / 4.95 / 4.66 | 20.4 / 19.6 / 18.4 | 17.4 / 16.7 / 15.7 | 8.4 / 8.0 / 7.6 | 5.02 / 4.82 / 4.54 | 13.1 / 12.6 / 11.8 | 20.4 / 19.6 / 18.4 | 20.4 |
| paper | 18.2 / 19.8 / 16.8 | 8.1 / 8.9 / 7.5 | 4.96 / 5.41 / 4.58 | 18.2 / 19.8 / 16.8 | 17.3 / 18.9 / 16.0 | 8.1 / 8.9 / 7.5 | 5.27 / 5.74 / 4.86 | 5.95 / 6.48 / 5.49 | 19.3 / 21.0 / 17.8 | 19.8 |

- 所有文本语义 token ≥ 4.5:1（`bg/surface/surface2`）；`onAccent` 在 `accent` 上 ≥ 7:1（实测 ≈ 20）。
- `ink3` 在 `surface3` 上（ink 4.22 / paper 4.10）**不用于正文**（沿用 ascii-theme §5.6 规则，`surface3` 上改用 `ink2`）。
- `cat4 / cat5`（ink 3.77 / 2.13；paper 2.52 / 1.60）为装饰性标记（分类名 + 金额 + 占比文本始终携带信息），按预览取值，不作正文。

### 5.5 字体 / 圆角 / 间距 / 尺寸 / 动效 / 装饰

**全部不变**（见 `design/ascii-theme/spec.md §5.2–5.5`）：`T.font.family = "monospace"`、`T.radius` 2/4/6/8/6、
`T.space` 4/8/12/16/24/32、`T.deco`（`::` `//` `[ ]` `▓░` `├└` `▮`）、`T.motion` 160–320ms + spring/ease。

### 5.6 新增 token 清单

**无新增**。25 个 `t_*` 资源与 `T.color.*` 字段、`selectedWash` 别名全部沿用既有；只换值。

## 6. 空态 / 异常 / 边缘

| 场景 | 行为 |
|---|---|
| 首装 / 无 `scheme` | 默认 `ink`；不弹任何提示 |
| 旧值 `blue / amber / light / dark / auto` | 归一化为 `ink` 并写回（`lilcount.ui` 与 `prefs.scheme`），幂等；DB 旧键不删 |
| 外观偏好读取失败 | 既有错误态「外观设置读不出来」+「重试」；不崩溃、不猜主题 |
| 写偏好失败 | toast「设置写不进去」，选中项保持原主题，不切色 |
| API < 31 无 `setApplicationNightMode` | 跳过 `setApplicationNightMode`，直接 `recreateForScheme()`（`attachBaseContext` 仍按 `themeNightMode` 选资源） |
| 系统深色 / 浅色切换 | 不改用户所选主题；`onConfigurationChanged` 按 `uiMode` 变化重建 |
| 切主题时页面 / 弹层打开 | 重建后回原 tab 与侧边栏栈；账本弹层关闭（既有行为） |
| 系统栏图标 | `paper` 置 light flags（深色图标），`ink` 清 light flags（浅色图标）；`Bridge.setScheme` 走同一实现 |
| 平台 `DatePickerDialog` / `AlertDialog` | 沿用系统 Material 深色主题，**不在本轮换肤范围**（与上一轮一致；纸白主题下仍为深色弹窗） |
| 360dp 宽 / 大字号 | 分段两项「墨黑 / 白」「纸白 / 黑」与旧文案等长（5 字 + 斜杠 + 1 字），不换行不截断；其余沿用既有自适应 |
| 超大金额 / 负结余 | 沿用 `amountLong` 降档与 `danger` 负值；`glow` 阴影不裁剪（既有） |
| 空数据账本 | 沿用既有空态；`ink3` 在 `bg/surface` ≥ 4.5:1（§5.4） |
| 未知分类 slot | 回退 `T.color.ink3`，不变 |
| `flag.*` 关闭（WebView 降级） | 旧 WebView 页（`app/assets/**`）保持原素纸视觉，不纳入本轮换肤，不改 |
| 桌面小组件 | 不改：`res/layout/widget.xml`（`#8E8E93` / `#FFFFFF`）、`res/drawable/widget_bg.xml`（`#1C1C1E` / `#2C2C2E`）保持原样（均为灰阶，无彩色） |
| `CrashActivity` | 不改：`#0E1116`（深底）/ `#FF9A9A`（堆栈红字）保持原样，与 `design/ascii-theme/spec.md §6` 一致 |
| 无动画 | `reducedMotion()` 时长 0，扫描线 / 微光为静态绘制，不受影响 |

## 7. 验收标准（可判定）

1. **零色相**：`res/values/tokens.xml` 与 `res/values-night/tokens.xml` 的 25 个 `t_*` 值全部为灰阶
   （`#RRGGBB` 时 R=G=B；`#AARRGGBB` 时 R=G=B）；`rg` 检索 `app/src/com` 与 `app/res`（除 `tokens.xml` 自身）
   无彩色 hex 残留（例外仅 §6 列出的 `CrashActivity.java` 两行、`widget.xml` / `widget_bg.xml`，以及测试夹具
   `S4BookshelfTest.kt:96` 的 `Color.RED`）。
2. **旧主题清除**：`rg 'THEME_BLUE|THEME_AMBER|电子蓝|琥珀|5AA5FF|FF8A2A|FF923A' app/src app/res` 无命中。
3. **token 值**：两个 `tokens.xml` 的键集与 §5.1 完全一致（25 键，无新增 / 无缺项），值逐项等于 §5.1 两列；
   `t_glow` 即 `selectedWash` 别名来源。
4. **外观页**：只有「墨黑 / 白」「纸白 / 黑」两项；默认选中第 0 项；`paper` 选中第 1 项；无「浅色 / 深色 / 跟随系统」残留。
5. **迁移**：预置 `scheme=blue`、`amber`、`light`、`dark`、`auto`、`""`、未知 → 归一化为 `ink` 并写回一次；
   预置 `paper` → 保持 `paper` 且不写回；再次启动不再写；`S2ReconcileTest` 的 `"dark"` 快照断言仍成立。
6. **即时 + 持久**：点分段后重建完成即换色（不重启 app）；杀进程重开仍同主题；当前 tab 与侧边栏栈不丢。
7. **系统栏**：`ink` 下状态栏 / 导航栏图标为浅色（light flags 清）；`paper` 下为深色（light flags 置）；两者栏底均为
   当前 `t_bg`。
8. **全局同步**：切主题后账本、智能体、菜单浮层、tab 栏、设置与全部全屏页、弹层、确认卡、仪表条、降级条、空态、
   Toast、阅读器、分享卡、微光与扫描线全部换到新主题值（抽查 `t_bg/t_surface/t_ink/t_accent/t_expense/t_income/t_save/
   t_warn/t_danger/t_cat1..5`）。
9. **对比度**：`onAccent` 在 `accent` 上 ≥ 7:1；`ink3` 在 `bg/surface/surface2` 上 ≥ 4.5:1；`save` 与 `warn` 在
   `bg/surface/surface2` 上 ≥ 4.5:1（§5.4 数值为实测基线）。
10. **零回归**：`.\gradlew.bat testDebugUnitTest --no-daemon` 全绿（既有 324 例 + 更新的主题用例 + 新增灰阶用例）；
    账本 / 智能体 / 菜单 / 外观页结构、交互、文案除 §4 两处主题名外零变化；`node --check app/assets/app.js` 仍 exit 0
    （未改也可跑）；签名包可覆盖安装（`-Version` 不变更 Manifest 版本号）。
11. **脱敏**：`AGENTS.md §10.6` 三条命令无新增命中；spec / mock / 提交不含本机绝对路径、用户名、Key。

## 8. 影响面

### 8.1 文件所有权（全部归 pi worker，单 worker 串行）

| 文件 | 改动 | 量级 |
|---|---|---|
| `app/res/values/tokens.xml` | 25 个 `t_*` 值 → §5.1 ink 列 | 25 行替换 |
| `app/res/values-night/tokens.xml` | 25 个 `t_*` 值 → §5.1 paper 列 | 25 行替换 |
| `app/src/com/orangefish/lilcount/ui/Scheme.kt` | `THEME_INK` / `THEME_PAPER` / `DEFAULT_THEME` / `normalizeTheme` / `themeNightMode`（§2.1） | 重写 ~25 行 |
| `app/src/com/orangefish/lilcount/ui/pages/AppearancePage.kt` | 分段文案两项、选中 / 下一项常量、`applyScheme` 判 `THEME_PAPER`、注释（§2.4、§4） | ~8 行 |
| `app/src/com/orangefish/lilcount/MainActivity.java` | `applySystemBars()` 按 uiMode 置 / 清 light flags；`Bridge.setScheme` 改调 `applySystemBars()`（§3.4） | ~15 行 |
| `app/src/test/java/com/orangefish/lilcount/S4AgentConfigTest.kt` | `themeNormalizeAndNightMode` 改新常量与新语义（§7.5） | ~10 行 |
| `app/src/test/java/com/orangefish/lilcount/AsciiThemeTest.kt` | 迁移用例改 `THEME_INK` / `THEME_PAPER`（§7.5） | ~12 行 |
| `app/src/test/java/com/orangefish/lilcount/BwThemeTest.kt`（新） | 灰阶断言 + 对比度断言（§8.3） | ~70 行 |

**不改**：`T.kt`、`LedgerPaper.kt`、`LedgerScreen.kt`、`AgentScreen.kt`、`TabBar.kt`、`ThemeOverlay.kt`、`Ui.kt`、
`PageKit.kt`、其余 `ui/pages/*`、`ui/*View.kt`、`agent/**`、`app/assets/**`、`AndroidManifest.xml`、`build.gradle.kts`、
`settings.gradle.kts`、`gradle.properties`、`app/res/layout/widget.xml`、`app/res/drawable/widget_bg.xml`、
`CrashActivity.java`、`docs/**`、`design/**`、`AGENTS.md`、`PROJECT.md`。

### 8.2 接缝签名（`ui/Scheme.kt`，供 `MainActivity` / 测试调用）

```kotlin
const val THEME_INK = "ink"
const val THEME_PAPER = "paper"
const val DEFAULT_THEME = THEME_INK
fun normalizeTheme(raw: String?): String            // "paper" 保持，其余全部 "ink"
fun themeNightMode(theme: String, baseUiMode: Int): Int   // paper → YES，ink → NO，保留其它位
fun migrateTheme(raw: String?, write: (String) -> Unit): String   // 不变
```

- `MainActivity.java` 通过 `SchemeKt.DEFAULT_THEME` / `SchemeKt.normalizeTheme` / `SchemeKt.themeNightMode` 调用，
  **调用点与签名均不变**（`attachBaseContext`、`mirrorLegacyScheme` 无需改动）。
- 其它页面只经 `T.color.*` 取色，不新增第二套 token。

### 8.3 测试与自测（交回前必须真实跑过并贴原始输出）

1. `.\gradlew.bat testDebugUnitTest --no-daemon` 全绿（既有 324 例 + 更新用例 + 新增 `BwThemeTest`）。
   `BwThemeTest` 至少覆盖：
   - 两个主题下 25 个 `t_*` 均为灰阶：`Color.red(c) == Color.green(c) && Color.green(c) == Color.blue(c)`；
   - 逐项等于 §5.1 两列（`appCtx.getColor(R.color.t_*)`，默认配置 = ink，`@Config(qualifiers = "night")` 或
     `Configuration` 覆盖 = paper）；
   - `normalizeTheme`：`"paper"` → paper；`"ink" / "blue" / "amber" / "light" / "dark" / "auto" / "" / null / "x"` → ink；
   - `themeNightMode`：paper → `UI_MODE_NIGHT_YES`，其余 → `UI_MODE_NIGHT_NO`，其它位保留；
   - 对比度：`onAccent` vs `accent` ≥ 7；`ink3` / `save` / `warn` / `income` / `expense` / `accent` vs `bg` / `surface` /
     `surface2` ≥ 4.5。
2. `node --check app/assets/app.js`（未改也跑，确认 exit 0）。
3. `build.ps1 -Version <当前版本号>` 出签名包（`KEYSTORE` 行抹 `<toolchain>`），覆盖安装冒烟：
   两主题切换即时生效、系统栏图标随主题、重启保持、账本 / 智能体 / 菜单 / 外观页抽查无彩色。
4. `AGENTS.md §10.6` 三条 `git grep` 命令无新增命中。
5. `git diff --numstat` 汇报（上限见 §8.4）。

### 8.4 硬编码颜色 / 旧主题色值清理清单

**本轮要改（全部落在 §8.1 文件内）**

| 文件 | 位置 | 现状 | 改成 |
|---|---|---|---|
| `app/res/values/tokens.xml` | 全部 25 行 | blue 色值（`#05070C` … `#FF7D8D`） | §5.1 ink 列 |
| `app/res/values-night/tokens.xml` | 全部 25 行 | amber 色值（`#08090A` … `#FF7A5C`） | §5.1 paper 列 |
| `ui/Scheme.kt` | 5–15 行 | `THEME_BLUE` / `THEME_AMBER` 及注释 | `THEME_INK` / `THEME_PAPER`（§2.1） |
| `ui/pages/AppearancePage.kt` | 21、48–50、96 行 | 「电子蓝 / 黑」「琥珀橘 / 黑」、`THEME_AMBER` / `THEME_BLUE` | 「墨黑 / 白」「纸白 / 黑」、`THEME_PAPER` / `THEME_INK` |
| `MainActivity.java` | 179–191、1008–1022 行 | 「全部深底，恒清 light flags」 | 按 uiMode 置 / 清 light flags；`setScheme` 调 `applySystemBars()`（§3.4） |
| `test/.../S4AgentConfigTest.kt` | 9–10、480–488 行 | `THEME_BLUE` / `THEME_AMBER` 断言 | 新常量与新语义（§7.5） |
| `test/.../AsciiThemeTest.kt` | 6–7、64–80 行 | `THEME_BLUE` / `THEME_AMBER` | `THEME_INK` / `THEME_PAPER` |

**核查后确认不需要改（保持原样）**

| 文件 | 位置 | 内容 | 结论 |
|---|---|---|---|
| `ui/LedgerScreen.kt` | 204、264、442、468、615、624、833 行 | `0x00000000` | 透明色（`Color.TRANSPARENT`），无彩色，保留 |
| `ui/Sidebar.kt` | 53 行 | `0x00000000` | 透明，保留 |
| `ui/ThemeOverlay.kt` | 46 行 | `glowColor and 0x00FFFFFF` | 取 alpha 通道，随 `t_glow` 自动换肤，保留 |
| `ui/PromptBarView.kt` | 109 行 | `Color.argb(128, red/green/blue(ink3))` | 由 `T.color.ink3` 派生，保留 |
| `ui/MenuPopover.kt` | 339 行 | 由 `T.color.selectedWash` 派生 | 保留 |
| `ui/QueueCardsView.kt` / `AgentScreen.kt` | `Color.TRANSPARENT` | 透明 | 保留 |
| `res/drawable/ic_*.xml` | 全部 | `@color/t_ink` + `@android:color/transparent` | 已走 token，保留 |
| `res/values/styles.xml` | 4–7 行 | `@color/t_bg` / `@color/t_accent` | 已走 token，保留 |
| `CrashActivity.java` | 35、38 行 | `#0E1116` / `#FF9A9A` | 不在范围（§6），保留 |
| `res/layout/widget.xml` / `res/drawable/widget_bg.xml` | 全部 | `#8E8E93` / `#FFFFFF` / `#1C1C1E` / `#2C2C2E` | 桌面小组件不在范围（§6），保留 |
| `app/assets/**` | 全部 | 旧 WebView 素纸 / 分类彩色 | WebView 降级路径不换肤（§6），不改 |
| `test/.../S4BookshelfTest.kt` | 96 行 | `Color.RED` | 测试夹具（生成非法封面），保留 |

### 8.5 改动上限

- `git diff --numstat`：**新增 ≤ 220 行 / 删除 ≤ 110 行**（含 `BwThemeTest.kt`）；超了先 `escalation`。
  说明：初版写「新增 ≤ 200 / 删除 ≤ 60」低估了删除量——两个 `tokens.xml` 各 25 行整行替换 + 3 行 alpha 变体共
  52 行删除是结构性必需，加上 `Scheme.kt` / `AppearancePage.kt` / `MainActivity.java` / 两个既有测试的替换行，
  实测 +199 / −98；据此把删除上限调到 110（实测 98 在限内）。
- 只允许改 §8.1 表中 8 个文件；改其它文件即越界，评审直接 `changes-required`。

### 8.6 假设（错了就停手，先 escalation）

1. 基线 main `e4a8223` 工作区干净（除 `PROJECT.md` 的 §12.29 需求追加，由协调者管理），324 例单测全绿。
2. `values-night` 仅由 `Configuration.UI_MODE_NIGHT_YES` 选中；`attachBaseContext` / `themeNightMode` / `AppearancePage`
   已保证两主题的 night 位固定（`MainActivity.attachBaseContext` 无条件覆盖）。
3. `MainActivity.applySystemBars()` 在 `onCreate` 与 `onConfigurationChanged` 均被调用；`Bridge.setScheme` 在 UI 线程执行。
4. 平台 `DatePickerDialog` / `AlertDialog` 不参与主题换肤（沿用 Material 深色），本轮不改。
5. 预览 `design/bw-theme/mock/index.html` 与 `.orca-outbox/bw-preview/index.html` 字节一致（SHA-256 相同）。
6. `cat` token 只用于圆点 / 构成条 / `▓` 字形，不用于正文文字。

### 8.7 未决问题

无阻塞项。§5.2 的 5 个对比度校正值与 §6 的「平台弹窗不换肤」为设计定稿；如评审有异议，按评审意见回到本 spec 修订。
