# 小修评审 · agent 页点空白收起键盘（IME dismiss）

> 2026-12-18 · S2/S3 小修评审（新 Codex 会话，只读）· 任务 `task_c32cbcb6bf6f`
> 评审对象：本地 main `7f77ff1` + 工作区未提交改动，仅 `app/src/com/orangefish/lilcount/ui/AgentScreen.kt`（+14 / −0）
> 只读边界：除本文件外未改动任何文件；结论 changes-required，未 commit、未 push。
> 设备：模拟器（mock-chat，空会话）；`dumpsys input_method` 的 `mInputShown` + `uiautomator dump` 的 `focused` 实测。

## 结论：`changes-required` → 复审 `approve`（见 §6）

- 主诉求「点空白收键盘」已修好（实测通过），无 blocker。
- **1 条 major 级根因（判定范围过宽）命中 2 个场景**：点「发送 / 停止」、点建议问题 chip 时键盘也被收起，与验收「不影响发送按钮」不符。见 §3 的 F1、F2。
- 单测 222 例 0 失败；§10.6 G 项通过。

## 1. 实测（模拟器）

| # | 操作 | `mInputShown` | 输入框 focused | 判定 |
|---|---|---|---|---|
| 1 | 点输入框 | true | true | 通过 |
| 2 | 键盘开 → 点列表空白区 | false | false | 通过（用户反馈的 bug） |
| 3 | 键盘关、焦点已清 → 再点输入框 | true | true | 通过（可恢复） |
| 4 | 键盘开 → 点「发送」（文本为空，不真正发送） | **false** | false | 不通过：键盘被收，见 F1 |
| 5 | 键盘开 → 点建议 chip「这个月花了多少？」 | **false** | true（`requestFocus()` 生效） | 不通过：键盘被收，见 F2 |
| 6 | chip 之后（键盘关、输入框已聚焦）→ 点输入框 | true | true | 可恢复（多点一次） |

第 4 项用空文本：`sendCurrent()` 在 `text.isEmpty()` 处直接 return（`AgentScreen.kt:523`），不发请求，只验证 `dispatchTouchEvent` 的副作用。

## 2. 静态核对

- 坐标空间：`getGlobalVisibleRect` 与 `ev.rawX/rawY` 同为屏幕坐标，一致；只在 `ACTION_DOWN` 判，输入框内按下再拖出不会误收。
- 事件透传：照常 `super.dispatchTouchEvent(ev)`，子 View 点击（列表展开、回到底部、新对话、发送）都收到事件并照常触发。
- 返回键：未碰；键盘开时系统先收键盘的路径、`BackDispatcher` 各级回调均不变。
- 确认卡 / 仪表详情弹层宿主是 AgentScreen 子 View → 点它们会顺带收键盘（可接受：卡片盖住 Composer）。
- `::input.isInitialized` 冗余（`build()` 在 `init` 内先于任何触摸），无害。
- 已挂载 View 的 `windowToken` 非空；`clearFocus()` 不解挂，`hideSoftInputFromWindow` 时机正确。
- 改动 14 行 ≤ 上限 30；仅 1 文件。

## 3. 问题（逐条）

### F1 [major] 点「发送 / 停止」也清焦点 + 收键盘

- 现象：实测 #4。键盘开时点发送（输入框外、composer 行内）→ `input.hasFocus()` 为真且触点不在 input 矩形 → `clearFocus()` + `hideSoftInputFromWindow()`。
- 期望：发送后键盘保持。IME 发送动作走 `setOnEditorActionListener` → `sendCurrent()`，不碰焦点、键盘保留；0.40 WebView 的 `agSendText` 也不 blur 输入框（`app/assets/app.js:3069`）。发送后紧接着打下一句是主流程，同一界面两种发送方式键盘行为不一致。
- 修复建议：判定面积从 `input` 放宽到 `composer`（含输入框 + 发送/停止 + hint 区），`composer` 内不收起；约 2 行。

