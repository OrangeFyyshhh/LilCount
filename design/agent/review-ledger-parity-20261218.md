# S3 评审：Phase 2 账本页 0.40 完整复刻（合并后的 main）

- 阶段：S3 评审（新 Codex 会话，只读）
- 任务 ID：`task_0e5080e3c205`
- 评审对象：`9de2919..4a79670`（`4a79670 = merge(p2): 账本页 0.40 完整复刻`，父 commit `9de2919` + `61d2a44`）
- 验收依据：`design/agent/spec-s3-ledger-parity.md`；0.40 事实源 `app/assets/index.html` / `app/assets/app.js`
- 评审日期：2026-12-18
- 设备侧证据：协调者 emulator-5554（1080×2400，401dp 宽，侧边栏 flag 开）实测 hero-top 结论并入本轮；其余以代码走查 + 单测 + 自跑命令为准

## 结论：`changes-required`

| 级别 | 数量 | 编号 |
|---|---|---|
| blocker | 1 | **B1**（hero-top / 编辑器 seg 被 `MATCH_PARENT` 下划线拉成整行宽，协调者设备已实证） |
| major | 2 | **M1**（hero-top 未给 ≡ 留足竖带，heroBig 会压到 ≡）、**M2**（day 模式 hero-top 缺 0.40 的 `space-between`） |
| minor | 11 | m1–m11（见 §5，记录即可） |

修完 B1 / M1 / M2 即可回 S3 复审；m1–m11 不拦，欢迎顺手处理。

---

## 1. 必须实际运行的命令与原始输出

### 1.1 `.\gradlew.bat testDebugUnitTest --no-daemon --console=plain`

```
To honour the JVM settings for this build a single-use Daemon process will be forked. For more on this, please refer to https://docs.gradle.org/8.13/userguide/gradle_daemon.html#sec:disabling_the_daemon in the Gradle documentation.
Daemon will be stopped at the end of the build
Warning: SDK processing. This version only understands SDK XML versions up to 3 but an SDK XML file of version 4 was encountered. This can happen if you use versions of Android Studio and the command-line tools that were released at different times.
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
> Task :app:testDebugUnitTest UP-TO-DATE

BUILD SUCCESSFUL in 10s
30 actionable tasks: 30 up-to-date
```

为排除缓存假绿，又强制全量重跑一次 `.\gradlew.bat testDebugUnitTest --no-daemon --console=plain --rerun-tasks`（原始输出末尾）：

```
> Task :app:compileDebugKotlin
w: file:///<repo>/app/src/com/orangefish/lilcount/ui/LedgerScreen.kt:21:13 'lateinit' is unnecessary: definitely initialized in constructors.
w: file:///<repo>/app/src/com/orangefish/lilcount/ui/LedgerUiState.kt:621:80 Unnecessary non-null assertion (!!) on a non-null receiver of type 'String'.
w: file:///<repo>/app/src/com/orangefish/lilcount/ui/Sidebar.kt:43:13 'lateinit' is unnecessary: definitely initialized in constructors.
w: file:///<repo>/app/src/com/orangefish/lilcount/ui/Sidebar.kt:44:13 'lateinit' is unnecessary: definitely initialized in constructors.
w: file:///<repo>/app/src/com/orangefish/lilcount/ui/Sidebar.kt:45:13 'lateinit' is unnecessary: definitely initialized in constructors.
w: file:///<repo>/app/src/com/orangefish/lilcount/ui/Sidebar.kt:46:13 'lateinit' is unnecessary: definitely initialized in constructors.
w: file:///<repo>/app/src/com/orangefish/lilcount/ui/TabBar.kt:94:13 'lateinit' is unnecessary: definitely initialized in constructors.
w: file:///<repo>/app/src/com/orangefish/lilcount/ui/pages/PageKit.kt:119:15 'lateinit' is unnecessary: definitely initialized in constructors.
w: file:///<repo>/app/src/com/orangefish/lilcount/ui/pages/PageKit.kt:120:15 'lateinit' is unnecessary: definitely initialized in constructors.
w: file:///<repo>/app/src/com/orangefish/lilcount/ui/pages/PageKit.kt:121:15 'lateinit' is unnecessary: definitely initialized in constructors.
w: file:///<repo>/app/src/com/orangefish/lilcount/ui/pages/PageKit.kt:122:15 'lateinit' is unnecessary: definitely initialized in constructors.

> Task :app:compileDebugJavaWithJavac
ע: 某些输入文件使用或覆盖了已过时的 API。
ע: 有关详细信息, 请使用 -Xlint:deprecation 重新编译。

> Task :app:compileDebugUnitTestKotlin
> Task :app:testDebugUnitTest

BUILD SUCCESSFUL in 1m 6s
30 actionable tasks: 30 executed
```

（上段 `file:///<repo>/...` 为把本机工作区绝对路径替换成 `<repo>` 占位后的样子；原始输出里是盘符路径，按 §10.4 脱敏。）

测试结果 XML 汇总（`app/build/test-results/testDebugUnitTest/*.xml`，由脚本聚合，未贴机器名）：

```
files=25 tests=220 failures=0 errors=0 skipped=0
com.orangefish.lilcount.S3LedgerParityTest: tests=14 failures=0 errors=0 skipped=0
com.orangefish.lilcount.S3LedgerStateTest: tests=21 failures=0 errors=0 skipped=0
```

- 全绿；`S3LedgerParityTest` 14 例全过；既有 `S3LedgerStateTest` 21 例不回归；总数 220 = 基线 206 + 14。
- 仅 2 条本轮文件的无害编译告警（`LedgerScreen.kt:21` `lateinit` 多余、`LedgerUiState.kt:621` 多余 `!!`），见 m11。

### 1.2 `node --check app/assets/app.js`

```
（无输出）
exit=0
```

### 1.3 `git diff --numstat 9de2919..4a79670`

