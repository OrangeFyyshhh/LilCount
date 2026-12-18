# S3 评审 · 底部 tab 复刻 0.40（账本 / agent 两项）

> 2026-12-18 · S3 评审（新 Codex 会话，只读）· 任务 `task_0e5080e3c205`
> 评审对象：**合并后的本地 main**，BASE/HEAD = **`3f79131..1479e43`**（`1479e43` = 当前 main）
> 提交链：`2c15b1f` docs（追加需求）→ `b58d993` docs（spec）→ `ab84d72` feat（实现）→ `45bb5af` merge（父 `b58d993` + `ab84d72`，与 `ab84d72` **零差异**）→ `1883eb1`、`c90017c`（协调者两处小修）→ `1479e43` docs（完成记录 + 验收清单）
> 本轮代码 delta：`app/src/com/orangefish/lilcount/ui/TabBar.kt` **+218 / −43**、`app/src/test/java/com/orangefish/lilcount/S3TabBarTest.kt` **+38 / −0**、`design/agent/ledger-parity/parity-table.md` **+1**；其余 3 文件为文档（`PROJECT.md` +14、`design/agent/acceptance-20261218.md` +24、`design/agent/spec-tabbar-parity.md` +42）
> 验收依据：`design/agent/spec-tabbar-parity.md`；0.40 事实源 `app/assets/index.html` :190-219 / :675-715、`app/assets/app.js` :354-590（`place()`）
> 只读边界：除本文件外未改动任何文件；未做任何 git 写操作；未 push。
> 设备：本会话只读，未独立操作模拟器；设备结论引用协调者 emulator-5554（1080×2400 @420dpi）实测，并核对了 `.orca-outbox/t-20261218-tabbar/shots/` 截图（gitignore，未入库）。

## 结论：`approve`

- 无 blocker / major；3 条 minor 记录（§4，不阻塞，不修亦可）。
- §1 不变量 / §2 视觉 / §5 图标路径 / §3 交互逐条核对通过；协调者两处小修（`1883eb1`、`c90017c`）复核正确。
- 实跑：`testDebugUnitTest` 25 个测试类 **222 例 0 失败**（`S3TabBarTest` 8 例）；`node --check app/assets/app.js` exit 0；`git diff --numstat 3f79131..1479e43` = 6 文件 337 新增 / 43 删除（生产代码 218 新增 / 43 删除，单测 38，对照表 1，文档 80）；§10.6 三条 grep + 本轮新增行重筛 **G 项通过**。

---

## 1. 必须实际运行的命令与原始输出

### 1.1 `.\gradlew.bat testDebugUnitTest --no-daemon --console=plain`

```text
> Task :app:checkKotlinGradlePluginConfigurationErrors SKIPPED
> Task :app:preBuild UP-TO-DATE
> Task :app:preDebugBuild UP-TO-DATE
> Task :app:checkDebugAarMetadata UP-TO-DATE
> Task :app:processDebugNavigationResources UP-TO-DATE
> Task :app:compileDebugNavigationResources UP-TO-DATE
> Task :app:generateDebugResValues UP-TO-DATE
> Task :app:mapDebugSourceSetPaths UP-TO-DATE
> Task :app:generateDebugResources UP-TO-DATE
> Task :app:mergeDebugResources UP-TO-DATE
> Task :app:packageDebugResources UP-TO-DATE
> Task :app:parseDebugLocalResources UP-TO-DATE
> Task :app:createDebugCompatibleScreenManifests UP-TO-DATE
> Task :app:extractDeepLinksDebug UP-TO-DATE
> Task :app:processDebugMainManifest UP-TO-DATE
> Task :app:processDebugManifest UP-TO-DATE
> Task :app:processDebugManifestForPackage UP-TO-DATE
> Task :app:processDebugResources UP-TO-DATE
> Task :app:compileDebugKotlin UP-TO-DATE
> Task :app:javaPreCompileDebug UP-TO-DATE
> Task :app:compileDebugJavaWithJavac UP-TO-DATE
> Task :app:bundleDebugClassesToRuntimeJar UP-TO-DATE
> Task :app:bundleDebugClassesToCompileJar UP-TO-DATE
> Task :app:compileDebugUnitTestKotlin UP-TO-DATE
> Task :app:preDebugUnitTestBuild UP-TO-DATE
> Task :app:javaPreCompileDebugUnitTest UP-TO-DATE
> Task :app:compileDebugUnitTestJavaWithJavac NO-SOURCE
> Task :app:mergeDebugShaders UP-TO-DATE
> Task :app:compileDebugShaders NO-SOURCE
> Task :app:generateDebugAssets UP-TO-DATE
> Task :app:mergeDebugAssets UP-TO-DATE
> Task :app:packageDebugUnitTestForUnitTest UP-TO-DATE
> Task :app:processDebugUnitTestManifest UP-TO-DATE
> Task :app:generateDebugUnitTestConfig UP-TO-DATE
> Task :app:processDebugJavaRes UP-TO-DATE
> Task :app:processDebugUnitTestJavaRes UP-TO-DATE
> Task :app:testDebugUnitTest

BUILD SUCCESSFUL in 30s
30 actionable tasks: 1 executed, 29 up-to-date
exit=0
```

