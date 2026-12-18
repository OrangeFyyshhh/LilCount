# ascii-nav · 底部三 tab + 菜单向上弹出分支浮层

> 需求唯一来源：`PROJECT.md §12.27` B / F#2。视觉基线：主工作区预览 `.orca-outbox/ascii-theme-req/index.html` 01–05 屏（OpenMotion 项目 `4f45d1bb-82df-4538-83fd-3e75a858c413`）。
> 归属 `docs/agent/split/20261218-ascii-redesign.md` **D2**；默认主题 `blue`（电子蓝/黑），全部状态同时给 blue + amber 两套截图（`shots/`）。
> 本文只定义 D2：底部三 tab、删顶栏 `≡`、智能体顶栏标题、原左侧抽屉去除、菜单 tab 向上弹出的 BranchedMenu 浮层，以及「子页返回 → 回原 tab 并重开浮层」的导航状态机；主题 token 归 D1，输入框 / 排队 / 消息区归 D4 / D5，数据与持久化归 D3。

---

## 0. 硬约束（先读）

1. **原生 Android View**；不引入前端框架、新依赖、新字体文件、图标库。新增文件仅 `ui/MenuPopover.kt`（含 `NavState` / `MenuModel` 纯逻辑与浮层 View）。
2. **基准视口 390×844**；360 宽与挖孔 / 刘海按 §6；底栏内容高恒为 62dp + 底部安全区（`safeBottom`），`MainActivity.applyTabInset` 仍用实测高度让页面让位。
3. **双主题 blue / amber**：颜色只走 `T.color.*` 语义 token，**本文不写 hex**；值以 `design/ascii-theme/spec.md`（D1）为准。浮层、底栏、文字全部随主题切换即时换色（不重建 Activity）。
4. 动效 160–320ms，曲线 `c.spring()`；`reducedMotion()` → 时长 0，仅保留终态。
5. 不改菜单页内容与数据：三组九项完全沿用既有 `SidebarPageId.drawer()`（**不新增第 10 项「更新」**，`UPDATE.inDrawer=false` 保持原入口不变），**不改 `SidebarPageId` 枚举 / `title`、`SidebarNav` 与各页 `pageTitle`**（§8.1）。
6. 不碰 `agent/**`、`SettingsPage.kt`、`AgentUiState.kt`、消息区 / composer 区（D4 / D5）、theme 文件（D1）。
7. 返回键只走既有 `BackDispatcher`；不新增系统返回入口，不绕过 `MainActivity.onBackPressed`。
8. 脱敏：spec / 截图 / 提交不含本机绝对路径、用户名、密钥（AGENTS §10）。

### 0.1 假设

- A1：D1 spec（`design/ascii-theme/spec.md` §5.1–§5.3）已落名的最终 token 名，本稿直接引用：`T.color.line`（accent 30% 强调描边）、`T.color.line2`（accent 14% 弱描边 / 分支线 / 肘线）、`T.color.sep`（accent 15% 分隔线）、`T.color.glow`（accent 20% 单色微光）、`T.color.selectedWash`（= `glow` 别名 `get() = glow`，选中行 `selectedWash → 透明 85%` 渐变起点）、`T.font.mono`（= `T.font.body` 15/400 的 `FontToken`，可直接传 `applyFont`；全局字族 `T.font.family = "monospace"`）、`T.radius.xs/chip/card/sheet`（2/4/6/8dp）。
- A2：按用户 Q1.2「菜单项和分组本身不动」与协调者裁决：菜单**恰为 `SidebarPageId.drawer()` 的 9 项**，显示标签直接取现有 `title`（**不改成预览稿里示意的 基金 / 分享 / 提案**）：数据（统计 / 查询 / 书架 / 分享卡）、智能体（方案 / 记忆 / 知识库）、系统（外观 / 设置）；「更新」不进浮层，保持由 设置 → 更新 进入（`UPDATE.inDrawer=false` 不变）。组名显示 `数据` / `智能体` / `系统`（枚举里的 `agent` 仅作分组键，界面统一文案「智能体」）。由 `MenuModel` 从枚举映射（§2.4）。
- A3：浮层打开时底部 tab 栏保持可见；浮层**不是**页面，不改变当前页面（账本 / 智能体）的可见性。
- A4：点子项进入全屏页后，原 tab 栏隐藏（沿用 `Sidebar.onOverlayChanged(true)`）；返回落到进入前的页面 tab 并**重新打开**菜单浮层。
- A5：`≡` 在账本页与智能体页都删除（预览 01 / 02 屏）；左缘横滑开抽屉手势一并删除（无抽屉可开）。

### 0.2 未决问题

无阻塞 Q。`LedgerScreen.kt` 去 `≡` 让位已归 D1 spec（§2.5 / §8.2：`applyMetrics` 的 `UiFlags.sidebar` / `lead` 已删），D2 无需再接缝；菜单仍为 `SidebarPageId.drawer()` 的 9 项原 `title`（A2）。

---

## 1. 入口与页面

| 项 | 内容 |
|---|---|
| 底部 tab | 三项等分，顺序固定：`账本` / `智能体` / `菜单`（`TabId.LEDGER` / `AGENT` / `MENU`） |
| 默认 | 冷启动固定回 `账本`；`账本`、`智能体` 为页面 tab（`pageTab ∈ {LEDGER, AGENT}`） |
| 菜单入口 | 点 `菜单` tab：在当前页面之上从 tab 栏上沿**向上弹出** BranchedMenu 浮层（`MenuPopover`），`菜单` tab 显示选中态，底栏保持可见；不切换页面 |
| 菜单关闭 | 点遮罩 / 点浮层外区域 / 再点 `菜单` tab / 返回键 → 浮层收起，`菜单` tab 回到 `pageTab`，页面不动 |
| 子页进入 | 点浮层子项 → 浮层收起 → 既有 `Sidebar.openPage(id)` 推全屏页，盖住主界面（tab 栏隐藏） |
| 子页返回 | 全屏页返回（顶栏 ← 或系统返回）→ `Sidebar.popPage()`；栈清空 → 回到 `pageTab` 并**重新打开菜单浮层**（tab 栏重新可见、`菜单` 选中） |
| 子页内再进子页 | 现有 `SidebarNav` 栈（如 设置 → 更新）：返回逐层 pop；回到栈底再返回才重开浮层 |
| 删除 | 侧边抽屉（左滑 / 遮罩 / 抽屉列）、顶栏左 `≡`、`topLead()` 的 `≡` 让位、左缘横滑开抽屉 |
| 保留 | 账本页顶部（今日 / 本月分段 + 月份选择器 + 今日快捷）、智能体页顶栏标题与 `+ 新对话` / 状态点、既有 `TabBarOverlay`（底部弹层打开时隐藏 tab 栏） |
| 智能体顶栏 | 标题改为 `LilCount`（字重/字号取 `T.font.title`，字距与预览一致）；`+ 新对话` 保留（现有胶囊样式与 `busy` 禁用逻辑不变） |

