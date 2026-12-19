# ascii-promptbar · PromptBar + 模型/强度弹层 + 排队卡片

> 需求唯一来源：`PROJECT.md §12.27` D / E / F#4–#7。视觉基线：主工作区预览 02 / 03 / 04 / 06 / 07 屏。
> 归属 `docs/agent/split/20261218-ascii-redesign.md` **D5**；默认主题 `blue`（电子蓝/黑），全部状态同时给 blue + amber 两套截图（`shots/`）。
> 本文只定义 D5：输入框、工具项、模型/思考强度弹层、`@` / `/` 弹层、排队卡片的 UI 与视图状态；数据、持久化与状态机由 D3 提供签名。

---

## 0. 硬约束（先读）

1. **原生 Android View**（新增 `PromptBarView.kt`、`QueueCardsView.kt`），无 WebGL、无第三方库、无新字体/图标库。
2. **基准视口 390×844**；360 宽下工具条不换行、不裁切、不出现横向滚动；底部 `safeBottom` / `insetBottom()` 沿用现有处理。
3. **双主题 blue / amber**：全部颜色走 `T.color.*` 语义 token，**spec 不写 hex**；具体色值归 D1（`design/ascii-theme/spec.md`）。
4. 动效 160–320ms，曲线 `c.spring()` / `T.motion.base|slow`；`reducedMotion()` 时全部时长归 0（无位移动画）。
5. **流式期间输入框不禁用**（只切换发送键形态与排队的去向）。
6. 不碰 `agent/**` 存储与协议、不新增 SQLite 表/键、不碰 `SettingsPage`、`TabBar`、`Sidebar`、主题文件、`AgentScreen` 顶栏段与消息区。
7. 所有点击/文本变化只走 `PromptBarView.Listener` / `QueueCardsView.Listener`；业务调用（D3 签名）只出现在 `AgentScreen` 的接线段。
8. 键盘：补全弹层开着时 `Enter` = 选中（不发送）；弹层关着时 `Enter` = 发送；`Back` / `Esc` 先关弹层，再走系统返回。

### 0.1 假设

- A1：D1 的最终 token 表已落地（`design/ascii-theme/spec.md`）：`T.color.line/line2/sep/glow/selectedWash/accent2` 与 `T.font.mono/family/tiny/button` 由 D1 提供；D5 只引用名字，不写值。
- A2：D3 最终 spec 已落地（`design/ascii-core/spec.md`）；§8.2 / §8.3 直接引用其最终签名与字段名（`promptSubmit` / `promptSetModel` / `promptSetEffort` / `promptQueueEdit` / `promptQueueWithdraw` / `promptQueueInterrupt` / `promptPullModels` / `promptBooks` / `promptCommands`、`cachedModels`、`effectiveModel` / `effectiveEffort`、`sessionModel` / `sessionEffort`、`applySession` / `setQueue`）。
- A3：预览 06 的「当前配置 · DeepSeek 主号」等字符串仅示意，运行时一律取当前生效配置名。
- A4（协调裁决 2026-12-19）：`＋` 保留为**快捷菜单**（引用书目 @ / 命令 / / 附件（即将支持）三行，前两项转对应弹层、第三项 toast），不裁掉，不新增真实附件功能；与 `§12.27` D「工具项齐全」一致。

### 0.2 未决问题

无阻塞 Q。名字对齐项（A2）在协调者收齐 5 份 spec 后处理，不阻塞本稿。

---

## 1. 入口与页面

| 项 | 内容 |
|---|---|
| 归属 | 「智能体」tab 底部 composer 区（替换现有 `EditText + 单发送键`，保留上方 hint 行与 consent 行） |
| 常驻内容 | `QueueCardsView`（输入框上方）+ `PromptBarView`（圆角卡片） |
| 弹层宿主 | `BottomSheet`（`AgentScreen` 内既有组件，标题区换成弹层自带头）；`@` / `/` / 快捷面板为贴着卡片上沿的 `Popover` |
| 返回键顺序 | ① 关任一弹层（模型 / 强度 / `@` / `/` / 快捷）；② 交给 `AgentScreen` 既有返回栈（D2 / D4 不变） |
| 切换会话 | 新对话 / 切会话：输入框清空、弹层关闭；队列数据由 D3 持久化，**新会话不继承旧会话队列** |
| 打开模型 / 强度弹层 | 先清焦点 + 收起软键盘（防遮挡）；`@` / `/` / 快捷弹层**不**收键盘 |

---

## 2. 结构

### 2.1 `AgentScreen` composer 段（挂载）

```
composer (LinearLayout, 现挂载段)              // D5 改这段
├─ hint            (TextView, 既有，保留)
├─ QueueCardsView  queueCards                 // 新，空队列 GONE
└─ PromptBarView   promptBar                  // 新，替换原 row(input + sendBtn)
     ├─ PromptCard  (GradientDrawable 圆角卡片)
     │   ├─ inputRow  (LinearLayout, gravity=TOP)
     │   │   ├─ PromptPrefix ">" (TextView, accent, 仅首行)
     │   │   └─ PromptInput    (EditText: 多行 1–5 行、内部可滚、hint 文案)
     │   └─ toolRow   (LinearLayout, 单行、不换行)
     │       ├─ ToolPlus    "＋"
     │       ├─ ToolModel   "<模型名> ⌄"   (最多 118dp, ellipsis)
     │       ├─ ToolEffort  "<档位> ⌄"
     │       ├─ ToolAt      "@"
     │       ├─ ToolSlash   "/"
     │       ├─ spacer (weight=1)
     │       ├─ ToolMic     "MIC"
     │       ├─ ToolAttach  "ATT"
     │       └─ SendButton  (FrameLayout 44×44 热区；内 32×32，↑ / ■ 两层交叉淡入)
     ├─ QuickPopover  quickPopover            // 贴卡片上沿
     ├─ AtPopover     atPopover
     └─ SlashPopover  slashPopover
```

