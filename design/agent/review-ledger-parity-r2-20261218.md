# S3 复审（R2）· Phase 2 账本页 0.40 完整复刻整改（B1 / M1 / M2）

> 2026-12-18 · S3 复审（新 Codex 会话，只读）· 任务 `task_0e5080e3c205`
> 评审对象：**合并后的本地 main**，BASE/HEAD = **`ecba69b..9638375`**
> `9638375 = merge(p2-r1): 账本复刻评审整改（B1/M1/M2）`（父 `ecba69b` + `99a4e50`；`99a4e50` 为源提交）
> 本轮 delta：仅 `app/src/com/orangefish/lilcount/ui/LedgerScreen.kt` **+23 / −12**
> 上一轮：`design/agent/review-ledger-parity-20261218.md`（R1，`changes-required`：B1 / M1 / M2；11 条 minor m1–m11 按约定不修，保持现状）
> 验收依据：`design/agent/spec-s3-ledger-parity.md`、0.40 事实源 `app/assets/index.html` / `app/assets/app.js`
> 只读边界：除本文件外未改动任何文件；未做任何 git 写操作；未 push。
> 设备：本会话只读，未独立操作模拟器；设备结论引用协调者 emulator-5554（1080×2400 / 约 411dp 宽，light）实测（§2.4），其余以代码走查 + 单测 + 自跑命令为准。

## 结论：`approve`

R1 的 3 条阻塞项 **B1（blocker）/ M1（major）/ M2（major）均已修复**，本次 delta 未引入新问题，其余项维持 R1 已接受的状态。

- **B1 已修**：`makeSegItem()` 去掉 `MATCH_PARENT` 下划线 View，改 `SegRoot.dispatchDraw` 在底部按 root 宽（= label 宽）画 hairline；hero-top 与编辑器 kind 段两处同源生效。协调者设备实测 hero-top「今日(下划线) 本月」宽度正常、编辑器 3 段全部可见可点。
- **M1 已修**：`heroTop.minimumHeight = safeTop + dp(T.space.s + T.size.touch)`（= `safeTop + 8dp + 44dp`），`heroBig` 顶 = heroTop 底 + 6dp，≡ 底 = `safeTop + 8dp + 44dp` → 无重叠。
- **M2 已修**：day 模式给 `heroDate` 加 `weight = 1`，按选中日切换 `Gravity.END / Gravity.CENTER`；选中今天贴右、选中过去日居中且「回到今天」贴右边缘；month 模式不变。
- 实跑：`testDebugUnitTest` **25 个测试类 220 例 0 失败**（`S3LedgerParityTest` 14、`S3LedgerStateTest` 21 不回归）；`node --check app/assets/app.js` exit 0；`git diff --numstat ecba69b..9638375` = 1 文件 +23/−12；§10.6 三条 grep（含本轮新增行重筛）**G 项通过**。
- 本轮无新增 minor / 未决问题；R1 的 m1–m11 原样保留。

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
> Task :app:javaPreCompileDebug UP-TO-DATE
> Task :app:preDebugUnitTestBuild UP-TO-DATE
> Task :app:javaPreCompileDebugUnitTest UP-TO-DATE
> Task :app:mergeDebugShaders UP-TO-DATE
> Task :app:compileDebugShaders NO-SOURCE
> Task :app:generateDebugAssets UP-TO-DATE
> Task :app:mergeDebugAssets UP-TO-DATE
> Task :app:packageDebugUnitTestForUnitTest UP-TO-DATE
> Task :app:processDebugUnitTestManifest UP-TO-DATE
> Task :app:generateDebugUnitTestConfig UP-TO-DATE
> Task :app:compileDebugKotlin
w: file:///<repo>/app/src/com/orangefish/lilcount/ui/LedgerScreen.kt:21:13 'lateinit' is unnecessary: definitely initialized in constructors.