测试结果 XML 汇总（`app/build/test-results/testDebugUnitTest/*.xml`）：

```text
suites=25 tests=222 failures=0 errors=0 skipped=0
S3TabBarTest tests=8 failures=0 errors=0 skipped=0 time=0.002
oldest=2026-12-18 15:34:47 newest=2026-12-18 15:34:47
```

- 全绿：25 个测试类 **222 例**，0 失败 0 错误 0 跳过；`S3TabBarTest` **8 例**（原 6 + 新增 `blobGeometryStaysInsideCellAt360And390`、`tabBarGeometryConstantsMatch040`），与「基线 220 / 合并后 222」一致。
- 环境注记（**非代码问题**，如实记录）：只读沙箱内直跑时 Gradle test worker 因本地 socket 被拒非零退出，按流程提权重跑成功；另有两次 test worker 在 JVM C2 编译线程崩溃（`EXCEPTION_ACCESS_VIOLATION` in `jvm.dll`，`Current CompileTask: ... android.database.sqlite.SQLiteStatement$$robo$$...execute`，Robolectric 路径），生成 `app/hs_err_pid*.log`（已被 `.gitignore` 的 `*.log` 覆盖，未入库）。随后普通重跑成功（15:27 与 15:34 两次均 222/0）；无任何断言失败。

### 1.2 `node --check app/assets/app.js`

```text
（无输出）
exit=0
```

### 1.3 `git diff --numstat 3f79131..1479e43` 与 `git diff --stat`

```text
14	0	PROJECT.md
218	43	app/src/com/orangefish/lilcount/ui/TabBar.kt
38	0	app/src/test/java/com/orangefish/lilcount/S3TabBarTest.kt
24	0	design/agent/acceptance-20261218.md
1	0	design/agent/ledger-parity/parity-table.md
42	0	design/agent/spec-tabbar-parity.md
```

```text
 PROJECT.md                                         |  14 ++
 app/src/com/orangefish/lilcount/ui/TabBar.kt       | 261 +++++++++++++++++----
 .../java/com/orangefish/lilcount/S3TabBarTest.kt   |  38 +++
 design/agent/acceptance-20261218.md                |  24 ++
 design/agent/ledger-parity/parity-table.md         |   1 +
 design/agent/spec-tabbar-parity.md                 |  42 +++
 6 files changed, 337 insertions(+), 43 deletions(-)
```

口径：生产代码 = `TabBar.kt` **218 新增 / 43 删除**（≤300 / ≤120 ✓）；生产 + 单测 + 对照表 = 257 新增 / 43 删除；全部 6 文件 = 337 / 43。

### 1.4 范围核对（除 6 个文件外零 diff）

```text
$ git diff --name-only 3f79131..1479e43
PROJECT.md
app/src/com/orangefish/lilcount/ui/TabBar.kt
app/src/test/java/com/orangefish/lilcount/S3TabBarTest.kt
design/agent/acceptance-20261218.md
design/agent/ledger-parity/parity-table.md
design/agent/spec-tabbar-parity.md

$ git diff --stat 3f79131..1479e43 -- app/src/com/orangefish/lilcount/ui/T.kt app/res/values/tokens.xml app/res/values-night/tokens.xml app/src/com/orangefish/lilcount/MainActivity.java app/src/com/orangefish/lilcount/ui/LedgerScreen.kt app/src/com/orangefish/lilcount/ui/pages/Sidebar.kt app/src/com/orangefish/lilcount/ui/AgentScreen.kt app/assets app/src/main/AndroidManifest.xml app/AndroidManifest.xml app/build.gradle app/build.gradle.kts
（无输出）

$ git diff --name-only ab84d72 45bb5af
（无输出）          # merge 未夹带改动

$ git status --short
（空）
```