### 2.2 `QueueCardsView`

```
QueueCardsView (LinearLayout, vertical, 最大高 ~192dp, 内部 ScrollView)
└─ QueueCard × n  (LinearLayout, vertical, gap 5)
     ├─ qTop (horizontal)
     │   ├─ qTag  "排队 01"      (两位序号，随列表重排)
     │   └─ qText "<预览>"       (单行 ellipsis)
     └─ qActs (horizontal)
         ├─ qEdit     "编辑"
         ├─ qWithdraw "撤回"
         ├─ spacer
         └─ qGo       "打断并发送"（非流式时文案 "发送"）
```

### 2.3 弹层内容节点（`BottomSheet` 内）

- **模型弹层**：`sheetHead(标题 + 副标题)` → `modelList`（`modelRow`：`rad ●/○` + `nm` + `ctx`）或 `modelEmpty` → `sheetFoot([拉取模型] + 右侧说明)`。
- **强度弹层**：`sheetHead` → `effVal(大字 + [EN])` → `effRail`（`line` 分段填充 + 5 个 `tick` + `ticks` 标签 + `thumb`）→ `sheetNote`。
- **`@` / `/` 弹层**：`popHead(// 标题 + 右侧副标)` → `pickRow × n`（`no` + `nm` + `meta`）或 `popEmpty` → `popFoot(快捷键提示)`。

---

## 3. 交互与状态

### 3.1 发送键 × 四态（`SendMode`）

| 条件 | 图标 | 外观 | 点击 |
|---|---|---|---|
| 非流式 + 输入 `trim()` 为空 | `↑` | disabled：`surface2` 底 + `line2` 边 + `ink3` 字，无发光 | 无 |
| 非流式 + 输入非空且已配置 | `↑` | enabled：`accent` 底 + `onAccent` 字 + 微发光 | 直接发送（现行 `sendCurrent`） |
| 流式 + 输入 `trim()` 为空 | `■` | stop：`surface3` 底 + `accent` 边/字 | 停止当前生成（现行 `stopGeneration`） |
| 流式 + 输入非空 | `↑` | enabled：`accent` 底 + `onAccent` 字 | 加入队列（不打断） |

- `configured=false` 且非流式：键 disabled（与现状一致），hint 文案不变。
- 形变：两枚图标叠在 `SendButton` 同一 `FrameLayout`，切换时 160ms 交叉淡入 + 底色瞬时切换；**不做位移动画**。
- 按压反馈：按下 `scale 0.94`（160ms），抬起回 `1.0`（200ms `c.spring()`）；同时 `pressable()` ripple；`reducedMotion()` 时只有状态色变化。

### 3.2 输入框

- 多行自适应：`minLines=1`（约 22dp），随内容增高，到 **5 行 / 约 66dp** 封顶，超出后输入框内部滚动。
- 左侧静态前缀 `>`（`accent` 色，不进文本内容，不参与复制/发送）；空态 hint：`问账本、问书里的说法`。
- 任意时刻可编辑：流式、排队、弹层关闭后均不置灰、不禁用。
- `TextWatcher` 只做两件事：更新发送键形态；检测 `@` / `/` 触发词更新弹层。

### 3.3 工具条七项 + `＋`

| # | 项 | 点按 |
|---|---|---|
| 1 | `＋` | 开/关 `QuickPopover`：`引用书目 @`、`命令 /`、`附件`（行尾 `即将支持`）三行；前两项转开对应弹层，第三项 toast |
| 2 | 模型 chip | 打开模型弹层（§3.4）；标签 = 当前会话模型名，空则显示 `选择模型`（`ink3`） |
| 3 | 强度 chip | 打开强度弹层（§3.5）；标签 = 当前会话档位中文（低/中/高/极高/最大） |
| 4 | `@` | 打开 `@` 弹层（空查询）；同时若光标处无 `@` 则先插入 `@` |
| 5 | `/` | 打开 `/` 弹层（空查询）；同时若光标处无 `/` 则先插入 `/` |
| 6 | `MIC` | `Toast.show(this, "即将支持")`，无状态变化 |
| 7 | `ATT` | `Toast.show(this, "即将支持")`，无状态变化 |

- 模型 / 强度 chip 为 `accent` 文字 + `line` 描边；其余 chip 为 `ink2` + `line2` 描边。
- 模型 chip 有上限宽 118dp，超长省略（`ellipsis`）；360 宽下继续收缩，不挤压其余项（`ToolMic`/`ToolAttach` 用 `WRAP_CONTENT`、9sp、3dp 水平内边距，实测 360dp 整行完整）。

### 3.4 模型选择弹层（UI）

打开时向 D3 取「当前生效配置 + 已缓存模型列表 + 会话当前模型 + 新会话默认模型」。

