# S1 设计 · Agent 页返回后自动刷新（W4）

> 任务 `task_6ecf09b73cd0`。需求：`PROJECT.md §12.25` R1、`docs/agent/split/20261218-parity-fixes.md` W4，以及协调者补充的「阅读器关闭返回书架」接缝。本文是唯一实现依据；与旧 spec 冲突处以本文为准。

## 0. 硬约束

1. 只改 `app/src/com/orangefish/lilcount/ui/AgentScreen.kt`、`app/src/com/orangefish/lilcount/MainActivity.java`，新增 `app/src/test/java/com/orangefish/lilcount/S4AgentRefreshTest.kt`。不改 `Sidebar.kt` / `SettingsPage.kt` / `BookshelfPage.kt` / `PageKit.kt` / `agent/**` / `Schema.kt` / `Migration.kt` / `T.kt` / `res/**` / `AndroidManifest.xml` / Gradle / `app/assets/*`。
2. 不重建 `AgentScreen`；不新增依赖 / 接口 / 文案；读取 settings / index 一律在后台线程。
3. 改动上限：`git diff --numstat` ≤ 120 新增 / ≤ 40 删除（含测试，不含 `design/`）。

## 1. 入口与触发点（根因）

根因：`AgentScreen.onShown()` 只在 `MainActivity.showTab(TabId.AGENT)`（切到 agent tab）和无 tab 栏首次挂载时调用。侧边栏设置保存、书架导入、阅读器返回都不切 tab，`AgentScreen.state` 仍是旧的 `configured / keyState / model / libraryEmpty`。

触发点清单（全部由 `MainActivity` 调起）：

1. **侧边栏 overlay 从开→关且 agent 页可见**：`mountSidebar` 的 `sidebar.setOnOverlayChanged(over -> ...)` 先记住旧值 `was`，再 `overlayOpen = over; updateTabVisibility();`，当 `shouldRefreshAgent(was, over, agentScreen != null && agentScreen.isShowing())` 为真时 `agentScreen.refreshStatus()`。覆盖：设置页保存 / 新增 / 切换模型配置后返回、书架导入书后返回、关闭抽屉。（抽屉关闭再推入页面时 `notifyOverlay` 有 `true→false→true` 过渡，多一次刷新无害，不特殊处理。）
2. **导入完成**：`postImport(json)` 先把 enqueue 块（`agent.enqueueBook(id)`）移到 `importUi.afterImport(...)` 之前，再在主线程 runnable 中 `postJs("__bookImported", json)`、`sidebar.onContentChanged()` 之后执行 `if (agentScreen != null) agentScreen.refreshStatus();`（只刷新状态，不重建列表）。
3. **onResume 兜底**：`MainActivity.onResume()` 末尾 `if (agentScreen != null && agentScreen.isShowing()) agentScreen.refreshStatus();`。
4. **阅读器关闭返回书架**（协调者补充）：`mountNativeOverlays` 里 `ReaderScreen` 的 `onClosed` 回调追加 `if (sidebar != null) sidebar.onContentChanged();`（当前只做 `nativeOverlayOpen = false; updateTabVisibility();`）。验收：从书架打开书阅读 → 关闭阅读器回到书架，不切 tab 即看到新的阅读进度与最近阅读排序。

明确不做：

- `refreshStatus()` 不调用 `wiring.onTabOpen()`、`showNextConfirm()`、`loadHistory()`；不改 `state.messages` / `streaming` / `historyPage` / `followBottom`；不清 `input`；不调用 `scrollToBottom()` / `setSelection()` / `ensureTicker()`。
- 不调用 `onShown()`；不重建 `AgentScreen`；不改 `Sidebar.kt`。
- `onShown()` 保持现有语义（`onTabOpen()` 后台线程 + `loadSettings()` + `showNextConfirm()`），仅在切 tab / 首次显示时进入 tab 语义。

## 2. 结构（接口与改动点）

`AgentScreen.kt`：

- 新增公开方法：
  ```kotlin
  /** W4：从侧边栏设置 / 导入书返回后只刷新配置与库状态（不重建历史、不动输入与滚动）。 */
  fun refreshStatus() { loadSettings() }
  ```
- `loadSettings()` 竞态保护：`val gen = ++settingsGen`（每次请求取新代号，乱序返回的旧结果被丢弃；保留 `if (gen != settingsGen) return@post`）。保留后台线程读 `wiring.settings()` + `wiring.indexStatus()`、主线程 `applySettingsJson(raw, index)` 的结构。`retainForRecreate()` / `resetAll()` 里已有的 `settingsGen++` 保留。
- 抽出 `private fun renderStatus()`：`renderTop() / renderMeter() / renderDegrade() / renderComposer() / renderEmpty()`，**不含** `adapter.notifyDataSetChanged()`；`renderAll()` = `renderStatus()` + `adapter.notifyDataSetChanged()`。`loadSettings()` 回调改调 `renderStatus()`，避免设置刷新重排列表导致滚动跳动（消息气泡不依赖 settings）。

