# reader-toc · 阅读器目录：当前章居中 + 卡片颜色区分

> 阶段：S1 设计（Codex） · 2026-12-22
> 需求源：`PROJECT.md §12.31 R3`（用户逐条确认）。
> S1 基线：main `0bf6e5e`（`versionCode 44` / `versionName 0.41.1`，既有 334 例单测全绿）。
> S2 合并基线：main `cf7f531`（R2 自动切章 / 预加载已合并，`goToChapter(target, landAtEnd = false)` 为唯一切章入口；347/347 单测全绿）。
> 本项是既有 `ReaderScreen.openToc()` 的小改：**不出 OpenMotion 视觉稿 / 截图**（仅复用既有 token 的卡片底与反色高亮），
> **不新增设计 token**。实现以本 spec 为唯一合同。
> 兄弟 spec：`design/reader-auto-chapter/spec.md`（R2）、`design/reader-theme/spec.md`（R4）、
> `design/reader-settings/spec.md`（R5）；四者共享 `ui/ReaderScreen.kt`，实现串行，接缝见 §3.4 / §8.3。

## 0. 硬约束

1. **基准视口 390×844**；360dp 宽与刘海 / 挖孔沿用 `BottomSheet` 既有几何（不新增尺寸、不改弹层）。
2. **两套主题同时成立**：ink（墨黑 / 白，`res/values/tokens.xml`，默认）与 paper（纸白 / 黑，`res/values-night/tokens.xml`）。
   所有颜色只经既有 `T.color.*` 在**创建行时**取色，不新增 color 资源、不新增 `T.*` 字段、不写 hex / ARGB 常量、不新增彩色。
3. **不改范围**：`versionCode` / `versionName`、`package`、R8、Gradle 依赖、`AndroidManifest.xml`、`app/assets/**`、
   `docs/**`、`PROJECT.md`、`AGENTS.md`；不改 `BottomSheet.kt`、`T.kt`、`tokens.xml`、`SettingsPage.kt`、`agent/**`、
   `MainActivity.java`；不改阅读器正文 / 翻页 / 图片 / 进度 / 顶栏 / 底栏。
4. **不动数据**：不碰 `book_progress` / `lilcount.reader` / `localStorage` / `save()` / 任何数据库 schema；不新增状态字段。
5. **只改 §8.1 白名单文件**；新增测试断言在旧代码上必须失败（红），在新代码上通过（绿）。
6. **脱敏**：spec / 派单 / 消息 / 提交不含本机绝对路径、用户名、密钥（`AGENTS.md §10`）。

### 0.1 现状（合同背景）

`ReaderScreen.openToc()`（`ui/ReaderScreen.kt:953–986`）：

- 建一个 `ScrollView` + 竖向 `LinearLayout`，每章一个 `TextView`（`"{i+1}. {title}"`，当前章后缀 `" · 当前"`）；
- 当前章只把文字色设成 `T.color.accent`（`#FFFFFF` / `#0A0A0A`），无底色 → 与普通章（`T.color.ink`）差异小；
- 该 `ScrollView` 被 `BottomSheet` 放进其外层 `ScrollView` 的 `contentHolder`（`WRAP_CONTENT`）→ **它自身高度 = 内容高，永远不滚**；
  真正滚动的是 `BottomSheet` 自己的外层 `ScrollView`（`BottomSheet.kt:45–49`，内容 = grabber + 标题 + `contentHolder` + 16dp 内边距）；
- 打开目录时不做任何滚动 → 当前章在 100 章开外时，用户每次都要手动找。

## 1. 入口与页面

| 项 | 内容 |
|---|---|
| 入口（不变） | 阅读器中央控制层顶栏「目录」（`openToc()`）→ `BottomSheet` 底部弹层，标题 `目录 · 共 N 章` |
| 返回（不变） | 系统返回：`onBack()` 里 `tocOpen` 分支 `sheet?.dismiss()`，只关目录不关阅读页；关闭回调 `sheet = null; tocOpen = false` |
| 关闭（不变） | 点遮罩 / 下拉超过 30% / 下滑 fling / 点任一章节 → `sheet.dismiss()` |
| 范围 | 只改 `openToc()` 的列表构建、卡片样式与打开后的自动滚动；弹层外框、标题、grabber、遮罩、手势、返回键全部不变 |

## 2. 结构

View 层级（外 → 内；★ 为本次改动）：