- `T.kt` / `tokens.xml` / `MainActivity.java` / `LedgerScreen.kt` / `Sidebar.kt` / `AgentScreen.kt` / `app/assets/*` / Manifest / Gradle：**零 diff** ✓（与 spec §1 一致）。
- `TabBarOverlay`、`TabId`、`TabState`、`TabChrome` 所在行无 hunk 落入；本轮唯一生产改动在 `ui/TabBar.kt`（另加纯逻辑 `TabBarGeom`）。
- 旧私有成员 `positionPill` / `renderLabels` / `pill` 全仓无残留引用；`TabBar` 仅在 `MainActivity.java:520` 构造（未改）。

---

## 2. 逐条核对

### 2.1 §1 不变量

| 核对点 | 证据 | 判定 |
|---|---|---|
| `TabBarOverlay` / `TabId` / `TabState` / `TabChrome` 未改 | `TabBar.kt:21-87` 与 BASE 一致（diff 首个 hunk 在 import 行 `:1-15`，第二个 hunk 从 TabBar 类注释起；`TabChrome` 仅作为上下文出现） | ✓ |
| `TabBar` 构造签名 `(Context, TabState, (TabId)->Unit)` | `TabBar.kt:127-131` `class TabBar @JvmOverloads constructor(context: Context, val state: TabState = TabState(), private val onSelect: (TabId) -> Unit = {})`，该行无 diff | ✓ |
| `state` / `choose` / `selectSilently` / `handleBack` 签名 | `:129`、`:212`、`:221`、`:228` 签名与 BASE 相同（仅方法体追加反馈/落位） | ✓ |
| 语义：`choose` 仅 `state.select` 为 true 才回调；重复点同项不回调 | `:213` `if (!state.select(id)) return`；`tabBarTest.repeatedTapOnSameTabChangesNothing` 绿 | ✓ |
| 语义：`selectSilently` 不回调 `onSelect`；`handleBack` agent→账本 true / 账本→false | `:221-224` 只 `positionBlob`；`:228-234` 沿用 `TabChrome.afterBack` 与 `state.onBack()`；`S3TabBarTest` 状态机 6 例全绿 | ✓ |
| 仍只有两项，顺序 LEDGER（左）/ AGENT（右），文案 `账本` / `agent` | `TabId` 未改；`for (id in TabId.values())` 按序建格（`:154`、`:184`）；`twoTabsInFixedOrder` 绿 | ✓ |
| 各占 50% | 两格 `LinearLayout.LayoutParams(0, 62dp, 1f)`（`:184-186`） | ✓ |
| 栏总高用途不变（MainActivity `applyTabInset` 取实测高） | `MainActivity.java:524-534` 零 diff；TabBar 子 View 最高 62dp（+ 底部 inset padding） | ✓ |
| 弹层/侧边栏显隐不动 | `TabBarOverlay` 未改；`MainActivity.updateTabVisibility` 零 diff | ✓ |

### 2.2 §2 视觉

| spec 项 | 实现证据（`ui/TabBar.kt`） | 判定 |
|---|---|---|
| 底 `p.bg`（纸色） | `:141-142` `val p = LedgerPaper.of(context); setBackgroundColor(p.bg)`（浅 `#F7F4EE` / 深 `#15140F`，`LedgerPaper.kt:19-37`） | ✓ |
| 顶部 `hairline()` 分隔线 `p.sep` | `:191-198` `divider` View `setBackgroundColor(p.sep)`，高 `context.hairline()`（`Ui.kt:26` `max(1, density.toInt())` → 420dpi 2px），`Gravity.START or TOP` | ✓ |
| 内容高 62dp + 底部安全区 padding | `:188-190` row 高 `dp(62f)` 位于 TOP；`:200-207` `setOnApplyWindowInsetsListener` 未改（`setPadding(0,0,0,bottom)`） | ✓ |
| 两项各 50%、高 62dp | `:184-186` weight 1f、高 `dp(62f)` | ✓ |
| 格内纵向居中：图标 22dp 上 + 标签下、gap 3dp、底 padding 4dp | `:168-171` 竖向 `LinearLayout`、`Gravity.CENTER_HORIZONTAL or CENTER_VERTICAL`、`setPadding(0,0,0, dp(4f))`；`:177-179` 图标 22×22dp；`:180-182` 标签 `topMargin = dp(3f)` | ✓ |
| 图标 22dp 线稿（0.40 原路径） | `:281-361` `TabIconView`（路径与描边见 §2.3） | ✓ |
| 标签 11sp、字距 0.08em、单行、居中、常规字重 400 | `:157-166` `setTextSize(SP, 11f)`、`letterSpacing = 0.08f`、`Typeface.create("sans-serif", NORMAL)`、`maxLines = 1`、`isSingleLine = true`、`gravity = CENTER`、`includeFontPadding = false` | ✓ |
| 胶囊 38dp 高、top 12dp、圆角 19dp、宽 = 0.62 × 格宽、居中对齐选中格 | `:143-148` `rounded(p.label, dp(19f))`、高 `dp(38f)`、`topMargin = dp(12f)`；`:250-258` `TabBarGeom.blobWidth` = 格宽×0.62，`blobLeft` = 格中心 − w/2，另加 `(blobW − blobWpx)/2` 补足取整 | ✓ |
| 胶囊底 `p.label`、无投影无描边 | `:144` `rounded(p.label, ...)`（`strokePx` 默认 0，无 elevation） | ✓ |
| 选中 `p.bg`（图标+文字同色）、未选中 `p.label3` | `:270-278` `render()`：`labels[id].setTextColor(if(on) p.bg else p.label3)`、`icons[id]?.tint = if(on) p.bg else p.label3`；初始也调 `render()`（`:208`、`:247`） | ✓ |
| 无浅灰 pill、无下划线 | 已删除 `T.color.surface2` pill 与旧 `T.color.ink`/`ink3` 标签色；新代码不再引用 `T.color.*` / `T.radius.pill` / `T.font.caption` | ✓ |

