# S3 · 导航与设计系统（原生 View）
> 阶段：S1 设计（Codex） · 任务 `agent-001/w4a` · 2026-12-15
> 唯一需求源：`PROJECT.md §12`（`§12.1` 两 tab + 隐藏侧边栏，`§12.11` 替换顺序）。
> 范围：导航骨架、设计 token、跨页通用组件、替换顺序与回退。页面内部结构见 `spec-s3-ui-core.md`
> （账本 / agent）与 `spec-s3-ui-sidebar.md`（侧边栏各页 / 阅读器 / 分享卡）；本文是这两份的
> token 与导航唯一来源，冲突时以本文为准并回改那两份。
> 目标：原生 Android View（非 Compose、非 WebView），minSdk 24。
> **修订 r2（2026-12-16，`PROJECT.md §12.15`）**：A4「查询」页移入侧边栏（不占底部 tab）· A7 token 表批准。

## 0. 硬约束
1. 底部只保留两个 tab：`账本`、`agent`；其余入口全部进隐藏侧边栏（`§12.1`）。
2. 返回键沿用 `window.__back()` 语义：先关弹层 → 再回上级 → 再回账本 → 最后退出（完整栈见 §1.4）。
3. 视觉值只写 token 名；§2 是唯一 token 表。旧 `design/<feature>/` 与 0.40 CSS 变量只作参考，**不复制数值**。
4. 深色 / 浅色双套，跟随系统与手动切换结果一致；动效 140–280ms，列表不做逐条入场，尊重「移除动画」。
5. 写 / 删一律确认卡（§3.1）；本文只管导航、token、通用组件与回退，页面细节以 core / sidebar 为准。
6. 基准视口 390×844；360 宽时侧边栏取 `min(84%, T.size.sidebar)`、页边距降为 `T.space.m`；刘海 / 挖孔用 WindowInsets 避让，顶栏不低于状态栏。
7. 影响面：新增 `res/values/tokens.xml`、`res/values-night/tokens.xml`、`T.kt`、`BackDispatcher`、`UiFlags` 与 §3 通用组件；不改 0.40 既有 `app/**` 代码，行为差异一律走 `flag.*`（§4）。

## 1. 导航结构

### 1.1 信息架构
```
Root
├ Tab 账本        LedgerScreen（默认，冷启动固定回这里）
├ Tab agent       AgentScreen
├ Sidebar（覆盖层，默认隐藏）
│  ├ 数据   统计 · 查询 · 书架 · 分享卡
│  ├ agent  方案 · 记忆 · 知识库
│  └ 系统   外观 · 设置（声音 / 震动 / 数据 / 更新 / 关于）
└ Transient  确认卡 · 底部弹层 · Toast · 降级条
```
- 底部 tab 两项等分，无中间凸起；0.39 胶囊只保留选中滑动（`Q8`）。`§12.1` 的 10 项收成 9 个入口：「查询」保留但**收进侧边栏**（`§12.15` A4，不再占底部 tab）、更新收进「设置」；0.40 无独立持仓页（`portfolio` 只有数据、无写入 UI）。
- 侧边栏是覆盖层，不占布局宽度；打开时内容区左移缩至 0.94，遮罩 `T.color.scrim`；全屏次级页
  （侧边栏各页 / 阅读器 / 分享卡）压在主界面之上并隐藏 tab 栏。层级（低→高）：主界面 < 全屏页 < 侧边栏 / 弹层 < 确认卡 < Toast。