```
121	0	app/src/com/orangefish/lilcount/ui/LedgerFx.kt
67	0	app/src/com/orangefish/lilcount/ui/LedgerPaper.kt
868	822	app/src/com/orangefish/lilcount/ui/LedgerScreen.kt
159	3	app/src/com/orangefish/lilcount/ui/LedgerUiState.kt
307	0	app/src/test/java/com/orangefish/lilcount/S3LedgerParityTest.kt
31	0	design/agent/ledger-parity/parity-table.md
```

`git diff --name-status 9de2919..4a79670`：

```
A	app/src/com/orangefish/lilcount/ui/LedgerFx.kt
A	app/src/com/orangefish/lilcount/ui/LedgerPaper.kt
M	app/src/com/orangefish/lilcount/ui/LedgerScreen.kt
M	app/src/com/orangefish/lilcount/ui/LedgerUiState.kt
A	app/src/test/java/com/orangefish/lilcount/S3LedgerParityTest.kt
A	design/agent/ledger-parity/parity-table.md
```

改动上限核对：生产代码（`ui/` 4 个文件）**新增 1215 / 删除 825**（含测试与对照表：新增 1553 / 删除 825）。满足「生产 ≤1600 新增 / ≤1100 删除」（协调者本轮已把删除上限从 400 放宽到 1100）。

### 1.4 §8「其它页零 diff」核对

```
$ git diff --quiet 9de2919..4a79670 -- app/src/com/orangefish/lilcount/ui/T.kt app/res/values/tokens.xml app/res/values-night/tokens.xml app/src/com/orangefish/lilcount/ui/Sidebar.kt app/src/com/orangefish/lilcount/ui/TabBar.kt app/src/com/orangefish/lilcount/ui/AgentScreen.kt app/src/com/orangefish/lilcount/MainActivity.java app/src/com/orangefish/lilcount/ui/BottomSheet.kt app/src/com/orangefish/lilcount/ui/StateView.kt app/src/com/orangefish/lilcount/ui/ConfirmCard.kt app/assets app/AndroidManifest.xml build.gradle.kts app/build.gradle.kts settings.gradle.kts gradle.properties gradle/wrapper/gradle-wrapper.properties
exit=0
（上述路径 `git diff --name-only` 无输出）
```

`T.kt` / `res/values*/tokens.xml` / `Sidebar.kt` / `TabBar.kt` / `AgentScreen.kt` / `MainActivity.java` / `BottomSheet.kt` / `StateView.kt` / `ConfirmCard.kt` / `app/assets/*` / `AndroidManifest.xml` / Gradle 全部无 diff；本次 diff 只有 6 个文件。

---

## 2. 逐条核对（spec §0 / §2 / §3 / §4 / §5 / §6 / §7 / §8）

### §0 冲突裁决 7 条

| # | spec 要求 | 实现证据 | 判定 |
|---|---|---|---|
| 1 | 无 FAB，改 hero 下 `card-action` 行（上下 1px sep、padding 10dp 0、14sp） | `LedgerScreen.kt:247-262`（actionWrap 上下 `line(p.sep)`、`setPadding(0,10dp,0,10dp)`、`tv("记一笔", 14f, ...)`、`ic_plus` 16dp、`›` label3）；全文件无 `fab`/`FloatingActionButton` | ✓ |
| 2 | 无拖动/落位/甩动，固定 5 天窗、选中居中、±5、点选、未来日灰禁 | `LedgerScreen.kt:215-241`（wkPrev/wkNext ±5、`selectDay` 拒未来）、`WeekChartView` `:911-987`（`onTouchEvent` 只取列索引、`!cell.isFuture` 才派发）；无 `BarCarouselView` | ✓ |
| 3 | 全零圆角、无阴影、纸面 `#F7F4EE`/`#15140F` | `LedgerPaper.kt` LIGHT/DARK；`LedgerScreen.kt:136-137,196` 全部 `rounded(*, 0f, ...)`；全文件无 `elevation`/`shadow`/`clipToOutline` | ✓ |
| 4 | 月份选择 4 列网格 + 年箭头（2015..今年），未来月禁用，选中 label 底 + bg 字 | `buildMonthView()` `:680-722`（`GridLayout columnCount=4`、`spec(UNDEFINED,1f)`、`isFutureMonth` 禁用 `alpha .25`、选中 `p.label` 底 `p.bg` 字、年箭头 2015..今年 `pickerPrevYear/pickerNextYear`） | ✓ |
| 5 | 分类区：构成条 + 每分类一行（降序、全部显示、不合并「其他」）；无支出整块隐藏 | `renderCat()` `:373-407`（`rows.isEmpty()` → catTitle+catBlock GONE；`MixBarView`；每行 dot/track/amt/pc）；`LedgerUiState.categoryRows()` `:468-484`（只统计支出、全分类、降序稳定） | ✓ |
| 6 | 三栏：标签固定「结余」，净值为负 pink，口径同 `summary()` | `makeStripCell("结余", 2)` `:210`；`renderHero()` `:338` `applyStripValue(hsNet, s.netText, if (s.netNegative) p.pink else p.label)`；`summary()` 未改 | ✓ |
| 7 | 两 tab + 侧边栏；hero-top 为 ≡ 让位；弹层打开走 `TabBarOverlay` | 两 tab 无 diff；`applyMetrics()` `:115-118` `lead = T.space.l + (sidebar ? touch + s : 0)`、`paddingStart = lead - 20dp`；`LedgerSheet.show()/finishClose()` 调 `TabBarOverlay.sheetShown()/sheetDismissed()`；返回键走 `BackDispatcher.LEVEL_OVERLAY`（`ensureSheet()` `:482-499`） | ✓（但见 **M1**：竖带没留够） |

### §2 `LedgerPaper`