```
ReaderScreen（BottomSheet 的 host，FrameLayout）
└ BottomSheet（不变）
  ├ backdrop（遮罩，不变）
  └ SheetPanel（可拖拽关闭；高度上限 92% 屏高，不变）
    └ outer ScrollView（目录真正的滚动容器；无滚动条、overScroll NEVER，不变）
      └ column（padding 16dp，不变）
        ├ grabber / titleView「目录 · 共 N 章」（不变）
        └ contentHolder
          └ ★ tocList: LinearLayout(vertical)      ← 直接作为 contentView，不再套一层无效的 ScrollView
            └ ★ 章节卡片 × chapters.length()        ← 每章 1 个 TextView（与现状同数量，无新增容器 View）
```

- **去掉内层 `ScrollView`**：旧代码的 `ScrollView` 在 `BottomSheet` 里高度为 `WRAP_CONTENT`，从不滚动，只是多一层 View；
  改为直接把 `LinearLayout` 传给 `BottomSheet(host, title, list) { … }`。**唯一滚动容器仍是 `BottomSheet` 的外层 `ScrollView`**
  （`BottomSheet.kt` 不改）。
- **节点命名**：`list`（局部变量，`LinearLayout`）、`row`（`TextView`）；不新增 id / 布局 XML / 类。
- **卡片**：每章就是一个 `TextView`：`background = rounded(填充色, dp(T.radius.card))`、`minHeight = dp(T.size.touch)`、
  `gravity = Gravity.CENTER_VERTICAL`、内边距 `dp(T.space.m)` 左右 / `dp(T.space.s)` 上下、`isClickable = true`、
  `contentDescription = text`；行 `LayoutParams(MATCH_PARENT, WRAP_CONTENT)`，除最后一行外 `bottomMargin = dp(T.space.s)`。
- **自动滚动**：`list` 挂一次性 `View.OnLayoutChangeListener`（首次布局后 `removeOnLayoutChangeListener` 自摘），
  沿父链找到第一个 `ScrollView`（即 `BottomSheet` 的外层 `ScrollView`）并 `scrollTo(0, tocCenterScroll(...))`（§8.3）。
  不新增字段、不新增定时器、不在滚动回调里做任何事。

## 3. 交互与状态

### 3.1 打开目录（本次新增：自动居中）

| 步骤 | 规则 |
|---|---|
| 1 | 点「目录」→ `openToc()`：`tocOpen` 防重入不变；按 `chapters` 顺序建卡片，`i == chapter` 的卡片为当前章样式（§5） |
| 2 | `sheet = BottomSheet(this, "目录 · 共 ${chapters.length()} 章", list) { sheet = null; tocOpen = false }`；`sheet?.show()` |
| 3 | `list` 首次布局完成时（`list.height > 0` 且外层 `ScrollView.height > 0`）执行一次：`sv.scrollTo(0, tocCenterScroll(rowTop, row.height, sv.height, sv.getChildAt(0).height))`，随后自摘监听 |
| 4 | 滚动完成后用户可自由上下滑（外层 `ScrollView` 既有手势）；监听已摘，不再抢滚动位置 |

- `rowTop` = 当前章卡片相对外层 `ScrollView` 内容坐标的顶部（沿 `parent` 累加 `top` 到 `sv` 为止，含 grabber / 标题 / 内边距）。
- 目标：**当前章卡片垂直中心 == 目录滚动视口垂直中心**；首章 / 末章 / 内容不足一屏时按 §8.3 夹取（贴边）。
- 不播动画（`scrollTo` 直接到位）：打开即到位，无"先闪顶部再滚下去"；不新增过渡（`design-spec.md §4.3` 的动效约束针对新增过渡，本项不新增）。
- 若 `sv` 或 `list` 尚未有高度（首次布局前）：监听保留到下一次布局，不滚动、不报错。
- `chapter` 越界 / `chapters` 为空：无当前行 → 不滚动，目录照常显示（§6）。

### 3.2 点选章节（既有行为，原样保留）

点任一行 → `sheet?.dismiss()` → `goToChapter(i)`（R2 接缝：唯一切章入口，命中 `chapterCache` 走 `showCached`、否则 `chapter = i; loadChapter(0, false)`；跳目标章开头）。
当前章卡片也可点（重新加载本章开头，既有行为，不改）。

### 3.3 长目录 / 长标题