| 状态 | 表现 |
|---|---|
| 有缓存 | 标题 `选择模型` / 副标 `当前配置 · <配置名>`；每行 `●`（选中）或 `○`、模型名、右对齐 ctx（`64K` / `32K`）；选中行：`accent` 边 + 左侧 `selectedWash → 透明` 渐变底 + `accent` 字；底部 `[ 拉取模型 ]` + 右注 `仅当前会话生效` / `新会话默认：<model>` |
| 无缓存 | 行区显示 `这个配置还没有缓存模型。` / `先点下方按钮从配置拉取模型列表。`；底部 `[ 拉取模型 ]` + 右注 `拉取完成前不改动当前会话` |
| 拉取中 | 按钮文案 `拉取中…`，禁用（`PromptUiState.pulling = true`）；`onDone` 成功（`ok:true`）→ `pulling=false` + 列表刷新 + toast `已拉取 N 个模型`；失败 → `pulling=false` + toast `AgentModels.kindLabel(kind, status) + message`，保留旧缓存，按钮恢复 `[ 拉取模型 ]` |
| 拉取成功但 0 条 | 空态文案 `这个配置没有返回可用模型` |

- 点一行 → 走 D3 接线 `promptSetModel(model)`（写会话 override + 刷新 chip）→ 关闭弹层；点当前已选项 → 仅关闭。chip / 弹层展示取 `effectiveModel()`，`sessionModel()`（nullable）只用于判断是否已 override。
- 点遮罩 / 下滑超过 30% / 返回键 → 关闭且不改模型（沿用 `BottomSheet` 手势）。
- 模型行列表超过约 50% 屏高时内部滚动；`ctx` 缺省不显示。

### 3.5 思考强度弹层（五档）

| 项 | 值 |
|---|---|
| 档位 | `低 / 中 / 高 / 极高 / 最大`，英文标 `[ LOW ] [ MED ] [ HIGH ] [ XHIGH ] [ MAX ]` |
| 打开 | 取当前会话档位 `effectiveEffort()`（= `sessionEffort()` 或配置默认 `AgentProfile.defaultEffort`）；`EffortLevel.parse(key)` 转 UI 枚举；滑块位置 = 档位序号 / 4 |
| 拖动 | 沿轨道任意位置拖动，拇指与大字实时吸附到最近档位；**跨档即提交**调 `promptSetEffort(level.key)`（会话级 override 持久化） |
| 点标签 / 点刻度 | 直接跳到该档并提交 |
| 最大档 | 大字 `最大` 用 `accent → accent2` 横向静态渐变 + 静态发光（`glow`）；**不闪烁、不做动画**；轨道 100% 填充 |
| 底部说明 | `默认档位在「设置 · 模型配置」里按配置各存一份。` / `这里改的是本会话，重开 app 回到同一会话仍保持。` |
| 关闭 | 遮罩 / 下滑 / 返回 → 关闭，保留最后提交档位 |

- 不显示协议名（用户不选协议；由 D3 按配置自动适配）。

### 3.6 `@` 引用书目 & `/` 命令弹层

**触发规则**（纯函数 `detectTrigger`，可单测）：
- `@`：光标前最后一个空白分隔 token 以 `@` 开头 → 打开 `@` 弹层；查询串 = `@` 之后文本（按书名包含匹配，忽略大小写）。
- `/`：光标前 token 以 `/` 开头，且该 token 位于行首或空白之后 → 打开 `/` 弹层；查询串 = `/` 之后文本（命中命令名前缀/包含）。
- 删除触发字符、光标离开 token、或选中后 → 关闭弹层。

**列项**：
- `@`：知识库书目。行 = `01`（两位序号）+ `《书名》` + `12 章`；标题 `// 引用书目`，副标 `知识库 · N 本`。
- `/`：固定三条：`/查账`（按条件查本账本）、`/搜书`（在知识库里检索）、`/记账`（确认卡记一笔）；标题 `// 命令`，副标 `选中后补参数`。

**选中**：把当前触发 token（如 `@金` / `/查`）替换为 `@书名 ` / `/查账 `（**带一个尾随空格**，光标落到空格后），关闭弹层，键盘保持。

**键盘 / 指针**：`↑` / `↓` 移动选中（边界夹住，不循环）；`Enter` 选中；`Esc` / `Back` 关闭；点行选中；点输入区或列表区外关闭。

**空态**：`@` 无书 → `知识库还没有导入书`；无匹配 → `没有匹配的书`；`/` 无匹配 → `没有匹配的命令`（此时 `Enter` 不发送、只关闭弹层，保持当前文本）。

列表超过 6 行：弹层内滚动并保证选中行可见；弹层紧贴卡片上沿、左右各留 12dp。

### 3.7 排队卡片

序号、增删、跨进程保留由 D3 负责；D5 只渲染 `queue: List<QueuedMessage>`（D3 通过 `state.setQueue(prefs.queue())` 写入）并回调 `QueueCardsView.Listener`。