### 1.2 侧边栏展开：两个方案
**方案 A（推荐）· 左侧抽屉**：入口为顶栏左上 `≡` 与左缘 `T.size.edge` 内横滑；宽
`min(84% 屏宽, T.size.sidebar)`，右侧遮罩点击关闭。水平位移超 `T.gesture.slop` 锁定抽屉，纵向超
slop 交还滚动，松手按「位移 > 40% 宽或速度 > `T.gesture.fling`」开关，动画 `T.motion.drawer`。
优点是单手可达、返回语义单一；代价是与柱形轮播同向，用边缘带 + 轮播 `T.space.l` 内边距隔离。
**方案 B · 顶栏下拉全屏面板**：点 wordmark 或长按 tab 栏，面板从顶部展开、入口 2 列；不抢左右手势，但遮挡多、顶部难触达、与 tab 长按冲突。**推荐 A**；选 B 时 §1.3 / §1.4 层级不变，只换开合手势 → `Q1`

### 1.3 侧边栏结构
```
Sidebar
├ Header   wordmark「LilCount」· 副行「本地 · 私有」
├ Group    数据 / agent / 系统 三组；组标题 T.font.micro + T.color.ink3
├ Item     图标 T.size.icon · 标签 T.font.body · 右侧角标（待处理记忆 / 更新红点）
└ Footer   版本号 T.font.micro（只读，不显示构建路径）
```
- 行高 `T.size.row`，左右内边距 `T.space.l`；当前页高亮 `T.color.surface2` + 左侧 `T.size.meter` 宽 `T.color.accent` 竖条。
- 点条目先关侧边栏再 push 页面，侧边栏不进返回栈；从页面返回落到原 tab，不重开侧边栏。「查询」从侧边栏进，返回落到进入前的 tab（`§12.15` A4，已定）。

### 1.4 返回栈（唯一 `BackDispatcher`，优先级从高到低）
| 序 | 当前状态 | 返回动作 |
|---|---|---|
| 1 | 确认卡 / 底部弹层 / 月份选择 / 记一笔 / 侧边栏展开 | 关闭最上层，页面不动 |
| 2 | 阅读器 / 分享卡 / 侧边栏页面 | pop 回来源页（来源 tab 或书架） |
| 3 | agent tab 正在流式生成 | 取消生成，保留已出文本；再按返回才切账本（`Q3`） |
| 4 | 当前 tab = agent | 切回账本 tab，保留账本滚动与选中日 |
| 5 | 当前 tab = 账本 | 交给系统退出（等价 `finishApp`） |
- 1–4 层不得调用 `finish()`；预测性返回与实体 / 三键返回走同一 dispatcher。侧边栏拖拽中按返回先回弹关闭，再按一次才进下一层；确认卡 `submitting` 时返回无效；第 2 层回来源页恢复滚动位置（`Q6`）。

### 1.5 手势与冲突
| 手势 | 归属 | 冲突处理 |
|---|---|---|
| 左缘 `T.size.edge` 横滑 | 侧边栏 | 仅无弹层 / 无全屏页时注册；纵向超 slop 交还 |
| 内容区横滑 | 账本柱形轮播 / 阅读器翻页 | 起点距左缘 ≥ `T.size.edge`，不与抽屉共享 |
| 底部 tab 横拖 | tab 切换 | 侧边栏展开时禁用 |
| 下拉 / 长按 | 页面滚动 / 记录行、消息、书 | 不注册全局下拉刷新；长按弹菜单，不直接删除 |

## 2. 设计 token

> 全部为 S3 新定义，**不是** 0.40 CSS 变量的改名。实现落点：`res/values/tokens.xml` 与
> `res/values-night/tokens.xml`，Kotlin 侧经 `T` 对象读取；View 里禁止出现字面量色值 / dp / sp。

