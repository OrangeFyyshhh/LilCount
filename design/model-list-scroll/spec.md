# 设置 → 智能体「模型配置」弹层：模型列表可滚动 + 可见滚动条

> 阶段：S1 设计（Codex） · 2026-12-21
> 需求源：`PROJECT.md §12.30`（用户逐条确认，提交 `cb1d592`）。
> 本项是既有界面的小修：**不要求 OpenMotion 视觉稿 / 截图**，**不新增设计 token**。实现以本 spec 为唯一合同。

## 0. 硬约束

1. **基准视口 390×844**，360dp 宽与刘海 / 挖孔沿用既有布局；只改模型列表内部，不改外框。
2. **两套主题同时成立**：`ink` 墨黑 / 白（`res/values/tokens.xml`，默认）与 `paper` 纸白 / 黑（`res/values-night/tokens.xml`）。
   所有颜色只经既有 `T.color.*` 在绘制时取色，不新增 color 资源、不新增 `T.*` 字段、不写 hex / ARGB 常量。
3. **不改范围**：`versionCode` / `versionName`、`package`、R8、Gradle 依赖、`AndroidManifest.xml`、`app/assets/**`、
   `docs/**`、`PROJECT.md`、`AGENTS.md`、其它设置项与弹层结构；不改列表高度 `240dp`、不改「最多渲染前 100 条」上限、
   不改 `共 N 个，继续输入筛选` 提示、不改任何既有文案。
4. **不动公共区**：不碰 `localStorage` / 数据库 schema / `save()` / `render*` 调度；配置读写与网络仍走既有
   `AgentPrefs` / `AgentModels` / `SettingsPage` 既有函数；不新增依赖。
5. **只改 §8.1 白名单文件**；新增 / 更新的测试断言必须在旧代码上失败（红），在新代码上通过（绿）。
6. **脱敏**：spec / 派单 / 消息 / 提交不含本机绝对路径、用户名、密钥（`AGENTS.md §10`）。

### 0.1 根因（合同背景，实现必须对症）

模型列表是 `SettingsPage.buildModelContent()`（`SettingsPage.kt:796–799`）里一个固定 240dp 的普通
`android.widget.ScrollView`，被包在 `BottomSheet` 的**外层普通 `ScrollView`**（`BottomSheet.kt:45–49`）与
`SheetPanel`（自定义 `FrameLayout`，`BottomSheet.kt:169–273`）之内。三处叠加导致现状：

1. **外层 ScrollView 抢手势**：平台 `ScrollView.onInterceptTouchEvent` 在纵向位移超过 touch slop
   （8dp，`T.gesture.slop`）后**无条件**拦截纵向 MOVE，不检查子 View 是否可滚。外层 `ScrollView` 是内层列表的祖先，
   它的 `onInterceptTouchEvent` 先于内层列表的滚动处理执行 → 内层列表收到 `ACTION_CANCEL`，实际滚的是弹层表单内容
   （外层内容不满屏时则什么都不滚）。所以列表内上下滑**滚不动列表**。
2. **SheetPanel 在列表顶端把下滑判成拖弹层**：`SheetPanel.onInterceptTouchEvent`（`BottomSheet.kt:209`）在
   `dy > slop && abs(dy) > abs(dx) && !canScrollUp(this)` 时开始拖弹层；列表在顶端（`scrollY == 0`）时
   `canScrollUp(panel)` 为 `false` → 列表内下滑直接拖动 / 关闭弹层。另：`canScrollUp(v)` 递归扫描**全部**后代
   （`BottomSheet.kt:183–189`），一旦列表变可滚（`scrollY > 0`），它会把列表的滚动位置也算成「弹层内容可回滚」，
   从而在列表**外**向下拖时也拒绝拖弹层——旧代码列表根本滚不动，这个问题未被触发过，本次必须一起处理。
3. **没有可见滚动条**：内层列表 `isVerticalScrollBarEnabled = false`（`SettingsPage.kt:796`），外层弹层
   `ScrollView` 同样关闭（`BottomSheet.kt:48`）；没有任何自绘指示器。

### 0.2 方案摘要

- 把内层列表换成新的 `ModelListScrollView`（`ScrollView` 子类，实现标记接口 `SheetIsolatedScroll`）：
  1. `ACTION_DOWN` 时对父级 `requestDisallowInterceptTouchEvent(true)`，**从按下到抬手整个手势**都由列表独占，
     外层 `ScrollView` 与 `SheetPanel` 均不拦截（沿用 `PromptBarView.kt:89` 的既有写法）；
  2. 在 `dispatchDraw` 里于子内容之后自绘**垂直滚动条 overlay**（轨道 `T.color.sep`、滑块 `T.color.ink2`），
     内容溢出时显示、不溢出不画、无渐隐 / 无新增动效；几何由纯函数 `modelListThumb` 计算；
  3. 固定高度 `240dp`、行结构 / 行点击 / 过滤 / 100 条上限 / 提示全部不动。
- `BottomSheet.kt` 仅加一个空标记接口 `SheetIsolatedScroll`，并在 `SheetPanel.canScrollUp(v)` 首行
  `if (v is SheetIsolatedScroll) return false`：列表手势由列表自己隔离，列表的滚动位置不再影响**列表外**的弹层拖拽。
  弹层其余代码（尺寸 / 动画 / 拦截 / 关闭阈值）一字不动。