`MainActivity.java`：

- 新增可单测纯函数：
  ```java
  /** W4：overlay 从开→关且 agent 页可见时才刷新。 */
  static boolean shouldRefreshAgent(boolean wasOverlayOpen, boolean overlayOpen, boolean agentShowing) {
      return wasOverlayOpen && !overlayOpen && agentShowing;
  }
  ```
- `mountSidebar` 的 `setOnOverlayChanged` 改用上面的函数触发 `agentScreen.refreshStatus()`。
- `postImport` / `onResume` / `ReaderScreen` 的 `onClosed` 按 §1 修改。

## 3. 交互与状态

- 设置保存 / 切换配置后返回：`applySettings` 更新 `configured / keyState / model / libraryEmpty / consentNeeded`；`renderStatus` 刷新顶栏状态点、仪表 keyInvalid、降级条、发送按钮可用态、底部提示与空态模型名。
- 导入完成后：`indexStatus().books` 非空 → `libraryEmpty=false`，底部「还没有导入书，问答只用账本数据」提示消失。
- 流式中 / 已滚动 / 输入草稿：刷新只改状态与外围 chrome；气泡不复排、输入框内容不变、滚动位置不变、流式帧继续由既有 ticker 驱动。
- 快速连续触发（onResume + overlay 关闭等）：`++settingsGen` 只应用最后一次结果。

## 4. 文案

不改文案。既有：`先在设置里填模型 key`、`key 失效了，先去设置换一个`、`还没有导入书，问答只用账本数据`、`当前模型：<model>`。

## 5. 视觉

无视觉改动；沿用现有 `T` token。

## 6. 空态 / 异常 / 边缘

- `wiring.settings()` / `wiring.indexStatus()` 失败或空：沿用 `loadSettings()` 现有容错（`runCatching … getOrNull`，`applySettingsJson` 对空 / 坏 JSON 早退），不崩。
- `sidebar` 未挂载、`agentScreen == null`、agent 页不可见时都不调用。
- `postImport` 仍在导入线程被调用：`refreshStatus()` 必须在 `importUi.afterImport` 的主线程 runnable 内执行；enqueue 先于该 post，尽量让 `book_index` 的 pending 行先落库（从侧边栏返回时的 overlay 关闭触发是确定性兜底）。
- 阅读器 `close(true)`（清空数据，silent）不触发 `onClosed`，不重复刷新；`close()` 正常关闭时回调在 UI 线程。

## 7. 验收标准（可判定）

1. `S4AgentRefreshTest.kt`（Robolectric，或纯逻辑 + Robolectric 组合）：
   - `AgentScreen` 初始未配置时提示「先在设置里填模型 key」且发送按钮禁用；写入配置（`SharedPreferences("agent")` 的 profiles + active）并调用 `refreshStatus()` 后（idle 主线程）：发送按钮启用、提示变为「还没有导入书，问答只用账本数据」；再插入 `book_index` 行并 `refreshStatus()`：该提示消失。
   - 刷新前后输入框文本不变、已加入消息条数不变（`addSystemMessage` 后计数一致）。
   - `AgentUiState.applySettings` 更新配置 / keyInvalid 不重置 messages 与 streaming。
   - `MainActivity.shouldRefreshAgent(was, now, showing)` 真值表：仅 `(true,false,true)` 为 true。
   - 新断言在旧代码上失败（旧代码无 `refreshStatus` / `shouldRefreshAgent`，编译或断言即红）。
2. `.\gradlew.bat testDebugUnitTest --no-daemon` 全绿（既有 222 例 + 新增）。
3. `node --check app/assets/app.js` exit 0。
4. `git diff --numstat` ≤ 120 新增 / ≤ 40 删除。
5. 代码走查：四个触发点都在 `MainActivity`；`onShown()` 未被改写；`refreshStatus()` 不调 `loadHistory / onTabOpen / showNextConfirm / scrollToBottom`。

## 8. 影响面

- 修改：`app/src/com/orangefish/lilcount/ui/AgentScreen.kt`、`app/src/com/orangefish/lilcount/MainActivity.java`。
- 新增：`app/src/test/java/com/orangefish/lilcount/S4AgentRefreshTest.kt`。
- 不涉及：`Sidebar.kt`、`BookshelfPage.kt`、`SettingsPage.kt`、`agent/**`、`T.kt`、`res/**`、构建脚本、Manifest、`app/assets/*`。
