# S3 · 账本页与 agent 对话页（原生 View）
> 阶段：S1 设计（Codex） · 任务 `agent-001/w4b` · 2026-12-15。唯一需求源：`PROJECT.md §12`（`§12.1` 原生 View / 两 tab，
> `§12.2` 降级，`§12.3` 仪表，`§12.5` 记忆，`§12.8` 方案）；运行时合同见 `spec-s2-runtime.md`，数据口径见 `spec-s1-data.md`。
> **本文只定义结构与行为，不定义视觉值。** token 一律取自 `spec-s3-ui-nav.md §2`（`T.font.*` / `T.color.ink*` /
> `T.motion.*` / `T.size.*`）；确认卡、仪表条、降级条、空态直接用 nav §3 的 `ConfirmCard` / `RoundMeter` /
> `DegradeBar` / `StateView`，本文只写差异。适用 minSdk 24，深浅色随 token 自动切换；不用 Compose、不用 WebView。

## 0. 硬约束
1. **语义不变**：0.40 账本页功能逐项保留（`PROJECT.md §5`「账本」），S3 只换实现与视觉。
2. **不写视觉常量**：出现具体色值 / dp / sp 即评审不通过；只允许 token 名与比例。
3. **手势优先级**：横向归轮播、纵向归页面滚动；位移超 `T.gesture.slop` 时一次性锁定方向，锁定后不改判。
4. **单一状态源**：账本页只有 `LedgerUiState`，对话页只有 `AgentUiState`，View 不做二次推导。
5. **无障碍**：可点区域有 `contentDescription`；金额朗读带单位与正负；系统「移除动画」时动效退化为跳转。

## 1. 账本页

### 1.1 结构
```
LedgerScreen（纵向滚动容器，唯一滚动体）
├ TopBar：月份按钮「2026年12月」 · 「今日」按钮（不在今天时出现）
├ Segment：今日 | 本月
├ Summary：支出大字 + 收入 / 存钱 / 结余 三格 + 口径提示行
├ BarCarousel：本月每天三色柱，选中日居中放大，可横滑 / 点选
├ CategoryBar：分类占比条（只读）
├ RecordList：按日分组，组头「12月15日 周一 · 支出 ¥xx」+ 组内记录行
└ FAB「记一笔」
MonthPicker / EntryEditor：底部弹层，独立于滚动体
```
- 弹层遮罩点击关闭；返回键：弹层 → 页面。列表与整页共用一个滚动容器，**不做嵌套滚动**；轮播滚出视口后不吸顶。
- **纵向手势全归页面滚动**，只有轮播与横向可滚的组内区域（占比条图例、长备注）拦截横向；其余横向手势一律不消费。

### 1.2 状态
`LedgerUiState`（唯一状态源）：`mode: DAY|MONTH` · `selectedDate` · `visibleMonth` · `monthPickerOpen` ·
`editor: EditorState?`（null=关闭，新建时 recordId=null）· `drag: Idle|Tracking(offset,velocity)|Settling` ·
`monthData`（整月聚合：每日三色合计 / 分类占比 / 按日分组记录）· `loading` · `error`。
- 以 `visibleMonth` 一次取整月数据，选中日只是视图下标；月内切换不查库，跨月才重查。
- `MONTH`：Summary 与列表显示整月，标签「本月支出」。`DAY`：只显示选中日。
- **点柱 = 切回 `DAY` 并选中该日**；点「今日」= 选中今天 + `DAY` + 轮播回中。轮播只含当月，不跨月。
- 沿用 0.40 的隐式行为（`app.js:1091` 箭头 / `:1108` 分段 / `:1126` 今日）：① **左箭头**翻上月时模式强制切 `MONTH`，
  右箭头保留当前模式且当月时禁用；② 点「今日」分段（含已在日模式但选中日不是今天）把 `view` 与选中日一起重置到今天；
  ③ 手动挑过日期 / 翻过月后不再自动跟随今天，只有点「今日」或回到 `DAY` 分段才恢复跟随。

### 1.3 Summary
- 结构：支出大字（`T.font.display`，前缀 `¥`）+ 三格等宽（数字 `T.font.num`，收入 / 存钱 / 结余）+ 一行口径提示
  （`T.font.caption`）。
