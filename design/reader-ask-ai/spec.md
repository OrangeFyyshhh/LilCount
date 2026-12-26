# reader-ask-ai · 阅读器选中文字问 AI + Agent 工作区（M2）

> 阶段：S1 设计（Codex） · 2026-12-26
> 需求源：`PROJECT.md §12.32 M2`（用户逐条确认）+ 任务 `t-032-m2`。
> 基线：main `e18a631`（`Schema.USER_VERSION = 6`，`agent-history` R1 已合入）。
> 本 spec 是 M2 唯一实现合同。视觉稿预览：`design/reader-ask-ai/mock/index.html`（纯静态示意，不入 APK）。
> **状态说明**：`Q3–Q7` 用户尚未拍板。协调者已确认由本 spec 给出推荐方案与理由，并在 `handoff` 逐条标 `Q` 交回；若用户改动其中任一条，先修订本 spec 再派 S2，pi 不得自行选边。

## 0. 硬约束

1. **基准视口 390×844**；360dp 宽与刘海/挖孔沿用阅读器既有 `safeTop / safeBottom`、左右 `T.space.l` 内边距，不遮顶栏返回与系统导航区。
2. **零新增视觉 token**：颜色只取既有 `T.color.*`（不新增 hex / `Color.rgb` 字面量、不改 `tokens.xml` / `T.kt`）；字号只取 `T.font.*`；圆角只取 `T.radius.*`；间距只取 `T.space.*`；动效只取 `T.motion.*`（本特性只用 `T.motion.fast = 140ms`，曲线 `T.motion.ease`）。字体沿用系统默认 + `T.font.family`（等宽仅用于小标签/状态行），不引入字体文件、图标库；Markdown 解析/渲染**只复用 M1 已合并进基线的 `ui/AgentMarkdown.kt`**（commonmark 0.21.0 三件套依赖由 M1 引入），M2 自身不新增任何 Gradle 依赖。
3. **双主题矩阵**：阅读器内所有新增绘制与 View 取色一律经 `readerColor(token)`（`ReaderSkin.color(readerNight, token)`），随阅读器「白天 / 夜晚」切换；只有主页面 `AgentScreen` 继续使用 app 全局 `c.color(T.color.*)`。四种组合（app 墨黑 × 阅读白天/夜晚、app 纸白 × 阅读白天/夜晚）都必须可读。
4. **复用唯一运行时**：阅读问答复用 `AgentWiring` 内同一个 `AgentLoop` / `AgentServices` / `AgentPrefs` 与模型配置，不新建第二个 `AgentLoop`、不新开 SQLite 连接、不走 WebView 桥、不引入新模型调用协议。
5. **不持久化高亮 / 批注**：选区区间、高亮色块、拖动状态只存在于内存 View 字段；**禁止**写入 `book_progress`、`pref`、新表、`agent_run`、`agent_msg`（用户提问原文与 AI 回答作为「问答消息」正常落 `agent_msg`，选区偏移/手柄状态绝不落库）。关书重开 `ReaderScreen.close → show` 后无任何高亮、手柄或残留选区。
6. **选区操作条只有一个按钮**：长按选中并调整完成后，选区浮动操作条只含 `问 AI` 一个可点按钮；不放复制、全选、分享、翻译、收藏、高亮等任何其它按钮（不调用系统 `ActionMode` 浮动菜单）。
7. **串行与所有权**：M2 与 M1（聊天 Markdown）**实现严格串行**。两者都会碰 `ui/AgentScreen.kt`；协调者必须等前一项合并进 main 并跑绿单测后再派后一项，禁止并行 worktree 同时改 `AgentScreen.kt`。M2 只改 §8.1 白名单文件。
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

### 0.2 设计定稿速览（Q3/Q5/Q6 已拍板；Q8 用户指定定稿；Q4/Q7 暂按推荐待拍板）

> 拍板状态（2026-12-26 协调者转达）：**Q3、Q5、Q6 用户已确认按推荐定稿**（下文表格保留方案全文）；**Q8** 由用户明确要求定为「阅读 AI 回答复用 M1 `AgentMarkdown`」；**Q4、Q7 用户尚未拍板**，暂按下表推荐保留，待协调者拿到用户最终答复后另行通知修订。

| 编号 | 推荐定稿 | 推荐理由 |
|---|---|---|
| **Q3-a 数据模型** | 不建新表、不改 `agent_session` 主键；schema **v6 → v7**：`agent_run` 加列 `workspace TEXT NOT NULL DEFAULT 'default'`，索引 `idx_run_ws_session ON agent_run(workspace, session_id, started_at)` | 改动最小：消息仍挂 `agent_msg.run_id → agent_run`，`session_id` 本身全局唯一，无需给 `agent_msg` 加列；不破坏 `agent_session(id=1)` CHECK 约束 |
| **Q3-b 迁移口径** | `workspace` 默认 `'default'`；`migrateV7InTx` 幂等补列并把所有 `workspace` 为 `NULL` 或 `''` 的行归 `'default'`，既有 `session_id`（含 `'legacy'`）原样不动 | v6 及更早所有会话自动归默认工作区，标题、override 键、消息顺序零变化；重跑两次行数与结构不变 |
| **Q3-c 会话/指针隔离** | `AgentPrefs` 内部把单一 `cur` 改为按工作区分的 `curSlots`（`curSlots[WS_DEFAULT]` 承接原 `cur` 全部语义，`curSlots[WS_READER]` 独立草稿/会话）；`agent_session(id=1)` 仍由 `commitDraft/openSession` 写镜像，`pref` 的 `agent.sess.model/effort.<sessionId>` override 键格式不变（键含 sessionId 天然隔离） | 主页面 `AgentScreen` 调无参旧签名时行为与 R1 完全一致；阅读问答维护自己的草稿/当前会话，不顶掉主页面会话 |
| **Q3-d 阅读历史入口** | 浮动框顶部标签行右侧放 `历史` 文字按钮（`contentDescription = "阅读问答历史"`）：点开后在**同一浮动框内容区**切换到「阅读问答历史」列表（不弹 `BottomSheet`、不跳聊天页），行显示会话标题（该会话首条用户问题截断）+ `historyTime` + 条数；列表提供 `新提问` 与 `返回`。主页面「历史」只查 `workspace = 'default'` | 满足「主页面历史只看默认工作区」与「阅读工作区历史可查看、可回到旧会话继续问」，且不增加新弹层类、不引入弹层层级冲突、浮动框内闭环 |
| **Q4 上下文与引用** | 每次提交把「书名 + 章节名 + 选中原文（≤1200 码点截断）+ 用户问题」组装成 `contextBlock`，由 `AgentLoop` 只拼进**当轮发给模型的最后一个 user turn**；**落库 `agent_msg` 与气泡只写用户输入的问题本身**。浮动框顶部固定一张「引用卡」展示书名 · 章节名 + 原文摘要前 80 字（纯展示不可点跳） | 模型每轮都拿到精确选区原文，不受分段偏移/跨段拼接歧义影响；会话标题取用户问题而干净；不污染 `agent_msg` 历史，也不需要给 `agent_msg` 加列 |
| **Q5 选区范围与图片** | **允许当前已加载页/段内的跨行、跨段（跨 `<p>`）选择**；**不允许跨页 / 跨章 / 跨 `segment` 边界**：翻页、翻章、跨段 `loadChapter`、切字号/格式/尺寸重排、滚动导致选区不可见，立即清空选区；**图片不可选**（长按图片不进入选区，手柄范围只能落在文本行 `SelLine` 上，图片不占字符） | 自绘行模型下跨页选区需要维护不可见页几何与预览卷页，复杂度高且易与翻页手势冲突；限制当前可见模型范围使偏移映射与失效条件完全可判定、可单测 |
| **Q6 浮动框文案** | 顶部标签 `问 AI` + 章节名；输入框占位 `就选中内容提问…`；左下纯文字 `取消`（生成中为 `停止`）；右下主按钮 `提问`（生成中显示 `思考中…` 并禁用，空输入禁用）；不照搬铅笔/问号分段、「添加」字样和快捷键提示（手机软键盘无 Ctrl+Enter 语义，回车换行） | 语义直白对应「问 AI」；避免误导为「添加批注」（需求明确不存批注）；零图标库、零分段控件 |
| **Q7 并发口径** | **沿用 `AgentLoop` 全局单 run 串行口径，互不打断**：主页面正在跑时，阅读页提交返回 `E_BUSY`，浮动框内联提示 `主页面正在回答，请稍后再试`（保留输入、不落草稿）；阅读问答正在跑时，主页面用户点发送 toast `阅读问答进行中，请稍后再试`，主页面队列泵遇 `E_BUSY` 静默保留队列项、不弹 toast、不自动重试风暴（阅读 run 结束后不自动代发，下次用户手动发送时按既有队列交互处理） | 不引入多模型流并发（限流/费用/工具写冲突/确认卡归属风险）；互不打断对方任务；与运行时路由隔离配套后无回调串台 |
| **Q8 阅读回答渲染（用户指定）** | AI 回答容器为 `LinearLayout`（`tag="reader-ask-ai-msg"`），复用 M1 `AgentMarkdown.bind` / `bindLive` 渲染；**不用**纯文本 TextView、**不用** `renderCollapsedText` 折叠长文、工具结果永不拼入回答区；链接仅 `isSafeLink`（http/https）可点，点击先弹与 M1 完全一致的「打开外部链接」确认 `BottomSheet`（配 `readerColor` 配色），确认后再 `ACTION_VIEW` 交系统浏览器 | 阅读回答与聊天页一致不残留 `**`/`#` 等原始符号；直接复用 M1 已验证渲染与防注入白名单，代码最少、性能有节流保障 |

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
- **不跳转**：打开浮动框不改变 `AgentScreen` 可见性、不切 tab、不走 WebView；`ReaderScreen.close()` / `onDetachedFromWindow()` 时先 `linkSheet?.dismiss(immediate = true); linkSheet = null`，再销毁浮动框、移除 listener，若在生成则先 `wiring.cancel(activeRunId)`。
- **阅读主题切换同步换色**：`applyReaderTheme()` 内除更新浮动框各容器背景与文字色外，对当前 `askState.turns` 中所有回答非空的 `aiBubble` 容器重新执行一次 `AgentMarkdown.bind(context, aiBubble, turn.answer.toString(), streaming = turn.streaming, onLinkClick = { url -> showReaderLinkSheet(url) })` 以刷新 Markdown 子 View 配色（仅切白天/夜晚这一低频动作全量重绑，流式过程不重复 `bind`）。切阅读白天/夜晚时若 `linkSheet?.isOpen == true` → 直接 `linkSheet?.dismiss(); linkSheet = null` 关掉确认弹层，避免残留旧色子 View（最少代码、零异色残留）。
- **链接确认弹层期间的外部交互**：`linkSheet`（`BottomSheet`）挂在 `ReaderScreen` 上，遮罩覆盖整个阅读页（自然盖在 `askCard` 之上）。`linkSheet.isOpen` 期间点遮罩或下滑关闭的是 `linkSheet`，`askCard` 保持打开且内容不变。
  - `ReaderScreen.onBack()` 的**第一优先级**（在 `zoom != null` 判断之前）：先判断 `linkSheet?.isOpen == true` → `linkSheet?.dismiss()` 并返回 `true`（只关外链确认弹层）；未开 `linkSheet` 时再判断 `askCard != null` → 若正在生成先 `wiring.cancel(activeRunId)`，然后 `closeAskCard()` 并返回 `true`（只关浮动框，不关书、不弹控制栏）。
  - 浮动框**不铺全屏 scrim 遮罩**（保持小浮层形态，用户能看着正文提问）。`ReaderScreen.dispatchTouchEvent` 增加：若 `askCard != null` 且 `ACTION_DOWN` 坐标不在 `askCard` 的全局可见矩形内 → 收起软键盘、`return true` 吞掉这一整串触摸（维护 `outsideTouchActive`：DOWN 在外部时置 true 并返回 true，后续非 DOWN 事件在 `outsideTouchActive` 时也返回 true 并在 UP/CANCEL 复位 false），**不关闭浮动框、不让背后正文翻页/触发长按**。用户用 `取消`、`×` 或系统返回键显式关闭。
  - `EditText` 在浮动框内：触摸落在 `askCard` 全局矩形内，不进入外部拦截分支。