- **超长目录**（如 1000 章）：仍是一次 `for` 循环建 N 个 `TextView`（与现状同数量，不新增容器 / 嵌套布局 / 二次遍历）；
  不引入 `RecyclerView` / 分页 / 懒加载依赖（"不新增依赖"红线；打开耗时与现状同级，新增开销仅一次 `scrollTo`）。
- **长标题**：`TextView` 默认换行（不设 `maxLines` / 不 `ellipsize`），卡片高度 `WRAP_CONTENT` 随之增长；不截断、不横向滚动。
- **字号**：行文字 `T.font.body`（15sp，随系统字体缩放）；卡片 `minHeight = 44dp` 且 `WRAP_CONTENT`，大字号下换行不裁切。

### 3.4 与 R2 / R4 / R5 的接缝（不重复造轮子）

| 兄弟项 | 本项依赖 / 提供 | 约定 |
|---|---|---|
| R2 自动切章 | 本项只读 `chapter`（当前章索引）与 `chapters` | R2 更新 `chapter` 后，下次打开目录自动高亮 + 居中到新章；本项不改 `chapter` 的推进逻辑 |
| R4 白天 / 夜晚 | 本项颜色全部在 `openToc()` 每次新建卡片时经 `context.color(T.color.*)` 现取 | R4 若引入阅读器局部调色板：只需把 `openToc()` 内取色改为阅读器取色函数（**仅 `openToc` 内 4 处取色点**：`applyFont` 色、卡片底、`surface2` 底、`onAccent` 字），结构 / 几何不变；R4 在目录打开时切主题：直接 `sheet?.dismiss(immediate = true)` 后重开即可重新取色，本项不缓存颜色 |
| R5 翻页格式 / 设置面板 | 本项只用 `goToChapter(i)` 跳章（R2 接缝），不改顶栏控件、不改 `BottomSheet` | R5 若把翻页改为滚动模式，只需保持 `goToChapter(i)` 这条路径可用（或在 `loadChapter` 内部分流）；R5 的设置入口不占用「目录」按钮 |
| `BottomSheet.kt` | **不改**（不新增标记接口、不改手势 / 高度 / 动画） | 目录卡片可点、可滚；弹层原有下拉关闭 / 返回键行为不变 |

## 4. 文案（定稿）

| 位置 | 文案 |
|---|---|
| 弹层标题 | `目录 · 共 N 章`（不变） |
| 章节卡片（普通） | `{i+1}. {title}`（`i` 从 0 起；如 `3. 第三章 归途`） |
| 章节卡片（当前章） | `{i+1}. {title} · 当前`（保留既有文字标识与 `contentDescription`） |
| 标题为空 / 空白 | 回退 `第 {i+1} 章`（与顶栏 `chapterTitle()` 同一口径），如 `3. 第 3 章` |

**无新增文案、无删除文案**；数字格式沿用现状（序号 `i+1` 无千分位，弹层标题章数无千分位）。

## 5. 视觉（只引用既有 token，无新增）

### 5.1 颜色（`T.color.*` → `res/values*/tokens.xml`，两主题均取既有值）

| 用途 | token | ink（墨黑 / 白） | paper（纸白 / 黑） | 对比度（`design/bw-theme/spec.md §5.4`） |
|---|---|---|---|---|
| 弹层面（不变） | `T.color.surface` | `#0C0C0C` | `#FFFFFF` | — |
| 普通卡片底 | `T.color.surface2` | `#141414` | `#ECECEC` | 与弹层面同族内块（既有「内块 / 选中行」语义） |
| 普通卡片字 | `T.color.ink` | `#F2F2F2` | `#0A0A0A` | 16.5:1（ink）/ 16.8:1（paper） |
| **当前章卡片底（反色）** | `T.color.accent` | `#FFFFFF` | `#0A0A0A` | 与普通卡底明度差 18:1，肉眼一眼区分 |
| **当前章卡片字** | `T.color.onAccent` | `#050505` | `#FFFFFF` | 20.4:1（ink）/ 19.8:1（paper） |

- 当前章 = **整卡反色**（`accent` 底 + `onAccent` 字），与 app 既有选中态同一语义（`PageKit.segmented` / `LibraryPage` 的「已就绪」chip / `LedgerScreen` 选中格 都是 `accent` + `onAccent`）；
  其余章节 = 统一 `surface2` 底 + `ink` 字。**不新增 token、不手写色值、不加描边 / 阴影 / 渐变 / 彩色**。