> Task :app:compileDebugJavaWithJavac
（javac 2 行提示：`ע: <repo>/app/src/com/orangefish/lilcount/MainActivity.java 使用了或覆盖了已过时的 API。` / `ע: 有关详细信息, 请使用 -Xlint:deprecation 重新编译。`；控制台中文按编码显示为乱码，路径按 §10.4 抹为 <repo>）

> Task :app:processDebugJavaRes UP-TO-DATE
> Task :app:bundleDebugClassesToRuntimeJar
> Task :app:bundleDebugClassesToCompileJar
> Task :app:compileDebugUnitTestKotlin
> Task :app:compileDebugUnitTestJavaWithJavac NO-SOURCE
> Task :app:processDebugUnitTestJavaRes UP-TO-DATE
> Task :app:testDebugUnitTest

[Incubating] Problems report is available at: file:///<repo>/build/reports/problems/problems-report.html

BUILD SUCCESSFUL in 1m 41s
30 actionable tasks: 6 executed, 24 up-to-date
```

（`file:///<repo>/...` 与 javac 提示里的盘符路径是脱敏后的样子；原始输出里是本机工作区绝对路径，按 §10.4 替换。）

测试结果 XML 汇总（`app/build/test-results/testDebugUnitTest/*.xml`，全部 `LastWriteTime = 2026/12/18 14:31:55`，为本轮真实重跑写出）：

```
files=25 tests=220 failures=0 errors=0 skipped=0
com.orangefish.lilcount.S3LedgerParityTest: tests=14 failures=0 errors=0 skipped=0
com.orangefish.lilcount.S3LedgerStateTest: tests=21 failures=0 errors=0 skipped=0
```

- 全绿：220 = R1 基线 220（含 `S3LedgerParityTest` 14 例、`S3LedgerStateTest` 21 例不回归）。
- 本轮编译告警只有 `LedgerScreen.kt:21`（`lateinit` 多余，R1 的 m11 既有项），无新增告警。
- 本轮 delta 无新增单测（只改 View 布局，既有 JVM 单测均为 `LedgerUiState` 纯逻辑）；布局正确性由 §2.4 协调者设备实测覆盖。

### 1.2 `node --check app/assets/app.js`

```
（无输出）
exit=0
```

### 1.3 `git diff --numstat ecba69b..9638375`

```
23	12	app/src/com/orangefish/lilcount/ui/LedgerScreen.kt
```

`git log --oneline -5` / `git rev-parse HEAD`：

```
9638375 merge(p2-r1): 账本复刻评审整改（B1/M1/M2）
99a4e50 fix(ledger): B1 seg 下划线 + M1 hero-top ≡ 避让 + M2 day 模式 space-between
ecba69b docs(S3): Phase 2 评审记录 R1（changes-required：B1/M1/M2）
4a79670 merge(p2): 账本页 0.40 完整复刻
61d2a44 feat(ledger): 账本页 0.40 完整复刻（LedgerScreen/LedgerPaper/LedgerFx + 纯逻辑 + 单测）
9638375f074d36ae22d67d248d7e591232ad2ff2
```

merge 核对（无冲突夹带）：

```
$ git diff --name-only 99a4e50 9638375 -- app/src
（无输出，exit=0）           # 合并后 app/src 与 worker 源提交一致
$ git diff --name-only 4a79670 9638375
app/src/com/orangefish/lilcount/ui/LedgerScreen.kt
design/agent/review-ledger-parity-20261218.md
$ git diff --numstat ecba69b..4a79670
0	484	design/agent/review-ledger-parity-20261218.md   # ecba69b 相对 merge(p2) 只多 R1 评审文档
$ git status --short
（空）
```

### 1.4 `git diff --numstat 9de2919..9638375`

```
121	0	app/src/com/orangefish/lilcount/ui/LedgerFx.kt
67	0	app/src/com/orangefish/lilcount/ui/LedgerPaper.kt
879	822	app/src/com/orangefish/lilcount/ui/LedgerScreen.kt
159	3	app/src/com/orangefish/lilcount/ui/LedgerUiState.kt
307	0	app/src/test/java/com/orangefish/lilcount/S3LedgerParityTest.kt
31	0	design/agent/ledger-parity/parity-table.md
484	0	design/agent/review-ledger-parity-20261218.md
```