| 动作 | 行为 |
|---|---|
| 追加 | 流式 + 输入非空点 `↑` → `PromptBarView.Listener.onSend(text)` → D3 wiring `promptSubmit(text)`（忙 → `prefs.enqueue` + `state.setQueue`）；输入框清空、保持焦点与键盘；新卡接在末尾并在 `qTag` 重排为 `排队 NN` |
| 编辑 | `QueueCardsView.Listener.onEdit(id)` → D3 wiring `promptQueueEdit(id): String?` 返回文本 → D5 放回输入框（输入框空则直接填；非空则 `原文本 + "\n" + 该条`），光标到末尾，聚焦输入框 |
| 撤回 | `QueueCardsView.Listener.onWithdraw(id)` → D3 wiring `promptQueueWithdraw(id)`；移除该条，无二次确认、无 toast；最后一条移除后队列区收起（180ms） |
| 打断并发送 | 流式：`QueueCardsView.Listener.onInterruptSend(id)` → D3 wiring `promptQueueInterrupt(id)`（立即停止当前 + `promptSubmit` 该条，`QueueEngine.onInterruptRequested`/`onRunEnded`）；其余条目顺次前移重排。非流式（如重启后残留队列）：按钮文案 `发送`，点击走 `onInterruptSend(id)`（D3 侧空闲时等价立即发送该条） |
| 自然结束 | 当前生成自然结束 → D3 自动发送队首，UI 随状态刷新重排；**手动点 `■` 停止时不自动发送队列**（队列保留，等待用户操作） |

显示：队列区位于输入卡片上方、左/右与卡片对齐；只显示卡片，不加标题行；最大高 ~192dp，超出内部滚动。卡片顺序：队首在上（预览 04：`排队 01` 在 `排队 02` 上方）。

---

## 4. 文案（定稿）

| 位置 | 文案 |
|---|---|
| 输入框 hint | `问账本、问书里的说法` |
| 输入前缀 | `>` |
| 工具条 | `＋`、`<模型名> ⌄`、`<档位> ⌄`、`@`、`/`、`MIC`、`ATT` |
| 占位模型 chip | `选择模型` |
| 无操作 toast | `即将支持` |
| 快捷菜单 | `引用书目 @`、`命令 /`、`附件`（行尾 `即将支持`） |
| 模型弹层标题 / 副标 | `选择模型` / `当前配置 · <配置名>` |
| 模型弹层空态 | `这个配置还没有缓存模型。` `先点下方按钮从配置拉取模型列表。` |
| 模型拉取按钮 | `拉取模型` / 拉取中 `拉取中…` |
| 模型拉取结果 toast | `已拉取 N 个模型` |
| 模型拉取 0 条 | `这个配置没有返回可用模型` |
| 模型弹层右注 | `仅当前会话生效` / `新会话默认：<model>`；无缓存时 `拉取完成前不改动当前会话` |
| 强度弹层标题 / 副标 | `思考强度` / `按当前配置自动适配协议` |
| 强度档位 / 英文 | `低` `中` `高` `极高` `最大` / `LOW` `MED` `HIGH` `XHIGH` `MAX` |
| 强度说明 | `默认档位在「设置 · 模型配置」里按配置各存一份。` `这里改的是本会话，重开 app 回到同一会话仍保持。` |
| `@` 弹层标题 / 副标 | `// 引用书目` / `知识库 · <N> 本` |
| `@` 行尾 | `<N> 章` |
| `/` 弹层标题 / 副标 | `// 命令` / `选中后补参数` |
| `/` 三条 | `/查账` · `按条件查本账本`；`/搜书` · `在知识库里检索`；`/记账` · `确认卡记一笔` |
| 弹层快捷键条 | `↑↓ 选择` · `Enter 插入`（`/` 弹层为 `Enter 填入`）· `Esc 关闭` |
| 空态 | `知识库还没有导入书` / `没有匹配的书` / `没有匹配的命令` |
| 排队卡标签 / 预览 | `排队 01`（两位） / 原文首行省略 |
| 排队卡操作 | `编辑`、`撤回`、`打断并发送`（非流式 `发送`） |

---

## 5. 视觉（只引用 token，不写值）

### 5.1 Token 引用

| 用途 | token |
|---|---|
| 页面 / 卡片底 | `T.color.bg` / `T.color.surface` |
| 弹层遮罩 | `T.color.scrim` |
| 主文 / 次文 / 弱文 | `T.color.ink` / `T.color.ink2` / `T.color.ink3` |
| 强调（chip、选中、发送键、强度大字） | `T.color.accent`、`T.color.onAccent` |
| 停止键底 / 禁态底 | `T.color.surface3` / `T.color.surface2` |
| 强调 1dp 描边（输入卡片 / 选中行 / 强调 chip / 弹层顶 / 按钮） | `T.color.line`（accent 30%） |
| 弱 1dp 描边（普通 chip / 未选行 / 弹层行） | `T.color.line2`（accent 14%） |
| 分隔线 / 虚线（强度说明顶边） | `T.color.sep`（accent 15%；`line` / `line2` / `sep` 三者不互相替代） |
| 微光 / 选中渐变起点 | `T.color.glow`；选中行用 `T.color.selectedWash`（`get() = glow` 的别名） |
| 强度「最大」渐变亮部 | `T.color.accent2` |
| 危险（既有 stop 态，不在本设计新用） | `T.color.danger` |
| 圆角 / 间距 / 字号 / 动效 | `T.radius.*`、`T.space.*`、`T.font.mono / tiny / micro / caption / body`（`T.font.mono` = `T.font.body` 的别名，全局字族 `T.font.family = "monospace"`）、`T.motion.fast / base / slow / sheet / spring` |

### 5.2 尺寸（dp / sp）

