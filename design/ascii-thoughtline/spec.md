# ascii-thoughtline · ThoughtLine 流式输出（D4）

> 阶段：S1 设计（Codex）。唯一需求源：`PROJECT.md §12.27` C 与 F#3；拆分与文件所有权：`docs/agent/split/20261218-ascii-redesign.md` D4。
> 视觉基线：OpenMotion 项目 `4f45d1bb-82df-4538-83fd-3e75a858c413` 预览 03 / 04 屏；演示稿 `design/ascii-thoughtline/mock/index.html`（`?theme=blue|amber&state=…`）；截图 `design/ascii-thoughtline/shots/`（gitignored）。
> 本文只定义 ThoughtLine 的结构、状态、文案与接缝；**不定义色值**。token 名以 `design/ascii-theme/spec.md`（D1 §5）为准；D3 接缝以 `design/ascii-core/spec.md` §8.3 为准（见 §8.3）。

## 0. 硬约束

1. 基准视口 390×844；360 宽不横向滚动、步骤文本单行省略；刘海/挖孔由 `AgentScreen` 既有 inset 处理，本文不新增安全区逻辑。
2. 双主题：**blue（默认）与 amber** 各出一套图；颜色只取 `T.color.*` 语义 token，**零新增色值、零 `Color.parseColor` / `0xFF…` 字面量**。
3. 动效：头图标呼吸用 `T.motion.breathe`（1600ms，alpha 1↔0.42）；运行步圆点脉冲用 `T.motion.thinking`（900ms，alpha 1↔0.42）；展开/收起与详情展开为**即时切换**（不做高度动画，避免列表行跳动）；`reducedMotion()` 时两者静止。列表不做逐条入场动画。
4. 零新依赖：不加库、不加字体文件、不加图标库；字符 `✦ ✓ ● ✕ › ⌄ ├ └` 直接作 TextView 文本（`├`/`└` 取 `T.deco.branchT` / `T.deco.branchL`）。
5. 列表滚动仍归 `ListView`；步骤详情块内部独立限高滚动，不嵌套整页滚动。自动跟随底部逻辑（`followBottom` / `scrollToBottom`）不变。
6. 数字/时间格式：计时 0.1s 精度，`X.Xs`；≥60s 用 `X分 Y.Y秒`（§4.2 给出唯一算法）。金额/日期不在本模块。
7. 只改 `AgentUiState.kt`（消息/ThoughtLine 字段与方法）、`AgentScreen.kt`（消息列表/adapter/bind/live bubble 段）、新增 `ui/ThoughtLineView.kt`；**不碰** composer/队列/顶栏、`agent/**` 存储协议、`RoundMeter.kt`、`ConfirmCard.kt`、`DegradeBar.kt`、theme/nav 文件。
8. 脱敏：示例数据一律虚构；spec / 代码 / 截图不出现本机路径、用户名、设备序列号、真实账单或密钥。

## 1. 入口与页面

| 项 | 内容 |
|---|---|
| 出现位置 | 智能体 tab（`AgentScreen`）消息列表内，**每条用户消息之后、最终回答之前** |
| 归属 | 一次运行（一条用户消息 → 直到下一条用户消息之前的所有消息）渲染为**一个** `ThoughtLineView` |
| 不出现处 | 账本页、设置页、菜单浮层、确认卡、降级条、空态 |
| 返回行为 | 不变：返回键仍是「关弹层 → 停止生成 → 回账本 → 退出」；展开/收起不改返回栈 |
| 历史 | 从 `agent_msg` 恢复的旧运行（含 `role="tool"` 行）按同一规则渲染成 ThoughtLine；不自动展开 |
| 新对话 / 切页回来 | 新对话清空消息与展开态；切页回来保留内存展开态（`expandedRuns` / `collapsedRuns` / `expandedSteps` 在 `AgentScreen` 实例内） |

## 2. 结构

### 2.1 列表行模型（`AgentUiState.kt`，纯 Kotlin，可 JVM 单测）

```kotlin
sealed class AgentRow {
    abstract val key: Long
    data class Run(val anchor: AgentMessage, val items: List<AgentMessage>) : AgentRow()
    data class System(val msg: AgentMessage) : AgentRow()
}
```

