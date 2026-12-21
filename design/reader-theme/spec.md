# 阅读器内置白天 / 夜晚模式（R4）

> 阶段：S1 设计（Codex） · 2026-12-22
> 需求源：`PROJECT.md §12.31 R4`（用户已确认口径）。
> 基线：main `0bf6e5e`。与 R2 / R3 / R5 共享 `ReaderScreen.kt`，**实现串行**；本 spec 给出颜色、状态与持久化接缝，
> 设置面板 UI 归 R5，R4 不重复造入口。

## 0. 硬约束

1. **只影响阅读器**：阅读模式只覆盖阅读器页面（正文、顶栏、底栏、目录弹层、阅读设置弹层、阅读器内加载/空态/错误态、
   图片占位与看图遮罩）。app 其它页面继续跟随全局 `ink / paper` 主题；app 全局主题切换机制（`Scheme.kt` /
   `MainActivity` / `AppearancePage.kt`）不改。
2. **零新增色值**：两套阅读配色只能来自既有 `app/res/values/tokens.xml`（`ink`：深底浅字）与
   `app/res/values-night/tokens.xml`（`paper`：浅底深字）。不新增 token、不写 hex / `Color.rgb` 字面量、
   不新增彩色/暖色/护眼黄、不新增字体与依赖。
3. **独立且可持久**：首次未手动选择 → 跟随当前 app 主题（墨黑 `ink` → 阅读夜晚；纸白 `paper` → 阅读白天）。
   用户手动选择后以阅读器设置为准（重启保持、所有书生效）；不改 app 主题、不删任何旧键。
4. **切换只换色**：切模式只改颜色并重绘，不重新解析章节、不重排分页、不改分页索引/章节/字符偏移，进度不丢。
5. **不改范围外**：不动 `versionCode/versionName`、`package`、R8、Gradle、`AndroidManifest.xml`、`app/assets/**`、
   `Scheme.kt`、`T.kt`、`tokens.xml`、`MainActivity.java`、`SettingsPage.kt`、`docs/**`、`PROJECT.md`、`AGENTS.md`。
6. **系统栏按现有行为**：阅读器不是沉浸式全屏，状态栏/导航栏仍由 `MainActivity.applySystemBars()` 按 **app 全局主题**
   着色与置/清 light flags；本项不改系统栏，不引入 `WindowInsetsController` 等越界修改。
7. **全局装饰层不跟随**：`ThemeOverlay`（微光 / 扫描线）与 `Toast` 仍使用 app 全局 token，属于 app 级层，本项不改。
8. **基准视口 390×844**：360dp 宽与刘海/挖孔沿用既有 `safeTop / safeBottom` 与布局，本项只换颜色，不改尺寸/间距。
9. **脱敏**：spec / 契约 / 消息不含本机绝对路径、用户名、密钥（`AGENTS.md §10`）。

## 1. 入口与页面

- **页面**：`ReaderScreen`（`app/src/com/orangefish/lilcount/ui/ReaderScreen.kt`），由 `MainActivity.mountNativeOverlays`
  挂在根容器上的全屏阅读层。打开/关闭、返回键、中央呼出控制栏、`目录`、`Aa` 全部保持既有行为。
- **切换入口**：阅读器控制栏内的**阅读设置面板**（R5 新增入口与面板）中承载「阅读模式」一行（§4）。
  R4 不新增顶栏按钮、不新增独立弹层；若基线尚无 R5 设置面板，本项只落状态/存取/换色接缝，由 R5 面板接线
  （见 §8 谁写 wiring）。
- **不受影响**：app 外观页（菜单 → 系统 → 外观）仍只切全局 `ink / paper`；书架、账本、智能体、菜单、分享卡、
  桌面组件等一律不随阅读模式变色。

## 2. 结构

### 2.1 状态与存储（`ReaderScreen.kt` 内新增，不新增文件）