| 元素 | 值 |
|---|---|
| 输入卡片 | 圆角 8、描边 1、内边距 9 / 8 / 7、卡片外阴影/外发光 `glow` |
| 输入文字 | 13sp、行高 1.55、hint 同字号 `ink3`、前缀 `>` `accent` |
| 工具 chip | 11sp、圆角 3、内边距 4×6、间距 5、描边 1；模型 chip 最大宽 118、单行省略 |
| 发送键 | 视觉 32×32 圆角 5；热区 ≥44×44；enabled `accent` 底 + `onAccent` 字 + `glow`；stop `surface3` 底 + `accent` 描边/字 |
| 排队区 | 左右 12、与卡片间距 6、卡片间距 5 |
| 排队卡 | 圆角 5、`surface` 底、1dp `line` 描边、内边距 6×8；`qTag` 9sp `accent` + 1dp `line` 描边 + 圆角 2 + 内边距 1×5；`qText` 12sp 单行 ellipsis；`qActs` 10sp `ink3`、间距 8；`qGo` `accent` 字 + `line` 描边 + 圆角 3 + 内边距 3×7 |
| 底部弹层 | 仅上圆角 10、`surface` 底、顶边 1dp `line`、内边距 10 / 12 / 14、顶部 34×3 抓手；标题 13sp 粗 + 副标 10sp `ink3` 右对齐 |
| 模型行 | 圆角 4、1dp `line2`、内边距 9×8、行距 6；`rad` 10sp；`nm` 12sp；`ctx` 10sp `ink3`；选中：`accent` 描边 + `selectedWash` 渐变底 + `accent` 字 |
| 弹层底栏 | 按钮 11sp `accent` + 1dp `line` 描边 + 圆角 3 + 内边距 7×12；说明 10sp `ink3` 右对齐 2 行 |
| 强度大字 | 26sp 粗 `accent` + `glow`；`最大` 用 `accent → accent2` 静态横向渐变；英文标 10sp `ink3` 字距 0.14em |
| 强度轨道 | 高 6、圆角 2、未选 `surface3`、已选 `accent` 分段（`repeating-linear` 效果用 4–6dp 实/空相间）；刻度 1×9 `ink3` 50%；拇指 14×22 `accent` 圆角 2 + `glow`；标签 10sp `ink3`，已过档位 `accent` |
| 强度说明 | 10sp `ink3`、虚线顶边（`sep`）、上边距 6、行高 1.5 |
| `@` / `/` 弹层 | 圆角 6、`surface` 底、1dp `line` 描边、内边距 8、左右外边距 12、距卡片 6；头 11sp `accent` 粗字距 0.10em；行圆角 4、1dp `line2`、内边距 9×8、行距 5；`no` 10sp `ink3` 宽 18；`nm` 12sp；`meta` 10sp `ink3`；选中行同模型选中样式；`kbd` 9sp 描边圆角 2 内边距 1×4 |
| 动效 | 弹层 240 `T.motion.sheet`；`@` / `/` 弹层 160 淡入 + 上移 4dp；发送键形变 160 交叉淡入；按压 160 / 200 回弹；队列卡出现/收起 180 |

### 5.3 主题

- 所有色值由 D1 的 blue / amber 两套 token 给出；本 spec 不新增任何 hex。
- 字体：全局字族 `T.font.family = "monospace"`；显式等宽文本用 `T.font.mono`（= `T.font.body` 15/400，可直接传 `applyFont`）；小标 / 角标 / `[ EN ]` 用 `T.font.tiny`（9/500）；**不写 `sans-serif` / `serif` 字族字面量**。
- 描边三分：`T.color.line`（强调，30%）、`T.color.line2`（弱，14%）、`T.color.sep`（分隔/虚线，15%），三者不互相替代；选中行底色用 `T.color.selectedWash → 透明` 渐变（`selectedWash` 为 `glow` 别名）。
- 两套主题结构完全一致，截图见 `shots/`（`*-blue.png` / `*-amber.png`）。

---

## 6. 空态 / 异常 / 边缘

| 场景 | 表现 |
|---|---|
| 输入为空 | 显示 hint + `>`；发送键 disabled |
| 未配置 / key 失效 | 既有 hint 文案保留；发送键禁用；点模型 chip 仍开弹层，空态 + 拉取按钮；点拉取由 D3 返回错误 → toast 原文（如 `先在设置里填模型 key`） |
| 流式中 | 输入框可编辑；空输入显示 `■`；输入后显示 `↑` |
| 输入超长 | 5 行封顶、内部滚动；发送内容为完整文本（不截断） |
| 排队文本超长 | 卡片内单行省略；完整文本保存在 D3 队列记录里 |
| 模型名超长 | chip 118dp 省略；弹层行内省略 |
| 模型很多 / 很多书 / 很多排队 | 列表内部滚动；选中行自动滚入可视区；排队区封顶 ~192dp |
| 无缓存模型 / 拉取失败 / 拉取 0 条 | 见 §3.4 三态 |
| 无书 / 无匹配 | 见 §3.6 空态 |
| 360 宽 / 刘海 / 挖孔 | 工具条单行不换行；模型 chip 收缩；左右内边距 12；卡片不超出屏幕 |
| 重启后残留队列、当前不在流式 | 卡片仍显示；`qGo` 文案变 `发送` |
| 快速连点发送 | 首次点击后输入清空/加入队列，二次点击落到新状态（不会重复入队同一文本） |
| 弹层打开时切到别页 | 弹层挂在本页根，随页面隐藏；返回后保持原弹层状态（`AgentScreen` retain 规则） |
| 减少动画 | 无缩放/位移，仅状态切换 |

---

## 7. 验收标准（可判定）

