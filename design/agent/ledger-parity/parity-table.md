# Phase 2 账本 0.40 复刻对照表（S2 实现自检）

事实源：`app/assets/index.html`（CSS 13–345、`#p-ledger` ~486–540、弹层 ~718–770）、`app/assets/app.js`（工具 252–310、周窗+主体 790–1100、月份/编辑器/详情/删除 1100–1445）。截图 `shots/` 不入库。

| 0.40 区块 / 行为 | 原生实现 | 自动验证 |
|---|---|---|
| 纸面 token（浅/深、零圆角、无阴影、scrim） | `ui/LedgerPaper.kt`（`Palette` + `of(c)` + `serif()` + `catColor`） | 编译 + 设备对照 |
| 宋体数字 / 金额拆字（¥ 22sp、整数 60/46sp、小数 .63em） | `LedgerScreen.renderHeroAmount()`（`AbsoluteSizeSpan`/`ForegroundColorSpan`） | 编译 + 设备对照 |
| hero-top（今日/本月 seg、月份导航、日期、回到今天、侧边栏 ≡ 让位） | `LedgerScreen.buildPage()` / `renderHero()` / `applyMetrics()` | 编译 + 设备对照 |
| 三栏收入/存钱/结余 + net-hint | `makeStripCell()` / `applyStripValue()`；负净值为 pink | 编译 + 设备对照 |
| 5 天固定柱窗（选中居中、±5 天、未来日灰禁、稳健上限、尖角、今天绿柱、虚线基线） | `WeekChartView` + `LedgerUiState.weekCells/weekCap/weekOver/weekNote/weekRangeText` | `S3LedgerParityTest` |
| 记一笔卡片行（无 FAB） | `buildPage()` card-action 行（上下 1px sep、10dp 0、14sp） | 编译 + 设备对照 |
| 分类构成条 + 全部分类行（5dp mix、2dp 轨、54/62/32 列宽、无支出隐藏） | `MixBarView` + `TrackView` + `LedgerUiState.categoryRows()` | `S3LedgerParityTest` + 设备对照 |
| 按日分组列表（最多 40 行、组头 今天/昨天/M月D日、行 38dp time + what + 宋体 val） | `renderRecent()` / `buildRecordRow()` / `dayGroupLabel()` | `S3LedgerParityTest` + 设备对照 |
| 空行「还没有记录」/ 本机提示；仅加载/失败用 StateView | `renderRecent()` / `renderRecentHint()` / `renderPage()` | 编译 + 设备对照 |
| LedgerSheet（私有弹层：scrim 淡入、面板上滑 240ms、最大 92%、grabber、按钮三态） | `LedgerSheet`（文件内私有类） | 编译 + 设备对照 |
| 编辑器（kind seg、52sp 居中金额过滤、chips 横滚、备注 20、日期 DatePicker、保存错误行） | `buildEditorView()` / `sanitizeAmount()` / `performSave()` | 编译 + 设备对照 |
| 详情（金额标题、副标题、编辑/删除/关闭） | `showDetailSheetContent()` | 编译 + 设备对照 |
| 删除确认（删掉这笔？/ ± YYYY-M-D · 分类 · ¥x / 删了就找不回来；写入 ledger.delete） | `showConfirmContent()` / `confirmDelete()`（沿用旧 `showDeleteConfirm()` 的账本内确认机制，未改 MainActivity/ConfirmCard） | 编译 + 设备对照 |
| 月份选择（4 列、2015..今年、未来禁用、选中反白） | `buildMonthView()` + `LedgerUiState.pickerPrevYear/pickMonth` | `S3LedgerParityTest` + 设备对照 |
| 音效/震动（key/coin/thud + haptic 5/6/8/12/14，prefs 开关） | `ui/LedgerFx.kt`；`reload()` 刷新快照 prefs | 编译 + 设备对照 |
| 隐藏 tab 栏（弹层开关 `TabBarOverlay`） | `LedgerSheet.show()/finishClose()` | 编译 + 设备对照 |
| 返回键逐层关闭 | `ensureSheet()` 注册 `BackDispatcher.LEVEL_OVERLAY`；确认卡取消回详情 | 编译 + 设备对照 |
| 底部 tab（两项各 50%、纸色底 + 顶 hairline、22dp 图标 + 11sp 标签、38dp 墨色胶囊 0.62 格宽 top12、200ms spring 滑动） | `ui/TabBar.kt` + `TabBarGeom`（`LedgerPaper.of` 色板、`choose` 触感 6 + key、`handleBack` 回账本触感 6、`selectSilently` 静默；偏差：不做跟手拖动 / 甩动 / Gooey / 90ms 文字过渡） | `S3TabBarTest` + 设备对照 |

## 实现备注 / 与 spec 的取舍

- 分类颜色：按 spec §0「以 0.40 源码为准」采用 `catColor(name)` 精确映射（餐饮 c1 / 日用 c2 / 交通 c3 / 房租 c4 / 其他 c5，其余 `label3`）；`CatRow.slot` 仍按 `Categories.slot` 返回。
- 五日日柱 X 轴：0.40 源码为「今天 / 日 一 二 三 四 五 六」单字，按源码实现（spec §3 写作「周X」）。
- 删除确认：因不能改 `MainActivity` / `ConfirmCard`，沿用原 `LedgerScreen` 账本内确认机制（`showDeleteConfirm()` 位置）重绘标题/副标题/按钮，写 `ledger.delete` + toast + `thud` + haptic 14。
- 打开新记录分类默认 `food`：由 `openNewEntry()` 调用 `Categories.defaultCat(EXPENSE)` 注入，保留 `LedgerUiState.openNewEditor()` 既有测试语义（cat 初始 null）。
- `categorySlices()` 保留旧 Top5+其他口径与旧测试；新 UI 及 `S3LedgerParityTest` 使用 `categoryRows()` 的 0.40 全分类口径。
