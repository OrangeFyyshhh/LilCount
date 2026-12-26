# S1 设计 · 智能体聊天 Markdown 文档式展示（M1）

> 唯一实现依据（合同）。渲染对象是 ASSISTANT 正文（`finalAnswerOf(row.items)`），**工具结果永不进 Markdown（防注入口径不变）**。
> 硬约束第 0 条：基准视口 390×844，同时覆盖 360×800；墨黑（`ink`）/ 纸白（`paper`）双主题；只用 `T.kt` 既有 token 与 `Ui.kt` 既有 helper；不加字体、不加图标库、不加 WebView / 前端框架、不加远程图片加载、代码块不加「复制」按钮；列表项不做逐条入场动画；本项无动效（流式重排直接替换视图，时长 0ms）。
> 本设计以排版规则为主，不出 `shots/`（纯既有 token 的文档流排版，无新控件造型；S3 评审按 §5 与 §7 断言核查双主题与 360dp）。

---

## 1. 入口与页面

- 入口：底部 tab「agent」进入 `AgentScreen`，消息列表 `listView` 中每个 `AgentRow.Run` 的最终回答（`finalAnswerOf(row.items)` 返回的 ASSISTANT 消息）即为渲染对象。
- 导航 / 返回行为不变：
  - 不新增页面、tab、深链。点击链接弹出外链确认底部弹层（复用既有 `BottomSheet`，挂在本页 `this: FrameLayout`）。
  - 外链确认弹层打开时按系统返回：走既有 `regOverlay`（`BackDispatcher.LEVEL_OVERLAY`）分支，插在 `meterSheet` 分支之后、`else -> false` 之前；不抢占 `activeConfirm` 确认卡、历史弹层、仪表弹层（同屏不会同时打开，链接弹层只在点击链接后出现）。`onDetachedFromWindow` 释放该弹层（比照 `meterSheet`）。
  - 确认后调系统浏览器（`Intent.ACTION_VIEW`），不在应用内打开 WebView，不经过 `AgentHttp` / OkHttp，不触发模型请求。App 内返回栈不变。
- 与 `AgentUiState` 的关系：**零改动**。`onDelta` / `flushPendingToLive` / `onDone` / `rowsGen` / `pending` 缓冲逻辑一律不动，本项只改 View 绑定层。

---

## 2. 结构

以下为原生 View 骨架（非 DOM，属性与 tag 命名即契约），挂在 `bindRun` 现有 `addAssistant(root, it)` 位置，`root`（行外层 `LinearLayout`）其余子项顺序不变：

```
AgentRow.Run root (LinearLayout VERTICAL)
├─ 用户气泡 TextView（不动）
├─ ThoughtLineView（不动，tag = TAG_THOUGHT）
├─ AssistantBody 容器 bodyBox (LinearLayout VERTICAL, width=MATCH_PARENT, height=WRAP_CONTENT, gravity=START)
│  ├─ tag = TAG_LIVE（字符串值固定仍为 "agent_live_body"）
│  ├─ 非折叠态 / 流式态：0..N 个块级 View（顺序与顶层 AST Block 一致，跳过空段落）
│  │  ├─ Paragraph / Heading → TextView（含可点链接时 movementMethod = LinkMovementMethod）
│  │  ├─ BulletList / OrderedList → LinearLayout(VERTICAL)
│  │  │  └─ ListItem row → LinearLayout(HORIZONTAL): marker TextView + content LinearLayout(VERTICAL)（item 内块与嵌套列表递归挂 content 内）
│  │  ├─ BlockQuote → LinearLayout(HORIZONTAL): quoteBar View + quoteBody LinearLayout(VERTICAL)（递归挂块）
│  │  ├─ FencedCodeBlock / IndentedCodeBlock → codeBox LinearLayout(VERTICAL, rounded(T.color.surface2, T.radius.card))
│  │  │  ├─ langLabel TextView（仅 FencedCodeBlock 创建；始终占 1 行 micro 高度，无语言时填 " "）
│  │  │  └─ HorizontalScrollView(isHorizontalScrollBarEnabled=false, overScrollMode=OVER_SCROLL_NEVER)
│  │  │     └─ codeText TextView（不折行，逐字代码文本）
│  │  └─ TableBlock（commonmark-ext-gfm-tables）→ 外框容器（背景 surface、hairline 边线）
│  │     └─ HorizontalScrollView(isFillViewport=true, isHorizontalScrollBarEnabled=false)
│  │        └─ TableLayout(isStretchAllColumns=true, isShrinkAllColumns=false)
│  │           └─ TableRow × R → cell TextView × C
│  │  （ThematicBreak → divider View，高 hairline()）
│  └─ 折叠态（仅 !streaming 且满足折叠阈值且未展开）：只挂 1 个子 View = 折叠预览 TextView（maxLines=T.size.msgCollapsedMax，ellipsize=END）
├─ 展开 / 收起 TextView（不动：文案、contentDescription、点击切换 expandedMessages、adapter.notifyDataSetChanged() 全部保持）
├─ 已停止 + 继续 行（不动）
├─ 未完成 行（不动）
└─ 未保存 · 重试 行（不动）
```

补充约束：

- 所有 AssistantBody 子 View 不设置 `id` 资源（不新增 `res/values/ids.xml`），测试通过类型、`tag`、文本与 span 断言定位。
- `TAG_LIVE`（`"agent_live_body"`）挂在 `bodyBox`（`LinearLayout`）上；原 `updateLiveBubble()` 里 `child.findViewWithTag<TextView>(TAG_LIVE)` **必须同步改为 `findViewWithTag<LinearLayout>(TAG_LIVE)`**，不允许再当 `TextView` 强转（否则运行时 `ClassCastException`）。这是 S2 必改点，评审重点核查。
- 链接点击由 `ClickableSpan` 提供；非链接正文 `setTextIsSelectable(true)` 保持可长按选择复制。含链接的 `TextView` 在 `setTextIsSelectable(true)` **之后**设置 `movementMethod = LinkMovementMethod.getInstance()`，保证链接可点。
- `InlineSpan` 组合：粗体、斜体、删除线、行内代码背景、链接色与下划线可叠加共存；粗体 + 斜体同时存在时用自定义 `FontStyleSpan`（继承 `MetricAffectingSpan`，同时设置 bold/italic mask）或等效合并方式，**禁止叠两个 `StyleSpan` 导致后者覆盖前者**（见 §5）。

---

## 3. 交互与状态

### 3.1 状态与触发源

