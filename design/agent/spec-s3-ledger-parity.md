# S1 设计：账本页 UI 完整复刻 0.40（原生 View，保留性能）

> 阶段：S1 设计（Codex）· 任务 `task_0e5080e3c205` · 2026-12-18
> 需求源：`PROJECT.md §12.22`（用户 2026-12-18 定案）。本 spec **覆盖** `spec-s3-ui-core.md §1` 与
> `spec-s3-ui-nav.md §2` 中所有账本视觉条款；其余页面仍按旧 spec。
> 事实源（冲突时以 0.40 源码为准）：`app/assets/index.html`（CSS 13–345、`#p-ledger` ~486–540、
> 弹层 ~718–770）与 `app/assets/app.js`（工具 252–310、周窗+主体 790–1100、月份/编辑器/详情/删除 1100–1445）。
> 旧文档 `design/paper-ledger/`、`design/ledger-week-center/`、`design/ledger-month-strip/`、`design/tab-wheel/` 作辅助。

## 0. 冲突裁决（与任务单文字 / 旧 spec 不同处，以 0.40 源码为准）

1. **没有 FAB**：0.40 是 hero 下方一行 `card-action`「＋ 记一笔 ›」（上下 1px sep，padding 10dp 0，14sp）。
   S3 的 `fab` 与底部居中「记一笔」按钮删除。
2. **没有拖动 / 落位 / 甩动**：0.40 的 5 天窗口早已去掉自由滑动（`app.js:795-800`），一屏固定 5 天、
   选中日恒在正中第 3 格、左右箭头 ±5 天、点某天选中（未来日灰显无柱不可点）。S3 `BarCarouselView` 删除。
3. **全零圆角、无阴影**：纸张底色 `#F7F4EE`（深 `#15140F`），数字用 serif（宋体），无卡片边框/投影。
4. **月份选择**：4 列网格 + 年份箭头（2015..今年），未来月禁用；选中 = label 底 + bg 字。
5. **分类区**：构成条 + 每分类一行（按金额降序、全部显示，不合并「其他」）；无支出时整块隐藏。
6. **三栏**：结余标签固定「结余」；净值为负用 pink（不是 danger）；口径与 `LedgerUiState.summary()` 一致。
7. **导航差异（用户明确）**：底部只有「账本 / agent」两 tab，其余入口走 S3 侧边栏；账本 hero-top 为侧边栏
   `≡` 让位（同 `AgentScreen.topLead()`：`T.space.l + T.size.touch + T.space.s`，仅 `UiFlags.sidebar(c)` 时）；
   ≡ 顶在 `safeTop + T.space.s`、高 `T.size.touch`，hero-top 取 `paddingTop = safeTop + T.space.s`、`minHeight = T.size.touch`。
   弹层打开时经 `TabBarOverlay.sheetShown()/sheetDismissed()` 收起 tab 栏（沿用现有机制）。

## 1. 文件所有权（Phase 2 单 worker）

| 文件 | 动作 |
|---|---|
| `ui/LedgerScreen.kt` | 重写视觉/交互；保留公开构造 `(Context, DataStore)` 与 `reload()` / `openNewEntry()` / `onResumeRefresh()` |
| `ui/LedgerUiState.kt` | 只增纯逻辑（§5）；保留既有函数与语义 |
| `ui/LedgerPaper.kt`（新） | 账本私有色/字体常量（§2） |
| `ui/LedgerFx.kt`（新） | 音效/震动（§7） |
| `test/.../S3LedgerParityTest.kt`（新） | 见 §9 |
| `design/agent/ledger-parity/parity-table.md`（新，可选） | 对照表（如写，文字版入库；`shots/` 不入库） |

**不得改**：`T.kt`、`res/values*/tokens.xml`、`Sidebar.kt`、`TabBar.kt`、`AgentScreen.kt`、`MainActivity.java`、
`BottomSheet.kt`、`StateView.kt`、`ConfirmCard.kt`、`app/assets/*`、`AndroidManifest.xml`、Gradle。
如发现必须改公共区，先 escalation。

## 2. `LedgerPaper.kt`（账本私有 token，禁止在别处引用）

`object LedgerPaper`：`data class Palette(bg, elev2, elev3, label, label2, label3, sep, hairline, green, teal, pink, orange, purple, c1..c5, scrim)`；
`fun of(c: Context): Palette` 按 night 模式（`Configuration.UI_MODE_NIGHT_MASK`）返回：