- **V1** 工具条在 390 与 360 宽下同时显示全部项：`＋`、模型 chip、强度 chip、`@`、`/`、`MIC`、`ATT`、发送键，无换行、无裁切、无横向滚动。
- **V2** 点 `MIC` 或 `ATT` 弹出 toast `即将支持`，输入框内容、队列、模型/档位均不变。
- **V3** 点模型 chip 打开弹层：行数 = 当前生效配置的缓存模型数；当前会话模型行显示 `●` 与选中样式；每行右侧有 ctx 标签；底部有 `[ 拉取模型 ]` 与新会话默认模型说明。
- **V4** 当前配置无缓存时，模型弹层不显示模型行，而显示空态文案 + `[ 拉取模型 ]`；点按钮触发 D3 拉取，成功后出现列表并 toast `已拉取 N 个模型`，失败 toast 错误且按钮恢复。
- **V5** 在模型弹层选另一模型：弹层关闭，chip 文案变为新模型；切到其它会话再切回，仍是该模型（D3 持久化）；新建会话后 chip 显示设置里的默认模型。
- **V6** 强度弹层列出五档 `低 / 中 / 高 / 极高 / 最大`；点任一标签或拖动滑块，拇指与大字吸附到该档；关闭再开为最后档位；同会话重开保持；新会话回到 D3 默认档位。
- **V7** 选 `最大` 时大字为 `最大` + `[ MAX ]`，呈 `accent → accent2` 渐变并带静态发光（与 `08-effort-max-*.png` 一致），无动画。
- **V8** 输入 `@` 或点 `@` 打开书目弹层：列出知识库全部书（`NN` + `《书名》` + `N 章`）；继续输入过滤不区分大小写；`↑↓` 移动选中、`Enter` 或点行把触发词替换为 `@书名 `（带尾随空格）并关弹层；`Esc` / 返回关弹层；无书 / 无匹配分别显示对应空态文案。
- **V9** 输入 `/` 或点 `/` 打开命令弹层：恒为 `/查账`、`/搜书`、`/记账` 三条（带说明）；选中后插入 `/命令 ` 并可继续补参数；无匹配显示 `没有匹配的命令`。
- **V10** 流式中：输入框可输入；输入为空时发送键为方形 `■`（停止），输入非空时为 `↑`；点 `■` 只停止当前生成，不自动发送队列。
- **V11** 流式 + 输入非空点 `↑`：不打断当前生成；输入框清空；输入框上方出现一张新排队卡，`qTag` 为 `排队 NN`；连续追加多条按加入顺序排列且序号连续。
- **V12** 每张排队卡有 `编辑`、`撤回`、`打断并发送` 三个操作；点 `编辑`：该卡消失、其文本进入输入框（输入框原有内容保留在前、换行分隔）并把光标移到末尾。
- **V13** 点 `撤回`：该卡移除，其余序号重排；无确认框。
- **V14** 点 `打断并发送`：当前生成立即停止（保留已生成内容并显示 `已停止`，归 D4），该条立即发出成为当前消息，其余队列前移。
- **V15** 当前生成自然结束后，D3 自动发队首，队列 UI 随之重排；全部发完后队列区收起。
- **V16** 重启 app 后，未发出的队列卡仍显示在输入框上方；此时（非流式）`qGo` 文案为 `发送`。
- **V17** 打开模型/强度弹层时软键盘收起；打开 `@` / `/` 弹层时键盘保持并显示上方弹层。
- **V18** 用 blue 与 amber 分别走一遍 V1–V16，界面与 `shots/` 对应截图一致；代码里无手写色值（全部 `T.color.*`）。
- **V19** `.\gradlew.bat testDebugUnitTest --no-daemon` 全绿；新增纯逻辑单测覆盖 §8.4 列出的纯函数。

---

## 8. 影响面

### 8.1 文件所有权（split D5）

| 文件 | D5 做什么 | 不做什么 |
|---|---|---|
| `app/src/.../ui/AgentScreen.kt` | **仅 composer / 输入 / 排队卡片挂载段**：用 `QueueCardsView` + `PromptBarView` 替换原 `input + sendBtn` 构建；`applyInsets` 的 composer 底距；`renderComposer()` 改为调子 View `render(...)`；保留 hint / consent 两行 | 不碰顶栏、仪表条、消息列表/adapter、 degradeBar、confirm 段；不写 `sendCurrent` / `stopGeneration` / 事件回调业务（D3 写） |
| `app/src/.../ui/PromptBarView.kt` | **新增**：输入框 + 工具条 + 发送键 + 三个 Popover 的 View 与纯渲染 | 不直接调 `AgentWiring` / `AgentPrefs` / `SessionStore` |
| `app/src/.../ui/QueueCardsView.kt` | **新增**：排队卡片列表渲染与三个动作回调 | 不改队列数据/持久化 |
| `app/src/.../ui/AgentUiState.kt` | **新增输入 / 弹层 / 队列视图字段与纯函数 + 会话/队列字段**（`prompt`、`queue`、`sessionModel`、`sessionEffort`、`applySession`、`setQueue`，见 §8.3）；不改消息/流式/确认卡既有字段语义 | 不引入 Android 依赖（保持 JVM 可测）；不碰 D4 的 `AgentRow` / `rowsGen` / `rows()` |
| `design/ascii-promptbar/**` | 本 spec + `shots/` | — |
| 其它（`AgentPrefs`、`SessionStore`、`AgentLoop`、`Provider*`、`SettingsPage`、`T.kt`、主题资源、`TabBar`、`Sidebar`、Manifest、Gradle、`PROJECT.md`） | — | **不碰**（归 D1 / D2 / D3 / 协调者） |

### 8.2 接缝签名