### 2.1 颜色
| token | 浅 | 深 | 用途 | token | 浅 | 深 | 用途 |
|---|---|---|---|---|---|---|---|
| `T.color.bg` | `#F4F4F2` | `#0F1113` | 页面底 | `T.color.ink` | `#14171A` | `#EDEFF0` | 主文字 |
| `T.color.surface` | `#FFFFFF` | `#191C1F` | 卡片、弹层 | `T.color.ink2` | `#565C60` | `#B3B8BC` | 次要文字 |
| `T.color.surface2` | `#E8E8E4` | `#23272B` | 内块、选中行 | `T.color.ink3` | `#5A6064` | `#9AA1A6` | 说明、占位 |
| `T.color.surface3` | `#DCDCD6` | `#2D3236` | 按压、分隔块 | `T.color.sep` | `#1F14171A` | `#24EDEFF0` | 1dp 线、描边 |
| `T.color.scrim` | `#5914171A` | `#99000000` | 抽屉 / 弹层遮罩 | `T.color.accent` | `#1D6B62` | `#6FC3B4` | 选中、主按钮 |
| `T.color.expense` | `#A63A2A` | `#E88A7B` | 支出 | `T.color.income` | `#2A6B4F` | `#74C29A` | 收入 |
| `T.color.save` | `#33597F` | `#93B8E0` | 存钱 | `T.color.warn` | `#7A5A10` | `#D8B45E` | 限流、离线、预警 |
| `T.color.danger` | `#9E2B2B` | `#E88383` | 删除、失败 | `T.color.onAccent` | `#FFFFFF` | `#0B1412` | 主按钮前景 |
| `T.color.highlight` | `#1A1D6B62` | `#246FC3B4` | 检索命中底 | | | | |
- 别名（仅语义映射，不新增色值）：`paper`→`surface`、`text`→`ink`、`bubble`→`surface2`、`cat`→`ink2`、`diff`→`accent`、`negative`→`danger`。
- 带透明的 3 个值（`sep` / `scrim` / `highlight`）按 Android 资源写 `#AARRGGBB`，不是 CSS 的 `#RRGGBBAA`。

### 2.2 字号（sp）与字重
| token | 值 | 用途 | token | 值 | 用途 |
|---|---|---|---|---|---|
| `T.font.display` | 40 / 500 | 账本主金额 | `T.font.read` | 18 / 400 | 阅读正文（16–22 可调） |
| `T.font.amountLong` | 32 / 500 | 大额、分享卡 | `T.font.body` | 15 / 400 | 正文、列表主行 |
| `T.font.amountInput` | 28 / 500 | 记一笔输入 | `T.font.caption` | 13 / 400 | 副行、说明 |
| `T.font.num` | 22 / 500 | 三格数字、仪表 | `T.font.micro` | 11 / 500 | 组标题、角标 |
| `T.font.title` | 20 / 600 | 页面 / 弹层标题 | | | |
- 字号统一前缀 `T.font.*`（core / sidebar 已同）。字体只用系统 sans，数字加 `tnum`；**不引入字体文件**，0.40 宋体数字不延续。

### 2.3 间距 / 圆角 / 尺寸（dp）
| token | 值 | | token | 值 |
|---|---|---|---|---|
| `T.space.xs` | 4 | | `T.radius.chip` | 10 |
| `T.space.s` | 8 | | `T.radius.card` | 18 |
| `T.space.m` | 12 | | `T.radius.sheet` | 24 |
| `T.space.l` | 16 | | `T.radius.pill` | 999 |
| `T.space.xl` | 24 | | `T.size.touch` | 44 |
| `T.space.xxl` | 32 | | `T.size.row` | 56 |
| `T.size.icon` | 22 | | `T.size.bar` | 10 |
| `T.size.sidebar` | 300 | | `T.size.edge` | 20 |
| `T.size.contentMax` | 640 | | `T.size.meter` | 3 |
| `T.size.listWindow` | 2 屏 | | `T.size.historyPage` | 30 条 |
| `T.size.msgMax` | 6000 字 | | `T.size.msgCollapsedMax` | 12 行 |
| `T.size.snippetMax` | 8 行 | | `T.size.toolResultMax` | 24 行 |
| `T.size.categoryBar` | 8 | | `T.scale.bar` | 1.18 |
| `T.limit.amount` | 9 位整数 + 2 位小数 | | `T.pct.meterWarn` | 70% |
| `T.pct.meterDanger` | 90% | | | |
- 图标：24 网格矢量 drawable，显示 `T.size.icon`，线宽 1.8，圆头端点；不引图标库。