补充数值核对（1080px 宽 / 420dpi，density 2.625）：

- 格宽 = 540px；胶囊宽 = 0.62×540 = 334.8 → `roundToInt` 335px ✓（协调者实测 335px）。
- `blobLeft(1080, 0)` = 270 − 167.4 = 102.6；取整补偿后 translationX = 102.5 → 胶囊 x = 102.5..437.5px；协调者截图目测 ≈105..440，±1dp 内一致。
- 胶囊 top = 12dp = 31.5px，高 38dp = 99.75px（实测 top 12dp / h 100px ✓），圆角 19dp = 49.9→50px = 高/2 ✓。
- 顶线 y = 2174（栏顶），栏内容 62dp = 162.75px → 底 2337 ✓（实测 2174..2337）。

### 2.3 §5 图标路径 + 描边

逐段对照（0.40 原文 ↔ `TabBar.kt:316-359`）：

| 图标 | 0.40 原文 | 实现 | 判定 |
|---|---|---|---|
| 账本主体 | `M5 4.5h13a1.5 1.5 0 0 1 1.5 1.5v13.5L17 18l-2.5 1.5L12 18l-2.5 1.5L7 18l-2.5 1.5V6A1.5 1.5 0 0 1 5 4.5z` | `moveTo(5,4.5) lineTo(18,4.5) quadTo(19.5,4.5, 19.5,6) lineTo(19.5,19.5) lineTo(17,18) lineTo(14.5,19.5) lineTo(12,18) lineTo(9.5,19.5) lineTo(7,18) lineTo(4.5,19.5) lineTo(4.5,6) quadTo(4.5,4.5, 5,4.5) close()` | ✓ |
| 账本文字线 | `M8.5 9h7M8.5 12.5h4` | `moveTo(8.5,9) lineTo(15.5,9) moveTo(8.5,12.5) lineTo(12.5,12.5)` | ✓ |
| agent 气泡 | `M4.5 6.5h15v9.5h-8.5L7 20v-4H4.5z` | `moveTo(4.5,6.5) lineTo(19.5,6.5) lineTo(19.5,16) lineTo(11,16) lineTo(7,20) lineTo(7,16) lineTo(4.5,16) close()` | ✓ |
| agent 文字线 | `M8.5 10h7M8.5 12.8h4` | `moveTo(8.5,10) lineTo(15.5,10) moveTo(8.5,12.8) lineTo(12.5,12.8)` | ✓ |
| viewBox 24、stroke 1.8、round cap/join、不填充 | SVG `viewBox="0 0 24 24" fill="none" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"`（`index.html:680,710`） | `:282-286` `Paint.ANTI_ALIAS_FLAG` + `Style.STROKE` + `Cap.ROUND` + `Join.ROUND`（从不 fill）；`:302-311` `scale = side / 24`，`canvas.scale(scale, scale)`，`paint.strokeWidth = 1.8f`（viewBox 单位） | ✓ |
| 实际线宽 | 22px/24 × 1.8 = 1.65px | `1.8 × 22/24 = 1.65dp` | ✓ |
| `quadTo` 近似误差 < 0.1 viewBox 单位 | spec §5 允许 | 数值求解：右上角（真圆弧中心 (18,6)、r=1.5）与 `quadTo(19.5,4.5,19.5,6)` 最大径向偏差 **0.0910**；左下角（`A1.5 1.5 0 0 1 5 4.5` 圆心 (5.959,5.653)、扫过 63.6°）与 `quadTo(4.5,4.5,5,4.5)` 最大径向偏差 **0.0851**（均 < 0.1） | ✓ |
| 不填充 / 只描边 | — | 整个 `TabIconView` 只调用 `canvas.drawPath(path, paint)` 且 `paint.style = STROKE` | ✓ |