- 普通卡片不加 1dp 描边（`surface2` 在 `surface` 上已可辨，纸白下 `#ECECEC` 对 `#FFFFFF`、墨黑下 `#141414` 对 `#0C0C0C`），保持最少代码。
- 不用「`accent` 文字 + 无底色」的旧做法（差异小，用户要求「明显不同」）。

### 5.2 尺寸与几何（dp，全部既有 token）

| 项 | 取值 | 来源 |
|---|---|---|
| 卡片圆角 | 6dp | `T.radius.card` |
| 卡片左右内边距 | 12dp | `T.space.m` |
| 卡片上下内边距 | 8dp | `T.space.s` |
| 卡片最小高 | 44dp | `T.size.touch` |
| 卡片间距（行 `bottomMargin`） | 8dp（最后一行 0） | `T.space.s` |
| 卡片宽度 | `MATCH_PARENT`（弹层 column 已有 16dp 左右内边距 → 390 宽时 358dp，360 宽时 328dp） | `BottomSheet.kt` 既有 |
| 行字体 | `T.font.body`（15sp / 400 / monospace），当前章与普通章**同字号同字重** | 避免「当前」标记移动导致重排 |

```
┌─ SheetPanel（surface）──────────────────────────┐
│  ▁▁▁ grabber                                      │
│  目录 · 共 12 章                                   │
│  ┌────────────────────────────────────────────┐  │
│  │ 1. 序章                                    │  │  ← surface2 底 / ink 字 / 圆角 6dp
│  └────────────────────────────────────────────┘  │
│  ┌────────────────────────────────────────────┐  │
│  │ 2. 第二章                                  │  │  ← 同上
│  └────────────────────────────────────────────┘  │
│  ┌────────────────────────────────────────────┐  │
│  │ 3. 第三章 归途 · 当前                       │  │  ← accent 底 / onAccent 字（反色，当前章）
│  └────────────────────────────────────────────┘  │
│  ┌────────────────────────────────────────────┐  │
│  │ 4. 第四章                                  │  │  ← surface2 底 / ink 字
│  └────────────────────────────────────────────┘  │
└───────────────────────────────────────────────────┘
  打开时：当前章卡片（第 3 章）中心对齐弹层滚动视口中心
```

## 6. 空态 / 异常 / 边缘

| 场景 | 行为 |
|---|---|
| 空目录（`chapters.length() == 0`） | 列表无卡片，弹层标题 `目录 · 共 0 章`，不滚动、不崩溃（与现状一致；阅读器本身已拦截 0 章书） |
| 当前章是首章（`chapter == 0`） | `tocCenterScroll` 夹到 `0` → 卡片贴视口顶部（无法再上滚） |
| 当前章是末章 | 夹到 `contentHeight - viewport` → 末张卡片底边贴视口底部 |
| 目录不足一屏（`contentHeight <= viewport`） | `scrollY == 0`，无滚动 |
| 目录只有 1 章 | 同上，单张卡片反色高亮 |
| 当前章在中间 | 卡片中心 == 视口中心（±1px 取整误差） |
| 超长标题（> 60 字） | 卡片内自动换行、`WRAP_CONTENT` 增高，不截断、不横向滚动；居中按实际行高计算 |
| 标题为空串 / 空白 | 回退 `第 {i+1} 章`（§4） |
| 超长目录（> 500 / 1000 章） | 一次性建 N 个 `TextView`（同现状），打开后可滚到首尾；当前章居中一次到位 |
| 系统大字号 | 文字随 sp 缩放；卡片 `minHeight 44dp` + `WRAP_CONTENT`，换行不裁切 |
| 360dp 宽 | 卡片宽 `MATCH_PARENT`，`scrollWidth == clientWidth`；无横向滚动 |
| 刘海 / 挖孔 | 沿用 `BottomSheet` 既有安全区处理，不改 |
| 当前章与 `chapter` 越界（`chapter >= chapters.length()`） | 无当前行：不滚动，所有卡片普通样式（不崩溃） |
| 某章 `chapters.optJSONObject(i)` 为 null | 跳过该章（与现状一致），当前行按对象引用定位，不靠下标 |
| 弹层已开时再点「目录」 | `tocOpen` 直接 return（不变） |
| 打开后立刻手动滚动 | 监听已自摘，不抢滚动位置 |
| 返回键 | 只关目录、不关阅读页（不变） |
| 墨黑 / 纸白两主题 | 取色见 §5.1；两主题下当前章与普通章均可一眼区分 |