```kotlin
object ReaderTheme {
    const val PREFS = "lilcount.ui"      // 仅用既有 prefs 文件；清空全部数据会一并清掉
    const val KEY = "reader.theme"       // 新键
    const val DAY = "day"                // 阅读白天 = values-night/（paper）token
    const val NIGHT = "night"            // 阅读夜晚 = values/（ink）token

    /** 合法值原样返回；null / "" / 未知旧值一律 null（= 未选择，跟随 app 主题）。 */
    fun normalize(raw: String?): String?

    /** saved 优先；未选择时跟随 app 主题：app 纸白(isNight=true) → DAY，app 墨黑(false) → NIGHT。 */
    fun resolve(saved: String?, appIsNight: Boolean): String

    /** 读 SharedPreferences("lilcount.ui").getString("reader.theme") → normalize；异常/缺省 → null。 */
    fun load(ctx: Context): String?

    /** 写入当前模式（day/night）；成功 true，异常 false。只写 KEY，不动其它键。 */
    fun save(ctx: Context, mode: String): Boolean
}
```

- **存储键**：SharedPreferences 文件 `lilcount.ui`，键 `reader.theme`，值 `"day"` / `"night"`，缺省 `null`。
- **旧值兼容**：本项没有前代阅读主题键；其它值（如 `"ink"` / `"paper"` / `"dark"` / `""` / 未知）按**未选择**处理，
  **不写回、不删除**；`lilcount.reader`（旧 WebView 阅读进度 JSON）与 `lilcount.ui.scheme`、`flag.*` 一律不碰。
- **清空数据**：`SettingsPage` 的清空列表已含 `lilcount.ui`，因此清空后回到「跟随 app 主题」，无需额外迁移。

### 2.2 双 token 解析（不新增色值）

```kotlin
/** 用两份 ConfigurationContext 复用既有 tokens.xml；只读 token，不复制颜色值。 */
class ReaderSkin(context: Context) {
    // 以 applicationContext 的 configuration 为底，固定 night 位：
    //   NIGHT（阅读夜晚）→ UI_MODE_NIGHT_NO  → res/values/tokens.xml（ink：深底浅字）
    //   DAY  （阅读白天）→ UI_MODE_NIGHT_YES → res/values-night/tokens.xml（paper：浅底深字）
    fun color(night: Boolean, colorRes: Int): Int
}
```

- `createConfigurationContext` 是 `MainActivity.attachBaseContext` 已在用的既有机制；以 `applicationContext` 为底、
  显式写入 night 位，因此**不受当前 app 主题影响**。
- `ReaderSkin` 在 `ReaderScreen` 构造时创建一次，两套 `Context` 常驻；换色时按 token 取整型颜色并缓存到 `Paint` / 背景，
  **不在 `onDraw` 热路径做资源查找**。

### 2.3 `ReaderScreen` 状态与接缝

```kotlin
private val skin = ReaderSkin(context)      // 双 token 解析器
private var readerNight = false             // 当前解析后的阅读模式；true = 夜晚
private val themed = ArrayList<Pair<TextView, Int>>() // 静态文本 → 颜色 token

internal fun readerColor(colorRes: Int): Int = skin.color(readerNight, colorRes)
fun readerMode(): String                    // 当前解析后的 "day" / "night"
fun setReaderMode(mode: String): Boolean    // 归一化 → 持久化 → 换色；不重排、不重载
private fun applyReaderTheme()              // 只改颜色 + invalidate
```

- `show()` 开头调用 `resolveReaderTheme()`（`ReaderTheme.resolve(ReaderTheme.load(context), context.isNight())`）再
  `applyReaderTheme()`；`context.isNight()` 为 true 表示 app 为纸白（`values-night`），映射为阅读白天。
- **任何阅读器内新增取色**（R3 目录当前卡片、R5 设置面板/滚动模式）必须经 `readerColor(T.color.*)`，禁止用
  `context.color(...)` 直接取 app 主题色。
- `ReaderPageView` 新增两个整型字段 `placeholderBg` / `placeholderInk`（默认 `context.color(...)`），由
  `applyReaderTheme()` 写入 `readerColor(T.color.surface2 / ink3)`；`onDraw` 只读字段，不查资源。
- `BottomSheet` 增加可选构造参数 `colorOf: (Int) -> Int = { ctx.color(it) }`（并暴露为可写属性，setter 重新套用：
  backdrop `scrim`、grabber `sep`、title `ink`、panel `surface`）。其它调用方不传，行为与现在完全一致。
- `StateView` 增加可选 `var colorOf: (Int) -> Int = { context.color(it) }`，`showEmpty / showError / showLoading`
  的图形、文字、按钮、骨架条都经 `colorOf` 取色；其它页面不设置，行为不变。