### 2.4 §3 交互

| 核对点 | 证据 | 判定 |
|---|---|---|
| 点按整格（图标+文字都可点） | `:168-176` `cell` 为 `isClickable = true` 的全格（宽 = 50%、高 62dp）`LinearLayout`，`setOnClickListener { choose(id) }`；其子 View（`TabIconView`、默认 `TextView`）不可点，触摸冒泡到 cell | ✓ |
| 真切换才回调 `onSelect` | `:212-217` `if (!state.select(id)) return` → `positionBlob(true)` → `LedgerFx.haptic(this, 6)` → `LedgerFx.key()` → `onSelect(id)` | ✓ |
| 重复点同项不回调、不发声不震动 | 早退在 haptic/key/onSelect 之前（`:213`） | ✓ |
| 胶囊滑动 200ms + spring | `:260-264` `context.motionDuration(T.motion.base)`（`T.motion.base = 200L`，`T.kt:100`）+ `setInterpolator(context.spring())`（`Ui.kt:38-39`，`T.motion.spring`） | ✓ |
| reduced motion → 0ms 直接落位 | `Ui.kt:41` `motionDuration` 在 `ANIMATOR_DURATION_SCALE == 0` 返回 0L；`:261` `if (animate && duration > 0L) … else blob.translationX = target` | ✓ |
| 首次布局 / 宽度变化直接落位不做动画 | `:236-243` `onSizeChanged` → `post { … positionBlob(animate = false) }`；`positionBlob` 起始 `blob.animate().cancel()` | ✓ |
| `selectSilently` 只动状态与胶囊、不发声不震动 | `:221-224` 仅 `state.select` + `positionBlob(animate = true)` | ✓ |
| `handleBack` 语义不变、真切回账本时 haptic | `:229` `afterBack(...) == AGENT → return false`（原样）；`:230-233` `val changed = state.onBack(); positionBlob(true); if (changed) LedgerFx.haptic(this, 6)`；仍 `return true` | ✓ |
| haptic / key 受 prefs `sound` / `haptic` 门控 | `LedgerFx.haptic`（`LedgerFx.kt:97-110`）`if (!haptic) return`；`LedgerFx.key`（`:66-72`）`if (!sound) return`；level 6 → `HapticFeedbackConstants.KEYBOARD_TAP` | ✓ |
| 声明偏差（spec §3.5） | 不做跟手拖动 / 甩动 / Gooey 形变（scaleY .84 / skew ∓4°）/ 文字 90ms 颜色过渡；图标圆角 `quadTo` 近似；标签 `agent` 非「对话」 —— 均与 spec §3.5 一致，可接受 | ✓ |

### 2.5 协调者两处小修复核（重点）

| 提交 | 改动 | 复核结论 |
|---|---|---|
| `1883eb1` 布局结束后再设胶囊宽度 | `onSizeChanged` 由同步 `positionBlob(false)` 改为 `if (w <= 0 || w == laidOutWidth) return; laidOutWidth = w; post { if (laidOutWidth == w) positionBlob(animate = false) }`（`:236-243`） | ✓ **正确**。`onSizeChanged` 在 layout 过程中回调，此时改子 View `lp.width` 触发的 `requestLayout()` 会被父级 `isLayoutRequested` 吞掉（父正在布局），ViewRoot 不会重排，胶囊永远 0 宽；`post` 把设置宽度推迟到遍历结束后的下一个消息，`requestLayout()` 能正常上抛，下一帧前胶囊即得到宽度并落位。`laidOutWidth == w` 守卫避免过期 post 用旧宽度落位。另外 `MainActivity` 在首帧前可能调 `selectSilently`（`:213`、`:420`），此时 `width == 0`，`positionBlob` 只跑 `render()` 改颜色后返回；首帧执行该 post 时用的是最新 `state.selected`，胶囊落在被恢复的 tab 上 ✓。 |
| `c90017c` 图标描边按 viewBox 单位 | `paint.strokeWidth = TabBarGeom.STROKE_WIDTH`（去掉了 `* scale`），`canvas.scale(scale, scale)` 仍保留（`:304-311`） | ✓ **正确**。`canvas.scale` 会连同描边一起放大，此时描边的单位是 viewBox 单位，写 1.8 即实际 `1.8 × 22/24 = 1.65dp`，与 SVG `stroke-width=1.8` + 22px 渲染一致；改前 `1.8 × scale`（scale=22/24 dp → px）再被 scale 放大 ≈ 10.5px（@420dpi），确实会把图标糊成实心块。 |