**D5 视图暴露给 `AgentScreen`（D5 写；名称以此为准）**

```kotlin
class PromptBarView(context: Context) : LinearLayout(context) {
    interface Listener {
        fun onInputChanged(text: String)
        fun onSend(text: String)            // 非流式：发送；流式：入队（由 AgentScreen/D3 判定）
        fun onStop()
        fun onModelClick()
        fun onEffortClick()
        fun onPickModel(model: String?)     // 弹层选行 → promptSetModel
        fun onPickEffort(effortKey: String?) // 弹层选档 → promptSetEffort
        fun onPullModels()                  // 拉取按钮 → promptPullModels
        fun onAtClick()
        fun onSlashClick()
        fun onQuickPick(kind: QuickKind)    // AT / SLASH / ATTACH
    }
    var listener: Listener?
    fun render(s: PromptUiState, books: List<BookRef>, commands: List<CmdRef>, models: List<ModelOption>)
    fun focusInput()
    fun text(): String
    fun setInput(text: String, cursorAtEnd: Boolean = true)
    fun closeSheet()
}

class QueueCardsView(context: Context) : LinearLayout(context) {
    interface Listener {
        fun onEdit(id: String)
        fun onWithdraw(id: String)
        fun onInterruptSend(id: String)
    }
    var listener: Listener?
    fun render(items: List<QueuedMessage>, busy: Boolean)
}

// D5 便捷别名（D3 最终类型为准）
typealias ModelOption = CachedModel          // CachedModel(id, ctx)
typealias BookRef = BookCatalog.Ref          // Ref(id, title, chapters)
typealias CmdRef = UserCmd.Item              // Item(cmd, label, hint)
```

**D5 调用 D3 的最终签名（以 `design/ascii-core/spec.md` 为准）**

| 能力 | D3 最终签名 | 用在 |
|---|---|---|
| 当前配置 + 模型缓存 | `AgentPrefs.activeProfile()`；`AgentPrefs.cachedModels(profileId = activeProfile().id): List<CachedModel>`（D5 `typealias ModelOption = CachedModel`） | 模型弹层 |
| 拉取模型 | 不直调 `pullModels`：走 `AgentScreen.promptPullModels(cancel: Cancel?, onDone: (String) -> Unit)`（后台线程；主线程回调 JSON，成功 `ok:true` + `models` / `truncated`，失败 `kind/status/message`）；D5 负责 `PromptUiState.pulling` 与结果展示（成功刷新列表 + toast；失败 toast `AgentModels.kindLabel(kind, status) + message`，保留旧缓存） | 模型弹层 |
| 会话模型 / 生效模型 | `AgentPrefs.sessionModel(): String?`（nullable override）、`setSessionModel(model: String?)`、`effectiveModel(): String`；`AgentProfile.model` 即默认模型（**不引用 `defaultModel()`**） | 模型弹层、chip 文案 |
| 会话档位 / 生效档位 | `AgentPrefs.sessionEffort(): String?`（nullable key）、`setSessionEffort(effort: String?)`、`effectiveEffort(): String`；`AgentProfile.defaultEffort`（String key）即默认档位（**不引用 `defaultEffort()`**）；D5 用 `EffortLevel.parse(key)` 转 UI 枚举，展示取 `effectiveEffort()` | 强度弹层、chip 文案 |
| 排队读写（D3） | `AgentPrefs.queue(): List<QueuedMessage>`、`enqueue(text)`、`removeQueued(id)`（**不调 `interruptAndSend`**） | 排队卡片、发送键 |
| 知识库书目 | `AgentScreen.promptBooks(): List<BookCatalog.Ref>`（D5 `typealias BookRef = BookCatalog.Ref`） | `@` 弹层 |
| 命令表 | `AgentScreen.promptCommands(): List<UserCmd.Item>`（D5 `typealias CmdRef = UserCmd.Item`；三条：`/查账` `/搜书` `/记账`） | `/` 弹层 |

**唯一 wiring（D3 写，D5 不写）**：`AgentScreen` 的接线函数 `promptSubmit` / `promptSetModel` / `promptSetEffort` / `promptQueueEdit` / `promptQueueWithdraw` / `promptQueueInterrupt` / `promptPullModels` / `promptBooks` / `promptCommands`；D5 只挂 Listener：
- `PromptBarView.Listener.onSend(text)` → `promptSubmit(text)`（内部：忙 → `enqueue` + `setQueue`，闲 → `sendCurrent`）；
- `PromptBarView.Listener.onStop()` → `stopGeneration()`；
- `onPickModel(model)` → `promptSetModel(model)`；`onPickEffort(key)` → `promptSetEffort(key)`；`onPullModels()` → `promptPullModels(cancel) { json -> ... }`；
- `QueueCardsView.Listener.onEdit(id)` → `val t = promptQueueEdit(id)` 非空则 `promptBar.setInput(append(existing, t))`；
- `QueueCardsView.Listener.onWithdraw(id)` → `promptQueueWithdraw(id)`；
- `QueueCardsView.Listener.onInterruptSend(id)` → `promptQueueInterrupt(id)`（停当前 + 发该条，含空闲态直接发）；
- 自然结束 / 新对话 / 进页加载：D3 调 `state.applySession(prefs.session(), prefs.effectiveModel(), prefs.effectiveEffort())` 与 `state.setQueue(prefs.queue())`；发送成功后 D3 再 `setQueue(prefs.queue())`。
- D3 在 `AgentScreen` 收口 `composerText()` / `clearComposer()` 两个私有函数，D5 换 `PromptBarView` 时对应 `promptBar.text()` / `promptBar.setInput("")`。