## 1. 入口与页面

- **入口（不变）**：设置（`SidebarPageId.SETTINGS`）→「智能体」卡片 → 点「模型配置」行
  （`contentDescription = "智能体模型配置"`）→ 底部弹层「模型配置」（`BottomSheet`）→ 点「拉取模型」
  （或已有 `AgentPrefs` 模型缓存）→ 搜索结果下方的模型列表区域。
- **返回（不变）**：系统返回 / 弹层手势关闭仍走 `SettingsPage.onBackFromSheet()` → `modelSheet.dismiss()`；
  列表内手势不会触发返回或关闭弹层。
- **范围**：只改这个模型列表的滚动容器、手势与滚动条。弹层其余字段（配置列表 / 新增配置 / 配置名称 / 协议 /
  baseUrl / key / 默认模型 / 默认思考强度 / 拉取 / 测试 / 状态行 / 搜索 / ctxWindow / 高级 / 开关 /
  保存 / 设为当前 / 删除）与其它弹层（`BottomSheet` 的所有其它使用者）零变化。

## 2. 结构

View 层级（外 → 内；只把 ★ 处从 `ScrollView` 换成 `ModelListScrollView`，其余节点 / 命名 / 顺序不变）：

```
SettingsPage（BottomSheet 的 host，FrameLayout）
└ BottomSheet
  ├ backdrop（关闭遮罩，不变）
  └ SheetPanel（可拖拽关闭；高度上限 92% 屏高，不变）
    └ outer ScrollView（弹层表单滚动；无滚动条、overScroll NEVER，不变）
      └ column（padding 16dp，不变）
        ├ grabber / titleView「模型配置」
        └ contentHolder
          └ root LinearLayout(vertical)          ← SettingsPage.buildModelContent()
            ├ 配置列表行 /「新增配置」/ 配置名称 / 协议分段 / baseUrl / key
            ├ 默认模型 / 默认思考强度
            ├ opRow「拉取模型 / 测试模型」/ statRow
            ├ 搜索模型 EditText（"搜索模型"）
            ├ ★ ModelListScrollView            固定高度 c.dp(240f)、宽 MATCH_PARENT、topMargin T.space.xs
            │ └ rows LinearLayout(vertical)     modelRowsHost（id/字段名不变）
            │   └ 模型行 × min(过滤后数量, 100)  每行 minHeight T.size.touch=44dp，行内 TextView 标签
            ├ modelCountHint                    >100 时「共 N 个，继续输入筛选」
            └ ctxWindow / 高级 / 超时 / maxTokens / 两个开关 / 保存 / 设为当前 / 删除
```

- **滚动容器**：保留 240dp 固定高度内滚区域；不改成整页 / 整弹层滚动，不改高度、不改 `topMargin`。
  `ModelListScrollView` 仍直接持有 `rows`，`rows` 仍作为 `modelRowsHost` 由 `updateModelResults()` 增删行。
- **滚动条**：不新增 View 子节点、不占布局宽度；由 `ModelListScrollView.dispatchDraw(canvas)` 在
  `super.dispatchDraw(canvas)` 之后调用 `drawScrollbar(canvas)` 画在列表右内缘（overlay）。平台滚动条保持关闭
  （`isVerticalScrollBarEnabled = false`），`overScrollMode = View.OVER_SCROLL_NEVER` 保持。
- **节点命名**：`ModelListScrollView`（Kotlin `internal class`，顶层，位于 `SettingsPage.kt`）；
  `rows` / `modelRowsHost` / `modelCountHint` / `updateModelResults()` 名称不变；不新增 id、不新增布局 XML。

## 3. 交互与状态

### 3.1 既有列表行为（必须保持不变）

| 既有行为 | 现状（合同） |
|---|---|
| 拉取 / 缓存 | 拉取成功：`cachedModels = models`、`cachedTruncated`、写 `AgentPrefs.putModelsCache`、状态行文案不变；失败 / 取消 / 测试 / 缓存读取逻辑不变。 |
| 搜索过滤 | `updateModelResults()`：`q = modelSearch.trim().lowercase()`；`q` 为空用全部，否则 `id.lowercase().contains(q)`；不清空 / 不过滤历史缓存。 |
| 条数上限与提示 | 只渲染 `filtered.take(100)`；`filtered.size > 100` 时 `modelCountHint = "共 ${filtered.size} 个，继续输入筛选"`，否则空串。 |
| 行内容 | 标签 = `m.id` + （`m.ctx > 0` 时 `" · " + ctxLabel(m.ctx)`，`ctxLabel`: `>=1000` 显示 `${ctx/1000}K` 否则 `$ctx`）；行 `minHeight = T.size.touch`、`contentDescription = "模型 ${m.id}"`、标签 `T.font.caption / T.color.ink2`、内边距 4dp 不变。 |
| 点选回填 | 点击行：`editModel = m.id`；`editCtx = AgentModels.ctxWindowForSelection(m.ctx, editCtx.toIntOrNull() ?: 128000).toString()`；`refreshModelSheet()`。 |
| 弹层重建 | `refreshModelSheet()` 重新 `buildModelContent()`（新 `ModelListScrollView`，滚动位置回 0）；配置切换 / 协议 / 强度 / 清 key / 保存 / 设为当前 / 删除等触发它的路径不变。 |