- `Palette` 字段齐全：`bg, elev2, elev3, label, label2, label3, sep, hairline, green, teal, pink, orange, purple, c1..c5, scrim`（`LedgerPaper.kt:14-18`）。
- 浅/深 17 个色值逐一比对 spec §2 表：全部一致（`#F7F4EE/#15140F`、`#EFEBE3/#1E1C16`、`#E6E1D6/#26231B`、`#1C1B18/#F2EDE1`、`#5C574E/#BDB6A6`、`#9A9488/#847D6F`、sep `0x24…/0x26…`=rgba .14/.15、hairline `0x14…`=rgba .08、green/teal/pink/orange/purple、c1..c5 两套、scrim `0x5C1C1B18`=rgba .36 深浅同值）。
- `serif()` = `Typeface.create("serif", NORMAL/BOLD)`，sans 默认 `Typeface.DEFAULT` ✓。
- `catColor(p, name)` 与 0.40 `app.js:65-72` 逐字一致（餐饮 c1 / 日用 c2 / 交通 c3 / 房租 c4 / 其他 c5，其余 label3）✓。
- dot 色：存钱 teal、收入 green、支出按 `catColor`（`buildRecordRow` `:449-451`）✓。
- 只在账本页引用：`LedgerPaper` 仅被 `LedgerScreen.kt` 引用；`LedgerScreen`/`LedgerPaper`/`LedgerFx` 内无 `T.color` / `T.font` / `T.radius`。

### §3 页面结构与量值

| 区块 | 核对结果 |
|---|---|
| 页面骨架 | 单个纵向 `ScrollView`（`overScrollMode=NEVER`，`bg`），`pageBody` 左右 20dp、底 `safeBottom+24dp`（`:115-118,155-158`）；`paddingTop = safeTop+8dp` **挂在 heroTop**（见 m1） |
| error 行 | 12sp pink、可点重试（`:160-165`，`renderHero` `:331-332`）——位置问题见 m1 |
| hero-top | 结构/量值基本齐：HORIZONTAL、VCENTER、minHeight 44dp、`paddingStart = lead - 20dp`、`paddingTop = safeTop+8dp`（`:115-119,166-200`）；seg 13sp、gap 18dp、paddingBottom 7dp、底 1px label（`:144-153,169-176`）；monthNav ‹/› 24×24 + 52dp minW + 当月禁用 `.25`（`:178-192,335`）；heroDate 11sp label3（`:193-194`）；回到今天 22dp 高、1px sep 框、11sp green（`:195-199,336`）。**布局缺陷见 B1 / M1 / M2** |
| big 金额 | serif 60sp（≥1,000,000 元 → 46sp）、¥ 22sp label3、小数 .63em label2、tnum、letterSpacing -0.02、marginTop 6dp（`:201-204,341-352`）；¥ 垂直位置见 m2 |
| delta 行 | 11sp label3、.04em、marginTop 8dp；boldPart label2 + sans-serif-medium（`:205-206,354-361`）✓ |
| hero-strip | marginTop 12、上下 1px sep、三等分、列间 1px sep + 14dp、k 10sp label3 .08em、v serif 17sp（len>10 → 12sp，字距 -0.01/-0.03）、负净值 pink（`:207-218,281-292,363-365,337-338`）✓ |
| net-hint | 10sp label3、marginTop 5、行高 1.5、文案取 `summary().hint`（`:217-218,338`）✓ |
| wk-nav / chart / weekNote / legend | 箭头 24×22（禁用 `.3`）、range 11sp 居中；chart 104dp、31dp 虚线、5 等分、amt 12sp serif、3 柱 5dp gap6 底对齐、收入 α55%、0 值 2dp α50%、今天支出 6dp green、截断尖角 6×4、x 11sp、n serif 10sp、未来日无柱不可点无 amt、weekNote 10sp、legend 16×1dp 线 + 16dp gap（`:219-246,367-371,911-987`）✓（细节 m3/m7） |
| card-action | 见 §0-1 ✓ |
| 分类标题 / cat block | 11sp .1em、12/4dp；mix 5dp（段间 2dp bg 缝）、行 padding 5dp 0、底 1px sep、nm 54dp（6dp 点 + 13sp label2）、track 2dp（≥2% 填充）、amt serif 14sp minW 62 右对齐、pc 10sp 宽 32 右对齐（`:263-268,373-407,989-1012`）✓ |
| listhead / recent / hint | 「最近」+「今日/本月 N 笔」16/4dp；空行 12sp「还没有记录」10dp 0；按日分组 ≤40、组头 11sp .1em 16/6/8、行 padding 11 0、组内第 2 行起 1px sep、time 38dp 10sp、what 15sp、有备注次行 10sp+3dp、val serif 15sp 右对齐（收入/存钱 + 前缀 green/teal）、空/非空 hint 11sp 10dp 1.6 .02em（`:269-279,409-480`）✓ |
| 空/异常 | 仅首次 loading / 首次错误用整屏 `StateView`（`:313-329`）；无记录时走行内「还没有记录」+ 本机提示（符合 §3 后半句）✓ |

### §4 交互逐条

