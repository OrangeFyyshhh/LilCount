# reader-ask-ai · 阅读器选中文字问 AI + Agent 工作区（M2）

> 阶段：S1 设计（Codex） · 2026-12-26
> 需求源：`PROJECT.md §12.32 M2`（用户逐条确认）+ 任务 `t-032-m2`。
> 基线：main `e18a631`（`Schema.USER_VERSION = 6`，`agent-history` R1 已合入）。
> 本 spec 是 M2 唯一实现合同。视觉稿预览：`design/reader-ask-ai/mock/index.html`（纯静态示意，不入 APK）。
> **状态说明**：截至本轮（2026-12-26），Q3（每本书一个工作区文件夹 + 主页面历史可按文件夹浏览并记住上次位置）、Q4、Q5、Q6、Q7=B（独立通道并行）、Q8（回答复用 `AgentMarkdown`）均已由用户拍板定稿。

## 0. 硬约束

1. **基准视口 390×844**；360dp 宽与刘海/挖孔沿用阅读器既有 `safeTop / safeBottom`、左右 `T.space.l` 内边距，不遮顶栏返回与系统导航区。
2. **零新增视觉 token**：颜色只取既有 `T.color.*`（不新增 hex / `Color.rgb` 字面量、不改 `tokens.xml` / `T.kt`）；字号只取 `T.font.*`；圆角只取 `T.radius.*`；间距只取 `T.space.*`；动效只取 `T.motion.*`（本特性只用 `T.motion.fast = 140ms`，曲线 `T.motion.ease`）。字体沿用系统默认 + `T.font.family`（等宽仅用于小标签/状态行），不引入字体文件、图标库；Markdown 解析/渲染**只复用 M1 已合并进基线的 `ui/AgentMarkdown.kt`**（commonmark 0.21.0 三件套依赖由 M1 引入），M2 自身不新增任何 Gradle 依赖。
3. **双主题矩阵**：阅读器内所有新增绘制与 View 取色一律经 `readerColor(token)`（`ReaderSkin.color(readerNight, token)`），随阅读器「白天 / 夜晚」切换；只有主页面 `AgentScreen` 继续使用 app 全局 `c.color(T.color.*)`。四种组合（app 墨黑 × 阅读白天/夜晚、app 纸白 × 阅读白天/夜晚）都必须可读。
4. **复用同一数据面 + 双运行通道并行（Q7=B）**：阅读问答在 `AgentWiring` 内固定使用**第二个 `AgentLoop` 实例 `readerLoop`**（与主聊天 `mainLoop` 实例隔离、各自单 run），两者可真正同时请求模型；但共享同一 `AgentPrefs`（按通道槽位隔离草稿/sessionId）、同一 `AgentServices` / `SessionStore` / `CardRegistry`、同一 SQLite 连接与锁；不新开 SQLite 连接、不无限新建 loop（全局硬上限 2 个并发 run）、不走 WebView 桥、不引入新模型调用协议。
5. **不持久化高亮 / 批注**：选区区间、高亮色块、拖动状态只存在于内存 View 字段；**禁止**写入 `book_progress`、`pref`、新表、`agent_run`、`agent_msg`（用户提问原文与 AI 回答作为「问答消息」正常落 `agent_msg`，选区偏移/手柄状态绝不落库）。关书重开 `ReaderScreen.close → show` 后无任何高亮、手柄或残留选区。
6. **选区操作条只有一个按钮**：长按选中并调整完成后，选区浮动操作条只含 `问 AI` 一个可点按钮；不放复制、全选、分享、翻译、收藏、高亮等任何其它按钮（不调用系统 `ActionMode` 浮动菜单）。
7. **串行与所有权**：M2 在 M1（聊天 Markdown）合并进 main 并跑绿单测之后串行开工；M2 只改 §8.1 白名单文件。
8. **不改范围**：M2 不动 `versionCode` / `versionName` / `package` / R8 / `AndroidManifest.xml` / Gradle 配置（commonmark 依赖由 M1 已引入，M2 不改 `build.gradle.kts`） / `app/assets/**` / `T.kt` / `tokens.xml` / `Scheme.kt` / `BottomSheet.kt` / `StateView.kt` / `docs/**` / `AGENTS.md` / `PROJECT.md`。
9. **脱敏**：spec、mock、派单、测试与回执不含本机绝对路径、用户名、真实 key；测试假 key 只用 `"k"` 或 `"sk-****"`。路径一律用 `<repo>` 相对写法。
10. **S2 工作约束（用户新增）**：**最佳性能、最少代码、最完整的功能实现**；不为了解耦牺牲这三项，也不要顺手重构无关代码。凡能直接复用 M1 既有渲染器（`AgentMarkdown`）或本类已有 helper 的地方，直接调用，不另写包装层或平行实现。
11. **阅读回答必须走 `AgentMarkdown`**：阅读浮动框内所有 AI 回答（含历史会话恢复的回答）一律用 M1 的 `AgentMarkdown.bind` / `bindLive` 渲染为原生块级 View，**禁止**用纯文本 `TextView` 显示 AI 回答（防止 `**`、`#`、`|` 等原始 Markdown 符号出现在回答区）。M2 只新增对 `AgentMarkdown` 的调用，**绝不**触碰 `AgentScreen.addAssistant` 或 `MarkdownMini`（M1 已删除它）；也**不使用** `renderCollapsedText` 折叠长文逻辑、不把工具结果拼进回答区。

### 0.1 基线现状核对（行号按 `e18a631`）

- **阅读器**（`ui/ReaderScreen.kt`）：
  - `RdBlock.Text(text, srcStart)` / `RdBlock.Pic(name, srcStart)`；`RdHtml.parse` 生成文本块时块首插入 `\n` 分隔，排版跳过纯空白行；行模型为 `RdItem.Line(text, srcOff)`（分页，`RdPage(start, end, items)`）或 `RdFlowItem.Line(text, srcOff, srcLen, y, h)` / `Pic`（滚动 `RdFlow`）。
  - `ReaderPageView`（:509）自绘 `drawPage`（行基线 `y - p.fontMetrics.top`，x 从 `paddingLeft` 起），`onTouchEvent`（:590）处理翻页拖动/点击/图片点击，无长按、无选中。
  - `ReaderScrollView`（:437）自绘 `flow.items`（`canvas.translate(paddingLeft, paddingTop - top)`），`onTouchEvent`（:453）处理纵向滚动/fling/三分区点击/图片点击，无长按。
  - **偏移口径陷阱**：`RdHtml.parse` 的 `src` 按**码点**递增（代理对 `src++`），而 `Paint.breakText` 返回 UTF-16 `char` 下标，`RdItem.Line.srcOff` / `RdFlowItem.srcOff` 由 `b.srcStart + p` 累加，混用了码点块起点与 UTF-16 行内偏移。因此选区**不能**拿 `srcOff` 直接索引字符串，必须用「行序号 + 行内 UTF-16 下标」定位，再用纯函数映射回该行 `String`（§2.3、§2.4）。
  - `ReaderScreen` 内 `segmentStart` 是大章分段起点，`loadChapter(startOff, …)` 分段加载（滚动到段边界 `scrollNext/scrollPrev`、分页段末 `nextPage` 会重新 `loadChapter`）；`repaginate` / `applyFormat` / `applyStyle` / `cycleFont` / `onSizeChanged` 都会改变几何或视图。
- **Agent 会话与运行时**：
  - `Schema.USER_VERSION = 6`；`agent_run(id, started_at, ended_at, stop, in_tokens, out_tokens, ctx_tokens, tools_json, session_id TEXT NOT NULL DEFAULT 'legacy')`（`idx_run_session(session_id, started_at)`）；`agent_msg` 经 `run_id` 关联；`agent_session(id=1, ...)` 单行指针（R1 后仅作镜像/override 备份，冷启动不恢复）；`agent_queue` 为全局队列（`AgentScreen` 独占消费）。
  - `AgentPrefs` 只有**单一** `private var cur: Cur?`（`SessionState` + `draft`）；`session()` / `commitDraft()` / `openSession()` 都操作这一个 `cur`，若阅读问答直接调 `openSession` 会把主页面会话指针顶掉。
  - `SessionStore.sessions(limit, offset)`（:86）全库 `GROUP BY r.session_id`，不按工作区过滤；`recent(limit, sessionId)` 已按 `session_id` 过滤（`session_id` 为 `"s"+uuid32` 或 `"legacy"`，全局唯一）。
  - `AgentLoop` 全局 `current: Run?`，同一时刻最多 1 个 run，冲突返回 `ERROR E_BUSY`；`execute` 用 `ctxb.systemText() + citationBlock` 作 system prompt、`ctxb.history(40, run.sessionId)` 取会话上下文；`AgentLoop.Run` 已带 `sessionId`。
  - **事件分发链路**：`AgentLoop` 只持有一个 `AgentSink`（由 `AgentWiring` 构造时注入 `MainActivity.AgentSinkProxy`）。`MainActivity.handleAgentDelta/Done/Degraded` 既调 `postJs("__agent…")` 又调 `agentScreen?.onAgent…`。`app/assets/app.js` 的 `window.__agentDelta`（:3002）在 `AG.runId == null` 时不按 `runId` 过滤，会把 delta 直接 append 到底层 WebView 的 `#agFeed`；`__agentDone`（:3026）先执行 `AG.busy = false` 再判 runId。因此**阅读 run 的 delta/done/degraded 绝不能原样发给 `MainActivity` 的旧 `sink`**，否则底层 WebView 与 `AgentScreen` 都会被污染（`AgentScreen.onAgentDone` 也未按 `runId` 过滤）。

- **M1 基线前提**：M2 严格在 M1 合并进 main 之后开工，因此基线中已存在 `ui/AgentMarkdown.kt`（`internal object AgentMarkdown`，签名见 `design/agent-markdown/spec.md` §8.2）且 `app/build.gradle.kts` 已含 commonmark 0.21.0 依赖。

### 0.2 设计定稿速览（Q3 按书文件夹 / Q4 / Q5 / Q6 / Q7=B / Q8 全部已拍板）

| 编号 | 定稿方案 | 核心要点 |
|---|---|---|
| **Q3-a 工作区数据模型（用户改判定稿）** | 工作区 = 「会话文件夹」。落库**只加 `workspace` 一列**：默认工作区 `workspace = 'default'`（常量 `WS_DEFAULT`），**每本书一个工作区** `workspace = 'book:<bookId>'`（`bookWorkspace(bookId)`），`workspace` 列的 `book:` 值就是该书标识，**不加 `book_id` 列、不建新表**。Schema v6 → v7：给 `agent_run` 加 `workspace TEXT NOT NULL DEFAULT 'default'` 与索引 `idx_run_ws_session(workspace, session_id, started_at)` | 旧行（含 `'legacy'`）全归 `'default'`；复用 `agent_run` 既有 `GROUP BY session_id`：同一本书工作区下多个不同 `session_id` 的新/旧会话全部挂在同一个 `workspace` 下，一个维度同时表达「文件夹」与「会话」 |
| **Q3-b `normWorkspace` 白名单** | `raw == 'default'` → `'default'`；`raw` 以 `'book:'` 开头、后缀非空且总长 ≤ 200 → 原样返回；其它一切非法值（含废弃的 `"reader"`、空串、null）→ `'default'` | 防脏工作区值入库 |
| **Q3-c 通道槽位与归属（`AgentPrefs`）** | `AgentPrefs` 把单一 `cur` 改为按**通道槽位**分的 `slots`：`SLOT_MAIN = "main"`（主聊天通道）与 `SLOT_READER = "reader"`（阅读问答通道），每槽存 `(Cur, workspace)`。`openSession(sessionId, slot)` 用 SQL 从 `agent_run` 反查该会话所属 `workspace` 并更新该槽 `workspace`，因此**从主页面历史打开某本书会话继续聊，后续 run 仍落在 `book:<bookId>`**；`commitDraft` 只在 `workspace == WS_DEFAULT` 时写 `agent_session(id=1)` 单行镜像（书工作区会话不污染主聊天镜像） | 不按书建 N 个槽位（任意多本书只占固定 2 个槽位，内存 O(1)）；`session_id` 全局唯一，workspace 反查保证归属永不串 |
| **Q3-d 书内「继续上次 / 新会话」与书内历史** | 浮动框打开时工作区 = 当前书 `bookWorkspace(bookId)`：无旧会话 → 不显示选择条直接开聊；有旧会话 → 顶部显示一行提示 + 两个按钮「继续上次」「新会话」（未点按钮直接提问默认继续最近会话，不丢输入）。浮动框内「历史」面板只查当前这本书工作区（`w.historySessions(..., bookWorkspace(bookId))`）的全部会话，可切换、可继续追问 | 满足「进书可选继续/新会话」「同书新/旧会话同文件夹」「书内历史只列本书」 |
| **Q3-e 主页面「历史」工作区文件夹（用户追加改判）** | **覆盖此前「主页面历史只看默认工作区」的旧口径**：主页面「历史」弹层顶部放文件夹选择行：固定第一项 `默认工作区`，其后每个有阅读会话的书工作区显示 `<书名> 工作区`（如 `夜航西飞 工作区`）。可自由切换浏览；**默认停在上次选择的文件夹**，用 `pref` 键 `agent.history.workspace` 持久化（不删旧键、不改 schema）。点会话行打开继续聊，归属仍是该会话所在工作区 | 阅读问答可在主页面按书文件夹集中查阅；浏览文件夹只切列表过滤、不切当前聊天会话，点具体会话才切 |
| **Q4 上下文与引用（已确认按推荐）** | 每轮提交把「书名 + 章节名 + 选中原文（≤1200 码点截断）+ 用户问题」组装为 `contextBlock`，只拼进**当轮发给模型的最后一个 user turn**；`agent_msg` 与气泡只落用户问题本身。浮动框顶部固定引用卡显示 `《书名》 · 章节` + 前 80 码点摘要 | 只注入当轮、不落历史正文，后续轮次不重复膨胀；引用卡固定顶部 |
| **Q5 / Q6 / Q8（已确认）** | Q5：限当前页/当前 segment 内跨行跨段、不跨页跨章、图片不可选、翻页/滚动失效、高亮不落库。Q6：顶部 `问 AI`、占位 `就选中内容提问…`、左下 `取消`/`停止`、右下 `提问`/`思考中…`。Q8：AI 回答用 M1 `AgentMarkdown.bind`/`bindLive`，不折叠、不拼工具结果，链接先确认再开系统浏览器 | 已定稿 |
| **Q7=B 独立通道真正并行（用户改判定稿）** | **覆盖全局单 run 互拦口径**：`AgentWiring` 固定持有 `mainLoop`（原 `loop` 字段）与 `readerLoop` 两个 `AgentLoop` 实例，**实例内各自单 run，实例之间完全并行**。阅读 delta/done/degraded 只走 `ReaderLoopSink` 到阅读监听器，主聊天只走原 `sink`；阅读工具确认卡直投全局原生 `ConfirmCenter`（层级在 `ReaderScreen` 之上），不进 WebView、不往主聊天塞系统气泡。两边不再互出 `E_BUSY`，取消只停各自 run | 同 key 并发流硬上限 = 2；写工具只生成共享 `CardRegistry` 确认卡（上限 3 张、加锁串行），真实写库只在确认后走 `DataStore` 单锁单连接 |

---
## 1. 入口与页面

### 1.1 阅读页选区与「问 AI」

- **所属页面**：原生阅读器 `ReaderScreen`（全屏覆盖层，`MainActivity.mountNativeOverlays` 挂载）。不新增 tab、不新增 Activity、不跳 `AgentScreen`。
- **入口手势**：在正文文字上**长按**（标准长按阈值，用 `GestureDetector` 默认 `onLongPress` 或 `ViewConfiguration.getLongPressTimeout()`，不写固定魔法毫秒）：
  - 命中 `SelLine` 文字行且触点不在图片矩形 `imageHits` / `hits` 内 → 以触点字符为锚点，按词扩展初始选区（§2.3 `initialRange`），进入选区态。
  - 命中图片 / 空白 padding 区 → 不创建选区，保留原图片点击/翻页手势。
- **操作条**：选区存在、未在拖手柄、未打开浮动框、控制栏未打开时，在选区上方居中（上方空间不足则放末行下方）显示 `selActionBar`（一个 `TextView`），**文字与 `contentDescription` 均为「问 AI」**，自身即唯一可点按钮（不是含多个子按钮的容器）。上方不足指：首行高亮矩形顶 `< safeTop + dp(T.space.l) + 操作条高 + dp(T.space.s)`。
- **手柄**：选区起点左下端、终点右下端各一个圆点手柄，视觉直径 `dp(T.space.m)`（12dp），触摸热区为以手柄圆心为中心 `dp(T.size.touch)`（44dp）见方；两手柄热区重叠时，触点距哪个手柄圆心近就拖哪个。一次只拖一个手柄，允许起点越过终点后自动交换归一化；两端重合为空则清空选区。
- **控制栏与点按仲裁**：
  - 长按产生选区时若 `controlsOn == true`，先收起控制栏（置 `controlsOn = false`、`topBar.visibility = View.INVISIBLE`）再显示选区。
  - 已有选区时，点手柄热区外的正文（非操作条）：**只清空选区并消费本次 tap**（返回 `true`），不翻页、不打开图片、不切换控制栏。
  - 无选区时所有三分区点击、左右滑翻页、仿真书卷/平滑翻页、图片点击行为与现状完全一致。

### 1.2 阅读页浮动框（挂在 `ReaderScreen` 内的普通子 View，不用 `PopupWindow` / `Dialog` / `BottomSheet`）

- **视图挂载**：浮动框是 `LinearLayout`（`vertical`，内部类 `private inner class` 或私有构建函数实现，放在 `ReaderScreen.kt` 内），打开时 `addView` 到 `ReaderScreen` 最上层（在 `pageView`、`scrollView`、`stateHost` 之上；若 `zoom != null` 先 `closeZoom()`），`FrameLayout.LayoutParams` 宽度固定、高度 `WRAP_CONTENT`，通过 `topMargin` / `leftMargin` 定位并受最大高度约束。关闭时 `removeView`（不常驻 `GONE` 占位）。
- **不跳转**：打开浮动框不改变 `AgentScreen` 可见性、不切 tab、不走 WebView；`ReaderScreen.close()` / `onDetachedFromWindow()` 时先 `linkSheet?.dismiss(immediate = true); linkSheet = null`，再销毁浮动框、移除 listener，若在生成则先 `wiring.cancelReader(activeRunId)`。
- **阅读主题切换同步换色**：`applyReaderTheme()` 内除更新浮动框各容器背景与文字色外，对当前 `askState.turns` 中所有回答非空的 `aiBubble` 容器重新执行一次 `AgentMarkdown.bind(context, aiBubble, turn.answer.toString(), streaming = turn.streaming, onLinkClick = { url -> showReaderLinkSheet(url) })` 以刷新 Markdown 子 View 配色（仅切白天/夜晚这一低频动作全量重绑，流式过程不重复 `bind`）。切阅读白天/夜晚时若 `linkSheet?.isOpen == true` → 直接 `linkSheet?.dismiss(); linkSheet = null` 关掉确认弹层，避免残留旧色子 View（最少代码、零异色残留）。
- **工具确认卡层级（Q7=B）**：阅读问答的工具确认卡由全局 `ConfirmCenter` 承载，其宿主层 `confirmCenterLayer` 在 `MainActivity` 根视图 `root` 中于 `readerScreen` 之后 `addView`（基线 `mountNativeOverlays` 先于 `mountConfirmCenter`），天然盖在 `askCard` 与选区手柄之上。系统返回键经 `ConfirmCenter` 在 `BackDispatcher.LEVEL_OVERLAY` 的注册先被消费为「取消这张卡」，不会关 `askCard`。`linkSheet`（`BottomSheet`）挂在 `ReaderScreen` 上，遮罩覆盖整个阅读页（自然盖在 `askCard` 之上）。`linkSheet.isOpen` 期间点遮罩或下滑关闭的是 `linkSheet`，`askCard` 保持打开且内容不变。
  - `ReaderScreen.onBack()` 的**第一优先级**（在 `zoom != null` 判断之前）：先判断 `linkSheet?.isOpen == true` → `linkSheet?.dismiss()` 并返回 `true`（只关外链确认弹层）；未开 `linkSheet` 时再判断 `askCard != null` → 若正在生成先 `wiring.cancelReader(activeRunId)`，然后 `closeAskCard()` 并返回 `true`（只关浮动框，不关书、不弹控制栏）。
  - 浮动框**不铺全屏 scrim 遮罩**（保持小浮层形态，用户能看着正文提问）。`ReaderScreen.dispatchTouchEvent` 增加：若 `askCard != null` 且 `ACTION_DOWN` 坐标不在 `askCard` 的全局可见矩形内 → 收起软键盘、`return true` 吞掉这一整串触摸（维护 `outsideTouchActive`：DOWN 在外部时置 true 并返回 true，后续非 DOWN 事件在 `outsideTouchActive` 时也返回 true 并在 UP/CANCEL 复位 false），**不关闭浮动框、不让背后正文翻页/触发长按**。用户用 `取消`、`×` 或系统返回键显式关闭。
  - `EditText` 在浮动框内：触摸落在 `askCard` 全局矩形内，不进入外部拦截分支。