- `Run.anchor` = 该轮的用户消息（`AgentRole.USER`）；`items` = 该用户消息之后、下一条 `USER` 之前的全部消息（`ASSISTANT` / `TOOL_CALL` / `TOOL_RESULT` / `SYSTEM`），保持原顺序。
- 列表最前面若有不属于任何 run 的 `SYSTEM`（如确认卡处理回执），各自成 `AgentRow.System` 行，居中渲染（沿用现有 `SYSTEM` 样式）。
- `Run.key = anchor.id`，`System.key = msg.id`（稳定 id，供 `ListView` 复用）；`agentRows(messages)` 为纯函数；`AgentUiState.rows()` 调用它。adapter 只读 `rows()`。

### 2.2 适配器（`AgentScreen.kt` 消息列表段）

```
ListView
└─ MsgAdapter（count = rows.size，getItemViewType：0 = Run，1 = System，getViewTypeCount = 2）
   ├─ Run 行（LinearLayout 竖向）
   │  ├─ 用户气泡（现有 USER 样式，原样保留）
   │  ├─ ThoughtLineView          ← 新增（§2.3）
   │  ├─ 最终回答 TextView（现有 ASSISTANT 正文 + MarkdownMini + 折叠全文 + 已停止/继续 + 未完成/未保存）
   │  └─ run 内 SYSTEM 行（居中，沿用现有样式：截断 / 工具过多 / 错误原文+复制 / 确认卡提示 / 已停止）
   └─ System 行（同现有 SYSTEM 样式）
```

- **删除** `bind()` 的 `AgentRole.TOOL_CALL` / `AgentRole.TOOL_RESULT` 两个分支，**删除** `toolResultView()` 与 `thinkingView()`。
- 最终回答 = `finalAnswerOf(items)`：`items` 中**最后一个工具步之后**的 `ASSISTANT` 消息；无工具步时取最后一个 `ASSISTANT`；没有则 null（不渲染正文）。工具步之前的中间 `ASSISTANT` 文本不进正文、不显示。
- 流式增量仍只改正文 `TextView`：该 `TextView` 设 `tag = TAG_LIVE`；`updateLiveBubble()` 用 `rows.indexOfLast { it is AgentRow.Run }` 定位行 → `listView.getChildAt(idx - firstVisiblePosition)` → `findViewWithTag<TAG_LIVE>()` → `append` 增量（`tag` 存已渲染长度）。
- `AgentUiState` 增 `var rowsGen: Int`（消息列表变更时自增：`beginSend` / `onDelta` 新增消息 / `onDone` / `loadHistory` / `newConversation` / `addSystem` / `resetAll`）。
- `ensureRows()`：`if (rowsGen != builtGen) { rows = state.rows(); builtGen = rowsGen }`；`MsgAdapter.getCount()` 先调 `ensureRows()`，`refreshRows()` = `ensureRows(); notifyDataSetChanged()`。**这样 D3 写的 `onAgentDone` 里保留原 `adapter.notifyDataSetChanged()` 也能拿到新行**，不强制 D3 改调用。

### 2.3 `ThoughtLineView`（新增 `ui/ThoughtLineView.kt`）

```
ThoughtLineView : LinearLayout(vertical)     // 透明底，无卡片背景
├─ header : LinearLayout(horizontal)         // 整行可点，minHeight = T.size.touch
│  ├─ glyph  : TextView  "✦"                 // 宽 T.space.l，居中
│  ├─ label  : TextView  "思考中…" / "已思考"
│  ├─ timer  : TextView  "1.4s" / "1分 12.4秒"（tabular）
│  ├─ spacer : View (weight 1)
│  └─ chev   : TextView  "›"（折叠）/ "⌄"（展开）；steps 为空时 GONE
└─ stepsHost : LinearLayout(vertical)        // 折叠时 GONE
   └─ step row : LinearLayout(horizontal)    // 每步一行
      ├─ branch : TextView "├" / "└"（末步），T.deco.branchT / branchL，T.color.line2
      ├─ marker : TextView "✓" / "●" / "✕"
      └─ col : LinearLayout(vertical)
         ├─ line : TextView  "<text>" + " · <sub>"
         └─ detail : TextView（仅该步展开时可见；T.font.mono；限高 T.size.toolResultMax 行）
```

- 每个 step row 的 `detail` 由 `expandedSteps` 集合控制显隐；`detail` 为空（`""`）的步骤不可点。
- 头点击 → `onToggle()`；step 点击 → `onStepToggle(step.key)`。
- 动画：`running=true` 时 glyph 呼吸（`ValueAnimator` 0.42↔1.0，`duration = T.motion.breathe`，`INFINITE|REVERSE`），末尾 `THINK` 步的 `●` 脉冲（`duration = T.motion.thinking`）；`running=false` 或 `reducedMotion()` 时停掉并置 glyph `alpha=0.55f`、无阴影。`onDetachedFromWindow()` 必须取消动画。

