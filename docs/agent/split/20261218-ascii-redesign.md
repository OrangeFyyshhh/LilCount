# split: ascii-redesign (2026-12-18)

> 触发条件：并行设计/实现 ≥ 2。需求唯一来源：`PROJECT.md §12.27`（2026-12-18 用户逐条确认，默认主题=电子蓝/黑）。
> 视觉参考：主工作区 `.orca-outbox/ascii-theme-req/index.html`（未入库）+ OpenMotion 项目 `4f45d1bb-82df-4538-83fd-3e75a858c413`。
> **本阶段（S1）只出 spec + shots，不启动 pi worker**；协调者收齐 5 份 spec 后再按波次（pi worker 并发 ≤2）通知各 Codex 派单实现。

- **D1 theme**（Codex@`ascii-theme-s1`）：负责 ASCII 双主题 token（amber / blue 默认 blue）+ 全 app 换肤 + 外观页主题切换 + 账本页视觉（功能/结构不动）+ 扫描线等视觉资源。
  - spec：`design/ascii-theme/spec.md`；shots：`design/ascii-theme/shots/`
  - 实现文件所有权：`ui/T.kt`、`ui/Scheme.kt`、`ui/LedgerPaper.kt`、`res/values*/tokens.xml`/`colors.xml`/`themes.xml`/`styles.xml` 及相关新 drawable、`ui/pages/AppearancePage.kt`、`ui/LedgerScreen.kt`（只改颜色/字体/质感绘制）。
  - 不碰：`AgentScreen.kt`、`TabBar.kt`、`Sidebar.kt`、`MainActivity.java`、`agent/**`、`SettingsPage.kt`。
- **D2 nav**（Codex@`ascii-nav-s1`）：负责底部三 tab「账本 / 智能体 / 菜单」、删顶栏 `≡`、智能体顶栏标题 `LilCount`、原侧边抽屉去除、菜单 tab 向上弹出 BranchedMenu 分支浮层（分组/子项不变、返回逻辑）。
  - spec：`design/ascii-nav/spec.md`；shots：`design/ascii-nav/shots/`
  - 实现文件所有权：`ui/TabBar.kt`、`ui/Sidebar.kt`、新增菜单浮层/分支菜单 View、`MainActivity.java`、`ui/AgentScreen.kt` **顶栏段**（topBar/topLead/标题/+新对话；不碰消息区与 composer 区）。
  - 不碰：theme 文件、`SettingsPage.kt`、`agent/**`、`ui/AgentUiState.kt`。
- **D3 core**（Codex@`ascii-core-s1`）：负责非视觉数据/协议/持久化：配置级默认模型与默认思考档位（每配置各一份）、会话级模型/思考档持久化、模型缓存列表与「拉取模型」逻辑、五档思考强度三协议自动适配、`/查账 /搜书 /记账` 解析与 `@书名` 引用上下文接入、排队消息持久化与自动依次发送/打断状态机。
  - spec：`design/ascii-core/spec.md`；shots：不需要（如需弹层布局可给线框给 D5 落视觉）
  - 实现文件所有权：`agent/AgentPrefs.kt`、`agent/Provider.kt`、`agent/ProviderChat.kt`、`agent/ProviderResponses.kt`、`agent/ProviderAnthropic.kt`、`agent/AgentLoop.kt`、`agent/SessionStore.kt`、`agent/ContextBuilder.kt`、`agent/CmdParser.kt`（或新增 `agent/UserCmd.kt`）、`ui/pages/SettingsPage.kt`（默认模型/默认思考档位/模型配置弹层）、`ui/AgentScreen.kt` **接线函数段**（sendCurrent/stopGeneration/onAgentDelta/onAgentDone/接缝调用；不碰 View 构建段）。
  - 不碰：theme 文件、`TabBar.kt`、`Sidebar.kt`、`MainActivity.java`、`ThoughtLineView.kt`、`PromptBarView.kt`。