| 动作 | 判定 |
|---|---|
| 5 天窗点选 | ✓（`WeekChartView.onTouchEvent` → `hap(5)`+`key()` → `selectDay`；未来日忽略） |
| wk-nav ‹/› | ✓（±5；› 选中今天禁用；越今天夹今天；目标==当前无操作且不响；haptic 5 + key） |
| seg 今日 / 本月 | ✓（`clickToday` / `clickMonthSegment`；已满足无操作不响；haptic 6 + key） |
| monthNav ‹/› | ✓（`prevMonth` / `nextMonth`；当月禁用；haptic 6 + key） |
| mPick / 月份选择 | ✓（pickerYear=visibleYear；2015..今年；4×3、44dp、elev2、14sp、gap 8dp；未来 `.25` 禁用；选中 label 底 bg 字；`pickMonth()` 后关闭；遮罩/关闭/返回关闭；haptic 6+key） |
| 回到今天 | ✓（haptic 8 + key；`clickToday()`） |
| 记一笔（card-action） | ✓（`openNewEntry()`：`openNewEditor()` + `editCat("food")` + `showEditorSheet()`（haptic 8）；日期 DAY=选中日 / MONTH=今天） |
| 点记录行 / 详情 | ✓（haptic 6 → `showDetailSheetContent`；标题金额 serif 22sp、副标题前缀+分类+备注+dayLabel） |
| 详情→编辑 | ✓（同 sheet 换内容为编辑器，保留原 ts 时/分；「编辑账单」/「改完直接保存」；haptic 8） |
| 详情→删除 | ⚠ 偏差「自绘 LedgerSheet 确认」——见 §6 判定：**接受**（文案/主按钮/写入/音效震动对齐 0.40；按钮顺序 m5） |
| 编辑器 kind | 逻辑 ✓（`editKind` 保留/回退首项；保存文案 保存支出/记收入/存入）；**布局被 B1 破坏（必须修）** |
| 金额输入 | ✓（52sp serif 居中 + ¥ 24sp label3；只数字+单点、≤2 位小数、去点 ≤8 位；>0 才可保存、禁用 `.4`；380ms 后聚焦全选；placeholder 0） |
| 分类 chips | ✓（横滚、8×12、1px sep 框、选中 label 底 bg 字、icon 15dp + 13sp、haptic 6+key） |
| 备注 | ✓（42dp elev2、15sp、placeholder、maxlength 20、marginTop 10） |
| 日期 | ✓（10sp .08em 标签、42dp elev2、`yyyy-MM-dd`、`DatePickerDialog` max=今天、`editDate` 拒未来） |
| 保存 | ✓（`ledger.upsert` 记录体；新 id `<millis>-<5位base36>`（`newRecordId()` `:796-798`）；新 ts 当天 12:00；编辑保留原时分秒 00；成功关层+toast+`coin()`+haptic 12；失败编辑器内 pink「保存失败」不关层）——见 m9（本地更新状态而非 reload） |
| 返回键 | ✓（`BackDispatcher.LEVEL_OVERLAY`；确认卡返回详情，其余 dismiss） |
| 滚动 | ✓（整页滚；`SheetPanel.onMeasure` 限 92% 高；无嵌套） |
| TabBar 隐藏/恢复 | ✓（`LedgerSheet.show()/finishClose()` → `TabBarOverlay`） |
| 加载 | ✓（后台线程 `store.snapshot()` + 主线程渲染，线程名 `lilcount-ledger-load` 沿用旧值；`loadGen` 防过期） |
| 编辑器无删除入口 | ✓ |

### §5 `LedgerUiState` 增补

签名逐条比对 spec §5（`LedgerUiState.kt`）：`WeekCell(date, expenseCents, incomeCents, saveCents, isFuture)` ✓、`weekCells()` ✓、`weekCap()` ✓、`weekOver()` ✓、`weekNote(maxCents)` ✓、`weekRangeText()` ✓、`heroDateText()` ✓、`monthPickText()` ✓、`segDelta(): DeltaText` ✓、`categoryRows(): List<CatRow>` ✓、`catTitleText()` ✓、`dayGroupLabel(d)` ✓、`hasAnyRecords()` ✓、`DeltaText(text, boldPart)` ✓、`CatRow(id, name, amountCents, pct, slot)` ✓、`Categories.defaultCat(kind)` ✓。

口径核对：

- `weekCells` = selectedDate−2..+2（跨月/跨年），索引 2 恒为选中日；save/income 其余归 expense；未来日 `d > today` 且数值仍算 ✓。
- `weekCap` / `niceCeil` / `robustCap` 与 0.40 `app.js:289-310` 同构（分实现，spec 指定）✓。
- `weekRangeText` 仅跨年带年份、`M/d — M/d`、em dash ✓；`heroDateText`「M月D日 · 周X」✓；`monthPickText` 非今年带 `yyyy年` ✓。
- `segDelta`：DAY 用当日支出笔数（只计 expense）；MONTH 空分支两文案；上月为 0 → `N 笔`；否则 `N 笔 · 涨/跌/持平`，`round((total-prev)/prev*100)`，boldPart=涨跌 ✓（口径差异见 m4）。
- `categoryRows`：只统计支出、全部显示、`pct=round(v/total*100)`、降序且同额按 `Categories.expense` 顺序稳定 ✓。
- `defaultDayForView` 未改（当月=今天、其它月=月末）✓；`pickerPrevYear` 钳到 2015 ✓；`openNewEditor` 日期 DAY=选中日 / MONTH=今天 ✓（旧测试语义保持，默认分类由 `openNewEntry()` 注入 food ✓）。

### §6 账本私有弹层（`LedgerSheet`，`LedgerScreen.kt:825-909`）

遮罩 `scrim` 淡入 + 面板上滑 240ms（`T.motion.sheet` + `PathInterpolator(0.32,0.72,0,1)`）✓；面板 `bg` + 顶部 1px sep（`SheetPanel.dispatchDraw`）✓；padding `6/20/20+safeBottom` ✓；最大 92% 可滚 ✓；grabber 32×2 label3 8/12 ✓；标题 serif 22sp 加粗、副标题 11sp label3 .04em 14dp ✓；按钮 48dp 15sp 500、primary=green/bg、secondary=透明+1px sep、ghost=elev2/label、禁用 `.4`、按压 `elev3` ✓。

1. 编辑器顺序：grabber→标题→副标题→kind seg→金额行→chips→备注→日期→错误行→保存 ✓（kind seg 受 B1 影响）。
2. 详情：标题=金额、副标题=前缀+分类+备注+dayLabel、编辑(primary)/删除(ghost pink)/关闭(secondary) ✓。
3. 月份：年导航（`yyyy 年` 13sp label2）→4 列网格→关闭（16dp）✓。
4. 删除确认：未走 `MainActivity` 的 ConfirmCenter，改在 `LedgerSheet` 自绘（`showConfirmContent()` `:746-760`）——**接受**，见 §6 判定。

### §7 `LedgerFx`（`LedgerFx.kt`）