### 2.4 视图状态（`AgentScreen.kt` 字段）

```kotlin
private val expandedRuns  = HashSet<Long>()   // 完成态被手动展开的 run（key = anchor.id）
private val collapsedRuns = HashSet<Long>()   // 运行态被手动收起的 run
private val expandedSteps = HashSet<Long>()   // 被展开详情的步骤（key = step.key）
private var rows: List<AgentRow> = emptyList()
```

`expanded = if (running) !collapsedRuns.contains(anchor.id) else expandedRuns.contains(anchor.id)`。

## 3. 交互与状态

### 3.1 状态机

| 状态 | 进入条件 | 头 | 步骤区 | 点击行为 |
|---|---|---|---|---|
| 运行·展开（默认） | `streaming != null` 且未被手动收起 | ✦ 呼吸 + `思考中…` + 计时（accent）+ `⌄` | 可见：`✓` 步 + 末尾 `● 生成回答`（脉冲） | 点头 → 运行·收起 |
| 运行·收起 | 运行中点过头 | ✦ 呼吸 + `思考中…` + 计时 + `›` | 隐藏 | 点头 → 运行·展开 |
| 完成·折叠（默认） | 运行结束且 `steps` 非空 | ✦ 半透明静止 + `已思考` + 计时（ink3）+ `›` | 隐藏 | 点头 → 完成·展开 |
| 完成·展开 | 完成态点头 | ✦ 半透明静止 + `已思考` + 计时 + `⌄` | 显示全部步骤 | 点头 → 完成·折叠；点 `返回`/`出错` 步 → 展开/收起该步详情 |
| 完成·无步骤 | 运行结束且 `steps` 为空 | ✦ 半透明静止 + `已思考` + 计时，无 chevron | 无 | 头不可点 |

- 运行中结束（`onDone`）→ 无论之前展开与否，**一律折叠**（`collapsedRuns` 清空该 id，不加入 `expandedRuns`）。
- 计时：`running` 时 `elapsed = now() - streaming.startedAt`，ticker 每帧调用 `ThoughtLineView.setElapsed(ms)`，格式化结果与上次相同则不改文本；`done` 时 `elapsed = anchor.runMs`。
- 展开/收起即时切换（无动画），`refreshRows()` 后保持滚动位置（不自动 `scrollToBottom`，除非 `followBottom` 为真）。
- 详情展开：`expandedSteps` 增删 `step.key`；同一 run 可同时展开多个步骤详情。
- 无障碍：头 `contentDescription` 运行中 = `"思考中，已用 1.4 秒，共 3 步，点击收起"`；完成折叠 = `"已思考 2.3 秒，共 5 步，点击展开"`；无步骤 = `"已思考 0.8 秒"`；步骤行 `contentDescription` = `"调用工具 sql，已完成"` / `"返回 12 条，已完成"` / `"出错 E_SQL"` / `"生成回答，进行中"`。

### 3.2 步骤生成规则（`thoughtSteps(items, running)`）

按 `items` 顺序遍历：

1. `TOOL_CALL` → `ThoughtStep(kind=CALL, key=m.id, text="调用工具", sub=toolName.ifEmpty{"run"} + (toolArgs 非空 ? " · " + 首行 : ""), status= 若其后存在配对 RESULT 则 DONE 否则 RUNNING, detail="")`。
2. `TOOL_RESULT` → 若 `toolResult.startsWith("ERROR")`（`isError`）→ `ThoughtStep(kind=ERROR, key=m.id, text="出错", sub=错误码, status=ERROR, detail=toolResult)`；否则 `ThoughtStep(kind=RESULT, key=m.id, text="返回" + (toolRows>=0 ? " ${toolRows} 条" : ""), sub=toolMs≥0 ? 时长 : (cancelledAfter ? "已取消" : ""), status=DONE, detail=toolResult)`。
3. `running == true` 时在末尾追加 `ThoughtStep(kind=THINK, key=0, text="生成回答", status=RUNNING, detail="")`；`running == false` 时不追加。
4. `ASSISTANT` / `SYSTEM` 不产生步骤。

**步骤文本来源与状态映射表**