- **锚定与避让**：
  - 卡片宽 `min(readerWidth - 2×dp(T.space.l), dp(420f))`（420dp 为该卡片最大宽度尺寸常量，非颜色/圆角/字体 token）；390dp 屏宽下 `358dp`，360dp 屏宽下 `328dp`。`leftMargin` 夹紧在 `[dp(T.space.l), readerWidth - cardWidth - dp(T.space.l)]`。
  - 纵向优先放在选区首行下方 `dp(T.space.s)`（8dp）；若下方可用高度 `< 卡片高度` 且上方剩余高度更大，则放到选区末行上方 `dp(T.space.s)`；上下都不够时贴可用区顶部。
  - 可用区上界 `topLimit = safeTop + dp(T.space.l)`，下界 `bottomLimit = 键盘顶（若有键盘）否则 height - safeBottom - dp(T.space.l)`（用 `ViewTreeObserver.OnGlobalLayoutListener` + `Rect` visibleDisplayFrame 计算键盘顶）；卡片内 `threadScroll` 的最大高度上限设为 `((bottomLimit - topLimit) * 0.55).toInt().coerceAtMost(dp(320f))`（同时 `>= dp(80f)`）；卡片 `onLayout` / 全局布局回调后若 `topMargin + askCard.height > bottomLimit` 则重设 `topMargin = max(topLimit, bottomLimit - askCard.height)`，保证卡片完整落在键盘上方。

### 1.3 主页面聊天（`AgentScreen`）边界

- 主页面所有既有入口、顶栏 `历史` / `+ 新对话`、会话 override、模型/强度设置、草稿状态机、M1 Markdown 渲染（已在基线中）保持原语义，显式绑定 `WS_DEFAULT`。
- 主页面「历史」弹层（`wiring.historySessions(HISTORY_PAGE, offset)` 无第三参调用）与主页面消息恢复（`wiring.history`）只查默认工作区；阅读工作区会话即使更新时间更晚也**绝不出现**在主页面历史里。
- 主页面打开历史会话继续聊仍归默认工作区（`prefs.openSession(sessionId, WS_DEFAULT)` 的跨工作区归属校验兜底，拒绝把阅读会话拉到主页面）。

---

## 2. 结构

### 2.1 原生节点树与稳定标识

> `docs/agent/design-spec.md` 的 DOM id/class 在 S3 原生 Kotlin View 下对应 `View.tag` 字符串与 `contentDescription`（与 R1/R4 Robolectric 测试一致）。不新增 XML layout 文件。

```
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
    ├─ quoteCard: LinearLayout (VERTICAL)   // tag="reader-ask-quote"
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
```

- 底部 `footerRow` 在 `historyPanel` 显示时隐藏（`footerRow.visibility = GONE`），历史导航用 `historyActions` 的 `返回` / `新提问` 完成，避免「返回」与「取消」两套语义叠在屏幕上。
- 回答 `aiBubble` 为 **`LinearLayout`（`orientation = VERTICAL`，`tag = "reader-ask-ai-msg"`）**，是 `AgentMarkdown` 的块级容器；**禁止**把 `aiBubble` 建成单个 `TextView` 或用 `TextView.text` 塞回答全文。内容用 M1 的 `AgentMarkdown.bind` / `bindLive` 写入该容器（块级子 View 由 `AgentMarkdown` 按 M1 spec §5 构建，正文基础字号 `T.font.body`、颜色 token `T.color.ink` 与 M1 一致）。**不调用** `AgentMarkdown.renderCollapsedText`（不做折叠长文、不加「展开全文」按钮），**不触碰** `AgentScreen.addAssistant` / `MarkdownMini`（M1 已删除它）。工具输出（`role == "tool"` 或 `kind == "tool"` 的结果正文）**永不拼进 `aiBubble` 的文本源**（`ReaderAskTurn.answer` 只追加 `kind == "text"` 的模型正文 delta；`pairHistoryMessages` 只取 `assistant` content），防注入口径与 M1 主页面完全一致。
- **空回答显隐**：当某轮 `turn.answer.isEmpty()` 时 `aiBubble.visibility = View.GONE`（且不调 `bind`），当 `answer` 首次非空或切换至非空时 `aiBubble.visibility = View.VISIBLE` 再绑定；`AgentMarkdown` 对空文本返回 0 子 View 的契约作为兜底。

### 2.2 Schema v7 与迁移（`Schema.kt`、`Migration.kt`）

- `Schema.USER_VERSION = 7`。
- `Schema.DDL_V7 = listOf("CREATE INDEX IF NOT EXISTS idx_run_ws_session ON agent_run(workspace, session_id, started_at)")`（列本身在 `migrateV7InTx` 里用 `PRAGMA table_info` 检查后 `ALTER TABLE` 添加，与 `migrateV6InTx` 同模式，保证 `0→7` 新库与 `6→7` 旧库都幂等）。
- 工作区常量（放 `SessionStore.kt` 顶层，`internal` 常量同 module 内 `ui` 包直接可见）：
  ```kotlin
  const val WS_DEFAULT = "default"
  const val WS_READER = "reader"
  internal fun normWorkspace(raw: String?): String = if (raw == WS_READER) WS_READER else WS_DEFAULT
  ```
- `Migration.migrateV7InTx(db)`：
  1. `PRAGMA table_info(agent_run)` 检查 `workspace`，不存在才 `ALTER TABLE agent_run ADD COLUMN workspace TEXT NOT NULL DEFAULT 'default'`；
  2. `UPDATE agent_run SET workspace='default' WHERE workspace IS NULL OR workspace=''`；
  3. `Schema.DDL_V7.forEach { db.execSQL(it) }`；
  4. 不改 `agent_msg`、不改 `agent_session` 表结构、不改 `session_id` 值、不删任何旧键。
- `Migration.migrateTo(db, from)` 末尾追加 `if (from < 7) migrateV7InTx(db)`。

### 2.3 选区数据结构与纯函数（新增 `ui/ReaderSelection.kt`）

```kotlin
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
```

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

```kotlin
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
```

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
  - `fun start(runId: String, at: Long, sessionId: String = "legacy", workspace: String = WS_DEFAULT)` → `INSERT OR REPLACE INTO agent_run (id, started_at, session_id, workspace) VALUES (?,?,?,?)`，`workspace` 参数经 `normWorkspace` 归一。
  - `fun sessions(limit: Int, offset: Int, workspace: String = WS_DEFAULT): String`：在原 SQL 外层聚合查询加 `WHERE r.workspace=?`（子查询 `first_user` 保持按 `r2.session_id=r.session_id` 关联，并加 `AND r2.workspace=r.workspace`），`total` 子查询同样加 `WHERE r.workspace=?`；`LIMIT ? OFFSET ?` 参数绑定顺序为 `[ws, lim, off]`，`total` 参数为 `[ws]`。返回 JSON 形状 `{"sessions":[...],"total":N}` 完全不变。
  - `recent(limit, sessionId)` 不改（按全局唯一 `session_id` 过滤已天然隔离）。
- `AgentServices` 只新增两个带默认实现方法（既有测试桩不实现也能编译）：
  ```kotlin
  fun sessionStart(runId: String, at: Long, sessionId: String?, workspace: String) =
      sessionStart(runId, at, sessionId)
  fun historySessions(limit: Int, offset: Int, workspace: String): String =
      historySessions(limit, offset)
  ```
  `AgentServicesImpl` 覆盖：`sessionStart` 转调 `session.start(runId, at, sessionId ?: "legacy", normWorkspace(workspace))`；`historySessions` 转调 `session.sessions(limit, offset, normWorkspace(workspace))`。

#### B. `AgentPrefs` 双槽位（`agent/AgentPrefs.kt`）