- `updatePrefs(prefsJson)`：从 `snapshot().prefs`（`reload()` 成功时调用，`LedgerScreen.kt:82`）读 `sound`/`haptic`，支持 Boolean / "true"/"false" / 0/1，缺省 true ✓（`resetPrefs()` 未接入调用点，见 m8）。
- `key()`：`ToneGenerator(STREAM_MUSIC, 30)` + `TONE_PROP_BEEP` 50ms，异常静默 ✓。
- `coin()`：`BEEP` 60ms + 80ms 后 `BEEP2` 60ms ✓；`thud()`：`TONE_PROP_NACK` ✓。
- `haptic(view, level)`：5→CLOCK_TICK、6→KEYBOARD_TAP、8→CONTEXT_CLICK、12/14→LONG_PRESS；haptic 关不动；音效关时 `key/coin/thud` 不响 ✓。
- 懒创建、`release()` 在 `LedgerScreen.onDetachedFromWindow` 调（`LedgerScreen.kt:811-815`）✓。

### §8 其它页零 diff

见 §1.4：**全部无 diff**；`app/assets/*`、`AndroidManifest.xml`、Gradle 均未动。

---

## 3. 阻塞项与发现

### B1（blocker，必须修）`makeSegItem()` 的下划线用 `MATCH_PARENT`，把 seg 项量成整行宽

**设备实证（协调者）**：emulator-5554（1080×2400，401dp 宽），hero-top「今日」seg 根 bounds=`[179,108][980,177]`（宽 801px，占满整行剩余宽度），「本月」被挤出视野不可见，下划线被拉满。

**代码根因**：`LedgerScreen.kt:144-149`

```kotlin
private fun makeSegItem(text: String, sizeSp: Float): SegItem {
    val root = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; ... }
    val label = tv(text, sizeSp, p.label3).apply { setPadding(0, 0, 0, dp(7f)) }
    val underline = View(c).apply { setBackgroundColor(p.label) }
    root.addView(label)
    root.addView(underline, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, c.hairline()))  // ← 第 147 行
    return SegItem(root, label, underline)
}
```

`root` 在 `segBox`（HORIZONTAL、WRAP_CONTENT）里拿到 `AT_MOST(可用宽)`；`root` 内 `underline` 是纯 `View` + `MATCH_PARENT` → `getChildMeasureSpec(AT_MOST, MATCH_PARENT)` 仍是 `AT_MOST(可用宽)` → `View.getDefaultSize()` 对 `AT_MOST` 直接返回 `specSize`（不是 `size`）→ 下划线量成整行宽 → `root` 本身被 `resolveSizeAndState` 取到整行宽。`segBox` 里两项都如此，第二项被第一项 + 18dp 挤出屏幕。

**同类隐患（已按要求全量排查）**：

- `buildEditorView()` `:537-550` 的 kind 段（支出/收入/存钱）同样调用 `makeSegItem`，且 `kindRow` 宽度 `MATCH_PARENT` → 三项各自量满 sheet 内容宽：首项「支出」占满整行，后两项在 `measureHorizontal` 里拿 `AT_MOST(0)` → 零宽/不可见、不可点。**同一个 bug 的第二处现场**。
- 其余所有 `MATCH_PARENT` 子项逐一核对：`pageBody` / `heroTop` / `heroBig` / `deltaLine` / `strip` / `stripRow` / `wkNav` / `legend` / `actionWrap` / `catBlock` / `recentBox` / `recent rows` / `editor root` / `month root` / `sheet column` / `holder` 全部位于 `MATCH_PARENT` 或 `EXACTLY`（weight/固定宽）父容器内；`line()` 返回值虽然默认带 `MATCH_PARENT` LP，但所有 `addView(line(...), LP)` 都显式传了 LP；单参 `addView()` 的 9 处（`:147,191,214,234,271,556,607,690,691`）父容器为 HORIZONTAL 或子项自身已有 LP，不会触发该坑（`:147` 的 `label` 是 TextView，AT_MOST 下按文本宽自截，不受影响）。**结论：仅 `makeSegItem` 的 `underline` 一处有该隐患，两处调用都中。**

**修复建议**（二者任一）：

1. 下划线不用 `MATCH_PARENT`：`label.post { underline.layoutParams = LinearLayout.LayoutParams(label.width, c.hairline()) }`（或 `root.addOnLayoutChangeListener` 里同步 `label.width`）；
2. 或者去掉独立下划线 View：`root` 用 `WRAP_CONTENT`，用一个自定义 `View` 在 `onDraw` 里在底部画 1px 线，宽度 = 自身宽（此时根宽由 label 文本宽决定）。

两处调用（hero-top `:169-176`、编辑器 `:539-546`）都要覆盖；修完请协调者设备复测 hero-top 与编辑器 kind 段。

### M1（major，必须修）hero-top 没给 ≡ 留够竖带，heroBig 会压到 ≡ 上

- `applyMetrics()` `:115-118`：`heroTop.setPadding(max(0, lead - side), safeTop + dp(8f), 0, 0)`、`heroTop.minimumHeight = c.dp(T.size.touch)`。
- Android 的 `minimumHeight` **含 padding**（`LinearLayout.measureVertical`：`max(mTotalLength + mPaddingTop + mPaddingBottom, suggestedMinHeight)`）。实测 heroTop 内容带：`paddingTop = safeTop+8dp`（协调者量到 seg 顶 108px ≈ 40dp），seg 高 ≈ 26dp → heroTop 底 ≈ 177px ≈ 66dp，**44dp 的 minimumHeight 根本没生效**（66dp > 44dp）。
- ≡ 在 `Sidebar.kt:82-88` + `applyInsets()`：`top = safeTop + T.space.s(8dp)`、`left = 16dp`、`44×44dp` → 底边 `safeTop + 52dp` ≈ 84dp（≈ 226px）。
- heroBig `:201-204`：`topMargin 6dp` → 顶部 ≈ `heroTop 底 + 6dp` ≈ 72dp（≈ 194px），比 ≡ 底边（84dp）高约 **12dp** 就开始了；heroBig 是 `MATCH_PARENT` 宽、文字从 x=20dp 起，而 ≡ 占 x 16–60dp → 「¥0.00」的首个数字会落在 ≡ 的下半部（约 9–12dp 重叠）。
- 与 §9「≡ 与 hero-top 不重叠」不符，且是默认账本页（sidebar flag 开时）的首屏视觉缺陷。
- 建议：`heroTop.minimumHeight = safeTop + c.dp(T.space.s + T.size.touch)`（或 `minimumHeight = c.dp(T.size.touch)` + `paddingBottom` 补足到 `safeTop + 8dp + 44dp` 之下）；修后设备复测 ≡ 与金额的间距。

