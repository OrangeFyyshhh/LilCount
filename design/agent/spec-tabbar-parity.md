# spec · 底部 tab 复刻 0.40（账本 / agent 两项）

> 用户 2026-12-18 追加（`PROJECT.md §12.22` 底部 tab 条目）：只保留「账本」「agent」两项，但视觉与排版复刻 0.40 旧版底部导航。
> 事实源：`app/assets/index.html` 190–219 / 675–715，`app/assets/app.js` 355–700（`mountTabWheel` / `paintTabState` / `applyTab`），`design/tab-wheel/spec-gooey-c.md`。与 S3 旧 `TabBar`（浅灰 pill + 纯文字）冲突处以本 spec 为准。

## 1. 范围与不变量

- 只改 `app/src/com/orangefish/lilcount/ui/TabBar.kt`；测试 `app/src/test/java/com/orangefish/lilcount/S3TabBarTest.kt` 可增用例；`design/agent/ledger-parity/parity-table.md` 追加对照行。不改 `T.kt`、`res/values*/tokens.xml`、`MainActivity.java`、`LedgerScreen.kt`、`Sidebar.kt`、`AgentScreen.kt`、`app/assets/*`、Manifest / Gradle。
- 仍只有两项，顺序 `TabId.LEDGER`（左）/ `TabId.AGENT`（右），文案 `账本` / `agent` 不变，各占 50%。
- 色值复用 `LedgerPaper.of(context)`（浅 bg `#F7F4EE` / label `#1C1B18` / label3 `#9A9488` / sep `0x241C1B18`；深 bg `#15140F` / label `#F2EDE1` / label3 `#847D6F` / sep `0x26F2EDE1`），不新增/改共享 token。
- 外壳契约不变：`TabBarOverlay`、`TabId`、`TabState`、`TabChrome`、`TabBar.state / choose / selectSilently / handleBack` 签名与语义；弹层/侧边栏显隐不动；栏总高 = 62dp + 底部安全区（`MainActivity.applyTabInset` 用此高度避让）。

## 2. 视觉（0.40 量值）

| 项 | 值 |
|---|---|
| 栏 | 通栏；底 `p.bg`；顶部 `hairline()` 分隔线 `p.sep`；内容高 62dp + 底部安全区 padding |
| 格 | 两项各 50%、高 62dp；内容纵向居中：图标 22dp 在上 + 标签在下，gap 3dp，底部 padding 4dp |
| 图标 | 0.40 `<svg>` 原路径（viewBox 24、stroke 1.8、round cap/join、不填充）缩放到 22dp：账本 = 书本 + 两条文字线；agent = 对话气泡 + 两条文字线（路径见 §5） |
| 标签 | 11sp，字距 0.08em，单行不换行，居中，常规字重（400） |
| 胶囊 | 高 38dp、top 12dp、圆角 19dp、宽 = 0.62 × 格宽、水平中心对齐选中格中心；底 `p.label`；无投影、无描边 |
| 选中态 | 图标 + 文字 `p.bg`（反色）；未选中 `p.label3`；无浅灰 pill、无下划线 |

## 3. 交互

1. 点按整格（图标+文字都可点）切 tab：`state.select` 为 true 才回调 `onSelect`；重复点同项不重建页面（现有语义）。
2. 切换动画：胶囊 `translationX` 滑到目标格中心，时长 `T.motion.base`（200ms）+ `context.spring()`；reduced motion → 0ms。首次布局/宽度变化直接落位，不做动画。
3. `selectSilently` / `handleBack` 只同步状态与胶囊，不回调 `onSelect`；`handleBack` 语义（agent → 账本返回 true；账本返回 false）不变。
4. 反馈（对齐 0.40 `applyTab` / `commit`）：`choose` 真切换时 `LedgerFx.haptic(this, 6)` + `LedgerFx.key()`；`handleBack` 真切回账本时 `LedgerFx.haptic(this, 6)`（不发声）；`selectSilently` 不发声不震动。均受账本 prefs 的 `sound` / `haptic` 开关控制（`LedgerFx` 内部已门控）。
5. 本轮不做（成本高、非视觉验收项，记录为偏差）：跟手拖动 / 甩动 / Gooey 拉长形变（90/168ms、scaleY .84、skew ∓4°）/ 文字 90ms 颜色过渡。只做视觉排版 + 点按 + 胶囊滑动。

## 4. 验收

- 单测（`S3TabBarTest` 新增）：`TabBarGeom.blobWidth / blobLeft` 在 360 / 390 宽、两项场景不越界且居中于格；量值常量与 0.40 一致；既有状态机用例保持全绿。
- 设备（emulator-5554，浅/深）：两项等分；图标 22dp 线稿 + 11sp 标签纵向居中、gap 3dp；纸色底 + 顶线；38dp 墨色胶囊（0.62 格宽、top 12dp）高亮当前项、文字反色；点另一项胶囊滑到位且页面切换；再点同项不重建；其它页视觉零回归。
- `.\gradlew.bat testDebugUnitTest --no-daemon` 全绿；`node --check app/assets/app.js` exit 0；签名包成功；S3 新会话只读评审 `design/agent/review-tabbar-parity-20261218.md` 结论 `approve`。

## 5. 图标路径（0.40 原文）

- 账本：`M5 4.5h13a1.5 1.5 0 0 1 1.5 1.5v13.5L17 18l-2.5 1.5L12 18l-2.5 1.5L7 18l-2.5 1.5V6A1.5 1.5 0 0 1 5 4.5z` + `M8.5 9h7M8.5 12.5h4`
- agent：`M4.5 6.5h15v9.5h-8.5L7 20v-4H4.5z` + `M8.5 10h7M8.5 12.8h4`
- 圆角弧允许用等价 `quadTo` 近似（误差 < 0.1 viewBox 单位）。