合计与口径：

| 口径 | 新增 | 删除 | 说明 |
|---|---:|---:|---|
| 生产 `ui/` 4 文件 | **1226** | **825** | `121+67+879+159` / `822+3` |
| 生产 + 单测 + 对照表 | 1564 | 825 | 含 `S3LedgerParityTest.kt` 307、`parity-table.md` 31 |
| 全部 7 文件（含 2 份评审文档） | 2048 | 825 | 含 R1 评审文档 484 |

- 与任务预期「1238 新增 / 825 删除」相差 12 新增，**不是越界**：R1 生产为 1215/825（`LedgerScreen.kt` 868/822）；本轮 patch 为 +23/−12，端点 diff 里 23 行新增有 12 行替换了 `9de2919` 既有行（`LedgerScreen.kt` 868→879，净 +11；删除 822 不变），`git diff` 实测即 1226/825（`1215 + 23 − 12 = 1226`）。无论取 1226 还是 1238，都在 Phase 2 上限（生产 ≤1600 新增 / ≤1100 删除）内。
- 本轮 delta 仍然只有 `LedgerScreen.kt` 一个文件；`app/assets/*`、`AndroidManifest.xml`、Gradle、tokens、其它页零 diff（与 R1 §1.4 结论一致）。

---

## 2. 逐条核对（R1 的 B1 / M1 / M2）

### 2.1 B1（blocker）— `makeSegItem()` 下划线不再 `MATCH_PARENT`

| 核对点 | 证据（`LedgerScreen.kt`） | 判定 |
|---|---|---|
| 下划线不再用 `MATCH_PARENT` | `SegItem` 改为 `(root: SegRoot, label: TextView)`（`:60`），删除独立 underline View；`SegRoot : LinearLayout` 在 `dispatchDraw` 末尾用 `linePaint`（`p.label`）在 `0..width` 底部画 hairline（`:61-70`：`canvas.drawRect(0f, height - h, width.toFloat(), height.toFloat(), linePaint)`），仅 `lineOn` 为真时画 | ✓ |
| 下划线宽度 = label 宽 | `makeSegItem()`（`:154-158`）：`label` 为 TextView（无显式 LP，VERTICAL LinearLayout `addView(label)` 默认 LP 为 MATCH_PARENT 宽 / WRAP_CONTENT 高，AT_MOST 下 TextView 按文本宽量出）；`root` 以 `WRAP_CONTENT` 加入 `segBox`（`:184-186`）或 `kindRow`（`:555-557`）→ root 宽 = label 文本宽 → `dispatchDraw` 用 root 的 `width` 画线 = label 宽 | ✓ |
| 总高度/文字基线不回归 | label 底 padding 由 `dp(7f)` 改为 `dp(7f) + c.hairline()`（`:155`），吸收原来独立 underline 的 hairline 高度 → seg 总高与文字位置不变；线画在底部 hairline 像素内，不压字 | ✓ |
| 选中态切换 | `styleSeg()`（`:159-162`）：`item.root.lineOn = on`，setter `invalidate()`（`:62`）；颜色/字重仍为 on=label + sans-serif-medium、off=label3 | ✓ |
| hero-top 两段生效 | `daySeg = makeSegItem("今日", 13f); monthSeg = makeSegItem("本月", 13f)`（`:178`），`segBox` 内 `WRAP_CONTENT` + `marginEnd 18dp`（`:184-185`） | ✓ |
| 编辑器 kind 段生效 | `buildEditorView()` 的 `kindRow`（`:549-557`）：循环 `LedgerKind.values()` 调 `makeSegItem(label, 13f)`，自身 `WRAP_CONTENT`、非首项 `marginStart = dp(20f)` | ✓ |
| 无残留引用 | 全仓 grep `SegItem` / `SegRoot` / `makeSegItem` / `styleSeg` 只在本文件；无 `.line` 残留；编译通过 | ✓ |
| 设备实测（协调者） | emulator-5554（1080×2400 / 约 411dp 宽，light）：hero-top 现为「≡ 今日(下划线) 本月 …… 12月18日·周五(右)」；编辑器 3 段（支出/收入/存钱）全部可见可点 | ✓ |