### M2（major，必须修）day 模式 hero-top 缺 0.40 的 `justify-content: space-between`

- 0.40 `app/assets/index.html:95`：`.hero-top{display:flex;align-items:center;justify-content:space-between;gap:10px;...}`；day 模式子项是 `seg` + `heroDate` + `回到今天`（monthNav `display:none`）。
  - 选中今天（「回到今天」隐藏）：seg 贴左、**heroDate 贴右边缘**；
  - 选中过去日：seg 贴左、**heroDate 居中**、**「回到今天」贴右边缘**。
- 实现 `:193-199`：`heroDate`（`marginStart 10dp`）与 `backToday`（`marginStart 10dp`）紧跟在 `segBox` 之后左挤；month 模式靠 `monthNav` weight=1 才右对齐，day 模式没有等价的撑开项。
- 结果：默认打开账本（今天）时日期文字贴在「本月」右边，而不是靠右；选过去日后「回到今天」不在右边缘。
- 建议：day 模式给 `heroDate` 加 `weight`（或在其前/后插入 `weight=1` 的 spacer）复刻 space-between 语义；month 模式保持现状。

---

## 4. 协调者点名偏差的判定（4 条）

| 偏差 | 判定 | 依据 |
|---|---|---|
| 删除确认留在账本自绘 `LedgerSheet`，未走 `MainActivity` ConfirmCenter | **接受** | spec §6.4 自相矛盾（既写「走现有原生确认卡（MainActivity ConfirmCenter 的 showConfirmCard 路径 / SandboxConfirm）」又写「按现有 `LedgerScreen` 的 `showDeleteConfirm()` 机制接回 WriteOp」）；§1 禁止改 `MainActivity.java`，且 `ConfirmCenter` 是 `MainActivity` 私有字段、旧 `LedgerScreen.showDeleteConfirm()` 本来就在页内 `BottomSheet` 里自绘。文案（`删掉这笔？` / `± yyyy-M-d · 分类 · ¥x` + `\n删了就找不回来`）、主按钮「删除」、接受后 `ledger.delete` + toast「已删除」+ `thud` + haptic 14、`TabBarOverlay` 收起与恢复、返回键逐层回退，均对齐 §4 与 0.40 `agConfirmLocal`。仅按钮上下顺序与 0.40 卡不同（见 m5）。 |
| 分类颜色按 0.40 `catColor(name)` | **接受** | `LedgerPaper.catColor()` 与 `app.js:65-72` 完全一致；spec §2 括号里的「按 CATS 顺序依次 c1..c5，other/其他 与超出用 label3」与 0.40 源码相互矛盾，按 spec 前言「冲突时以 0.40 源码为准」取源码正确。副作用：`LedgerPaper.slotColor()` 无人使用（m8）。 |
| 5 天 x 轴单字周几（日/一/…） | **接受** | 0.40 `app.js:899-960` `renderWeek()` 里 `wd = ["日","一","二","三","四","五","六"]`、`(isToday ? "今天" : wd[acc.d.getDay()])` 就是单字；spec §3 的「周X」与源码冲突，按前言取源码。建议下次修 spec 文字时同步。 |
| `openNewEntry()` 注入默认 cat `food` | **接受** | 行为与 0.40 一致（新记录 `draft.cat="food"`）；`LedgerUiState.openNewEditor()` 保持旧语义不破坏既有测试，详情/异常行的编辑入口经 `normalizeEditorCat()`（`:513-516`）补齐；`editKind()` 回退 `defaultCat(kind)`。 |

---

## 5. minor 记录（不拦，欢迎顺手修）