| 步骤 | 来源字段（现有 / 增量） | 行文本 | `sub` | 状态/标记 |
|---|---|---|---|---|
| 调用工具 | `onDelta(kind="tool")` 新建的 `TOOL_CALL.toolName`；`toolArgs`（可空） | `调用工具` | `sql` 等；`toolArgs` 非空时 ` · <首行>` | 有配对结果 → `DONE` `✓`（accent）；无 → `RUNNING` `●` 脉冲 |
| 返回 | 同事件 `TOOL_RESULT.toolResult`（`firstLine(out)`）与 `toolRows` | `返回` 或 `返回 12 条` | `cancelledAfter` 时 `已取消`；`toolMs ≥ 0` 时耗时（当前恒 `-1`，见下） | `DONE` `✓`（accent） |
| 出错 | `TOOL_RESULT.toolResult` 以 `ERROR ` 开头（`AgentMessage.isError`） | `出错` | 错误码（`ERROR E_SQL: …` → `E_SQL`；取不到 → `工具`） | `ERROR` `✕`（`T.color.danger`） |
| 生成回答 | 无（运行态派生） | `生成回答` | — | `RUNNING` `●` 脉冲（accent）；运行结束即消失 |
| 历史 `role="tool"` 行 | `loadHistory` → `TOOL_RESULT(toolName, toolResult=content)` | 同「返回 / 出错」；同事件无配对 `TOOL_CALL` 时**只出结果步** | 同「返回」 | `DONE` / `ERROR` |

- `toolRows` 解析（`parseRows` 扩展）：`firstLine` 先尝试 `JSONObject` → `rows_returned` → `n` → `hits.length()`；再回退正则 `(\d+)\s*行`；都无 → `-1`。现有单测 `toolDeltaCreatesPairedCallAndResult`（输入 `返回 12 行` → `toolRows == 12`）必须继续通过。
- `toolMs`：`AgentLoop.kt` 的 `kind:"tool"` 事件不带耗时，D3 spec §8.3 也未新增 `ms` 字段 → `toolMs` 保持 `-1`，`sub` **不显示耗时**（`返回 12 条`）。若将来事件补 `"ms"`，`onDelta` 写入 `toolMs` 即自动显示（兼容，不阻塞）。
- `runMs`（D4 自己的增量字段，`AgentMessage` 上）：`onDone` 中把 `elapsed = clock() - streaming.startedAt` 写入本轮 `anchor.runMs`（取 `messages.lastOrNull { it.role == USER }`）；历史消息与旧数据默认 `-1`。

### 3.3 `ThoughtLineData` 与纯函数（`AgentUiState.kt`）

```kotlin
enum class ThoughtStepKind { CALL, RESULT, ERROR, THINK }
enum class ThoughtStepStatus { RUNNING, DONE, ERROR }
data class ThoughtStep(
    val key: Long, val kind: ThoughtStepKind, val text: String,
    val sub: String = "", val status: ThoughtStepStatus = ThoughtStepStatus.DONE, val detail: String = ""
)
data class ThoughtLineData(val steps: List<ThoughtStep>, val running: Boolean, val elapsedMs: Long) {
    val canExpand: Boolean get() = steps.isNotEmpty()
}
fun thoughtTime(ms: Long): String
fun thoughtSteps(items: List<AgentMessage>, running: Boolean): List<ThoughtStep>
fun finalAnswerOf(items: List<AgentMessage>): AgentMessage?
fun agentRows(messages: List<AgentMessage>): List<AgentRow>
```

- `AgentUiState.thoughtLineFor(row: AgentRow.Run): ThoughtLineData`：`running = streaming != null && row.anchor.id == lastUserAnchorId()`；`elapsedMs = if (running) now() - streaming!!.startedAt else row.anchor.runMs`。
- `ThoughtLineView.bind(line, expanded, expandedSteps, onToggle, onStepToggle)` 与 `setElapsed(ms)` 为唯一对外 API。

## 4. 文案

### 4.1 固定文案（逐字）