### 3.2 手势与滚动条（本次新增 / 修改）

| 事件 / 状态 | 规则（可判定） |
|---|---|
| `ACTION_DOWN` 落在列表区域内（任意行、行间空白、右缘滚动条带） | `ModelListScrollView.dispatchTouchEvent` 在 `super.dispatchTouchEvent` 之前执行 `parent?.requestDisallowInterceptTouchEvent(true)`。该调用逐级上传到 `SheetPanel`（及更外层），使本次手势（直到 UP / CANCEL）的所有祖先跳过 `onInterceptTouchEvent`；后续 MOVE / UP 不再到达 `SheetPanel.onInterceptTouchEvent` 与 outer `ScrollView.onInterceptTouchEvent`。**不新增状态变量**，系统在 UP / CANCEL 自动清标志。 |
| 列表内纵向拖动（上 / 下） | 只滚动列表：`scrollY` 随拖动与 fling 变化，`rows` 在 240dp 视口内平移；到顶 / 到底后（`scrollY` 被夹在 `[0, rows.height - 视口]`）继续拖不产生 overscroll 光晕、不滚动 outer `ScrollView`、不改变 `SheetPanel.translationY`、不关闭弹层。到边界后反向拖动立即生效；首行与末行均可达。 |
| 列表内点击模型行 | 位移 < slop 时 `ModelListScrollView` 不拦截，行 `onClick` 正常触发（回填逻辑同 §3.1）。 |
| 列表内横向拖动 | 不滚动、不拖弹层（列表无横向滚动）；行为与现状一致。 |
| 列表内滑动中手指移出列表边界 | 手势仍由列表持有（disallow intercept 持续整个手势），不转交弹层 / outer。 |
| 手指落在列表外（标题 / grabber / 字段 / 按钮 / 其它空白 / 弹层外列表区） | 既有逻辑完全不变：outer `ScrollView` 滚动弹层内容；在 outer 内容顶向下拖 → `SheetPanel` 下拉（`dy > slop`、`abs(dy) > abs(dx)`、`!canScrollUp(panel)`）→ 随位移移动 `translationY`，`> 30% 高` 或 fling 速度 `> T.gesture.fling` 时 `dismiss()`。**即使内层列表 `scrollY > 0`**，列表外向下拖也必须能拖弹层（`canScrollUp` 跳过 `SheetIsolatedScroll` 子树）。outer 自身 `scrollY > 0` 时仍按旧逻辑先滚 outer、不拖弹层（不变）。 |
| 列表滚到边界 | 列表内手势始终独占，到顶 / 到底不把剩余位移交给 outer / `SheetPanel`；反向拖动立即可滚回。 |
| 滚动条可见性 | 当且仅当 `rows.height > 视口高度（height - paddingTop - paddingBottom）` 时绘制轨道 + 滑块；不溢出（含空列表、不足一屏、恰好一屏）不绘制任何滚动条像素。无渐隐 / 淡出 / 延时 / 动画：溢出期间（静止、顶端、底端、拖动中）始终可见。 |
| 滚动条位置 | 同一帧按当前 `scrollY`、`rows.height`、`height` 现算（无缓存状态）：`scrollY = 0` 时滑块顶与轨道顶对齐；`scrollY = 内容高 - 视口` 时滑块底与轨道底对齐；中间按比例线性移动。`scrollY` 越界由 `ScrollView` 夹取，纯函数再 `coerceIn` 兜底。 |
| 滚动条交互 | 纯指示器：不消费触摸、不可拖拽；在滚动条带按下仍按「列表区域内」规则由列表接管滚动，不拖弹层。 |
| 内容变化（搜索过滤 / 清空搜索 / 重新渲染） | 沿用同一个 `ModelListScrollView` 与 `rows`：`host.removeAllViews()` + 重加行后，下一次绘制按新 `rows.height` 判定显隐与几何；过滤后不足一屏 → 滚动条消失；过滤后仍溢出 → 滚动条按新比例更新；若原 `scrollY` 超出新范围，`ScrollView` 布局夹取 + 几何 `coerceIn` 兜底。 |
| `refreshModelSheet()` 重建 | 与现状一致：新建 content 与新的 `ModelListScrollView`，`scrollY` 从 0 开始。 |
| 主题切换 / Activity 重建 | 颜色在 `drawScrollbar` 每次绘制时经 `context.color(T.color.sep / T.color.ink2)` 现场取 token，随 `values` / `values-night` 自动换；无需监听或额外状态。 |
| 滚动条几何纯函数 | `modelListThumb(viewportPx, contentPx, scrollPx, trackPx, minThumbPx)` 按 §8.3 公式返回 `null`（不显示）或 `ModelScrollThumb(top, height)`；`top` 相对轨道顶。 |

## 4. 文案（定稿）

**无新增、无改动文案。** 全部沿用现状：

- 弹层标题「模型配置」；按钮「拉取模型」「测试模型」「取消」；状态行「共 N 个模型」「（已截断）」「拉取中…」「测试中…」
  「拉取失败 · …」「测试成功 · …」「测试失败 · …」等均不变。