### 2.2 M1（major）— hero-top 给 ≡ 留足竖带

| 核对点 | 证据 | 判定 |
|---|---|---|
| 内容带底边 ≥ `safeTop + 8dp + 44dp` | `applyMetrics()` `:127`：`heroTop.setPadding(max(0, lead - side), safeTop + dp(T.space.s), 0, 0)`；`heroTop.minimumHeight = safeTop + dp(T.space.s + T.size.touch)`。`T.space.s = 8f`（`T.kt:53`）、`T.size.touch = 44f`（`T.kt:68`）→ `minimumHeight = safeTop + 52dp`。Android `LinearLayout` 的 `minimumHeight` 含 padding → 高度 = max(paddingTop + 内容高, minimumHeight) = max(`safeTop+8dp+≈24dp`, `safeTop+52dp`) = `safeTop+52dp`，底边 = `safeTop + 8dp + 44dp` | ✓ |
| safeTop 未就绪时的兜底 | `buildPage()` `:176` 初始 `minimumHeight = c.dp(T.space.s + T.size.touch)`（52dp），`applyMetrics()` 在 insets / layout 回调里覆盖为 `safeTop + 52dp` | ✓ |
| heroBig 不压 ≡ | `heroBig` 顶 = heroTop 底 + `topMargin 6dp`（`:213`）≥ `safeTop + 58dp`；≡ 为 `44×44dp`、`topMargin = safeTop + T.space.s`（`Sidebar.kt:82-84`、`applyInsets` `:195-199`）→ 底 = `safeTop + 52dp` → 竖向间距 ≥ 6dp。横向：≡ 占 x 16–60dp，heroTop 内容从 x = `20 + (lead − 20)` 起（侧边栏开时 `lead = T.space.l + T.size.touch + T.space.s = 72dp` → 72dp） | ✓ |
| 设备实测（协调者） | emulator-5554：≡ 与 heroBig 不重叠；hero-top 行改为「≡ 今日(下划线) 本月 …… 日期」 | ✓ |

### 2.3 M2（major）— day 模式 hero-top 的 space-between

| 核对点 | 证据 | 判定 |
|---|---|---|
| heroDate 可撑开 | `:202-203`：`heroDate = tv("", 11f, p.label3, spacingEm = 0.06f, gravity = Gravity.END)`，LP `(0, WRAP_CONTENT, 1f)` + `marginStart = dp(10f)`（R1 前为 `WRAP_CONTENT` 紧贴 segBox 之后） | ✓ |
| 选中今天 → heroDate 贴右 | `renderHero()` `:343-345`：`heroDate.gravity = if (state.selectedDate != now) Gravity.CENTER else Gravity.END; heroDate.requestLayout()`；`:347` 选中今天时 `backToday` GONE、`:342` `monthNav` GONE → `heroDate` 权重 1 吃满剩余宽、文字 `END` 贴右边缘（对齐 0.40 `.hero-top{justify-content:space-between}` 下 seg + heroDate） | ✓ |
| 选中过去日 → heroDate 居中 + 回到今天贴右 | 过去日时 `backToday` VISIBLE（`:347`，`WRAP_CONTENT` + `marginStart 10dp`，`:208`）贴在 heroTop 右边缘；`heroDate` 权重 1 的槽位 = `[segBox右 + 10dp, backToday左 − 10dp]`，`Gravity.CENTER` 居中。两侧 margin 都是 10dp，文字中心 = `(segBox右 + backToday左) / 2`，与 0.40 space-between 下的居中位置等价 | ✓ |
| month 模式保持不变 | month 模式 `heroDate` GONE（`:342`）、`backToday` GONE（`:347`），`monthNav` 仍为 weight 1（`:201`）→ 布局与 R1 前一致 | ✓ |
| 设备实测（协调者） | 选 12/17 后「12月17日·周四」居中 +「回到今天」在右；选今天时「12月18日·周五」贴右；本月模式 / 月份弹层（4 列、12月选中）正常 | ✓ |