| 位置 | 文案 |
|---|---|
| 运行中头 label | `思考中…`（U+2026） |
| 完成头 label | `已思考` |
| 头 glyph | `✦` |
| chevron | 折叠 `›`（U+203A） / 展开 `⌄`（U+2304） |
| 步骤：调用 | `调用工具` + ` · <tool>`（如 `调用工具 · sql`） |
| 步骤：返回 | `返回` + 有行数时 ` N 条`（如 `返回 12 条`）；`sub` 非空时接 ` · <sub>`（如 `返回 12 条 · 已取消`） |
| 步骤：出错 | `出错` + ` · <code>`（如 `出错 · E_SQL`） |
| 步骤：进行中 | `生成回答` |
| 步骤：取消后返回的 sub | `已取消` |
| 步骤标记 | 完成 `✓`、进行中 `●`、出错 `✕` |
| 步骤分支符 | 非末步 `├`（`T.deco.branchT`）、末步 `└`（`T.deco.branchL`） |
| 已有、保持不变的文案 | `已停止`、`继续`、`未完成`、`未保存 · 重试`、`回答被截断了`、`这一轮工具调用太多了，停在这里`、`有 N 张确认卡等你点`、`复制` |

### 4.2 计时格式（唯一算法）

```kotlin
fun thoughtTime(ms: Long): String {
    val t = ((if (ms < 0) 0 else ms) + 50) / 100          // 0.1s 四舍五入，避免出现 "60.0s"
    return if (t < 600) "${t / 10}.${t % 10}s"           // 0.0s … 59.9s
    else "${t / 600}分 ${(t % 600) / 10}.${t % 10}秒"     // 1分 0.0秒 …
}
```

- 运行中：`1.4s`、`0.4s`、`1分 12.4秒`；完成：`已思考` 与计时分两段文本，视觉上相邻（`已思考 2.3s`）。
- 历史 run `runMs < 0`：只显示 `已思考`，不显示计时（无 chevron 以外的额外提示）。

## 5. 视觉

全部取自 `design/ascii-theme/spec.md` §5（D1）；本模块只引用下列名字，**不新增 token**。

| token | 用在哪 |
|---|---|
| `T.color.accent` | glyph（运行）、运行计时、`✓`/`●` |
| `T.color.ink` | 运行中步骤文本、出错步骤文本 |
| `T.color.ink2` | 头 label、已完成步骤文本 |
| `T.color.ink3` | 完成态计时、chevron、步骤 `sub` |
| `T.color.danger` | `✕`、出错步骤 marker |
| `T.color.line2` | 步骤分支符 `├` / `└`、详情框 1dp 描边（D1：弱描边 / 分支线） |
| `T.color.surface` | 步骤详情框底 |
| `T.color.highlight` | 头与步骤行按压态底（`pressable`） |
| `T.color.glow` | 运行态 glyph 文字微光（`setShadowLayer(T.space.s, 0, 0, T.color.glow)`；完成态清掉） |
| `T.font.caption` | 头 label |
| `T.font.micro` | 计时、chevron、步骤文本、`sub`、marker、分支符 |
| `T.font.mono` | 详情框原文（等宽正文） |
| `T.motion.breathe` | 头 glyph 呼吸周期（1600ms，D1 标注给 D4） |
| `T.motion.thinking` | 运行步 `●` 脉冲周期（900ms） |
| `T.deco.branchT` / `T.deco.branchL` | 步骤分支符 `├` / `└` |
| `T.radius.chip` | 详情框圆角（4dp） |
| `T.space.*` / `T.size.touch` / `T.size.toolResultMax` | 间距、头最小高、详情最大行数 |

几何与字阶（全部从 token 推导，不写裸 dp/sp）：

- 容器：`paddingTop = T.space.s`，`paddingBottom = T.space.xs`，透明底。
- 头：`minHeight = T.size.touch`；图标宽 `T.space.l`；图标↔label 间距 `T.space.s`；label `T.font.caption`；计时 `T.font.micro`（tabular）；chevron `T.font.micro` 靠右；按压态用 `T.color.highlight` 底（`pressable`）。
- 步骤区：`marginStart = T.space.xs`，`paddingStart = T.space.xs`，步骤间距 `T.space.xs`，顶部 `T.space.s`。
- 步骤行：分支符宽 `T.space.m`（`T.color.line2`）；marker 宽 `T.space.m`（`T.font.micro`）；文本 `T.font.micro`；`sub` 同 `T.font.micro`、`T.color.ink3`；单行 `maxLines=1`、`ellipsize=END`。
- 详情块：`marginTop = T.space.xs`，`padding = T.space.s × T.space.xs`，圆角 `T.radius.chip`，1dp 描边 `T.color.line2`，底 `T.color.surface`；`T.font.mono`；横向可滚，纵向最大高 = `T.size.toolResultMax` 行 × 行高。
- 动效：`T.motion.breathe` / `T.motion.thinking`；`reducedMotion()` 时静止。

## 6. 空态 / 异常 / 边缘