| 名 | 浅 | 深 |
|---|---|---|
| bg | `#F7F4EE` | `#15140F` |
| elev2 | `#EFEBE3` | `#1E1C16` |
| elev3 | `#E6E1D6` | `#26231B` |
| label | `#1C1B18` | `#F2EDE1` |
| label2 | `#5C574E` | `#BDB6A6` |
| label3 | `#9A9488` | `#847D6F` |
| sep | `rgba(28,27,24,.14)` | `rgba(242,237,225,.15)` |
| hairline | `rgba(28,27,24,.08)` | `rgba(242,237,225,.08)` |
| green | `#2F5D50` | `#7FB59C` |
| teal | `#3A5B7D` | `#7C9FC4` |
| pink | `#A8492F` | `#C8714F` |
| orange | `#A1741F` | `#C79A45` |
| purple | `#6A4F70` | `#9C82A6` |
| c1..c5 | `#A8492F,#2F5D50,#3A5B7D,#A1741F,#6A4F70` | `#C8714F,#6FA890,#7C9FC4,#C39A45,#9C82A6` |
| scrim | `rgba(28,27,24,.36)` | 同左 |

- serif：`Typeface.create("serif", Typeface.NORMAL)`（数字/标题用）；sans = 默认 `Typeface.DEFAULT`。
- 分类颜色映射与 0.40 `catColor` 一致（按 `CATS` 顺序依次 c1..c5，`other/其他` 与超出用 label3）；
  `LedgerUiState.Categories` 已有 `slot`，直接映射 `c1..c5`；dot 颜色：存钱 teal、收入 green、支出按分类色。

## 3. 页面结构与量值（0.40 CSS 逐项对照）

页面只有**一个纵向 ScrollView**（`overScrollMode=NEVER`），内容左右 padding 20dp；`paddingTop = safeTop + 8dp`；
`paddingBottom = safeBottom + 24dp`；背景 `bg`。

```
[error 行（仅 loadError 时显示，12sp pink，点击重试）]
hero（无卡片壳）
 ├ hero-top（HORIZONTAL，minHeight 44dp，VCENTER，gap 10dp，paddingStart = topLead - 20dp）
 │   ├ seg 今日|本月（13sp；on: label + 底 1px label；off: label3；gap 18dp；paddingBottom 7dp）
 │   ├ monthNav（仅 month 模式）：‹ 24×24 · 「M月」/「yyyy年M月」13sp label2 minW 52 居中 · › 24×24（当月禁用 opacity .25）
 │   ├ heroDate（仅 day 模式）：11sp label3，「M月D日 · 周X」
 │   └ 回到今天（仅 day 且非今天）：高 22dp，padding 0 8dp，1px sep 边框，11sp green，文字「回到今天」
 ├ big 金额：serif 60sp（|total| ≥ 1,000,000 元 → 46sp）；「¥」22sp label3；整数 + 小数（.63em≈38sp，label2）；marginTop 6dp
 ├ delta 行：11sp label3，marginTop 8dp；强调段 label2 500（见 §5 delta）
 ├ hero-strip：marginTop 12dp；上/下 1px sep；三等分：k 10sp label3（字距 .08em），v serif 17sp（`money.length>10` → 12sp）；
 │   列间 1px sep + paddingStart 14dp；收入 / 存钱 / 结余（负 → pink）
 ├ net-hint：10sp label3，marginTop 5dp（文案同 `LedgerUiState.summary().hint`）
 ├ wk-nav：marginTop 12dp；箭头 24×22（icon 15dp，禁用 opacity .3）；range 11sp label3 居中
 ├ chart：height 104dp；底 31dp 处 1px 虚线 sep；5 等分列：
 │   ├ amt（serif 12sp label2，高 14dp，仅居中列可见；支出「−¥x」label2，无支出取收入/存钱较大者「+¥x」green/teal，否则「—」）
 │   ├ bars：高 54dp，3 柱 5dp 宽 gap 6dp 底部对齐（支出 label3 / 收入 green α55% / 存钱 teal；0 值 2dp 高 α50%）；
 │   │   今天支出柱 6dp 宽 green；被截断柱（v > cap）顶部画 6×4dp 同色尖角
 │   ├ x：11sp label3（今天→「今天」，否则 周X；居中列 label 500）+ n：serif 10sp label3「M/D」
 │   └ 未来日：无柱、不可点、不显示 amt
 ├ weekNote（仅 over）：10sp label3
 └ legend：marginTop 6dp；三项 gap 16dp：16×1dp 线（label3/green/teal）+ 11sp label3 支出/收入/存钱
card-action「＋ 记一笔 ›」：marginTop 12dp，上/下 1px sep，padding 10dp 0；icon 16dp + 14sp label；chevr 右对齐 label3
section-title 分类标题：11sp label3 字距 .1em，marginTop 12dp / bottom 4dp；无支出时隐藏
cat block：mix（5dp 高构成条，段间 2dp bg 色缝）+ 每分类行（padding 5dp 0，底 1px sep）：
   nm 54dp（6dp 圆点 + 13sp label2）；track 2dp 高 sep 底，填充宽 = max(2%, v/maxV)；amt serif 14sp minW 62 右对齐；pc 10sp label3 宽 32 右对齐
listhead：margin 16dp 0 4dp；左「最近」11sp label3 字距 .1em；右「今日 N 笔」/「本月 N 笔」11sp label3
recent box：空 → 12sp label3「还没有记录」padding 10dp 0；非空 → 按日分组（最多 40 行）：
   组头 11sp label3 字距 .1em，margin 16dp 6dp 8dp「今天/昨天/M月D日」
   行：padding 11dp 0；组内第 2 行起顶 1px sep；time 38dp 10sp label3「HH:mm」；what flex1 15sp label
   （有备注：备注 + 次行 10sp label3 6dp 点 + 分类 + 「 · 存入/ · 收入」；无备注：点 + 分类 + tag）；
   val serif 15sp 右对齐（收入/存钱 + 前缀，green/teal）
ledgerHint：11sp label3；仅无记录时显示「数据只在本机，不会上传。」
```