### 2.4 设置行结构（归 R5 拥有）

阅读设置面板（R5 的 `BottomSheet`）内新增一行，结构由 R5 spec 定稿，状态接缝固定：

- 分组标题：`阅读模式`；两项单选：`白天` / `夜晚`；
- 选中项 = `readerMode()`；点击 → `setReaderMode("day" | "night")`；
- 点击后面板保持打开，选中态与面板自身配色立即更新（R5 在回调里用 `readerColor` 重设自身颜色并按新
  `readerMode()` 重绘选中态）；`false` 返回值时显示 `设置写不进去` 并保持原选中。
- 面板创建 `BottomSheet` 时必须传 `colorOf = { readerColor(it) }`。

## 3. 交互与状态

| 事件 | 行为 |
|---|---|
| 打开阅读器（`show`） | `saved = ReaderTheme.load(ctx)`；`saved` 合法 → 用它；否则 `app 纸白 → day / app 墨黑 → night`。随后 `applyReaderTheme()`，再按既有流程加载章节。不写回 prefs。 |
| 未选择时切 app 主题（reader 已关闭） | app 重建；下次打开阅读器重新按新 app 主题解析（仍不写回 prefs）。 |
| 已选择后切 app 主题 | 下次打开仍使用已保存的 `reader.theme`，不跟随 app 主题。 |
| 点击 `白天` / `夜晚` | 与当前相同 → 直接返回 true，不写盘、不重绘。不同 → `ReaderTheme.save` 成功则更新 `readerNight` 并 `applyReaderTheme()`；失败 toast `设置写不进去` 且不改状态。 |
| 切换时的位置 | **不调用** `loadChapter / repaginate / pageOf`，不改 `chapter / pageIndex / pages / segmentStart`；当前页对象与分页结果保持同一实例，只 `invalidate()` 重绘。 |
| 设置弹层打开时切换 | 面板不关闭、不重建列表；`sheet?.colorOf` 换为新解析器后 `BottomSheet` 立即重套 scrim/panel/title/grabber；R5 面板按 §2.4 用 `readerColor` 重设自身颜色与选中态。 |
| 目录弹层打开时 | 目录里没有切换控件（切换入口只在设置面板，且同一时刻只有一个 `sheet`）。目录面板创建时按当时模式取色；主题若被程序化更改，panel/title 立即换色，行文字在下次打开目录时生效。 |
| 切换动效 | 无转场、无渐变（避免引入新动效）；立即生效。`reducedMotion()` 不受影响。 |
| 图片页切换 | 已解码 bitmap 不重解码、不加滤镜/反色；只有占位底/占位字按新模式换色。 |
| 加载 / 空态 / 错误态 | `StateView.colorOf` 指向 `readerColor`，已显示的态用 `applyReaderTheme` 后 `invalidate()`；之后新出现的态直接取新模式。 |
| 看图缩放层打开时 | 遮罩 `scrim` 使用当前模式；图片本身不变。 |
| 旋转 / 尺寸变化 | 沿用既有 `onSizeChanged → repaginate(keep)`；主题切换本身不触发重排。 |
| 关闭阅读器 / 重启 app | 模式已持久化在 `lilcount.ui.reader.theme`，对所有书生效；未选择则继续跟随 app 主题。 |

## 4. 文案（定稿）

| 位置 | 文案 |
|---|---|
| 设置面板分组标题 | `阅读模式` |
| 选项一 | `白天` |
| 选项二 | `夜晚` |
| 写盘失败 toast | `设置写不进去`（沿用既有文案） |

无其它新增文案；阅读器既有 `目录` / `Aa` / 进度 / 空态 / 错误态文案不变。

## 5. 视觉（只引用既有 token）

两套阅读配色即既有两份 token 表，不新增任何色值：