### 1.1 层级（低 → 高）

```
主界面（账本 | 智能体）
  < 菜单浮层（scrim + MenuPopover；底栏始终在其下可见）
  < 全屏子页（Sidebar.pageHost，隐藏底栏）
  < 底部弹层 / 月份选择（TabBarOverlay 计数，隐藏底栏）
  < 确认卡 / Toast（既有全局层，不动）
```

### 1.2 返回栈（唯一 `BackDispatcher`，不改层级常量）

| 序 | 当前状态 | 返回动作 |
|---|---|---|
| 1 | 页面内确认卡 / 底部弹层 / 月份选择（既有 `LEVEL_OVERLAY`） | 由页面自己关闭（现有逻辑） |
| 1′ | 菜单浮层打开（仅打开时注册 `LEVEL_OVERLAY`，后注册先处理） | 收起浮层，`菜单` tab 回 `pageTab`，页面不动 |
| 2 | 全屏子页（`LEVEL_PAGE`，`Sidebar.popPage()`） | pop 一层；栈清空 → 显示 `pageTab` + 重开菜单浮层 |
| 3 | 智能体流式生成中（`LEVEL_STREAM`，既有） | 取消生成保留已出文本 |
| 4 | `pageTab = 智能体` 且菜单未开（`LEVEL_TAB`，既有） | 切回 `账本` tab |
| 5 | `pageTab = 账本` 且菜单未开 | 交系统退出（`finish()`） |

---

## 2. 结构（节点命名）

### 2.1 `TabBar`（改 `ui/TabBar.kt`）

```
TabBar (FrameLayout, 背景 T.color.surface, 顶边 1dp T.color.line, 高 62dp + safeBottom)
├─ tabBlob   (View, GradientDrawable 圆角 T.radius.chip, T.color.accent + T.color.glow 阴影; 宽 = 0.78×格宽, 高 48dp, top 7dp)
└─ tabRow    (LinearLayout 横向, 三等分)
     └─ tabCell[id] (LinearLayout 纵向居中, 可点, contentDescription = 文案)
          ├─ tabGlyph (TextView 单字符 ▦ / ✦ / ≡, 17sp, `T.font.family` 等宽, 选中 `T.color.onAccent` / 未选 `T.color.ink3`)
          └─ tabLabel (TextView 账本 / 智能体 / 菜单, 10sp, 字距 0.10em, 选中 `T.color.onAccent` / 未选 `T.color.ink3`)
```

- 删除旧 `TabIconView` 的 0.40 双路径与 `LedgerPaper` 依赖；图标改为等宽单字符（预览 01–05 屏）。
- 公开 API 保持：`state: TabState`、`choose(id)`、`selectSilently(id)`、`handleBack()`（语义按 §3 更新）；新增 `hideMenuTab()` 不需要——`菜单` 始终是第三项。

### 2.2 `MenuPopover`（新增 `ui/MenuPopover.kt`，挂 `MainActivity` 根层、在 `tabBar` 之上）

```
MenuLayer (FrameLayout, MATCH_PARENT, 默认 GONE; 不拦截底栏区域触摸)
├─ menuScrim    (View MATCH_PARENT, T.color.scrim, alpha 0→1; 点击 = 收起)
└─ menuPanel    (FrameLayout, 贴右 / 贴底于 tabBar 上方 8dp, 宽 min(322dp, 屏宽−16dp), 圆角 T.radius.card,
   │             bg T.color.surface, 1dp T.color.line 描边, glow 阴影, padding 10/10/8)
├─ menuHead   (LinearLayout 横, 底边 1dp T.color.sep, marginBottom 6dp)
   │    ├─ menuTitle  TextView "MENU" (10sp T.color.accent, 字距 0.18em)
   │    └─ menuHint   TextView "点外部关闭 · 选中项分支画亮" (9sp T.color.ink3, 右对齐, 单行省略)
   └─ menuScroll (ScrollView, fillViewport=false, 竖向滚动条隐藏, 高度 = min(内容, 可用高度))
        └─ menuGroups (FrameLayout, 内含三组 + 唯一 marker)
             ├─ branch[group] (LinearLayout 纵)
             │    ├─ branchHead (LinearLayout 横, 高 36dp, 可点, contentDescription = "展开/折叠{组名}")
             │    │    ├─ branchArrow TextView "▾"(展开) / "▸"(折叠) (10sp T.color.accent, 宽 10dp 居中)
             │    │    ├─ branchName  TextView 组名 (11sp T.color.ink2, 字距 0.06em)
│    │    └─ branchCount TextView "04"/"03"/"02" (9sp T.color.ink3, 右对齐)
             │    └─ branchKids (LinearLayout 纵, 仅展开时 VISIBLE; marginStart 14dp, paddingStart 14dp,
             │         左边框 1dp T.color.line2 由 branchKids 自绘 / 背景 drawable)
             │         └─ kidRow[id] (LinearLayout 横, minHeight 40dp, padding 横 8dp, 可点,
             │              contentDescription = 标签; 自绘左侧肘形弧线 11×11dp)
             │              ├─ kidIcon  TextView 单字符 (14dp 宽居中, 11sp, 未选 ink3 / 选中 accent)
             │              └─ kidLabel TextView 标签 (12sp, 未选 ink2 / 选中 ink)
└─ menuMarker (View 16×16dp, 圆角 T.radius.xs, T.color.accent + T.color.glow, 内含 "▮" 10sp T.color.onAccent;
                            绝对定位覆盖在选中行左侧分支线上, translateY 动画滑动)
```