- **m1** `errorLine` 位置：`pageBody.setPadding(side, 0, side, ...)` 顶部为 0，`errorLine` 加在 `heroTop` 之前（`:115-118,160-165,200`），`paddingTop = safeTop+8dp` 却挂在 `heroTop` 上 → 首次加载成功后再 reload 失败时，错误行落在 y=0（状态栏下面），且 `heroTop` 又重复顶了一次 `safeTop+8dp`。spec §3 是整页 `paddingTop = safeTop + 8dp`；建议把 paddingTop 挪到 `pageBody`、`heroTop` 只留 `paddingStart` / `minimumHeight`。
- **m2** hero 大金额的「¥」：用 `SpannableStringBuilder` 的 `AbsoluteSizeSpan` 与数字**同基线**（¥ 在左下角）；0.40 `.hero .big .cur{line-height:1.9}` + `align-items:flex-start` 是**顶对齐**（¥ 在数字上部）。建议 ¥ 拆成独立 `TextView`（`gravity TOP`，上内边距约 10dp）或自定义 `ReplacementSpan`。
- **m3** 今天支出柱被截断时，尖角用了 `p.green`（`drawBar(..., if (isToday) p.green else p.label3, ...)` `:948`，尖角画在 `drawBar` `:970-987`）；0.40 `.chart .bar.exp.clipped::after{border-bottom-color:var(--label3)}` 恒为 label3（柱体本身才是 green）。
- **m4** `segDelta()` 上月基数口径：0.40 `app.js` 的 `prevTotal` 过滤是 `!isSave(r)`（**含收入**），spec §5 写的是「上月支出」；实现按 spec（只算支出）。两者不一致，建议下次 spec 修订时定一个口径（若要对齐 0.40 源码，改成 `kind != SAVE`）。
- **m5** 删除确认按钮上下顺序：实现是「删除（primary）在上、取消（secondary）在下」；0.40 确认卡（`agConfirmLocal`）是「取消 在上、删除 在下」。文案与主次都对，只是顺序；如要严丝合缝可调换。
- **m6** `sanitizeAmount()` 两处边缘与 0.40 微差（`LedgerScreen.kt:661-673`）：0.40 允许 8 位后再输入一个 `.`（`slice(0,9)` 会保留尾点），实现直接拒绝；只输入 `.` 时 0.40 得 `.`、实现得 `0.`。两者都不可保存，无功能影响。
- **m7** 尺寸微差：wk-nav 箭头 24×22 + padding 4 → 图标可用区 16×14（0.40 svg 15×15）；月份弹层年箭头 30×26 + padding 5 → 20×16（0.40 16×16）；`makeButton` 未加 `.btn` 的 `letter-spacing: .02em`；`weekNote` 未设 `line-height: 1.5`；`_` 柱图 x 轴文字基线 `h-16dp`、0.40 约 `h-18dp`。
- **m8** 死代码 / 残留状态：`LedgerPaper.slotColor()`（未用）、`LedgerFx.resetPrefs()`（未调用）、`LedgerUiState.monthPickerOpen`（UI 不再读）、`highlightId`（`saveSucceeded` 置位但新 UI 不再高亮也不再清除）、`LedgerUiState.emptyTitle()`（UI 不再调，保留给旧测试）。
- **m9** 保存/删除成功后是本地更新 `state.saveSucceeded()/deleteSucceeded()` + `renderPage()`，不再真去 `store.snapshot()` 重读（spec §4 字面写「重载」）。写库内容与本地推导一致（cents/ts/note/kind/cat 同源），行为等价，记录备查。
- **m10**（**既有，非本轮引入**）`Sidebar` 加在 `ledgerScreen` 之后（`MainActivity.java:542/634`），`TabBarOverlay` 只控制 tab 栏显隐（`updateTabVisibility()`）→ 账本弹层打开时 ≡ 仍画在 scrim 之上（旧 `BottomSheet` 时代同样如此）。spec §9 只要求 tab 栏隐藏与 ≡ 不与 hero-top 重叠；若 0.40 对照要求 scrim 盖住 ≡，需协调者另行决定（本轮禁改 `Sidebar.kt` / `MainActivity.java`）。
- **m11** 编译告警（无害）：`LedgerScreen.kt:21` `lateinit` 多余、`LedgerUiState.kt:621` 多余 `!!`。

---

## 6. §10.6 脱敏核查（原始输出 + G 项）

命令（`AGENTS.md §10.6` 三条，排除 `out` / `dl`）：

```powershell
git grep -n -I -E '([A-Za-z]:[\\/][^\\/]|/Users/|/home/[A-Za-z])' -- . ':!out' ':!dl'
git grep -n -I -E '(sk-[A-Za-z0-9_-]{16,}|sk-ant-|sk-proj-|AIza[0-9A-Za-z_-]{30,}|ghp_[A-Za-z0-9]{30,}|github_pat_|AKIA[0-9A-Z]{16}|LTAI[0-9A-Za-z]{12,}|xox[baprs]-)'
git grep -n -I -E '(api[_-]?key|secret|token|passw(or)?d|口令|密钥)\s*[:=]\s*[\x22\x27][^<\x22\x27]{8,}'
```

### 6.1 第 1 条（本机绝对路径 / 用户名）

```
> git grep -n -I -E '([A-Za-z]:[\\/][^\\/]|/Users/|/home/[A-Za-z])' -- . ':!out' ':!dl'
（exit 0，共 2316 行）
```

按文件聚合（`group-by 文件名` 结果，全部行都在 `AGENTS.md` 与 `design/**` 历史评审内）：

```
design/agent/review-agent-model-config-20261218.md = 1182
design/agent/review-s3-r4-20261218.md               = 575
design/agent/review-s3-r3-20261218.md               = 283
design/agent/review-s3-r2-20261218.md               = 140
design/agent/review-s3-20261217.md                  = 70
design/agent/review-s1-20261216.md                  = 19
design/agent/review-s1-independent-20261216.md       = 19
design/agent/review-s0-20261216.md                  = 8
design/tab-wheel/review-gooey-c-20261205-r7.md      = 5
design/agent/review-s2-20261217.md                  = 4
design/agent/review-s1-fix2-20261217.md             = 3
design/agent/review-s1-fix3-20261217.md             = 3
AGENTS.md                                           = 2
design/agent/review-s1-fix-20261217.md              = 2
design/agent/review-s2-fix-20261217.md              = 1
```

非 `AGENTS.md` 且非 `design/` 的命中（过滤后的完整输出）：

```
（无输出）
```

`AGENTS.md` 的两行原文（§10 规则表占位写法 + §10.6 命令自身）：

```
AGENTS.md:197:| 本机指纹 | 绝对路径（`D:\RuoYi\…`、`C:\Users\<name>\…`、`/home/<name>/…`）…
AGENTS.md:240:git grep -n -I -E '([A-Za-z]:[\\/][^\\/]|/Users/|/home/[A-Za-z])' -- . ':!out' ':!dl'
```

### 6.2 第 2 条（常见密钥前缀）

```
> git grep -n -I -E '(sk-[A-Za-z0-9_-]{16,}|sk-ant-|sk-proj-|AIza[0-9A-Za-z_-]{30,}|ghp_[A-Za-z0-9]{30,}|github_pat_|AKIA[0-9A-Z]{16}|LTAI[0-9A-Za-z]{12,}|xox[baprs]-)'
（exit 0，共 1353 行）
```

按文件聚合：