- **口径必须与 0.40 一致**（`app.js:891 renderLedgerBody`），不要改成「当日三项相减」：

| 字段 | 日模式 | 月模式 |
|---|---|---|
| 支出大字 | 选中日 `expense` 合计，标签「今日支出」/「M月D日支出」 | 整月 `expense`，标签「本月支出」 |
| 收入 / 存钱 | **当月 1 日 → 选中日次日**的累计 | 整月累计 |
| 结余 | **历史累计**（截至选中日次日 0 点，`income − expense − save`） | 历史累计（截至该月末） |

- 提示文案沿用 0.40：「收入、存钱为当月累计；结余为历史累计」；历史月/日改为「…结余算到 M 月底 / M月D日为止」。
- 0 值显示 `¥0.00` 不隐藏格子；结余为负用 `T.color.danger`；金额文本长度超阈值（同 0.40 的 `money().length > 10`）
  时降一档 `T.font.amountLong`，不换行不裁切。
  切日 / 切月数字走 `T.motion.counter`，不逐位翻转；加载失败保留上次数值并标灰（§1.9），不显示 `--` 冒充 0。

### 1.4 柱形轮播
- **结构**：横向 `RecyclerView`（或等价自绘），一屏可见天数由 `T.size.bar` 与屏宽决定（不写死天数）；每天一根三色柱
  （支出 `T.color.expense` / 收入 `T.color.income` / 存钱 `T.color.save`），柱高按当月最大值归一化，零值画基线点；
  柱宽 `T.size.bar`，选中柱放大到 `T.scale.bar`，下方显示日期与当日支出。
- **状态**：`Idle` 选中日居中；`Tracking` 逐帧跟手、柱不缩放；`Settling` 弹簧落位到整数格，高亮在落位瞬间切换。
  当月只到今天为止，不存在未来柱。
- **手势（0.40 既有手感，不得丢）**：
  - 横向拖动 **1:1 跟手**，不加阻尼、不加加速。
  - 慢拖（速度未过阈值，或抬手前最近一次移动已超采样窗口）：就近落位，最多一格；快拖（过阈值且仍在动）沿方向**多走一格**，只多一格，不按速度累加。
    阈值**复刻 0.40 `app.js:604` 的甩动判定**（速度阈值 + 最近移动仍新鲜，缺一不算），不复用抽屉 / 弹层的 `T.gesture.fling`（量级不同）；nav 补专用 token 则以其为准。
  - 纵向手势锁定后**不消费事件**，交还页面滚动；pointercancel / 纵向接管 → 静默回上次落位格，不切换、不反馈。
  - 手势结束后 60ms 内吞掉补发的 click（`app.js:587`），否则「拖到某天」被拽回；点按某天直接落位，落位中可被新拖动接管，不得双选中。
- **动效**：跟手 `T.motion.drag`（逐帧直出）、落位 `T.motion.settle`、放大 `T.motion.spring`；移除动画时直接跳转。
- **空态 / 异常**：当月无记录 → 全是基线点，选中日仍显示日期与 `¥0.00`，不显示文字占位（轮播本身即空态）；
  聚合查询失败 → 保留上次柱形并置灰，选中日数字仍可读，不画空图。

### 1.5 月份选择
- 入口 TopBar 月份按钮，用 nav §3.5 `BottomSheet`（`T.motion.sheet`）；内容：标题「选择月份」+ 年份行（左右箭头 + 年份）
  + 3×4 月网格。
- 状态：选中月 `T.color.accent` 实底 + `T.color.onAccent` 字；今天所在月加 `T.color.accent` 圆点；
  未来月 `T.color.ink3` 不可点，年份箭头不能翻到全未来年份。
- 行为：选月 → 关弹层 → 查询 → 更新 `visibleMonth`；**模式切到 `MONTH`**，选中日按 `defaultDayForView()`
  （`app.js:710`）：当月 → 今天，其他月 → **该月最后一天**（不是 1 日）。高亮「当前选中月」仅在 `MONTH` 模式下生效。
- 空态 / 异常：不适用空态（恒 12 格）；查询失败则回滚到旧月份并出错误条，不显示空网格、不关闭弹层。