- **锚定与避让**：
  - 卡片宽 `min(readerWidth - 2×dp(T.space.l), dp(420f))`（420dp 为该卡片最大宽度尺寸常量，非颜色/圆角/字体 token）；390dp 屏宽下 `358dp`，360dp 屏宽下 `328dp`。`leftMargin` 夹紧在 `[dp(T.space.l), readerWidth - cardWidth - dp(T.space.l)]`。
  - 纵向优先放在选区首行下方 `dp(T.space.s)`（8dp）；若下方可用高度 `< 卡片高度` 且上方剩余高度更大，则放到选区末行上方 `dp(T.space.s)`；上下都不够时贴可用区顶部。
  - 可用区上界 `topLimit = safeTop + dp(T.space.l)`，下界 `bottomLimit = 键盘顶（若有键盘）否则 height - safeBottom - dp(T.space.l)`（用 `ViewTreeObserver.OnGlobalLayoutListener` + `Rect` visibleDisplayFrame 计算键盘顶）；卡片内 `threadScroll` 的最大高度上限设为 `((bottomLimit - topLimit) * 0.55).toInt().coerceAtMost(dp(320f))`（同时 `>= dp(80f)`）；卡片 `onLayout` / 全局布局回调后若 `topMargin + askCard.height > bottomLimit` 则重设 `topMargin = max(topLimit, bottomLimit - askCard.height)`，保证卡片完整落在键盘上方。

### 1.3 主页面聊天（`AgentScreen`）边界（含历史文件夹选择）

- 主页面聊天跑在 `mainLoop`（`AgentWiring` 的原 `loop` 字段）上，主聊天原有发送、队列、模型/强度 override、历史分页等语义保持不变；阅读问答跑在独立的 `readerLoop`，两边流式回调物理隔离（见 §2.6 D/E）。
- **历史弹层带工作区文件夹选择（用户定稿）**：
  - 点顶栏 `历史` 打开 `historySheet`（既有 `BottomSheet`）时，弹层 `host` 顶部先显示横向可滚动（`HorizontalScrollView`）的**工作区文件夹胶囊条**（`tag = "agent-history-folder-bar"`），下面才是会话行列表。
  - 文件夹固定第一项为 `默认工作区`（`workspace = WS_DEFAULT`）；其后按最近活跃时间倒序列出所有有会话的书工作区，每项文案为 `<书名> 工作区`（书名从 `prefs.bookRefs()` 的 `id→title` 映射解析；若该书已从书架删除找不到书名，fallback 显示 `已删书籍 工作区`，workspace 原值仍用于过滤）。
  - 打开 `historySheet` 时从 `pref` 表键 `agent.history.workspace` 读上次选中的 workspace：若它是合法 workspace 且仍在当前文件夹列表中（上次选的书工作区已被清空则回退 `WS_DEFAULT`），默认选中它并展示该文件夹会话；否则默认选中 `WS_DEFAULT`。点任一文件夹胶囊 → 立即经 `prefs.put(JSONObject().put("agent.history.workspace", ws))` 持久化到 `pref` 表（不删旧键、不改 schema），重置分页 offset 并重拉该 workspace 的会话列表。
  - **浏览与聊天归属解耦**：点文件夹胶囊只切换列表过滤（当前聊天会话与主槽位不动）；**点某个会话行**打开继续聊时调 `prefs.openSession(sessionId, SLOT_MAIN)` 切主聊天到该会话——`AgentPrefs` 自动把主聊天槽位的 `workspace` 更新为该会话所属工作区，继续发问的新 `run` 仍落在该书的 `book:<bookId>`。
  - 顶栏「+ 新对话」（`newConversation()`）在 `prefs.newSession()` 之前插 1 行 `prefs.setWorkspace(WS_DEFAULT, SLOT_MAIN)`，保证「+ 新对话」永远建在默认工作区（防止用户刚聊完书工作区会话误在书工作区建新主会话）。
- 主页面消息恢复 `wiring.history(limit)` 仍按 `prefs.currentSessionId(SLOT_MAIN)` 过滤。

---

## 2. 结构
## 2. 结构

### 2.1 原生节点树与稳定标识

> `docs/agent/design-spec.md` 的 DOM id/class 在 S3 原生 Kotlin View 下对应 `View.tag` 字符串与 `contentDescription`（与 R1/R4 Robolectric 测试一致）。不新增 XML layout 文件。

``
ReaderScreen (FrameLayout)
├─ pageView: ReaderPageView                 // Canvas：先画选区高亮 → 正文/图片 → 手柄圆点
├─ scrollView: ReaderScrollView             // Canvas：同上
├─ topBar / footer / stateHost              // 既有节点不动
├─ selActionBar: TextView                   // tag="reader-sel-action"，text="问 AI"，contentDescription="问 AI"
│                                             // 直接 addView 到 ReaderScreen，选区激活且非拖动/未开卡时 VISIBLE，其余 GONE
└─ askCard: LinearLayout (VERTICAL)         // tag="reader-ask-card"；仅打开时 addView，关闭时 removeView
    ├─ headerRow: LinearLayout (HORIZONTAL)
    │   ├─ tagChip: TextView                // tag="reader-ask-tag"，text="问 AI"
    │   ├─ sourceLabel: TextView            // tag="reader-ask-source"，text=chapterTitle，weight=1，单行省略
    │   ├─ historyBtn: TextView             // tag="reader-ask-history"，text="历史"，contentDescription="阅读问答历史"
    │   └─ closeBtn: TextView               // tag="reader-ask-close"，text="×"，contentDescription="关闭问答框"
    ├─ sessionChoiceBar: LinearLayout (V)   // tag="reader-ask-session-choice"（本书有旧会话且未选定时显示，否则 GONE）：提示 TextView + 行内「继续上次」(tag="reader-ask-continue") /「新会话」(tag="reader-ask-fresh")
    │   ├─ quoteTitle: TextView             // tag="reader-ask-quote-title"，《书名》 · 章节
    │   └─ quoteSnippet: TextView           // tag="reader-ask-quote-text"，原文摘要 ≤80 码点，maxLines=2
    ├─ qaPanel: LinearLayout (VERTICAL)     // tag="reader-ask-qa-panel"（非历史时显示）
    │   ├─ threadScroll: ScrollView         // tag="reader-ask-thread-scroll"（turns 为空时 visibility=GONE）
    │   │   └─ threadBox: LinearLayout (V)  // 每轮依次：userBubble(tag="reader-ask-user-msg") + aiBubble(tag="reader-ask-ai-msg" 的 LinearLayout，空文本 GONE) + statusLine(tag="reader-ask-status"，空串时 GONE)
    │   └─ input: EditText                  // tag="reader-ask-input"，多行，hint="就选中内容提问…"
    ├─ historyPanel: LinearLayout (V)       // tag="reader-ask-history-panel"（mode==HISTORY 时显示，此时 qaPanel GONE）
    │   ├─ historyActions: LinearLayout(H)  // newBtn(text="新提问", tag="reader-ask-new") + backBtn(text="返回", tag="reader-ask-history-back")
    │   ├─ historyListBox (LinearLayout V)  // 每行一个可点行容器 tag="reader-ask-history-item"，内含标题与副标题两个 TextView
    │   └─ historyEmpty: TextView           // tag="reader-ask-history-empty"，text="还没有阅读问答"
    ├─ errorText: TextView                  // tag="reader-ask-error"：内联错误提示；无错时 GONE
    └─ footerRow: LinearLayout (HORIZONTAL) // 底部按钮行（historyPanel 显示时 GONE）
        ├─ cancelBtn: TextView              // tag="reader-ask-cancel"，text="取消"（busy 时 "停止"）
        ├─ spacer (View, weight=1)          // 推开左右两端
        └─ submitBtn: TextView              // tag="reader-ask-submit"，text="提问"（busy 时 "思考中…"）
``

- 底部 `footerRow` 在 `historyPanel` 显示时隐藏（`footerRow.visibility = GONE`），历史导航用 `historyActions` 的 `返回` / `新提问` 完成，避免「返回」与「取消」两套语义叠在屏幕上。
- 回答 `aiBubble` 为 **`LinearLayout`（`orientation = VERTICAL`，`tag = "reader-ask-ai-msg"`）**，是 `AgentMarkdown` 的块级容器；**禁止**把 `aiBubble` 建成单个 `TextView` 或用 `TextView.text` 塞回答全文。内容用 M1 的 `AgentMarkdown.bind` / `bindLive` 写入该容器（块级子 View 由 `AgentMarkdown` 按 M1 spec §5 构建，正文基础字号 `T.font.body`、颜色 token `T.color.ink` 与 M1 一致）。**不调用** `AgentMarkdown.renderCollapsedText`（不做折叠长文、不加「展开全文」按钮），**不触碰** `AgentScreen.addAssistant` / `MarkdownMini`（M1 已删除它）。工具输出（`role == "tool"` 或 `kind == "tool"` 的结果正文）**永不拼进 `aiBubble` 的文本源**（`ReaderAskTurn.answer` 只追加 `kind == "text"` 的模型正文 delta；`pairHistoryMessages` 只取 `assistant` content），防注入口径与 M1 主页面完全一致。
- **空回答显隐**：当某轮 `turn.answer.isEmpty()` 时 `aiBubble.visibility = View.GONE`（且不调 `bind`），当 `answer` 首次非空或切换至非空时 `aiBubble.visibility = View.VISIBLE` 再绑定；`AgentMarkdown` 对空文本返回 0 子 View 的契约作为兜底。

### 2.2 Schema v7 与迁移（`Schema.kt`、`Migration.kt`）

- `Schema.USER_VERSION = 7`。
- `Schema.DDL_V7 = listOf("CREATE INDEX IF NOT EXISTS idx_run_ws_session ON agent_run(workspace, session_id, started_at)")`（列本身在 `migrateV7InTx` 里用 `PRAGMA table_info` 检查后 `ALTER TABLE` 添加，与 `migrateV6InTx` 同模式，保证 `0→7` 新库与 `6→7` 旧库都幂等）。
- 工作区常量（放 `SessionStore.kt` 顶层，`internal` 常量/函数同 module 内 `ui` 包直接可见；**不再定义通用 `WS_READER` 常量**，书工作区一律经 `bookWorkspace(bookId)` 生成；通道槽位常量 `const val SLOT_MAIN = "main"`、`const val SLOT_READER = "reader"` 同放此处）：
  ``kotlin
  const val WS_DEFAULT = "default"
  const val WS_BOOK_PREFIX = "book:"
  internal fun bookWorkspace(bookId: String): String =
      if (bookId.isBlank()) WS_DEFAULT else WS_BOOK_PREFIX + bookId
  internal fun normWorkspace(raw: String?): String = when {
      raw == WS_DEFAULT -> WS_DEFAULT
      raw != null && raw.startsWith(WS_BOOK_PREFIX) &&
          raw.length > WS_BOOK_PREFIX.length && raw.length <= 200 -> raw
      else -> WS_DEFAULT
  }
  ``
- `Migration.migrateV7InTx(db)`：
  1. `PRAGMA table_info(agent_run)` 检查 `workspace`，不存在才 `ALTER TABLE agent_run ADD COLUMN workspace TEXT NOT NULL DEFAULT 'default'`；
  2. `UPDATE agent_run SET workspace='default' WHERE workspace IS NULL OR workspace=''`；
  3. `Schema.DDL_V7.forEach { db.execSQL(it) }`；
  4. 不改 `agent_msg`、不改 `agent_session` 表结构、不改 `session_id` 值、不删任何旧键。
- `Migration.migrateTo(db, from)` 末尾追加 `if (from < 7) migrateV7InTx(db)`。

### 2.3 选区数据结构与纯函数（新增 `ui/ReaderSelection.kt`）

``kotlin
package com.orangefish.lilcount.ui

import android.graphics.Paint

/** 一行可选文字的内容/视图投影；top 配合 offsetY 得到相对 View 顶部的坐标。 */
data class SelLine(
    val rowIndex: Int,          // 在 selLines 列表中的下标（0 起连续，仅文本行；图片行不产生 SelLine）
    val text: String,
    val srcOff: Int,            // 仅诊断，不作 substring 下标
    val top: Int,               // 基础 y（分页 = 含 paddingTop 的视图 y；滚动 = flow 内容 y）
    val height: Int,            // lineHeight
    val left: Float,            // 文本左缘 x（含 View paddingLeft）
    val isParagraphEnd: Boolean // 该行是否其所属 RdBlock 的最后一条绘制行（决定跨行拼接是否插 \n）
)

data class SelRange(val startRow: Int, val startChar: Int, val endRow: Int, val endChar: Int) {
    fun isEmpty(): Boolean = startRow == endRow && startChar == endChar
}
data class SelRect(val left: Float, val top: Float, val right: Float, val bottom: Float)

object ReaderSelection {
    const val MAX_QUOTE_CHARS = 1200
    const val CJK_WORD_RADIUS = 8
}
``

`ReaderSelection` 方法契约（全部不持 Android View 状态、不读 Context）：

| 函数 | 精确规则 |
|---|---|
| `hitTest(lines, x, y, paint, offsetY = 0f)` | 空列表 → null。在视图 y 坐标 `vy = y - offsetY` 下找第一个 `vy < line.top + line.height` 的行（若 `vy < lines.first().top` 取第 0 行；若超出末行底取最后一行）。若 `x <= line.left` 则 `idx=0`；若 `x >= line.left + paint.measureText(line.text)` 则 `idx=line.text.length`；否则用逐字累计宽度找边界：`w = FloatArray(text.length)`，`paint.getTextWidths(text, w)`，逐字前进累加（若某字 `w[i] <= 0f` 用 `paint.measureText(text, i, i + 1)` 兜底），当 `x - line.left < 累计宽 + 当前字宽/2` 时取 `i`（即光标在该字左侧），否则继续到末尾取 `len`。最后做代理对保护：`if (idx > 0 && idx < text.length && Character.isHighSurrogate(text[idx-1]) && Character.isLowSurrogate(text[idx])) idx--`。返回 `(line.rowIndex, idx)`（要求调用方构造列表时满足 `line.rowIndex == listIndex`）。 |
| `initialRange(lines, row, charIdx)` | 越界行 → 调用方忽略（若 `lines` 为空返回 `SelRange(0,0,0,0)`）。`t = lines[row].text`，若 `t.isEmpty()` 返回同行 0,0 空 range；令 `c = charIdx.coerceIn(0, t.length - 1)`（`charIdx == t.length` 时取末字符），若 `c` 落在 low surrogate 上（`c > 0 && isHighSurrogate(t[c-1]) && isLowSurrogate(t[c])`）则 `c--`。判定 `cp = t.codePointAt(c)` 的字符类型：① CJK（同 `AgentLoop` 码段：`0x3000..0x303F`、`0x3400..0x4DBF`、`0x4E00..0x9FFF`、`0xF900..0xFAFF`、`0xFF00..0xFFEF`）：向左右扩展到非 CJK 边界，左右各最多扩 `CJK_WORD_RADIUS` 个码点（步进用 `offsetByCodePoints`）；② `Character.isLetterOrDigit(cp) || cp == '_'.code`：向两侧扩展连续字母数字/`_` 段；③ 其它（标点/空白）：只选该完整码点 `[startChar, endChar)`。返回闭开区间。 |
| `adjust(range, anchorRow, anchorChar, focusRow, focusChar)` | 由固定端 `(anchorRow, anchorChar)` 与焦点 `(focusRow, focusChar)` 比较生成区间：若 `(focusRow < anchorRow) || (focusRow == anchorRow && focusChar < anchorChar)` 则 `SelRange(focusRow, focusChar, anchorRow, anchorChar)`，否则 `SelRange(anchorRow, anchorChar, focusRow, focusChar)`；`startChar`/`endChar` 做 `coerceAtLeast(0)`。拖拽起点手柄时调用方传 `anchor = 当前选区终点`、`focus = 新手柄点`；拖拽终点手柄时 `anchor = 当前选区起点`、`focus = 新手柄点`。 |
| `highlightRects(lines, range, paint, offsetY = 0f)` | 若 `lines.isEmpty() || range.startRow > range.endRow` 返回 `emptyList()`。遍历 `row in range.startRow..range.endRow`（夹到 `lines.indices`）：该行 `s = if (row == range.startRow) range.startChar else 0`、`e = if (row == range.endRow) range.endChar else line.text.length`；`s/e` 夹紧到 `0..text.length` 且 `e > s` 才生成：`left = line.left + paint.measureText(line.text, 0, s)`，`right = line.left + paint.measureText(line.text, 0, e)`，`top = (line.top).toFloat() + offsetY`，`bottom = (line.top + line.height).toFloat() + offsetY`；`right - left < 0.5f` 跳过。只在选区变更时调用，结果缓存在 View 的 `selRects` 字段。 |
| `extractText(lines, range, maxCodePoints = MAX_QUOTE_CHARS)` | 逐行取 `line.text.substring(s, e)`（`s/e` 同上夹紧）；相邻选中行之间：若上一选中行 `isParagraphEnd` 为 true 则拼 `"\n"`，否则直接拼（同段内排版折行不插空格，符合中文排版）；最终 `.trim()`；若结果码点数 `codePointCount(0, length) > maxCodePoints`，按 `offsetByCodePoints(0, maxCodePoints)` 截断（不加省略号），绝不留孤立 surrogate。 |
| `isVisible(lines, range, viewTop, viewBottom, offsetY = 0f)` | 直接用行 `top/height` 与 `offsetY` 判定（不创建临时 Paint）：首选中行底 `top + offsetY + height > viewTop` 且末选中行顶 `top + offsetY < viewBottom` 即返回 true（`startRow` 越界或 `range.isEmpty()` 时返回 false）。 |

### 2.4 两个阅读 View 的选区接入与行映射（`ReaderScreen.kt`）

- **缓存字段与回调（两 View 各自实现，不建公共基类以最小 diff）**：
  - 共同公开/内部字段：`var selRange: SelRange? = null`、`var selLines: List<SelLine> = emptyList()`、`var selectionColor: Int = context.color(T.color.highlight)`、`var handleColor: Int = context.color(T.color.accent)`（`ReaderScreen` 初始化与 `applyReaderTheme()` 时写入 `readerColor(...)`）；`var selRects: List<SelRect> = emptyList()`（缓存高亮矩形，内部 `recomputeSelRects()` 更新）；内部 `private val selPaint = Paint(Paint.ANTI_ALIAS_FLAG)`、`private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG)`。
  - 回调（由 `ReaderScreen` 在 `init` 赋值）：`var onSelChanged: ((SelRange?, List<SelRect>, Boolean) -> Unit)? = null`（参数：新选区、已算好的高亮矩形、是否正在拖动中 `dragging`；`dragging=false` 且选区非空时 `ReaderScreen` 定位显示 `selActionBar`，`dragging=true` 时隐藏操作条；`selRange==null` 时 GONE）。
  - 手柄状态：`internal var dragEdge: Boolean? = null`（`true`=拖起点手柄，`false`=拖终点手柄，`null`=未拖手柄）、`internal var suppressOriginalTap: Boolean = false`（长按已选中或取消选区时吞掉本次 `UP` 的原有点击）、`internal var longPressConsumedGesture: Boolean = false`（本次手势由长按创建了选区，松手保留选区而非当「取消 tap」清掉）。
  - `SelLine` 缓存构建：
    - 分页 `ReaderPageView`：`setPage(pg)` 内先 `clearSelection()` 再构建 `selLines`：遍历 `pg?.items ?: emptyList()`，`y = paddingTop`，`idx = 0`；遇 `RdItem.Line` 记录 `(text, srcOff, y)`，`y += lineHeight`；遇 `RdItem.Pic` 只 `y += item.height`（不产生 `SelLine`）。`isParagraphEnd` 判定：若紧挨着的下一项在原 `pg.items` 中不是 `Line`（即是 `Pic` 或已到末尾）→ true；否则若 `next.srcOff > cur.srcOff + cur.text.length` → true；否则 false。`ReaderPageView` 不依赖外部 `lastBlocks`。
    - 滚动 `ReaderScrollView`：`setFlow(flow, anchorOff)` 内先 `clearSelection()` 再构建 `selLines`：遍历 `flow.items` 收集 `RdFlowItem.Line`（若紧挨着的下一项在 `flow.items` 原下标里不是 `Line`（即 `Pic` 或末尾）→ true；否则 `next.srcOff > it.srcOff + it.srcLen` → true，否则 false）。`offsetY()` 公开 `internal fun offsetY(): Float = (paddingTop - top).toFloat()`（分页 `offsetY()` 恒返回 `0f`，两 View 统一接口名）。
  - `onDraw` 绘制顺序（先画高亮 → 原有正文/图片 → 最后画手柄）：
    - `ReaderPageView`：`onDraw` 非动画分支（`drawPage(canvas, pg, true)`）内，画正文/图片循环之前若 `recordHits && selRects.isNotEmpty()`，用 `selPaint.color = selectionColor` 遍历 `selRects` 画 `canvas.drawRect(r.left, r.top, r.right, r.bottom, selPaint)`；手柄在 `onDraw` 末尾（`turnPage == null || turnP == 0f` 时）画。翻页动画分支 `drawTurn` 不画高亮和手柄（翻页开始已由 `ReaderScreen` 清选区）。
    - `ReaderScrollView`：`onDraw` 在 `canvas.save(); clipRect(...)` 后、`canvas.translate(...)` **之前**画高亮（`selRects` 已含 `offsetY` 视图坐标，直接画在视图坐标）；手柄在 `canvas.restore()` 之后按同一视图坐标画。
    - 手柄圆心：起点圆心 `(selRects.first().left, selRects.first().bottom + dp(T.space.xs))`，终点圆心 `(selRects.last().right, selRects.last().bottom + dp(T.space.xs))`，半径 `dp(T.space.m) / 2f`，`handlePaint.color = handleColor` 实心画圆；`selRange == null` 或 `selRects.isEmpty()` 时不画。