| 状态 | 触发 | AssistantBody 行为 | 其余区域 |
|---|---|---|---|
| 流式中 `m.streaming == true` | `flushPendingToLive()` 有新文本 → `updateLiveBubble()` | 用 §3.2 节流与块复用重渲 Markdown；**不折叠**（`collapse` 仍为 false） | `ThoughtLine`、计时、仪表照旧由 ticker 刷新 |
| 流式完成 / 停止 / 超时 / 截断 `m.streaming == false` | `onAgentDone` 后 `notifyDataSetChanged` 触发绑定；或 `tool` / `usage` 事件使消息脱离 streaming | **立即做一次完整终帧渲染**（不受 80ms 节流限制），按终帧规则输出未配对定界符字面量；状态行照旧 | `已停止`+`继续`、`未完成`、`未保存 · 重试`、toast、`expandedRuns` 不变 |
| 长回复折叠 | `!m.streaming && !expanded && (lineCount > T.size.msgCollapsedMax \|\| m.text.length > T.size.msgMax)` | 只挂 1 个折叠预览 `TextView`（`maxLines = T.size.msgCollapsedMax`、`ellipsize = END`、正文 `T.font.body`/`T.color.ink`、行距 1.35、可选择），文本来自 `renderCollapsedText`（§4） | 下方按钮文案与点击逻辑逐字不动 |
| 展开 | 点「展开全文（约 X 字）」→ `expandedMessages.add(m.id)` | 完整块级渲染，无行数上限、无内层垂直滚动 | 按钮变「收起」 |
| 主题切换 / 重建 | 既有 `retainForRecreate` 重建 `AgentScreen` | 按当前 Context 的 `T.color.*` 重新绑定；颜色 span / 背景色每次新建，**不跨主题缓存带颜色的 CharSequence 或 Drawable** | `ThoughtLine`、输入框、滚动位置按既有逻辑 |

### 3.2 流式节流、块复用与尾帧兜底（Q2 定案）

不改 `AgentUiState`，在 `AgentScreen` + `AgentMarkdown` 绑定侧实现：

1. **节流**：live 气泡重渲最小间隔 `LIVE_RENDER_INTERVAL_MS = 80L`（终帧 `finalFrame=true` 或 `streaming=false` 不受节流限制，立即渲染）。距上次渲染 `< 80ms` 时跳过本次 Markdown 重绘（`m.text` 继续在 `AgentUiState` 累积，下一拍合并绘制）；`followBottom` 为 true 时 `scrollToBottom()` 仍照常调用，贴底行为不变。
2. **自适应退避**：记录最近一次实际渲染耗时 `lastCostMs`，下次间隔取 `maxOf(80L, minOf(400L, lastCostMs * 4))`，上限 `LIVE_RENDER_MAX_INTERVAL_MS = 400L`，防止超长回复单帧耗时过长卡主线程。
3. **顶层块增量复用**：`bind` / `bindLive` 解析当前 `text` 得到顶层 `Node` 列表后，对每个顶层块计算指纹字符串 `blockKey(node, streaming)`（含节点类名、块内纯文本、`Heading.level`、`OrderedList.startNumber`、fence `info`）。与 `container.getChildAt(i).tag` 保存的上次 `blockKey` 比较：相同则**保留原 View 不动**，不同则在该位置替换为新 View，末尾多余子 View 移除。
   - 效果：已输出完成的上文块不重绘；流式期间主要只重建最后一个段落 / 代码块 / 表格块。
   - 折叠预览那个 `TextView` 的 `tag` 不要写成块指纹，以免与非折叠态子 View 的块复用逻辑混淆（可在 `bind` 开始时若容器正处于折叠模式则直接 `removeAllViews()`，或给折叠模式单独记录 tag 状态）。
4. **未闭合语法规则（仅 `streaming == true` 的渲染副本生效；`AgentMessage.text` 永远不改一字）**：
   - 换行归一化：渲染前把 `\r\n` 归一为 `\n`（仅渲染副本；折叠阈值 `lineCount` 计算仍按现状）。
   - **未闭合代码块**：CommonMark 允许 EOF 闭合 fenced code，直接渲染为代码块，不显示围栏 ` ``` ` / `~~~`，代码内部逐字显示。若文档最后一行 trim 后只是 1～2 个 `` ` ``（或 `~`）（围栏还没输满 3 个字符的纯符号行），流式渲染时暂不显示这最后一行；满 3 个进入 `FencedCodeBlock` 后自然成为代码块。最终态（`streaming=false`）绝不隐藏。
   - **未闭合表格**：当最后一个顶层块是 `Paragraph`、其最后一行 `trimStart()` 以 `|` 开头且包含 ≥2 个未转义 `|`、而 CommonMark 尚未将其识别为 `TableBlock` 时，流式渲染副本**暂不输出这最后一行**（前文照渲），等分隔行到达变成 `TableBlock` 后按表格渲染；若下一行到来证明它不是表格（非分隔行），该行恢复作为普通段落行渲染。非流式态不隐藏。已识别为 `TableBlock` 后，缺尾 `|` 或少列的末行由 CommonMark 补空单元格，直接渲染进表格，不闪烁竖线。
   - **未闭合行内标记（`**` / `__` / `~~` / `` ` `` / 单个 `*` `_`）**：利用 CommonMark 已配对闭合定界符、未配对定界符落在 `Text` 字面节点里的事实，只对**全文最后一个非空 `Text` 叶子节点**（不在 `Code` / `Link` 内）做预览收敛：
     在该 `Text` 节点字面量中，从后往前找最后出现的候选起始定界符（优先双字符 `**`/`__`/`~~`，其次反引号 run，再次单 `*`/`_`；候选要求其后紧跟非空白字符，单 `*`/`_` 还要求其前一个字符为空格或行首），若找到则该定界符本身不输出、其后到该 `Text` 末尾的文字以对应 span（粗体 / 粗体 / 删除线 / 等宽行内代码 / 斜体）输出，**不往源文本追加假闭合符**。
     - 效果：`**加` → 显示「加」（粗体），不闪 `**`；`前文 **加` → 显示「前文 加」；`` `foo `` → 显示 `foo`（行内代码样式，无反引号）；闭合符到达后文本内容不变。
     - `5 * 3`、`x * y` 这类运算符后跟空格，不满足「后紧跟非空白」条件，正常显示 `*` 不误吞。
     - 若到流结束仍未闭合，`streaming=false` 的终帧按标准 CommonMark 输出字面量（不吞字，见 §6）。
     - **跨块边界（空行分段）的未配对定界符不做流式收敛**（R2 评审定案）：CommonMark 的强调 / 代码定界符**不能跨块配对**，块边界之前出现的未配对 `**` / `__` / `~~` / `` ` `` / `*` / `_` 之后**永远不可能再闭合**，终帧必然是字面量；因此流式期间同样按字面量显示，与终帧一致——既不吞字，也不出现「先隐藏、结束时又冒出来」的反向闪动。收敛只作用于**同一块内**仍有可能闭合的尾部未配对定界符。
     - **单 `*` / `_` 的「行首」判定必须看真实前一个可见字符**（R2 评审定案）：不得把「所在 `Text` 节点的下标 0」当作行首，必须检查该节点在段落中的前一个兄弟 / 前序叶子节点末尾字符（是否为空白、换行，或它确实就是段落首字符）。`5*3*4`、`a_b_c` 这类无空格运算符 / 标识符场景**不得吞掉 `*` / `_`**。
   - **链接未闭合**：`[文字](未完` 尚未形成 `Link` 节点时按普通段落文本显示；形成 `Link` 节点后立即变为链接样式。不截断半截 URL（避免 URL 字符先消失再出现的跳动）。
   - Setext 标题（`Title\n===`）与 `---` 分界：沿用 CommonMark 解析，不做额外猜测；`---` 本身渲染为分割线 `View`，不显示 `---` 字符。

### 3.3 链接交互（Q4 定案）

- 只给 `http` / `https` scheme（忽略大小写）生成可点 `ClickableSpan`（`isSafeLink(url)` 用 `android.net.Uri.parse(url).scheme?.lowercase()` 判断，trim 后非空）；其它 scheme（`javascript:`、`file:`、`content:`、`intent:`、`tel:` 等）与相对链接只显示为下划线普通文本（`T.color.ink2`），**不可点击、不发 Intent**。
- 点击链接 → 弹出外链确认 `BottomSheet`（结构见 §4），确认后执行 `runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }`，失败 toast「无法打开链接」，随后关闭弹层。
- 不自动打开、不在后台预取 URL、不把聊天上下文附进 Intent（只传该 URL 本身给系统浏览器）。

---

## 4. 文案

渲染器本身**不新增解释性句子、不加前缀标签、不加「代码块 / 表格 / 引用」标题栏**；只输出 Markdown 语义映射后的文本与既有状态文案：

| 位置 | 最终文案 / 字符 |
|---|---|
| 无序列表 marker | `•`（沿用原 `MarkdownMini` 的 `•`，放在独立 marker TextView，不拼进正文 TextView） |
| 有序列表 marker | `<n>.`（`n` 从 `OrderedList.startNumber`（默认 1）起按 item 序号递增，如 `1.`、`2.`；纯十进制，不加千分位） |
| 代码块语言行 | `info?.trim()?.substringBefore(' ')?.take(24).orEmpty()`；为空时填单个空格 `" "` 占位（不显示「代码」「复制」等字样） |
| 分割线 / 引用 / 代码围栏 / 标题 `#` / 表格 `|` 与分隔行 | **不输出任何 Markdown 定界字符**（代码字面量内部与行内代码内部的字符原样保留除外） |
| 折叠按钮 | 完全沿用现状：收起时 `展开全文（约 $approx 字）`（`m.text.length >= 1000` 时 `Locale.US` `"%.1fk"`，否则十进制原长度），展开时 `收起`；`contentDescription = text` |
| 状态行 | 完全沿用现状：`已停止`、`继续`（`contentDescription = "继续生成"`）、`未完成`、`未保存 · 重试`；SYSTEM 错误行的 `复制` 不动 |
| 外链确认弹层标题 | `打开外部链接` |
| 外链确认弹层按钮 | 次按钮 `取消`；主按钮 `打开链接`；无浏览器可处理时 toast `无法打开链接` |