## 7. 验收标准（可判定）

1. **当前章居中（单测，纯函数）**：`tocCenterScroll(rowTop, rowHeight, viewport, contentHeight)`：
   中间行返回 `rowTop + rowHeight/2 - viewport/2`；结果始终 `∈ [0, max(0, contentHeight - viewport)]`；
   `contentHeight <= viewport` 或 `viewport <= 0` 或 `rowHeight <= 0` 返回 `0`。
2. **当前章居中（Robolectric 行为）**：构造 `ReaderScreen`，注入 `chapters`（如 30 章）与 `chapter = 15`，调 `openToc()` 并对 host 做
   390×844 布局后：外层 `ScrollView.scrollY` == `tocCenterScroll(当前行 top, 当前行 height, sv.height, sv.getChildAt(0).height)` 且 `> 0`；
   旧代码 `scrollY == 0` → 红。`chapter = 0` 时 `scrollY == 0`；`chapter = 29` 时 `scrollY == contentHeight - sv.height`（夹取）。
3. **卡片反色（Robolectric）**：当前章卡片 `(row.background as GradientDrawable).color?.defaultColor == ctx.color(T.color.accent)`，
   `row.currentTextColor == ctx.color(T.color.onAccent)`；其余卡片底 == `ctx.color(T.color.surface2)`、字 == `ctx.color(T.color.ink)`；
   当前章 `text` 以 ` · 当前` 结尾，其余不以 ` · 当前` 结尾。旧代码无卡片背景（`background == null`）、当前章字为 `accent` → 红。
4. **几何**：所有卡片 `background` 为 `GradientDrawable`、圆角 `ctx.dp(T.radius.card)`；`minHeight == ctx.dp(T.size.touch)`；
   `paddingLeft/Right == ctx.dp(T.space.m)`、`paddingTop/Bottom == ctx.dp(T.space.s)`；相邻卡片 `bottomMargin == ctx.dp(T.space.s)`，最后一行 0。
5. **文案**：第 `i` 章卡片文本 == `"{i+1}. {title}"`（当前章追加 ` · 当前`）；标题为空串时 == `"{i+1}. 第 {i+1} 章"`。
6. **点选跳章（既有行为）**：点第 `i` 行后 `chapter == i`（经 `goToChapter(i)`，缓存命中走 `showCached`、未命中走 `loadChapter(0, false)`），`sheet.dismiss()` 被调用（目录关闭）。
7. **无新增 token / 色值**：`openToc` 段与 `tocCenterScroll` 内无 hex / `0xAARRGGBB` 常量；只出现 `T.color.accent / onAccent / surface2 / ink`；
   `T.kt`、`tokens.xml`、`BottomSheet.kt` 零改动。
8. **双主题**：ink 与 paper 下 `ctx.color(...)` 分别取 §5.1 表中的值（由既有 token 决定，无需额外代码）。
9. **长标题 / 长目录**：长标题卡片 `maxLines == Int.MAX_VALUE`、`ellipsize == null`（默认换行）；1000 章时 `list.childCount == 1000`、无额外容器 View。
10. **命令验收**（S2 worker 交回前真实跑过并贴原始输出）：
    - `.\gradlew.bat testDebugUnitTest --no-daemon` → `BUILD SUCCESSFUL`，既有 334 例 + 新增 `ReaderTocTest` 全过（0 failures / 0 errors）。
    - `node --check app/assets/app.js` → exit 0（未改，仍跑）。
    - `git diff --numstat` 只含 §8.1 白名单文件，满足 §8.7 改动上限。
    - `AGENTS.md §10.6` 三条 `git grep` 命令无输出；新增未跟踪文件另用等价 `rg` 核对无命中。
    - 签名包 `.\build.ps1 -Version 0.41.1` 由协调者 / 评审在合并后构建（worker 不构建）。
11. **模拟器 / 真机冒烟（协调者 / 评审做）**：墨黑 / 纸白两套主题下打开目录：当前章卡片反色且位于弹层视口中部；
    首章 / 末章贴边；点任一章目录关闭并跳到该章开头；长标题换行；目录内上下滑可到首尾；返回键只关目录。
12. **脱敏**：spec / diff / 提交不含本机绝对路径、用户名、密钥（§10.6 三条命令 + 新增文件 `rg` 无命中）。