| 元素 | token | 阅读夜晚（`night` → `values/` ink） | 阅读白天（`day` → `values-night/` paper） |
|---|---|---|---|
| 阅读器根背景 / 顶栏底 | `T.color.bg` | 深底 | 浅底 |
| 正文（`textPaint`） | `T.color.ink` | 浅字 | 深字 |
| 顶栏标题 | `T.color.ink` | 浅字 | 深字 |
| 顶栏返回 / 操作（目录、Aa 等） | `T.color.ink2` | 次级浅字 | 次级深字 |
| 底栏进度文字 | `T.color.ink3` | 弱化浅字 | 弱化深字 |
| 底栏进度轨道 | `T.color.surface2` | 深灰 | 浅灰 |
| 底栏进度填充 | `T.color.accent` | 近白 | 近黑 |
| 目录 / 设置弹层：底板 | `T.color.surface` | 深底 | 浅底 |
| 目录 / 设置弹层：标题 | `T.color.ink` | 浅字 | 深字 |
| 弹层遮罩 | `T.color.scrim` | 黑遮罩 | 深灰遮罩 |
| 弹层抓手 | `T.color.sep` | 浅分隔 | 深分隔 |
| 目录普通行 | `T.color.ink` | 浅字 | 深字 |
| 目录当前行（与 R3 对齐） | `T.color.accent`（或 R3 定的反色底 `accent` + 字 `onAccent`） | 白/近黑 | 黑/白 |
| 图片占位底 / 占位字 | `T.color.surface2` / `T.color.ink3` | 深灰底浅灰字 | 浅灰底深灰字 |
| 看图遮罩 | `T.color.scrim` | 黑遮罩 | 深灰遮罩 |
| 空态/错误/加载 | `T.color.ink` / `ink3` / `accent` / `onAccent` / `danger` / `surface2` | 同 token 深色值 | 同 token 浅色值 |

- 对比度沿用 `BwThemeTest` 已验证的既有 token 对比度（文本 token 在 `bg/surface/surface2` ≥ 4.5:1，
  `onAccent` 在 `accent` 上 ≥ 7:1），阅读器不新造配色，因此双模式可读性自动成立。
- R3 的目录当前卡片若用「反色底 `accent` + 字 `onAccent`」或「`accent` 字 + 普通底」，两种写法在双模式下都合法；
  唯一硬要求：**取色必须经 `readerColor(...)`**。
- 图片（EPUB 正文图）不加滤镜/反色；`ThemeOverlay` 微光/扫描线保持全局 app token（§0.7）。

## 6. 空态 / 异常 / 边缘

| 场景 | 行为 |
|---|---|
| `reader.theme` 缺失 / `""` / 未知值（含 `"ink"` `"paper"` `"dark"`） | 视为未选择：跟随 app 主题；不写回、不删除该键。 |
| SharedPreferences 读取异常 | 视为未选择，跟随 app 主题；不崩溃。 |
| 写入失败（`save` 抛异常 / 返回 false） | 保持原模式与当前阅读位置，toast `设置写不进去`；不重建、不重排。 |
| 切换时正在加载章节 | 允许切换：只换色并重绘；后台 `onChapter` 回来照常分页，颜色取最新模式。 |
| 切到空白章 / 空态 / 错误态 / 加载态 | `StateView` 经 `colorOf` 用当前阅读模式；不改变三态行为与文案。 |
| 纯图片页 / 图片加载中 / 图片失败重试 | 占位底/字按模式换色；失败文案与点击重试不变；已加载图片不变色。 |
| 看图缩放层打开时切换 | 遮罩新色（若切换入口可达）；图片、缩放/手势不变。 |
| 目录长列表 / 当前章高亮（R3） | 当前行与普通行都经 `readerColor`；切换只影响新取色，不改变 R3 的居中/点击跳转。 |
| 360dp 宽 / 大字号 / 长标题 | 只换颜色，不新增文字、不改布局；沿用既有省略与排版。 |
| app 全局主题与阅读模式相反（如 app 墨黑 + 阅读白天） | 阅读器内部浅底深字；系统栏 / Toast / 其它页面仍跟随 app 墨黑（§0.6/0.7，已接受）。 |
| 清空全部数据 | `lilcount.ui` 被清 → 回到跟随 app 主题。 |
| R5 滚动模式 | 滚动视图背景 `readerColor(bg)`、正文 `readerColor(ink)`、进度/控件沿用上表 token 经 `readerColor` 取色。 |
| R2 自动切章 | 不涉及颜色解析路径；新旧章沿用当前 `readerNight`。 |

## 7. 验收标准（可判定）