- 空/异常：数据层未就绪或读取失败时沿用 `StateView`（首屏标题 `state.emptyTitle()`，副标题「点下面记一笔」或 0.40
  文案；按钮「记一笔」→ `openNewEntry()`）；错误条按上表配色。0.40 的 `空态` 是行内「还没有记录」——无记录时
  页面正常显示 hero + chart + 空行，**不再整屏 StateView 空态**（仅读取失败/未就绪用 StateView）。
- 文本截断：列表 `slice(0, 40)`；行内 what/val 单行 ellipsis。

## 4. 交互（逐条对齐 0.40 `app.js`）

| 动作 | 行为 |
|---|---|
| 点 5 天窗口某天 | 未来日忽略；否则 `selectDay`（切 DAY、若跨月同步可见月、`followToday = 今天`）；haptic 5 + audio.key |
| ‹ / ›（wk-nav） | ±5 天；› 在选中今天时禁用；› 目标越过今天 → 夹到今天；若目标 == 当前选中日则无操作；haptic 5 + audio.key |
| seg 今日 | 切 DAY + 选中今天 + visible 当月 + followToday=true；已满足时无操作；haptic 6 + audio.key |
| seg 本月 | 切 MONTH（保留 selDay/visible）；已 MONTH 时无操作；haptic 6 + audio.key |
| monthNav ‹ | `prevMonth()`：强制 MONTH、followToday=false、visible 上月、selDay=defaultDayForView；haptic 6 + key |
| monthNav › | 当月时禁用；否则 `nextMonth()`；haptic 6 + key |
| 月份按钮 mPick | 打开月份选择弹层（pickerYear = visibleYear）；haptic 6 + key |
| 回到今天 | 今天 + 当月 + DAY + followToday；haptic 8 + key |
| 月份选择 | 年 ‹ ›（2015..今年）；4×3 格「1月..12月」44dp 高、elev2 底、14sp、gap 8dp；未来月 opacity .25 禁用；选中（visible==pickerYear && month && MONTH）label 底 bg 字；点选 `pickMonth()` 后关闭；点遮罩/关闭按钮/返回关闭；haptic 6 + key |
| 记一笔（card-action） | 打开编辑器：新记录，kind=支出，cat=`food`，金额空，日期 =（DAY 模式 ? selectedDate : 今天）；haptic 8 |
| 点记录行 | 打开记录详情弹层（haptic 6） |
| 详情→编辑 | 关闭详情，打开编辑器（载入该记录，保留原 ts 的时/分；标题「编辑账单」，副「改完直接保存」） |
| 详情→删除 | 打开确认卡（原生 ConfirmCenter 路径，与现有删除确认一致）：标题「删掉这笔？」副「± YYYY-M-D · 分类 · ¥x\n删了就找不回来」主按钮「删除」；接受 → 写 `ledger.delete`、toast「已删除」、audio.thud、haptic 14 |
| 编辑器 kind | 支出 / 收入 / 存钱（`seg tight` 同段样式，13sp，gap 20dp，底 1px sep）；切换时当前 cat 不在新 kind → 取新 kind 第一项；保存按钮文案 保存支出 / 记收入 / 存入 |
| 金额输入 | 52sp serif 居中（`¥` 24sp label3）；只允许数字+单个小数点，小数 ≤2 位，去点后 ≤8 位；>0 才可保存（禁用 opacity .4）；打开后自动聚焦并全选；空显示 placeholder「0」 |
| 分类 chips | 横向滚动；8×12 padding、1px sep 边框；选中 = label 底 + bg 字；icon 15dp + 13sp；haptic 6 + key |
| 备注 | 42dp 高 elev2 底，15sp，placeholder「备注（可不填）」，maxlength 20；marginTop 10dp |
| 日期 | 字段标签「日期」10sp label3 字距 .08em；42dp elev2 底，值 `yyyy-MM-dd`；点击原生 DatePickerDialog（max = 今天）；改后更新日期 |
| 保存 | 写 `{"op":"ledger.upsert","record":{id,ts,amount(元),kind,cat,note}}`（新 id 同 0.40：`<millis>-<5位base36>`；新 ts = 当天 12:00；编辑保留原时分秒 00）；成功 → 关弹层、重载、toast「已记/已存入/已改好 ¥x」、audio.coin(cat) + haptic 12；失败 → 编辑器内错误行（pink 12sp）「保存失败」，不关弹层 |
| 返回键 | 弹层（编辑器/详情/月份/确认卡）逐层关闭；由 `BackDispatcher.LEVEL_OVERLAY` 管（沿用） |
| 下拉/滚动 | 整页滚动；弹层内容可滚动（最大 92% 高）；无嵌套滚动 |
| 打开弹层 | `TabBarOverlay.sheetShown()`；关闭 `sheetDismissed()`（所有弹层，含确认卡若走自绘） |