外链确认弹层精确结构（避免实现歧义）：

- `BottomSheet(this, "打开外部链接", content) { linkSheet = null }`；
- `content`（`LinearLayout` VERTICAL）内依次 3 个子 View：
  1. 主机名 `TextView`：`Uri.parse(url).host.orEmpty().ifBlank { url }`，`T.font.caption` + `T.color.ink2`；
  2. 完整 URL `TextView`：文本即 `url` 原样，`T.font.caption` + `T.color.accent`，`setTextIsSelectable(true)`，上间距 `T.space.xs`；
  3. 按钮行 `LinearLayout(HORIZONTAL)`：「取消」（点击 `dismiss()`）、「打开链接」，上间距 `T.space.m`，「打开链接」`marginStart = T.space.s`（按钮样式参照 `SettingsPage` 弹层内既有按钮，圆角 `T.radius.chip`、底色 `T.color.surface2`、文字 `T.color.accent`，最小高度 `T.size.touch`）。

`renderCollapsedText(text: String): CharSequence`（折叠态预览文本）规则：

- 复用同一 CommonMark AST（`streaming=false` 口径）展开为纯文本：软/硬换行 `\n`、顶层块间 `\n`、列表项前加 `• ` / `n. `（折叠预览在单一 TextView 内用文字 marker 保留列表可读性）、引用内容不加 `>`、代码内容原样、表格按行输出且同行单元格之间用两个空格 `"  "` 分隔（**绝不输出 `|` 分隔符与 `|---|` 分隔行**）、行内样式不加 `**` 等符号。
- 空回复（`m.text` 为空或纯空白）：AssistantBody 为空容器（0 个子 View，高度 0），不显示空白占位框、不崩溃；若 `m.stopped` 等状态行存在仍照常显示状态行。

---

## 5. 视觉（只引用既有 token）

所有颜色一律用 `c.color(T.color.xxx)`，所有尺寸用 `c.dp(T.space.xxx / T.radius.xxx / T.size.xxx)` 或 `c.hairline()`，字体一律走 `applyFont(token, colorRes)`（字体族固定 `T.font.family` = 等宽，**不新增 `FontToken` 尺寸、不新增字体文件**）。