### 2.4 动效
| token | 值 | 用途 | token | 值 | 用途 |
|---|---|---|---|---|---|
| `T.motion.fast` | 140ms | 按压、开关 | `T.motion.slow` | 280ms | 大块展开、折纸 |
| `T.motion.base` | 200ms | 页面淡入、状态切换 | `T.motion.sheet` | 240ms | 底部弹层 |
| `T.motion.drawer` | 260ms | 侧边栏开合 | `T.motion.spring` | `PathInterpolator(.22,1,.36,1)` | 默认曲线 |
| `T.motion.settle` | `damping .78 / stiffness 420` | 轮播落位、抽屉回弹 | `T.motion.drag` | 跟手 1:1 | 拖拽期 |
| `T.motion.counter` | 180ms | 金额滚动 | `T.motion.listRemove` | 180ms | 删除收合 |
| `T.motion.thinking` | 900ms 循环 | 思考呼吸点 | `T.gesture.slop` | 8dp | 方向锁定 |
| `T.gesture.fling` | 900dp/s | 甩动判定 | `T.gesture.scrollDetach` | 12dp | 纵向交还 |
| `T.time.frame` | 16ms | 流式合并帧 | `T.time.slowFirstToken` | 1200ms | 慢首字提示 |
| `T.gesture.fly` | 46dp | 分享卡上滑放飞阈值 | | | |

### 2.5 音效与震动触发点
音效全部实时合成（`AudioTrack` 正弦 / 三角波，无音频文件），也可改系统提示音（`Q7`）；受「声音」「震动」开关控制。
| 触发 | 音 | 震动 | 说明 |
|---|---|---|---|
| tab 切换 / 分段切换 | 短键 880Hz 40ms | `6ms` | 90ms 内合并 |
| 打开 / 关闭弹层 | 轻键 660Hz 30ms | `4ms` | 关闭不响 |
| 记一笔保存 | 双音 660→990Hz | `12ms` | 失败用低音 |
| 删除 / 清空 | 低音 150Hz 120ms | `14ms` | 与确认卡配套 |
| 确认卡接受 | 三音上行 | `8ms` | 拒绝不响 |
| 更新下载完成 | 四音上行 400ms | `10ms` | 仅前台 |
| 错误 / 降级 | 低音 180Hz 100ms | `18ms` | 断网只响一次/轮 |
- 静音键 / 免打扰下不发音；震动跟随系统设置；「移除动画」时所有时长降为 0 但不改状态机。

### 2.6 新增 token（**已批准**，`§12.15` A7）
| token | 为什么既有不够 |
|---|---|
| `T.color.scrim` / `surface3` / `highlight` / `onAccent` | 0.40 遮罩是写死的 rgba，只有两级纸面，无命中底色；深色 accent 变亮后白字对比不足 |
| `T.radius.chip` / `T.font.micro` / `T.size.sidebar` / `T.size.edge` / `T.motion.drawer` / `T.gesture.fly` | 旧圆角为 0，无组标题字号、无抽屉 / 边缘手势、无分享卡放飞阈值 |

## 3. 跨页通用组件

### 3.1 确认卡 `ConfirmCard`（形态 `Q9`）
```
ConfirmCard = BottomSheet(T.radius.sheet, T.motion.sheet)
├ Header 图标 T.size.icon · 标题 T.font.title · 副行 T.font.caption
├ Body 命令原文 `T.color.surface2` 等宽块，≤6 行，超出内滚；Diff 可选：− 旧值 danger / ＋ 新值 income
└ Actions 次按钮（取消 / 保留）· 主按钮（确认 / 接受）；删除时主按钮 T.color.danger
```
| 状态 | 表现 |
|---|---|
| `pending` | 遮罩 + 卡；主按钮可用 |
| `submitting` | 按钮转圈，返回与遮罩失效；60s 无回执判失败 |
| `failed` | 卡不关，副行写原因，回 `pending` |
| `done` | 下滑关闭 + Toast；队列下一张 200ms 后进 |
- 出现条件：`sql` 写 / 删、记忆启用 / 删除、方案接受 / 回滚、清空、导入覆盖；纯读与流式文本不出现。
- 多张排队一次一张，待确认上限 3 张，第 4 个返回 `E_TOOMANY`（S2 §10）；取消当前卡即清空队列并提示「还有 N 条未处理」（`Q4`）。