- **手势接入（在 `onTouchEvent` 原有 `when` 之前插入选区优先分支，剩余未拦截事件才落入原逻辑）**：
  - 辅助 `GestureDetector` 只用于触发长按回调，不吞原滚动/翻页事件流：字段 `private val selDetector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() { override fun onDown(e: MotionEvent) = true; override fun onLongPress(e: MotionEvent) { onSelLongPress(e.x, e.y) } })`。
  - `internal fun selectAt(x: Float, y: Float): Boolean`（`ReaderPageView` 与 `ReaderScrollView` 各一个）：
    - 检查图片矩形是否包含 `(x, y)`（分页查当前 `imageHits`、滚动查 `hits`）：是 → 返回 false。
    - `val p = paint ?: return false`；`val r = ReaderSelection.hitTest(selLines, x, y, p, offsetY()) ?: return false`；`val range = ReaderSelection.initialRange(selLines, r.first, r.second)`；若 `range.isEmpty()` 或 `ReaderSelection.extractText(selLines, range).isEmpty()` → `clearSelection()` 返回 false。
    - `selRange = range; recomputeSelRects(); invalidate()`；返回 true。
  - `recomputeSelRects()`：`val r = selRange; selRects = if (r == null || paint == null) emptyList() else ReaderSelection.highlightRects(selLines, r, paint!!, offsetY())`。
  - 私有 `onSelLongPress(x, y)`：`if (selectAt(x, y)) { suppressOriginalTap = true; longPressConsumedGesture = true; dragEdge = false; onSelChanged?.invoke(selRange, selRects, false) }`（`ReaderScreen` 回调里若 `controlsOn` 收起控制栏并显示 `selActionBar`）。
  - `onTouchEvent(event)` 选区优先分支（放在 `when (event.actionMasked)` 之前）：
    - `ACTION_DOWN`：先 `selDetector.onTouchEvent(event)`；若 `selRange != null`：算两柄圆心判 `touchR = dp(T.size.touch) / 2f` 热区，命中者设 `dragEdge`（两热区重叠取距圆心更近者），`dragging = false`、`longPressConsumedGesture = false`；若 `pageView` 有 `anim` 翻页动画则取消归零，回调 `onSelChanged(selRange, selRects, true)`，返回 `true`；未命中手柄 → `suppressOriginalTap = true`、`longPressConsumedGesture = false`（保留 `selDetector` 继续监听本次手势，若用户改在另一处长按会触发 `onSelLongPress` 替换新选区），返回 `true`。
    - `ACTION_MOVE`：喂 `selDetector.onTouchEvent(event)`；若 `dragEdge != null` 或 `selRange != null && suppressOriginalTap`：`hitTest` 当前坐标得 `(hitRow, hitChar)`（null 则忽略本次 move），更新选区（`dragEdge == true` 拖起点用 `adjust(cur, cur.endRow, cur.endChar, hitRow, hitChar)`；否则拖终点/长按滑动用 `adjust(cur, cur.startRow, cur.startChar, hitRow, hitChar)`），`recomputeSelRects()`、`invalidate()`、回调 `onSelChanged(selRange, selRects, true)`，返回 `true`。
    - `ACTION_UP`：喂 `selDetector.onTouchEvent(event)`（`onLongPress` 已在 UP 前触发过，UP 不重复触发）；若 `dragEdge != null`：清 `dragEdge = null`、`suppressOriginalTap = false`、`recycleVel()`；若选区无效（null/empty/extract 空白）→ `clearSelection()` 回调 `onSelChanged(null, emptyList(), false)`，否则 `recomputeSelRects()` 回调 `onSelChanged(selRange, selRects, false)`，返回 `true`。若 `suppressOriginalTap`：清 `suppressOriginalTap = false`；若 `longPressConsumedGesture` 为 true（本次是长按刚产生选区）→ 只清该标记并回调 `onSelChanged(selRange, selRects, false)` 保留选区显示操作条；若为 false（普通 tap 点外部）→ `clearSelection()` 并回调 `onSelChanged(null, emptyList(), false)`；`recycleVel()`，返回 `true`。
    - `ACTION_CANCEL`：喂 `selDetector`；若 `dragEdge != null || suppressOriginalTap` → 清 `dragEdge = null; suppressOriginalTap = false; longPressConsumedGesture = false`、回调 `onSelChanged(selRange, selRects, false)`，落入原 CANCEL 收尾。
    - 以上分支都未拦截的事件（无选区正常点击/翻页/滚动）继续走原有 `when (event.actionMasked)` 代码一字不改。
  - `clearSelection()` 公开函数：`selRange = null; selRects = emptyList(); dragEdge = null; suppressOriginalTap = false; longPressConsumedGesture = false; invalidate()`。
- **选区失效清单（统一走 `ReaderScreen.clearTextSelection()`：调 `pageView.clearSelection()`、`scrollView.clearSelection()`、把 `selActionBar.visibility = GONE`）**，必须在以下位置调用：
  - `refreshPage()`（每次换页/重排调用 `setPage` 时；`setReaderMode` 不调 `refreshPage`，所以切主题不清选区）
  - `loadChapter(...)` 开头（含跨段加载）、`showCached(...)`、`applyFormat(...)`、`applyStyle(...)`、`cycleFont()`、`onSizeChanged(...)`（在重排前调用）
  - `close()`、`onDetachedFromWindow()`、`openToc()`、`openSettings()`、`openImage(name)` 打开看图前。
  - 滚动模式在 `onScrollChanged()` 中追加：若 `format == FORMAT_SCROLL && scrollView.selRange != null` 且 `!ReaderSelection.isVisible(scrollView.selLines, scrollView.selRange!!, scrollView.paddingTop.toFloat(), (scrollView.height - scrollView.paddingBottom).toFloat(), scrollView.offsetY())` → `clearTextSelection()`；若选区仍可见，更新 `scrollView.selRects = ReaderSelection.highlightRects(scrollView.selLines, scrollView.selRange!!, textPaint, scrollView.offsetY())` 并 `scrollView.invalidate()`。

### 2.5 浮动框状态与上下文组装（新增 `ui/ReaderAskState.kt`，纯 Kotlin）

> `ReaderAskState.kt` 保持纯 Kotlin 状态机，**不 import `AgentMarkdown` 或任何 `android.view.*` 类**；`AgentMarkdown` 的调用全部集中在 `ReaderScreen.kt` 的浮动框视图层（最少接缝、纯状态可脱离 Android 单测）。

``kotlin
package com.orangefish.lilcount.ui

enum class ReaderAskMode { QA, HISTORY }

data class SelectionQuote(
    val bookId: String,
    val bookTitle: String,
    val chapterIndex: Int,
    val chapterTitle: String,
    val text: String,
    val anchorTop: Float
) {
    fun contextBlock(question: String): String = buildString {
        append("【阅读选区】\n书名：《").append(bookTitle).append("》\n章节：").append(chapterTitle)
        append("\n选中原文：\n").append(text).append("\n【问题】\n").append(question)
    }
    fun shortSnippet(maxCodePoints: Int = 80): String
}

data class ReaderAskTurn(
    val runId: String,
    val question: String,
    val quoteText: String,
    val answer: StringBuilder = StringBuilder(),
    var streaming: Boolean = false,
    var status: String = ""
) {
    var error: String? = null
}

class ReaderAskState {
    var mode: ReaderAskMode = ReaderAskMode.QA
    var sessionId: String? = null
    var activeRunId: String? = null
    val turns = ArrayList<ReaderAskTurn>()
    var errorText: String? = null

    fun beginRun(runId: String, question: String, quoteText: String): Boolean
    fun appendDelta(runId: String, delta: String): Boolean
    fun onToolStatus(runId: String): Boolean
    fun finish(runId: String, stop: String, error: String?): Boolean
    fun loadPairs(sessionId: String, pairs: List<Pair<String, String>>)
    fun resetForNewSession()
}

internal fun pairHistoryMessages(json: String): List<Pair<String, String>>
``

精确规则：
- `shortSnippet`：`text.replace(Regex("\\s+"), " ").trim()`，码点数超过 `maxCodePoints` 时截前 `maxCodePoints` 码点 + `"…"`，否则原样。
- `beginRun`：`activeRunId != null` → false；否则 `activeRunId = runId`、`turns.add(ReaderAskTurn(runId, question, quoteText, streaming = true, status = "思考中…"))`、`mode = ReaderAskMode.QA`、`errorText = null`、返回 true。
- `appendDelta`：`runId != activeRunId` → false；找 `turns` 中 `runId` 对应 turn（`lastOrNull { it.runId == runId }`）追加 `delta`；若 `delta` 非空则 `status = ""`；返回 true。
- `onToolStatus`：`runId != activeRunId` → false；若该 turn `answer` 为空则 `status = "正在查书…"`，返回 true。
- `finish`：`runId != activeRunId` → false；`activeRunId = null`；turn.streaming = false；状态映射：`"done"` → `status = ""`；`"cancelled"` → `"已停止"`；`"timeout"` → `"这次没等到回答"`；`"truncated"` → `"回答被截断了"`；`"limit"` → `"这一轮工具调用太多了"`；其它或 `!error.isNullOrBlank()` → `error?.takeIf { it.isNotBlank() } ?: "回答没完成"`（若 answer 为空且 `error` 非空同时把 `errorText` 设为 `error`，避免空气泡无解释）。返回 true。
- `loadPairs(sessionId, pairs)`：`activeRunId != null` 时不执行；`this.sessionId = sessionId`、`turns.clear()`，把每个 `(q, a)` 生成 `ReaderAskTurn(runId = "", question = q, quoteText = "", streaming = false, status = "")` 且 `answer.append(a)`，加入 `turns`；`mode = QA`、`errorText = null`。
- `resetForNewSession()`：`sessionId = null`、`turns.clear()`、`errorText = null`、`mode = ReaderAskMode.QA`（`activeRunId != null` 时调用方禁止调用）。
- `pairHistoryMessages(json)`：解析 `JSONObject(json).optJSONArray("messages")`，按顺序遍历：遇 `role=="user"` 若已有待配对 `pendingQ` 先把 `(pendingQ, "")` 加入结果，再更新 `pendingQ = content`；遇 `role=="assistant"` 且 `pendingQ != null` → 把 `(pendingQ, content)` 加入结果并清 `pendingQ`；`role=="tool"` 或其它角色跳过（工具输出不进入历史气泡，与主页面防注入口径一致）；遍历结束若 `pendingQ != null` 追加 `(pendingQ, "")`。异常返回空列表。

### 2.6 Agent 工作区、存储、运行时与回调隔离契约

#### A. `SessionStore` 与 `AgentServices`（`agent/SessionStore.kt`、`AgentServices.kt`、`AgentServicesImpl.kt`）

- `SessionStore`：
  - `fun start(runId: String, at: Long, sessionId: String = "legacy", workspace: String = WS_DEFAULT)` → `INSERT OR REPLACE INTO agent_run (id, started_at, session_id, workspace) VALUES (?,?,?,?)`，`workspace` 经 `normWorkspace` 归一。
  - `fun sessions(limit: Int, offset: Int, workspace: String = WS_DEFAULT): String`：在原聚合 SQL 外层加 `WHERE r.workspace=?`（子查询 `first_user` 关联 `r2.session_id=r.session_id` 并加 `AND r2.workspace=r.workspace`），`total` 子查询同样加 `WHERE r.workspace=?`；绑定参数顺序为 `[ws, lim, off]`，`total` 参数为 `[ws]`。返回 JSON 字段形状与基线 `SessionStore.sessions` 完全一致。
  - 新增 `fun workspaces(): List<String>`：执行 `SELECT workspace FROM agent_run WHERE workspace != 'default' GROUP BY workspace ORDER BY MAX(started_at) DESC`，逐行经 `normWorkspace` 校验（保证为合法 `book:*` 或 `default`）返回去重列表；`ds == null` 返回 `emptyList()`。
  - 新增 `fun workspaceOfSession(sessionId: String): String?`：`SELECT workspace FROM agent_run WHERE session_id=? ORDER BY started_at DESC LIMIT 1`，有行返回 `normWorkspace(it)`，无行返回 `null`（供 `AgentPrefs.openSession` 反查归属）。
  - `recent(limit, sessionId)` 不改（`session_id` 全局唯一已天然隔离）。
- `AgentServices` 仅新增 4 个带默认实现的方法（既有测试桩不实现也能编译）：
  ``kotlin
  fun sessionStart(runId: String, at: Long, sessionId: String?, workspace: String) =
      sessionStart(runId, at, sessionId)
  fun historySessions(limit: Int, offset: Int, workspace: String): String =
      historySessions(limit, offset)
  fun workspaces(): List<String> = emptyList()
  fun workspaceOfSession(sessionId: String): String? = null
  ``
  `AgentServicesImpl` 覆盖这 4 个方法分别转调 `session.start(..., normWorkspace(workspace))`、`session.sessions(..., normWorkspace(workspace))`、`session.workspaces()`、`session.workspaceOfSession(sessionId)`。既有 2 参 `sessionStart` / 2 参 `historySessions` 签名与默认行为不变。

#### B. `AgentPrefs` 双通道槽位（`agent/AgentPrefs.kt`）

- **设计要点**：槽位按「运行通道」而非「工作区」划分，固定只有 `SLOT_MAIN`、`SLOT_READER` 两个槽位，每槽持有自己的 `Cur` 与当前所属 `workspace`。切书只改阅读槽位的 `workspace` 字段，槽位数恒定（O(1) 内存）。
- 私有结构：`private class Slot(var cur: Cur?, var workspace: String)`；`private val slots = HashMap<String, Slot>()`（惰性 put，所有读写统一在既有 `synchronized(lock)` 内，含 `isDraft`）。
- 方法签名（全部带默认参 `slot: String = SLOT_MAIN`，`AgentScreen` 既有无参调用源码零改动；只保留带默认参的单函数，删掉旧无参重载以防 JVM 签名冲突）：
  ``kotlin
  private fun normSlot(slot: String): String = if (slot == SLOT_READER) SLOT_READER else SLOT_MAIN
  fun session(slot: String = SLOT_MAIN): SessionState
  fun currentSessionId(slot: String = SLOT_MAIN): String
  fun isDraft(slot: String = SLOT_MAIN): Boolean
  fun workspaceOf(slot: String = SLOT_MAIN): String
  fun setWorkspace(workspace: String, slot: String = SLOT_READER): SessionState
  fun newSession(slot: String = SLOT_MAIN): SessionState
  fun commitDraft(slot: String = SLOT_MAIN): SessionState
  fun openSession(sessionId: String, slot: String = SLOT_MAIN): SessionState
  fun resetSession(slot: String? = null)
  ``
- **精确语义**：
  - `setWorkspace(workspace, slot)`：`ws = normWorkspace(workspace)`；若该槽现有 `workspace == ws` **直接返回 `session(slot)` 不清草稿**（关键：同一本书重复打开卡片或提交问题时不把已选好的会话重置掉！）；否则把该槽设为 `Slot(null, ws)` 并返回 `session(slot)` 新建的 fresh 草稿（纯内存，不写库）。
  - `session(slot)`：逻辑与 R1 原 `cur` 等价（槽位 `cur == null` 或 `profileId` 与当前 `activeProfile().id` 不一致时建 `fresh` 草稿放入该槽，不动其 `workspace`；`normSession` 归一）。`isDraft(slot)` 在 `synchronized(lock)` 内返回 `slots[normSlot(slot)]?.cur?.draft != false`。
  - `newSession(slot)`：保持该槽当前 `workspace` 不变，建 fresh 草稿（`draft = true`）放入该槽并返回。
  - `commitDraft(slot)`：按 R1 原逻辑处理 draft/profile 变化与 `putOverrides(s)`；**加一条保护**：只在 `workspaceOf(slot) == WS_DEFAULT` 时调 `store.putSession(s)` 写 `agent_session(id=1)` 单行镜像，书工作区会话不写该镜像（避免主聊天镜像指针被书会话顶掉）。
  - `openSession(sessionId, slot)`：先查 `val ws = store.workspaceOfSession(sessionId)`：
    - 若 `ws != null`（已有 run 的真实会话）：目标工作区 = `ws`；恢复该 `sessionId` 的 model/effort override 为 `s`，该槽设为 `Slot(Cur(s, false), ws)`；**仅当 `ws == WS_DEFAULT` 时** `store.putSession(s)`。因此主页面历史打开书会话后 `main` 槽 `workspace` 自动变为该书的 `book:<bookId>`，后续 `commitDraft(SLOT_MAIN)` 落库归属不变。
    - 若 `ws == null`（库里还没有 run）：在该槽当前 `workspace` 下按原 `openSession` 恢复 override 建草稿态/非 draft 态返回（保持该槽 workspace 不变）。
  - `resetSession(slot: String? = null)`：`slot == null` 清空 `slots` 全表（兼容原无参 `resetSession()`），非 null 只移除对应槽位。
- 会话 override 方法（`sessionModel` / `sessionEffort` / `effectiveModel` / `effectiveEffort` / `setSessionModel` / `setSessionEffort` / `clearSessionOverrides`）**签名不改**：内部 `session()` / `currentSessionId()` 走 `SLOT_MAIN` 默认槽；阅读 `AgentLoop` 调 `prefs.effectiveModel(sess.sessionId)` 时因 `sessionId` 是阅读会话 id（≠ 主聊天当前 sessionId）会读该 `sessionId` 在 `pref` 表的 override 键（没有 override 则回落 profile 默认模型与强度），正确且无需改签名。
#### C. `AgentLoop` 独立实例与上下文注入（`agent/AgentLoop.kt`）

**核心设计（Q7=B：独立实例，而不是单实例内按 run 分流）**：`AgentLoop` 类保持「单实例单 run（`current != null` → `E_BUSY`）」不变，`AgentWiring` 固定持有**两个 `AgentLoop` 实例**实现跨通道真并行：`mainLoop`（原字段 `loop`）与 `readerLoop`。

- 构造函数末尾加第 5 个带默认值参数（既有 `AgentLoop(prefs, svc, http, sink)` 4 参构造与全部既有单测源码 100% 兼容）：
  ``kotlin
  internal class AgentLoop(
      private val prefs: AgentPrefs,
      private val svc: AgentServices,
      private val http: AgentHttp,
      private val sink: AgentSink,
      private val slot: String = SLOT_MAIN
  )
  ``
  每个实例的事件**本来就全部只发给自己的 `this.sink`**（`emitDelta`、`done`、`emitDegraded`、`pushCards` 的 `confirm`），因此 `AgentLoop` 内部**不需要任何按 workspace 分流的 `out(run)` 函数**：
  - `mainLoop` 的 `sink` 是原 `sink`（`MainActivity.AgentSinkProxy`）。
  - `readerLoop` 的 `sink` 是 `AgentWiring.ReaderLoopSink`：它的 `delta/done/degraded` 只进阅读监听器，它的 `confirm` 只进原生全局 `ConfirmCenter`（见 §D）。天然物理隔离，零污染 WebView 与 `AgentScreen`。
- 并发安全底层事实（已核对源码，worker 不得改坏）：
  - `streamOnce` 与 `compact` 里 `Provider.of(prefs.provider())` 每次调用都新建 `ProviderChat` / `ProviderResponses` / `ProviderAnthropic` 实例，分片缓冲 `byIndex` / `argBuf` 等全是实例字段，两实例并发 `provider.reset()` 互不干扰。
  - 每个 `AgentLoop` 实例持有各自的 `tools = ToolRunner(...)`（`calls` 计数独立，各算各的每轮 12 次上限）与无状态 `ctxb`；`AgentHttp` 只有 `userAgent` 字段，每次 `open` 新建连接，线程安全。