| 场景 | 表现 |
|---|---|
| 纯文本回答（零工具） | ThoughtLine 只有头 `已思考 0.8s`，无 chevron、不可点；正文照常 |
| 运行中尚无步骤（首 token 前） | 头 `思考中… 0.4s`（呼吸）+ 一条 `● 生成回答` 脉冲步 |
| 历史 run（无 `runMs`，D3 §8.3 未补 `elapsed_ms`） | 头 `已思考`，不显示秒数；有步骤时仍可点开 |
| 预览 03/04 正文尾部的闪烁光标 | **不实现**：既有正文 `TextView` 无光标，D4 不改正文渲染；正文只保留最终回答（F#3 未要求光标） |
| 运行 ≥ 60s | 头 `思考中… 1分 12.4秒`；完成后 `已思考 1分 12.4秒` |
| 停止（`cancelled`） | 记 `runMs`，ThoughtLine 折叠为 `已思考 X.Xs`；正文尾部 `已停止` + `继续` 保持现状；`cancelledAfter` 的结果步 `sub` 为 `已取消` |
| 超时 / 降级 / 截断 / limit | 走既有降级条与系统行（`未完成`、`回答被截断了`、`这一轮工具调用太多了…`）；ThoughtLine 照常折叠并显示已用时间（`runMs` 已记） |
| 工具报错 `ERROR E_*` | 该结果不产生 `返回` 步，改为 `✕ 出错 · E_xxx`（danger）；点开看 `ERROR …\nhint: …` 原文 |
| `toolResult` 为空 | `返回` 步 `detail=""`，不可点 |
| `E_LIMIT` | 错误步 `出错 · E_LIMIT`；随后 `limit` 的降级/系统行照旧 |
| 超长 tool 名 / 超长步骤文本 | 单行省略（`…`）；完整值在详情/无障碍朗读里 |
| 多步（最多 12 次 `run`） | 步骤纵向堆叠；展开后由 `ListView` 滚动；单个详情块内部限高滚动 |
| 360 宽 / 字体放大 | 步骤文本单行省略；头与步骤不换行；详情随系统字号并按最大高滚动 |
| 旧数据（升级前已落盘的 `agent_msg`） | `role="tool"` 行成结果步；无配对 `TOOL_CALL` 时只出结果步；`assistant` 含 preamble 时只显示最后一个工具步之后的 assistant 文本 |
| `newConversation()` / `resetAll()` | 清空 `expandedRuns` / `collapsedRuns` / `expandedSteps`，`rows` 重建 |
| 系统「移除动画」 | 无呼吸；glyph 静态（运行态 accent 不闪烁，完成态 alpha 0.55） |

## 7. 验收标准（映射 F#3，逐条可判定）

1. 对话中不存在 `运行 sql` 工具条与工具返回卡片：`AgentScreen.kt` 中无 `AgentRole.TOOL_CALL` / `TOOL_RESULT` 的 `bind` 分支、无 `toolResultView()` / `thinkingView()`；列表行只有「用户气泡 + ThoughtLine + 最终回答 + 系统行」。
2. 一次运行 = 一个 ThoughtLine：同一 run 的 N 条 `TOOL_CALL` / `TOOL_RESULT` 只产生 1 个 `AgentRow.Run`，`MsgAdapter` 只渲染 1 个 `ThoughtLineView`（单测：`agentRows` 分组断言）。
3. 运行中头显示 `思考中…` 与 0.1s 精度计时（ticker 每帧刷新；`1.4s`），超过 60s 显示 `X分 Y.Y秒`（单测：`thoughtTime(59_940)=="59.9s"`、`thoughtTime(60_000)=="1分 0.0秒"`、`thoughtTime(72_400)=="1分 12.4秒"`）；图标呼吸。
4. 运行结束：头显示 `已思考` + `X.Xs`；glyph 静止且 `alpha == 0.55f`；默认折叠（`stepsHost` GONE、chevron `›`）；点整行头 → 展开显示步骤、chevron `⌄`；再点 → 收起。
5. 步骤：每次工具调用一行 `调用工具 · <tool>` 且完成态 `✓`；每次成功返回一行 `返回 [N 条]` 且 `✓`；`ERROR` 结果一行 `✕ 出错 · E_xxx`（`T.color.danger`）；运行中末尾一行 `● 生成回答` 脉冲。
6. 正文只有最终回答：run 内最后一个工具步之后的 `ASSISTANT` 文本（`finalAnswerOf` 单测覆盖 preamble 被排除）；流式增量仍走 `updateLiveBubble`，不整行重排。
7. 工具返回数据在步骤内：点 `返回` / `出错` 步展开/收起原始文本（等宽、横向可滚、最大 `T.size.toolResultMax` 行）；默认收起。
8. 历史消息：`loadHistory` 的 `role="tool"` 行按同一规则成步骤；无 `runMs` 时头只显示 `已思考`；默认折叠。
9. 仪表条（`RoundMeter`）、确认卡（`ConfirmCard`）、降级条（`DegradeBar`）结构与功能不变：三个文件 diff 为 0，行为不回归（原有单测全绿）。
10. 单测：`.\gradlew.bat testDebugUnitTest --no-daemon` 全绿（原有 248 例 + 新增 `ThoughtLine` 用例）；新增用例覆盖 `thoughtTime` 边界、`thoughtSteps` 映射（call/result/error/think）、`finalAnswerOf`、`agentRows`、`onDone` 写 `runMs`、`parseRows` JSON 计数。
11. 双主题：blue 与 amber 下 `ThoughtLineView.kt` 只出现 `T.*` 颜色引用，无 `Color.parseColor` / `0xFF` 字面量；与 `shots/01–12` 对照一致。
12. 脱敏：`AGENTS.md §10.6` 三条 `git grep` 命令无新增命中。