1. **归一化 / 解析纯函数**
   - `ReaderTheme.normalize("day") == "day"`，`normalize("night") == "night"`；
     `normalize(null / "" / "ink" / "paper" / "dark" / "x") == null`。
   - `ReaderTheme.resolve(null, appIsNight = false) == "night"`（app 墨黑 → 阅读夜晚）；
     `ReaderTheme.resolve(null, appIsNight = true) == "day"`（app 纸白 → 阅读白天）；
     `resolve("day", true) == "day"`；`resolve("night", false) == "night"`；
     `resolve("bogus", true) == "day"`、`resolve("bogus", false) == "night"`。
2. **持久化**：`save(ctx, "day")` 后 `lilcount.ui.reader.theme == "day"` 且 `load(ctx) == "day"`；
   `save(ctx, "night")` 后 `load(ctx) == "night"`；写/读不改变 `scheme`、`flag.*` 或其它 prefs 键；
   全程不删除任何旧键。新断言在旧代码上必须变红（旧代码没有这些符号）。
3. **双 token 解析（不依赖 app 主题）**：Robolectric 默认配置（app 墨黑）下，`ReaderSkin.color(night = false, R.color.t_bg)`
   等于 `#F5F5F5`（paper 浅底）、`ReaderSkin.color(night = true, R.color.t_bg)` 等于 `#050505`（ink 深底）；
   `t_ink` 分别为 `#0A0A0A` / `#F2F2F2`；`t_surface`、`t_surface2`、`t_ink2`、`t_ink3`、`t_accent`、`t_on_accent`
   逐项等于 `BwThemeTest` 中 `paper` / `ink` 两张表的期望值。同时断言 `ctx.getColor(R.color.t_bg)` 仍等于 app 主题值
   （证明不改全局资源/主题）。
4. **只换色不重排**：Robolectric 构造 `ReaderScreen`（fake 书/章），`show` 后取 `ReaderPageView.page` 与
   `pageView.paint.color` 为基准；调用 `setReaderMode` 切到相反模式后：
   `page` **同一实例**（分页未重算）、`pageView.paint.color` 变为目标 token 色、
   `readerMode()` 返回新模式、prefs 已更新；`chapter`/页码不丢（再切回仍同一 `page`）。
5. **即时生效**：`setReaderMode` 后根背景、`topBar` 背景、`headerTitle` / 操作文字、`footerText` / 轨道 / 填充、
   `textPaint`、`pageView.placeholderBg/Ink` 均等于 `readerColor(...)` 对应值；不调用 `loadChapter`/`repaginate`
   （测试里 `readChapter` 回调计数不因切换增加）。
6. **弹层**：`BottomSheet` 不传 `colorOf` 时颜色与现状一致（其它页面零回归）；传入 `{ readerColor(it) }` 时
   panel/title/scrim/grabber 取阅读器 token；setter 更新后立即重套。`StateView` 同理：不设置 `colorOf` 行为不变，
   设置后空态/错误态/加载态取 `readerColor`。
7. **设置行（条件项）**：若当前合并基线已含 R5 设置面板，面板内有 `阅读模式` / `白天` / `夜晚`，且仅此一处；
   点选后 `readerMode()` 改变、prefs 改变、面板保持打开并更新选中态；若基线尚无 R5 面板，本项不新增入口，
   在 `worker_done` 中说明 UI 由 R5 按 §2.4 接线（R5 spec 必须引用本 spec 的 `readerMode/setReaderMode/readerColor`）。
8. **跨功能**：R3 目录当前行与 R5 设置面板/滚动模式所有取色都经 `readerColor`（`rg 'context\.color' ReaderScreen.kt`
   在目录/设置相关行无直接取色；既有非主题相关不改）；R2 自动切章后颜色保持当前 `readerNight`。
9. **不越界**：`git diff --name-only` 只含 §8.1 列出的文件（+ 允许的测试文件）；`git diff -- app/res/values/tokens.xml
   app/res/values-night/tokens.xml app/src/com/orangefish/lilcount/ui/Scheme.kt app/src/com/orangefish/lilcount/ui/T.kt
   app/src/com/orangefish/lilcount/MainActivity.java app/src/com/orangefish/lilcount/ui/pages/SettingsPage.kt` 为空；
   `ReaderScreen.kt` 的 diff 无新增 hex 颜色字面量（`rg -n '#[0-9A-Fa-f]{3,8}|0xFF[0-9A-Fa-f]{6}'` 在新增行无命中）。