- `Run` 与 `send`：
  - `Run` 字段末尾加 `val workspace: String = WS_DEFAULT, val contextBlock: String = ""`。
  - `runId` 前缀区分通道防同毫秒主键冲突：`val prefix = if (slot == SLOT_READER) "rr" else "r"`，id = `prefix + System.currentTimeMillis() + "-" + (++seq)`（主聊天 `r...`、阅读 `rr...`；`rr` 前缀同时供 `MainActivity.onConfirmResult` 识别来源是否阅读 run）。
  - `send` 保留 1 参并委托 2 参（slot 来自构造参数，不需要调用方传 workspace）：
    ``kotlin
    fun send(text: String): String = send(text, "")
    fun send(text: String, contextBlock: String): String
    ``
    校验顺序严格：`current != null` → `E_BUSY`（**只拦本实例/本通道自身**；主聊天自己连续发的 `E_BUSY` 由主聊天原有 toast 处理，阅读实例内 UI busy 已禁按钮）；`!prefs.configured()` → `E_SYNTAX`；`MAX_INPUT = 8000` 截断、trim 非空校验原样保留；全过后 `val sess = prefs.commitDraft(slot)`、`val ws = prefs.workspaceOf(slot)`，构造 `Run(..., sessionId = sess.sessionId, workspace = ws, contextBlock = contextBlock)` 并启动线程。两个 loop 之间**永远不会**给对方返回 `E_BUSY`。
- `execute` 内上下文与落库：
  - `svc.sessionStart(run.id, startedAt, run.sessionId, run.workspace)`（4 参默认实现兜底测试桩）。
  - `svc.appendMessage(run.id, "user", run.input, null, startedAt)`：**只落用户问题本身**。
  - 请求文本拼装：`val isReader = slot == SLOT_READER`（以构造 `slot` 判定而非单看字符串是否非空，防误传）。`isReader` 为 true 时跳过 `UserCmd.parse/expand` 与 `@` mention（`citationBlock = ""`），`requestText = if (run.contextBlock.isBlank()) run.input else run.contextBlock`；`!isReader` 时 `UserCmd` 与 `@` mention 逻辑与基线逐行一致。
  - 其后既有 `val turns = ArrayList(ctxb.history(40, run.sessionId))` 与 `turns[lastUser] = turns[lastUser].copy(text = requestText)` 不变：最后一条 user 发给模型时是带引用的 `requestText`，而 `agent_msg` 与后续历史里存的都是干净的 `run.input`，不重复膨胀上下文。
- `cancel(runId)` 不变：只取消本实例 `current` 中 id 匹配的 run；`busy()` 返回本实例是否 busy。
#### D. `AgentWiring` 阅读通道与事件/确认卡隔离（`agent/AgentWiring.kt`）

- 新增字段：
  - `private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())`
  - `private val readerListeners = java.util.concurrent.CopyOnWriteArrayList<ReaderAskListener>()`
  - `@Volatile private var readerConfirmHandler: java.util.function.Consumer<String>? = null`
  - `private val readerLoop = AgentLoop(prefs, svc, http, ReaderLoopSink(), SLOT_READER)`（原 `private val loop = AgentLoop(prefs, svc, http, sink)` 保持字段名 `loop` 不动即 `mainLoop`，既有 `send/cancel` 委托不变）。
- 内部 `private inner class ReaderLoopSink : AgentSink`（`delta/done/degraded` 绝不转发给外部 `sink`）：
  - `delta(json)`：若 `Looper.myLooper() == Looper.getMainLooper()` 直接遍历 `readerListeners.toTypedArray()` 调 `onReaderDelta(json)`，否则 `mainHandler.post { ... }`。
  - `done(json)` / `degraded(json)`：同理派给 `onReaderDone` / `onReaderDegraded`。
  - `confirm(json)` → `readerConfirmHandler?.accept(json)`（直投全局原生 `ConfirmCenter`；**不调外部 `sink.confirm`**，所以绝不触发 `MainActivity.handleAgentConfirm` 里的 `postJs("__agentConfirm", ...)` 污染底层 WebView DOM）。若 handler 为 null（如纯单测未注册）安静跳过不崩（卡已在 `CardRegistry` 内，`pendingCardsJson` 仍可查）。
- 同文件顶层声明 `interface ReaderAskListener` 与公开方法：
  ``kotlin
  interface ReaderAskListener {
      fun onReaderDelta(json: String)
      fun onReaderDone(json: String)
      fun onReaderDegraded(json: String)
  }
  // AgentWiring 成员：
  fun setReaderConfirmHandler(cb: java.util.function.Consumer<String>?) { readerConfirmHandler = cb }
  fun addReaderListener(l: ReaderAskListener) { readerListeners.addIfAbsent(l) }
  fun removeReaderListener(l: ReaderAskListener) { readerListeners.remove(l) }
  fun isReaderRunning(): Boolean = readerLoop.busy()
  fun sendReader(text: String, contextBlock: String, bookId: String? = null): String {
      if (!bookId.isNullOrBlank()) prefs.setWorkspace(bookWorkspace(bookId), SLOT_READER)
      return readerLoop.send(text, contextBlock)
  }
  fun cancelReader(runId: String): String = readerLoop.cancel(runId)
  fun historyFor(sessionId: String, limit: Int): String = try {
      svc.recentMessages(if (limit <= 0) 40 else limit, sessionId)
  } catch (_: Exception) { "{\"messages\":[]}" }
  fun historySessions(limit: Int, offset: Int, workspace: String = WS_DEFAULT): String = try {
      svc.historySessions(limit, offset, normWorkspace(workspace))
  } catch (_: Exception) { "{\"sessions\":[],\"total\":0}" }
  fun historyWorkspaces(): String
  ``
  - `sendReader` 的 `prefs.setWorkspace(bookWorkspace(bookId), SLOT_READER)` 在同书重复调用时不重置已选会话（由 `setWorkspace` 同 ws 幂等保证）。
  - 浮动框停止生成调 `w.cancelReader(runId)`（内部 `readerLoop.cancel(runId)`）；主聊天原有 `AgentWiring.cancel` / `wiring.send` 保持只走 `loop`（主聊天通道）不变。
  - `historyWorkspaces()` 返回 `{"workspaces":["default","book:<id>",...]}`（第一个固定 `"default"`，其后为 `svc.workspaces()` 过滤出的 `book:*`），供主页面历史弹层画文件夹胶囊；书名由 `AgentScreen` 用 `prefs.bookRefs()` 解析。原 `historySessions(limit, offset)` 合并为带默认第三参 `WS_DEFAULT` 的单函数。

#### E. 主聊天 `AgentScreen` 的隔离与文件夹 UI 改动（点名范围）+ `MainActivity` wiring

- **流式事件零改动天然隔离**：`readerLoop` 的 `delta/done/degraded` 只发 `ReaderLoopSink` → 只进 `ReaderAskListener`，物理上不经过 `MainActivity.AgentSinkProxy`，因此既不会 `postJs` 到底层 WebView，也不会调 `agentScreen.onAgentDelta/Done/Degraded`。主聊天事件只走原 `sink`，也进不了 `ReaderLoopSink`。所以 **`AgentScreen.onAgentDelta/onAgentDone/onAgentDegraded` 与 `submitText`/`dispatchQueueSend`/`promptQueueInterrupt` 全部 0 行改动**（不需要 JSON `workspace` 过滤或跨通道 `E_BUSY` 分支）。
- `AgentScreen.kt` **只改以下历史弹层位置**（§8.1 同步列入白名单，不碰 `addAssistant` / `AgentMarkdown` / `updateLiveBubble` / 发送与队列逻辑）：
  1. 字段新增：`private var historyWorkspace: String = WS_DEFAULT` 与 `private var historyWorkspaces: List<String> = listOf(WS_DEFAULT)`。
  2. `openHistorySheet()`：`historyItems = emptyList()` 之后加：`historyWorkspace = prefs.text("agent.history.workspace", WS_DEFAULT)`。
  3. `renderHistoryList()`：在 `host.removeAllViews()` 之后、遍历 `historyItems` 之前，先加一个 `HorizontalScrollView`（`tag = "agent-history-folder-bar"`），内含横向 `LinearLayout`：先画 `WS_DEFAULT` 胶囊 `默认工作区`，再画 `historyWorkspaces.filter { it != WS_DEFAULT }` 的 `<书名> 工作区` 胶囊（若当前 `historyWorkspace` 不在 `historyWorkspaces` 里则临时补入列表尾部展示不崩）。每个胶囊 `TextView` `tag = "agent-history-folder-item"`、`contentDescription = <文件夹文案>`，选中态底色 `T.color.surface2` + 描边 `T.color.line` + 文字 `T.color.accent`，未选中透明底 + `T.color.ink2`。点击胶囊：
     `historyWorkspace = ws; prefs.put(JSONObject().put("agent.history.workspace", ws)); historyItems = emptyList(); historyTotal = 0; historyOffset = 0; loadHistorySessions(reset = true)`。
     无效持久化回退：当后台返回的书工作区集合里不再包含当前持久化选中的书工作区时（如该书工作区会话被清空），主线程回调里把 `historyWorkspace` 回退为 `WS_DEFAULT` 并重拉默认工作区列表。
  4. `loadHistorySessions(reset)`：① 把 `wiring.historySessions(HISTORY_PAGE, offset)` 改为 `wiring.historySessions(HISTORY_PAGE, offset, normWorkspace(historyWorkspace))`；② 同一后台线程顺带拉一次 `wiring.historyWorkspaces()` 解析为 `List<String>`，在 `main.post` 回调里赋给 `historyWorkspaces` 后再调 `renderHistoryList()`（`loadHistorySessions` 只在打开弹层/点胶囊/加载更多时调用，无自旋）。
  5. 新增私有 helper `private fun historyWsTitle(ws: String): String`（`WS_DEFAULT` → `"默认工作区"`；`book:<id>` → `prefs.bookRefs().firstOrNull { it.id == id }?.title?.let { "$it 工作区" } ?: "已删书籍 工作区"`）。
  6. 会话行点击处（`prefs.openSession(sessionId)`）：改为 `prefs.openSession(sessionId, SLOT_MAIN)`（自动归属该会话真实 workspace）。
  7. `newConversation()`：`val s = prefs.newSession()` 之前加 1 行 `prefs.setWorkspace(WS_DEFAULT, SLOT_MAIN)`（「+ 新对话」固定建在默认工作区）。`state.applySession` 等其余行不动。
- `ReaderScreen` 与 `MainActivity.java` wiring：
  - `ReaderScreen` 不加构造参数，新增 `private var askWiring: AgentWiring? = null` 与 `fun setAgentWiring(w: AgentWiring) { askWiring = w }`。
  - `MainActivity.java` 改动严格限 3 处（总新增 ≤ 14 行）：
    1. `mountNativeOverlays` 中 `readerScreen = new ReaderScreen(...)` 赋值后加 1 行：`readerScreen.setAgentWiring(agent);`。
    2. `mountConfirmCenter(...)` 末尾加 1 行（Java lambda）：`if (agent != null) agent.setReaderConfirmHandler(json -> { if (confirmCenter != null) confirmCenter.onCard(json); });`（`ConfirmCenter.onCard` 内部已自带主线程切换，后台线程可安全直调）。
    3. `onConfirmResult(...)` 中避免阅读确认卡污染主聊天系统消息：在 `onConfirmResult` 开头加 `boolean fromReader = card.getRunId() != null && card.getRunId().startsWith("rr");`，新增私有辅助 `private void addMsgUnlessReader(boolean fromReader, String msg) { if (!fromReader) addSystemMessage(msg); }`，把 `onConfirmResult` 内的 `addSystemMessage(...)` 调用改为 `addMsgUnlessReader(fromReader, ...)`；`postJs("__agentMirror", ...)`、`toastRoot`、`sidebar.onContentChanged()`、`ledgerScreen.reload()` 等数据刷新与 toast 逻辑**全部保持原样**。

#### F. 并发风险与对策（Q7=B 必审项）

| 风险维度 | 场景与上限 | 对策（已内建或本 spec 明确） |
|---|---|---|
| **同模型 key 并发限流（429）** | 同一 key 同时跑 `mainLoop` + `readerLoop` 两条流，RPM/TPM 翻倍易撞 429 | 固定最多 2 个 `AgentLoop` 实例、实例内单 run，**并发流硬上限 = 2**（不按书新建实例）。429 沿用 `streamOnce` 既有分支：**429 不自动重试**，记录 `agent.lastRateLimitedAt` 并以 `stop="degraded"` 返回「请求太频繁（HTTP 429）…」；主聊天在聊天区显示错误，阅读在浮动框内联显示保留部分回答与降级提示，用户手动稍后重试 |
| **并发花费与 token** | 两条流同时跑，单位时间费用与 token 速率翻倍；85% 压缩各自触发 | 单流 `maxTokens`、单轮最多 12 次工具调用（各实例独立 `ToolRunner.calls`）、总超时 `readMs*3` 不变；阅读选区原文 ≤1200 码点且**只注入当轮最后一条 user turn 不落历史**，多轮追问不会重复叠加引用块 |
| **同时写数据（账本 / 记忆 / 方案）** | 主聊天与阅读问答同时要求记账、记记忆或改方案 | `ledger propose` / `memory propose` / `proposal propose` 只进共享的 `CardRegistry` **内存确认卡**（`synchronized(this)` 加锁，全局 `MAX_PENDING = 3` 两通道共用，第 4 张给模型返回 `E_TOOMANY`），**不直接写业务库**。真实写库只在用户点确认卡 `confirmResolve` 时执行；`ConfirmCenter` 一次只展示一张且提交期间按钮 `submitting` 防连点，把两边写意图串行化由用户逐张确认 |
| **SQLite 写并发** | 两流同时写 `agent_run` / `agent_msg` / `pref` | 全部走 `DataStore.withDb`（`synchronized(lock)` 单连接串行）与 `dataApply`（同一把锁），无双写连接死锁或 `database is locked`；`agent_run.id` 用 `r`/`rr` 前缀绝不撞主键，`agent_msg` 按各自 `run_id` 隔离，`ctxb.history` 按各自 `session_id` 读（不同工作区 sessionId 不同）；`agent_session(id=1)` 只允许 `WS_DEFAULT` 会话写 |
| **确认卡归属与遮挡** | 阅读在 `ReaderScreen` 上层弹工具确认卡，会不会被盖住或串进 WebView / 主聊天？ | 阅读确认卡走 `setReaderConfirmHandler` → `confirmCenter.onCard` 全局弹层（`confirmCenterLayer` 在 `readerScreen` 之上），带 `cardId` 全局去重与 `runId`；不进 `postJs` 故 WebView 无脏 DOM；确认后只 toast + 刷新数据，`onConfirmResult` 跳过 `addSystemMessage` 不往主聊天塞消息 |

---
## 3. 交互与状态

### 3.1 阅读器选区状态机

| 当前状态 | 触发事件 | 下一状态 / 行为 |
|---|---|---|
| `Idle`（无选区） | 在文字行上长按（非图片区） | 取消惯性/翻页拖动；`selectAt` 算 `initialRange` → `Selected`；若 `controlsOn` 收起控制栏；画高亮与双手柄，显示唯一 `问 AI` 操作条 |
| `Idle` | 长按图片 / 空白 padding | 保持 `Idle`，不弹任何系统菜单 |
| `Selected` | 按住起点/终点手柄拖动 | 进入 `Dragging`：隐藏操作条，实时更新 `selRange` 与缓存 `selRects`；可跨行/跨段（同页或当前已加载 segment 内），允许反向越过另一端自动交换 |
| `Selected` | 长按触发后手指未松直接滑 | 同拖终点手柄扩展选区，`UP` 后回 `Selected` 并显示操作条 |
| `Dragging` | `ACTION_UP` / `ACTION_CANCEL` | `UP`：若 `isEmpty` 或提取文本 trim 为空 → 回 `Idle`，否则回 `Selected` 显示操作条；`CANCEL`：回非拖动状态保留有效选区并显示操作条 |
| `Selected` | 点手柄热区外的正文 | 清空选区与操作条回 `Idle`，吞掉本次 tap（不翻页、不开图、不切控制栏） |
| `Selected` | 点操作条 `问 AI` | 提取 `SelectionQuote`（`extractText` ≤1200 码点 + 首行高亮矩形 `top` 作 `anchorTop`），`clearTextSelection()`（正文高亮与手柄消失）→ 打开 `askCard` 并聚焦 `input` 弹软键盘 |
| `Selected` | 翻页 / 切章 / 跨段 `loadChapter` / 切格式 / 切翻页风格 / 改字号 / 尺寸变化重排 / 打开目录或设置或看图 | `clearTextSelection()` 回 `Idle` |
| `Selected` | 阅读器切白天/夜晚主题（`setReaderMode`） | **不清选区**，更新 `selectionColor` / `handleColor` 并重绘；若浮动框开着同步刷新浮动框配色 |

### 3.2 浮动框交互规则（单一实例，关闭即销毁）

1. **会话归属与「继续上次 / 新会话」选择（一本书一个工作区 `book:<bookId>`）**：
   - 卡片内存字段 `private var choiceMade: Boolean = false`（每次新建 `askCard` 时重置为 `false`）与 `private var recentSessionId: String? = null`。打开 `askCard` 时固定 `val ws = bookWorkspace(bookId)`：
     - 同步调 `w.prefs.setWorkspace(ws, SLOT_READER)`（同书重复打开不重置草稿/已选会话；跨书或首次自动切 fresh 草稿），随后读 `val sid = w.prefs.currentSessionId(SLOT_READER)`：若非草稿（`!w.prefs.isDraft(SLOT_READER)`）且 `askState.turns.isEmpty()`，后台拉 `w.historyFor(sid, 60)` 回主线程经 `pairHistoryMessages` 后若 `askState.turns` 仍为空且 `!choiceMade` 则 `askState.loadPairs(sid, pairs)` 恢复展示（预选展示「上次会话」内容；若用户随后改点「新会话」则按下面规则立即清空切换，不会卡住）。
     - 后台线程查 `w.historySessions(1, 0, ws)`（`total` = 本书工作区会话数，`sessions[0]` 为最近会话），回主线程（校验卡片仍打开且代数未过期）：
       - **没有旧会话**（`total == 0`）：`sessionChoiceBar.visibility = View.GONE`，不显示选择条，直接保留输入与引用卡；点 `提问` 正常创建本书工作区第一个会话。
       - **有旧会话**（`total > 0`）：把 `sessions[0].sessionId` 存入 `recentSessionId`；若 `!choiceMade` 则 `sessionChoiceBar.visibility = View.VISIBLE`（否则保持 `GONE`）。
   - 选择条两个按钮动作：
     - `继续上次`（`tag="reader-ask-continue"`）：`choiceMade = true`、`sessionChoiceBar.visibility = View.GONE`；取 `recentSessionId`（为 null 时后台重查 `historySessions(1, 0, ws)` 取首条），后台拉 `w.historyFor(targetSid, 60)` → 主线程 `w.prefs.openSession(targetSid, SLOT_READER)`、`askState.loadPairs(targetSid, pairHistoryMessages(raw))`、重建 `threadBox`（`AgentMarkdown.bind` 历史回答）并滚到底。顶部 `quoteCard` **不变**，仍是本次长按选中的原文供继续追问。
     - `新会话`（`tag="reader-ask-fresh"`）：`choiceMade = true`、`sessionChoiceBar.visibility = View.GONE`，`w.prefs.setWorkspace(ws, SLOT_READER)`（同书幂等）后 `w.prefs.newSession(SLOT_READER)`、`askState.resetForNewSession()`、清空重建 `threadBox`（空列表）保留输入框焦点与顶部本次选区引用卡。
     - **不点按钮直接提问**：点 `提问` 时若 `!choiceMade` 且 `recentSessionId` 非空（本书有旧会话），先 `w.prefs.openSession(recentSessionId!!, SLOT_READER)` 把阅读槽位切到最近会话并设 `askState.sessionId = recentSessionId`，同时 `choiceMade = true`、`sessionChoiceBar.visibility = GONE`，随后**不中断地继续执行本次提问 `q` 的发送**（不丢输入；新问答追加在该会话末尾）。若 `recentSessionId == null`（首查尚未回来就极快提交）则按当前 `prefs` 草稿直接发送，归属仍是本书工作区 `ws`（新会话也在本书工作区）。