- 把 `private var cur: Cur?` 替换为 `private val curSlots = HashMap<String, Cur>()`（所有访问仍在既有 `synchronized(lock)` 内）。`WS_DEFAULT` 槽位的读写逻辑与 R1 原 `cur` 逻辑**逐行等价**（`session()` 对 `profileId` 变化重建草稿、不写库；`commitDraft` 在 draft 或 profile 变化时 `store.putSession` + `putOverrides` 并置 draft=false，非 draft 但 `normSession` 有归一变化时只更新内存与落库 override——按 R1 原代码逻辑平移；`openSession` 写 `store.putSession`；`resetSession` 清槽位）。
- 方法签名（旧无参调用全部通过默认参保持源码兼容）：
  ```kotlin
  fun session(workspace: String = WS_DEFAULT): SessionState
  fun currentSessionId(workspace: String = WS_DEFAULT): String
  fun isDraft(workspace: String = WS_DEFAULT): Boolean   // curSlots[normWorkspace(workspace)]?.draft == true
  fun newSession(workspace: String = WS_DEFAULT): SessionState
  fun commitDraft(workspace: String = WS_DEFAULT): SessionState
  fun openSession(sessionId: String, workspace: String = WS_DEFAULT): SessionState
  fun resetSession(workspace: String? = null)   // null = 清全部槽位（兼容原无参 resetSession() 调用）
  ```
  注意：只保留上面带默认参的单函数（删掉旧的无默认参 `fun resetSession()` 重载以免 JVM 签名重复）。已核实 `resetSession` 无 Java 调用点。
- 跨工作区保护：`openSession(sessionId, workspace)` 先查 `SELECT workspace FROM agent_run WHERE session_id=? LIMIT 1`：若有行且 `normWorkspace(col) != normWorkspace(workspace)` → 在该槽位放入 fresh 草稿 `curSlots[ws] = Cur(fresh(activeProfile().id), true)` 并返回该草稿（**不写 `agent_session`、不打开目标会话**）；否则按 R1 原 `openSession` 逻辑恢复 override 写 `store.putSession(s)` 并写 `curSlots[ws] = Cur(s, false)`。
- 会话 override 相关方法（`sessionModel` / `sessionEffort` / `effectiveModel` / `effectiveEffort` / `setSessionModel` / `setSessionEffort` / `clearSessionOverrides`）**签名全部不改**：它们内部调 `session()` / `currentSessionId()` 走默认参 `WS_DEFAULT`，而 `AgentScreen` 是唯一调 override 修改方法的地方，因此主页面 override 行为不变；阅读 `AgentLoop.send` 调 `prefs.effectiveModel(sess.sessionId)` 时 `sessionId != 默认槽位 id` 会读该 `sessionId` 的 override 键（阅读 commitDraft 时已写空串 override → 返回 null → 回落 profile 默认模型与强度），行为正确且零改动。

#### C. `AgentLoop` 与回调隔离（`agent/AgentLoop.kt`）

**核心裁决（不改 `MainActivity` 的回调分发、不污染底层 WebView）**：`AgentLoop` 构造函数末尾新增默认参数 `private val readerSink: AgentSink? = null`（既有 `AgentLoop(prefs, svc, http, sink)` 4 参构造全部兼容）：

- 私有路由函数 `private fun out(run: Run): AgentSink = if (run.workspace == WS_READER && readerSink != null) readerSink else sink`。
- `emitDelta(run, extra)` 发给 `out(run).delta(...)`；`execute` `finally` 里的 `sink.done(...)` 改为 `out(run).done(...)`；`emitDegraded(run, ...)` 末尾的 `sink.degraded(...)` 改为 `out(run).degraded(...)`；`pushCards(run)` 的 `sink.confirm(...)` **保持走原 `sink`**（确认卡始终投给 `MainActivity` 全局 `ConfirmCenter`，阅读器里模型若发起写操作确认卡也必须弹给用户；`MainActivity.handleAgentConfirm` 只投 `confirmCenter` 不投 `AgentScreen.onAgentConfirm`，不会双弹）。
- 因为阅读 run 的 delta/done/degraded **只发 `readerSink`**，根本不经过 `MainActivity.AgentSinkProxy`，所以底层 `app.js` 的 `__agentDelta` / `__agentDone` 收不到阅读事件、`AgentScreen` 也收不到，零污染。
- `Run` 增加字段（末尾给默认值）：
  ```kotlin
  inner class Run(
      val id: String, val input: String, val model: String, val effort: String,
      val baseUrl: String, val sessionId: String,
      val workspace: String = WS_DEFAULT,
      val contextBlock: String = ""
  )
  ```
- `send` 重载（保留原 1 参函数委托）：
  ```kotlin
  fun send(text: String): String = send(text, WS_DEFAULT, "")
  fun send(text: String, workspace: String, contextBlock: String): String
  ```
  三参 `send` 校验顺序严格为：`current != null` → `E_BUSY`；`!prefs.configured()` → `E_SYNTAX`；截断 `MAX_INPUT = 8000`；`body.isEmpty()` → `E_SYNTAX`；以上全过才 `val ws = normWorkspace(workspace)`、`val sess = prefs.commitDraft(ws)`；构造 `Run("r" + ..., body, prefs.effectiveModel(sess.sessionId), prefs.effectiveEffort(sess.sessionId), prefs.baseUrl(prefs.provider()), sess.sessionId, ws, contextBlock)` 并启动线程。**`busy` 时绝不调用 `commitDraft`**。
- `execute` 内上下文拼装差异：
  - `svc.sessionStart(run.id, startedAt, run.sessionId, run.workspace)`（4 参默认实现兜底测试桩）。
  - `svc.appendMessage(run.id, "user", run.input, null, startedAt)`（**只落用户问题本身**）。
  - `UserCmd` / mention 处理：`val isReader = run.workspace == WS_READER`；`citationBlock` 计算包在 `if (!isReader)` 里（阅读 run 恒为 `""`），`requestText` 计算 `val requestText = if (isReader) (if (run.contextBlock.isBlank()) run.input else run.contextBlock) else (parsedCmd?.let { UserCmd.expand(it) } ?: run.input)`，`parsedCmd`/`baseRaw` 只在 `!isReader` 时用于 mention 判断（阅读 run 不做 `@` mention 检索，也不把用户问题里的 `/` 展开成命令）。
  - `val turns = ArrayList(ctxb.history(40, run.sessionId))` 后，`val lastUser = turns.indexOfLast { it.role == "user" }`，替换 `turns[lastUser] = turns[lastUser].copy(text = requestText)`（缺则 add `Turn("user", requestText)`）沿用既有代码不变。
- `fun activeWorkspace(): String = current?.workspace ?: WS_DEFAULT`（`current` 已 `@Volatile`，线程安全读）。

#### D. `AgentWiring` 阅读问答接缝（`agent/AgentWiring.kt`）

`AgentWiring` 内新增：
- `private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())`；`private val readerListeners = java.util.concurrent.CopyOnWriteArrayList<ReaderAskListener>()`。
- 内部 `private inner class ReaderLoopSink : AgentSink`：
  - `delta(json)` → 主线程回调（`if (Looper.myLooper() == Looper.getMainLooper()) dispatchDelta(json) else mainHandler.post { dispatchDelta(json) }`，循环快照遍历 `readerListeners` 调 `onReaderDelta(json)`）；`done` 与 `degraded` 同理；`confirm(json)` → `sink.confirm(json)`（兜底转发外部 sink）。
- `loop` 构造改为 `AgentLoop(prefs, svc, http, sink, ReaderLoopSink())`。
- 公开接口与方法（同文件顶层声明 `interface ReaderAskListener` 供外部引用）：
  ```kotlin
  interface ReaderAskListener {
      fun onReaderDelta(json: String)
      fun onReaderDone(json: String)
      fun onReaderDegraded(json: String)
  }
  fun addReaderListener(l: ReaderAskListener) { readerListeners.addIfAbsent(l) }
  fun removeReaderListener(l: ReaderAskListener) { readerListeners.remove(l) }
  fun sendReader(text: String, contextBlock: String): String = loop.send(text, WS_READER, contextBlock)
  // cancel(runId) 复用既有方法；isLoopBusy() 暴露 loop.busy()
  fun isLoopBusy(): Boolean = loop.busy()
  fun activeWorkspace(): String = loop.activeWorkspace()
  fun historyFor(sessionId: String, limit: Int): String = try {
      svc.recentMessages(if (limit <= 0) 40 else limit, sessionId)
  } catch (_: Exception) { "{\"messages\":[]}" }
  fun historySessions(limit: Int, offset: Int, workspace: String = WS_DEFAULT): String = try {
      svc.historySessions(limit, offset, normWorkspace(workspace))
  } catch (_: Exception) { "{\"sessions\":[],\"total\":0}" }
  ```
  （把原 `fun historySessions(limit: Int, offset: Int): String` 直接改为带默认第三参的单函数，不保留两个重载；`AgentScreen` 原两参调用源码兼容且默认 `WS_DEFAULT`。）

#### E. `ReaderScreen` 与 `MainActivity` 的 wiring（谁写）

- `ReaderScreen` **不新增构造参数**（保护 `ReaderThemeTest` 等现有 `newReader` 构造点）。
- `ReaderScreen` 新增 `private var askWiring: AgentWiring? = null` 与 `fun setAgentWiring(w: AgentWiring) { askWiring = w }`。
- `MainActivity.java` **唯一改动**：在 `mountNativeOverlays` 的 `readerScreen = new ReaderScreen(...)` 赋值语句之后，加 **1 行**：`readerScreen.setAgentWiring(agent);`。`agent` 在 `onCreate` 里先于 `mountNativeOverlays` 初始化（基线 `:508` vs `:573` 已核实）；每次 Activity recreate 新建 `ReaderScreen` 并重新绑定，无泄漏、无 static。
- Robolectric 测试直接 `r.setAgentWiring(wiring)` 注入；当 `askWiring == null` 时浮动框照常能打开、输入，点提交时内联 `errorText = "智能体还没准备好，稍后再试"`。

#### F. `AgentScreen` 最小防御改动（`ui/AgentScreen.kt`，6 个既有函数体内局部修改 + 1 个私有 helper）