### 3.2 每轮仪表条 `RoundMeter`
```
RoundMeter 单行 · 高 T.space.xl
├ 上下文占用 细条 T.size.meter，按 T.pct.meterWarn / meterDanger 换色
└ token in/out 与耗时（首字 / 总时长），T.font.micro；慢首字 T.color.warn
```
| 状态 | 表现 |
|---|---|
| `idle` | 无 `lastMeter` 时不渲染，不占位（与 core §2.8 一致） |
| `streaming` | 只更新耗时与占用，token 显示已收 |
| `done` | 定格本轮数值，点开明细弹层 |
| `degraded` | 占用条置灰，右侧写「未生成」 |
- 出现条件：agent 页 TopBar 下方，有 `lastMeter` 后常驻；流式中只更新耗时，不跳页。

### 3.3 断网降级条 `DegradeBar`
| 状态 | 文案 | 动作 |
|---|---|---|
| `offline` | 离线 · 只显示本地检索结果 | 「重试」 |
| `timeout` | 模型没响应 · 已保留本地结果 | 「重试」 |
| `keyInvalid` | 密钥失效 · 去设置检查 | 「去设置」 |
| `rateLimited` | 请求太频繁 · 稍后再试 | 倒计时后自动可点 |
- 出现条件：本轮 `stop ∈ degraded/timeout/limit` 或网络 / 鉴权失败；位置 agent 页输入框上方，
  `T.color.surface2` 底 + `T.color.warn` 字 + 左侧 `T.size.meter` 宽 warn 竖条（不是崩溃，不用红）。
  降级期间不生成，只渲染检索片段。

### 3.4 Toast
- 结构：`T.color.ink` 底 + `T.color.bg` 字，`T.radius.pill`，tab 栏上方 `T.space.l`；`in` 140ms → `hold` 1600ms → `out` 140ms。
- 出现条件：只报结果（保存 / 删除 / 复制 / 失败），不报进度；同文案 3s 内合并，不排队。

### 3.5 底部弹层 `BottomSheet`
```
Backdrop T.color.scrim · Sheet T.color.surface + T.radius.sheet（仅上圆角）
├ Grabber 36×4 T.color.sep · Title T.font.title
└ Content 可滚动，底部安全区 T.space.l；Actions 可选
```
- 出现条件：月份选择、记一笔 / 编辑、确认卡、目录、更新说明。状态：`opening` `T.motion.sheet` → `open` → `closing` 同速；下滑超 30% 高或速度 > `T.gesture.fling` 关闭。一次只一层，新层先关旧层；返回键与遮罩同效。

### 3.6 空态 / 异常态 `StateView`
| 变体 | 图形 | 标题 | 说明 | 动作 |
|---|---|---|---|---|
| `empty` | 线性图标 `T.color.ink3` | 一句事实（「还没有记录」） | 一句怎么开始 | 可选主按钮 |
| `error` | 同尺寸图标 `T.color.danger` | 「打不开」 | 原因一句，不含堆栈 | 「重试」 |
| `loading` | 3 行骨架块 | — | — | 延迟 400ms 出现 |
- 出现条件：任何页面的空 / 错 / 加载。三态同高，切换不跳版；图形区高 `T.space.xxl` 的三倍。禁止用空态冒充错误、用 Toast 代替错误页。

## 4. 替换顺序与回退

总原则：**一页一提交、一页一开关**。`UiFlags`（本地开关，默认全关）逐页切换新 View；旧 WebView 页面保留到该页验收通过后再删，任一步失败只需关开关回退，不回滚数据。