- 选中行样式：`kidRow` 底为 `T.color.selectedWash` 横向渐变（`selectedWash → 透明 85%`）；左侧肘线 / 图标 / 文字换 `T.color.accent` / `T.color.ink`；其余行肘线 `T.color.line2`。
- `menuMarker` 只在有「选中子项」时可见；首次打开无选中时停在首项 `统计` 位置并隐藏（§3.3）。
- 浮层内容不随滚动改变头部；头固定、`menuScroll` 内部滚动。

### 2.3 `Sidebar`（改 `ui/Sidebar.kt`：只留页面宿主）

```
Sidebar (FrameLayout)
├─ pageHost (FrameLayout, 全屏子页容器, 默认 GONE)   // 保留
└─ 删除：menuBtn (≡)、scrim、drawer、drawerBody、itemRows、title、versionFooter、
         左缘 onInterceptTouchEvent / onTouchEvent / drawerWidth / openDrawer / closeDrawer /
         buildDrawer / buildItem / refreshHighlight / 抽屉开合动画
```

- 保留：`SidebarNav` 栈、`openPage(id)`、`popPage()`、`restoreStack`、`currentStack`、`closeAllPages`、`onPermissionResult`、`onContentChanged`、`openFromIntent`、确认卡队列（`onAgentConfirm` 等，若 MainActivity 仍调用）。
- `onOverlayChanged` 语义收窄为「全屏页是否可见」：`pageHost.childCount > 0`。
- `openPage(id)` 不再等抽屉关闭动画：直接推页并 `notifyOverlay()`（`true`）；`popPage()` 栈清空时 `notifyOverlay()`（`false`）。
- 删除 `regOverlay` 返回注册（浮层返回由 `MenuPopover` 注册）；`regPage` 保留。

### 2.4 `MenuModel`（纯逻辑，JVM 可测，放在 `ui/MenuPopover.kt` 或同级 `ui/NavModel.kt`）

```kotlin
data class MenuItem(val id: SidebarPageId, val label: String, val glyph: String)
data class MenuGroup(val key: String, val title: String, val items: List<MenuItem>)

object MenuModel {
    fun groups(): List<MenuGroup>   // 固定 3 组 9 项 = SidebarPageId.drawer()，顺序如下
}
```

| 组（显示名，括号内为枚举 `group` 键） | 子项（显示标签 = 既有 `title` → `SidebarPageId`） | 字符图标 |
|---|---|---|
| 数据（`数据`） | 统计→STATS · 查询→FUND · 书架→BOOKS · 分享卡→SHARE | ▤ ◈ ▥ ◇ |
| 智能体（`agent`） | 方案→PROPOSAL · 记忆→MEMORY · 知识库→LIBRARY | ▣ ◍ ▤ |
| 系统（`系统`） | 外观→APPEARANCE · 设置→SETTINGS | ◐ ⚙ |

- `MenuModel.groups()` 直接按 `SidebarPageId.drawer().groupBy { it.group }` 生成，标签 = `id.title`；组名映射 `数据→数据`、`agent→智能体`、`系统→系统`。
- `SidebarPageId.UPDATE`（`inDrawer=false`）**不在浮层内**；它仍由 设置页 的「更新」行 `open(SidebarPageId.UPDATE)` 进入（既有路径，§12.27 B 不改菜单项）。
- 字符图标为按 `SidebarPageId` 的固定映射（预览 05 屏示意，仅第一个 `▤` 与知识库复用；不是新图标库，是等宽单字符）。

### 2.5 `AgentScreen` 顶栏段（改 `ui/AgentScreen.kt`：只改 topBar / topLead / 标题）

```
topBar (LinearLayout 横, gravity CENTER_VERTICAL, paddingStart = T.space.l)
├─ topTitle  TextView "LilCount" (T.font.title, T.color.ink, 字距 0.06em)
├─ statusDot View 8×8dp (既有颜色语义不变)
├─ spacer    View (weight 1)
└─ newChatBtn TextView "+ 新对话" (既有胶囊样式 + busy 禁用逻辑不变)
```

- 删除 `topLead()` 中 `UiFlags.sidebar` 的 `touch + space` 让位，固定 `T.space.l`；`applyInsets` 同步。
- 不改列表 / 适配器 / 仪表条 / composer / 返回注册。

---

## 3. 交互与状态

### 3.1 导航状态机（`NavState`，纯逻辑）

```kotlin
enum class TabId(val label: String, val glyph: String) {
    LEDGER("账本", "▦"), AGENT("智能体", "✦"), MENU("菜单", "≡")
}

class NavState {
    var pageTab: TabId          // 只可能是 LEDGER / AGENT，默认 LEDGER
    var menuOpen: Boolean       // 默认 false
    val selected: TabId get() = if (menuOpen) TabId.MENU else pageTab
    var lastMenuItem: SidebarPageId?  // 浮层重开时高亮项；默认 STATS

    fun onTab(tab: TabId): TabEvent   // 见下表
    fun closeMenu(): Boolean          // 浮层开 → 关并回 pageTab（true）
    fun onPageOpened(id: SidebarPageId)  // menuOpen=false; lastMenuItem=id
    fun onPageStackEmpty()            // 栈清空 → menuOpen=true（重开浮层）
    fun onBackNoPage(): Boolean       // 第 4 层：AGENT → LEDGER（true）；LEDGER → false
}
```