- 搜索框 hint「搜索模型」；计数提示 `共 N 个，继续输入筛选`（`N = filtered.size`，仅 `> 100` 时显示）。
- 模型行标签 `id`（` · 32K` / ` · 128K` 等，`ctx > 0` 时）；`contentDescription = "模型 ${m.id}"`。
- 空态 / 无匹配：**不新增空态文案**，列表区保持 240dp 空白（与现状一致）。

## 5. 视觉（只用既有 token，无新增）

### 5.1 颜色（`T.color.*` → `res/values*/tokens.xml`，两主题均取既有值）

| 用途 | token | 资源 | ink（墨黑 / 白，`values`） | paper（纸白 / 黑，`values-night`） |
|---|---|---|---|---|
| 列表 / 弹层面（不变） | `T.color.surface` | `t_surface` | `#0C0C0C` | `#FFFFFF` |
| 滚动条轨道 | `T.color.sep` | `t_sep` | `#29FFFFFF`（白 16%） | `#29000000`（黑 16%） |
| 滚动条滑块 | `T.color.ink2` | `t_ink2` | `#FFB6B6B6` | `#FF4A4A4A` |

- **不新增 token / 不新增 color 资源 / 不手写色值**；不调整 alpha、不做渐变、不加阴影。
- 对比度（沿用 `design/bw-theme/spec.md §5.4`）：滑块 `ink2` 对 `surface` 为 ink `9.7:1` / paper `8.9:1`（远高于 4.5:1），
  两主题下均清晰可辨；轨道 `sep` 是 16% 前景灰的细轨，只作辅助，不承担可读性。
- 未选 `accent`（纯白 / 纯黑）当滑块：它与主按钮 / 选中态同级，过于抢眼；`ink2` 是既有的次强调文字色，
  层级合适且两主题对称。

### 5.2 尺寸与几何（dp；实现按 `resources.displayMetrics.density` 换算）

```
ModelListScrollView（overlay 坐标，单位 px = dp × density）
┌──────────────────────────────────────────────┐  ← height = 240dp（不变）
│  rows（内容，可上下滚动）                        │
│                                    ┌─┐  ← trackTop   = paddingTop + 4dp
│                                    │█│  ← thumbTop   = trackTop + thumb.top
│                                    │█│  ← thumbH     = clamp(trackH × viewport / content, 24dp, trackH)
│                                    │ │
│                                    └─┘  ← trackBottom= height - paddingBottom - 4dp
└──────────────────────────────────────────────┘
   rightInset = 4dp（右内缘），barW = 3dp
```

| 项 | 取值（全部来自既有 token / 既有尺寸摘要） |
|---|---|
| 宽度 | `barW = T.size.meter = 3dp` |
| 右内缘缩进 | `inset = T.space.xs = 4dp`；`left = width - paddingRight - inset - barW` |
| 轨道纵向范围 | `trackTop = paddingTop + inset`；`trackBottom = height - paddingBottom - inset`；`trackH = viewport - 2 × inset`（`viewport = height - paddingTop - paddingBottom`） |
| 圆角 | 半宽 pill：`r = barW / 2f`（≤ `T.radius.pill`），轨道与滑块同为圆角矩形 |
| 滑块高 | `thumbH = clamp(trackH × viewport / contentHeight, minThumb, trackH)`；`minThumb = T.space.xl = 24dp`（且不超过 `trackH`） |
| 滑块顶 | `thumbTop = trackTop + (trackH - thumbH) × y / range`；`range = contentHeight - viewport`；`y = scrollY.coerceIn(0, range)` |
| 显示条件 | `contentHeight > viewport` 才画（轨道 + 滑块）；否则 0 绘制 |
| 颜色 | 轨道 `T.color.sep`，滑块 `T.color.ink2`（见 §5.1） |
| 动效 | 无新增动效 / 无淡出；列表滚动的 fling 沿用平台 `ScrollView` 默认（`T.motion` 不改） |

- 几何以列表自身 `width / height / padding` 与 `rows.height`、`scrollY` 为准，不写死像素；360dp 宽、390dp 宽、
  横屏、刘海 / 挖孔下仅横向位置随宽度变化。
- **不改**行宽、行内边距（标签 4dp）、字号、换行、`rows` 子节点；滚动条以 overlay 方式画在右侧
  `[width - 7dp, width - 4dp]` 带内，**不新增 padding、不挤压文本**；长模型名照旧换行，可能在该 3dp 带内与滑块
  相叠（overlay 语义，接受）。
- 例：19 行、每行 44dp → 内容 836dp，视口 240dp，轨道 `232dp`，滑块高 ≈ `floor/float: 232 × 240 / 836 ≈ 66.6dp`，
  顶端时 `thumbTop = trackTop`；100 行时按 24dp 最小高夹取。

## 6. 空态 / 异常 / 边缘