| 步 | 范围 | 等价性验证 | 回退点 |
|---|---|---|---|
| 1 账本 | 账本页 + 记一笔 / 月份选择 | 同一份 SQLite 数据下，今日/本月数字、5 天柱、分类条、明细与 0.40 逐项对拍；三态记账各 3 笔 | 关 `flag.ledger`，回 WebView 账本 |
| 2 agent 对话 | 对话页 + 确认卡 + 仪表 + 降级条 | 三协议各跑一轮；断网 / 超时 / 401 三态；写操作必出卡 | 关 `flag.agent`，回 S2 WebView 对话 |
| 3 侧边栏 | 抽屉 + 统计 / 查询 / 书架 / 方案 / 记忆 / 知识库 / 外观 / 设置 / 分享卡 | 每个入口可达、返回落回来源 tab；深链冷启动不丢页 | 关 `flag.sidebar`，回五 tab 旧导航 |
| 4 阅读器 | 书架详情 + 全屏阅读 | 同一本书进度、字号、图片缩放与 0.40 一致；TXT / EPUB 各一本 | 关 `flag.reader`，回旧阅读页 |
| 5 分享卡 | 折纸卡 + 存相册 | 1080×1350、金额口径、相册写入与权限拒绝路径 | 关 `flag.share`，回旧 canvas 卡 |
- 每步验证：`.\build.ps1 -Version <ver>` + 该页全部状态真机冒烟 + 数据前后 `sha256`；步骤 3 依赖 1、2，4、5 可并行但各自开关。任一步数据层出问题即停在该步；数据迁移不回退（S1 已定案）。

## 5. 验收标准（可判定）
| # | 判据 |
|---|---|
| 1 | 底部只有「账本」「agent」两个 tab；其余 9 个入口（统计 / 查询 / 书架 / 分享卡 / 方案 / 记忆 / 知识库 / 外观 / 设置）只从侧边栏可达，更新在「设置」内 |
| 2 | 返回键严格按 §1.4 五级顺序；任一层不误退出 App |
| 3 | 侧边栏打开时点条目、点遮罩、按返回三种关闭方式结果一致 |
| 4 | 深色 / 浅色切换后无字色低于 4.5:1 的正文；系统字体放大 1.3× 不截断金额 |
| 5 | 任一写 / 删操作必先出确认卡；取消后数据与 UI 都不变 |
| 6 | 断网、超时、401、429 四态各有对应降级条，且都不生成文本 |
| 7 | 每步替换可单独关 `flag.*` 回到旧页面，数据不变 |
| 8 | 360 宽与刘海屏下侧边栏、弹层、确认卡不被裁切 |

## 6. 未决问题（需用户拍板）
- `Q1` 侧边栏形态：方案 A 左抽屉（推荐）/ 方案 B 顶栏下拉面板。
- ~~`Q2` 「查询」页去留~~ → **已拍板（A4）**：保留查询页，入口收进侧边栏，不占底部 tab；代码不删。
- `Q3` 返回键优先级：§1.4 五级顺序是否照此定稿；生成中返回先取消（本文）/ 后台继续。
- `Q4` 确认卡排队：多张依次弹（本文）/ 合并成一张批量卡 / 只保留最后一张。
- ~~`Q5` token 表整体~~ → **已批准（A7）**：§2.1–2.6 定稿，含新增 token。
- `Q6` 返回键第 2 层：阅读器 / 侧边栏页返回是否恢复来源页滚动位置（本文：恢复）。
- `Q7` 音效方案：继续实时合成（本文）/ 改用系统 `SoundPool` 提示音。
- `Q8` 底部 tab 选中态：保留 0.39 胶囊滑动（本文）/ 退回静态高亮。
- `Q9` 确认卡形态：底部弹层（本文）/ 页内内联卡 / 全屏确认页；与 `Q4` 排队策略一起定。