- 保存/删除后弹层关闭，页面保持当前视图（`saveSucceeded` 已处理跨月）。
- 记录加载：沿用后台线程读 `store.snapshot()`、主线程渲染（`ledger-load` 线程名）；`loadGen` 防过期。
- 编辑器中「删除」入口不存在（删除只在详情弹层 → 确认卡）。

## 5. `LedgerUiState` 增补（纯逻辑，单测覆盖）

保持现有公开 API 与 `summary()` / `groups()` / `monthBars()` 等不破坏旧测试；新增：

```kotlin
data class WeekCell(val date: DayDate, val expenseCents: Long, val incomeCents: Long, val saveCents: Long, val isFuture: Boolean)
fun weekCells(): List<WeekCell>              // selectedDate-2..+2（跨月/跨年），5 项，索引 2 = selectedDate
fun weekCap(): Long                          // robustCap(weekCells 15 个值) 同 0.40 robustCap（分；niceCeil steps 1,1.2,1.5,2,2.5,3,4,5,6,8,10）
fun weekOver(): Boolean                      // 任一值 > cap && cap > 0
fun weekNote(maxCents: Long): String         // "刻度上限 ¥c，尖角柱实际更高（最高 ¥m）"（over 时）
fun weekRangeText(): String                  // "M/d — M/d"；跨年带 "yyyy/M/d — yyyy/M/d"
fun heroDateText(): String                   // "M月D日 · 周X"
fun monthPickText(): String                  // 非今年带 "yyyy年" + "M月"
fun segDelta(): DeltaText                    // 见下
fun categoryRows(): List<CatRow>             // 0.40 口径：只统计支出，按金额降序，全部（不合并 other）
fun catTitleText(): String                   // 今日分类 / M/D 分类 / 本月分类
fun dayGroupLabel(d: DayDate): String        // 今天 / 昨天 / M月D日
fun hasAnyRecords(): Boolean
```