2. **输入与提交**：
   - `input` 监听 `TextWatcher` 调 `refreshAskButtons()`：`busy = askState.activeRunId != null`；`submitBtn.isEnabled = !busy && input.text.toString().trim().isNotEmpty()`；`submitBtn.alpha = if (submitBtn.isEnabled) 1f else 0.45f`；`submitBtn.text = if (busy) "思考中…" else "提问"`；`cancelBtn.text = if (busy) "停止" else "取消"`。
   - 点 `提问`（仅 enabled 时响应）：
     - `val q = input.text.toString().trim()`；空则忽略。
     - `w == null` → `askState.errorText = "智能体还没准备好，稍后再试"`，渲染错误行。
     - `!w.prefs.configured()` → `askState.errorText = "请先到智能体页设置里填模型 key"`，不发送。
     - `val raw = w.sendReader(q, quote.contextBlock(q), quote.bookId)`：
       - `raw.startsWith("ERROR")`：`E_BUSY` → `askState.errorText = "上一轮还没结束"`（仅阅读通道自身未结束兜底）；`E_SYNTAX` 或含 `还没配好模型` → 用上面的未配置提示 `请先到智能体页设置里填模型 key`；否则取首行去 `ERROR ...:` 前缀后的可读信息。**保留 `input` 文本不变**、不调 `beginRun`。
       - 成功取 `runId`（非空）→ `askState.beginRun(runId, q, quote.text)`；`askState.sessionId = w.prefs.currentSessionId(SLOT_READER)`；`choiceMade = true`；`sessionChoiceBar.visibility = View.GONE`；`input.setText("")`、隐藏软键盘、重建 `threadBox` 视图并滚到底。
3. **流式渲染**：
   - `askCard` 打开期间向 `w` 注册 `ReaderAskListener`（卡片持有 listener 对象引用，关闭时必须 `w.removeReaderListener(listener)`）；收到 `onReaderDelta`：解析 `kind`，`"text"` → 若 `askState.appendDelta(runId, text)` 返回 true 则只更新当前 run 对应的 `aiBubble` 与 `statusLine`（**绝不**对整个 `threadBox` `removeAllViews()`）：令 `aiBubble.visibility = VISIBLE`，调 `AgentMarkdown.bindLive(context, aiBubble, turn.answer.toString(), finalFrame = false, nowMs = android.os.SystemClock.uptimeMillis(), onLinkClick = { url -> showReaderLinkSheet(url) })` 做带节流的流式渲染（节流窗口内返回 false 不重绘是 M1 正常行为，不手动重复触发），同时更新 `statusLine`（`turn.status` 空则隐藏）；`"tool"` → 若 `askState.onToolStatus(runId)` 为 true 只更新状态行文字为 `正在查书…`（**绝不**把工具名、参数或工具返回正文写入 `turn.answer` / `aiBubble`）；`"usage"` 带 note 忽略保持安静。
   - **AI 回答绑定规则（`AgentMarkdown`）**：每轮 `aiBubble` 容器直接在 `threadBox` 中按子 View 下标定位（每轮固定占 3 个槽位：`userBubble` / `aiBubble` / `statusLine`，第 `i` 轮对应 `threadBox.getChildAt(3*i + 1)`，**无需额外 Map 内存**）。新建一轮（`beginRun` 重建 `threadBox`）或从历史恢复（`loadPairs` 后重建 `threadBox`）时，对每个 `answer.isNotEmpty()` 的 turn 调 `AgentMarkdown.bind(context, aiBubble, turn.answer.toString(), streaming = turn.streaming, onLinkClick = { url -> showReaderLinkSheet(url) })`；`answer` 为空则 `aiBubble.visibility = GONE`、不调用 `bind`。
   - `onReaderDegraded`：若 `runId` 匹配 `activeRunId` → `askState.errorText = "网络或模型暂时不可用，已保留部分回答"`（若已有 answer 文本则只显示状态不覆盖正文）。
   - `onReaderDone`：`askState.finish(runId, stop, error)` 返回 true 时，对该轮 `aiBubble` 调 `AgentMarkdown.bindLive(context, aiBubble, turn.answer.toString(), finalFrame = true, nowMs = android.os.SystemClock.uptimeMillis(), onLinkClick = { url -> showReaderLinkSheet(url) })`（终帧必重绘，收敛流式未闭合预览态）；随后更新该轮 `statusLine`、调 `refreshAskButtons()`、渲染 `errorText`。
4. **取消 / 停止 / 关闭**：
   - 非 busy 点 `取消`（`tag="reader-ask-cancel"`）：`closeAskCard()`（移除 listener、`removeView(askCard)`、隐藏软键盘、`askCard = null`；`askState` 随卡片销毁；数据库已落库的问答历史保留）。
   - busy 点 `停止`：调 `w.cancelReader(askState.activeRunId ?: "")`，卡片保持打开，等 `done(stop="cancelled")` 恢复按钮与状态。
   - 右上 `×` / 系统返回键（未开 `linkSheet` 时）：busy 则先 `w.cancelReader(askState.activeRunId ?: "")`，随后 `closeAskCard()`（`closeAskCard()` 内统一先 `linkSheet?.dismiss(immediate = true); linkSheet = null` 再移除 `askCard`）。

5. **链接点击与确认（与 M1 §3.3 / §4 完全一致口径）**：
   - `AgentMarkdown` 内部只对 `AgentMarkdown.isSafeLink(url) == true`（trim 后忽略大小写为 `http` / `https`）的链接生成可点 `ClickableSpan`；其它 scheme（`javascript:`、`file:`、`content:`、`intent:`、`tel:` 等）不可点、不回调 `onLinkClick`。
   - `ReaderScreen` 新增私有方法 `private fun showReaderLinkSheet(url: String)`（作为 `AgentMarkdown.bind` / `bindLive` 的 `onLinkClick`）与私有字段 `private var linkSheet: BottomSheet? = null`：
     - 入口先 `if (!AgentMarkdown.isSafeLink(url)) return`（双保险白名单校验）与 `if (linkSheet?.isOpen == true) return`（防连点叠弹层）。
     - 结构与文案与 M1 spec §4 逐项一致：标题 `打开外部链接`；`content`（`LinearLayout` VERTICAL）依次放：① 主机名 `TextView`（`Uri.parse(url).host.orEmpty().ifBlank { url }`，`T.font.caption` + `readerColor(T.color.ink2)`）；② 完整 URL `TextView`（`url` 原样，`T.font.caption` + `readerColor(T.color.accent)`，`setTextIsSelectable(true)`，上间距 `dp(T.space.xs)`）；③ 按钮行（上间距 `dp(T.space.m)`，左 `取消` 点击 `dismiss()`、右 `打开链接` `marginStart = dp(T.space.s)`，按钮圆角 `dp(T.radius.chip)`、底色 `readerColor(T.color.surface2)`、文字 `readerColor(T.color.accent)`、`minHeight = dp(T.size.touch)`）。
     - 构造 `BottomSheet(this, "打开外部链接", content, colorOf = { readerColor(it) }) { linkSheet = null }`，赋给 `linkSheet` 后 `.show()`。
     - 点「打开链接」：`if (AgentMarkdown.isSafeLink(url)) { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url))) }.onFailure { Toast.show(this, "无法打开链接") } }`，随后 `linkSheet?.dismiss(); linkSheet = null`（只传该 URL 给系统浏览器，不发应用内网络请求、不预取 URL、不附带阅读上下文）。
6. **阅读工作区历史面板**：
   - 点顶部 `历史`：`askState.activeRunId != null` → `askState.errorText = "先停止这一轮"` 渲染错误行、不切面板；否则 `askState.mode = HISTORY`、`choiceMade = true`、`sessionChoiceBar.visibility = GONE`，`qaPanel.visibility = GONE`、`historyPanel.visibility = VISIBLE`、`footerRow.visibility = GONE`，后台线程拉 `w.historySessions(20, 0, bookWorkspace(bookId))`（**只查当前这本书工作区**，卡片代数 `askCardGen` 校验防过期回写），回主线程渲染列表。
   - 列表每行（`tag="reader-ask-history-item"`）显示标题 + `<historyTime> · <count> 条`；点整行 → 后台拉 `w.historyFor(sid, 60)` → 主线程 `w.prefs.openSession(sid, SLOT_READER)`、`askState.loadPairs(sid, pairHistoryMessages(raw))`（`turns` 整体替换为该会话问答）、切回 `QA` 模式显示（`quote` 引用卡仍保留本次选区原文供继续追问；新输入的问题追加到刚切到的该会话，归属本书工作区）并滚到底。
   - `新提问`：`w.prefs.setWorkspace(bookWorkspace(bookId), SLOT_READER)`（同书幂等）后 `w.prefs.newSession(SLOT_READER)`、`askState.resetForNewSession()`、切回 `QA` 模式显示空对话与输入框（新草稿落库时 `workspace` 仍是本书 `book:<bookId>`）。
   - `返回`：`askState.mode = QA`、切回 `qaPanel` 并恢复 `footerRow`。
   - 分页与空态：`total > items.size` 时底部显示 `加载更多` 文本行（点击后台拉下一页 offset=`items.size` 按 `sessionId` 去重追加）；加载中该行文字 `正在加载…` 且不可重复点；`total == 0 && !loading` 显示 `还没有阅读问答`。
---

## 4. 文案（定稿）

| 位置 | 文案 |
|---|---|
| 选区操作条唯一按钮（`text` 与 `contentDescription`） | `问 AI` |
| 浮动框顶部标签 `tagChip` | `问 AI` |
| 顶部来源 `sourceLabel` | `<chapterTitle>`（`chapterTitle()` 既有函数返回） |
| 引用卡标题 | `《<bookTitle>》 · <chapterTitle>` |
| 引用卡摘要 | `quote.shortSnippet(80)`（空白压成单空格，超 80 码点截断 + `…`，`maxLines = 2`） |
| 输入框 `hint` | `就选中内容提问…` |
| 左下按钮（非生成 / 生成中） | `取消` / `停止`（`contentDescription` 分别为 `取消` / `停止生成`） |
| 右下主按钮（可点 / 禁用 / 生成中） | `提问` / `提问` / `思考中…`（`contentDescription` 恒为 `提问`） |
| 右上关闭按钮 | `×`（`contentDescription = "关闭问答框"`） |
| 顶部历史按钮 | `历史`（`contentDescription = "阅读问答历史"`） |
| 流式初始状态行 | `思考中…` |
| 工具调用状态行 | `正在查书…` |
| 结束状态行 | `已停止` / `这次没等到回答` / `回答被截断了` / `这一轮工具调用太多了` / `回答没完成` |
| 阅读通道自身上一轮未结束内联错误（兜底） | `上一轮还没结束` |
| 书内会话选择条提示 / 按钮 | 提示 `本书已有阅读问答`；按钮 `继续上次`（`tag="reader-ask-continue"`） / `新会话`（`tag="reader-ask-fresh"`） |
| 主页面历史文件夹胶囊文案 | 默认：`默认工作区`；书工作区：`<书名> 工作区`（如 `夜航西飞 工作区`；书已删除且查不到书名时 `已删书籍 工作区`） |
| 书工作区历史空列表提示 | 复用既有历史空态文案（不为空列表另造一套） |
| 未配置模型内联提示 | `请先到智能体页设置里填模型 key` |
| `askWiring == null` 提交内联提示 | `智能体还没准备好，稍后再试` |
| 降级提示（阅读浮动框内） | `网络或模型暂时不可用，已保留部分回答` |
| 历史面板生成中点 `历史` | `先停止这一轮` |
| 历史面板按钮 | `新提问` / `返回` / `加载更多` / `正在加载…` |
| 阅读历史空态 | `还没有阅读问答` |
| 阅读历史行副标题 | `<historyTime> · <count> 条` |
| 阅读内链接确认弹层标题 | `打开外部链接`（与 M1 §4 一致） |
| 阅读内链接确认弹层按钮 / toast | `取消` / `打开链接` / 无浏览器可处理时 toast `无法打开链接`（与 M1 §4 一致） |

- 会话标题沿用既有 `sessionTitle`（首条 user 消息 → trim 压空白 → ≤30 字原样、>30 字前 30 字 + `…`），不改规则。
- 不出现「批注」「添加批注」「高亮」「复制」「全选」「分享」字样，不放快捷键提示。

---

## 5. 视觉（只引用既有 token，零新增色值）

> 阅读器内所有 token 均经 `readerColor(T.color.*)` 取当前阅读模式的配色表（阅读白天 = `values-night` paper 表，阅读夜晚 = `values` ink 表），与 app 全局墨黑/纸白解耦。尺寸值一律用 `context.dp(T.space.*)` / `context.dp(T.radius.*)` / `context.dp(T.size.*)` 或本节明确给出的尺寸常量（如手柄圆心间距），不新增颜色、圆角、字体或间距 token。

| 部位 | 视觉规格（只用既有 token） |
|---|---|
| 选区高亮 | `Paint` 填充 `readerColor(T.color.highlight)`（ink 下半透明白，paper 下半透黑），按 `selRects` 画矩形，画在文字下层 |
| 手柄圆点 | 实心圆，填充 `readerColor(T.color.accent)`，半径 `dp(T.space.m) / 2f`（6dp，直径 12dp）；圆心位于首行选区左缘 / 末行选区右缘正下方 `bottom + dp(T.space.xs)`；触摸热区 44dp × 44dp（`T.size.touch`） |
| `selActionBar`（唯一 `TextView`「问 AI」） | 背景 `rounded(readerColor(T.color.surface), dp(T.radius.pill).toFloat())` + `setStroke(context.hairline(), readerColor(T.color.line))`；文字 `T.font.caption` + `readerColor(T.color.ink)`；`gravity = CENTER`；`minHeight = dp(T.size.touch)`（44dp）、左右 padding `dp(T.space.l)`、上下 padding `dp(T.space.s)`；与选区间距 `T.space.s`；`elevation = dp(T.space.s)` |
| `askCard` 卡片外框 | 背景 `rounded(readerColor(T.color.surface2), dp(T.radius.sheet).toFloat())`（ink `#141414` / paper `#ECECEC` 圆角卡片底），圆角 8dp（`T.radius.sheet`），`setStroke(context.hairline(), readerColor(T.color.line))`；内边距 `dp(T.space.m)`（12dp）；`elevation = dp(T.space.s)` |
| `tagChip` | `T.font.micro` + `readerColor(T.color.ink2)`，背景 `T.color.surface3` 圆角 `T.radius.chip`（4dp），左右 padding `T.space.s`、上下 `T.space.xs` |
| `sourceLabel` | `T.font.micro` + `readerColor(T.color.ink3)`，左 margin `T.space.s`（8dp），`weight = 1f` 单行 `ellipsize = END` |
| `历史` 按钮 | `T.font.caption` + `readerColor(T.color.accent)`，`minHeight = dp(T.size.touch)`，左右 padding `T.space.s`，透明背景，`gravity = CENTER` |
| `×` 关闭按钮 | `T.font.title` + `readerColor(T.color.ink2)`，固定 `dp(T.size.touch)` × `dp(T.size.touch)`，`gravity = CENTER` |
| `sessionChoiceBar` | 透明背景，纵向 padding `T.space.xs`；提示文字 `T.font.micro` + `readerColor(T.color.ink3)`；按钮行上 margin `T.space.xs`：`继续上次` 用 `T.font.caption` + `readerColor(T.color.ink)` 背景 `rounded(readerColor(T.color.surface), dp(T.radius.pill).toFloat())` 左右 padding `T.space.m` `minHeight = dp(T.size.touch)`；`新会话` 用 `T.font.caption` + `readerColor(T.color.onAccent)` 背景 `accent` 圆角 `pill` 左右 padding `T.space.m` `minHeight = dp(T.size.touch)` 左 margin `T.space.s` | 背景 `T.color.surface` 圆角 `T.radius.card`（6dp），padding `T.space.s`（8dp），上 margin `T.space.xs`（4dp）；`quoteTitle` 用 `T.font.micro` + `T.color.ink2`；`quoteSnippet` 用 `T.font.caption` + `T.color.ink3`（上 margin `T.space.xs`） |
| `input` 输入框 | 背景 `T.color.surface` 圆角 `T.radius.card`（paper 下纯白、ink 下深底）；`minLines = 2`、`maxLines = 4`、`gravity = Gravity.TOP or Gravity.START`、`inputType = TYPE_CLASS_TEXT or TYPE_TEXT_FLAG_MULTI_LINE`；文字 `T.font.body` + `T.color.ink`，hint `T.color.ink3`；padding `T.space.m`（12dp）；上 margin `T.space.s`（8dp）；垂直滚动条 `isVerticalScrollBarEnabled = true` |
| 用户气泡 `userBubble` | `T.font.caption` + `readerColor(T.color.ink)`，背景 `T.color.surface` 圆角 `T.radius.card`，padding `T.space.s`，外层包一个 `FrameLayout`（宽 MATCH_PARENT）让气泡 `gravity = END` 右对齐，上 margin `T.space.s` |
| AI 回答容器 `aiBubble` | `LinearLayout(VERTICAL)`，`tag="reader-ask-ai-msg"`，宽 `MATCH_PARENT`、高 `WRAP_CONTENT`，上 margin `T.space.s`，无额外气泡底；内部块级 View 与行内 span 样式全部由 M1 `AgentMarkdown` 按 M1 spec §5 生成 |
| `statusLine` / `errorText` | `statusLine`：`T.font.micro` + `readerColor(T.color.ink3)`；`errorText`：`T.font.caption` + `readerColor(T.color.accent)`，上 margin `T.space.xs`；空文本时 `GONE` |
| 历史行 | 容器垂直 LinearLayout，padding 纵向 `T.space.s`、横向 `T.space.xs`，`minHeight = dp(T.size.touch)`；标题 `T.font.body` + `T.color.ink`（单行省略），副标题 `T.font.micro` + `T.color.ink3` |
| `取消` / `停止` | 透明背景纯文字按钮：`T.font.body` + `readerColor(T.color.ink2)`，`minHeight = dp(T.size.touch)`，左右 padding `T.space.m`，`gravity = CENTER` |
| `提问` 主按钮 | `T.font.caption` + `readerColor(T.color.onAccent)`，背景 `rounded(readerColor(T.color.accent), dp(T.radius.pill).toFloat())`，左右 padding `T.space.l`（16dp）、上下 `T.space.s`（8dp），`minHeight = dp(T.size.touch)`，`gravity = CENTER`；禁用态 `alpha = 0.45f`、启用 `1f` |
| `新提问` / `返回` / `加载更多` | `新提问`：`T.font.caption` + `readerColor(T.color.accent)`；`返回`：`T.font.caption` + `readerColor(T.color.ink2)`；`minHeight = dp(T.size.touch)`；`加载更多`：`T.font.caption` + `readerColor(T.color.accent)` 居中 |
| 主页面历史文件夹胶囊（`AgentScreen` 内，用 app 全局 token `c.color(...)` 不经 `readerColor`） | `T.font.caption`，未选中透明底 + `T.color.ink2`，选中 `T.color.surface2` 底 + `setStroke(c.hairline(), c.color(T.color.line))` + `T.color.accent`；圆角 `dp(T.radius.pill)`，左右 padding `T.space.m`、`minHeight = dp(T.size.touch)`，相邻间距 `marginEnd = dp(T.space.s)`；外层 `HorizontalScrollView` 关闭横向滚动条 | 卡片打开 `alpha 0f→1f` 时长 `T.motion.fast`（140ms），插值 `PathInterpolator(T.motion.ease.x1, T.motion.ease.y1, T.motion.ease.x2, T.motion.ease.y2)`；关闭立即移除（无拖尾）；`reducedMotion`（沿用 `context.reducedMotion()` 若存在，否则不查直接跑 140ms 也可——**统一用 `context.motionDuration(T.motion.fast)` 既有扩展**（`ReaderScrollView`/`ReaderPageView` 已在用 `context.motionDuration`），它会自动处理 reducedMotion）处理时长。选区与手柄无过渡动画、跟手刷新；turn 列表不做逐条入场动画 |

- **圆角说明**：`docs/agent/design-spec.md` 模板里的 `22/16` 是旧 WebView 示例；原生 S3 的 `T.radius` 现有值为 `xs=2 / chip=4 / card=6 / sheet=8 / pill=6`（`T.kt` 已核实），本 spec 严格只用 `T.radius.card / sheet / pill / chip`，不新增圆角 token。
- **`AgentMarkdown` 跨主题取色核对（最小接缝扩展）**：`AgentMarkdown` 是 M1 在 `AgentScreen`（app 全局主题）下实现的，内部取色大概率经 `context.color(T.color.*)`；在「app 墨黑 + 阅读白天」或「app 纸白 + 阅读夜晚」跨主题组合下，硬编码 app 配色会导致 Markdown 子 View 深浅撞色。S2 开工时 worker 先读 M1 已合并的 `AgentMarkdown.kt`：**优先检查 M1 是否已提供配色参数/接口**；若没有，则按 §8.1 允许的最小扩展给 `bind` / `bindLive` **末尾追加带默认值参数** `colorOf: (Int) -> Int = { context.color(it) }` 并内部统一用 `colorOf(T.color.*)` 取色（默认参保证 M1 `AgentScreen` 与 `AgentMarkdownTest` 调用点零改动、签名原参数部分不变）。`ReaderScreen` 调 `bind` / `bindLive` 时一律传 `{ readerColor(it) }`，保证 Markdown 块级 View 与阅读器黑白灰配色一致。除该默认参数外不得改 `AgentMarkdown` 任何既有函数签名。
- **对比度**：`ink / ink2 / ink3` 对 `bg / surface / surface2 / surface3` 以及 `onAccent` 对 `accent` 的对比度已由既有 `BwThemeTest` 保障；本特性不新增任何色值与自造透明度颜色。