| 元素 | 字体 token / span | 颜色 token | 间距 / 背景 / 形状（全部既有 token） |
|---|---|---|---|
| 正文段落 Paragraph | `applyFont(T.font.body, T.color.ink)`（15sp/400），行距 `setLineSpacing(0f, 1.35f)` | `T.color.ink` | 顶层相邻块间距：`topMargin = T.space.s`（首块 0）；无底色，左对齐 |
| H1 | `applyFont(T.font.num, T.color.ink)`（20sp/600）+ 粗体合并 | `T.color.ink` | `topMargin = T.space.m`（首块 0） |
| H2 | `applyFont(T.font.title, T.color.ink)`（18sp/700） | `T.color.ink` | `topMargin = T.space.m`（首块 0） |
| H3 | `applyFont(T.font.body, T.color.ink)` + 粗体 span | `T.color.ink` | `topMargin = T.space.m`（首块 0） |
| H4–H6 | `applyFont(T.font.body, T.color.ink2)` + 粗体 span | `T.color.ink2` | `topMargin = T.space.m`（首块 0） |
| 行内粗体 `**` `__` | 合并 `FontStyleSpan` bold（weight≥700 的标题内沿用粗体即可） | 继承所在块文字色 | — |
| 行内斜体 `*` `_` | 合并 `FontStyleSpan` italic | 继承所在块文字色 | — |
| 删除线 `~~` | `StrikethroughSpan`（可与粗/斜体共存） | 继承所在块文字色 | — |
| 行内代码 `` ` `` | `TypefaceSpan(T.font.family)` + `BackgroundColorSpan` | 背景 `c.color(T.color.surface2)`，字色 `c.color(T.color.ink)` | 原生 `BackgroundColorSpan` 即可，不自定义圆角 Drawable |
| 链接 `http(s)` | `UnderlineSpan` + `ClickableSpan` | `T.color.accent` | 无底色块 |
| 非 http(s) 链接文本 | `UnderlineSpan` | `T.color.ink2` | 不可点 |
| 无序列表 marker | `applyFont(T.font.body, T.color.ink2)`，文本 `•` | `T.color.ink2` | marker 列固定宽 `c.dp(T.space.l)`（16dp）+ 右间距 `T.space.xs`（4dp），每层嵌套在 item content 列内递归，故每深一层自然右移 20dp |
| 有序列表 marker | `applyFont(T.font.body, T.color.ink2)`，文本 `<n>.` | `T.color.ink2` | marker `TextView` 宽 `WRAP_CONTENT`、`minWidth = c.dp(T.space.l)`，右间距 `T.space.xs`（保证 `10.` 不折行） |
| 列表项内容 | 同段落 `T.font.body` / `T.color.ink` | `T.color.ink` | 同级相邻 item `topMargin = T.space.xs`（首 item 0）；item 内多个块按块间距 `T.space.s`；嵌套列表作为 item 内容列的子块 |
| 引用块 BlockQuote | 内部段落 `T.font.body`（字号同正文） | 文字 `T.color.ink2` | 外层横向：左侧竖条 `View` 宽 `c.dp(T.space.xs)`、背景 `T.color.line`；右侧内容列 `paddingStart = T.space.m`（12dp）；块级 `topMargin = T.space.s`（首块 0） |
| 代码块外框 | — | 背景 `T.color.surface2` | `rounded(c.color(T.color.surface2), c.dp(T.radius.card).toFloat())`（圆角 6dp） |
| 代码语言行 | `applyFont(T.font.micro, T.color.ink3)`（11sp/500） | `T.color.ink3` | 左右 padding `T.space.m`（12dp），上 padding `T.space.xs`（4dp）；无语言填 `" "` 保证行高恒定 |
| 代码正文 | `applyFont(T.font.body, T.color.ink)`，`setTextIsSelectable(true)`，不折行 | `T.color.ink` | 内层 `HorizontalScrollView` 横向滚动；代码 TextView 左右 padding `T.space.m`（12dp）、下 padding `T.space.s`（8dp）、上 padding `T.space.xs`（4dp）；行距 1.3 |
| 表格单元格文字 | `applyFont(T.font.body, T.color.ink)`；表头叠加粗体 span | 字色 `T.color.ink` | 表头单元格背景 `T.color.surface2`，数据单元格背景 `T.color.surface`；单元格 padding 左右 `T.space.s`（8dp）、上下 `T.space.xs`（4dp） |
| 表格外框与网格 | — | 外框线 `T.color.line2`、网格线 `T.color.sep` | 外层 `FrameLayout`（背景 `T.color.surface`，内嵌 `HorizontalScrollView` 以 hairline margin 露出 1 圈网格线或直接外框不画边线只留底色，定案用简单做法：外框容器背景 `T.color.surface2`、`padding = c.hairline()`，内部 `TableLayout` 背景 `T.color.sep`、单元格右/下 margin `c.hairline()` 形成细线）；`HorizontalScrollView`（`isFillViewport = true`） |
| 表格列宽与对齐 | GFM 对齐：默认/`LEFT` → `Gravity.START`，`CENTER` → `Gravity.CENTER`，`RIGHT` → `Gravity.END` | — | 单列 `maxWidth = (resources.displayMetrics.widthPixels * 0.6f).toInt()`（沿用 `AgentScreen` 已有的屏幕比例上限写法，列内文字自然折行），`minWidth = c.dp(T.space.xxl * 2)`（64dp） |
| 分割线 ThematicBreak | — | 背景 `T.color.sep` | `View` 高 `c.hairline()`，宽 `MATCH_PARENT`，上下 `margin` 各 `T.space.s`（8dp） |

墨黑 / 纸白主题核对（既有 `tokens.xml` / `values-night/tokens.xml`，经既有主题机制切换，本项不改主题映射）：

- 正文 `ink` on `bg`：对比度约 18:1；`ink2` 对 `bg`/`surface`/`surface2` 对比度高于 `ink3`；`ink3` 已由 `BwThemeTest.assertContrast` 保证对上述三种底色 ≥ 4.5；代码块 `surface2` 上的 `ink` 对比度 ≥ 15:1；链接 `accent` 是黑白的极值色，对比度最高。
- 新增验收断言：在 Robolectric 中分别以墨黑（默认 `@Config(sdk = [34])`）与纸白（参照 `BwThemeTest` 的 `@Config(sdk = [34], qualifiers = "night")`）构建渲染结果，遍历 AssistantBody 子树所有 `TextView` 的文字颜色与背景色（含行内 `BackgroundColorSpan` 的 `surface2` 底色）检查 WCAG 对比度 ≥ 4.5，且文字色 R=G=B 灰阶。

---

## 6. 空态 / 异常 / 边缘

1. **残缺 / 非闭合语法安全（不抛异常、不吞字）**：
   - 非流式最终渲染以 CommonMark 解析结果为准：能配对的定界符全部转为样式且不显示定界符；**语法本身不成立而残留的字符**（如孤立的 `"**"`、`"3 * 4"`、无分隔行的 `"| A | B |"`、`"未闭合 [链接"`）属于模型输出的字面内容，原样保留文本，绝不删除。验收 1 的「不出现原始符号」针对闭合/合法的 Markdown 语法；任务假设 1 的「不吞字」优先于「强行抹掉孤立符号」。
   - 流式期间第 3.2.4 条的临时隐藏只作用于当前帧渲染副本，`AgentMessage.text` 原封不动；一旦 `streaming=false` 立即按终帧规则全量渲染，绝不把流式预览字符串写回 `m.text` 或持久化存储。
   - 渲染器入口整体 `try/catch` 兜底（捕获 `RuntimeException`）：一旦底层解析器或 AST 遍历对畸形输入异常，降级为纯文本放进单个 `TextView`（`text.replace("\r\n", "\n")` 原样输出，不做删字符替换），保证不崩聊天页、不丢字。
2. **HTML / 注入防护**：
   - `HtmlBlock` / `HtmlInline` 不执行、不解析为 HTML、不交给 WebView，按 AST 字面内容纯文本输出（防吞字）。
   - `Link` 的 `destination` 只接受 `http` / `https` 可点，其余 scheme 不可点；渲染链接时不发起任何网络请求（不经过 OkHttp / `AgentHttp`）。
   - `Image`（`![alt](url)`）不加载远程图片、不发请求，只渲染 alt 子节点的纯文本；若 alt 为空则不生成占位文字。
   - **工具结果隔离不变**：`AgentRow.Run` 中只有 `finalAnswerOf(row.items)` 返回的 ASSISTANT 消息走 `AgentMarkdown`；`TOOL_CALL` / `TOOL_RESULT` 继续只出现在 `ThoughtLineView` 既有折叠步骤中，SYSTEM 消息仍走 `addSystemRow`（纯文本）。本项不得把任何 `TOOL_RESULT.toolResult` 送进渲染器。
3. **超长输入与性能上界**：
   - CommonMark 解析器为线性时间设计，本渲染器不对全文做回溯正则扫描；行内预览收敛只看最后一个 `Text` 节点。
   - 主线程单帧上界靠节流保证：流式重渲间隔 `≥ max(80ms, minOf(400ms, lastCostMs*4))`；块级复用使未变块不重建 View。
   - 单条超长回复（例如 20k 字符或 100 行代码块）在非流式展开时一次性完整渲染（不截断字符）；**折叠态默认只构造一个含 `renderCollapsedText` 的 `TextView`（`maxLines=12`），禁止先建完整块树再靠 `maxLines` 裁切**（避免长回复折叠时主线程建几十上百个子 View）。
4. **360dp 与刘海 / 挖孔**：
   - 360dp 宽下列表左右各 `T.space.l`（16dp）内边距后正文宽 328dp（390dp 时为 358dp）；表格、代码块超宽部分只在自身 `HorizontalScrollView` 内横向滚动，**不撑宽 `ListView` item、不把整行顶出屏幕、不出现横向整页滚动**。
   - 刘海 / 挖孔沿用 `AgentScreen` 既有 `applyInsets()` / `listView` 内边距机制，本项不改 `applyInsets()`。
5. **极端内容**：0 字节正文、仅换行、10 万字符无空格长串（正文 TextView 原生折行；代码块横向滚动）、RTL 混排（沿用系统 BiDi）、Emoji / 生僻字（系统字体回退，不指定新字体文件）、`\r\n` 换行、代码块内含缩进反引号或更长围栏（CommonMark 按围栏长度匹配处理）。
6. **非目标（本期不做）**：任务列表复选框交互（`- [ ]` 按 CommonMark 默认字面 `[ ]` 显示）、数学公式 LaTeX 渲染、远程/本地图片加载、脚注扩展、代码语法高亮多色配色（只用黑白灰 token）、代码块一键复制按钮（用户明确不要）。

---

## 7. 验收标准

### 7.1 可判定验收条件（对应任务 6 条）

- **A1（全语法文档式渲染，无原始符号）**：用 §7.2 `FULL_SAMPLE` 对非流式渲染结果（容器视图树 + `parse` AST）断言：
  - AST 顶层块类型顺序为：`Heading(1)`, `Heading(2)`, `Heading(3)`, `Paragraph`, `OrderedList`, `BlockQuote`, `FencedCodeBlock`, `TableBlock`, `ThematicBreak` 共 9 个顶层块；第 5 个 `OrderedList` 的 `startNumber == 1` 且含 2 个 `ListItem`，第 1 个 `ListItem` 内含嵌套 `BulletList`（2 项），第 2 个 `ListItem` 内含嵌套 `OrderedList`（1 项）。
  - 渲染后除代码块 `codeText` 与行内代码字面量外，所有 `TextView` 文本拼接后**不包含** `"**"`、`"~~"`、`"# "`、`"##"`、`"```"`、行首 `"> "`、`"---"`、表格 `|` 分隔行（注意表格单元格 `收入 | 其他` 里的单个转义竖线是合法内容，断言针对表格外文本不含 `|`、表格内不含 `---` / `:---` 分隔行）。
  - 标题字号分别对应 `T.font.num.sizeSp`（H1，20sp）、`T.font.title.sizeSp`（H2，18sp）、`T.font.body.sizeSp`（H3，15sp 带粗体 span）。
  - 无序列表 marker 文本为 `•`，有序列表 marker 为 `1.`、`2.`；嵌套列表的 marker 布局 x（相对 AssistantBody 左缘，可在 Robolectric `layout()` 后测，或直接断言嵌套列表位于父 `ListItem` content 子列内且 content 列宽受限 / padding 正确）位于父级右侧。
  - 表格渲染为 `TableLayout` + 3 个 `TableRow`（1 表头 + 2 数据行）× 2 个单元格；表头有粗体 span；第 2 列对齐 `Gravity.END`、第 1 列 `Gravity.START`；单元格文本含 `12.5`（粗体）、`3.2`（等宽），无 `---` 分隔行。
  - 代码块外层背景色 == `c.color(T.color.surface2)`，语言行文本为 `kotlin`，代码 TextView 文本为 `"val sum = a + b // 代码原样"`（仅去掉末尾单个换行符）；代码块内**没有**文本为 `"复制"` 或 `contentDescription` 含 `"复制"` 的 View。
  - 链接文字 `官网` 上有 `ClickableSpan`（或自定义链接 span，可在测试中通过 `ClickableSpan` 或 `URLSpan` 子类识别）且文本不含 `https://`；`[脚本](javascript:alert(1))` 的 `脚本` **没有**可点链接 span。