### 2.6 设备实测（引用协调者，emulator-5554，1080×2400 @420dpi）

- 浅色：顶 `sep` 线 y=2174（2px）、栏内容 62dp（2174..2337）、图标 22dp 顶部 ≈2203、胶囊 x≈105..440 / y≈2205..2305（0.62 格宽 335px、top 12dp、h 100px、r 19dp）落在账本格，选中项图标+文字 `#F7F4EE` 反色、agent `#9A9488`。
- 深色：底 `#15140F`、胶囊 `#F2EDE1`、选中 `#15140F`、未选中 `#847D6F`。
- 交互：点 agent 格（810,2255）→ 胶囊滑到右格、agent 页显示；按返回键 → 回账本且胶囊回左格。
- 与 0.40 WebView（`flag.ledger=false` 六项旧底栏）对比：图标形状 / 11sp 标签 / 38dp 胶囊 / 顶线风格一致。
- 本人核对了 `.orca-outbox/t-20261218-tabbar/shots/` 的 `crop-light3.png`（浅色：左格墨胶囊 + 反色书本图标/「账本」，右格灰色气泡/「agent」，顶线可见）、`crop-dark-agent.png`（深色：右格浅胶囊 + 反色 agent，左格灰色账本）、`crop-web040-light.png`（0.40 基线，同款胶囊+图标+字距），观感一致 ✓。

### 2.7 回归核查

- 生产代码只改 `ui/TabBar.kt`；`T.kt`、`tokens.xml`、`MainActivity.java`、`LedgerScreen.kt`、`Sidebar.kt`、`AgentScreen.kt`、`app/assets/*`、Manifest、Gradle 零 diff（§1.4）。
- 旧成员 `positionPill` / `renderLabels` / `pill` 全仓无残留引用；`TabBar` 唯一构造点 `MainActivity.java:520` 未改。
- 编译通过（`compileDebugKotlin` / `compileDebugJavaWithJavac` 成功，无新增告警与错误）；`S3TabBarTest` 8 例全绿，既有 214 例不回归。

---

## 3. §10.6 脱敏核查（三条命令原始输出 + G 项）

命令（`AGENTS.md §10.6`，排除 `out` / `dl`）：

```powershell
git grep -n -I -E '([A-Za-z]:[\\/][^\\/]|/Users/|/home/[A-Za-z])' -- . ':!out' ':!dl'
git grep -n -I -E '(sk-[A-Za-z0-9_-]{16,}|sk-ant-|sk-proj-|AIza[0-9A-Za-z_-]{30,}|ghp_[A-Za-z0-9]{30,}|github_pat_|AKIA[0-9A-Z]{16}|LTAI[0-9A-Za-z]{12,}|xox[baprs]-)' -- . ':!out' ':!dl'
git grep -n -I -E '(api[_-]?key|secret|token|passw(or)?d|口令|密钥)\s*[:=]\s*[\x22\x27][^<\x22\x27]{8,}' -- . ':!out' ':!dl'
```

> 计数在写入本文件**之前**测得；本文件引用上面命令原文后会按既有惯例 +1～2 行命中，属规则原文自引用。

### 3.1 第 1 条（本机绝对路径 / 用户名）

```text
> git grep -n -I -E '([A-Za-z]:[\\/][^\\/]|/Users/|/home/[A-Za-z])' -- . ':!out' ':!dl'
（exit 0，共 2332 行）
```

按文件聚合（全部落在 `AGENTS.md` 与 `design/**` 的评审文档）：

```text
design/agent/review-agent-model-config-20261218.md = 1182
design/agent/review-s3-r4-20261218.md               = 575
design/agent/review-s3-r3-20261218.md               = 283
design/agent/review-s3-r2-20261218.md               = 140
design/agent/review-s3-20261217.md                  = 70
design/agent/review-s1-20261216.md                  = 19
design/agent/review-s1-independent-20261216.md      = 19
design/agent/review-ledger-parity-r2-20261218.md    = 11
design/agent/review-s0-20261216.md                  = 8
design/tab-wheel/review-gooey-c-20261205-r7.md      = 5
design/agent/review-ledger-parity-20261218.md       = 5
design/agent/review-s2-20261217.md                  = 4
design/agent/review-s1-fix2-20261217.md             = 3
design/agent/review-s1-fix3-20261217.md             = 3
design/agent/review-s1-fix-20261217.md              = 2
AGENTS.md                                           = 2
design/agent/review-s2-fix-20261217.md              = 1
```