### 1.6 分类占比条
- 水平堆叠条（高 `T.size.categoryBar`，圆角 `T.radius.pill`），按金额降序前 5 类 + 「其他」，下方图例（色点 + 名称 + 百分比，
  最多两行）。范围与 Summary 一致，占比 = 分类支出 / 总支出；总支出为 0 时整块隐藏。
- **只读**（同 0.40）：点按不筛选列表，不拦截任何手势（纵向滚动仍归页面）。无障碍整条朗读「餐饮 42%，交通 21%…」。

### 1.7 记录列表
- 结构：按日分组，组头左日期 + 星期（`T.font.micro`，`T.color.ink3`）、右当日支出合计；行 = 分类图标
  （`T.color.ink2`，nav §2.1 别名 `cat`）+ 分类名（`T.font.body`）+ 备注（单行省略，`T.color.ink3`）+
  金额（收入前缀 `+`、存钱前缀 `→`，颜色用语义色）。排序：日期倒序，同日内 `ts` 倒序。
- 交互：点行开 `EntryEditor`（预填全部字段，底部「删除」次要危险按钮）；删除需二次确认（「删除这笔记录？」/ 取消 / 删除），
  确认后原地移除并重算当日与当月聚合，列表用 `T.motion.listRemove` 收起。
- 编辑保存后行原地更新 + 短暂 `T.color.highlight` 底，不整页刷新、不跳滚动位置。
- 空态：范围内无记录 → 居中插图 + 「还没有记账」+ 副文案「点右下角记一笔」+ 主按钮「记一笔」；
  当月无记录但其他月有 → 文案改「这个月还没有记录」。
- 单条数据损坏（缺金额 / 非法 kind）→ 该行「数据异常」+ 金额 `--`，可删除，不影响其他行。

### 1.8 记一笔 / 补记
- 入口 FAB；**日期默认 = 当前选中日**（不是今天）。结构：分段「支出 / 收入 / 存钱」→ 金额输入
  （`T.font.amountInput`，数字键盘）→ 分类网格 → 日期行（未来日期禁用）→
  备注（可选）→ 保存。**分类集合原样保留 0.40**（`app.js:33`）：支出 餐饮 / 交通 / 好玩 / 日用 / 房租 / 其他；
  存钱 应急金 / 定投 / 其他存钱（仅 `save` 显示）；收入 工资 / 兼职 / 红包 / 其他收入。
- 校验：金额空 / 0 / 超两位小数 / 超 `T.limit.amount` → 保存禁用 + 行内错误；分类未选 → 保存时提示，不静默落默认值。
- 保存成功：关弹层，选中日跳到记录日期（不在当前月则切月），列表滚到该行并高亮。
- 写库失败：弹层不关、保留输入、底部错误条 + 「重试」；不得出现「界面已加、库里没有」。

### 1.9 空态 / 异常态汇总
| 场景 | 表现 |
|---|---|
| 首次进入、无任何记录 | Summary 全 0，轮播基线，分类条隐藏，列表空态 |
| 查询失败 | 顶部错误条（`T.color.surface3` 底 + `T.color.danger` 字）+「重试」；保留上次数据并标灰，不白屏 |
| 迁移未完成 / 字体放大 / 大屏 | 迁移期出骨架 +「正在整理数据」，可读旧缓存不阻塞；字体放大允许两行、三格改两行；内容最大宽 `T.size.contentMax` 居中；均不截断数字 |

## 2. agent 对话页

### 2.1 结构
```
AgentScreen
├ TopBar：标题「agent」· 状态点（就绪 / 生成中 / 降级）·「新对话」
├ MeterStrip：每轮仪表条（最近一轮），单行，可点开详情
├ MessageList：虚拟列表，自下而上增长
├ DegradeBar：降级条，贴底，仅降级时出现
├ Composer：输入框 + 发送 / 停止（同一位置切换）
└ ConfirmSheet：确认卡，底部弹层，盖在 Composer 之上
```
- 键盘弹起时 MessageList 收缩、Composer 跟随，TopBar 不上推。生成中发送键变「停止」，点按发 `agentCancel(runId)`。