- `DeltaText(text, boldPart: String?)`：DAY → `"今日支出 · N 笔"` / `"M月D日支出 · N 笔"`（N = 当日支出笔数）；
  MONTH：无记录 → 当月 `"还没有记录，从第一笔开始"` / 非当月 `"这个月没有记录"`；否则若上月支出 > 0 →
  `"N 笔 · " + 涨跌`（`比上月多 X%` / `比上月少 X%` / `和上月持平`，`X = round((total-prev)/prev*100)`，boldPart=涨跌）；
  上月为 0 → `"N 笔"`（N = 当月支出笔数）。
- `CatRow(id, name, amountCents, pct, slot)`：`pct = round(v/total*100)`；`total` = 当期支出合计；按 `amountCents` 降序。
  排序稳定：同额按 `Categories` 顺序。
- `weekCells` 统计该日所有记录（save→saveCents，income→incomeCents，其余→expenseCents），未来日 `isFuture=true` 且数值仍计算但 UI 不画柱。
- `robustCap` 用分（Long）实现，等价 0.40（只取 >0；n==0→0；n<3→max；max ≤ second×2.5 → max；
  否则 `cap = max(second×1.5, med×3)`，若 cap ≥ max 返回 max，否则 niceCeil(cap)）。
- `defaultDayForView` 现有实现须与 0.40 一致（当月=今天，过去月=月末、未来?无）。
- 编辑器默认分类 `food`（`Categories` 中 expense 第一项应即 food；新增常量/`defaultCat(kind)` 与 0.40 `catsOf(kind)[0]` 一致）。
- 注意 0.40 打开编辑器（新记录）默认日期：DAY 模式 = 选中日；MONTH 模式 = 今天（不是选中日）。

## 6. 弹层视觉（账本私有，不复用共享 `BottomSheet`，避免圆角/字体走 `T`）

`LedgerSheet`（文件内私有类或 `LedgerSheet.kt`）：遮罩 `scrim`（淡入 .24s）；面板自底滑入（.24s，`DecelerateInterpolator` 近似
cubic-bezier(.32,.72,0,1)）；面板背景 `bg`，顶部 1px `sep`，圆角 0，padding `6dp 20dp (safeBottom+20dp)`，
最大高 92% 可滚；grabber 32×2dp `label3` 居中 margin `8dp auto 12dp`；标题 serif 22sp（`label`）字重 600，
副标题 11sp `label3` marginBottom 14dp；按钮 48dp 全宽 15sp 500：primary = `green` 底 + `bg` 字；secondary = 透明 + 1px `sep`；
ghost = `elev2` 底 + `label` 字；禁用 opacity .4；`:active` 按压反馈（用 `StateListDrawable`/`RippleDrawable` 透明态 + `elev3`）。

弹层布局：
1. **编辑（sheetLedger）**：grabber → 标题（记一笔/编辑账单）→ 副标题 → `seg` 支出/收入/存钱 → 金额显示行 → 分类 chips
   （HorizontalScrollView）→ 备注 → 日期 → 保存按钮。
2. **详情（sheetRecord）**：grabber → 标题 = `Money.format(amount)`（serif 22sp）→ 副标题（`存入 · ` / `收入 · ` + 分类 + ` · 备注` + ` · dayLabel`）
   → 编辑（primary）→ 删除（ghost，pink 字，marginTop 10）→ 关闭（secondary，marginTop 10）。
3. **月份（sheetMonth）**：grabber → 年导航（‹ · 「yyyy 年」13sp label2 · ›；年箭头启用条件同上）→ 4 列网格（gap 8dp）
   → 关闭（secondary，marginTop 16dp）。
4. **删除确认**：走现有原生确认卡（`MainActivity` ConfirmCenter 的 `showConfirmCard` 路径 / `SandboxConfirm`，按现有
   `LedgerScreen` 的 `showDeleteConfirm()` 机制接回 WriteOp），不另画；确认卡走 `TabBarOverlay`（如现机制已做）。

## 7. `LedgerFx.kt`（音效 + 震动，开关走快照 `prefs`）

- `object LedgerFx`：从 `store.snapshot()` 的 `prefs` 读 `sound` / `haptic`（Boolean 或 "true"/"false"，缺省 true），
  以及 `prefs` 变更后重读（每次 `reload()` 刷新）。