| 事件 | 当前状态 | 结果 |
|---|---|---|
| 点 `账本` | 任意 | `pageTab=LEDGER`，`menuOpen=false`，显示账本，底栏选中 `账本` |
| 点 `智能体` | 任意 | `pageTab=AGENT`，`menuOpen=false`，显示智能体并 `onShown()`，底栏选中 `智能体` |
| 点 `菜单` | `menuOpen=false` | `menuOpen=true`，弹出浮层，底栏选中 `菜单`，页面不变 |
| 点 `菜单` | `menuOpen=true` | `menuOpen=false`，收起浮层，底栏选中回 `pageTab` |
| 点遮罩 / 外部 | `menuOpen=true` | 同「再点菜单」 |
| 点组标题 | 浮层开 | 该组 `expanded` 取反；折叠组隐藏 `branchKids`；若有选中项在折叠组内，`menuMarker` 随之隐藏，展开后回位（不改变 `lastMenuItem`） |
| 点子项 | 浮层开 | `menuOpen=false`；`lastMenuItem=id`；`Sidebar.openPage(id)`；底栏隐藏（`overlayOpen=true`） |
| 子页返回（栈清空） | 子页可见 | `pageTab` 不变；`menuOpen=true`；底栏重新可见且选中 `菜单`；浮层高亮 `lastMenuItem` 并把它滚入可视区 |
| 子页返回（栈非空） | 子页可见 | 仅 pop 一层，不重开浮层 |
| 系统返回（浮层开） | 浮层开 | 同「点遮罩」；消费 |
| 系统返回（浮层关，agent） | `pageTab=AGENT` | 切 `账本`；消费 |
| 系统返回（浮层关，ledger） | `pageTab=LEDGER` | 交系统退出 |
| 切到全屏阅读器 / 分享卡 | 任意 | 既有 `nativeOverlayOpen` 逻辑不动（底栏隐藏）；返回不重开浮层 |
| 主题切换 / recreate | 任意 | 保存 `s3.tab = pageTab.name()`、`s3.sidebar` 栈；**不保存 `menuOpen`**（重建后菜单关闭，`lastMenuItem` 不保存） |

### 3.2 底栏交互

1. 点整格（字符 + 文字都算）触发 `TabBar.choose(id)`；同 tab 重复点：`账本`/`智能体` 无变化不回调；`菜单` 打开时再点 = 关闭。
2. 胶囊（`tabBlob`）横向 `translationX` 滑到选中格中心：时长 `T.motion.base`（200ms）+ `c.spring()`；首次布局 / 宽度变化直接落位；`selectSilently` 无动效回调。
3. 反馈：真实切换 / 开合菜单 → `LedgerFx.haptic(this, 6)` + `LedgerFx.key()`；返回触发的切 tab 只 `haptic`（沿用现有 `handleBack` 行为）。
4. 底栏可见性仍由 `MainActivity.updateTabVisibility()` 统一控制：`overlayOpen`（全屏页）|| `sheetOpen` || `nativeOverlayOpen` → GONE，否则 VISIBLE。**菜单浮层不计入这三个开关**（开浮层时底栏保持可见）。

### 3.3 浮层交互与动效

1. **打开**：`menuScrim` alpha 0→1、`menuPanel` `translationY` 从 `+24dp`（自 tab 栏上沿方向）到 0、alpha 0→1，时长 `T.motion.drawer`（260ms，D1 §5.4 指定给菜单浮层）+ `c.spring()`；同时 `menuMarker` 直接落位到选中项（无滑入）。
2. **关闭**：`menuPanel` 反向 160ms（`T.motion.fast`）+ `c.spring()`；`menuScrim` alpha→0；结束置 `GONE`。遮罩点击热区覆盖底栏以上整屏；**底栏区域不铺 scrim**（`menuScrim` 底边 = tabBar 上沿），底栏始终可点。
3. **选中项高亮**：每行左侧分支线为 1dp `T.color.line2`；选中行肘线、图标、文字换 `T.color.accent` / `T.color.ink`，行底 `T.color.selectedWash`；向未选中行切换时即时生效（列表不做逐条入场）。
4. **标记块滑动**：`menuMarker`（16×16dp）从旧选中行的垂直中心滑到新选中行垂直中心，时长 `T.motion.base`（200ms）+ `c.spring()`；`translationY` 仅垂直滑动，X 固定在分支线左侧（`branchKids` 左缘 − 8dp）。点击子项后浮层收起，标记留在原处供下次展开定位。
5. **分组折叠**：点 `branchHead` 仅切换该组 `branchKids` 可见性与箭头 `▾/▸`；高度即时变化（不做高度动画）；`menuPanel` 超最大高度时由 `menuScroll` 滚动。
6. **浮层内滚动**：`menuScroll` 最大高度 = `屏高 − safeTop − tabBar 实际高度 − 8dp(底距) − 8dp(上距) − menuPanel 上下 padding`；内容超出可竖向滚动、滚动条隐藏、`OVER_SCROLL_NEVER`；`menuPanel` 不超过该最大高度。
7. **切主题 / 换肤**：浮层若打开，View 直接按新 `T.color` 重绘（不重建、不丢 `menuOpen` / 折叠态）。
8. **点击穿透**：`MenuLayer` 只拦截 scrim 与 panel 区域；底栏触摸正常落到 `TabBar`。

---

## 4. 文案（定稿）

| 位置 | 文案 |
|---|---|
| tab 1 | `账本`（字符 `▦`） |
| tab 2 | `智能体`（字符 `✦`；替代旧 `agent`，全 app 不再出现 tab 文案 `agent`） |
| tab 3 | `菜单`（字符 `≡`） |
| 智能体顶栏标题 | `LilCount` |
| 智能体顶栏右侧按钮 | `+ 新对话`（保留现有按钮，仅确认文案；不把旧 `新对话` 四字另起一版） |
| 浮层头左 | `MENU` |
| 浮层头右 | `点外部关闭 · 选中项分支画亮` |
| 组名 | `数据` · `智能体` · `系统` |
| 组计数 | `04` · `03` · `02`（两位补零） |
| 子项 | `统计` `查询` `书架` `分享卡` / `方案` `记忆` `知识库` / `外观` `设置`（共 9 项，直接取 `SidebarPageId.title`） |
| 无障碍 | 每个 tab：`contentDescription` = 文案；`branchHead`：`展开数据` / `折叠数据`（按当前态）；`kidRow`：标签；遮罩：`关闭菜单` |
| 删除的文案 | `≡` 按钮的无障碍 `打开侧边栏`；抽屉头 `LilCount` / `本地 · 私有`；抽屉脚 `v<版本> (<code>)`（版本号仍在设置页展示） |