### 8.3 `AgentUiState` 新增视图字段与纯函数（JVM 可测）

```kotlin
enum class PromptSheet { NONE, MODEL, EFFORT, AT, SLASH, QUICK }
enum class SendMode { DISABLED, SEND, STOP, QUEUE }
enum class QuickKind { AT, SLASH, ATTACH }

data class PromptUiState(
    var input: String = "",
    var sheet: PromptSheet = PromptSheet.NONE,
    var selectedIndex: Int = 0,
    var effortDraft: EffortLevel? = null,
    var pulling: Boolean = false,
    var modelLabel: String = "",
    var effortLabel: String = "高",
    var busy: Boolean = false,
    var configured: Boolean = true
)
```

- `AgentUiState` 新增（D5 拥有该文件）：

```kotlin
val prompt = PromptUiState()
var queue: List<QueuedMessage> = emptyList()
var sessionModel: String = ""      // 生效模型（effectiveModel()）
var sessionEffort: String = ""     // 生效档位 key（effectiveEffort()，EffortLevel.key）
fun applySession(s: SessionState, effectiveModel: String, effectiveEffort: String) {
    sessionModel = effectiveModel
    sessionEffort = effectiveEffort
    prompt.modelLabel = effectiveModel
    prompt.effortLabel = EffortLevel.parse(effectiveEffort)?.label ?: "中"
}
fun setQueue(items: List<QueuedMessage>) { queue = items }
```

- **与 D4 不重叠**：D4 的 `AgentRow` / `rowsGen` / `rows()` / `thoughtLineFor()` 与 D5 的 `prompt` / `queue` / `sessionModel` / `sessionEffort` / `applySession` / `setQueue` 分属不同字段与方法，合并冲突按字段并集；`onDone` / `onDelta` 里 D4 只写消息/ThoughtLine 字段，D5 不碰消息列表。
- 纯函数（`AgentUiState` 同级或 `PromptLogic.kt`，无 Android 依赖）：
  - `sendMode(busy, configured, text): SendMode`
  - `detectTrigger(text, cursor): Trigger?`（`AT`/`SLASH` + query + token 起止）
  - `applyPick(text, cursor, trigger, replacement): Pair<String, Int>`
  - `filterBooks(books, query)`, `filterCommands(cmds, query)`
  - `editIntoInput(existing, itemText): String`
  - `queueTag(index): String`（`排队 01`）
  - `effortLabel(level)` / `effortEn(level)`

### 8.4 测试清单

| 测试 | 覆盖 |
|---|---|
| `PromptLogicTest`（新增） | `sendMode` 四态 + 未配置；`detectTrigger` 的 `@` / `/` 触发、行首 `/`、空格分隔、删字符关弹层；`filterBooks` 忽略大小写与空查询；`filterCommands` 三条与无匹配；`applyPick` 替换 token + 尾空格 + 光标位置；`editIntoInput` 空/非空两路；`queueTag` 补零与重排；`effortLabel/effortEn` 五档 |
| `PromptUiStateTest`（新增） | 弹层开合、`selectedIndex` 夹取、`pulling` 状态切换；`applySession` 写 `sessionModel/sessionEffort` 并刷新 `modelLabel/effortLabel`（非法 effort → `中`）；`setQueue` 替换队列 |
| 既有 248 例 | 全绿，不改断言 |
| 仪器/截图 | 对照 `shots/` 的 11 个状态 × blue/amber |

### 8.5 截图清单（`design/ascii-promptbar/shots/`）

| 文件 | 状态 |
|---|---|
| `01-idle-{blue,amber}.png` | 空态 + PromptBar + 七工具项 + disabled 发送键 |
| `02-streaming-{blue,amber}.png` | 流式中：输入为空 → 方形停止键 |
| `03-queue-{blue,amber}.png` | 流式中 + 输入有字 + 两张排队卡（`↑` 发送入门） |
| `04-queue-edit-{blue,amber}.png` | 编辑一条后：卡片消失、文本回到输入框 |
| `05-model-{blue,amber}.png` | 模型弹层：已缓存列表 + 选中态 + ctx + 拉取按钮 |
| `06-model-empty-{blue,amber}.png` | 模型弹层：无缓存空态 + 拉取按钮 |
| `07-effort-{blue,amber}.png` | 强度弹层：五档 + 当前 `高` |
| `08-effort-max-{blue,amber}.png` | 强度弹层：`最大` 静态渐变高光 |
| `09-at-books-{blue,amber}.png` | `@` 弹层：知识库书目 + 选中态 + 快捷键提示 |
| `10-slash-cmds-{blue,amber}.png` | `/` 弹层：三条命令 + 选中态 + 快捷键提示 |
| `11-toast-{blue,amber}.png` | 点 MIC / 附件后的 `即将支持` toast |

### 8.6 不做

- 不实现语音输入、文件选择、任何真实附件上传（只 toast）。
- 不新增命令、不自定义 `/` 命令参数校验（D3 负责解析与上下文代入）。
- 不实现拉取模型 HTTP 调用逻辑、协议适配、排队持久化/自动发送状态机（全归 D3）。
- 不改 SettingsPage 的默认模型 / 默认档位入口（归 D3）。
- 不改 `AgentScreen` 顶栏、仪表条、消息列表、 degradeBar、confirm 卡。