即使 `readerSink` 已隔离阅读 run 事件，`AgentScreen` 仍做最轻防御（防其它路径直接投带 `workspace` 的事件）：
1. 新增私有函数 `private fun isReaderWsEvent(json: String): Boolean = try { JSONObject(json).optString("workspace", WS_DEFAULT) == WS_READER } catch (_: Exception) { false }`（补 `import com.orangefish.lilcount.agent.WS_DEFAULT`、`WS_READER`）。
2. 在 `onAgentDelta`、`onAgentDone`、`onAgentDegraded` 三个函数 `onMain {` 内第一行加 `if (isReaderWsEvent(json)) return@onMain`（`onAgentConfirm` 不动，确认卡仍由 `confirmCenter` 承载）。
3. `submitText` 中 `if (raw.contains("E_BUSY"))` 分支改为：`toast(if (wiring.activeWorkspace() == WS_READER) "阅读问答进行中，请稍后再试" else "上一轮还没结束")`。
4. `dispatchQueueSend` 中 `if (raw.contains("E_BUSY")) toast("上一轮还没结束")` 改为：`if (raw.contains("E_BUSY")) { if (wiring.activeWorkspace() != WS_READER) toast("上一轮还没结束") }`（阅读 run 占用时静默保留队列项，不弹 toast；既有 `queueEngine.onSendRejected()` 不变，不会自旋重试）。
5. `promptQueueInterrupt` 在 `when (val a = queueEngine.onInterruptRequested(...))` 之前加：`if (wiring.isLoopBusy() && wiring.activeWorkspace() == WS_READER) { toast("阅读问答进行中，请稍后再试"); return }`。
- `AgentUiState.kt` **零修改**（只读复用顶层 `historyTime` 与 `parseHistorySessions`）。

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

1. **会话归属（同书连续问默认同会话，换书或手动「新提问」才开新草稿）**：
   - `ReaderScreen` 持内存字段 `lastAskBookId: String = ""`。打开 `askCard` 时取 `w = askWiring`：
     - 若 `w != null`：令 `wsReaderId = w.prefs.session(WS_READER).sessionId`；若 `!w.prefs.isDraft(WS_READER)` 且 `lastAskBookId.isNotEmpty() && lastAskBookId != bookId`（换了另一本书）→ `w.prefs.newSession(WS_READER)`、`askState.resetForNewSession()`；否则若 `askState.sessionId != wsReaderId || askState.turns.isEmpty()` → 后台线程拉 `w.historyFor(wsReaderId, 40)` 回主线程经 `pairHistoryMessages` 配对后，若非空调 `askState.loadPairs(wsReaderId, pairs)`（若空但当前 `askState.sessionId == wsReaderId && askState.turns.isNotEmpty()` 则保留内存中刚流出尚未落完的 turns，不重载覆盖；若返回空且 `askState.turns` 也无内容则显示空对话输入态）。
     - 更新 `lastAskBookId = bookId`。
     - 效果：同一本书内连续选中问几句自然留在同一会话；不同书自动另起阅读会话不混书籍上下文；用户也可在 `历史 → 新提问` 手动另起新会话。
2. **输入与提交**：
   - `input` 监听 `TextWatcher` 调 `refreshAskButtons()`：`busy = askState.activeRunId != null`；`submitBtn.isEnabled = !busy && input.text.toString().trim().isNotEmpty()`；`submitBtn.alpha = if (submitBtn.isEnabled) 1f else 0.45f`；`submitBtn.text = if (busy) "思考中…" else "提问"`；`cancelBtn.text = if (busy) "停止" else "取消"`。
   - 点 `提问`（仅 enabled 时响应）：
     - `val q = input.text.toString().trim()`；空则忽略。
     - `w == null` → `askState.errorText = "智能体还没准备好，稍后再试"`，渲染错误行。
     - `!w.prefs.configured()` → `askState.errorText = "请先到智能体页设置里填模型 key"`，不发送。
     - `val raw = w.sendReader(q, quote.contextBlock(q))`：
       - `raw.startsWith("ERROR")`：含 `E_BUSY` → `askState.errorText = "主页面正在回答，请稍后再试"`；否则取首行去 `ERROR ...:` 前缀后的可读信息（若含 `还没配好模型` 则用上面的未配置提示）。**保留 `input` 文本不变**、不调 `beginRun`。
       - 成功取 `runId`（非空）→ `askState.beginRun(runId, q, quote.text)`；`askState.sessionId = w.prefs.currentSessionId(WS_READER)`；`input.setText("")`、隐藏软键盘、重建 `threadBox` 视图并滚到底。
3. **流式渲染**：
   - `askCard` 打开期间向 `w` 注册 `ReaderAskListener`（卡片持有 listener 对象引用，关闭时必须 `w.removeReaderListener(listener)`）；收到 `onReaderDelta`：解析 `kind`，`"text"` → 若 `askState.appendDelta(runId, text)` 返回 true 则只更新当前 run 对应的 `aiBubble` 与 `statusLine`（**绝不**对整个 `threadBox` `removeAllViews()`）：令 `aiBubble.visibility = VISIBLE`，调 `AgentMarkdown.bindLive(context, aiBubble, turn.answer.toString(), finalFrame = false, nowMs = android.os.SystemClock.uptimeMillis(), onLinkClick = { url -> showReaderLinkSheet(url) })` 做带节流的流式渲染（节流窗口内返回 false 不重绘是 M1 正常行为，不手动重复触发），同时更新 `statusLine`（`turn.status` 空则隐藏）；`"tool"` → 若 `askState.onToolStatus(runId)` 为 true 只更新状态行文字为 `正在查书…`（**绝不**把工具名、参数或工具返回正文写入 `turn.answer` / `aiBubble`）；`"usage"` 带 note 忽略保持安静。
   - **AI 回答绑定规则（`AgentMarkdown`）**：每轮 `aiBubble` 容器直接在 `threadBox` 中按子 View 下标定位（每轮固定占 3 个槽位：`userBubble` / `aiBubble` / `statusLine`，第 `i` 轮对应 `threadBox.getChildAt(3*i + 1)`，**无需额外 Map 内存**）。新建一轮（`beginRun` 重建 `threadBox`）或从历史恢复（`loadPairs` 后重建 `threadBox`）时，对每个 `answer.isNotEmpty()` 的 turn 调 `AgentMarkdown.bind(context, aiBubble, turn.answer.toString(), streaming = turn.streaming, onLinkClick = { url -> showReaderLinkSheet(url) })`；`answer` 为空则 `aiBubble.visibility = GONE`、不调用 `bind`。
- `onReaderDegraded`：若 `runId` 匹配 `activeRunId` → `askState.errorText = "网络或模型暂时不可用，已保留部分回答"`（若已有 answer 文本则只显示状态不覆盖正文）。
   - `onReaderDone`：`askState.finish(runId, stop, error)` 返回 true 时，对该轮 `aiBubble` 调 `AgentMarkdown.bindLive(context, aiBubble, turn.answer.toString(), finalFrame = true, nowMs = android.os.SystemClock.uptimeMillis(), onLinkClick = { url -> showReaderLinkSheet(url) })`（终帧必重绘，收敛流式未闭合预览态）；随后更新该轮 `statusLine`、调 `refreshAskButtons()`、渲染 `errorText`。
4. **取消 / 停止 / 关闭**：
   - 非 busy 点 `取消`（`tag="reader-ask-cancel"`）：`closeAskCard()`（移除 listener、`removeView(askCard)`、隐藏软键盘、`askCard = null`；`askState` 随卡片销毁；数据库已落库的问答历史保留）。
   - busy 点 `停止`：调 `w.cancel(askState.activeRunId ?: "")`，卡片保持打开，等 `done(stop="cancelled")` 恢复按钮与状态。
   - 右上 `×` / 系统返回键（未开 `linkSheet` 时）：busy 则先 `w.cancel(askState.activeRunId ?: "")`，随后 `closeAskCard()`（`closeAskCard()` 内统一先 `linkSheet?.dismiss(immediate = true); linkSheet = null` 再移除 `askCard`）。

5. **链接点击与确认（与 M1 §3.3 / §4 完全一致口径）**：
   - `AgentMarkdown` 内部只对 `AgentMarkdown.isSafeLink(url) == true`（trim 后忽略大小写为 `http` / `https`）的链接生成可点 `ClickableSpan`；其它 scheme（`javascript:`、`file:`、`content:`、`intent:`、`tel:` 等）不可点、不回调 `onLinkClick`。
   - `ReaderScreen` 新增私有方法 `private fun showReaderLinkSheet(url: String)`（作为 `AgentMarkdown.bind` / `bindLive` 的 `onLinkClick`）与私有字段 `private var linkSheet: BottomSheet? = null`：
     - 入口先 `if (!AgentMarkdown.isSafeLink(url)) return`（双保险白名单校验）与 `if (linkSheet?.isOpen == true) return`（防连点叠弹层）。
     - 结构与文案与 M1 spec §4 逐项一致：标题 `打开外部链接`；`content`（`LinearLayout` VERTICAL）依次放：① 主机名 `TextView`（`Uri.parse(url).host.orEmpty().ifBlank { url }`，`T.font.caption` + `readerColor(T.color.ink2)`）；② 完整 URL `TextView`（`url` 原样，`T.font.caption` + `readerColor(T.color.accent)`，`setTextIsSelectable(true)`，上间距 `dp(T.space.xs)`）；③ 按钮行（上间距 `dp(T.space.m)`，左 `取消` 点击 `dismiss()`、右 `打开链接` `marginStart = dp(T.space.s)`，按钮圆角 `dp(T.radius.chip)`、底色 `readerColor(T.color.surface2)`、文字 `readerColor(T.color.accent)`、`minHeight = dp(T.size.touch)`）。
     - 构造 `BottomSheet(this, "打开外部链接", content, colorOf = { readerColor(it) }) { linkSheet = null }`，赋给 `linkSheet` 后 `.show()`。
     - 点「打开链接」：`if (AgentMarkdown.isSafeLink(url)) { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url))) }.onFailure { Toast.show(this, "无法打开链接") } }`，随后 `linkSheet?.dismiss(); linkSheet = null`（只传该 URL 给系统浏览器，不发应用内网络请求、不预取 URL、不附带阅读上下文）。