---

## 5. 视觉（只引用 token，不写值）

### 5.1 Token 引用

| 用途 | token |
|---|---|
| 底栏底 / 浮层底 / 选中行底 | `T.color.surface` / `T.color.surface` / `T.color.selectedWash`（渐变起点） |
| 顶边线 / 浮层描边 / 分支线与肘线（弱） | `T.color.line` / `T.color.line` / `T.color.line2` |
| 浮层头分隔线（分隔 / 分组线） | `T.color.sep` |
| 主文 / 次文 / 弱文 | `T.color.ink` / `T.color.ink2` / `T.color.ink3` |
| 选中胶囊 / 标记块 / 箭头 / 选中图标 | `T.color.accent`；胶囊与标记块上的字符 `T.color.onAccent` |
| 浮层遮罩 | `T.color.scrim` |
| 发光 / 渐变底 | `T.color.glow`、`T.color.selectedWash` |
| 圆角 | 底栏胶囊 `T.radius.chip`（4dp）、浮层 `T.radius.card`（6dp）、选中行 `T.radius.xs`（2dp）、标记块 `T.radius.xs`（2dp） |
| 间距 / 字号 / 动效 | `T.space.*`、`T.font.family`（全局等宽族）、`T.font.micro|caption|body|title|mono`、`T.motion.fast|base|drawer|spring` |

**最终 token 名（D1 spec 已定稿，与 D5 spec §5.1 对齐）**：`T.color.line`、`T.color.line2`、`T.color.sep`、`T.color.glow`、`T.color.selectedWash`（= `glow`）、`T.font.mono`（= `body` 15/400）、`T.font.family`（`"monospace"`）。

### 5.2 尺寸（dp / sp）

| 元素 | 值 |
|---|---|
| 底栏 | 高 62 + `safeBottom`；顶边 1dp `line`；`surface` 底；三格各 1/3 |
| 底栏选中胶囊 | 宽 = 0.78 × 格宽（左右各留 11%）；高 48；top 7；圆角 `T.radius.chip`（4）；`accent` 底 + `glow` 外阴影；无描边 |
| 底栏格内容 | 纵向居中：字符 17sp + 文字 10sp（字距 0.10em），gap 3，底部 padding 3 |
| 底栏胶囊几何 | `TabBarGeom.TABS = 3`、`BAR_HEIGHT_DP = 62`、`BLOB_WIDTH_RATIO = 0.78`、`BLOB_HEIGHT_DP = 48`、`BLOB_TOP_DP = 7`、`BLOB_RADIUS_DP = 4`、`GLYPH_SP = 17`、`LABEL_SP = 10`、`LABEL_TRACKING_EM = 0.10`、`GAP_DP = 3`、`BOTTOM_PAD_DP = 3` |
| 浮层面板 | 宽 `min(322, 屏宽−16)`；距右 8；底边距 tab 栏上沿 8；圆角 `T.radius.card`（6）；1dp `T.color.line`；内边距 10 / 10 / 8；`T.color.surface` 底 + `glow` 外阴影（投影由 `elevation` + 单色 glow 绘制） |
| 浮层头 | 高约 30；`MENU` 10sp 字距 0.18em；右侧 hint 9sp，右对齐，最多 1 行省略 |
| 组头 | 行高 36；箭头 10sp 宽 10 居中；组名 11sp 字距 0.06em；计数 9sp 右对齐 |
| 子项行 | 行高 40；左右内边距 8；图标宽 14（11sp）；标签 12sp；行圆角 `T.radius.xs`（2） |
| 分支树 | `branchKids` marginStart 14 + paddingStart 14 + 左线 1dp；肘线 11×11 圆角 7 底右（自绘 Path / drawable） |
| 标记块 | 16×16；圆角 `T.radius.xs`（2）；`accent` 底 + `glow`；内部 `▮` 10sp 粗 `onAccent`；X 在分支线左 8、Y 居中对齐选中行 |
| 顶栏（智能体） | 左右内边距 `T.space.l`；上 = `safeTop + T.space.s`；下 = `T.space.s`；最小高 `T.size.touch` |
| 动效 | 浮层开 260（`T.motion.drawer`）、关 160（`T.motion.fast`）、胶囊 200（`T.motion.base`）、标记块 200；全部 `spring()`；`reducedMotion` → 0 |

### 5.3 主题

- 两套主题版式完全一致，只换 D1 token（blue / amber）；截图见 `shots/*-blue.png` 与 `shots/*-amber.png`。
- 本 spec 不新增 hex；选中行渐变一律 `T.color.selectedWash → 透明 85%`（`selectedWash` = `glow` 别名）。

---

## 6. 空态 / 异常 / 边缘