- `key()`：`ToneGenerator(STREAM_MUSIC, 30)` 短音（~50ms，880Hz 近似用 `TONE_PROP_BEEP`）；紧急失败静默 try/catch。
- `coin()`：连发两声（`TONE_PROP_BEEP` + `TONE_PROP_BEEP2` 或 `startTone(..., 60)` 两次）；`thud()`：低音（`TONE_PROP_NACK`）。
- `haptic(view, level)`：`sound` 关/`haptic` 关时不动；用 `view.performHapticFeedback`：5→`CLOCK_TICK`、6→`KEYBOARD_TAP`、
  8→`CONTEXT_CLICK`、12/14→`LONG_PRESS`（随系统设置）。
- `ToneGenerator` 在 `LedgerScreen.onDetachedFromWindow` release；懒创建。

## 8. 与旧 spec 的覆盖清单（评审用）

- `spec-s3-ui-core.md §1.1 结构`（TopBar/Segment/Summary/BarCarousel/CategoryBar/RecordList/FAB）→ 以本 spec §3 为准。
- `§1.4 柱形轮播`（横向滑/惯性/吸附）→ 作废，改为 5 天固定窗口（§3/§4）。
- `§1.5 月份选择`（3 列？圆角）→ 4 列 + 年份；无圆角（§4）。
- `§1.6 分类占比条`（Top5+其他）→ 0.40 全部显示（§5 `categoryRows`）。
- `§1.8 记一笔`（S3 编辑器样式）→ 0.40 编辑器（§6）。
- `spec-s3-ui-nav.md §2` 中 `T.color.*` / `T.font.*` / `T.radius.*` 用到账本的条目 → 账本改用 `LedgerPaper`；
  其它页面（agent / 侧边栏 / 阅读器 / 分享卡）**零 diff**。

## 9. 验收（可判定）

**单测**（`S3LedgerParityTest`）：
- `weekCells` 跨月/跨年 5 天、选中恒索引 2、未来日标记；`weekCap` 离群（同 0.40 示例：单日超高 → cap=第二高×1.5 或中位×3 的 niceCeil）与正常线性；`weekOver`/`weekNote`。
- `weekRangeText` 跨年；`heroDateText`；`monthPickText`（今年/往年）；`segDelta` 四种分支（含涨跌百分比与持平）；`categoryRows` 排序/百分比/全部分类；`catTitleText`；`dayGroupLabel`。
- 既有 `S3LedgerStateTest` 不回归；如 `categorySlices()` 被替换，同时更新其测试且口径与 0.40 对齐。

**命令**：`.\gradlew.bat testDebugUnitTest --no-daemon` 全绿；`node --check app/assets/app.js` exit 0；
签名包成功（脱敏）；`git diff --numstat` 在 Phase 2 上限（≤1600 新增 / ≤400 删除）内；`T.kt` / tokens / 其它页面文件 diff 为空。

**设备/模拟器对照**（390×844 与 360×800，浅/深）：
- 与 0.40 基线（`flag.ledger=false` 旧 WebView 账本）逐项截图对照：hero-top、金额排版、三栏、net-hint、5 天柱图（含离群尖角/今天绿柱/未来日）、legend、记一笔行、分类构成条+行、按日分组列表、空行提示、浅/深色。
- 交互：5 天窗口点选（跨月）/箭头（±5、› 禁用、夹到今天）、今日/本月、回到今天、月份选择（未来禁用、年范围）、记一笔默认日期/分类/金额校验/保存 toast、详情→编辑→保存、详情→删除→确认卡→已删除、详情→关闭、返回键逐层关闭、弹层打开时 tab 栏隐藏且关闭后恢复、≡ 与 hero-top 不重叠、底部 tab 避让。
- 音效/震动：开关开/关时 `LedgerFx` 行为（模拟器至少验证不崩 + 开关生效；震动可用 `adb shell dumpsys vibrator_manager` 或真机确认）。
- 其它页零回归：agent / 侧边栏 / 设置 / 外观 / 更新页截图或 diff（仅账本文件变化）。

**评审**：新 Codex 只读会话 → `design/agent/review-ledger-parity-20261218.md`（含 §10.6 三条 grep 输出 + G 项）→ `approve`。