| 场景 | 行为 |
|---|---|
| 未拉取、无缓存（0 模型） | `rows` 无子节点 → 不画滚动条；240dp 空白列表区照旧；区域内上下拖不滚、不拖弹层、不产生 overscroll 光晕。 |
| 搜索无结果 | `rows` 清空 → 滚动条消失；提示行为空；列表区 240dp 空白；清空搜索后按结果恢复。 |
| 内容不足一屏（如 1–5 行，总高 < 240dp） | 不可滚；不画滚动条；行正常点击；列表区域内拖动仍被列表独占（不误拖弹层）。 |
| 内容恰好等于视口（`rows.height == viewport`） | 不画（仅 `>` 算溢出）。 |
| 内容溢出（如 19 行 / 100 行） | 画轨道 + 滑块；可滚到首行与末行（末行底边可完整进入 240dp 视口，无额外底部遮挡）；首尾行均可点选。 |
| 100+ 条 | 仍只渲染前 100 条；提示「共 N 个，继续输入筛选」不变；滚动条按 100 行实际内容高算。 |
| 搜索后内容变少且原 `scrollY` 过大 | `ScrollView` 布局既有夹取 + 几何 `coerceIn(0, range)` 兜底；不画 / 正确画，无残留像素（每帧现算）。 |
| 超长模型名 | 行高 WRAP_CONTENT、文字换行（现状）；`contentHeight` 取实测 `rows.height`，滑块比例自适应；文本不被裁切、行宽不变。 |
| `height == 0` / `viewport <= 0` / `rows.height == 0` / 无 child | `drawScrollbar` 直接返回，不除零、不崩溃（measure 前调用也安全）。 |
| 列表滚到顶后下拉 | 不关闭弹层、不复位、无 overscroll；抬手后在列表外重新按下 → 新手势正常走外层（系统已清 disallow 标志）。 |
| 列表内快速 fling | 仅列表滚动；`scrollY` 到边界即停（平台夹取），滚动条随帧更新。 |
| 列表内点击滚动条带 / 其下内容 | 触摸仍归列表；位移 < slop 时落在行上则正常点击；滚动条不消费事件。 |
| 多指 / 第二指落下 | 由平台 `ScrollView` 既有逻辑处理；不新增状态、不影响祖先。 |
| 列表内滑动中途手指越出列表 / 弹层边界 | 手势保持列表独占，不转交 outer / SheetPanel。 |
| 拉取进行中 / 取消 / 测试 / 失败 | 与现状一致：状态行变化、`refreshModelSheet()` 重建内容，新列表 `scrollY = 0`；滚动条按既有缓存行决定显隐。 |
| 配置切换 / 协议切换 / 强度切换 / 清 key / 保存 / 设为当前 / 删除 | 与现状一致；重建后新 `ModelListScrollView`，无状态泄漏。 |
| 360dp 宽 / 横屏 / 刘海 / 挖孔 | 列表 `MATCH_PARENT` 宽、固定 240dp 高；滚动条贴右内缘；外框既有 `safeTop / safeBottom` 不变。 |
| 墨黑 / 纸白两主题 | 绘制时取 `T.color.sep` / `T.color.ink2`；同一几何；随主题重建自动换色。 |
| WebView 降级 / 其它弹层（ConfirmCard 等） | 不在范围；`SheetIsolatedScroll` 仅被 `ModelListScrollView` 实现，`BottomSheet` 其它使用者行为不变。 |

## 7. 验收标准（可判定）

1. **结构**：`SettingsPage.buildModelContent()` 中模型列表是 `ModelListScrollView`；`LayoutParams` 为
   `MATCH_PARENT × c.dp(240f)`、`topMargin = c.dp(T.space.xs)`；`overScrollMode == View.OVER_SCROLL_NEVER`、
   `isVerticalScrollBarEnabled == false`；仍是 `rows` 的父节点且 `modelRowsHost = rows` 不变；行数 = `min(filtered.size, 100)`。
2. **手势隔离（单测）**：`ModelListScrollView` 收到 `ACTION_DOWN` 时父容器收到 `requestDisallowInterceptTouchEvent(true)`
   （录制型父容器可断言）；旧实现（普通 `ScrollView`）无此调用 → 红。
3. **列表内滚动只滚列表（Robolectric / 行为）**：240dp `ModelListScrollView` 内放 19 行（每行 ≥44dp），
   在列表内发 DOWN + 向上 MOVE + UP 后：列表 `scrollY > 0`；`SheetPanel.translationY` 保持 0（不被拖动 / 不关闭）；
   向下拖回顶端后再在顶端继续向下拖：列表 `scrollY == 0` 且 `SheetPanel.translationY == 0`；滚到底时 `scrollY`
   等于最大范围（末行可见）。旧实现（外层 `BottomSheet` + 普通内层 `ScrollView`）下相同事件无法达成 → 红。
4. **列表外仍可滚 / 可拖弹层**：列表先 `scrollTo(0, >0)`，然后在列表外（`SheetPanel` 顶部标题 / grabber 区域）向下拖
   `> slop`：新代码下 `SheetPanel.translationY > 0`（弹层被拖动）；若 `canScrollUp` 未跳过 `SheetIsolatedScroll`
   则该断言失败 → 红。列表外上滑仍滚动 outer `ScrollView`；outer 自身 `scrollY > 0` 时仍先滚 outer（不变）。