6. **阅读工作区历史面板**：
   - 点顶部 `历史`：`askState.activeRunId != null` → `askState.errorText = "先停止这一轮"` 渲染错误行、不切面板；否则 `askState.mode = HISTORY`，`qaPanel.visibility = GONE`、`historyPanel.visibility = VISIBLE`、`footerRow.visibility = GONE`，后台线程拉 `w.historySessions(20, 0, WS_READER)`（卡片代数 `askCardGen` 校验防过期回写），回主线程渲染列表。
   - 列表每行（`tag="reader-ask-history-item"`）显示标题 + `<historyTime> · <count> 条`；点整行 → 后台拉 `w.historyFor(sid, 60)` → 主线程 `w.prefs.openSession(sid, WS_READER)`、`askState.loadPairs(sid, pairHistoryMessages(raw))`、切回 `QA` 模式显示（`quote` 引用卡仍保留当前这次选中的原文供继续追问使用）并滚到底。
   - `新提问`：`w?.prefs?.newSession(WS_READER)`、`askState.resetForNewSession()`、切回 `QA` 模式显示空对话与输入框。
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
| 主页面占用内联错误 | `主页面正在回答，请稍后再试` |
| 阅读 run 占用时主页面主动发送 / 队列打断 toast | `阅读问答进行中，请稍后再试` |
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
| `quoteCard` | 背景 `T.color.surface` 圆角 `T.radius.card`（6dp），padding `T.space.s`（8dp），上 margin `T.space.xs`（4dp）；`quoteTitle` 用 `T.font.micro` + `T.color.ink2`；`quoteSnippet` 用 `T.font.caption` + `T.color.ink3`（上 margin `T.space.xs`） |
| `input` 输入框 | 背景 `T.color.surface` 圆角 `T.radius.card`（paper 下纯白、ink 下深底）；`minLines = 2`、`maxLines = 4`、`gravity = Gravity.TOP or Gravity.START`、`inputType = TYPE_CLASS_TEXT or TYPE_TEXT_FLAG_MULTI_LINE`；文字 `T.font.body` + `T.color.ink`，hint `T.color.ink3`；padding `T.space.m`（12dp）；上 margin `T.space.s`（8dp）；垂直滚动条 `isVerticalScrollBarEnabled = true` |
| 用户气泡 `userBubble` | `T.font.caption` + `readerColor(T.color.ink)`，背景 `T.color.surface` 圆角 `T.radius.card`，padding `T.space.s`，外层包一个 `FrameLayout`（宽 MATCH_PARENT）让气泡 `gravity = END` 右对齐，上 margin `T.space.s` |
| AI 回答容器 `aiBubble` | `LinearLayout(VERTICAL)`，`tag="reader-ask-ai-msg"`，宽 `MATCH_PARENT`、高 `WRAP_CONTENT`，上 margin `T.space.s`，无额外气泡底；内部块级 View 与行内 span 样式全部由 M1 `AgentMarkdown` 按 M1 spec §5 生成 |
| `statusLine` / `errorText` | `statusLine`：`T.font.micro` + `readerColor(T.color.ink3)`；`errorText`：`T.font.caption` + `readerColor(T.color.accent)`，上 margin `T.space.xs`；空文本时 `GONE` |
| 历史行 | 容器垂直 LinearLayout，padding 纵向 `T.space.s`、横向 `T.space.xs`，`minHeight = dp(T.size.touch)`；标题 `T.font.body` + `T.color.ink`（单行省略），副标题 `T.font.micro` + `T.color.ink3` |
| `取消` / `停止` | 透明背景纯文字按钮：`T.font.body` + `readerColor(T.color.ink2)`，`minHeight = dp(T.size.touch)`，左右 padding `T.space.m`，`gravity = CENTER` |
| `提问` 主按钮 | `T.font.caption` + `readerColor(T.color.onAccent)`，背景 `rounded(readerColor(T.color.accent), dp(T.radius.pill).toFloat())`，左右 padding `T.space.l`（16dp）、上下 `T.space.s`（8dp），`minHeight = dp(T.size.touch)`，`gravity = CENTER`；禁用态 `alpha = 0.45f`、启用 `1f` |
| `新提问` / `返回` / `加载更多` | `新提问`：`T.font.caption` + `readerColor(T.color.accent)`；`返回`：`T.font.caption` + `readerColor(T.color.ink2)`；`minHeight = dp(T.size.touch)`；`加载更多`：`T.font.caption` + `readerColor(T.color.accent)` 居中 |
| 动效 | 卡片打开 `alpha 0f→1f` 时长 `T.motion.fast`（140ms），插值 `PathInterpolator(T.motion.ease.x1, T.motion.ease.y1, T.motion.ease.x2, T.motion.ease.y2)`；关闭立即移除（无拖尾）；`reducedMotion`（沿用 `context.reducedMotion()` 若存在，否则不查直接跑 140ms 也可——**统一用 `context.motionDuration(T.motion.fast)` 既有扩展**（`ReaderScrollView`/`ReaderPageView` 已在用 `context.motionDuration`），它会自动处理 reducedMotion）处理时长。选区与手柄无过渡动画、跟手刷新；turn 列表不做逐条入场动画 |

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
| 主页面 run 占用 loop | 阅读 `sendReader` 返回 `E_BUSY`（在 `commitDraft` 之前拦截），浮动框内联提示 `主页面正在回答，请稍后再试`，保留 `input` 文本；用户稍后重试即可 |
| 阅读 run 占用 loop 时主页面操作 | 主页面发送 toast `阅读问答进行中，请稍后再试`；队列泵 `E_BUSY` 不弹 toast 且队列项保留不丢；点队列「打断并发送」被拦截提示，不取消阅读 run |
| 阅读生成中关书 / 返回 / 清数据 / Activity recreate | `close()` 先 `w.cancel(activeRunId)` 再移除 listener 与 `askCard`；`MainActivity` 重建 Activity 时 `readerScreen` 关闭（既有行为），已落库问答可在重开阅读工作区历史里看到；`MainActivity.afterClearAllData` 已调 `readerScreen.close(true)` 自动覆盖 |
| `DataStore == null` / 数据库未就绪 | `SessionStore.sessions` / `recent` 与 `AgentWiring.historyFor` / `historySessions` 走既有空 JSON 兜底（`{"sessions":[],"total":0}` / `{"messages":[]}`），列表显示空态不崩 |
| 阅读历史超 20 条 | 每页 20 条 `加载更多` 去重追加；排序 `updated_at DESC, session_id DESC` 稳定 |
| 升级前 v6 含 `'legacy'` 与多个 R1 会话 | v7 迁移后全部 `workspace='default'`；主页面「历史」条数与标题与升级前完全一致，新增阅读问答不出现在其中 |
| AI 回答含 Markdown 语法（粗体/标题/列表/代码/表格/链接） | 由 `AgentMarkdown` 渲染为块级 View，正常不输出 `**` / `#` / 表格 `|` 定界符（M1 §8.6 已定案的唯一例外：终帧模型本身未闭合的孤立定界符按 CommonMark 保留字面，与聊天页完全一致，不算 bug） |
| AI 回答超 1000 字长文 | 阅读浮动框**不做折叠**，直接完整 `AgentMarkdown.bind` 渲染全部块；`threadScroll` 内部滚动浏览，不用 `renderCollapsedText`、不显示「展开全文」按钮 |
| 工具调用结果 / 工具返回含 Markdown 或注入链接 | 工具正文只影响 `statusLine = "正在查书…"`，绝不追加进 `ReaderAskTurn.answer`；`pairHistoryMessages` 跳过 `role=="tool"` |
| AI 回答含链接 | 仅 `http`/`https` 可点；点击弹 `打开外部链接` `BottomSheet`（`readerColor` 配色）显示主机名与完整 URL；确认 `打开链接` 后 `ACTION_VIEW` 交系统浏览器；非白名单 scheme 不可点；切阅读主题时关闭已开的链接弹层 |
| 与 M1 代码基线先后 | M2 在 M1 合并后开工，基线必有 `AgentMarkdown.kt` 且 `MarkdownMini` 已删；M2 不碰 `addAssistant` / `MarkdownMini`，只在 §8.1 指定的 `AgentScreen` 函数内加过滤与 toast 分支，并仅在必要时给 `AgentMarkdown` 的 `bind`/`bindLive` 加末尾默认 `colorOf` 参数 |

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
- **A10 `AgentPrefs` 双槽位隔离**：
  - `d1 = prefs.commitDraft(WS_DEFAULT)`；阅读初始 `isDraft(WS_READER) == true` 且 `session(WS_READER).sessionId != d1.sessionId`；
  - `newSession(WS_READER)` 后 `currentSessionId(WS_DEFAULT) == d1.sessionId`；
  - `r1 = commitDraft(WS_READER)` 后，`openSession(r1.sessionId, WS_READER)` 不影响 `session(WS_DEFAULT).sessionId`；`newSession(WS_DEFAULT)` 也不改 `session(WS_READER).sessionId`；
  - `openSession(r1.sessionId, WS_DEFAULT)`（跨区打开已属阅读区的会话）不返回 `r1` 所在 active 会话，而是默认区草稿，且 `agent_session` 表不被改成 `r1`。
- **A11 会话历史按工作区过滤**：用 `SessionStore` / `AgentServices` 分别在 `WS_DEFAULT` 写会话 D1、D2，在 `WS_READER` 写会话 R1、R2：
  - `sessions(20, 0, WS_DEFAULT)` 只含 D1、D2；`sessions(20, 0, WS_READER)` 只含 R1、R2；分页 `limit/offset` 与 `total` 正确；同 `updated_at` 时按 `session_id DESC`；
  - `wiring.historySessions(20, 0)`（无第三参默认工作区）不含任何阅读会话；
  - `recent(40, r1Sid)` 只含 R1 消息。