- **A2（流式实时渲染 + 未闭合不闪半截符号 / 不炸版）**：用 Robolectric 驱动真实 `AgentScreen`（沿用 `AgentHistoryTest` / `S4AgentRefreshTest` 的 `AgentWiring` 测试模式）或直接向 AssistantBody 调用 `bind`（`streaming=true`），并单测 `bindLive`：
  - 输入 `"**加"` → 容器可见文本拼接 == `"加"` 且无 `"*"`，带粗体 span；再输入 `"**加粗**"`（闭合）→ 可见文本仍为 `"加粗"` 带粗体 span。
  - 输入 `"```kotlin\nval a = 1"`（围栏未闭合）→ 已出现代码块容器，可见文本不含 ```` ``` ````，包含 `"val a = 1"`，语言行显示 `kotlin`；补全闭合围栏后代码文本与容器高度类型不变。
  - 流式输入 `"前文\n| A | B |"`（缺分隔行）→ 可见文本含 `"前文"`，不含 `"|"`；追加 `"\n| --- | --- |\n| 1 | 2"` → 出现 `TableLayout`，含 `A`/`B`/`1`/`2` 单元格文本，无 `|`。另一条分支：从 `"前文\n| A | B |"` 追加 `"\n普通文字"` → 文本恢复含 `"| A | B |"`（不吞字）。
  - 输入 `` "`abc" `` → 可见文本为 `"abc"` 不含 `` ` ``；输入 `"3 * 4"` → 可见文本保持 `"3 * 4"`；输入 `"---"` 单独成行 → 出现分割线 View，可见文本为空。
  - 终帧（`streaming=false` 或 `bindLive(..., finalFrame=true)`）对永不闭合的 `"末尾 **未闭合"` 输出包含字面 `"**未闭合"`（不吞字）。
  - 节流断言：用 `nowMs = 1000L` 调 `bindLive(..., finalFrame=false, nowMs=1000L)` 返回 true，紧接着 `nowMs = 1030L` 调第二次返回 false（未重绘），到 `nowMs = 1100L`（距上次渲染 ≥80ms）再调返回 true；`finalFrame = true` 在 `nowMs = 1010L` 调也返回 true。
- **A3（无代码复制按钮）**：`AssistantBody` 子树内任何 `TextView` 文本 != `"复制"`，所有子 View `contentDescription` 均不含 `"复制"`。SYSTEM 错误行的「复制」不受此断言影响（只扫 AssistantBody 子树）。
- **A4（折叠、状态行、ThoughtLine、防注入不变）**：
  - 13 行非流式正文默认折叠：AssistantBody 只有 1 个子 `TextView` 且 `maxLines == T.size.msgCollapsedMax`（12），下方存在以 `展开全文（约 ` 开头的按钮；`performClick()` 并 `shadowOf(Looper.getMainLooper()).idle()` 后，AssistantBody 含块级子 View、按钮文本变 `收起`；再点恢复折叠。折叠按钮字数格式（如 `1.2k`）与现状一致。
  - `stop=cancelled` → 显示「已停止」「继续」（`contentDescription="继续生成"`）；`stop=timeout` / `truncated` → 显示「未完成」；`AgentMessage(unsaved=true)` 绑定 → 显示「未保存 · 重试」。
  - `ThoughtLineView` 仍存在于每个 `AgentRow.Run` 行中；构造含 `TOOL_RESULT`（`toolResult` / `text` 含 `"**工具秘密**"`）与 ASSISTANT（`"正常回答"`）的 run，AssistantBody 子树中不出现 `"工具秘密"`，也不出现来自 `TOOL_RESULT` 的粗体 span。
- **A5（墨黑 / 纸白双主题与 token）**：两套主题下遍历 AssistantBody 子树所有文字与背景（含行内代码 `BackgroundColorSpan` 底色），文字对背景对比度 ≥ 4.5，所有文字色 R=G=B 灰阶；`git diff` 确认 `T.kt`、`tokens.xml`、 `values-night/tokens.xml` 零改动。
- **A6（新断言旧代码变红 + 既有测试全绿 + 渲染器单测）**：
  - `AgentMarkdownTest.kt` 覆盖渲染器：标题多级、嵌套有序/无序列表、引用、代码块语言标记、分割线、链接 scheme 白名单、行内代码、表格（含转义 `\|`、对齐、残缺行）、粗/斜/删除线组合、未闭合语法（流式 vs 终帧）、畸形输入不抛异常、折叠预览不含定界竖线、链接确认弹层按钮流程。
  - **写入式验证（必须先红后绿，贴原始输出）**：
    - 红测直接针对**现有 `AgentScreen` 已有的 UI 行为**编写（放在 `AgentMarkdownTest.kt` 的一组 `@Test` 里，基线提交上无需引用尚不存在的 `AgentMarkdown` 类即可编译运行）：
      1. 非流式 ASSISTANT 文本含 `"# 标题"` → 断言屏幕 ASSISTANT 正文区域没有 `"# 标题"` 字面文本且字号为 `T.font.num.sizeSp`（旧代码 `MarkdownMini` 原样吐 `# 标题` 且字号是 `body` 15sp → **必红**）；
      2. 非流式 ASSISTANT 文本为合法 GFM 表格 `"| A | B |\n| - | - |\n| 1 | 2 |"` → 断言正文 View 树中出现 `TableLayout` 或不存在含 `"|"` 的 TextView（旧代码把含 `|` 的行原样 monospace 输出 → **必红**）；
      3. 流式 `m.streaming = true` 文本含 `"**加粗**"` → 断言 `TAG_LIVE` 区域文本不含 `"**"` 且带粗体 span（旧代码 `if (m.streaming) text = m.text` 直出 `**加粗**` → **必红**）。
    - 把以上基线红测先跑 `gradlew.bat :app:testDebugUnitTest --tests "com.orangefish.lilcount.AgentMarkdownTest"`（此时类里其余纯 `AgentMarkdown` 单测可放在实现后再追加，或在基线用一个不引用新类的临时 `AgentMarkdownRedTest.kt` 跑完留输出后并入 `AgentMarkdownTest.kt` 并删除临时类）。**推荐做法：新建 `AgentMarkdownTest.kt` 时第一组红测只用现有公开 API 写，先跑基线确认 3 条红（AssertionError / 视图未找到），再把渲染器细粒度测试补进同一个文件，最后跑全绿。** 回执中贴基线失败原文与实现后通过输出（路径按 §10.4 脱敏）。
    - 既有测试全绿：完整 `:app:testDebugUnitTest` 0 失败。