5. **滚动条显隐（纯函数 + 绘制）**：`modelListThumb(viewport, content, scrollY, trackPx, minThumb)`：
   `content <= viewport` / `viewport <= 0` / `trackPx <= 0` → `null`；`content = 836, viewport = 240, trackPx = 232,
   minThumb = 24` 时 `height ≈ 232×240/836`（在 `[24, 232]`）、`scrollY = 0 → top = 0`、
   `scrollY = 596 → top + height = 232`、中间值线性、越界 `scrollY` 被夹取；100 行时 `height = 24`。
   绘制（记录型 `Canvas` 或位图像素二选一）：溢出时画出 2 个圆角矩形——轨道 `T.color.sep`、滑块 `T.color.ink2`，
   `left = width - paddingRight - 4dp - 3dp`、宽 `3dp`、轨道 `top = paddingTop + 4dp`、`bottom = height - paddingBottom - 4dp`；
   内容 100dp（不足一屏）时绘制 0 次；滚到底时滑块底边 == 轨道底边。旧代码无该类 / 无自绘 → 红。
6. **双主题**：ink（`values`）与 paper（`values-night`，`@Config(qualifiers = "night")` 或直接查 token）下
   绘制取色分别为 `#29FFFFFF` / `#FFB6B6B6` 与 `#29000000` / `#FF4A4A4A`；绘制代码中无硬编码色值
   （`rg` 无新增 hex / `0xAARRGGBB` 颜色常量）；几何 / 缩进 / 粗细两主题一致。
7. **既有行为零回归**：搜索 / 过滤 / 无结果 / 清空、`take(100)` 与「共 N 个，继续输入筛选」、点选回填
   `editModel` 与 `editCtx = AgentModels.ctxWindowForSelection(m.ctx, editCtx.toIntOrNull() ?: 128000).toString()`、
   拉取 / 测试 / 取消 / 缓存、配置切换、保存 / 设为当前 / 删除、`refreshModelSheet()` 行为与旧代码一致
   （相关既有单测全绿；新增测试覆盖点选回填或由评审对照 diff 确认这些函数零改动）。
8. **命令验收**（S2 worker 交回前真实跑过并贴原始输出）：
   - `.\gradlew.bat testDebugUnitTest --no-daemon` → `BUILD SUCCESSFUL`，既有 327 例全过 + 新增
     `ModelListScrollTest` 全过（0 failures / 0 errors）。
   - `node --check app/assets/app.js` → exit 0（文件未改，仍跑）。
   - `git diff --numstat` 只含 §8.1 文件，满足 §8.7（超限逐项解释）。
   - `AGENTS.md §10.6` 三条 `git grep` 命令无输出；新增未跟踪文件另用等价 `rg` 核对无命中。
   - 签名包 `.\build.ps1 -Version 0.41.1` → `out/LilCount-0.41.1.apk`（由协调者 / 评审在合并后构建；
     worker 无签名凭据时不必构建，输出抹去凭据路径）。
9. **真机 / 模拟器冒烟（协调者 / 评审做）**：拉取 ≥19 个模型后列表右侧可见滚动条；列表内上下滑动可达首尾、
   首尾行可点选并回填模型名与 ctxWindow；列表内滑动弹层不跟随；列表外滑动仍滚 / 拖弹层；墨黑与纸白两主题下
   滚动条均清晰；搜索过滤后滚动条随结果显隐；列表高度仍约 240dp、仍最多渲染 100 条。
10. **脱敏**：spec / diff / 提交不含本机绝对路径、用户名、密钥（§10.6 三条命令 + 新增文件 `rg` 无命中）。

## 8. 影响面

### 8.1 文件所有权（单个 pi worker，独立 worktree，串行）

| 文件 | 改动 | 归属 |
|---|---|---|
| `app/src/com/orangefish/lilcount/ui/pages/SettingsPage.kt` | ① 仅 `buildModelContent()` 第 796 行：`val scroll = ScrollView(c).apply { … }` 换成 `val scroll = ModelListScrollView(c)`（LP / `modelRowsHost` / 后续行不动）；② 文件末尾新增顶层 `internal` 的 `ModelScrollThumb`、`modelListThumb`、`ModelListScrollView`（含 §8.2 方法）；③ 只补必要 import（`Canvas` / `Paint` / `MotionEvent` / `SheetIsolatedScroll`）。 | pi |
| `app/src/com/orangefish/lilcount/ui/BottomSheet.kt` | ① 新增 `internal interface SheetIsolatedScroll`（空标记）；② `SheetPanel.canScrollUp(v)` 首行加 `if (v is SheetIsolatedScroll) return false`。其余一字不动。 | pi |
| `app/src/test/java/com/orangefish/lilcount/ModelListScrollTest.kt`（新） | §8.4 的滚动相关测试（Robolectric `@Config(sdk = [34])`）；只新增文件。 | pi |

**明确不改**：`ui/T.kt`、`res/values/tokens.xml`、`res/values-night/tokens.xml`、`ui/pages/PageKit.kt`、
`ui/pages/*`（除 `SettingsPage.kt`）、`ui/*View.kt`、`agent/**`、`SettingsPage.kt` 的其它函数 / 字段 / 常量、
`AndroidManifest.xml`、`build.gradle.kts`、`settings.gradle.kts`、`gradle.properties`、`gradle/**`、`app/assets/**`、
`docs/**`、`design/**`（本 spec 除外，由 Codex 产出）、`PROJECT.md`、`AGENTS.md`、`MainActivity.java`、
`ui/Scheme.kt`、`UiFlags.kt`。

### 8.2 接缝签名（合同，勿改名 / 勿改签名；实现细节可自由决定）