### 2.2 状态
`AgentUiState`（唯一状态源）：`messages`（已落盘 + 流式临时消息）· `streaming: StreamingState?`（runId / 已收字符数 /
待刷新缓冲）· `pendingConfirms`（队列，最多 3）· `degraded: DegradedPayload?` · `lastMeter` ·
`keyState: Missing|Invalid|Ok` · `libraryEmpty` · `error`。状态只由 `__agentDelta` / `__agentDone` / `__agentConfirm` /
`__agentDegraded` 驱动（S2 §2）；本地输入不直接改写消息列表。

### 2.3 四类气泡
| 类型 | 来源 | 外观 | 默认展开 |
|---|---|---|---|
| 用户 | 本地 | 右对齐实底气泡（nav §2.1 `bubble` 别名，即二级表面色），无头像 | — |
| 模型 | SSE `text` | 左对齐无底色，`T.font.body`，Markdown 子集（粗体 / 列表 / 行内代码 / 表格） | 是 |
| 工具调用 | SSE `tool` | 折叠条「运行 sql」+ 参数首行截断，底色 `T.color.surface3` | 否（一行） |
| 工具结果 | 运行时 | 紧贴调用条下方，折叠「返回 12 行 · 0.3s」，展开为等宽文本，超 `T.size.toolResultMax` 内部滚动 | 否 |
- 调用与结果按 `tool` 事件 id **成对**，结果到达后调用条右侧显示耗时与行数。
- 工具结果**永不进 Markdown 渲染**（防注入），按纯文本显示，长行横向滚动。
- 一次回复多个工具调用按序堆叠，正文在最后；正文前工具块可整体折叠为「3 次查询」。

### 2.4 流式上屏节流
- 原生层把 SSE delta 累积到 `StringBuilder`，**每 `T.time.frame`（约一帧）最多回调一次**，合并同帧所有 delta；
  不逐 token 触发重排。
- View 只「追加到当前气泡尾部」，气泡高度按增量测量；不每帧全文重新布局。Markdown 完整重排只在停止 / 完成时做一次。
- 自动跟随仅在用户贴底时生效；上滑超 `T.gesture.scrollDetach` 即脱离，出现「回到底部」浮钮，回底恢复。
- 首 token 前三点呼吸占位 `T.motion.thinking`；超 `T.time.slowFirstToken` 显示「仍在等待模型…」，不报错。

### 2.5 长对话虚拟列表
- `RecyclerView` + 稳定 id（`agent_msg.id`）；流式消息用固定临时 id，落盘后替换 id 并保持滚动位置。
- 只保留可见区 ± `T.size.listWindow` 屏的 View；单条超 `T.size.msgCollapsedMax` 默认折叠为「展开全文（约 1.2k 字）」，
  展开后在同一 item 内滚动，不新建消息。
- 进入时取最近 `T.size.historyPage` 条，滚到顶再取上一页；顶部加载指示器不推动内容跳动。

### 2.6 中断生成
- 点「停止」→ 本地立即冻结已显示文本（不清空），调 `agentCancel(runId)`；`stop="cancelled"` 后气泡尾部加灰字「已停止」+
  「继续」（以当前上下文重发，不重复用户消息）。
- 停止后仍在跑的工具若返回，结果折叠显示并标「已取消后返回」，不再触发新轮次。
- 中断不删已落盘内容；重进页面能看到半截回复与「已停止」标记。

### 2.7 确认卡
- 位置：底部弹层 `T.motion.sheet`，盖住 Composer，遮罩不可点穿。出现条件：`__agentConfirm` 到达
  （记忆提议 / 方案修改 / 书籍删除）。
- **一次一卡**，队列最多 3 张；当前卡关闭后自动弹下一张，队列顶部显示「还有 2 项待确认」。
- 内容：标题一句话 + diff（`＋` `T.color.income` / `−` `T.color.danger` / `~` `T.color.accent`，逐行等宽，
  与 nav §3.1 `ConfirmCard` 的 Diff 一致）+ 理由 + 来源（书 · 章 / 对话）。
- 按钮：`cancel` 次要 / `keep`「先放着」（仅 memory）/ `accept` 主按钮（文案随 kind：记住 / 接受 / 删除）。
  删除类主按钮 `T.color.danger` 实底，**不提供「不再询问」**。