### F2 [major] 点建议问题 chip 也收键盘

- 现象：实测 #5。chip 回调本来 `input.requestFocus()`（`AgentScreen.kt:771`），意图是焦点回输入框继续编辑；但触摸模式下 `requestFocus()` 不会弹 IME，结果是「文本填好、焦点在输入框、键盘不在」。
- 期望：空态 chip 是「填入后接着改 / 直接发送」的入口，键盘不该被这次改动收掉（0.40 同样保留键盘）。
- 修复建议：与 F1 同根因。二选一：(a) 收窄判定——命中 composer 区域或可点击子 View 时不收（需要命中测试）；(b) 若产品上就认定「输入框外任意点击都收键盘」，需用户确认并在 spec 写明（与 0.40 行为不同），不能由实现默认。

### 余项（minor，不阻塞）

- m1：`::input.isInitialized` 冗余，可留可删。
- m2：账本 / 基金查询页输入框未接同一逻辑（按任务约定不在本次扩范围）。
- m3：切到账本 tab 时 `tabBar` 是 AgentScreen 的兄弟 View，不走 `dispatchTouchEvent`，键盘不会收——改动前即如此，非本次引入，出范围仅记录。

## 4. 命令与原始输出

```text
$ git status --short
 M app/src/com/orangefish/lilcount/ui/AgentScreen.kt

$ git log --oneline -3
7f77ff1 docs(S3): 底部 tab 复刻 0.40 评审记录（approve）
1479e43 docs(0.41): 底部 tab 复刻 0.40 完成记录 + 验收清单
c90017c fix(tabbar): 图标描边按 viewBox 单位设宽（canvas.scale 已放大）

$ git diff --numstat
14	0	app/src/com/orangefish/lilcount/ui/AgentScreen.kt

$ .\gradlew.bat :app:testDebugUnitTest --no-daemon --console=plain
> Task :app:compileDebugKotlin UP-TO-DATE
> Task :app:testDebugUnitTest UP-TO-DATE

BUILD SUCCESSFUL in 34s
30 actionable tasks: 30 up-to-date
```

说明：Gradle 报 UP-TO-DATE 是因为协调者在改完源码后已跑过一次；`app/build/test-results/testDebugUnitTest/*.xml` 汇总 **25 个测试类 / 222 例 / 0 failures / 0 errors / 0 skipped**，结果时间 16:12:33 晚于源码时间 16:11:31、`AgentScreen.class` 时间 16:12:05，即本轮改动已编译并覆盖。

## 5. G 项（§10.6 脱敏核查）：通过

三条命令均在本工作区（未提交改动也在工作树内被扫到）实跑：

```text
# 1) 本机绝对路径 / 用户名
$ git grep -n -I -E '([A-Za-z]:[\\/][^\\/]|/Users/|/home/[A-Za-z])' -- . ':!out' ':!dl'
2335 行 / 18 个文件：全部在 AGENTS.md（规则占位）与 design/**/review-*.md（历次评审对同一命令与占位的转述）
# 排除 AGENTS.md 与 design/** 后：无输出

# 2) 常见密钥前缀
$ git grep -n -I -E '(sk-[A-Za-z0-9_-]{16,}|sk-ant-|sk-proj-|AIza[0-9A-Za-z_-]{30,}|ghp_[A-Za-z0-9]{30,}|github_pat_|AKIA[0-9A-Z]{16}|LTAI[0-9A-Za-z]{12,}|xox[baprs]-)' -- . ':!out' ':!dl'
1368 行 / 19 个文件：除 AGENTS.md 与 design/** 外，只有 app/src/test/java/com/orangefish/lilcount/S4AgentConfigTest.kt 的 7 行既有假 key 夹具（基线提交 80ce0ee，已在 review-agent-model-config-20261218.md 记过，非本次引入）

# 3) 凭据字段被赋了真值
$ git grep -n -I -E '(api[_-]?key|secret|token|passw(or)?d|口令|密钥)\s*[:=]\s*[\x22\x27][^<\x22\x27]{8,}' -- . ':!out' ':!dl'
0 行
```