## 8. 影响面

### 8.1 文件所有权（单个 pi worker，独立 worktree，串行）

| 文件 | 改动 | 归属 |
|---|---|---|
| `app/src/com/orangefish/lilcount/ui/ReaderScreen.kt` | ① 重写 `openToc()`（`ui/ReaderScreen.kt:953–986`，§8.3）；② 文件末尾新增顶层 `internal fun tocCenterScroll(...)` 与 `private fun tocScrollAncestor(...)`；③ 只补必要 import（`rounded` / `ScrollView` / `View` / `Gravity` / `max` 已 import；若用 `GradientDrawable` 类型断言则不需在生产代码 import）。 | pi |
| `app/src/test/java/com/orangefish/lilcount/ReaderTocTest.kt`（新） | §8.4 的纯函数 + Robolectric 测试（`@Config(sdk = [34])`）。 | pi |

**明确不改**：`ui/BottomSheet.kt`、`ui/T.kt`、`res/values*/tokens.xml`、`ui/Scheme.kt`、`ui/Ui.kt`、`ui/pages/**`、
`agent/**`、`MainActivity.java`、`app/assets/**`、`AndroidManifest.xml`、`build.gradle.kts`、`settings.gradle.kts`、
`gradle.properties`、`gradle/**`、`docs/**`、`design/**`（本 spec 除外，由 Codex 产出）、`PROJECT.md`、`AGENTS.md`；
`ReaderScreen.kt` 中除 `openToc()` 与新增两个函数之外的任何行（含注释、空白）一字不动。

### 8.2 接缝签名（合同，勿改名 / 勿改签名；实现细节可自由决定）

`app/src/com/orangefish/lilcount/ui/ReaderScreen.kt`（package `com.orangefish.lilcount.ui`）：

```kotlin
/** 当前章卡片中心对齐目录视口中心所需的 scrollY；结果夹在 [0, max(0, contentHeight - viewport)]。 */
internal fun tocCenterScroll(rowTop: Int, rowHeight: Int, viewport: Int, contentHeight: Int): Int

private fun tocScrollAncestor(v: View): ScrollView?   // 沿 parent 上溯第一个 ScrollView（BottomSheet 外层）
```

`ReaderScreen.openToc()` 私有方法签名不变（`private fun openToc()`），`sheet` / `tocOpen` / `chapter` / `chapters` 字段不变。

### 8.3 `openToc()` 合同实现（伪代码，逐行为准）

```kotlin
internal fun tocCenterScroll(rowTop: Int, rowHeight: Int, viewport: Int, contentHeight: Int): Int {
    if (viewport <= 0 || rowHeight <= 0) return 0
    val maxScroll = max(0, contentHeight - viewport)
    return (rowTop + rowHeight / 2 - viewport / 2).coerceIn(0, maxScroll)
}

private fun tocScrollAncestor(v: View): ScrollView? {
    var p = v.parent
    while (p is View) {
        if (p is ScrollView) return p
        p = p.parent
    }
    return null
}

private fun openToc() {
    if (tocOpen) return
    tocOpen = true
    val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    val radius = context.dp(T.radius.card).toFloat()
    var current: View? = null
    val n = chapters.length()
    for (i in 0 until n) {
        val ch = chapters.optJSONObject(i) ?: continue
        val on = i == chapter
        val title = ch.optString("title", "").takeIf { it.isNotBlank() } ?: "第 ${i + 1} 章"
        val row = TextView(context).apply {
            text = (i + 1).toString() + ". " + title + if (on) " · 当前" else ""
            applyFont(T.font.body, if (on) T.color.onAccent else T.color.ink)
            background = rounded(context.color(if (on) T.color.accent else T.color.surface2), radius)
            minHeight = context.dp(T.size.touch)
            gravity = Gravity.CENTER_VERTICAL
            setPadding(context.dp(T.space.m), context.dp(T.space.s), context.dp(T.space.m), context.dp(T.space.s))
            isClickable = true
            contentDescription = text
            setOnClickListener {
                sheet?.dismiss()
                goToChapter(i)
            }
        }
        list.addView(row, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            if (i < n - 1) bottomMargin = context.dp(T.space.s)
        })
        if (on) current = row
    }
    list.addOnLayoutChangeListener(object : View.OnLayoutChangeListener {
        override fun onLayoutChange(v: View, l: Int, t: Int, r: Int, b: Int, ol: Int, ot: Int, or: Int, ob: Int) {
            val sv = tocScrollAncestor(v) ?: return
            if (sv.height <= 0 || v.height <= 0) return
            v.removeOnLayoutChangeListener(this)
            val cur = current ?: return
            var top = 0
            var p: View? = cur
            while (p != null && p !== sv) { top += p.top; p = p.parent as? View }
            sv.scrollTo(0, tocCenterScroll(top, cur.height, sv.height, sv.getChildAt(0).height))
        }
    })
    sheet = BottomSheet(this, "目录 · 共 ${chapters.length()} 章", list) {
        sheet = null
        tocOpen = false
    }
    sheet?.show()
}
```