## 8. 影响面

### 8.1 文件所有权（split D4）

| 文件 | 动作 | 范围 |
|---|---|---|
| `app/src/com/orangefish/lilcount/ui/ThoughtLineView.kt` | **新增** | 整个文件（§2.3、§5） |
| `app/src/com/orangefish/lilcount/ui/AgentUiState.kt` | 改 | `AgentMessage` 增 `runMs` / `isError`；新增 `AgentRow` / `ThoughtStep*` / `ThoughtLineData` / `thoughtTime` / `thoughtSteps` / `finalAnswerOf` / `agentRows`；`AgentUiState.rowsGen` / `rows()` / `thoughtLineFor()`；`onDone` 写 `anchor.runMs`；`parseRows` 扩展 JSON 计数 |
| `app/src/com/orangefish/lilcount/ui/AgentScreen.kt` | 改（**消息列表/adapter/bind/live bubble 段**） | 字段 `rows` / `builtGen` / `expandedRuns` / `collapsedRuns` / `expandedSteps`；`ticker`（行 86–99，补计时刷新）；`MsgAdapter`（972–993）；`bind`（995–1163）删 `TOOL_CALL`/`TOOL_RESULT` 分支、改 run 行绑定；删 `thinkingView`（1164–1189）与 `toolResultView`（1190–1253）；`updateLiveBubble`（959–971）；`onStructureChanged`（953–957）；`renderAll`（600–603）；`newConversation`（936–948）清三个 Set |
| `app/src/com/orangefish/lilcount/ui/AgentUiState.kt` 的 `onDelta` / `onDone` 事件解析 | 只在 `onDone` 写 `anchor.runMs`；`onDelta` 可选读取 `"ms"`（当前无） | 事件字段形状由 D3 定；D4 不新增事件类型 |

**不碰**：`RoundMeter.kt`、`ConfirmCard.kt`、`DegradeBar.kt`、`agent/**`、`AgentScreen.kt` 的 composer/队列/顶栏段、`T.kt` / `Scheme.kt` / `res/values*`、`MainActivity.java`。

### 8.2 接缝签名（pi 按名实现）

```kotlin
// AgentUiState.kt —— 纯 Kotlin，无 Android 依赖
data class AgentMessage(/* 既有字段 */, val runMs: Long = -1L) {
    val isError: Boolean get() = role == AgentRole.TOOL_RESULT && toolResult.startsWith("ERROR")
}
enum class ThoughtStepKind { CALL, RESULT, ERROR, THINK }
enum class ThoughtStepStatus { RUNNING, DONE, ERROR }
data class ThoughtStep(val key: Long, val kind: ThoughtStepKind, val text: String,
    val sub: String = "", val status: ThoughtStepStatus = ThoughtStepStatus.DONE, val detail: String = "")
data class ThoughtLineData(val steps: List<ThoughtStep>, val running: Boolean, val elapsedMs: Long) {
    val canExpand: Boolean get() = steps.isNotEmpty()
}
sealed class AgentRow {
    abstract val key: Long
    data class Run(val anchor: AgentMessage, val items: List<AgentMessage>) : AgentRow()
    data class System(val msg: AgentMessage) : AgentRow()
}
fun thoughtTime(ms: Long): String
fun thoughtSteps(items: List<AgentMessage>, running: Boolean): List<ThoughtStep>
fun finalAnswerOf(items: List<AgentMessage>): AgentMessage?
fun agentRows(messages: List<AgentMessage>): List<AgentRow>

// AgentUiState 新增字段 / 方法
var rowsGen: Int                                // 消息列表变更时自增
fun rows(): List<AgentRow>
fun thoughtLineFor(row: AgentRow.Run): ThoughtLineData

// ThoughtLineView.kt
class ThoughtLineView(context: Context) : LinearLayout(context) {
    fun bind(line: ThoughtLineData, expanded: Boolean, expandedSteps: Set<Long>,
             onToggle: () -> Unit, onStepToggle: (Long) -> Unit)
    fun setElapsed(ms: Long)
}
```

