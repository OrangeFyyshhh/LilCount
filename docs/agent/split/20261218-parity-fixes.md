# split: 2026-12-18 追加修复（Agent 刷新 / 书架 / 记忆 v4 / 知识库混合）

> 触发条件：并行 worker ≥ 2。四需求各由 Codex 设计者派 1 个 pi worker；pi worker 并发上限 2（AGENTS.md §4），分两波。

- **W1 书架** pi@`req-bookshelf`：负责 `ui/pages/BookshelfPage.kt`、必要时 `ui/Sidebar.kt`（m11 删书队列）；新增测试 `S4BookshelfTest.kt`；不碰 `MainActivity.java`、`AgentScreen.kt`、`Schema.kt` / `Migration.kt` / `AgentPrefs.kt` / `LibraryStore.kt`。
- **W2 记忆 v4** pi@`req-memory-v4`：负责 `Schema.kt`、`Migration.kt`、`agent/MemoryStore.kt`、`ui/pages/MemoryPage.kt`；更新/新增记忆与迁移测试；不碰其它表/页。
- **W3 知识库混合** pi@`req-kb-hybrid`：负责 `agent/AgentPrefs.kt`、`agent/LibraryStore.kt`、`agent/ToolRunner.kt`、`agent/CmdParser.kt`（如需）、`ui/pages/LibraryPage.kt`；更新/新增测试；不碰其它页。
- **W4 Agent 刷新** pi@`req-agent-refresh`：负责 `ui/AgentScreen.kt`、`MainActivity.java`；新增测试 `S4AgentRefreshTest.kt`；不碰其它文件。
- **接缝**：四工作流文件互不重叠；W1 如必须改 `MainActivity.java` 先回报协调者（由 W4 接缝或后续合并处理）。设计文档各自 `design/agent/spec-<id>.md`。
- **公共区**（只有整合者改）：`PROJECT.md`、`design/agent/acceptance-*.md`、Manifest / 版本号 / Gradle / `T.kt` / tokens / `app/assets/*`。
- **合并序**：整合者按 W2 → W4 → W3 → W1 顺序合并各设计者分支到 main（`git merge --no-ff`），统一跑全量测试 + `node --check` + §10.6，再开新 Codex 只读评审；不 push。
- **交回前自测**：pi worker 在自己 worktree 跑 `.\gradlew.bat testDebugUnitTest --no-daemon`（全绿并贴原始输出）、`node --check app/assets/app.js`、`git diff --numstat` 在上限内、`git status --short` 仅允许文件；worker 不做任何 git 写操作。

## 备注

- 每项改动上限：W1 ≤350 新增 / ≤120 删除；W2 ≤250 / ≤120；W3 ≤300 / ≤150；W4 ≤120 / ≤40（含测试，不含 `design/`）；超了先 escalation。
- 需求/范围变更先发 `escalation`；不扩做无关 minor；不做任何 push。
- 每波 Codex 设计者写 spec 并派 pi worker；worker 分支与设计者分支交回后由整合步骤合并（不各自并发改 main）。