### 2.4 协调者设备实测（引用）

- 环境：emulator-5554，1080×2400 / 约 411dp 宽，light。
- hero-top：`≡　今日(下划线)　本月 …… 12月18日·周五(右)`；选 12/17 后 `12月17日·周四` 居中 + `回到今天` 右边缘。
- 编辑器：3 段（支出/收入/存钱）全部可见可点。
- 本月模式 / 月份弹层（4 列、12 月选中）正常；≡ 与 heroBig 不重叠。
- 本会话未独立操控模拟器，以上为协调者实测事实引用。

### 2.5 回归核查（本轮 delta 之外是否有被动）

- 本轮只改 `LedgerScreen.kt`（+23/−12）；merge 后 `app/src` 与 worker 源提交 `99a4e50` 完全一致（`git diff --name-only 99a4e50 9638375 -- app/src` 空）。
- 其它页 / tokens / `T.kt` / `Sidebar.kt` / `TabBar.kt` / `AgentScreen.kt` / `MainActivity.java` / `app/assets/*` / `AndroidManifest.xml` / Gradle：零 diff。
- R1 的 minor m1–m11 保持原样，未因本轮改动而变化（m1 `errorLine` 位置、m2 ¥ 基线、m3 尖角色、m4 segDelta 口径、m5 确认卡按钮顺序、m6 sanitizeAmount 边缘、m7 尺寸微差、m8 死代码、m9 本地更新、m10 弹层时 ≡ 在 scrim 之上（既有）、m11 编译告警）。
- 本轮未引入新的阻塞或 minor；`LedgerScreen.kt:21` 的 `lateinit` 告警是既有 m11。

---

## 3. §10.6 脱敏核查（三条命令原始输出 + G 项）

命令（`AGENTS.md §10.6`，排除 `out` / `dl`）：

```powershell
git grep -n -I -E '([A-Za-z]:[\\/][^\\/]|/Users/|/home/[A-Za-z])' -- . ':!out' ':!dl'
git grep -n -I -E '(sk-[A-Za-z0-9_-]{16,}|sk-ant-|sk-proj-|AIza[0-9A-Za-z_-]{30,}|ghp_[A-Za-z0-9]{30,}|github_pat_|AKIA[0-9A-Z]{16}|LTAI[0-9A-Za-z]{12,}|xox[baprs]-)'
git grep -n -I -E '(api[_-]?key|secret|token|passw(or)?d|口令|密钥)\s*[:=]\s*[\x22\x27][^<\x22\x27]{8,}'
```

### 3.1 第 1 条（本机绝对路径 / 用户名）

```
> git grep -n -I -E '([A-Za-z]:[\\/][^\\/]|/Users/|/home/[A-Za-z])' -- . ':!out' ':!dl'
（exit 0，共 2321 行）
```

按文件聚合（全部命中都落在 `AGENTS.md` 与 `design/**`）：