- **A12 `AgentLoop` 上下文块注入、落库分离与 `readerSink` 隔离**（用 `AgentHistoryTest` 式本地 `ServerSocket` SSE 假服务 + 真实 `AgentLoop`）：
  - 调 `loop.send("这段什么意思", WS_READER, ctxBlock)`（假服务返回 SSE 文本流）：
    - `agent_msg` 中 user 消息 `content == "这段什么意思"`（不含 `【阅读选区】`）；`agent_run` 该行 `workspace == 'reader'`；
    - 假服务器收到的请求 JSON 最后一条 user 消息包含书名、章节、选中原文与 `这段什么意思`；
    - `readerSink` 收到 `delta`（text）与 `done`，而传给 `AgentLoop` 的默认 `sink` **收到 0 次** 这次 run 的 delta/done（本例无工具调用默认 sink 完全静默）；
  - 默认 `loop.send("你好")`：`agent_run.workspace == 'default'`，走默认 `sink`，请求体不含 `【阅读选区】`；
  - loop 忙碌时调 `send(text, WS_READER, ctx)` 返回 `ERROR ... E_BUSY`，且阅读槽位仍是原草稿 id、`agent_session` 未新增该草稿落库。
- **A13 `AgentWiring` 转发与监听器生命周期**：向 `wiring.addReaderListener(l)` 注册后，阅读 run 的 delta/done 派发到 `l`（Robolectric `ShadowLooper.idleMainLooper()`）；`removeReaderListener(l)` 后不再收到；`wiring.historySessions(20, 0, WS_READER)` 只返回阅读工作区会话。
- **A14 浮动框闭环与历史面板（Robolectric + 本地 SSE 假服务驱动真实 `AgentWiring`）**：
  - 打开卡片输入问题提交后：`threadBox` 出现 `tag == "reader-ask-user-msg"`（文本为问题本身，不含引用块）与 `tag == "reader-ask-ai-msg"` 的 `LinearLayout`；等待流式回答后 `aiBubble` 内的 Markdown 子 View 文本拼接为模型回答（不含原始 `**` 定界符）；
  - 生成中 `cancelBtn.text == "停止"`，完成后恢复 `取消`；点 `取消` 后 `askCard` 从 `ReaderScreen` 移除；
  - 再次打开卡片点 `历史`（`contentDescription == "阅读问答历史"`）：有数据时 `historyPanel` 显示对应阅读会话标题、主页面默认工作区会话不在其中；无数据时显示 `还没有阅读问答`；点历史行切回 `qaPanel` 且 `userBubble` 数量正确；点 `新提问` 清空 turns 但不清库（历史行数仍在库中）。
- **A15 并发口径 Q7**：
  - 主页面 run 占用 loop 时（先发默认 run 并用慢 SSE 挂住），浮动框点 `提问` → `errorText.text == "主页面正在回答，请稍后再试"`、`input` 原文保留、阅读草稿未落库；
  - 阅读 run 占用 loop 时，主页面 `submitText` 遇 `E_BUSY` toast 为 `阅读问答进行中，请稍后再试`；`dispatchQueueSend` 遇 `E_BUSY` 不弹 toast 且队列项数不变；`AgentScreen` 的 3 个流式回调即使直接喂带 `"workspace":"reader"` 的 JSON 也不改 `state`。
- **A14b 流式 `bindLive` 终帧收敛、链接确认弹层与系统跳转**（Robolectric）：
  - 流式中途分段推送 `"**前半"`、`"后半**"` 后收到 `done`：终帧经 `bindLive(finalFrame = true)` 渲染出的文本完整含 `"前半后半"`，不残留成对 `**` 定界符（终帧不被节流窗口卡住）。
  - 对 `https://example.com/x` 触发链接点击回调后：`ReaderScreen` 内新增标题为 `打开外部链接`（`contentDescription` 或 panel `contentDescription`）的 `BottomSheet` 弹层，内容文本含主机名 `example.com` 与完整 URL，并含文字为 `取消` 和 `打开链接` 的两个按钮；**此时尚未发出 `ACTION_VIEW` Intent**。
  - 点击 `取消` → 弹层关闭、未发 Intent、浮动框 `askCard` 仍打开；再次触发链接并点击 `打开链接` → Robolectric 捕获到 1 个 `Intent.ACTION_VIEW` 且 `data.toString() == "https://example.com/x"` 的启动 Intent，`intent` 不附带书名或选中原文 extra；直接调 `onLinkClick("javascript:alert(1)")` 或构造非 http 链接 → 不弹窗、不发 Intent。
  - 防注入：模拟收到 `"tool"` 类型 delta（携带伪造 Markdown/链接正文）后，`aiBubble` 渲染文本不含该工具内容，`statusLine` 在正文为空时显示 `正在查书…`（正文已非空时保持原回答不变）。
- **A16 既有测试最小更新与全量绿**'

Replace-Once `
  '# 2) 绿态全量单测（真实运行）' `
  @'
# 1b) 定向验证 Markdown / 链接 / 流式断言（实现后）
.\gradlew.bat testDebugUnitTest --tests "com.orangefish.lilcount.ReaderAskSelectionTest" --no-daemon

# 2) 绿态全量单测（真实运行）：§8.5 列出的 6 个既有测试文件仅更新版本号 `6→7` 与必要的新列/新索引期望后，全量 `testDebugUnitTest` 0 失败；新断言在旧代码上验证为红。

### 7.3 自测命令（S2 worker 必须真实跑过并贴原始输出；S1 设计阶段不执行）

在 S2 worktree 根目录 `<repo>` 执行：

```powershell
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
# 期望：diff --name-only 只含 §8.1 白名单文件；MainActivity.java 仅 1 行新增（无其它改动）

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
```

- **模拟器 / 真机冒烟（协调者在合并后执行，S3 评审依据）**：
  1. 左右翻页模式：长按段落 → 只出现 `问 AI` → 拖两手柄调整 → 点 `问 AI` → 页内浮卡输入提交（问题诱导模型用 `**粗体**`、列表与链接回答）→ 回答在浮卡内以 Markdown 块渲染、无 `**` / `#` 原始符号、超 1000 字不折叠 → 点链接先弹「打开外部链接」确认再开系统浏览器 → 同书再选一句追问可见前轮问答；
  2. 滚动模式重复第 1 步；滚走使选区离屏自动取消高亮；
  3. 浮卡点 `历史` 看到阅读会话；回智能体主 tab 点 `历史` 只看默认工作区会话，主聊天能正常发消息、历史不丢；
  4. 关书重开无任何高亮/批注残留；主页面正在回答时阅读页提问提示稍后再试，阅读回答时主页面发送提示稍后再试；
  5. app 墨黑×阅读夜晚、app 墨黑×阅读白天、app 纸白×阅读夜晚、app 纸白×阅读白天四组合 + 360dp 宽度核对无遮挡/低对比（截图不入库，按 §10.4 不含真实账单/Key）。

---

## 8. 影响面（S2 实现契约）

### 8.1 文件所有权与白名单（唯一允许改动的文件）

S2 由 **1 个 pi worker** 串行实现，全部文件归该 worker 独占；不并行拆 worker。

| 文件 | 操作 | 改动内容与归因 |
|---|---|---|
| `app/src/com/orangefish/lilcount/ui/ReaderSelection.kt` | 新增 | `SelLine` / `SelRange` / `SelRect` / `ReaderSelection`（含 `offsetY` 默认参的几何函数与原文提取） |
| `app/src/com/orangefish/lilcount/ui/ReaderAskState.kt` | 新增（纯 Kotlin，**不 import `AgentMarkdown`**） | `ReaderAskMode` / `SelectionQuote` / `ReaderAskTurn` / `ReaderAskState` / `pairHistoryMessages`；只存 `answer: StringBuilder` 文本源与 `pairHistoryMessages` 防注入过滤，视图渲染不放在这里 |
| `app/src/com/orangefish/lilcount/ui/ReaderScreen.kt` | 修改 | 两自绘 View 的选区缓存、手势、高亮与手柄绘制；`selActionBar`、`askCard`（含 `historyPanel` / `qaPanel`）、定位/键盘避让/返回/外部点按拦截、主题换色、关闭清理、`setAgentWiring`；**AI 回答绑定 `AgentMarkdown.bind` / `bindLive`（唯一调用点，新增对 `AgentMarkdown` 的引用，并传 `colorOf = { readerColor(it) }`）** 与链接确认 `showReaderLinkSheet` + `linkSheet: BottomSheet?`（`android.content.Intent` / `android.net.Uri` 标准库直接引用） |
| `app/src/com/orangefish/lilcount/Schema.kt` | 修改 | `USER_VERSION = 7`；`DDL_V7` |
| `app/src/com/orangefish/lilcount/Migration.kt` | 修改 | `migrateV7InTx`；`migrateTo` 加 `if (from < 7)` |
| `app/src/com/orangefish/lilcount/agent/SessionStore.kt` | 修改 | `WS_DEFAULT` / `WS_READER` / `normWorkspace`；`start` 加 `workspace`；`sessions` 加 `workspace` 默认参与 SQL 过滤 |
| `app/src/com/orangefish/lilcount/agent/AgentServices.kt` | 修改 | 2 个带默认实现的接口方法（4 参 `sessionStart`、3 参 `historySessions`） |
| `app/src/com/orangefish/lilcount/agent/AgentServicesImpl.kt` | 修改 | 覆盖上述 2 个方法 |
| `app/src/com/orangefish/lilcount/agent/AgentPrefs.kt` | 修改 | `cur` → `curSlots`；`session` / `currentSessionId` / `isDraft` / `newSession` / `commitDraft` / `openSession` / `resetSession` 加工作区默认参与跨区保护；`openSession` 归属 SQL 查询 |
| `app/src/com/orangefish/lilcount/agent/AgentLoop.kt` | 修改 | 构造参数末尾加 `readerSink: AgentSink? = null`；`Run` 加 `workspace` / `contextBlock`；`send(text, workspace, contextBlock)` 三参重载；`execute` 的 4 参 `sessionStart` 与阅读上下文分支；`delta` / `done` / `degraded` 走 `out(run)`（`confirm` 保持走 `sink`）；`activeWorkspace()` |
| `app/src/com/orangefish/lilcount/agent/AgentWiring.kt` | 修改 | 顶层 `ReaderAskListener` 接口、`readerListeners`、主线程 Handler、`ReaderLoopSink` 内部类、`loop` 传第 5 参；`addReaderListener` / `removeReaderListener` / `sendReader` / `isLoopBusy` / `activeWorkspace` / `historyFor`；`historySessions` 改 3 参默认 `WS_DEFAULT` |
| `app/src/com/orangefish/lilcount/ui/AgentScreen.kt` | 修改（**仅限点名位置**） | 新增私有 helper `isReaderWsEvent` + `onAgentDelta` / `onAgentDone` / `onAgentDegraded` 首行过滤 + `submitText` / `dispatchQueueSend` / `promptQueueInterrupt` 的 `E_BUSY` 分支（**不改函数签名，不碰 `addAssistant` / `MarkdownMini` / 历史弹层 / 队列结构**） |
| `app/src/com/orangefish/lilcount/ui/AgentMarkdown.kt` | **条件修改（仅当 M1 版无配色参数且跨主题撞色时）** | 只允许给 `bind` 与 `bindLive` **末尾追加默认参数** `colorOf: (Int) -> Int = { context.color(it) }`（内部统一用该 `colorOf` 取色）供 `ReaderScreen` 传 `{ readerColor(it) }`；不改 M1 §8.2 既有参数名/类型/顺序，不改 `renderCollapsedText` / `isSafeLink` 签名，不动 `AgentScreen` 对 M1 的调用。若 M1 已支持注入配色，则本文件 **0 行 diff** |
| `app/src/com/orangefish/lilcount/MainActivity.java` | 修改（**仅 1 行**） | `mountNativeOverlays` 中 `readerScreen` 构造赋值之后加 `readerScreen.setAgentWiring(agent);` |
| `app/src/test/java/com/orangefish/lilcount/ReaderAskSelectionTest.kt` | 新增测试 | §7.1 A1–A8 + §7.2 A14 的浮动框 View 交互部分 |
| `app/src/test/java/com/orangefish/lilcount/ReaderWorkspaceTest.kt` | 新增测试 | §7.2 A9–A15 的迁移、工作区、运行时与并发部分 |
| 既有测试最小更新（仅下列 6 个文件） | 修改 | `MigrationV5Test.kt`、`S2MigrationV2Test.kt`、`S2ReconcileTest.kt`、`S3ReaderTest.kt`、`S4MemoryV4Test.kt`、`AgentHistoryTest.kt`（仅限 §8.5 的版本与 schema 断言） |