### 7.2 标准测试样例 `FULL_SAMPLE`（契约固定，测试与评审共用）

````markdown
# 一级标题
## 二级标题
### 三级标题

正文含 **加粗**、*斜体*、~~删除线~~、`行内代码` 与 [官网](https://example.com/docs) 链接，以及不合规 [脚本](javascript:alert(1))。

1. 第一项
   - 嵌套子项甲
   - 嵌套子项乙
2. 第二项
   1. 嵌套有序一

> 引用一句话
> **引用重点**

```kotlin
val sum = a + b // 代码原样
```

| 名称 | 数值 |
| :--- | ---: |
| 收入 \| 其他 | **12.5** |
| 支出 | `3.2` |

---
````

补充说明：CommonMark 列表缩进规则下，上面「2. 第二项」下面 3 空格缩进的 `1. 嵌套有序一` 属于第 2 个 `ListItem` 的子列表（因 marker `2. ` 宽 3 列，缩进 3 空格即对齐第 2 项内容列）；测试按「嵌套列表挂在对应父 `ListItem` 的 content 列内」断言，不把缩进宽度写死成猜测值。

---

## 8. 影响面与 S2 实现契约

### 8.1 文件改动清单（只允许这些）

| 文件 | 改动性质 | 归属 |
|---|---|---|
| `app/build.gradle.kts` | 仅 `dependencies { }` 块加 3 行 `implementation("org.commonmark:...:0.21.0")`（见 §8.3）；**不改** `compileOptions`、`isMinifyEnabled`、Manifest 读取、`versionCode` / `versionName` | Gradle 配置属 `AGENTS.md §4` 串行公共文件：由协调者本人直接改（仅 3 行），或与 Manifest / 版本号无关地单独串行合入，**不交给与生产 worker 并行的第二个 worker 同时改** |
| `app/src/com/orangefish/lilcount/ui/AgentMarkdown.kt`（新建） | Markdown 解析、AST → 块级 View 绑定、行内 span、流式稳定化预览、块复用、折叠预览文本 | 单个 S2 worker |
| `app/src/com/orangefish/lilcount/ui/AgentScreen.kt` | 只改 `addAssistant` 正文 View 构建、`updateLiveBubble()` 不再 `TextView.append` 而是调用 `AgentMarkdown.bindLive`、`TAG_LIVE` 查找类型改为 `LinearLayout`、外链确认弹层 `linkSheet` 字段 + `registerBack()` 一个分支 + `onDetachedFromWindow` 清理；删除底部旧 `object MarkdownMini` | 同一个 S2 worker（不拆并行；worker 禁止 git 写操作，`AGENTS.md §2.4`） |
| `app/src/test/java/com/orangefish/lilcount/AgentMarkdownTest.kt`（新建） | 渲染器 + 流式 + 折叠 + 双主题 + 链接确认 Robolectric 单测 | 同一个 S2 worker |

明确不改：`AgentUiState.kt`、`ThoughtLineView.kt`、`T.kt`、`tokens.xml`、`Ui.kt`、`BackDispatcher.kt`、`AndroidManifest.xml`、任何 `localStorage` / SQLite / `save()` / 版本号 / R8 / proguard 文件。不新增任何 `res/` 资源。`app/build.gradle.kts` 若由协调者改，worker 在自己的工作区实现时可先由协调者把 3 行依赖放进主分支供 worker 同步，或 worker 在本地临时加同样 3 行用于自测（不得 commit），交回时在 `worker_done` 里说明 `build.gradle.kts` 是否已在本地 diff 中。

### 8.2 接缝函数签名（Kotlin，包名 `com.orangefish.lilcount.ui`）

```kotlin
// AgentMarkdown.kt
internal object AgentMarkdown {
    const val LIVE_RENDER_INTERVAL_MS: Long = 80L
    const val LIVE_RENDER_MAX_INTERVAL_MS: Long = 400L

    /** 解析纯逻辑入口：供单测与内部复用，永不抛异常（内部 catch 降级为含单个 Paragraph(Text) 的 Document）。 */
    fun parse(text: String, streaming: Boolean): org.commonmark.node.Node

    /** 完整块级绑定到容器（按 §3.2 顶层块 blockKey 复用未变子 View）；子块 View.tag 写入块指纹字符串。 */
    fun bind(
        context: android.content.Context,
        container: android.widget.LinearLayout,
        text: String,
        streaming: Boolean,
        onLinkClick: (String) -> Unit
    )

    /** 流式节流入口：非终帧按距上次渲染间隔节流，返回本次是否真正执行了重绘；终帧必重绘。 */
    fun bindLive(
        context: android.content.Context,
        container: android.widget.LinearLayout,
        text: String,
        finalFrame: Boolean,
        nowMs: Long,
        onLinkClick: (String) -> Unit
    ): Boolean

    /** 折叠预览纯文本：无 Markdown 定界符、无表格竖线。 */
    fun renderCollapsedText(text: String): CharSequence

    /** 链接白名单：仅 http/https（trim 后忽略大小写）返回 true。 */
    fun isSafeLink(url: String): Boolean
}
```

`AgentScreen` 内 wiring（全部由同一个 S2 worker 写，协调者负责派发、改 `build.gradle.kts` 与合并）：

- `addAssistant(root, m)`：
  - `lineCount` / `expanded` / `collapse` 表达式**逐字保持现状**。
  - 创建 `bodyBox = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; tag = TAG_LIVE }`。
  - `collapse` 为 true 时往 `bodyBox` 加一个折叠预览 `TextView`（`applyFont(T.font.body, T.color.ink)`、`setLineSpacing(0f, 1.35f)`、`maxLines = T.size.msgCollapsedMax`、`ellipsize = TextUtils.TruncateAt.END`、`setTextIsSelectable(true)`、`text = AgentMarkdown.renderCollapsedText(m.text)`），并将 `bodyBox.tag = TAG_COLLAPSED`（新常量字符串 `"agent_body_collapsed"`）；非折叠态保持 `bodyBox.tag = TAG_LIVE`（`"agent_live_body"`）——`updateLiveBubble` 只找 `TAG_LIVE` 自然只命中非折叠态，彻底无冲突，也不需要在 `R` 里新增任何 id 资源。
  - 非 `collapse` 时调 `AgentMarkdown.bind(c, bodyBox, m.text, streaming = m.streaming, onLinkClick = ::showLinkSheet)`。
  - 展开按钮、`已停止` / `继续`、`未完成`、`未保存 · 重试` 代码**原样保留**。
- `updateLiveBubble()`：
  - 找到当前 live `msg` 与对应可见 `Run` 行里的 `bodyBox = child.findViewWithTag<LinearLayout>(TAG_LIVE) ?: return`，调 `AgentMarkdown.bindLive(c, bodyBox, msg.text, finalFrame = false, nowMs = android.os.SystemClock.uptimeMillis(), onLinkClick = ::showLinkSheet)`；`followBottom` 时照旧 `scrollToBottom()`。
  - `bindLive` 的节流状态（上次渲染时间戳、上次耗时 `lastCostMs`）存在 `AgentMarkdown` 内部的 `WeakHashMap<LinearLayout, LiveState>`（私有，弱键），**禁止使用无资源 id 的 `View.setTag(Int, Any)` 重载**（Android 会抛 `IllegalArgumentException`）。节流时间戳只在 `bindLive` 内读写；`bind()` 做块级绑定时**同步重置该容器在 `WeakHashMap` 中的上次渲染时间为 `0L`**，保证切回流式或终帧时不被旧节流窗口卡住。`bodyBox` 内只有顶层块直接子 View 的 `tag` 用于存 `blockKey`，更深层子 View 一律不设 `tag`（避免与 Android 视图树遍历或复用冲突）。
- 新增私有方法 `private fun showLinkSheet(url: String)` 与字段 `private var linkSheet: BottomSheet? = null`：
  - `registerBack()` 的 `regOverlay` `when` 中，在 `meterSheet?.isOpen == true` 分支后加 `linkSheet?.isOpen == true -> { linkSheet?.dismiss(); true }`（注意：`BottomSheet.dismiss()` 内部若异步回调 `onClosed`，需确认 `linkSheet` 引用清理不阻塞下次打开；直接 `linkSheet?.dismiss(); linkSheet = null; true` 更稳妥，`BottomSheet` 自身有 `closedFired` 保护）。
  - `onDetachedFromWindow()` 中 `linkSheet?.dismiss(); linkSheet = null`。

### 8.3 Gradle 依赖与库选型定案（Q1）

- **选型**：`org.commonmark` `commonmark` **0.21.0**（纯解析 AST，不带任何 HTML/WebView/View 渲染逻辑），扩展只加两个官方 GFM 模块：
  ```kotlin
  implementation("org.commonmark:commonmark:0.21.0")
  implementation("org.commonmark:commonmark-ext-gfm-tables:0.21.0")
  implementation("org.commonmark:commonmark-ext-gfm-strikethrough:0.21.0")
  ```
  `settings.gradle.kts` 已配 `mavenCentral()`，无需改仓库配置。
- **为什么锁 0.21.0 而不选最新版或 Markwon（2026-12-26 实测证据）**：
  1. 字节码兼容：本项目 `app/build.gradle.kts` 的 `sourceCompatibility` / `targetCompatibility` / `jvmTarget` 都是 **Java 8（1.8）**，且 `isMinifyEnabled = false`（不开 R8）。实测下载 jar 读取 class major version：0.22.0 / 0.24.0 / 0.31.0 / 0.33.0 的 `Parser` 均为 **major 55（Java 11）**；**0.21.0** 三个 jar 实测均为 **major 51（Java 7）**，本机 D8 8.10.9 可直接处理，无需改 `compileOptions` / `jvmTarget`（避开串行公共区与 D8 Java 11 输入风险）。
  2. 依赖纯净与许可证：三个 0.21.0 jar 的 POM 均无 compile/runtime 传递依赖（只有 test scope），合计约 **200 KB**（170,750 + 19,604 + 11,351 字节）。许可证为 **BSD-2-Clause**（`commonmark-parent` POM 声明 `BSD 2-Clause License`），允许随闭源 APK 分发（保留版权/许可声明义务属于常规开源合规，不改仓库 LICENSE 文件）。
  3. 不选 Markwon 4.6.2：它是 AAR 且绑定旧分叉 `com.atlassian.commonmark:commonmark:0.13.0` 与 `androidx.annotation:1.1.0` 传递依赖，表格/删除线还要额外 AAR 插件，定制黑白 token 表格网格、块级 View 复用与流式防闪烁更受框架约束。
- **本机可获取性（2026-12-26 实测）**：
  - 本机 Gradle 依赖缓存 `~/.gradle/caches/modules-2/files-2.1` **尚无** `org.commonmark` 缓存。
  - 本机 Clash `127.0.0.1:7890` 当前**未监听**（临时设 `HTTP_PROXY` / `HTTPS_PROXY` 访问 Maven Central 报「目标计算机积极拒绝」）；**直连（不设代理、显式 `-Proxy $null`）访问 `https://repo.maven.apache.org/maven2/` 返回 HTTP 200**，三个 0.21.0 jar 与 POM 均已成功下载验证（下载到 `$env:TEMP` 检查后已删除，未写入仓库或 `dl/`）。
  - 环境提示：若系统/用户级代理指向未开启的 `127.0.0.1:7890`，Gradle JVM 可能继承代理导致连接拒绝。S2 若拉取失败且报连接 7890 拒绝，先在**当前 PowerShell 会话内**临时处理（只操作当前会话 `$env:HTTP_PROXY` / `$env:HTTPS_PROXY` 或当前命令的 JVM 代理参数），**绝不 `setx`、绝不写 `$PROFILE`、绝不往 `gradle.properties` / `.env` / 构建脚本加新环境变量**（`AGENTS.md §2.8`）。
- **S2 判定方式（协调者加完依赖后先跑，只解析依赖不打包）**：
  `.\gradlew.bat :app:dependencies --configuration debugCompileClasspath --no-daemon --console=plain`
  期望输出树包含 `org.commonmark:commonmark:0.21.0`、`commonmark-ext-gfm-tables:0.21.0`、`commonmark-ext-gfm-strikethrough:0.21.0`，exit code 0。
- **拉不到时的自研兜底方案（触发条件与范围写死，防无限自研膨胀）**：
  - 触发条件：上述 `dependencies` 任务在直连与临时复用 `HTTP_PROXY`/`HTTPS_PROXY` 两种方式下均失败（网络不可达 / 仓库不可达，重试最多 2 次仍失败）。
  - 一旦触发：立即通过 Orca `escalation` / `ask` 报协调者，**不得静默直接开写几百行解析器**。经协调者批准后，用纯 Kotlin 自研解析器替换 `AgentMarkdown` 内部 AST 来源（对外接缝签名、§5 视觉、§7 验收断言全部保持不变，测试不改期望）：
    - 块级按行状态机：代码围栏开关（支持 ``` 与 ~~~ 及长度匹配）、GFM 表格表头+分隔行检测、引用 `>` 剥离递归、列表缩进栈（`-`/`+`/`*` 与 `\d+.` 按缩进层级归属）、分割线（`---` / `***` / `___` 去空格后 ≥3 且全同字符）、标题 `#` 1–6 级；未闭合围栏 EOF 收尾、未闭合表格沿用 §3.2.4 同一规则。
    - 行内单遍游标扫描：反引号优先原子读取（匹配等长反引号 run），再 `**`/`__`/`~~`，再 `*`/`_`，再 `[label](url)` 括号配对扫描（URL 用 `isSafeLink` 过滤）；所有未配对定界符回退为普通字符追加，保证不丢字符、无回溯死循环。流式未闭合预览继续复用「最后一个文本片段末尾定界符收敛」同一策略。
    - 兜底预算单独核算：自研解析器加入后 `AgentMarkdown.kt` 生产代码上限调整为 ≤ 780 行（`AgentScreen.kt` 与测试上限不变），交回时逐项说明。

### 8.4 交回前自测命令（S2 必须真实跑过并贴原始输出，脱敏路径）

> 单测不需要签名 keystore（`app/build.gradle.kts` 的 taskGraph 钩子只在 `packageRelease` / `signRelease` 时校验）。JDK 用 `JAVA_HOME`（JDK 17），回执中本机路径统一抹成 `<repo>` / `<jdk>`（`AGENTS.md §10.4`）。

```powershell
# 0) 依赖解析（Q1 判定，先于实现）
.\gradlew.bat :app:dependencies --configuration debugCompileClasspath --no-daemon --console=plain

# 1) 写入式变红：在基线（未改生产代码）上先放入仅基于现有 AgentScreen 的 3 条红测，预期 FAILED，贴断言原文
.\gradlew.bat :app:testDebugUnitTest --tests "com.orangefish.lilcount.AgentMarkdownTest" --no-daemon --console=plain

# 2) 实现后新测试全绿
.\gradlew.bat :app:testDebugUnitTest --tests "com.orangefish.lilcount.AgentMarkdownTest" --no-daemon --console=plain

# 3) 受影响回归（Agent 状态 / 历史 / 折叠 / ThoughtLine / 黑白主题）
.\gradlew.bat :app:testDebugUnitTest --tests "com.orangefish.lilcount.AgentHistoryTest" --tests "com.orangefish.lilcount.S3AgentStateTest" --tests "com.orangefish.lilcount.S4ThoughtLineTest" --tests "com.orangefish.lilcount.S4AgentRefreshTest" --tests "com.orangefish.lilcount.BwThemeTest" --no-daemon --console=plain

# 4) 全量单测（0 失败）
.\gradlew.bat :app:testDebugUnitTest --no-daemon --console=plain

# 5) 改动行数上限核查
git diff --numstat -- app/src app/build.gradle.kts
```

### 8.5 改动上限建议（`git diff --numstat` 第 1 列新增行）

| 类别 | 文件 | 新增行上限建议 | 归因 |
|---|---|---|---|
| Gradle 依赖 | `app/build.gradle.kts` | ≤ 3 | 3 行 `implementation(...)`，不动其它行 |
| 生产代码 | `app/src/com/orangefish/lilcount/ui/AgentMarkdown.kt` | ≤ 430 | parser 与扩展注册 ~25；行内遍历与合并 `FontStyleSpan`/代码背景/链接 span ~100；8 类块 View 构建（含表格 `TableLayout`、代码横滚、嵌套列表）~180；流式尾行与最后 `Text` 节点预览收敛 + 块 `blockKey` 复用 ~85；`renderCollapsedText` 与降级 ~40 |
| 生产代码 | `app/src/com/orangefish/lilcount/ui/AgentScreen.kt` | ≤ 90（净新增；删除旧 `MarkdownMini` 约 55 行只体现在 `numstat` 删除列） | `addAssistant` 正文构建替换 ~25、`updateLiveBubble` 改容器绑定 ~12、`linkSheet` 弹层 UI 与点击打开 ~38、返回栈与 `onDetachedFromWindow` 清理 ~10，加字段/import ~5 |
| 测试代码 | `app/src/test/java/com/orangefish/lilcount/AgentMarkdownTest.kt` | ≤ 420 | `FULL_SAMPLE` 全语法断言 ~95、流式未闭合与节流 ~90、折叠/状态行/防注入回归 ~85、双主题对比度与链接确认弹层 ~100、畸形不抛异常与无复制按钮 ~50 |

超上限时 worker 必须在交回 `worker_done` 里逐项列出超出的函数与行数理由，供评审核查；自研兜底获批时 `AgentMarkdown.kt` 上限按 §8.3 调整为 ≤ 780。

### 8.6 未决问题定案汇总与留给协调者/用户的口径说明

- `Q1` 选型与获取性：**已定案**（`org.commonmark` 0.21.0 三件套，BSD-2-Clause，直连 Maven Central 实测 HTTP 200；0.22+ 为 Java 11 字节码不选）。判定命令与拉不到时的自研兜底流程见 §8.3。
- `Q2` 流式策略：**已定案**（80ms 节流 + `lastCostMs*4` 自适应退避（上限 400ms）+ 顶层块 `blockKey` 复用 + 未闭合尾行/最后 `Text` 节点预览收敛 + `finalFrame` / `streaming=false` 尾帧必渲）。见 §3.2。
- `Q3` 表格 360dp：**已定案**（**横向滚动**，不缩字号、不全局压缩列宽；单元格在 `maxWidth = 60% 屏宽` 内自然折行，`minWidth` 64dp 由 `T.space.xxl*2` 推得；GFM 列对齐生效）。见 §5。
- `Q4` 链接策略：**已定案**（http/https 可点，点击先弹 `BottomSheet` 外链确认显示主机名+完整 URL，确认后用系统 `ACTION_VIEW` 浏览器打开；其它 scheme 不可点；不发应用内网络请求、不加载图片）。见 §3.3。
- 两处已写死在契约内、不阻塞开工的边界口径（如协调者认为需用户改口径请标 `Q` 交回，S2 不得自行变更）：
  1. **终帧孤立未配对符号保留字面**：模型到结束都没闭合的定界符（如 `"末尾 **未闭合"` 的 `**`）在 `streaming=false` 终帧按标准 CommonMark 保留字面量，以满足任务假设 1「不吞字」；闭合语法与流式过程均满足「不出现原始符号」。若用户要求终帧也强行抹掉孤立符号，属改口径需用户拍板。
  2. **代码块语言行恒占一行**：无语言标记的代码块语言行放单空格 `" "` 占位（无任何可见文字、无复制按钮），保证流式补齐语言名时高度不跳；语言行 `ink3` 与底色对比度符合 `BwThemeTest` 既有阈值。