### 8.3 与 D1 / D3 / D5 的对齐（按各自已落盘 spec）

- **D1（theme）**：`T.color.line2`（分支线 / 弱描边）、`T.motion.breathe`（1600ms，D1 标注给 ThoughtLine 呼吸图标）、`T.motion.thinking`（900ms，步骤脉冲）、`T.font.tiny` / `T.font.mono`、`T.deco.branchT` / `branchL` 均已存在；本文不新增 token。
- **D3（core）**：`design/ascii-core/spec.md` §8.3 明确「D3 → D4：`AgentMessage.stopped`（已有）即"已停止"数据源…无需新字段」。因此：
  - `AgentMessage.runMs` 是 **D4 自己**在 `AgentUiState.onDone` 写入的字段（D4 拥有 `AgentUiState` 消息 / ThoughtLine 字段），不改 D3 的事件 JSON；
  - D3 未提供 tool 耗时与 history 耗时 → `toolMs = -1`（`sub` 不显示耗时）、历史 run 只显示 `已思考`；兼容未来补字段；
  - D3 的 `onAgentDone` 先调 `state.onDone(json)` 再走队列状态机；D4 保持 `onDone(json)` 签名不变，只在内部写 `runMs`；`MsgAdapter.getCount()` 的 `ensureRows()` 保证 D3 保留的 `adapter.notifyDataSetChanged()` 也能刷新行；
  - D3 在 `AgentUiState` 新增的 `sessionModel` / `sessionEffort` / `queue` / `applySession` / `setQueue`（D5 字段）D4 不碰；合并冲突按字段并集。
- **D5（promptbar）**：D5 的 `AgentUiState` 新增字段（`prompt` / `queue` 等）与 D4 的 `rowsGen` / `AgentRow` 等互不重叠；`AgentScreen` 的 composer 段与消息列表段按 split 各自修改，合并时只解 `build()` 里的相邻冲突。

### 8.4 截图验收清单（`design/ascii-thoughtline/shots/`，blue / amber 各一份）

| 编号 | 文件 | 状态 |
|---|---|---|
| 01 / 02 | `01-thinking-blue.png` / `02-thinking-amber.png` | 运行中·展开（`思考中… 1.4s`，3 步，末步脉冲） |
| 03 / 04 | `03-thinking-over60-blue.png` / `04-thinking-over60-amber.png` | 运行中 ≥60s（`1分 12.4秒`） |
| 05 / 06 | `05-done-collapsed-blue.png` / `06-done-collapsed-amber.png` | 完成·折叠（`已思考 2.3s`，chevron `›`） |
| 07 / 08 | `07-done-expanded-blue.png` / `08-done-expanded-amber.png` | 完成·展开（含 `✕ 出错 · E_SQL` 步） |
| 09 / 10 | `09-detail-blue.png` / `10-detail-amber.png` | 展开某步的返回详情（等宽原文） |
| 11 / 12 | `11-done-nosteps-blue.png` / `12-done-nosteps-amber.png` | 无步骤的完成态（无 chevron） |

### 8.5 自测（pi 交回前）

- `.\gradlew.bat testDebugUnitTest --no-daemon` 全绿（含新增 `S4ThoughtLineTest.kt`）。
- `build.ps1` 出包覆盖安装冒烟（不改版本号）：跑一次带工具调用的提问，核对运行态/完成态/折叠/展开/详情/历史。
- 对照 `shots/` 逐张核对；`git grep` 确认 `ThoughtLineView.kt` 无字面色值。
- `AGENTS.md §10.6` 三条脱敏命令无新增命中。