`app/src/com/orangefish/lilcount/ui/BottomSheet.kt`（package `com.orangefish.lilcount.ui`）：

```kotlin
/** 自行隔离手势的嵌套滚动区：弹层拖拽不把它算作「内容可向上回滚」。 */
internal interface SheetIsolatedScroll
```

`SheetPanel.canScrollUp(v: View): Boolean` 首行：

```kotlin
if (v is SheetIsolatedScroll) return false
```

（`SheetPanel` 的 `onInterceptTouchEvent` / `onTouchEvent` / `onMeasure` / 动画 / 阈值全部不改。）

`app/src/com/orangefish/lilcount/ui/pages/SettingsPage.kt`（package `com.orangefish.lilcount.ui.pages`）：

```kotlin
internal data class ModelScrollThumb(val top: Float, val height: Float)

/** 内容不超过视口返回 null；top 相对轨道顶（px）。 */
internal fun modelListThumb(
    viewportPx: Int, contentPx: Int, scrollPx: Int, trackPx: Float, minThumbPx: Float
): ModelScrollThumb?

internal class ModelListScrollView(context: Context) : ScrollView(context), SheetIsolatedScroll {
    init {
        overScrollMode = View.OVER_SCROLL_NEVER
        isVerticalScrollBarEnabled = false
    }
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean   // DOWN → parent?.requestDisallowInterceptTouchEvent(true)
    override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) // super + invalidate()
    override fun dispatchDraw(canvas: Canvas)                   // super.dispatchDraw(canvas); drawScrollbar(canvas)
    internal fun drawScrollbar(canvas: Canvas)                  // 只读 height/padding/child.height/scrollY；现取 T.color.sep / T.color.ink2
}
```

- **wiring**：只有 `SettingsPage.buildModelContent()` 创建这个 view：`val scroll = ModelListScrollView(c)`，
  随后沿用原 `root.addView(scroll, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, c.dp(240f)).apply { topMargin = c.dp(T.space.xs) })`；
  `BottomSheet` 无需显式接线（`canScrollUp` 按接口类型判断）。其它页面 / 弹层不接。
- `drawScrollbar` 仅用 `context.color(T.color.sep)` / `context.color(T.color.ink2)` 取色；`Paint(Paint.ANTI_ALIAS_FLAG)`；
  不修改任何子 View、不新增 child、不写任何状态字段。

### 8.3 `modelListThumb` 精确公式（合同）

```
if (viewportPx <= 0 || contentPx <= viewportPx || trackPx <= 0f) return null
range = contentPx - viewportPx                 // > 0
y     = scrollPx.coerceIn(0, range)
h     = (trackPx * viewportPx / contentPx).coerceIn(minOf(minThumbPx, trackPx), trackPx)
top   = (trackPx - h) * y / range
return ModelScrollThumb(top, h)
```

`drawScrollbar(canvas: Canvas)`：

```
content = getChildAt(0) ?: return
viewport = height - paddingTop - paddingBottom
inset = context.dp(T.space.xs)                 // 4dp → px
barW  = context.dp(T.size.meter)               // 3dp → px
trackTop = paddingTop + inset
trackPx  = viewport - 2 * inset
thumb = modelListThumb(viewport, content.height, scrollY, trackPx.toFloat(), context.dp(T.space.xl).toFloat()) ?: return
left = width - paddingRight - inset - barW
r = barW / 2f
paint.color = context.color(T.color.sep);   canvas.drawRoundRect(left, trackTop, left + barW, trackTop + trackPx, r, r, paint)
paint.color = context.color(T.color.ink2);  canvas.drawRoundRect(left, trackTop + thumb.top, left + barW, trackTop + thumb.top + thumb.height, r, r, paint)
```

（若 `viewport <= 0` 或 `trackPx <= 0f` 自然由 `modelListThumb` 返回 `null`；`left` 可为负也不崩，按几何即可。）

### 8.4 测试（新增 `ModelListScrollTest.kt`；旧代码上必须红）

沿用既有 Robolectric `@RunWith(RobolectricTestRunner::class) @Config(sdk = [34])` + `org.junit` +
`RuntimeEnvironment.getApplication()`（同 `BwThemeTest` / `S4BookshelfTest`），**不新增测试依赖**。
至少覆盖：

1. **`modelListThumb` 纯几何**：`viewport <= 0` / `content <= viewport` / `trackPx <= 0` → `null`；溢出时
   `height ∈ [24dp, trackPx]` 且等于 `trackPx × viewport / content`；`scrollY = 0 → top = 0`；
   `scrollY = range → top + height = trackPx`；中段单调；`scrollY < 0` / `> range` 夹取；100 行 → 24dp 最小高。
2. **手势隔离**：录制型父容器包住 `ModelListScrollView`（加一个固定高度子 View），发 `ACTION_DOWN` →
   父容器记录到 `requestDisallowInterceptTouchEvent(true)`；旧实现无此行为 → 红。
3. **滚动条绘制**：`ModelListScrollView` measure/layout 为 e.g. 300×240（按 density 换算），子 View 高 836（溢出）→
   `drawScrollbar(recordingCanvas)`（`Canvas` 子类覆盖 `drawRoundRect` 记录参数，或位图像素校验）恰好 2 次：
   轨道 `T.color.sep`、滑块 `T.color.ink2`，`left / width / trackTop / bottom` 符合 §8.3；子 View 高 100 → 0 次；
   `scrollTo(0, 596)` 后滑块底 == 轨道底。