---

## 6. 空态 / 异常 / 边缘

| 场景 | 处理 |
|---|---|
| 纯图片章 / 纯空白行 | `selLines` 为空，`hitTest` 返回 null，长按不出操作条；图片点击查看/重试原行为不变 |
| 段间空白与换行 | `SelLine` 只含已绘制文本行，段间是否插 `\n` 由 `isParagraphEnd` 决定，`extractText` 最终 trim，首尾无多余空白 |
| emoji / 代理对 | `hitTest` 夹紧避开 surrogate pair 中间；`extractText` 按 `offsetByCodePoints` 码点截断 1200，不产生半个 emoji |
| 选区只有空白 / 手柄重合 | `isEmpty()` 或 `extractText(...).isEmpty()` → 视为无有效选区，清掉手柄与操作条，不出现 `问 AI` |
| 超长选中原文 | 发给模型的 `quote.text` 已在提取时截到 1200 码点；引用卡只展示前 80 码点摘要，气泡只显示用户问题 |
| 跨页 / 跨章 / 跨 segment 尝试 | 手柄 `hitTest` 只在当前 `selLines` 列表内命中，结构上无法越出当前页 / 当前已加载 segment；翻页/切章/重排/滚出屏幕立即清选区 |
| 横竖屏旋转 / 窗口尺寸变化 | 先 `clearTextSelection()`；浮动框若开着则 `quote` 与对话内容保留，在 `onSizeChanged` 重算卡片宽度、最大高度与位置 |
| 浮动框打开时点卡片外区域 | 收起软键盘并吞掉触摸，浮动框不关闭、背后正文不翻页不误选中；只有 `取消` / `×` / 返回键关闭 |
| 软键盘遮挡 | `OnGlobalLayoutListener` 计算键盘高度，重算 `threadScroll` 高度上限与卡片 `topMargin`，确保输入框与底部按钮位于键盘上方；键盘隐藏后恢复锚点位置 |
| 模型未配置 / key 失效 / `askWiring == null` | 内联 `errorText` 显示对应提示，不发送、不落草稿、不跳页；用户在设置页配好后回来重开浮动框再点 `提问` 即可（`input` 在未发送前保留） |
| 主聊天与阅读同时提问（Q7=B） | 两边走各自 `AgentLoop` 实例**真正并行**，互不出跨通道 `E_BUSY`、互不拦截；runId 前缀独立（`r…` / `rr…`）、事件各走各的 sink、取消互不影响；同一浮动框内 busy 时提交按钮本就禁用 |
| 主聊天或阅读触发模型 429 限流 | 429 不自动重试，各自界面内联提示请求太频繁/降级原因并保留已出文本；另一通道的 run 不受影响继续跑 |
| 两边同时发起写数据工具 | 只生成共享 `CardRegistry` 确认卡（全局最多 3 张共享，满了给模型返回 `E_TOOMANY`）；用户在全局 `ConfirmCenter`（在阅读器之上）逐张确认后才串行写库；阅读卡确认后 toast 提示并刷新账本/侧边栏数据，不往主聊天塞系统消息、不写 WebView `__agentConfirm` |
| 主页面历史选过某书工作区后书被删 / 会话被清空 | 若该书工作区已无任何 run，`historyWorkspaces()` 不再返回它，下次打开主页面历史时持久化的 `agent.history.workspace` 不在有效列表中 → 自动回退 `WS_DEFAULT`；若书从书架删了但历史 run 还在，文件夹显示 `已删书籍 工作区` 仍可正常点开看历史 |
| 主页面从历史打开书会话继续聊 | `openSession(sid, SLOT_MAIN)` 自动把主聊天槽位 `workspace` 切为该书 `book:<id>`，继续发问的 run 归该书工作区；点「+ 新对话」显式 `setWorkspace(WS_DEFAULT, SLOT_MAIN)` 在默认工作区新建会话 |
| 书内浮动框点「取消」或 × 关闭再开 | 已落库的问答会话保留在本书工作区里（关书重开也不会从数据库消失）；未发送的草稿问题随卡片关闭丢弃（与取消语义一致），下次打开本书有旧会话仍可选「继续上次 / 新会话」 || 与 M1 代码基线先后 | M2 在 M1 合并后开工，基线必有 `AgentMarkdown.kt` 且 `MarkdownMini` 已删；M2 不碰 `addAssistant` / `MarkdownMini`，只在 §8.1 指定的 `AgentScreen` 函数内加过滤与 toast 分支，并仅在必要时给 `AgentMarkdown` 的 `bind`/`bindLive` 加末尾默认 `colorOf` 参数 |

---

## 7. 验收标准（可判定）

### 7.1 选区纯函数与 View 行为（测试 `ReaderAskSelectionTest.kt`）

- **A1 命中与代理对保护**：含中文、英文单词、emoji 的 `SelLine` 列表上，`hitTest` 对行左/行中/行右与行外纵向空隙返回正确 `(row, charIdx)`；emoji 代理对中间不返回半个字符下标；空列表返回 null。`initialRange` 对 CJK 向两侧扩展（上限 8 码点）、对英文数字整词选中、对标点只选单字符。
- **A2 手柄调整**：`adjust` 在右拖、跨行拖、反向越过固定端三种情况下返回 `start <= end` 的归一化区间；调用方按 `hitTest` 夹紧后行列不越界。
- **A3 高亮矩形与原文提取**：三行部分/整行/部分选区的 `highlightRects` 返回 3 个矩形且 `height == lineHeight`、宽度与 `paint.measureText` 对应；`extractText` 同段多行无多余换行、`isParagraphEnd=true` 行间插 `\n`；超长 emoji 文本截到指定码点数且无孤立 surrogate；全空白 trim 后为 `""`；`isVisible` 首尾均在视口为 true、任一滚出为 false（滚动 `offsetY` 参数同步生效）。
- **A4 分页长按、手柄与唯一按钮（Robolectric）**：构造假书 `ReaderScreen` 分页模式并 `show` 完成，调 `pageView.selectAt(x, y)`（或派发长按事件序列）并触发选中回调：
  - `pageView.selRange != null`，`selActionBar` 为 `VISIBLE`、`text == "问 AI"`、`contentDescription == "问 AI"`；
  - 遍历 `ReaderScreen` 视图树，带 `tag == "reader-sel-action"` 或 `contentDescription == "问 AI"` 的 View 总数恰为 1，且该 View 不是 `ViewGroup`（无子按钮）；
  - 模拟手柄 `ACTION_DOWN → MOVE → UP` 后 `selRange` 改变且操作条在松手后重新 `VISIBLE`。
- **A5 点「问 AI」进阅读页浮动框且不跳转**：触发 `selActionBar.performClick()` 后：操作条 `GONE`、`ReaderScreen` 内存在 `tag == "reader-ask-card"` 的子 View，含 hint 为 `就选中内容提问…` 的 `EditText` 与文字 `取消` / `提问` 的按钮；`ReaderScreen.isReaderOpen()` 保持 true，`onClosed` 回调计数为 0，正文 `pageView.selRange == null`。
- **A6 失效与不持久化**：选区激活后执行 `nextPage()`（或 `cycleFont()` / `close()` 后重开 `show`）→ `selRange == null`、操作条 `GONE`、重开无 `askCard`；选区存在时调 `setReaderMode` 切白天/夜晚选区保留且颜色变为新 `readerColor`；选中前后 `sqlite_master` 表清单不新增表、`pref` 表无高亮/选区内容键、`book_progress` 无新列。
- **A7 滚动模式可用**：设置 `scroll` 模式打开书，在 `scrollView` 上长按/`selectAt` 文字激活选区并显示 `问 AI`；滚动使选区不可见后选区自动清空。
- **A8 双主题配色**：在 app 墨黑与纸白两种 Configuration 下分别设阅读器 `day` / `night`，`pageView.selectionColor == r.readerColor(T.color.highlight)`、`handleColor == r.readerColor(T.color.accent)`，浮动框背景/输入框文字色等于 `readerColor(T.color.surface2 / ink)`；新增代码无 hex 色值。
- **A8b 阅读回答 Markdown 渲染（不残留原始符号、无折叠、无工具结果注入）**：驱动浮动框完成一轮回答绑定，喂入含 Markdown 的回答字符串 `"# 结论\n\n这是 **重点** 与 `code`，见 [站点](https://example.com/a)，另附 [坏链](javascript:alert(1))\n\n| 列A | 列B |\n|---|---|\n| 1 | 2 |\n\n" + "长文".repeat(700)`，完成后遍历 `aiBubble`（`tag == "reader-ask-ai-msg"`，必须是 `LinearLayout` 而非单个 `TextView`）视图树所有 `TextView` 的 `text` 拼接：
  - `aiBubble` 是 `ViewGroup` 且子 View 数 > 0；拼接文本不含 `"**"`、`"# 结论"`、`"---|"` 或 `"|---"` 表格分隔串（代码字面量内部字符除外）；
  - 拼接文本包含 `"结论"`、`"重点"`、`"列A"` 以及 1400 字正文的结尾部分（证明未折叠截断），且视图树中**不存在**文字以 `展开全文` 开头的按钮（证明未用 `renderCollapsedText`）；
  - 回答中含指向 `https://example.com/a` 的可点 `ClickableSpan`，而 `javascript:alert(1)` 不生成 `ClickableSpan`（白名单由 `isSafeLink` 把关）。

### 7.2 工作区隔离、迁移与运行时（测试 `ReaderWorkspaceTest.kt`）

- **A9 v6 → v7 迁移与幂等**：手工构造 v6 库（`migrateInTx` + `V2`…`V6`，`user_version=6`）插入 `'legacy'` 与 `'s_old1'` 两组 run/msg；`openStore` 后：
  - `Schema.USER_VERSION == 7`、`PRAGMA user_version == 7`；
  - 旧 run 全部 `workspace == 'default'`、`session_id` 不变、`agent_msg` 行数与 content 不变；
  - `s.sessions(20, 0, "default")` 的 `total == 2` 且含 `legacy` 与 `s_old1`；`s.sessions(20, 0, "reader")` 的 `total == 0`；
  - 事务内连跑两次 `Migration.migrateV7InTx` 后 `PRAGMA table_info(agent_run)`、索引列表、`agent_run`/`agent_msg` 行数与之前完全一致。
- **A10 `AgentPrefs` 双通道槽位与工作区归属（Q3 按书工作区）**：
  - 设 `wsA = bookWorkspace("b1")`（等于 `"book:b1"`）、`wsB = bookWorkspace("b2")`（等于 `"book:b2"`）：`normWorkspace("reader") == WS_DEFAULT`（非法值归默认）、`normWorkspace("book:b1") == "book:b1"`、`normWorkspace("book:") == WS_DEFAULT`、`bookWorkspace("") == WS_DEFAULT`。
  - 在 `SLOT_READER` 上 `setWorkspace(wsA, SLOT_READER)` 后提交一次 run（或直接 `prefs.commitDraft(SLOT_READER)` + `svc.sessionStart(rid1, now, dA, wsA)` 使会话有 run 记录）：`prefs.workspaceOf(SLOT_READER) == wsA`；同 ws 再次调 `setWorkspace(wsA, SLOT_READER)` **不重置**当前 `sessionId` 也不把非草稿改回草稿；切 `setWorkspace(wsB, SLOT_READER)` 后变成 fresh 草稿且 `sessionId != dA`，而 `prefs.currentSessionId(SLOT_MAIN)`（主聊天）完全不变。
  - 在书 A 工作区开新会话 `prefs.newSession(SLOT_READER)` 并落 run：`prefs.workspaceOf(SLOT_READER)` 仍为 `wsA`（新会话也在同一本书工作区文件夹里）；`bookWorkspace("b1")` 下现在有 2 个不同 `sessionId` 的会话，`s.sessions(20, 0, wsA)` `total == 2`。
  - **单行镜像保护**：书工作区会话 `commitDraft(SLOT_READER)` 后，`SELECT session_id FROM agent_session WHERE id=1` **不变成书会话 id**（保持 `WS_DEFAULT` 会话或原镜像）；默认工作区 `commitDraft(SLOT_MAIN)` 会正常更新 `id=1`。
- **A11 会话与工作区过滤、`openSession` 反查归属**：
  - 用 `SessionStore` / `AgentServices` 分别在 `WS_DEFAULT` 写会话 D1、D2，在 `wsA = bookWorkspace("b1")` 写会话 A1、A2，在 `wsB = bookWorkspace("b2")` 写会话 B1：
    - `s.sessions(20, 0, WS_DEFAULT)` 只含 D1、D2；`s.sessions(20, 0, wsA)` 恰含 A1、A2 且不含 D1/B1；`s.sessions(20, 0, wsB)` 只含 B1；分页 `limit/offset` 与 `total` 正确。
    - `prefs.openSession(a1Sid, SLOT_MAIN)`（从主聊天通道打开书 A 会话）后：`prefs.currentSessionId(SLOT_MAIN) == a1Sid` 且 `prefs.workspaceOf(SLOT_MAIN) == wsA`；随后 `prefs.commitDraft(SLOT_MAIN)` 或继续 `send` 时新 run 的 `workspace == wsA`（**归属仍是书 A 工作区，不被拉回 `default`**）；调用 `prefs.setWorkspace(WS_DEFAULT, SLOT_MAIN)` + `newSession(SLOT_MAIN)` 后新草稿归回 `WS_DEFAULT`。
    - `prefs.openSession(d1Sid, SLOT_READER)`（阅读槽打开默认区会话）后 `prefs.workspaceOf(SLOT_READER) == WS_DEFAULT`；再 `setWorkspace(wsA, SLOT_READER)` 回书 A。
    - `prefs.put(JSONObject().put("agent.history.workspace", wsB))` 后新建 `AgentPrefs(ctx, ds)`（或直接查 `prefs.text("agent.history.workspace", WS_DEFAULT)`）读回 `wsB` 证明持久化生效，且未删其它旧 `pref` 键。
- **A12 阅读上下文注入、落库分离与 `AgentLoop` 实例隔离**（本地 `ServerSocket` SSE 假服务 + 两个真实 `AgentLoop` 实例）：
  - 主聊天 loop `loopMain = AgentLoop(prefs, svc, http, mainSinkMock)` 与阅读 loop `loopReader = AgentLoop(prefs, svc, http, readerSinkMock, SLOT_READER)`（或走 `wiring` 的 `readerLoop`）：
  - `prefs.setWorkspace(wsA, SLOT_READER)` 后调 `loopReader.send("这段什么意思", ctxBlock)`（`ctxBlock` 含 `【阅读选区】`、书名、章节与选中原文；假服务返回带 `**重点**` 的 SSE 文本流）：
    - `agent_msg` 中该轮 user 消息 `content == "这段什么意思"`（不含 `【阅读选区】`）；`agent_run` 该行 `workspace == wsA` 且 `id` 以 `"rr"` 开头；
    - 假服务器收到的阅读请求 JSON 最后一条 user 消息含书名、章节、选中原文与 `这段什么意思`；下一轮同会话再问一句时请求体里第一轮 user 文本为干净问题（不含旧 `【阅读选区】` 引用块重复堆叠）；
    - `readerSinkMock` 收到 delta/done，`mainSinkMock` 收到 **0 次** 该 run 事件。
  - 默认 `loopMain.send("你好")`：落库 `agent_run.workspace == WS_DEFAULT` 且 id 不以 `"rr"` 开头，走 `mainSinkMock`，请求体不含 `【阅读选区】`。
- **A13 `AgentWiring` 事件隔离、监听器生命周期与取消隔离**：
  - `wiring.addReaderListener(l)` 后，阅读 run（`wiring.sendReader(q, ctx, "b1")`）的 delta/done 在主线程派发到 `l`（Robolectric 推进 main looper），`mainSink`（构造 `AgentWiring` 时传入的 mock sink）收到的该 run `delta/done/degraded` 次数为 0（验证 `app.js` 与 `AgentScreen` 不会被阅读事件触碰）；`removeReaderListener(l)` 后不再收到。
  - 主聊天 run（`wiring.send("主聊天问题")`）的 delta/done **0 次** 进入 `ReaderAskListener`（反向隔离断言）。
  - `wiring.cancelReader(readerRunId)` 只停阅读 run（主聊天 run 继续跑完收到 `done`）；主聊天 `wiring.cancel(mainRunId)` 只停主聊天 run（阅读 run 继续收到 `done`）。
  - `wiring.historySessions(20, 0, wsA)` 只返回书 A 会话；`wiring.historySessions(20, 0)` 默认只返回 `WS_DEFAULT` 会话。
- **A14 书内「继续上次 / 新会话」、引用卡与书内历史面板（Robolectric + 本地 SSE 假服务）**：
  - 在书 `"b1"` 先造一条已落库的历史会话（问句 `"旧问题"` 回答 `"旧回答"`，workspace = `bookWorkspace("b1")`）；在书 `"b2"` 造另一条会话（问句 `"另一本书的问题"`，workspace = `bookWorkspace("b2")`）。
  - 在书 `"b1"` 长按选中原文 A 打开浮动框（等待后台 `total>0` 回调落主线程）：
    - `sessionChoiceBar`（`tag="reader-ask-session-choice"`）为 `VISIBLE`，含文字 `继续上次` 与 `新会话` 两个按钮；顶部 `quoteSnippet` 含原文 A 片段。
    - 点 `继续上次`：`sessionChoiceBar` 变 `GONE`，`threadBox` 内出现 `"旧问题"` 与 `"旧回答"`，不含 `"另一本书的问题"`；`prefs.currentSessionId(SLOT_READER)` 等于该书最近会话 id 且 `prefs.workspaceOf(SLOT_READER) == bookWorkspace("b1")`。
    - 再输入新问题提交：该新 run 落库 `session_id` 等于刚继续的会话 id、`workspace == "book:b1"`（同一本书工作区同一旧会话继续聊）；点 `历史`（`tag="reader-ask-history"`）打开 `historyPanel`，`historySessions` 只查出本书会话（列表标题含 `"旧问题"`、**不含** `"另一本书的问题"`，也不含主聊天默认区会话标题）。
    - 点 `新提问`（或重新打开卡片点 `新会话` `tag="reader-ask-fresh"`）：`threadBox` turns 清空、输入框可输入；再点选区外或选另一段原文 B 打开提问，新 run 的 `session_id` 是新会话 id，但 `agent_run.workspace` **仍等于 `"book:b1"`**（同书新旧会话同一文件夹），且顶部 `quoteCard` 显示的是**当前本次选区原文 B** 而非上一段 A。
  - 切到书 `"b2"` 打开浮动框：点 `历史` 或检查列表只含 `"另一本书的问题"`、不含 `"旧问题"`；`book:"b2"` 若无旧会话（例如换一本从未问过的 `"b3"`）时 `sessionChoiceBar` 保持 `GONE`（无「继续上次」提示），直接显示空问答输入态。
- **A14b 流式 `bindLive` 终帧收敛、链接确认弹层与工具防注入**（Robolectric）：
  - 流式推送 `"**前半"`、`"后半**"` 后收到 `done`：终帧 `AgentMarkdown` 渲染文本完整含 `"前半后半"`，不残留成对 `**`。
  - 触发 `https://example.com/x` 链接点击回调：阅读页内新增标题为 `打开外部链接` 的 `BottomSheet`（含主机名 `example.com`、完整 URL、`取消` 与 `打开链接` 按钮），**此时尚未发出 `ACTION_VIEW` Intent**；点 `取消` 弹层关闭且未发 Intent、`askCard` 仍打开；再次点链接点 `打开链接` → 捕获 1 个 `Intent.ACTION_VIEW` 且 `data.toString() == "https://example.com/x"`，Intent 无书名/原文 extra；非白名单链接（`javascript:`）不弹窗不发 Intent。
  - 模拟 `"tool"` delta 携带伪造 Markdown/链接文本：`aiBubble` 渲染文本不含工具正文，正文未产出时 `statusLine` 为 `正在查书…`。