| 场景 | 表现 |
|---|---|
| 390×844 基准 | 浮层底部贴底栏上方 8dp；九项全部可见不滚动 |
| 360 宽 | 浮层宽 = 360 − 16 = 344 > 322 → 仍 322；底栏三格各 120；文字不换行、不省略（10sp 下 `智能体` 3 字 + 字距 ≈ 36dp < 120） |
| 小屏 / 字体放大 | `menuPanel` 不超过 §3.3 第 6 条最大高度；`menuScroll` 内部滚动；头部固定不滚走；底栏始终可见 |
| 刘海 / 挖孔 / 手势导航 | `safeTop` 不进浮层顶部（浮层贴底）；`safeBottom` 计入底栏总高，浮层底距以底栏实测上沿为准 |
| 分组全折叠 | 浮层收缩到组头总高 + 头；不出现空白大块；`menuMarker` 隐藏，展开后回位 |
| 选中项在折叠组内 | `lastMenuItem` 保留；标记隐藏；展开该组后标记回到该项 |
| 无历史选中（首次打开） | 高亮 `统计`，标记停在 `统计`；点遮罩关闭后不改 `lastMenuItem` |
| 子页栈较深（设置 → 更新） | 返回逐层 pop；回到 设置 仍不重开浮层；再返回（栈空）才回 `pageTab` + 重开浮层 |
| 从浮层进入子页后切主题 recreate | `s3.sidebar` 栈恢复；重建后 `menuOpen=false`、底栏按 `pageTab` 选中；栈顶页仍显示 |
| 浮层打开时来确认卡 / 底部弹层 | 确认卡在全局最高层照常显示；关闭后浮层保持打开；底部弹层打开时按 `TabBarOverlay` 隐藏底栏（既有行为） |
| 浮层打开时切到账本 / 智能体 tab | 浮层收起并切页（§3.1） |
| 快速连点 `菜单` | 以最终状态为准，不叠加多个浮层；动画取消后从当前位置反向 |
| 减少动画 | 所有位移 / 淡入归 0，直接终态；滑动标记块也直接落位 |
| 全屏页打开时按返回且栈空 | 与顶栏 ← 一致：回 `pageTab` + 重开浮层；不直接退出 app |
| 清空所有数据（C1） | `closeAllPages()` 后不重开浮层；回 `账本` tab，`menuOpen=false`，`lastMenuItem=STATS` |
| 深链 `page=<key>` 冷启动 | 既有 `Sidebar.openFromIntent` 照常直开该页；返回栈空 → 回 `账本` + 重开浮层（与从浮层进入一致） |
| `flag.sidebar=false`（旧 WebView 回退） | 不挂 `MenuPopover`，不显示第三 tab 的菜单浮层（保持旧 WebView 五 tab 由 WebView 自己画；见 §8.4） |

---

## 7. 验收标准（可判定）

- **V1 三 tab**：底栏从左到右依次为 `账本` / `智能体` / `菜单`，三项等分；冷启动选中 `账本`；无 `agent` 字样出现在 tab。360 与 390 宽下文字不换行、不裁切。
- **V2 胶囊**：选中态胶囊宽 = 0.78×格宽、高 48、top 7、圆角 4、`accent` 底；点另一项胶囊在 200ms 内滑到目标格中心并居中；两套主题下颜色随 D1 token 变化。
- **V3 顶栏**：账本页与智能体页顶栏左缘都不存在 `≡` 按钮，左内边距为 `T.space.l`；智能体顶栏标题为 `LilCount`（不是 `agent`），状态点与 `+ 新对话` 仍在且 busy 时禁用逻辑不变；账本页今日 / 本月分段、月份选择器、今日快捷均仍在且行为不变。
- **V4 无抽屉**：屏幕左缘 20dp 内横滑不再打开任何抽屉；页面左移 / 缩放动画消失；代码中不再有 `≡` 的 `menuBtn` 与抽屉 `scrim`。
- **V5 浮层打开**：点 `菜单` tab 后底栏保持可见且 `菜单` 选中，浮层出现在底栏上沿之上（底距 8dp、右距 8dp、宽 322dp@390），遮罩覆盖底栏以上区域；点遮罩、再点 `菜单` tab、按返回键三种方式都能关闭且 `菜单` 选中回到当前页面 tab。
- **V6 内容**：浮层内恰好 3 组 9 项（= `SidebarPageId.drawer()`），顺序与文案为 数据（统计 / 查询 / 书架 / 分享卡）、智能体（方案 / 记忆 / 知识库）、系统（外观 / 设置）；不存在「更新」子项；组计数显示 `04` / `03` / `02`；每项文案与 `SidebarPageId.title` 逐字一致（不得出现 基金 / 分享 / 提案）。
- **V7 折叠**：点任一 `branchHead` 仅折叠 / 展开该组，箭头在 `▾` / `▸` 间切换；其余两组状态不变；折叠后浮层高度收缩。
- **V8 分支与标记**：每个子项行左侧有 1dp 竖线 + 11×11 肘形弧线；选中项行底为 `T.color.selectedWash → 透明 85%` 渐变、肘线 / 图标 / 文字为 `accent` / `ink`；16×16 标记块在切换选中项后 200ms 滑到新行垂直中心。
- **V9 进入子页**：点任一子项 → 浮层关闭 → 对应全屏页出现并盖住主界面，底栏隐藏（`tabBar.getVisibility()==GONE`），页面内容与既有 `Sidebar.openPage` 行为一致。
- **V10 返回**：在全屏页按返回（或顶栏 ←）且页面栈清空 → 回到进入子页前的页面 tab（进入前是账本就回账本、是智能体就回智能体），底栏重新可见且 `菜单` 选中，浮层**重新打开**并高亮刚才的子项；栈非空（设置 → 更新）时只退一层、不重开浮层。
- **V11 返回语义**：浮层打开时按返回只关浮层（不切 tab、不退出）；`智能体` tab 且浮层关闭时按返回切到 `账本`；`账本` tab 且浮层关闭时按返回交系统退出。
- **V12 小屏滚动**：360 宽或字体放大后可用高度不足时，`menuPanel` 不越出 tab 栏上沿、头部固定、`menuScroll` 可滚到底看到最后一项 `设置`；360 宽下浮层不超出屏幕左右。
- **V13 主题**：`blue` / `amber` 切换后底栏、胶囊、浮层、标记块、遮罩全部换色且版式不变；浮层打开时切换主题不崩溃、不丢开合态。
- **V14 无障碍与回归**：三 tab、组头、子项、遮罩均有 `contentDescription`；既有 `S3TabBarTest` / `S3SidebarTest` 按 §8.5 更新后全绿；`SidebarPageId.drawer()` 仍为 9 项且 `UPDATE.inDrawer == false`（既有测试断言不变）。

---

## 8. 影响面

### 8.1 文件所有权（split D2）