- 关闭后焦点回 Composer，不自动滚消息列表。卡无超时；离开页面保留在内存，回来重新弹出（进程死亡即丢，S2 §10）。

### 2.8 每轮仪表条
- TopBar 下方单行，高 `T.space.xl`（nav §3.2），仅有 `lastMeter` 时显示；内容与 S2 §5.3 同源：
  `ctx 12.4k/128k · in 3.1k out 412 · 2.4s · tools 3`。
- 生成中实时更新 ctx / in / out，耗时逐秒跳，结束后定格；点按展开工具明细、是否压缩、停止原因。不显示金额与费用（S2 §5.3）。
- 超 `T.pct.meterWarn` 数字转 `T.color.warn`，超 `T.pct.meterDanger` 转 `T.color.danger`；不弹窗、不打断。

### 2.9 降级条
- 位置贴底、Composer 上方；出现条件：`__agentDegraded` 非空或 `stop ∈ degraded/timeout/limit`。
- 结构：一行（图标 + 原因 + 动作）+ 可折叠片段列表。文案与动作**直接沿用 nav §3.3 `DegradeBar` 四态**
  （`offline` / `timeout` / `keyInvalid` / `rateLimited`），本文不另写一套。
- 片段：卡片标来源（`书 · 第 3 章` / `账本 · 2026-11`）+ 原文摘录（最多 `T.size.snippetMax` 行，超出「展开」）；
  **不生成任何新句子**，不加过渡语（S2 §11）。
- 重试成功即收起；key 失效时常驻到 key 更新。仅限流类可手动关；断网与 key 失效不可关，避免误以为已恢复。

### 2.10 引用来源
- 正文引用书片段：行内角标 `[1]`（`T.color.accent` 上标），点按滚到本轮下方「来源」区并高亮对应卡片。
- 来源卡片：书名 · 第 N 章 · 片段首句（两行截断）；点按打开阅读器并**定位到该 offset**（`readChapter` 有 offset，可行），
  传参 `bookId, chapter, offset`，阅读器实现见阅读器 spec。书已删 / 索引失效时卡片置灰「原书已移除」，点按只提示。
- 账本引用角标相同，点按跳账本页并定位到对应月份（不定位单条，避免隐私闪现）；编号按本轮出现顺序、不跨轮复用。

### 2.11 空态
| 场景 | 表现 |
|---|---|
| 未配置 key | nav §3.6 `StateView` 居中卡片「先接上你的模型」+ 主按钮「去设置」+ 次按钮「先看看能做什么」（三条示例，只读） |
| 已配 key、首次进入 | 固定问候一句（不调模型）+ 三条建议问题 chip（点按只填入输入框，不自动发送） |
| 无书架 / 无账本数据 | 不阻断；Composer 上方一行浅提示（「还没有导入书，问答只用账本数据」/「账本还是空的，回答会更泛」）+ 去导入 |
| 有旧会话 | 直接显示最近一次会话，不显示空态 |

### 2.12 异常态
| 场景 | 表现 |
|---|---|
| key 失效 401/403 | 停流、保留已出文本、降级条常驻 + 片段；可继续输入，但发送前提示先换 key |
| 限流 429 | 停流，「请求太频繁，稍后再试」+ 倒计时（读 `Retry-After`，缺省 30s）；**不判 key 失效** |
| 超时 | 停流，「这次没等到回答」+「重试」；已出文本保留并标「未完成」 |
| 断网 | 不发请求，直接片段；发送键仍可用（重试即重发） |
| 5xx | 未出文本自动重试 1 次；仍失败 → 降级条 + 片段 |
| 其他 4xx | 错误体原文等宽折叠展示 +「复制」；不重试、不生成片段 |
| `E_BUSY` / 写库失败 | 前者 Composer 置灰「上一条还在生成」；后者气泡标「未保存」+ 重试，不静默丢 |

### 2.13 记忆与方案在对话里的呈现
- **记忆提议**：`memory propose` → 确认卡（kind=`memory`），显示「将记住：<一句话>」+ 来源 + 理由；按钮「取消 / 先放着 / 记住」。
  选「先放着」进「待处理」，卡片关闭，消息流留系统行「已放入待处理 · 去记忆页查看」。