4. **`BottomSheet.canScrollUp` 集成**（锁 §8.1 第二处）：真实 `BottomSheet` + `ModelListScrollView` 放进
   `FrameLayout` host，`show()` 后测量 / 布局；列表先 `scrollTo(0, 100)`；在列表外（panel 顶部标题 / grabber）发
   DOWN + 向下 MOVE（`> slop`）→ 断言 `panel.translationY > 0`（旧 `canScrollUp` 不跳过 `SheetIsolatedScroll` 时
   保持 0 → 红）。若 Robolectric 下 `show()` 动画干扰，可先将 `panel.translationY = 0f` 后发事件；不要删除该覆盖。
5. **（建议）SettingsPage 结构**：用 `AgentPrefs.putModelsCache` 预置 19 个模型 + 打开弹层，断言模型列表是
   `ModelListScrollView`、`layoutParams.height == c.dp(240f)`、`rows.childCount == 19`（若成本高可放评审手工核对）。

**写入式验证**：新增测试在改动前代码上必须失败（旧代码没有 `ModelListScrollView` / `modelListThumb`；`canScrollUp`
集成用例在只加列表未改 `BottomSheet` 时也会红）。

### 8.5 假设（错了就停手，先 `escalation`）

1. 基线 main HEAD 为 `cb1d592` + 本 spec 提交；工作区干净；既有 327 例单测全绿。
2. 平台 `android.widget.ScrollView`（API 24–36）`onInterceptTouchEvent` 在纵向位移超 slop 后无条件拦截，
   不管子 View 是否可滚；后代 `requestDisallowInterceptTouchEvent(true)` 会传播到全部祖先并在 UP / CANCEL 清除。
3. 手势从列表内开始时，`SheetPanel.onInterceptTouchEvent` 在 DOWN 已返回 `false`（不拦截），列表的 disallow
   标志在其后设置，足以让后续 MOVE / UP 跳过 `SheetPanel` 与 outer `ScrollView` 的拦截。
4. `SheetIsolatedScroll` 只有 `ModelListScrollView` 实现；其它 `BottomSheet` 使用者（设置弹层、确认卡等）行为不变。
5. `updateModelResults()` 是 `rows` 内容的唯一写入方；`refreshModelSheet()` 重建内容（既有）；行最小高
   `T.size.touch = 44dp`；19 行（≥836dp）在 240dp 视口必溢出，≤4 行（≤176dp）必不溢出（测试用确定性高度）。
6. 既有 token 值即 `design/bw-theme/spec.md §5.1` 两列（`BwThemeTest` 已锁）；本项不新增 / 不改 token。
7. Robolectric 4.14.1（sdk 34）可用；不新增测试依赖；`app/build.gradle.kts` 不改。
8. 平台 fling / 速度跟踪 / 多指行为直接沿用 `ScrollView`，不自定义 fling、不新增定时器或状态机。
9. `ModelListScrollView` / `SheetIsolatedScroll` / `modelListThumb` / `ModelScrollThumb` 的命名与签名是合同；
   实现内部（Paint 复用、绘制顺序等）可自由决定。

### 8.6 未决问题

无阻塞项。设计定稿：滚动条 3dp 宽 / 右内缘 4dp / 轨道 `T.color.sep` / 滑块 `T.color.ink2` / 最小 24dp /
无渐隐 / 仅溢出时显示；列表内手势独占到抬手、到边界不交接；`canScrollUp` 跳过标记接口。若实现发现平台行为
与本假设冲突，先 `escalation`，不自行改合同。

### 8.7 改动上限

- `git diff --numstat`：**新增 ≤ 80 行 / 删除 ≤ 40 行（含新测试）**。新增测试文件属验收必需，预计会让总数
  超过 80：超出部分必须在 `worker_done` 逐项解释（区分「生产代码」与「测试断言 / 夹具」）；生产代码本身
  应 ≤ 60 新增 / ≤ 10 删除。超限且无法归因 → 先 `escalation`。
- 只允许改 §8.1 表中 3 个文件；改其它文件即越界。

### 8.8 期望对方产出（S2 worker）

1. 独立 worktree（`<feature>` 命名，基于含本 spec 的 main）中的上述 3 文件改动；冻结，不做任何 git 写操作。
2. `worker_done`：`--files-modified` + 原始自测输出（`.\gradlew.bat testDebugUnitTest --no-daemon` 用例数摘要、
   `node --check app/assets/app.js` exit 0、`git diff --numstat`、`AGENTS.md §10.6` 三条 `git grep` 输出、
   新增文件 `rg` 核对）、改动超限逐项解释、实际使用的模型；随后发 `merge_ready`。
3. 自测要求：先跑新增 `ModelListScrollTest`（确认在旧代码 / 未加 `BottomSheet` 接缝时红），再跑全套
   `testDebugUnitTest`；不跑签名构建（由协调者 / 评审合并后做）。
4. 有阻塞 / 越界 / 假设被推翻 → 向协调者（Codex 设计者会话）`escalation`，不自行改合同。