```
design/agent/review-agent-model-config-20261218.md = 700
design/agent/review-s3-r4-20261218.md               = 331
design/agent/review-s3-r3-20261218.md               = 161
design/agent/review-s3-r2-20261218.md               = 79
design/agent/review-s3-20261217.md                  = 39
design/agent/review-s1-20261216.md                  = 10
design/agent/review-s1-independent-20261216.md       = 10
app/src/test/java/com/orangefish/lilcount/S4AgentConfigTest.kt = 7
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

```
app/src/test/java/com/orangefish/lilcount/S4AgentConfigTest.kt:117:  .putString("key.anthropic", "sk-ant-3333")
app/src/test/java/com/orangefish/lilcount/S4AgentConfigTest.kt:138:  assertEquals("sk-ant-3333", by["anthropic"]!!.key)
app/src/test/java/com/orangefish/lilcount/S4AgentConfigTest.kt:160-211: 6 行（若干测试夹具的假 key 字符串）
```

逐条确认：这 7 行是 **既有基线** 的 `S4AgentConfigTest.kt` 单测夹具（假值，形如 `sk-ant-3333` / `sk-test-…`，不是真实凭据），**不在本轮 `9de2919..4a79670` 的 diff 内**；其余全部位于 `AGENTS.md`（§10.1 规则表占位写法与 §10.6 正则原文）和 `design/**/review-*.md`（历次评审对同一命令 / 占位输出的转述）。

### 6.3 第 3 条（凭据字段被赋真值）

```
> git grep -n -I -E '(api[_-]?key|secret|token|passw(or)?d|口令|密钥)\s*[:=]\s*[\x22\x27][^<\x22\x27]{8,}'
（无输出，exit 1）
```

### 6.4 本轮 diff 新增行单独再筛

```powershell
$added = git diff 9de2919..4a79670 -- . ':!design/**' | Where-Object { $_ -match '^\+' -and $_ -notmatch '^\+\+\+' }
$added | Select-String -Pattern '[A-Za-z]:[\\/][^\\/]|/Users/|/home/[A-Za-z]'                                          # a1
$added | Select-String -Pattern 'sk-[A-Za-z0-9_-]{16,}|sk-ant-|sk-proj-|AIza[0-9A-Za-z_-]{30,}|ghp_[A-Za-z0-9]{30,}|github_pat_|AKIA[0-9A-Z]{16}|LTAI[0-9A-Za-z]{12,}|xox[baprs]-'   # a2
$added | Select-String -Pattern '(api[_-]?key|secret|token|passw(or)?d|口令|密钥)\s*[:=]\s*[\x22\x27][^<\x22\x27]{8,}'   # a3
```

```
added_lines=1522
a1=0
a2=0
a3=0
doc_added=31
ad1=0
ad2=0
ad3=0
```

再把三条 `git grep` 限定在本轮变动的 6 个文件（`LedgerScreen.kt` / `LedgerUiState.kt` / `LedgerPaper.kt` / `LedgerFx.kt` / `S3LedgerParityTest.kt` / `design/agent/ledger-parity/parity-table.md`）：

```
g1_exit=1   （无输出）
g2_exit=1   （无输出）
g3_exit=1   （无输出）
```

### G 项结论

- 三条命令：第 1 条 2316 行、第 2 条 1353 行，**按路径过滤后 0 行**位于 `AGENTS.md` / `design/**` 之外（`app/`、`docs/`、脚本、Gradle 中为 0；`app/` 仅 `S4AgentConfigTest.kt` 7 行既有假值夹具，不在本轮 diff）；第 3 条无输出（exit 1）。逐条确认均为占位符、命令/正则原文或历史评审自引用，**无真实本机绝对路径、用户名、机器名、设备序列号、口令或 API Key**。
- 本轮 diff 新增行（源码/测试 1522 行 + 文档 31 行）三类模式筛选全部 0 命中；限定 6 个改动文件的三条 grep 也全部 0 输出。
- `design/agent/ledger-parity/parity-table.md` 只写相对路径与 token 名，无本机绝对路径。
- 评审正文自身全部使用 `<repo>` / `<toolchain>` / `<jdk>` 占位，不写本机绝对路径与用户名。
- **G 项通过。**

---

## 7. 未覆盖 / 留给协调者的设备项

- 设备截图对照（390×844 / 360×800，浅/深）未在本会话做（只读评审，无设备）；本轮已按协调者 emulator 实测把 B1 并入。
- 修完 B1 / M1 / M2 后，建议协调者复测：① hero-top「今日/本月」宽度与下划线；② ≡ 与金额的竖向间距、≡ 不压 hero-top；③ day 模式日期与「回到今天」的位置（今天 / 过去日各一张）；④ 编辑器 kind 段三项可见可点；⑤ 弹层打开时 ≡ 是否仍在 scrim 之上（m10，既有行为，需定口径）。
- 音效 / 震动实机表现（`LedgerFx`）与「弹层打开 TabBar 隐藏与恢复」由协调者设备对照（静态走查已通过）。

---

## 8. 结论汇总

- 单测 220 / 220 全绿（含 `S3LedgerParityTest` 14 例、`S3LedgerStateTest` 21 例不回归）；`node --check` exit 0；diff 规模 1215/825（生产）在放宽后的上限内；§8 零 diff 通过；§10.6 三条 grep（含新增行与 6 文件重筛）全部 0 命中，**G 项通过**。
- spec §0 / §2 / §3 / §4 / §5 / §6 / §7 逐条核对基本到位，4 条声明偏差均判定接受。
- **阻塞**：B1（`makeSegItem` 下划线 `MATCH_PARENT` 把 seg 量成整行宽；hero-top 设备已实证，编辑器 kind 段同因受害）；**major**：M1（hero-top 未给 ≡ 留足 44dp 竖带，heroBig 压 ≡）、M2（day 模式缺 space-between）。

**最终结论：`changes-required`** —— 修 B1 / M1 / M2（并顺带处理 m1–m11 中的任意项）后回 S3 复审。