```
design/agent/review-agent-model-config-20261218.md = 1182
design/agent/review-s3-r4-20261218.md               = 575
design/agent/review-s3-r3-20261218.md               = 283
design/agent/review-s3-r2-20261218.md               = 140
design/agent/review-s3-20261217.md                  = 70
design/agent/review-s1-20261216.md                  = 19
design/agent/review-s1-independent-20261216.md      = 19
design/agent/review-s0-20261216.md                  = 8
design/agent/review-ledger-parity-20261218.md       = 5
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

`AGENTS.md` 的 2 行（§10 规则表占位写法 + §10.6 命令自身）：

```
AGENTS.md:197:| 本机指纹 | 绝对路径（`D:\RuoYi\…`、`C:\Users\<name>\…`、`/home/<name>/…`）…
AGENTS.md:240:git grep -n -I -E '([A-Za-z]:[\\/][^\\/]|/Users/|/home/[A-Za-z])' -- . ':!out' ':!dl'
```

`design/agent/review-ledger-parity-20261218.md` 的 5 行（R1 文档自身引用同一条命令正则 + `AGENTS.md:197` 原文，非真实路径）：

```
design/agent/review-ledger-parity-20261218.md:342:git grep -n -I -E '([A-Za-z]:[\\/][^\\/]|/Users/|/home/[A-Za-z])' -- . ':!out' ':!dl'
design/agent/review-ledger-parity-20261218.md:350:> git grep -n -I -E '([A-Za-z]:[\\/][^\\/]|/Users/|/home/[A-Za-z])' -- . ':!out' ':!dl'
design/agent/review-ledger-parity-20261218.md:383:AGENTS.md:197:| 本机指纹 | 绝对路径（`D:\RuoYi\…`、`C:\Users\<name>\…`、`/home/<name>/…`）…
design/agent/review-ledger-parity-20261218.md:384:AGENTS.md:240:git grep -n -I -E '([A-Za-z]:[\\/][^\\/]|/Users/|/home/[A-Za-z])' -- . ':!out' ':!dl'
design/agent/review-ledger-parity-20261218.md:436:$added | Select-String -Pattern '[A-Za-z]:[\\/][^\\/]|/Users/|/home/[A-Za-z]'                                          # a1
```

### 3.2 第 2 条（常见密钥前缀）

```
> git grep -n -I -E '(sk-[A-Za-z0-9_-]{16,}|sk-ant-|sk-proj-|AIza[0-9A-Za-z_-]{30,}|ghp_[A-Za-z0-9]{30,}|github_pat_|AKIA[0-9A-Z]{16}|LTAI[0-9A-Za-z]{12,}|xox[baprs]-)'
（exit 0，共 1359 行）
```

按文件聚合：

```
design/agent/review-agent-model-config-20261218.md = 700
design/agent/review-s3-r4-20261218.md               = 331
design/agent/review-s3-r3-20261218.md               = 161
design/agent/review-s3-r2-20261218.md               = 79
design/agent/review-s3-20261217.md                  = 39
design/agent/review-s1-20261216.md                  = 10
design/agent/review-s1-independent-20261216.md      = 10
app/src/test/java/com/orangefish/lilcount/S4AgentConfigTest.kt = 7
design/agent/review-ledger-parity-20261218.md       = 6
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
app/src/test/java/com/orangefish/lilcount/S4AgentConfigTest.kt:117: .putString("key.anthropic", "sk-ant-3333")
app/src/test/java/com/orangefish/lilcount/S4AgentConfigTest.kt:138: assertEquals("sk-ant-3333", by["anthropic"]!!.key)
app/src/test/java/com/orangefish/lilcount/S4AgentConfigTest.kt:160-211: 5 行（既有单测夹具里的假 key 字符串）
```

逐条确认：这 7 行是 **既有基线** 的 `S4AgentConfigTest.kt` 单测夹具（假值 `sk-ant-3333` 等，不是真实凭据），**不在本轮 `ecba69b..9638375` 的 diff 内**；其余全部位于 `AGENTS.md`（§10.1 规则表占位写法与 §10.6 正则原文）和 `design/**/review-*.md`（历次评审对本命令 / 占位输出的转述）。

### 3.3 第 3 条（凭据字段被赋真值）

```
> git grep -n -I -E '(api[_-]?key|secret|token|passw(or)?d|口令|密钥)\s*[:=]\s*[\x22\x27][^<\x22\x27]{8,}'
（无输出，exit 1）
```

### 3.4 本轮新增行单独再筛

```powershell
$added = git diff ecba69b..9638375 -- . | Where-Object { $_ -match '^\+' -and $_ -notmatch '^\+\+\+' }
$added | Select-String -Pattern '[A-Za-z]:[\\/][^\\/]|/Users/|/home/[A-Za-z]'                                          # a1
$added | Select-String -Pattern 'sk-[A-Za-z0-9_-]{16,}|sk-ant-|sk-proj-|AIza[0-9A-Za-z_-]{30,}|ghp_[A-Za-z0-9]{30,}|github_pat_|AKIA[0-9A-Z]{16}|LTAI[0-9A-Za-z]{12,}|xox[baprs]-'   # a2
$added | Select-String -Pattern '(api[_-]?key|secret|token|passw(or)?d|口令|密钥)\s*[:=]\s*[\x22\x27][^<\x22\x27]{8,}'   # a3
```

```
added_lines=23
a1=0
a2=0
a3=0
```

再把三条 `git grep` 限定在本轮唯一改动文件 `app/src/com/orangefish/lilcount/ui/LedgerScreen.kt`：

```
g1=1   （无输出）
g2=1   （无输出）
g3=1   （无输出）
```

### G 项结论

- 三条命令：第 1 条 2321 行、第 2 条 1359 行，**按路径过滤后 0 行**位于 `AGENTS.md` / `design/**` 之外（`app/` 仅 `S4AgentConfigTest.kt` 7 行既有假值夹具，不在本轮 diff；`docs/`、脚本、Gradle 中为 0）；第 3 条无输出（exit 1）。逐条确认均为占位符、命令/正则原文或历史评审自引用，**无真实本机绝对路径、用户名、机器名、设备序列号、口令或 API Key**。
- 本轮 diff 新增行（`ecba69b..9638375`，23 行，全在 `LedgerScreen.kt`）三类模式筛选全部 0 命中；限定该文件的三条 grep 也全部 0 输出（exit 1）。
- 说明（**非本轮新增**）：第 1 条命中里 `design/agent/review-ledger-parity-20261218.md` 的 5 行是 R1 评审文档引用的命令正则与 `AGENTS.md:197` 原文（`D:\RuoYi\…` 是 §10.2 允许的占位写法），属 `ecba69b` 基线，不是真实路径；本轮未新增此类行。
- 评审正文自身全部使用 `<repo>` / `<toolchain>` 占位，不写本机绝对路径与用户名。
- **G 项通过。**

---

## 4. 未覆盖 / 留给协调者

- 设备侧证据（emulator-5554 的 hero-top / 编辑器 kind 段 / 回到今天 / 本月模式 / 月份弹层 / ≡ 与 heroBig）为协调者实测事实，本会话未独立操控模拟器；如需补强，可在 360dp 窄屏与深色模式下各看一眼 hero-top，非阻塞。
- R1 的 m1–m11 按约定不修，保持现状；本轮未新增 minor。

---

## 5. 结论汇总

| 项 | 结果 |
|---|---|
| B1（blocker） | **已修**：`SegRoot.dispatchDraw` 按 label 宽画 hairline（`LedgerScreen.kt:60-70,154-162`）；hero-top / 编辑器 kind 段两处生效；设备实测通过 |
| M1（major） | **已修**：`heroTop.minimumHeight = safeTop + dp(T.space.s + T.size.touch)`（`:127`）+ `heroBig` `topMargin 6dp`（`:213`）；≡ 底 `safeTop + 52dp`、heroBig 顶 ≥ `safeTop + 58dp`；设备实测不重叠 |
| M2（major） | **已修**：`heroDate` weight 1（`:203`）+ `Gravity.END/CENTER`（`:343-345`）；今天贴右、过去日居中 + 回到今天贴右；month 模式不变 |
| 单测 | 25 个测试类 220 例，0 失败 0 错误 0 跳过（`LastWriteTime` 2026/12/18 14:31:55） |
| `node --check app/assets/app.js` | exit 0 |
| 本轮 diff | `ecba69b..9638375`：仅 `LedgerScreen.kt` +23/−12；Phase 2 累计 `9de2919..9638375` 生产 1226/825（口径见 §1.4） |
| §10.6 脱敏 | 三条 grep 过滤后 0 真实命中；本轮新增 23 行三类模式 0 命中；**G 项通过** |
| 新问题 | 无 blockers / majors / 新 minors |

**最终结论：`approve`** —— B1 / M1 / M2 均已闭环，无新问题，可进入用户验收。