非 `AGENTS.md` 且非 `design/` 的命中（过滤后的完整输出）：

```text
（无输出）
```

`AGENTS.md` 的 2 行是 §10 规则表的占位写法（§10.2 允许）与 §10.6 命令原文；`design/**/review-*.md` 的命中全部是历次评审引用同一命令与同一占位原文。无真实路径 / 用户名。

### 3.2 第 2 条（常见密钥前缀）

```text
> git grep -n -I -E '(sk-[A-Za-z0-9_-]{16,}|sk-ant-|sk-proj-|AIza[0-9A-Za-z_-]{30,}|ghp_[A-Za-z0-9]{30,}|github_pat_|AKIA[0-9A-Z]{16}|LTAI[0-9A-Za-z]{12,}|xox[baprs]-)' -- . ':!out' ':!dl'
（exit 0，共 1365 行）
```

按文件聚合：

```text
design/agent/review-agent-model-config-20261218.md = 700
design/agent/review-s3-r4-20261218.md               = 331
design/agent/review-s3-r3-20261218.md               = 161
design/agent/review-s3-r2-20261218.md               = 79
design/agent/review-s3-20261217.md                  = 39
design/agent/review-s1-20261216.md                  = 10
design/agent/review-s1-independent-20261216.md      = 10
app/src/test/java/com/orangefish/lilcount/S4AgentConfigTest.kt = 7
design/agent/review-ledger-parity-20261218.md       = 6
design/agent/review-ledger-parity-r2-20261218.md    = 6
design/agent/review-s0-20261216.md                  = 5
design/agent/review-s2-20261217.md                  = 3
AGENTS.md                                           = 2
design/tab-wheel/review-gooey-c-20261205-r7.md      = 2
design/agent/review-s1-fix-20261217.md              = 1
design/agent/review-s1-fix2-20261217.md             = 1
design/agent/review-s1-fix3-20261217.md             = 1
design/agent/review-s2-fix-20261217.md              = 1
```

非 `AGENTS.md` 且非 `design/` 的命中（完整）：

```text
app/src/test/java/com/orangefish/lilcount/S4AgentConfigTest.kt:117
app/src/test/java/com/orangefish/lilcount/S4AgentConfigTest.kt:138
app/src/test/java/com/orangefish/lilcount/S4AgentConfigTest.kt:160
app/src/test/java/com/orangefish/lilcount/S4AgentConfigTest.kt:164
app/src/test/java/com/orangefish/lilcount/S4AgentConfigTest.kt:169
app/src/test/java/com/orangefish/lilcount/S4AgentConfigTest.kt:198
app/src/test/java/com/orangefish/lilcount/S4AgentConfigTest.kt:211
```

逐条确认：这 7 行是**既有基线**的 `S4AgentConfigTest.kt` 假值测试夹具（占位串，非真实凭据），**不在本轮 `3f79131..1479e43` 的 diff 内**；其余命中全在 `AGENTS.md`（§10.1 规则表占位写法与 §10.6 正则原文）与 `design/**/review-*.md`（历次评审自引用）。

### 3.3 第 3 条（凭据字段被赋真值）

```text
> git grep -n -I -E '(api[_-]?key|secret|token|passw(or)?d|口令|密钥)\s*[:=]\s*[\x22\x27][^<\x22\x27]{8,}' -- . ':!out' ':!dl'
（无输出，exit 1）
```

### 3.4 本轮新增行单独再筛

```powershell
$d = git diff 3f79131..1479e43 --unified=0 | Where-Object { $_ -match '^\+' -and $_ -notmatch '^\+\+\+' }
$d | Select-String -Pattern '([A-Za-z]:[\\/][^\\/]|/Users/|/home/[A-Za-z])'
$d | Select-String -Pattern '(sk-[A-Za-z0-9_-]{16,}|sk-ant-|sk-proj-|AIza[0-9A-Za-z_-]{30,}|ghp_[A-Za-z0-9]{30,}|github_pat_|AKIA[0-9A-Z]{16}|LTAI[0-9A-Za-z]{12,}|xox[baprs]-)'
$d | Select-String -Pattern '(api[_-]?key|secret|token|passw(or)?d|口令|密钥)\s*[:=]\s*["''][^<"'' ]{8,}'
```