**禁止改动**：除上表「条件修改」外，绝不碰 `AgentMarkdown` 其它函数；禁止碰 `AgentUiState.kt`、`T.kt`、`tokens.xml`、`values-night/tokens.xml`、`BottomSheet.kt`、`StateView.kt`、`Scheme.kt`、`BackDispatcher.kt`、`SettingsPage.kt`（`ClearDataOps.TABLES` 已含 `agent_run` / `agent_msg` / `agent_session` / `pref`，新列随表清空，无需改）、`app/build.gradle.kts`、根 `build.gradle.kts`、`settings.gradle.kts`、`AndroidManifest.xml`、`app/assets/**`、`docs/**`、`PROJECT.md`、`AGENTS.md`。若 `AgentPrefs` 加默认参导致 Kotlin 编译或 Robolectric 既有断言失败，只允许按 R1 兼容语义修实现，**不得放宽/删除既有业务断言**（§8.5 版本号除外）。

### 8.2 精确函数签名汇总（worker 开工前须原样复述，实现不得改签名）

```kotlin
// SessionStore.kt 顶层
const val WS_DEFAULT = "default"
const val WS_READER = "reader"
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

// ReaderAskState.kt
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

// M1 AgentMarkdown.kt 既有接缝（只调用，禁止破坏以下签名；来自 design/agent-markdown/spec.md §8.2）：
// internal object AgentMarkdown {
//     fun bind(context: Context, container: LinearLayout, text: String, streaming: Boolean,
//              onLinkClick: (String) -> Unit)   // 若按 §5 最小扩展，仅在末尾加 colorOf: (Int) -> Int = ...
//     fun bindLive(context: Context, container: LinearLayout, text: String, finalFrame: Boolean,
//                  nowMs: Long, onLinkClick: (String) -> Unit): Boolean
//     fun isSafeLink(url: String): Boolean
// }
// M2 不使用 renderCollapsedText；ReaderScreen 内私有接缝：
private fun showReaderLinkSheet(url: String)
// 字段：private var linkSheet: BottomSheet? = null

// ReaderScreen.kt 与两个正文 View（测试可访问签名）
// ReaderScreen:
fun setAgentWiring(w: AgentWiring)
// ReaderPageView / ReaderScrollView（测试用 selectAt 触发选区、用 selRange 断言、clearSelection 清理）：
internal fun selectAt(x: Float, y: Float): Boolean
fun clearSelection()
var selRange: SelRange?
var selectionColor: Int
var handleColor: Int
// 测试定位 selActionBar 用固定私有字段名或遍历 tag="reader-sel-action"：tag 为稳定契约。

// SessionStore.kt
fun start(runId: String, at: Long, sessionId: String = "legacy", workspace: String = WS_DEFAULT)
fun sessions(limit: Int, offset: Int, workspace: String = WS_DEFAULT): String

// AgentPrefs.kt
fun session(workspace: String = WS_DEFAULT): SessionState
fun currentSessionId(workspace: String = WS_DEFAULT): String
fun isDraft(workspace: String = WS_DEFAULT): Boolean
fun newSession(workspace: String = WS_DEFAULT): SessionState
fun commitDraft(workspace: String = WS_DEFAULT): SessionState
fun openSession(sessionId: String, workspace: String = WS_DEFAULT): SessionState
fun resetSession(workspace: String? = null)

// AgentServices.kt（均带默认实现）
fun sessionStart(runId: String, at: Long, sessionId: String?, workspace: String)
fun historySessions(limit: Int, offset: Int, workspace: String): String

// AgentLoop.kt（构造函数第 5 参：private val readerSink: AgentSink? = null）
fun send(text: String): String
fun send(text: String, workspace: String, contextBlock: String): String
fun activeWorkspace(): String

// AgentWiring.kt（顶层接口 ReaderAskListener）
interface ReaderAskListener {
    fun onReaderDelta(json: String)
    fun onReaderDone(json: String)
    fun onReaderDegraded(json: String)
}
fun addReaderListener(l: ReaderAskListener)
fun removeReaderListener(l: ReaderAskListener)
fun sendReader(text: String, contextBlock: String): String
fun isLoopBusy(): Boolean
fun activeWorkspace(): String
fun historyFor(sessionId: String, limit: Int): String
fun historySessions(limit: Int, offset: Int, workspace: String = WS_DEFAULT): String
```

### 8.3 接缝与 wiring 责任分配

- **全部由本 M2 单个 pi worker 编写**，无跨 worker 接缝；内部模块接线如下：
  1. **持久层**：`Schema` / `Migration`（列+索引）→ `SessionStore`（`workspace` 过滤与写入）→ `AgentServices`（默认方法兼容测试桩）→ `AgentServicesImpl`（转调）。`DataStore.kt` **不改**（其迁移框架已自动执行 `Migration.migrateTo` 并在事务内写 `PRAGMA user_version = Schema.USER_VERSION`）。
  2. **会话偏好**：`AgentWiring.prefs` 唯一实例（`AgentScreen` 已 `wiring.prefs` 共用），其 `curSlots` 保证阅读与默认草稿/active 会话隔离；override 键沿用 `agent.sess.model/effort.<sessionId>` 无需迁移。
  3. **流式事件单向路由**：`AgentLoop` 按 `run.workspace == WS_READER` 把 `delta/done/degraded` 路由到 `readerSink`（`AgentWiring.ReaderLoopSink`）→ `mainHandler` 派给当前注册的 `ReaderAskListener`（浮动框）；`confirm` 始终走原 `sink`（`MainActivity.AgentSinkProxy` → 全局 `ConfirmCenter`）；阅读 run 完全不经过 `AgentSinkProxy` 的 `postJs` 与 `AgentScreen` 回调。`AgentScreen` 内再叠加 3 个入口防御过滤。
  4. **阅读器桥接**：`MainActivity` 仅 `readerScreen.setAgentWiring(agent)` 1 行注入；`ReaderScreen` 持 `askWiring` 引用，浮动框打开时 `addReaderListener`、关闭/清理时 `removeReaderListener`（必须成对，防止 listener 泄漏累积导致重复渲染）。
  5. **Markdown 渲染接线（M2 worker 写，仅在 `ReaderScreen.kt`）**：`ReaderAskTurn.answer`（`StringBuilder`）是唯一文本源；新建/恢复 turn 调 `AgentMarkdown.bind`，流式 `text` delta 调 `AgentMarkdown.bindLive(finalFrame = false, nowMs = SystemClock.uptimeMillis(), …)`，`onReaderDone` 调 `bindLive(finalFrame = true, …)`（三者 `colorOf` 传 `{ readerColor(it) }`——若 M1 原生支持配色参数则沿用原名传参，否则按 §8.1 加默认参后同名传入）。`onLinkClick` 统一回调 `{ url -> showReaderLinkSheet(url) }`。`ReaderAskState.kt` 不引用 `AgentMarkdown`，`AgentScreen.kt` 不新增任何 `AgentMarkdown` 引用。
  6. **`selActionBar` 定位**：`ReaderScreen` 收到 `onSelChanged(range, rects, dragging)` 时：`range == null || rects.isEmpty() || dragging || controlsOn || askCard != null` → `selActionBar.visibility = GONE`；否则测量/布局后设 `selActionBar` 的 `FrameLayout.LayoutParams`（`WRAP_CONTENT`），`leftMargin = ((first.left + last.right - selActionBar.measuredWidth)/2f).roundToInt().coerceIn(padL, width - selActionBar.measuredWidth - padL)`，纵向 `top = first.top - barHeight - gap` 若 `< topSafeLimit` 则改为 `last.bottom + gap`，写回 `topMargin` 并 `requestLayout()`、`visibility = VISIBLE`。点击 `selActionBar`：取 `pageView.selRange ?: scrollView.selRange`（取当前激活 View 的）算 `text = ReaderSelection.extractText(lines, range, 1200)`，`anchorTop = rects.first().top`，构造 `SelectionQuote(bookId, bookTitle, chapter, chapterTitle(), text, anchorTop)`，调 `clearTextSelection()` 后 `openAskCard(quote)`。