- **A15 并发口径 Q7=B（真并行、互不阻塞、确认卡归属与限流）**（本地可控慢 SSE `ServerSocket` + 真实 `AgentWiring` 或双 `AgentLoop`）：
  - **真并行不互拦**：先发起主聊天慢 SSE run（保持流式挂起、发 token 但不结束），再立即调 `wiring.sendReader("阅读问题", ctxBlock, "b1")`：返回值**不以 `ERROR` 开头**（不是 `E_BUSY`）而是正常 `runId` JSON；假服务器确认在收到第二个请求时第一个请求仍在流式进行（两请求并发在飞）；放开两个流各自完成后，`agent_run` 同时存在 `workspace='default'` 与 `workspace='book:b1'` 两行且 runId 不同、`stop` 各自独立完成，主聊天收到的 delta 只属于主聊天、阅读监听器收到的 delta 只属于阅读。
  - 反向也成立：先发起阅读慢 run 挂住，主聊天 `wiring.send("主聊天继续")` 同样正常返回 `runId` 不返回 `E_BUSY`；主聊天队列泵与 `AgentScreen.submitText` 无「阅读问答进行中」文案。
  - **确认卡归属（不进 WebView、进原生确认层）**：给 `wiring.setReaderConfirmHandler { json -> capturedCards.add(json); confirmCenterOrSpy(json) }` 注册 spy，驱动阅读 run 返回一次 `ledger propose` 工具调用（或直接测试 `ReaderLoopSink.confirm` 路径）：
    - 捕获到 1 张确认卡 JSON（含 `cardId` 与 `runId`，`runId` 以 `"rr"` 开头），而传给 `AgentWiring` 的外部 mock `sink.confirm` 收到 **0 次**（验证不经过 `MainActivity.AgentSinkProxy` 的 `postJs("__agentConfirm")`）；
    - 对阅读来源卡片模拟 `MainActivity` 确认完成回调分支（或直接断言 `card.getRunId().startsWith("rr")` 为 true 的过滤逻辑）：不调用 `addSystemMessage` 往主聊天 `state` 添加系统消息（断言主聊天 `state.messages` 无 `"已记下"` / `"没记账"` 新增项），同时账本/数据确认流程与 toast 逻辑不抛异常；`AgentScreen.onAgentDelta/onAgentDone` 全程未收到阅读 runId 的事件。
  - **同 key 限流与共享写卡上限**：两个 run 并发时假服务对阅读请求返回 HTTP 429：阅读 run 快速以 degraded/stop 结束并在浮动框内显示错误提示（不无限自动重试 429：假服务器对阅读请求计数 ≤ 1 次），而并发的主聊天 run 不受 429 影响正常跑完；主聊天主动/队列发送在自身 loop 忙时仍保留原有单实例 `E_BUSY`「上一轮还没结束」语义（不与阅读冲突）。
- **A15b 主页面「历史」工作区文件夹（Q3-e 追加定稿）**（Robolectric 驱动 `AgentScreen` 或文件夹渲染 helper）：
  - 预置 `WS_DEFAULT` 会话 D1、`book:b1`（书名 mock 为 `夜航西飞`）会话 A1、`book:b2`（书名 `第二本书`）会话 B1，且尚无 `agent.history.workspace` 键：
    - 打开主页面「历史」（`AgentScreen` 点 `历史`）：弹层内存在 `tag == "agent-history-folder-bar"` 的文件夹条，包含文案恰为 `默认工作区`、`夜航西飞 工作区`、`第二本书 工作区` 的 3 个可点项；默认选中 `默认工作区`，会话列表只显示 D1（不含 A1/B1）。
    - 点 `夜航西飞 工作区`：列表只显示 A1（不含 D1/B1），且 `pref` 表 `agent.history.workspace` 值变为 `"book:b1"`。
    - 模拟关闭弹层/重建 `AgentScreen`（或用同一 `prefs` 新建 Activity 视图）再次打开「历史」：文件夹条默认选中 `夜航西飞 工作区`，列表直接显示 A1（**重启/重建后默认仍是上次选择**）。
    - 在 `夜航西飞 工作区` 里点会话 A1 继续聊：历史弹层关闭，`prefs.currentSessionId(SLOT_MAIN) == a1Sid` 且 `prefs.workspaceOf(SLOT_MAIN) == "book:b1"`；注入一条主聊天回复 run 后其 `agent_run.workspace == "book:b1"`（继续聊归属仍是那本书工作区）。
    - 点顶栏 `+ 新对话`：新会话落在 `WS_DEFAULT`（`prefs.workspaceOf(SLOT_MAIN) == WS_DEFAULT`），不会被留在书工作区。- **A16 既有测试最小更新与全量绿**'

Replace-Once `
  '# 2) 绿态全量单测（真实运行）' `
  @'
# 1b) 定向验证 Markdown / 链接 / 流式断言（实现后）
.\gradlew.bat testDebugUnitTest --tests "com.orangefish.lilcount.ReaderAskSelectionTest" --no-daemon

# 2) 绿态全量单测（真实运行）：§8.5 列出的 6 个既有测试文件仅更新版本号 `6→7` 与必要的新列/新索引期望后，全量 `testDebugUnitTest` 0 失败；新断言在旧代码上验证为红。

### 7.3 自测命令（S2 worker 必须真实跑过并贴原始输出；S1 设计阶段不执行）

在 S2 worktree 根目录 `<repo>` 执行：

``powershell
# 0) 记录基线 commit
$BASE = git rev-parse HEAD

# 1) 红态验证（新测试断言在旧生产代码上必须失败）：
#    只把两个新测试文件放进工作区（或临时移走本任务新增/修改的生产文件改动），执行定向测试：
.\gradlew.bat testDebugUnitTest --tests "com.orangefish.lilcount.ReaderAskSelectionTest" --tests "com.orangefish.lilcount.ReaderWorkspaceTest" --no-daemon
#    期望：exit != 0（缺类/缺方法编译失败，或迁移版本/选区断言失败），把原始失败摘要贴进 worker_done；
#    随后恢复生产代码改动再执行步骤 2。协调者 S3 评审也会复核红态证据。

# 2) 绿态全量单测（真实运行）
.\gradlew.bat testDebugUnitTest --no-daemon

# 3) 范围与改动上限核对
git diff --name-only $BASE
git diff --numstat $BASE -- app/src/com app/src/test
# 期望：diff --name-only 只含 §8.1 白名单文件；MainActivity.java 改动仅限 §8.1 点名的 3 处（新增 ≤14 行）

# 2b) M1 Markdown 回归（确保 M2 调用或可选 colorOf 参数未破坏 M1）
.\gradlew.bat testDebugUnitTest --tests "com.orangefish.lilcount.AgentMarkdownTest" --no-daemon

# 4) 禁止触碰文件 diff 必须为空
git diff $BASE -- app/src/com/orangefish/lilcount/ui/T.kt app/res/values/tokens.xml app/res/values-night/tokens.xml app/src/com/orangefish/lilcount/ui/BottomSheet.kt app/AndroidManifest.xml app/build.gradle.kts

# 5) 新增行无自造色值字面量
git diff -U0 $BASE -- app/src/com/orangefish/lilcount/ui/ReaderScreen.kt app/src/com/orangefish/lilcount/ui/ReaderSelection.kt app/src/com/orangefish/lilcount/ui/ReaderAskState.kt | Select-String -Pattern '^\+.*(#[0-9A-Fa-f]{6}|0xFF[0-9A-Fa-f]{6}|Color\.rgb)'
# 期望：无输出

# 6) 既有资源脚本检查 + 脱敏三条（AGENTS.md §10.6 原样命令）
node --check app/assets/app.js
git grep -n -I -E '([A-Za-z]:[\\/][^\\/]|/Users/|/home/[A-Za-z])' -- . ':!out' ':!dl'
git grep -n -I -E '(sk-[A-Za-z0-9_-]{16,}|sk-ant-|sk-proj-|AIza[0-9A-Za-z_-]{30,}|ghp_[A-Za-z0-9]{30,}|github_pat_|AKIA[0-9A-Z]{16}|LTAI[0-9A-Za-z]{12,}|xox[baprs]-)'
git grep -n -I -E '(api[_-]?key|secret|token|passw(or)?d|口令|密钥)\s*[:=]\s*[\x22\x27][^<\x22\x27]{8,}'
# 脱敏三条：新增代码/测试 0 命中（历史已确认项按 §10.7 不在本任务清理）
``

- **模拟器 / 真机冒烟（协调者在合并后执行，S3 评审依据）**：
  1. 左右翻页模式：长按段落 → 只出现 `问 AI` → 拖两手柄调整 → 点 `问 AI` → 页内浮卡输入提交（问题诱导模型用 `**粗体**`、列表与链接回答）→ 回答在浮卡内以 Markdown 块渲染、无 `**` / `#` 原始符号、超 1000 字不折叠 → 点链接先弹「打开外部链接」确认再开系统浏览器 → 同书再选一句追问可见前轮问答；
  2. 滚动模式重复第 1 步；滚走使选区离屏自动取消高亮；
  3. 书内浮卡点 `历史` 只看当前这本书的会话；同一本书重开可选「继续上次 / 新会话」，换书互不串；回智能体主 tab 点 `历史` 看到「默认工作区」和「<书名> 工作区」文件夹，切到某书文件夹后重开历史默认仍停在该文件夹，点书会话继续聊归属仍是该书工作区；
  4. 关书重开无任何高亮/批注残留（但已落库的问答在历史里可查）；主聊天正在慢速回答时阅读页能同时提问并发流式出字，两边互不阻塞、互不出「稍后再试」；阅读触发的工具确认卡在阅读页上方弹出，确认后只 toast 不污染主聊天对话流；
  5. app 墨黑×阅读夜晚、app 墨黑×阅读白天、app 纸白×阅读夜晚、app 纸白×阅读白天四组合 + 360dp 宽度核对无遮挡/低对比（含会话选择条与 Markdown 块；截图不入库，按 §10.4 不含真实账单/Key）。

---

## 8. 影响面（S2 实现契约）

### 8.1 文件所有权与白名单（唯一允许改动的文件）

S2 由 **1 个 pi worker** 串行实现（在 M1 合并进 main 后开工），全部文件归该 worker 独占；不并行拆 worker。

| 文件 | 操作 | 改动内容与归因 |
|---|---|---|
| `app/src/com/orangefish/lilcount/ui/ReaderSelection.kt` | 新增 | `SelLine` / `SelRange` / `SelRect` / `ReaderSelection`（含 `offsetY` 默认参的几何函数与原文提取，`MAX_QUOTE_CHARS = 1200`） |
| `app/src/com/orangefish/lilcount/ui/ReaderAskState.kt` | 新增（纯 Kotlin，**不 import `AgentMarkdown`**） | `ReaderAskMode` / `SelectionQuote` / `ReaderAskTurn` / `ReaderAskState` / `pairHistoryMessages`（只存 `answer` 文本源与 `assistant/user` 配对防注入） |
| `app/src/com/orangefish/lilcount/ui/ReaderScreen.kt` | 修改 | 两自绘 View 选区缓存/手势/高亮/手柄；`selActionBar`；`askCard`（含 `sessionChoiceBar`「继续上次/新会话」、`historyPanel` 只查 `bookWorkspace(bookId)`、`quoteCard`、`AgentMarkdown.bind`/`bindLive` 传 `{ readerColor(it) }`）、键盘避让/返回/`linkSheet` 链接确认弹层、主题换色、关闭清理（`cancelReader` + `removeReaderListener`）、`setAgentWiring` |
| `app/src/com/orangefish/lilcount/Schema.kt` | 修改 | `USER_VERSION = 7`；`DDL_V7`（`idx_run_ws_session` 索引） |
| `app/src/com/orangefish/lilcount/Migration.kt` | 修改 | `migrateV7InTx`（只补 `workspace` 列回填 `'default'` + 建索引，**不加 `book_id` 列、不建表**）；`migrateTo` 加 `if (from < 7)` |
| `app/src/com/orangefish/lilcount/agent/SessionStore.kt` | 修改 | `WS_DEFAULT` / `WS_BOOK_PREFIX` / `bookWorkspace` / `normWorkspace` / `SLOT_MAIN` / `SLOT_READER`；`start` 加 `workspace` 默认参；`sessions` 加 `workspace` 过滤；新增 `workspaces()` 与 `workspaceOfSession(sessionId)` |
| `app/src/com/orangefish/lilcount/agent/AgentServices.kt` | 修改 | 新增 4 个带默认实现的方法（4 参 `sessionStart`、3 参 `historySessions`、`workspaces()`、`workspaceOfSession`） |
| `app/src/com/orangefish/lilcount/agent/AgentServicesImpl.kt` | 修改 | 覆盖上述 4 个方法转调 `SessionStore` |
| `app/src/com/orangefish/lilcount/agent/AgentPrefs.kt` | 修改 | `cur` → 双通道槽位 `slots`（每槽 `Cur? + workspace`）；`session`/`currentSessionId`/`isDraft`/`newSession`/`commitDraft`/`openSession`/`resetSession` 加默认 `slot` 参；新增 `workspaceOf`/`setWorkspace`；`openSession` 经 `store.workspaceOfSession` 反查归属；`commitDraft` 只在 `WS_DEFAULT` 写 `agent_session` 镜像 |
| `app/src/com/orangefish/lilcount/agent/AgentLoop.kt` | 修改 | 构造第 5 参 `slot: String = SLOT_MAIN`；`Run` 加 `workspace` / `contextBlock`；runId 前缀 `rr`（阅读）/ `r`（主聊天）；`send(text)` 委托 `send(text, contextBlock)`；`commitDraft(slot)` / `workspaceOf(slot)`；4 参 `sessionStart`；阅读分支跳过 `UserCmd`/`@` mention 并把当轮最后一条 user 替换为 `contextBlock`（**不改动单实例 `E_BUSY` 与 `sink` 直发逻辑**） |
| `app/src/com/orangefish/lilcount/agent/AgentWiring.kt` | 修改 | 顶层 `ReaderAskListener`；新增 `readerLoop`（独立 `AgentLoop` 实例，`slot = SLOT_READER`）与 `ReaderLoopSink`（delta/done/degraded 只发阅读监听器、confirm 只发 `readerConfirmHandler`）；`readerConfirmHandler` + `setReaderConfirmHandler`；`addReaderListener`/`removeReaderListener`/`sendReader(text, contextBlock, bookId?)`/`cancelReader`/`isReaderRunning`/`historyFor`/`historySessions`（3 参默认 `WS_DEFAULT`）/`historyWorkspaces` |
| `app/src/com/orangefish/lilcount/ui/AgentScreen.kt` | 修改（**仅限历史弹层与「+ 新对话」指定行**） | 新增 `historyWorkspace` / `historyWorkspaces` 字段与 `historyWsTitle` helper；`openHistorySheet`（读 `agent.history.workspace`）、`loadHistorySessions`（3 参查询 + 拉文件夹列表）、`renderHistoryList`（顶部文件夹胶囊条 `tag="agent-history-folder-bar"` 渲染与点击切换持久化、会话行 `openSession(sessionId, SLOT_MAIN)`）；`newConversation` 插 1 行 `prefs.setWorkspace(WS_DEFAULT, SLOT_MAIN)`。**绝不碰 `addAssistant` / `MarkdownMini` / `AgentMarkdown` / `updateLiveBubble` / `onAgentDelta` / `onAgentDone` / `onAgentDegraded` / `submitText` / 队列结构** |
| `app/src/com/orangefish/lilcount/ui/AgentMarkdown.kt` | **条件修改（仅当 M1 版无配色参数且跨主题撞色时）** | 只允许给 `bind` 与 `bindLive` **末尾追加默认参数** `colorOf: (Int) -> Int = { context.color(it) }`（内部统一用该 `colorOf` 取色）供 `ReaderScreen` 传 `{ readerColor(it) }`；不改 M1 §8.2 既有参数名/类型/顺序，不改 `renderCollapsedText` / `isSafeLink` 签名，不动 `AgentScreen` 对 M1 的调用。若 M1 已支持注入配色则 0 行 diff |
| `app/src/com/orangefish/lilcount/MainActivity.java` | 修改（**仅限点名 3 处**） | ① `mountNativeOverlays` 加 `readerScreen.setAgentWiring(agent);`；② `mountConfirmCenter` 末尾注册 `agent.setReaderConfirmHandler(...)` 直调 `confirmCenter.onCard`；③ `onConfirmResult` 增加 `fromReader`（`runId.startsWith("rr")`）判断并用 `addMsgUnlessReader` 替代内部 `addSystemMessage` 调用（不往主聊天塞阅读确认的系统消息） |
| `app/src/test/java/com/orangefish/lilcount/ReaderAskSelectionTest.kt` | 新增测试 | §7.1 A1–A8b + §7.2 A14 / A14b（书内选择条、历史面板、Markdown/链接/防注入） |
| `app/src/test/java/com/orangefish/lilcount/ReaderWorkspaceTest.kt` | 新增测试 | §7.2 A9–A13、A15、A15b（迁移、`AgentPrefs` 槽位归属、独立通道并行/取消/确认隔离、主页面文件夹与持久化） |
| 既有测试最小更新（仅下列 6 个文件） | 修改 | `MigrationV5Test.kt`、`S2MigrationV2Test.kt`、`S2ReconcileTest.kt`、`S3ReaderTest.kt`、`S4MemoryV4Test.kt`、`AgentHistoryTest.kt`（仅限 §8.5 的版本与 schema 断言） |

**禁止改动**：除上表点名外，不动 `AgentUiState.kt`、`T.kt`、`tokens.xml`、`values-night/tokens.xml`、`BottomSheet.kt`、`ConfirmCard.kt`（`ConfirmCenter` 原生已支持 `runId` 解析与层级，无需改）、`CardRegistry.kt`（已 `synchronized` 且共享，无需改）、`StateView.kt`、`Scheme.kt`、`BackDispatcher.kt`、`SettingsPage.kt`、`app/build.gradle.kts`（M1 已引入 commonmark）、根 `build.gradle.kts`、`settings.gradle.kts`、`AndroidManifest.xml`、`app/assets/**`、`docs/**`、`PROJECT.md`、`AGENTS.md`。
### 8.2 精确函数签名汇总（worker 开工前须原样复述，实现不得改签名）

``kotlin
// SessionStore.kt 顶层
const val WS_DEFAULT = "default"
const val WS_BOOK_PREFIX = "book:"
const val SLOT_MAIN = "main"
const val SLOT_READER = "reader"
internal fun bookWorkspace(bookId: String): String
internal fun normWorkspace(raw: String?): String

// ReaderSelection.kt
data class SelLine(val rowIndex: Int, val text: String, val srcOff: Int, val top: Int,
                   val height: Int, val left: Float, val isParagraphEnd: Boolean)
data class SelRange(val startRow: Int, val startChar: Int, val endRow: Int, val endChar: Int) {
    fun isEmpty(): Boolean
}
data class SelRect(val left: Float, val top: Float, val right: Float, val bottom: Float)
object ReaderSelection {
    const val MAX_QUOTE_CHARS: Int = 1200
    const val CJK_WORD_RADIUS: Int = 8
    fun hitTest(lines: List<SelLine>, x: Float, y: Float, paint: Paint, offsetY: Float = 0f): Pair<Int, Int>?
    fun initialRange(lines: List<SelLine>, row: Int, charIdx: Int): SelRange
    fun adjust(range: SelRange, anchorRow: Int, anchorChar: Int, focusRow: Int, focusChar: Int): SelRange
    fun highlightRects(lines: List<SelLine>, range: SelRange, paint: Paint, offsetY: Float = 0f): List<SelRect>
    fun extractText(lines: List<SelLine>, range: SelRange, maxCodePoints: Int = MAX_QUOTE_CHARS): String
    fun isVisible(lines: List<SelLine>, range: SelRange, viewTop: Float, viewBottom: Float, offsetY: Float = 0f): Boolean
}

// ReaderAskState.kt（纯 Kotlin）
enum class ReaderAskMode { QA, HISTORY }
data class SelectionQuote(val bookId: String, val bookTitle: String, val chapterIndex: Int,
                          val chapterTitle: String, val text: String, val anchorTop: Float) {
    fun contextBlock(question: String): String
    fun shortSnippet(maxCodePoints: Int = 80): String
}
data class ReaderAskTurn(val runId: String, val question: String, val quoteText: String,
                         val answer: StringBuilder = StringBuilder(),
                         var streaming: Boolean = false, var status: String = "") {
    var error: String? = null
}
internal fun pairHistoryMessages(json: String): List<Pair<String, String>>
class ReaderAskState {
    var mode: ReaderAskMode
    var sessionId: String?
    var activeRunId: String?
    val turns: ArrayList<ReaderAskTurn>
    var errorText: String?
    fun beginRun(runId: String, question: String, quoteText: String): Boolean
    fun appendDelta(runId: String, delta: String): Boolean
    fun onToolStatus(runId: String): Boolean
    fun finish(runId: String, stop: String, error: String?): Boolean
    fun loadPairs(sessionId: String, pairs: List<Pair<String, String>>)
    fun resetForNewSession()
}