要点（评审按此核对）：

- `list` 直接作 `contentView`（去掉无效内层 `ScrollView`）；`BottomSheet` 的 `contentHolder` 以 `MATCH_PARENT × WRAP_CONTENT` 持有它；
- `sv.getChildAt(0)` 是 `BottomSheet` 的 `column`（外层 `ScrollView` 的唯一子节点），`contentHeight` 取它的高度；
- `top` 累加到 `sv` 为止（含 grabber / 标题 / 内边距），与 `scrollTo` 的坐标系一致；
- 监听只滚一次并自摘；`sv.height <= 0` 时不摘，等下一次布局；
- 不改 `BottomSheet`、不加字段、不加定时器、不在 `onScrollChanged` 做任何事。

### 8.4 测试（新增 `ReaderTocTest.kt`；旧代码上必须红）

沿用既有 Robolectric `@RunWith(RobolectricTestRunner::class) @Config(sdk = [34])` + `org.junit` +
`RuntimeEnvironment.getApplication()`，**不新增测试依赖**。至少覆盖：

1. **`tocCenterScroll` 纯函数**：中间行居中；`contentHeight <= viewport` → 0；`viewport <= 0` / `rowHeight <= 0` → 0；
   首行 → 0；末行 → `contentHeight - viewport`；越界输入夹取。
2. **打开目录自动居中**（Robolectric）：`ReaderScreen(appCtx, null, { "[]" }, { _, _, _, _ -> null }, { _, _ -> null }, { false }, {}, {})`，
   反射写入 `chapters`（30 章 JSONArray，每章 `{"title":"第 i 章","chars":100,"href":"c"}`）与 `chapter`；反射调 `openToc()`；
   把 `ReaderScreen` 以 390dp×844dp 做 measure/layout（`View.MeasureSpec.EXACTLY`）；在 `ReaderScreen` 子树找 `ScrollView`（即 `BottomSheet` 外层）；
   断言 `sv.scrollY == tocCenterScroll(rowTop, row.height, sv.height, sv.getChildAt(0).height)` 且 `> 0`；
   `chapter = 0` 再开一次 → `sv.scrollY == 0`；`chapter = 29` → `sv.scrollY == contentHeight - sv.height`。
   （若 `BottomSheet.show()` 的 `panel.post` 动画干扰，可 `ShadowLooper.idleMainLooper()` 后 `panel.animate().cancel()`；不要删除该覆盖。）
3. **卡片反色与几何**（Robolectric）：当前章卡片 `background` 为 `GradientDrawable` 且 `color?.defaultColor == ctx.color(T.color.accent)`、
   `currentTextColor == ctx.color(T.color.onAccent)`；普通卡片底 `surface2`、字 `ink`；当前章 `text.endsWith(" · 当前")`、其余不以之结尾；
   圆角 `ctx.dp(T.radius.card)`、`minHeight == ctx.dp(T.size.touch)`、左右内边距 `ctx.dp(T.space.m)`、上下 `ctx.dp(T.space.s)`、
   非末行 `bottomMargin == ctx.dp(T.space.s)`、末行 0。
4. **点选跳章**（Robolectric）：点第 5 行 → `chapter == 5`；`sheet` 已请求关闭（`tocOpen` 在关闭回调后为 `false` 或 `sheet.isClosing`）。
5. **空标题回退 / 空目录**：标题空串 → `"{i+1}. 第 {i+1} 章"`；`chapters = []` 时 `openToc()` 不崩溃、列表 0 子节点。

**写入式验证**：`tocCenterScroll` 在旧代码上不存在（编译即红）；行为用例在旧代码上 `sv.scrollY == 0`、当前章 `background == null`
→ 断言失败（红）。`worker_done` 需说明红→绿。