### 8.4 与 M1（聊天 Markdown）的串行契约（防两个 worker 撞 `AgentScreen.kt`）

1. **串行硬门禁（用户已定）**：**M2 必须在 M1 合并进主分支并跑绿单测之后才开工**（M2 直接调用 M1 的 `AgentMarkdown`，基线里必须有 `ui/AgentMarkdown.kt` 与 commonmark 依赖）。两者绝不并行开 worker 改 `ui/AgentScreen.kt` 或会话层。
2. **对 `AgentScreen.kt` 与 M1 渲染代码的边界**：M2 在 `AgentScreen.kt` 只做 §8.1 点名的流式回调过滤与 `E_BUSY` 分支；**绝不触碰** `addAssistant`（M1 重写后的版本）、**绝不引用或恢复** `MarkdownMini`（M1 已删除）。M2 对 `AgentMarkdown.kt` 默认 0 行改动，仅当跨主题撞色时按 §5 / §8.1 允许给 `bind`/`bindLive` 加末尾默认参数 `colorOf`（须同时跑绿 `AgentMarkdownTest`）。
3. **禁止全文件格式化**：两个 worker 都不允许对 `AgentScreen.kt` 跑 ktlint / IDE Reformat Code，只提交点名函数所在行的局部 diff，保持最小冲突面。
4. **会话层归属**：M1 需求纯展示（`PROJECT.md §12.32 M1`），不应改 `Schema` / `Migration` / `SessionStore` / `AgentPrefs` / `AgentLoop`。M2 会话层所有权按本 spec 执行；若 M1 spec 也声明改会话层，仍由协调者按串行顺序后派者合并前者 main 基线开工，禁止同批并行。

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

### 8.7 改动上限（`git diff --numstat` 新增行上限与逐项归因）

| 分项 | 新增行上限 | 归因说明 |
|---|---:|---|
| `ReaderSelection.kt`（新） | ≤ 165 | 6 个纯函数含逐字宽命中、代理对夹取、CJK/ASCII 词选、矩形计算、码点截断与 `offsetY` 折算 |
| `ReaderAskState.kt`（新） | ≤ 120 | `contextBlock` / `shortSnippet`、`ReaderAskState` 状态机与 `pairHistoryMessages` JSON 配对纯函数 |
| `ReaderScreen.kt`（改） | ≤ 490 | 两个自绘 View 对称选区逻辑与高亮/手柄绘制（约 +185），`selActionBar` 与定位/手势拦截（约 +45），浮动框 View 构建、`AgentMarkdown.bind`/`bindLive` 接线、历史面板/分页与键盘避让（约 +215），`showReaderLinkSheet` 外链确认弹层（约 +45） |
| `Schema.kt` + `Migration.kt` | ≤ 32 | 版本号、`DDL_V7`、幂等补列回填建索引 |
| `SessionStore.kt` | ≤ 30 | 常量/归一化、`start` 多一列、`sessions` 主查询与 total 子查询加 `workspace=?` |
| `AgentServices.kt` + `AgentServicesImpl.kt` | ≤ 24 | 2 个默认接口方法与 2 个 override |
| `AgentPrefs.kt` | ≤ 85 | `curSlots` 哈希表替换单 `cur`、7 个方法加默认参、跨工作区 `openSession` 校验查询 |
| `AgentLoop.kt` | ≤ 65 | 构造 `readerSink`、`Run` 两字段、`send` 重载、阅读分支 `contextBlock`/`citationBlock` 跳过与 `out(run)` 分流 |
| `AgentWiring.kt` | ≤ 90 | `ReaderAskListener`、`ReaderLoopSink`、主线程 Handler 派发、公开方法调整 |
| `AgentScreen.kt` | ≤ 36 | 1 个私有 helper + 3 个流式入口过滤 + 3 处 `E_BUSY` 文案/静默分支 |
| `MainActivity.java` | ≤ 2 | `readerScreen.setAgentWiring(agent);` 1 行（预留最多 2 行余量） |
| `AgentMarkdown.kt`（**条件项**，仅跨主题撞色加默认 `colorOf` 参数时） | ≤ 30 | 2 个方法加末尾默认参并替换内部取色点；不撞色则为 0 行 |
| **生产合计硬上限** | **≤ 1169 行新增**（删除 ≤ 100 行，主要来自 `AgentPrefs` 单 `cur` 改槽位） | 分项上限为主控指标，单分项超支须逐项解释；生产总新增超 1169 必须先 `escalation` 征得协调者同意 |
| **测试合计** | **≤ 680 行新增** | `ReaderAskSelectionTest.kt` ≤ 360（A1–A8b + A14/A14b 浮动框 Markdown 与链接确认弹层断言）；`ReaderWorkspaceTest.kt` ≤ 305（A9–A15，含本地 SSE 假服务精简写法）；既有 6 文件最小改动 ≤ 15 新增（原地替换行不计净增） |

### 8.8 假设（错了先停手并 `escalation`）

1. 基线为 **M1 已合并进 main 之后**的主分支：`ui/AgentMarkdown.kt` 存在、`MarkdownMini` 已删除、commonmark 0.21.0 依赖已就绪，且 `Schema.USER_VERSION` 为 6（M1 不改 Schema / `user_version`）。若 M1 先合并时 schema 已非 6，先 `escalation` 由协调者/设计确认版本顺延，不自行改版本规则。
2. `Paint.getTextWidths` 与 `measureText` 在 Robolectric（sdk=34）和真机下可用；若 Robolectric 返回字宽全 0，`hitTest` 与 `highlightRects` 统一回退到 `paint.measureText(line.text, 0, i)` 前缀宽度差（`paint` 已在现有 `ReaderThemeTest` 跑通 `breakText`），不得硬编码固定字宽蒙混。
3. `MainActivity.mountNativeOverlays` 调用点在 `agent` 初始化之后（基线 `:508` vs `:573` 已核实）；`readerScreen` 每次 recreate 重建，`setAgentWiring` 不会持有旧 Activity（`AgentWiring` 内部 `prefs` 使用 `applicationContext`；`ReaderScreen` 在 Activity destroy 时 `readerScreen = null` 释放对 `AgentWiring` 的引用，且浮动框 `close()` 已解注册 listener，不会把 `ReaderScreen` 泄漏进 `AgentWiring` 的静态/长生命周期列表——`AgentWiring` 由 `MainActivity.retainedAgent` 跨 recreate 持有，**因此浮动框关闭与 `ReaderScreen.close()` / `onDetachedFromWindow()` 必须 `removeReaderListener`**，漏解注册会泄漏旧 `ReaderScreen`）。
4. 主页面队列泵不会 0ms 自旋重试：`AgentScreen` 的 `dispatchQueueSend` 在 `E_BUSY` 分支已调 `queueEngine.onSendRejected()`，队列只在 run 结束或用户操作时再次触发（基线已核实）。

### 8.9 拍板状态与未决问题

- **已拍板定稿（用户已确认，不再询问）**：
  - **Q3**：`agent_run` 加 `workspace` 列（v7，旧行全归 `'default'`）+ `AgentPrefs` 双槽位；阅读历史在**浮动框内「历史」面板**查看，主页面历史只查默认工作区。
  - **Q5**：选区限当前页 / 当前已加载 segment 内跨行跨段，不跨页不跨章不跨 segment，图片不可选；翻页/切章/重排/滚离屏幕即失效。
  - **Q6**：文案定稿为顶部 `问 AI`、占位 `就选中内容提问…`、左下 `取消`（生成中 `停止`）、右下 `提问`（生成中 `思考中…`）；视觉示意 `mock/index.html` 造型用户已认可（卡片造型不变，AI 回答区内部渲染升级为 Q8 的 `AgentMarkdown` 块级容器）。
  - **Q8（新增，用户明确指定）**：阅读浮动框 AI 回答复用 M1 `AgentMarkdown`（`bind` / `bindLive`），不用纯文本 `TextView`、不用 `renderCollapsedText` 折叠、不拼工具结果；链接仅 `isSafeLink` 白名单可点，点击先弹与 M1 相同的「打开外部链接」确认 `BottomSheet` 再 `ACTION_VIEW` 交系统浏览器。详见 §0、§0.2、§1.2、§2.1、§3.2、§5、§6、§7（A8b / A14b）、§8.1–§8.7。
- **仍未拍板（暂按现有推荐保留，协调者拿到用户答复后另行通知，S2 派单前须确认最终口径）**：
  - **Q4** 阅读上下文与引用展示：暂保留推荐——携带「书名 + 章节名 + 选中原文（≤1200 码点）」随每轮提问注入当轮模型请求，`agent_msg` 只落用户问题文本；浮动框顶部固定引用卡展示原文前 80 字摘要。（用户关注上下文污染与问答质量；协调者正在解释「只注入当轮、不落历史」，后续可能仅把 `MAX_QUOTE_CHARS` 从 1200 调小如 400，注入结构不变；若截断上限调整，只需同步改 `ReaderSelection.MAX_QUOTE_CHARS` 常量与 §2.5 / §6 / §7 中的 1200 字面值。）
  - **Q7** 并发口径：暂保留推荐——全局 `AgentLoop` 单 run、互不打断并提示稍后再试。（用户质疑「两个工作区为什么打架」；协调者正在解释单 loop 限制，**若用户改判为「阅读问答走独立 loop / 独立 run 并发」**，须先重做 `AgentLoop` 运行时并发、事件按 loop 实例或 runId 隔离分发、`AgentScreen` 与阅读各自的 busy 判定及回调路由设计并更新 §2.6 / §7 A12/A15；未收到协调者明确改判通知前 worker 不得自行改多 loop。）