// M1 AgentMarkdown.kt 既有接缝（只调用；既有参数签名不变，若 §5 条件扩展仅末尾加默认 colorOf）：
// fun bind(context: Context, container: LinearLayout, text: String, streaming: Boolean,
//          onLinkClick: (String) -> Unit)
// fun bindLive(context: Context, container: LinearLayout, text: String, finalFrame: Boolean,
//              nowMs: Long, onLinkClick: (String) -> Unit): Boolean
// fun isSafeLink(url: String): Boolean
// ReaderScreen 私有链接接缝：private fun showReaderLinkSheet(url: String)；字段 private var linkSheet: BottomSheet? = null

// ReaderScreen.kt（构造参数不变）
fun setAgentWiring(w: AgentWiring)
// ReaderPageView / ReaderScrollView：
internal fun selectAt(x: Float, y: Float): Boolean
fun clearSelection()
var selRange: SelRange?
var selectionColor: Int
var handleColor: Int
// 测试定位 tag：reader-sel-action、reader-ask-card、reader-ask-session-choice、
// reader-ask-continue、reader-ask-fresh、reader-ask-ai-msg、reader-ask-history-item

// SessionStore.kt
fun start(runId: String, at: Long, sessionId: String = "legacy", workspace: String = WS_DEFAULT)
fun sessions(limit: Int, offset: Int, workspace: String = WS_DEFAULT): String
fun workspaces(): List<String>
fun workspaceOfSession(sessionId: String): String?

// AgentPrefs.kt（全部默认 slot = SLOT_MAIN）
fun session(slot: String = SLOT_MAIN): SessionState
fun currentSessionId(slot: String = SLOT_MAIN): String
fun isDraft(slot: String = SLOT_MAIN): Boolean
fun workspaceOf(slot: String = SLOT_MAIN): String
fun setWorkspace(workspace: String, slot: String = SLOT_READER): SessionState
fun newSession(slot: String = SLOT_MAIN): SessionState
fun commitDraft(slot: String = SLOT_MAIN): SessionState
fun openSession(sessionId: String, slot: String = SLOT_MAIN): SessionState
fun resetSession(slot: String? = null)

// AgentServices.kt（新增均带默认实现）
fun sessionStart(runId: String, at: Long, sessionId: String?, workspace: String)
fun historySessions(limit: Int, offset: Int, workspace: String): String
fun workspaces(): List<String>
fun workspaceOfSession(sessionId: String): String?

// AgentLoop.kt（构造函数第 5 参 private val slot: String = SLOT_MAIN）
fun send(text: String): String
fun send(text: String, contextBlock: String): String
// 实例方法 busy() / cancel(runId) 签名与语义不变（实例内单 run）

// AgentWiring.kt（顶层接口 ReaderAskListener）
interface ReaderAskListener {
    fun onReaderDelta(json: String)
    fun onReaderDone(json: String)
    fun onReaderDegraded(json: String)
}
fun setReaderConfirmHandler(cb: java.util.function.Consumer<String>?)
fun addReaderListener(l: ReaderAskListener)
fun removeReaderListener(l: ReaderAskListener)
fun isReaderRunning(): Boolean
fun sendReader(text: String, contextBlock: String, bookId: String? = null): String
fun cancelReader(runId: String): String
fun historyFor(sessionId: String, limit: Int): String
fun historySessions(limit: Int, offset: Int, workspace: String = WS_DEFAULT): String
fun historyWorkspaces(): String
``

### 8.3 接缝与 wiring 责任分配

- **全部由本 M2 单个 pi worker 编写**（M1 已合并进基线），无跨 worker 并行接缝；内部接线责任：
  1. **持久层**：`Schema` / `Migration`（仅 `workspace` 列 + `idx_run_ws_session`）→ `SessionStore`（`start`/`sessions`/`workspaces`/`workspaceOfSession`）→ `AgentServices`（4 个默认方法）→ `AgentServicesImpl`（转调）。`DataStore.kt` **不改**。
  2. **会话槽位**：`AgentWiring.prefs` 唯一实例（`AgentScreen` 与两个 loop 共用），其双槽位 `SLOT_MAIN` / `SLOT_READER` 隔离当前会话草稿；`openSession` 反查 `agent_run.workspace` 保证跨通道打开书会话后归属仍是该书工作区；`pref` override 键 `agent.sess.model/effort.<sessionId>` 不变。
  3. **双通道模型运行时（谁写谁调用）**：
     - `mainLoop`：`AgentWiring` 既有 `loop` 字段（4 参构造 → `slot` 默认 `SLOT_MAIN`，`sink` = 原 `sink`），供 `wiring.send` / `AgentScreen` / WebView 桥使用，行为与基线一致。
     - `readerLoop`：`AgentWiring` 新增字段 `AgentLoop(prefs, svc, http, ReaderLoopSink(), SLOT_READER)`，**只**由 `wiring.sendReader(text, contextBlock, bookId)` / `cancelReader(runId)` 调用（`ReaderScreen` 浮动框是唯一调用者）。
     - `ReaderLoopSink`（M2 worker 在 `AgentWiring.kt` 写）：`delta/done/degraded` → 主线程 Handler 派给 `readerListeners`；`confirm` → `readerConfirmHandler.accept`（由 `MainActivity.mountConfirmCenter` 注入 `confirmCenter.onCard`，M2 worker 写 `MainActivity` 这一行 lambda）。**阅读事件与确认卡全程不经过 `MainActivity.AgentSinkProxy`**。
  4. **Markdown 渲染接线（M2 worker 在 `ReaderScreen.kt` 写）**：`ReaderAskTurn.answer` 是唯一文本源；新建/恢复 turn 调 `AgentMarkdown.bind`，流式 `text` delta 调 `AgentMarkdown.bindLive(finalFrame = false, nowMs = SystemClock.uptimeMillis(), …)`，`onReaderDone` 调 `bindLive(finalFrame = true, …)`（传 `colorOf = { readerColor(it) }` 若 M1 支持或按 §8.1 最小扩展），`onLinkClick` 统一回调 `{ url -> showReaderLinkSheet(url) }`。`ReaderAskState.kt` 不引用 `AgentMarkdown`，`AgentScreen.kt` 不新增对 `AgentMarkdown` 的引用。
  5. **`selActionBar` 定位**：`ReaderScreen` 收到 `onSelChanged(range, rects, dragging)` 时：`range == null || rects.isEmpty() || dragging || controlsOn || askCard != null` → `selActionBar.visibility = GONE`；否则测量后设 `FrameLayout.LayoutParams`（`WRAP_CONTENT`），水平居中夹紧在左右 `T.space.l` 内，纵向优先首行上方否则末行下方并写回 `topMargin`、`visibility = VISIBLE`。点击 `selActionBar`：取激活 View 的 `selRange` 算 `text = ReaderSelection.extractText(lines, range, 1200)`，`anchorTop = rects.first().top`，构造 `SelectionQuote(bookId, bookTitle, chapter, chapterTitle(), text, anchorTop)`，调 `clearTextSelection()` 后 `openAskCard(quote)`。
  6. **主页面历史文件夹（M2 worker 在 `AgentScreen.kt` 写）**：严格按 §2.6 E 第 1–7 点改 `openHistorySheet` / `renderHistoryList` / `loadHistorySessions` / 会话行 `openSession` / `newConversation`；`prefs.put` 写 `agent.history.workspace` 持久化键。

### 8.4 与 M1（聊天 Markdown）的串行契约

1. **串行硬门禁（用户已定）**：**M2 必须在 M1 合并进主分支并跑绿单测之后才开工**（M2 直接调用 M1 的 `AgentMarkdown`，且两者都会碰 `AgentScreen.kt`）。两者绝不并行开 worker。
2. **对 `AgentScreen.kt` 与 M1 渲染代码的边界**：M2 在 `AgentScreen.kt` 只改历史弹层 5 个函数/位置与 `newConversation` 内 1 行（见 §8.1 与 §2.6 E），与 M1 改的 `addAssistant` / `updateLiveBubble` / `showLinkSheet` / `registerBack` 段落**函数级不相交**。仍禁止碰 `addAssistant` / `MarkdownMini`（M1 已删除）/ `AgentMarkdown` 引用。
3. **禁止全文件格式化**：不对 `AgentScreen.kt` 或 `MainActivity.java` 跑全文件 Reformat / ktlint，只提交点名函数所在行的局部 diff。
4. **会话层归属**：M2 会话层（`Schema` / `Migration` / `SessionStore` / `AgentPrefs` / `AgentLoop` / `AgentWiring`）所有权按本 spec 执行；M2 若在 M1 合并后开工，直接基于 M1 已合并的 `AgentScreen.kt` 修改历史段落。
### 8.5 既有测试最小更新精确清单（只许改以下断言）

- `S4MemoryV4Test.kt`：第 46、77 行附近 `assertEquals(6, userVersion(db))` → `assertEquals(7, userVersion(db))`；第 55 行 `assertEquals(6, Schema.USER_VERSION)` → `7`。
- `MigrationV5Test.kt`：第 40、67 行附近 `assertEquals(6, userVersion(db))` → `7`；若 `schema(it)` 表/索引集合比较包含 `idx_run_ws_session` 新增索引导致失败，只在期望集合里加 `"idx_run_ws_session"`（若逐列断言 `agent_run` 列列表，加 `"workspace"`），不改其它结构断言。
- `S2MigrationV2Test.kt`：第 68、137 行附近 `userVersion` 期望值 `6` → `7`（含断言说明文字里的 6 改 7）；第 153 行 `assertEquals(6, Schema.USER_VERSION)` → `7`。
- `S2ReconcileTest.kt`：第 54、79、99 行附近 `assertEquals(6, userVersion(...))` → `7`。
- `S3ReaderTest.kt`：第 93、112、138 行附近 `assertEquals(6, userVersion(db))` → `7`。
- `AgentHistoryTest.kt`：第 98 行 `assertEquals(6, userVersion(db))` → `7`（该测试自己构造 v5 再 `openStore`，升到最新即为 v7；`:110–:116` 迁移前后自比较 `userVersion(db)` 相等无需改）。其余断言全部不动。

### 8.6 性能与线程约束

- 长按才构建选区状态；`SelLine` 列表只在 `setPage` / `setFlow` 时构建一次；`onDraw` 只画已缓存的 `selRects` 与正文、手柄圆，不在 `onDraw` 里跑 `highlightRects` 测量（滚动 `onScrollChanged` 中刷新缓存 `selRects` 的频率已被 `scrollView` 滚动本身约束，且行数仅当前段内可见相关行；也可在 `onScrollChanged` 只对首尾行算 `top` 平移，但直接重算 `selRects` 行数极少且非每 16ms 强制，满足性能）。
- `w.historyFor` / `w.historySessions` 是同步 SQLite 查询（走 `DataStore.withDb` 锁），**必须从后台 `Thread` 调用后 `Handler` 切回主线程更新 UI**（与 `AgentScreen.loadHistorySessions` 既有模式一致）；`w.sendReader` 与 `AgentScreen` 既有 `wiring.send` 一样是非阻塞立即返回 runId，可直接在主线程点击事件里调。
- 流式 `delta` 只对当前轮 `aiBubble` 容器调 `AgentMarkdown.bindLive`（M1 自带 80ms 节流 + 按块 `blockKey` 复用未变子 View），**不每帧 `removeAllViews`、不重建整个 `threadBox`、不走 `renderCollapsedText` 二次解析**；只有新一轮 `beginRun`、切换会话 `loadPairs` 或切阅读白天/夜晚换色时才重建/重绑块级容器。满足「最佳性能、最少代码」。
- 双通道实例数固定为 2（`mainLoop` 与 `readerLoop` 在 `AgentWiring` 各创建一次），线程只在 `send` 时按需起一条 daemon 线程跑该 run，`AgentHttp` 与 `DataStore.withDb` 共享不新增连接池；即使几十本书来回切，`AgentPrefs.slots` 恒只有 2 个槽位，无按书累积对象。

### 8.7 改动上限（`git diff --numstat` 新增行上限与逐项归因）

| 分项 | 新增行上限 | 归因说明（本轮 Q7=B + 书工作区 + 主页面文件夹相对上版的增减依据） |
|---|---:|---|
| `ReaderSelection.kt`（新） | ≤ 165 | 6 个纯函数含逐字宽命中、代理对夹取、CJK/ASCII 词选、矩形计算、1200 码点截断与 `offsetY` 折算（不变） |
| `ReaderAskState.kt`（新） | ≤ 120 | `contextBlock` / `shortSnippet`、`ReaderAskState` 状态机与 `pairHistoryMessages` JSON 配对（不变） |
| `ReaderScreen.kt`（改） | ≤ 535 | 两自绘 View 对称选区与高亮/手柄（~185）+ `selActionBar` 定位拦截（~45）+ 浮动框/`AgentMarkdown` 接线/书内历史面板/键盘避让（~215）+ 链接确认弹层（~45）+ **`sessionChoiceBar`「继续上次/新会话」UI 与查询/切换分支（+45）** |
| `Schema.kt` + `Migration.kt` | ≤ 32 | 版本号、`DDL_V7` 索引、幂等 `ALTER TABLE` 补 `workspace` 列与回填（不加 `book_id`） |
| `SessionStore.kt` | ≤ 55 | 常量与 `bookWorkspace`/`normWorkspace`（~20）、`start` 加列（~6）、`sessions` 过滤（~8）、`workspaces()` 与 `workspaceOfSession()` 两条 SQL（~21） |
| `AgentServices.kt` + `AgentServicesImpl.kt` | ≤ 40 | 4 个默认接口方法与 4 个 override（比上版多 `workspaces`/`workspaceOfSession`） |
| `AgentPrefs.kt` | ≤ 115 | 双通道槽位 `slots`（每槽 `Cur? + workspace`）替换单 `cur`、8 个方法加默认 `slot` 参、`setWorkspace`/`workspaceOf`、反查 `workspaceOfSession` 归属与 `WS_DEFAULT` 镜像写保护 |
| `AgentLoop.kt` | ≤ 48 | 构造第 5 参 `slot`、`Run` 两字段、runId `rr`/`r` 前缀、`send(text, contextBlock)` 重载、4 参 `sessionStart` 与阅读上下文分支（比上版省掉 `readerSink`/`out(run)` 分流，因为双实例各自用自己的 `sink`） |
| `AgentWiring.kt` | ≤ 135 | `ReaderLoopSink`（含主线程 Handler 派发、confirm 直转 handler 不走外部 sink）~40、`readerLoop` 实例与 `readerConfirmHandler` ~15、`sendReader`/`cancelReader`/`isReaderRunning`/`historyFor`/`historySessions` ~30、`historyWorkspaces()` JSON 组装与接口 ~20、其它兼容 ~30 |
| `AgentScreen.kt` | ≤ 85 | 2 个字段 + `historyWsTitle`（~18）、`openHistorySheet` 读持久化键（~2）、`renderHistoryList` 顶部 `HorizontalScrollView` 文件夹胶囊条与点击切换（~55）、`loadHistorySessions` 3 参查询 + 拉文件夹列表（~8）、`openSession` 与 `newConversation` 各 1 行（~2）；流式与发送函数 0 行 |
| `MainActivity.java` | ≤ 14 | ① `setAgentWiring`（~1 行）② `setReaderConfirmHandler` 匿名/lambda 直投 `confirmCenter`（~1–3 行）③ `fromReader` 布尔与 `addMsgUnlessReader` 包裹原确认结果提示（~10 行净新增） |
| `AgentMarkdown.kt`（**条件项**，仅跨主题撞色加默认 `colorOf` 参数时） | ≤ 30 | 2 个方法加末尾默认参并替换内部取色点；不撞色则为 0 行 |
| **生产合计硬上限** | **≤ 1354 行新增**（删除 ≤ 100 行，主要来自 `AgentPrefs` 单 `cur` 改槽位与 `AgentLoop` 局部上下文行调整） | 分项上限为主控指标，单分项超支须逐项解释；生产总新增超 1354 必须先 `escalation` 征得协调者同意 |
| **测试合计** | **≤ 900 行新增** | `ReaderAskSelectionTest.kt` ≤ 400（A1–A8b + A14/A14b 选择条/切换会话/引用卡/Markdown 与链接弹层）；`ReaderWorkspaceTest.kt` ≤ 485（A9–A15b，含本地慢 SSE 双通道并发、429、确认隔离、主页面文件夹 Robolectric 断言）；既有 6 文件最小改动 ≤ 15 新增（原地替换行不计净增） |
### 8.8 假设（错了先停手并 `escalation`）

1. 基线为 **M1 已合并进 main 之后**的主分支：`ui/AgentMarkdown.kt` 存在、`MarkdownMini` 已删除、commonmark 0.21.0 依赖已就绪，且 `Schema.USER_VERSION` 为 6（M1 不改 Schema / `user_version`）。若 M1 先合并时 schema 已非 6，先 `escalation` 由协调者/设计确认版本顺延，不自行改版本规则。
2. `Paint.getTextWidths` 与 `measureText` 在 Robolectric（sdk=34）和真机下可用；若 Robolectric 返回字宽全 0，`hitTest` 与 `highlightRects` 统一回退到 `paint.measureText(line.text, 0, i)` 前缀宽度差（`paint` 已在现有 `ReaderThemeTest` 跑通 `breakText`），不得硬编码固定字宽蒙混。
3. `MainActivity.mountNativeOverlays` 调用点在 `agent` 初始化之后（基线 `:508` vs `:573` 已核实）；`readerScreen` 每次 recreate 重建，`setAgentWiring` 不会持有旧 Activity（`AgentWiring` 内部 `prefs` 使用 `applicationContext`；`ReaderScreen` 在 Activity destroy 时 `readerScreen = null` 释放对 `AgentWiring` 的引用，且浮动框 `close()` 已解注册 listener，不会把 `ReaderScreen` 泄漏进 `AgentWiring` 的静态/长生命周期列表——`AgentWiring` 由 `MainActivity.retainedAgent` 跨 recreate 持有，`setReaderConfirmHandler` 内部 lambda 只读当前 `MainActivity.confirmCenter`——**为防 recreate 后 lambda 捕获旧 Activity 实例**，`mountConfirmCenter` 里 lambda 访问 Activity 字段须用不持有旧实例的写法或在 `MainActivity.onDestroy` 不释放时由下一次 `mountConfirmCenter` 覆盖更新为新 Activity 的 `confirmCenter`（每次 recreate 都会重走 `mountConfirmCenter` 覆盖 `readerConfirmHandler`，故 `readerConfirmHandler` 永远指向当前存活 Activity 的 `confirmCenter`；`AgentWiring` 本身不存 Activity 强引用字段，`Consumer` 内部类由新 Activity 覆盖时旧引用即被释放）。浮动框关闭与 `ReaderScreen.close()` / `onDetachedFromWindow()` 必须成对 `removeReaderListener`）。
4. 主页面队列泵不会 0ms 自旋重试：`AgentScreen` 的 `dispatchQueueSend` 在 `E_BUSY` 分支已调 `queueEngine.onSendRejected()`，队列只在 run 结束或用户操作时再次触发（基线已核实）。

### 8.9 拍板状态与未决问题

- **全部已拍板定稿（用户已确认，无未决 Q）**：
  - **Q3（含两次改判/追加定稿）**：工作区 = 文件夹，只加 `workspace` 一列（v7，旧行全 `'default'`）；一本书一个工作区 `book:<bookId>`（不加 `book_id` 列）；书内浮动框在本书有旧会话时提供「继续上次 / 新会话」选项（无旧会话不问），书内「历史」面板只列本书会话；**主页面「历史」也能看到 `默认工作区` 与各 `<书名> 工作区` 文件夹**，自由切换并用 `pref` 键 `agent.history.workspace` 记住上次选择，从书工作区会话继续聊归属仍为该书工作区。
  - **Q4**：每轮注入「书名 + 章节名 + 选中原文（≤1200 码点）+ 问题」作为 `contextBlock`，只进当轮模型请求、不落 `agent_msg`；浮动框顶部保留引用卡。
  - **Q5**：选区限当前页 / 当前已加载 segment 内跨行跨段，不跨页不跨章，图片不可选，高亮/批注不持久化。
  - **Q6**：文案按推荐定稿（新增选择条与文件夹文案已补入 §4）。
  - **Q7 = B**：阅读问答走独立运行通道（`readerLoop` 独立 `AgentLoop` 实例），与主页面 `mainLoop` **真正并行**，不再互出 `E_BUSY` 或互弹「稍后再试」；事件严格分流，工具确认卡进阅读器上方的全局 `ConfirmCenter`（直投不进 WebView，确认结果不往主聊天塞系统气泡）；并发限流/花费/写库冲突对策见 §2.6 F。
  - **Q8**：阅读 AI 回答复用 M1 `AgentMarkdown`（`bind` / `bindLive`），不折叠、不拼工具结果；链接 `isSafeLink` 白名单 + 「打开外部链接」确认后交系统浏览器。