- **D4 thoughtline**（Codex@`ascii-thoughtline-s1`）：负责 ThoughtLine 流式输出，替换全部 run/工具调用/工具返回卡片；步骤/计时/折叠/完成态/报错步；正文只留最终回答；仪表条/确认卡/降级条结构不变。
  - spec：`design/ascii-thoughtline/spec.md`；shots：`design/ascii-thoughtline/shots/`
  - 实现文件所有权：`ui/AgentScreen.kt` **消息列表/adapter/bind/live bubble 段**、新增 `ui/ThoughtLineView.kt`、`ui/AgentUiState.kt` **消息/ThoughtLine 字段与方法**。
  - 不碰：composer/队列/顶栏段、`agent/**` 存储协议、theme/nav 文件。
- **D5 promptbar**（Codex@`ascii-promptbar-s1`）：负责 PromptBar 输入框（圆角容器、七工具项、发送/停止键形变、按压反馈、模型选择与思考强度弹层 UI、@ 书列表与 / 命令补全 UI、麦克风/附件 toast）+ 排队卡片 UI 与交互（上方小卡、追加、编辑放回输入框、撤回、打断并发送）。
  - spec：`design/ascii-promptbar/spec.md`；shots：`design/ascii-promptbar/shots/`
  - 实现文件所有权：`ui/AgentScreen.kt` **composer/输入/排队卡片挂载段**、新增 `ui/PromptBarView.kt`、`ui/QueueCardsView.kt`、`ui/AgentUiState.kt` **输入/弹层/队列视图字段**。
  - 不碰：消息区/顶栏段、`agent/**` 存储协议（数据读取/持久化走 D3 定义的签名）、theme/nav 文件。
- **接缝**：
  - 视觉 token：所有 designer/worker 只使用 `T.*` 语义 token（颜色/圆角/间距/字号/动效）；新 token 由 D1 在 `design/ascii-theme/spec.md` 统一命名，其余 spec 只引用语义名，不手写色值。
  - D3 ↔ D4：D3 在 `AgentUiState` 外提供事件与持久化签名，D4 的 ThoughtLine 消费 `AgentMessage` 的步骤/计时字段；签名由 D3 spec 先行列出、D4 按名引用。
  - D3 ↔ D5：D3 提供 `AgentPrefs` 模型缓存/默认模型/默认档位读取与 `SessionStore` 会话级模型/档位/排队持久化签名；D5 只调用这些签名并负责 UI/状态机表现（发送、停止、排队、编辑/撤回/打断并发送）。
  - 唯一 wiring：`AgentScreen.kt` 的 `sendCurrent`/`stopGeneration`/事件回调由 D3 写；D4/D5 不在这些函数里直接写业务逻辑，只暴露视图/状态 API。
- **公共区**（只有协调者改）：Manifest、versionCode/versionName、`build.gradle.kts`/`settings.gradle.kts`/`gradle.properties`、`PROJECT.md`、`AGENTS.md`、`docs/agent/split/20261218-ascii-redesign.md`、最终 token 表裁决、`AgentScreen.kt` 合并冲突。
- **合并序**：theme → nav → core → thoughtline → promptbar → 主分支（`git merge --no-ff`，冲突由协调者解；实现分波次，pi worker 同时最多 2 个）。
- **交回前自测**：`.\gradlew.bat testDebugUnitTest --no-daemon` 全绿（新增用例覆盖纯逻辑/协议/持久化/状态机）；`node --check app/assets/app.js`（如未改可跳过）；`build.ps1` 出包并覆盖安装冒烟（不改 Manifest 版本号）；对照 `shots/` 截图；`AGENTS.md §10.6` 三条脱敏命令无新增命中。

## 备注

- 契约变更：发新的 `--type dispatch` 消息并改本文件，**不许口头改**。
- 有 worker 卡住：`--type escalation` 给协调者，不自行扩范围。
- 5 份 spec 收齐后，由协调者核对 D1 token 表与各 spec 接缝，再通知各 Codex 派 pi worker。