| 文件 | D2 做什么 | 不做什么 |
|---|---|---|
| `app/src/.../ui/TabBar.kt` | `TabId` 增至三项（`LEDGER` / `AGENT` / `MENU`，`AGENT.label="智能体"`）；`TabState` / `TabChrome` 按 §3.1 扩展（可委托 `NavState`）；`TabBarGeom` 改三 tab 量值（§5.2）；`TabBar` 改等宽字符图标 + 新胶囊 + 新配色；`choose` 回调 `MENU` 时交给外壳开合浮层；`handleBack` 适配浮层与三 tab | 不改 `TabBarOverlay` 语义；不引入主题资源 |
| `app/src/.../ui/Sidebar.kt` | 删抽屉与 `≡` / 遮罩 / 左缘手势 / 返回注册 `regOverlay`；只留 `pageHost` + 页面栈 + 确认卡；`onOverlayChanged` 只反映全屏页可见；`openPage` 不再等动画 | 不改 `SidebarPageId` / `SidebarPage` / 各页实现；不改确认卡逻辑 |
| `app/src/.../ui/MenuPopover.kt`（新增） | `NavState`、`MenuModel`、`MenuPopover`（scrim + panel + 分组 + 分支 + marker + 滚动 + 动效 + 返回注册）；`open(lastItem)` / `close()` / `isOpen()` / `onSelect(id)` / `render()` | 不调 `AgentWiring` / `DataStore`；不创建页面（页面由 `Sidebar.openPage`） |
| `app/src/.../MainActivity.java` | 挂 `MenuPopover`（根层、在 `tabBar` 之后 / `confirmCenter` 之前）；`showTab` 仅认页面 tab；`tabBar` 回调 `MENU` → 切换浮层；浮层子项回调 → `sidebar.openPage(id)`（已是 `Sidebar` 能力，`sidebar` 仍由 `mountSidebar` 持有）；`sidebar.onOverlayChanged` 不再影响浮层；新增「子页栈清空 → 回 `pageTab` + 重开浮层」接线（`Sidebar.popPage()` 返回值或回调 `onStackEmpty`）；`onSaveInstanceState` 只存 `pageTab`（不存 `menuOpen`）；`onBackPressed` 已有 `BackDispatcher` 路径不动 | 不改 `mountSidebar` 的 `SidebarDeps` 装配；不改 `TabBarOverlay` / `nativeOverlayOpen` / 确认卡中心；不改 `UiFlags` |
| `app/src/.../ui/AgentScreen.kt`（仅顶栏段） | `topLead()` 去掉 `UiFlags.sidebar` 让位；顶栏标题改 `LilCount`；`+ 新对话` 文案 / 逻辑不动 | 不碰仪表条、消息列表 / 适配器、composer、返回注册、`sendCurrent` 等 |
| `app/src/test/.../S3TabBarTest.kt`、`S3SidebarTest.kt` + 新增 `NavStateTest.kt` | 更新 tab 断言与几何断言；补 `NavState` / `MenuModel` 用例（§8.5） | 不改既有 248 例中与 D2 无关的断言 |
| `design/ascii-nav/**` | 本 spec + `shots/` | — |
| 其它（`T.kt`、`tokens.xml`、`LedgerScreen.kt`、`pages/**`、`agent/**`、`AgentUiState.kt`、Manifest / Gradle、`PROJECT.md`、`AGENTS.md`） | — | **不碰** |

**跨文件接缝（已对齐 D1 spec，无待办）**

1. `LedgerScreen.kt` 去 `≡` 让位已归 D1 spec（`design/ascii-theme/spec.md §2.5 / §8.2`：`applyMetrics` 的 `UiFlags.sidebar` / `lead` 删除，`heroTop` paddingStart = 0），D2 不再提出接缝。
2. D1 最终 token 名已确定：`T.color.line` / `T.color.line2` / `T.color.sep` / `T.color.glow` / `T.color.selectedWash`（= `glow`）/ `T.font.mono`（= `body`）/ `T.font.family`（`"monospace"`）；本稿 §2 / §5 已全部按最终名引用。

### 8.2 接缝签名

**`MenuPopover` 暴露给 `MainActivity`**

```kotlin
class MenuPopover(context: Context) : FrameLayout(context) {
    interface Listener {
        fun onOpen()                        // 浮层已展开（底栏选中菜单）
        fun onClose()                       // 浮层已收起（底栏回 pageTab）
        fun onSelect(id: SidebarPageId)     // 点子项：外壳调 sidebar.openPage(id)
    }
    var listener: Listener?
    var lastItem: SidebarPageId         // 高亮项，默认 STATS
    var anchorTop: Int                  // tabBar 上沿相对根层的 y（applyTabInset 之后设置）
    fun open()                          // 展开（若已开则 no-op）
    fun close()
    fun isOpen(): Boolean
    fun syncAnchor(tabBarTop: Int)      // tab 栏高度变化时刷新底距
}
```

**`TabBar` 新增 / 变更 API**

```kotlin
enum class TabId(val label: String, val glyph: String) { LEDGER("账本","▦"), AGENT("智能体","✦"), MENU("菜单","≡") }
class TabState {
    var selected: TabId; fun select(tab: TabId): Boolean
    fun onBack(pageTab: TabId, menuOpen: Boolean): Boolean   // 兼容旧调用，见下
}
object TabBarGeom {
    const val TABS = 3
    const val BAR_HEIGHT_DP = 62f
    const val BLOB_WIDTH_RATIO = 0.78f
    const val BLOB_HEIGHT_DP = 48f
    const val BLOB_TOP_DP = 7f
    const val BLOB_RADIUS_DP = 4f
    const val GLYPH_SP = 17f
    const val LABEL_SP = 10f
    const val LABEL_TRACKING_EM = 0.10f
    const val GAP_DP = 3f
    const val BOTTOM_PAD_DP = 3f
    fun cellWidth(totalWidth: Float): Float
    fun blobWidth(totalWidth: Float): Float
    fun blobLeft(totalWidth: Float, index: Int): Float
}
// TabBar: state / choose(id) / selectSilently(id) / handleBack(pageTab, menuOpen): Boolean
```

**`Sidebar` 变更**