- 本轮未提交 diff 的新增行单独再筛（盘符路径 / `/Users/` / `/home/` / 各密钥前缀）：**0 命中**。
- 无本机路径、用户名、设备序列号、密钥写入任何入库内容。

## 6. 复审 R2（2026-12-18）：`approve`

> 复审对象：同一工作区未提交改动，`AgentScreen.kt` **+29 / −0**（≤30 上限）；其余无改动。
> 只读边界：除本文件外未改动任何文件；结论 approve，按任务授权把 `AgentScreen.kt` 本地 commit 到 main（不 push）。

### 6.1 改动核对

- F1：判定改为「不在 `composer` 全局可见矩形内」，`composer` 覆盖输入框 + 发送/停止 + hint 区 → 点发送/停止不再收键盘。✔
- F2：新增 `tapHitsClickable`，自 `this` 起按子 View 逆序递归：`visibility != VISIBLE` 或 `getGlobalVisibleRect` 不含触点直接 false；命中可点击子 View 即返回 true；`AbsListView` / `ScrollView` 容器本身不作为可点目标（但先查其子项），避免把列表空白当按钮。→ 建议 chip、按钮不收键盘；空白区域仍收。✔
- 事件仍走 `super.dispatchTouchEvent(ev)` 透传；只在 `ACTION_DOWN` 且 `input.hasFocus()` 时判定；坐标仍用屏幕坐标 `rawX/rawY` 对比 `getGlobalVisibleRect`。✔

### 6.2 实测（模拟器，mock-chat，空态；已装 16:34 包，源码 16:31 / 类 16:32 / APK 16:34）

| # | 操作 | `mInputShown` | 判定 |
|---|---|---|---|
| 1 | 点输入框 | true | 通过 |
| 2 | 键盘开 → 点建议 chip「这个月花了多少？」 | **true**（文本填入，input focused=true） | 通过（F2 修好） |
| 3 | 清空文本，键盘开 → 点「发送」（空文本，不真发） | **true** | 通过（F1 修好） |
| 4 | 键盘开 → 点空白区 | false | 通过（主诉求） |
| 5 | 再点输入框 | true | 通过 |
| 6 | 键盘开 → 点「新对话」（可点击） | true | 符合新规则（可点控件不收） |
| 7 | 键盘开 → 点空白区 | false | 通过，已恢复干净状态 |

### 6.3 命令与 G 项

- `git diff --numstat` = `29 0 app/src/com/orangefish/lilcount/ui/AgentScreen.kt`；`git status --short` 仅 `M AgentScreen.kt`（本文件未跟踪）。
- `.\gradlew.bat :app:testDebugUnitTest --no-daemon --console=plain` → `BUILD SUCCESSFUL`；结果 XML 25 类 / 222 例 / 0 失败（16:33:03，晚于源码 16:31:26 与类 16:32:18）。
- §10.6 三条命令同 §5（2335 / 1368 / 0 行，非基线仅 `S4AgentConfigTest.kt` 既有假 key 夹具）；**本轮 29 行新增行单独再筛：0 命中**。

### 6.4 余项（minor，不阻塞）

- m4：消息气泡文字 `setTextIsSelectable(true)` 会同时 `setClickable(true)`，所以点消息文字本身不收键盘，只有消息间空白 / 空态空白 / 非可点区域收；按「点空白」语义可接受。
- m5：可点控件（新对话、仪表条、回到底部、确认卡遮罩/按钮）点按均不再收键盘，符合 F1/F2 约定；如点仪表条弹层会在键盘上方展开，可接受。
- m6（非本次引入，顺带观察）：降级条内容很高且键盘开着时，会把 Composer 挤出可视区；属既有降级条布局问题，与本次改动无关，建议记 `PROJECT.md §11`。