```text
added_lines=337
G1 → （无输出）
G2 → （无输出）
G3 → （无输出）
```

### G 项结论

- 三条 `git grep`：第 1 条 2332 行、第 2 条 1365 行，**按路径过滤后**位于 `AGENTS.md` / `design/**` 之外的只有 `app/src/test/.../S4AgentConfigTest.kt` 的 7 行既有假值夹具（不在本轮 diff）；`docs/`、脚本、Gradle、`app/res` 中 0 行。第 3 条无输出（exit 1）。逐条确认均为占位符、命令/正则原文或测试假值，**无真实本机绝对路径、用户名、机器名、设备序列号、口令或 API Key**。
- 本轮 diff 新增行（337 行，6 文件）三类模式筛选全部 **0 命中**。
- 本评审正文全部用 `<repo>` / 相对路径 / 占位写法，不含本机绝对路径、用户名与任何 key。
- **G 项通过。**

---

## 4. Minor 记录（不阻塞）

| 编号 | 级别 | 内容 | 说明 / 可选修法 |
|---|---|---|---|
| m1 | minor | 首帧（`post` 执行之前）胶囊宽仍为 0，而选中项图标/文字已是 `p.bg`（与栏底同色）→ 冷启动最多 1 帧选中项不可见；0.40 web 用 `.wheel:not(.ready) .tab.on{color:var(--label3)}` 规避 | 既有实现同样要等 `onSizeChanged` 才给宽度，非本轮引入；可选：`render()` 在 `laidOutWidth == 0` 时选中色先取 `p.label3` |
| m2 | minor | 顶线 `divider` 画在 62dp 内容区顶部（覆盖 2px），0.40 web 是 `border-top` 加在 62px 之外（总高 63–64px） | 差值 ≈0.76dp；`MainActivity.applyTabInset` 用实测高度，不遮挡内容；观感一致。可不修 |
| m3 | minor(info) | `handleBack` 在「已在账本」分支仍调 `positionBlob(animate = true)`（会 `cancel()` 在途动画并直接写 `translationX`） | 目标即当前位置，无可见影响；旧实现同样每次重定位。可不修 |

---

## 5. 结论汇总

| 项 | 结果 |
|---|---|
| §1 不变量 | `TabBarOverlay` / `TabId` / `TabState` / `TabChrome` 未改；`TabBar` 构造与 `state/choose/selectSilently/handleBack` 签名语义不变；仍两项 `账本` / `agent` 各 50%；栏高 62dp + inset 由 `applyTabInset` 承用 | ✓ |
| §2 视觉 | 纸色底 `p.bg`、顶 `hairline()` `p.sep`、62dp 内容 + 安全区、22dp 图标 + 11sp/0.08em 单行常规标签 + gap 3dp + 底 4dp、38dp 胶囊（0.62 格宽 / top 12dp / r19 / `p.label`）、选中 `p.bg` 反色 / 未选 `p.label3`、无浅灰 pill 无下划线 | ✓ |
| §5 图标路径 | 两条 0.40 原路径逐段一致；viewBox 24、stroke 1.8（viewBox 单位 → 1.65dp）、round cap/join、不填充；`quadTo` 误差 0.091 / 0.085 < 0.1 | ✓ |
| §3 交互 | 整格可点、`select` 为真才回调、重复点静默、200ms `T.motion.base` + `spring()`、reduced motion 直接落位、首帧/宽度变化直接落位、`selectSilently` 静默、`handleBack` 语义不变且回账本 haptic、`choose` haptic(6)+key、受 prefs 门控 | ✓ |
| 协调者两处小修 | `1883eb1`（post 后设宽落位）与 `c90017c`（描边按 viewBox 单位）均正确 | ✓ |
| 单测 | 25 个测试类 **222 例**，0 失败 0 错误 0 跳过；`S3TabBarTest` 8 例（XML `LastWriteTime` 2026-12-18 15:34:47） | ✓ |
| `node --check app/assets/app.js` | exit 0 | ✓ |
| diff 范围 | `3f79131..1479e43`：6 文件 337/43；生产 218/43（≤300/≤120）；`T.kt` / tokens / MainActivity / LedgerScreen / Sidebar / AgentScreen / app/assets / Manifest / Gradle 零 diff | ✓ |
| §10.6 脱敏 | 三条 grep 过滤后无真实命中；本轮新增 337 行三类模式 0 命中；**G 项通过** | ✓ |
| 新问题 | 0 blocker / 0 major / 3 minor（m1–m3，不阻塞） | ✓ |

**最终结论：`approve`** —— spec 逐条满足，无阻塞项，可进入用户验收。