```kotlin
class Sidebar(context: Context, deps: SidebarDeps) : FrameLayout(context) {
    var onOverlayChanged: ((Boolean) -> Unit)?   // = 全屏页可见
    fun onStackEmptied: (() -> Unit)?            // 新增：popPage 后栈清空时回调（外壳重开浮层）
    fun openPage(id: SidebarPageId)
    fun popPage(): Boolean
    fun isPageOpen(): Boolean                    // pageHost.visibility == VISIBLE
    // 其余既有方法保持：currentStack / restoreStack / closeAllPages / onPermissionResult / openFromIntent / onContentChanged / onAgentConfirm
}
```

**唯一 wiring（`MainActivity`）**：`TabBar` 回调与 `MenuPopover.Listener` 的所有业务编排都在 `MainActivity`；`MenuPopover` 不直接持有 `Sidebar`，`Sidebar` 不引用 `MenuPopover`。

### 8.3 不改的公共区

- `S` / `save()` / `localStorage` / SQLite：无改动；`UiFlags` 键名不变，不新增开关。
- `TabBarOverlay`（底部弹层计数）与 `BackDispatcher` 层级常量不变。
- `SidebarPageId` 枚举、`title` 与 `drawer()` 不变（既有 `S3SidebarTest` 断言仍成立）；菜单九项由 `MenuModel` 直接映射枚举（含 `group` 键 `agent` → 显示 `智能体`）。
- `AgentUiState`、`agent/**`、`SettingsPage`、`AgentScreen` 消息 / composer 段不动。

### 8.4 不做

- 不做侧边抽屉的任何残留形态（不保留隐藏手势 / 隐藏按钮）。
- 不做「菜单浮层内再进子页不重开浮层」的替代逻辑（需求明确要求重开）。
- 不改菜单子页内容、顺序语义或新增菜单项；不把 `SidebarPageId.UPDATE` 加进浮层（`inDrawer=false` 保持），也不把既有 `title`（查询 / 分享卡 / 方案）改名为预览示意文案。
- 不做底栏跟手拖拽 / 甩动 / Gooey 拉长（沿用 `spec-tabbar-parity.md` 的偏差记录，只保留胶囊滑动）。
- 不为 `flag.sidebar=false` 的旧 WebView 导航做三 tab 改造（`MenuPopover` 与三 tab 仅在原生页全开时生效）。
- 不做浮层高度展开 / 收起的缓动动画（只做面板进出场与标记块滑动）。

### 8.5 测试清单

| 测试 | 覆盖 |
|---|---|
| `S3TabBarTest`（改） | `TabId` 三项顺序与文案（`账本` / `智能体` / `菜单`）；`TabBarGeom` 三 tab 常量与 360 / 390 / 411 宽下 `blobLeft` 居中于格且不越界；旧状态机用例改按 §3.1 后保持通过 |
| `NavStateTest`（新增） | 冷启动 `LEDGER`；点 `菜单` 开浮层且 `selected==MENU`、`pageTab` 不变；再点 `菜单` / `closeMenu` 回 `pageTab`；浮层开时点 `账本` / `智能体` 收起并切页；`onPageOpened` 记 `lastMenuItem` 且 `menuOpen=false`；`onPageStackEmpty` 使 `menuOpen=true` 且 `pageTab` 不变；浮层开时 `onBackNoPage` 返回 false（由浮层消费）；`AGENT` 返回 → `LEDGER`；`LEDGER` 返回 → false |
| `MenuModelTest`（新增） | 恰 3 组、9 项且与 `SidebarPageId.drawer()` 完全一致；组名 `数据` / `智能体` / `系统`（`agent` 键显示 `智能体`）；计数 `04` / `03` / `02`；标签 = `SidebarPageId.title` 逐项一致；`UPDATE` **不在**浮层内；无重复 id |
| `S3SidebarTest`（保持 + 增） | 既有 `drawerHasNineEntriesPlusUpdateSubPage` 等不动；新增 `SidebarNav` 从 `SETTINGS` 推 `UPDATE` 再 pop 两层的栈变化（`onStackEmptied` 由壳在栈空时触发，纯逻辑测 `SidebarNav.isEmpty()`） |
| 既有 248 例 | 全绿（除 D2 明确改动的 `S3TabBarTest` 断言） |
| 设备 / 截图 | 对照 `shots/` 15 张（§8.6）；两套主题各一遍；确认浮动层底距与 tab 栏高度不重叠；浮层九项文案与 `SidebarPageId.title` 一致 |

### 8.6 截图清单（`design/ascii-nav/shots/`）

| 文件 | 状态 |
|---|---|
| `01-ledger-tabbar-{blue,amber}.png` | 账本页 + 新三 tab（`账本` 选中），无 `≡` |
| `02-agent-tabbar-{blue,amber}.png` | 智能体页（顶栏 `LilCount` / `+ 新对话`）+ 新三 tab（`智能体` 选中） |
| `03-menu-open-{blue,amber}.png` | 智能体页 + 菜单 tab 向上弹出浮层（三组九项：统计 / 查询 / 书架 / 分享卡 / 方案 / 记忆 / 知识库 / 外观 / 设置，`统计` 选中、标记块、分支弧线、底栏 `菜单` 选中且可见，组计数 `04` / `03` / `02`） |
| `04-menu-collapsed-{blue,amber}.png` | 浮层内「数据」组折叠、高亮 `方案`、标记块滑到 `方案` |
| `05-menu-return-{blue,amber}.png` | 从子页返回后：回智能体 tab、底栏 `菜单` 选中、浮层重开并高亮 `设置` |
| `06-fullpage-{blue,amber}.png` | 点「设置」子项后：全屏设置页盖住主界面，底栏隐藏 |
| `07-ledger-menu-{blue,amber}.png` | 账本页之上打开菜单浮层（验证浮层不依赖当前 page tab） |
| `08-menu-small-scroll-blue.png` | 360 宽小屏（可用高度不足时）：浮层不越出 tab 栏上沿，头部固定，`menuScroll` 可滚到底看到 `设置` |