10. **构建与全量测试**：`.\gradlew.bat testDebugUnitTest --no-daemon` 全绿（原有 334 例 + 新增 `ReaderThemeTest`、
    更新后的既有阅读器用例）；`node --check app/assets/app.js` exit 0；`build.ps1 -Version <当前版本号>` 可出签名包
    （输出中 keystore 路径按 §10.4 抹 `<toolchain>`）；`AGENTS.md §10.6` 三条 `git grep` 无新增命中。
11. **真机 / 模拟器冒烟**：四种组合（app 墨黑/纸白 × 阅读夜晚/白天）下正文、顶栏、底栏、目录、设置面板清晰可读；
    切模式停留原页、无闪烁重排；重启保持；书架/账本/智能体/外观页不受阅读模式影响；系统栏仍随 app 主题。

## 8. 影响面

### 8.1 文件所有权与改动量

| 文件 | 属主 | 改动 |
|---|---|---|
| `app/src/com/orangefish/lilcount/ui/ReaderScreen.kt` | pi worker（S2） | `ReaderTheme` / `ReaderSkin` 对象、状态字段、`applyReaderTheme`、`readerColor`、`readerMode`、`setReaderMode`、`show()` 解析、各视图改走 `readerColor`、`ReaderPageView.placeholderBg/Ink`、`BottomSheet`/`StateView` 传 `colorOf`、设置行接线（仅当基线已有 R5 面板） |
| `app/src/com/orangefish/lilcount/ui/BottomSheet.kt` | pi worker（S2） | 新增可选参数 `colorOf: (Int) -> Int = { ctx.color(it) }` 与 setter 重套色（4 处取色改走它）；默认行为不变 |
| `app/src/com/orangefish/lilcount/ui/StateView.kt` | pi worker（S2） | 新增 `var colorOf: (Int) -> Int = { context.color(it) }`，空态/错误态/加载态取色改走它；默认行为不变 |
| `app/src/test/java/com/orangefish/lilcount/ReaderThemeTest.kt` | pi worker（S2，新） | 覆盖 §7 第 1–6 条（纯函数、持久化、双 token 色值、ReaderScreen 切换不重排/颜色、BottomSheet/StateView 默认不变） |

**明确不改**：`Scheme.kt`、`T.kt`、`tokens.xml`、`values-night/tokens.xml`、`MainActivity.java`、`ThemeOverlay.kt`、
`Toast.kt`、`Ui.kt`、`ui/pages/**`、`agent/**`、`app/assets/**`、`AndroidManifest.xml`、`build.gradle.kts`、
`settings.gradle.kts`、`gradle.properties`、`PROJECT.md`、`AGENTS.md`、`docs/**`。

### 8.2 为什么需要动 BottomSheet / StateView（不新增视觉）

- 需求明确要求目录/设置弹层、加载/空态/错误态随阅读模式换色；这两处都是共享组件，改动仅为**可选颜色解析器 + 默认值**，
  其它页面不传参 = 零行为变化。若不允许动这两文件，则目录弹层与三态无法正确换色。

### 8.3 接缝签名（供 R2 / R3 / R5 实现对齐）

```kotlin
// ReaderScreen.kt
object ReaderTheme {
    const val PREFS = "lilcount.ui"; const val KEY = "reader.theme"
    const val DAY = "day"; const val NIGHT = "night"
    fun normalize(raw: String?): String?
    fun resolve(saved: String?, appIsNight: Boolean): String
    fun load(ctx: Context): String?
    fun save(ctx: Context, mode: String): Boolean
}
class ReaderSkin(context: Context) { fun color(night: Boolean, colorRes: Int): Int }

// ReaderScreen 成员
internal fun readerColor(colorRes: Int): Int   // 所有阅读器内取色的唯一入口
fun readerMode(): String                       // "day" | "night"
fun setReaderMode(mode: String): Boolean       // 存取 + 换色，不重排

// BottomSheet.kt
class BottomSheet(..., colorOf: (Int) -> Int = { ctx.color(it) }) {
    var colorOf: (Int) -> Int                  // setter 重新套用
}
// StateView.kt
class StateView(context: Context) : LinearLayout(context) {
    var colorOf: (Int) -> Int = { context.color(it) }
}
```