- **记忆召回**：`memory recall` 结果作工具结果块「召回 2 条记忆」，不插正文；正文引用记忆时行内标「（用户自述）」，
  与书引用角标区分。
- **方案修改**：`proposal propose` → 确认卡（kind=`proposal`），diff 按组（目标比例 / 买卖计划 / 定投规则）显示旧值 → 新值，
  下方理由与引用书观点；按钮「取消 / 接受」。接受后写新版本，消息流留「方案已更新到 v7 · 查看」；拒绝留「方案未改动」。
- 方案卡与记忆卡不合并，按到达顺序排队（§2.7）。对话内不提供编辑入口，只「查看」跳方案页；手改在方案页完成（S2 §9）。

## 3. 验收（可判定）
1. 账本：切「本月」后标签变「本月支出」，收入 / 存钱为整月累计、结余仍为历史累计（与 0.40 同日数据对账一致）。
2. 轮播：横拖 1:1 跟手；慢拖最多一格、快拖多一格；纵向拖动时页面正常滚动；点柱切日并居中；点「今日」回今天。
3. 记一笔默认日期 = 选中日；未来日期不可保存；保存后列表与 Summary 同步更新、不整页刷新。
4. 对话：流式期间每帧最多一次重排（用 `T.time.frame` 采样计数验证）；上滑后不再自动跟随。
5. 降级与确认卡：断网无生成句子、只有带来源片段；429 不判 key 失效；写 / 删都出卡、无「不再询问」、队列上限 3。

## 4. 待用户拍板（`Q`）
- `Q1` 空态「先看看能做什么」的三条示例问题是否要按用户有无账本 / 书架动态取，还是固定文案？
- `Q2` 账本引用只跳月份不定位单条，是否可接受（定位单条体验更好但切换时会闪出隐私金额）？
- `Q3` 中断后的「继续」是重发整轮（含已出文本作为 assistant 前缀），还是丢弃半截重新生成？建议前者。
- `Q4` 降级片段默认收起还是默认展开前 3 条？（对应 `§12.12` 第 5 项「本地降级回答的体感」）
- `Q5` 记忆卡「先放着」是否等同「待处理」？现按 `§12.5` 三态只做待处理，不加第四态。

## 5. 依赖 `spec-s3-ui-nav.md` 的 token 名清单
核对：nav §2 已落盘，本文只用其中存在的名字，**未新增 token**；pi 在 nav 找不到即为缺项，报 `Q`，不要自行补值。
- 颜色：`T.color.bg` `T.color.surface` `T.color.surface2` `T.color.surface3` `T.color.ink` `T.color.ink2` `T.color.ink3`
  `T.color.sep` `T.color.scrim` `T.color.accent` `T.color.onAccent` `T.color.expense` `T.color.income` `T.color.save`
  `T.color.warn` `T.color.danger` `T.color.highlight`
- 字号：`T.font.display` `T.font.amountLong` `T.font.amountInput` `T.font.num` `T.font.title` `T.font.body` `T.font.caption` `T.font.micro`
- 尺寸 / 圆角 / 间距：`T.size.bar` `T.size.categoryBar` `T.size.contentMax` `T.size.meter`
  `T.size.toolResultMax` `T.size.msgCollapsedMax` `T.size.msgMax` `T.size.listWindow` `T.size.historyPage`
  `T.size.snippetMax` `T.size.touch` `T.size.row` `T.radius.pill` `T.radius.sheet` `T.radius.chip` `T.radius.card`
  `T.space.xs` `T.space.s` `T.space.m` `T.space.l` `T.space.xl` `T.space.xxl` `T.scale.bar`
- 动效 / 手势：`T.motion.drag` `T.motion.settle` `T.motion.spring` `T.motion.sheet` `T.motion.counter` `T.motion.thinking`
  `T.motion.listRemove` `T.motion.fast` `T.motion.base` `T.time.frame` `T.time.slowFirstToken` `T.gesture.slop` `T.gesture.fling` `T.gesture.scrollDetach`
- 阈值：`T.limit.amount` `T.pct.meterWarn` `T.pct.meterDanger`