### 8.5 假设（错了就停手，先 `escalation`）

1. S1 基线 main 为 `0bf6e5e` + 本 spec 提交；S2 合并基线 main 为 `cf7f531`（R2 已合并，含 `goToChapter(target, landAtEnd = false): Boolean`，`openToc()` 现有行点击已用 `goToChapter(i)`）；worktree 基于 `cf7f531`；既有 347 例单测全绿。
2. `BottomSheet` 把 `contentView` 放进 `contentHolder`（`MATCH_PARENT × WRAP_CONTENT`），其外层 `ScrollView` 是唯一滚动容器
   （`BottomSheet.kt:45–49, 76–80`）；`ScrollView.getChildAt(0)` 是 `column`；`contentView.parent` 链上第一个 `ScrollView` 就是它。
3. `View.layout()` 先 `onLayout`（子 View 已布局、`sv.height` 已定）再派发 `OnLayoutChangeListener` → 监听回调里 `sv.height / cur.height / cur.top` 均可读。
4. `ScrollView.onLayout` 不会把我们刚 `scrollTo` 的值覆盖回 0（首次布局 `isLaidOut()==false` 分支用的是当前 `mScrollY`；且 `scrollTo` 会夹在合法范围内）。
5. `GradientDrawable.getColor()`（API 24+）可用，`rounded(...)` 返回的 `GradientDrawable` 可直接取默认色（测试用）；`minSdk 24`。
6. `chapters` 每项为 `{title, chars, href}` 的 JSONObject（`BookParser` / `BookStore` 既有输出）；`chapter` 是 `ReaderScreen` 的私有字段。
7. 既有 token 值即 `design/bw-theme/spec.md §5.1`（`BwThemeTest` 已锁）；不新增 / 不改 token。
8. Robolectric 4.14.1（sdk 34）可用；`app/build.gradle.kts` 不改；不新增依赖。
9. 真实 `ReaderScreen` 构造可传入空 lambda（`listBooks` 返回 `"[]"`、`readChapter` 返回 `null`）；`openToc()` 不触发 `loadChapter`，
   只有点行才触发（点行用例可让 `readChapter` 返回 `null`，`stateHost` 显示错误不影响断言）。
10. 旧代码的 `openToc()` 只有 `ScrollView` + `LinearLayout` + `TextView`，无卡片背景、无滚动 —— 新增断言在旧代码上必红。
11. 命名与签名 `tocCenterScroll` / `tocScrollAncestor` 是合同；`openToc` 内部局部变量名、注释措辞可自由决定。

### 8.6 未决问题

无阻塞项。视觉已定稿：当前章 = `T.color.accent` 底 + `T.color.onAccent` 字（整卡反色）+ 保留 ` · 当前` 后缀；
普通章 = `T.color.surface2` 底 + `T.color.ink` 字；圆角 `T.radius.card`（6dp）、内边距 12dp / 8dp、卡间距 8dp、最小高 44dp；
打开时 `scrollTo` 直接居中（无动画）。若实现发现 `BottomSheet` 几何 / 监听时序推翻假设，先 `escalation`，不自行改合同。

### 8.7 改动上限

`git diff --numstat`：**新增 ≤ 120 行 / 删除 ≤ 40 行（生产代码）**；**含新测试 ≤ 250 行新增**。
只允许改 §8.1 的 2 个文件；改其它文件即越界；超限须在 `worker_done` 逐项解释（区分生产 / 测试），无法归因先 `escalation`。

### 8.8 期望对方产出（S2 worker）

1. 独立 worktree（名 `reader-toc`，基于含本 spec 的 main 最新）中上述 2 文件改动；冻结，不做任何 git 写操作。
2. `worker_done`：`--files-modified` + 原始自测输出（`.\gradlew.bat testDebugUnitTest --no-daemon` 用例数摘要、
   `node --check app/assets/app.js` exit 0、`git diff --numstat`、`AGENTS.md §10.6` 三条 `git grep` 输出、新增文件 `rg` 核对）、
   红→绿说明、超限逐项解释（如有）、实际使用的模型；随后发 `merge_ready`。
3. 自测要求：先跑新增 `ReaderTocTest`（确认在旧代码上红），再跑全套 `testDebugUnitTest`；不跑签名构建。
4. 有阻塞 / 越界 / 假设被推翻 → 向协调者（Codex 设计者会话）`escalation`，不自行改合同。