### 8.4 谁写 wiring

- **R4 实现**：`ReaderTheme` / `ReaderSkin` / `ReaderScreen` 状态与 `applyReaderTheme` / `readerColor` / `readerMode` /
  `setReaderMode`；`BottomSheet` / `StateView` / `ReaderPageView` 的取色接缝；`show()` 的解析；目录 `BottomSheet` 传入
  `colorOf`（若基线已有 R3 目录实现，同时把其取色改为 `readerColor`）。
- **R5 实现**：阅读设置入口与面板；`阅读模式` 行（`白天` / `夜晚`）调用 `readerMode()` / `setReaderMode()`；
  面板 `BottomSheet` 传 `colorOf`；面板内所有文字/底色走 `readerColor`。**R5 不再建第二份主题状态或存储键。**
- **R3 实现**：目录当前卡片高亮所有取色经 `readerColor`（若 R3 已合并而取色未走 readerColor，由后合并的 R4 worker
  改为 `readerColor`，不改 R3 布局/居中算法）。
- **R2 实现**：不新增取色；如需新 UI 一律经 `readerColor`。
- **合并顺序原则**：R4 先合 → R5 按其 spec 接线；R5 先合 → R4 worker 在既有面板中补 `阅读模式` 行。两条路径最终
  状态一致：只有一个 `reader.theme` 键、一套 `ReaderTheme`、一个 `setReaderMode`。

### 8.5 测试与自测（S2 交回必须真实跑过并贴原始输出）

1. `.\gradlew.bat testDebugUnitTest --no-daemon` 全绿（原生输出贴回；含 `ReaderThemeTest`）。
2. `node --check app/assets/app.js`（exit 0）。
3. `git diff --numstat 0bf6e5e -- app/` 与 `git status --short`。
4. `rg -n '#[0-9A-Fa-f]{3,8}|0xFF[0-9A-Fa-f]{6}'` 检查 `ReaderScreen.kt` 新增行无颜色字面量。
5. `AGENTS.md §10.6` 三条 `git grep` 命令输出（应无输出）。
6. 真机/模拟器冒烟记录（§7.11），截图不录入库。

### 8.6 假设（错了先停手并 escalation）

1. 基线含既有 `tokens.xml` 两套值（`values/` = ink 深底、`values-night/` = paper 浅底）与 `BwThemeTest` 对比度；
   `Context.createConfigurationContext` 在 Robolectric 4.14.1 / API 24+ 可用（若不可用，先 escalation，不改 token）。
2. 阅读器不是沉浸式全屏：`MainActivity.applySystemBars()` 只在 `onCreate` / `onConfigurationChanged` 调用；
   `ReaderScreen` 只按 `safeTop/safeBottom` 留白，系统栏颜色不随阅读模式变化（§0.6）。
3. app 主题切换只发生在外观页（读者关闭阅读器时）；不存在阅读器打开时 app 主题改变导致的重建路径。
4. R5 的阅读设置入口会以同一个 `BottomSheet`（或阅读器内子视图）承载 `阅读模式` 行；R5 若用 `BottomSheet`，传
   `colorOf`；若用其它弹层，其取色也必须经 `readerColor`。
5. `lilcount.ui` 中现有 `scheme` / `flag.*` 与阅读器主题互不影响；清空全部数据会清 `lilcount.ui`。
6. 既有 334 例单测在基线全绿。

### 8.7 未决问题

无阻塞项。以下为设计定稿：键名 `lilcount.ui / reader.theme`、值 `day|night`、两套配色复用 `values/` 与
`values-night/`、设置行文案 `阅读模式 / 白天 / 夜晚`、R5 承载设置 UI、系统栏保持 app 全局。若协调者/用户要求
其它键名或文案，回到本 spec 修订后再实现。

### 8.8 改动上限

- 生产代码：新增 ≤ 150 行 / 删除 ≤ 40 行（`ReaderScreen.kt` 约 +95/−18，`BottomSheet.kt` 约 +15/−6，
  `StateView.kt` 约 +12/−8）；测试：新增 ≤ 130 行（`ReaderThemeTest.kt`）。含测试总新增 ≤ 280 行。
  超出先 `escalation` 或在 `worker_done` 逐项解释。
- 只允许改 §8.1 四个文件；其余文件出现改动即越界。
