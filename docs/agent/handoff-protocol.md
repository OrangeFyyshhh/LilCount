# 交接协议（handoff protocol）

Orca orchestration 是这个工作区**唯一**的跨 agent 通道。没落成 orchestration 消息的约定不算数。

```powershell
$ORCA = "<Orca 安装目录>\resources\bin\orca.exe"
```

---

## 1. 一条交接消息必须含这 7 项

缺任何一项，收端有权打回（`--type escalation`）。

| 字段 | 写什么 | 例子 |
|---|---|---|
| 阶段 | S1–S4 中的哪一个 | `S2 实现` |
| 任务 ID | Orca task id 或你的 `t-001` | `t-001` |
| 目标与验收 | 可判定的完成条件，不是"做好看" | `基金页断网时显示"离线 · 时间"，缓存不丢` |
| 产物路径 | 具体到文件 | `design/fund/spec.md`、`app/assets/app.js` |
| 约束与红线 | 哪些不能碰 | `不动 S / save()；键仍是 lilcount.*` |
| 未决问题 | 需要对方决定的点，标 `Q1` `Q2` | `Q1 空态文案用哪句` |
| 期望对方产出 | 文件或结论 + 期限 | `次日 18:00 前给 app.js 补丁 + 自测输出` |

正文用 Markdown 写，别用项目符号堆砌，别贴整段代码（贴路径与行号）。

---

## 2. 消息类型语义（只能用这些）

| type | 用途 | 是否唤醒对方 |
|---|---|---|
| `handoff` | 阶段间移交，附产物 | 是 |
| `dispatch` | 派一个 worker 去干活（带契约） | 是 |
| `status` | 进度 / 复述契约 / 中间结论 | 是（只留进度用 `task-update --note`，不唤醒） |
| `worker_done` | worker 干完，带 `--files-modified` 与自测输出 | 是 |
| `merge_ready` | 分支可合，等协调者合并 | 是 |
| `escalation` | 卡住 / 打回 / 需要用户拍板 | 是 |
| `decision_gate` | 需要人做的决策点，阻塞后续 | 是（配 `orchestration gate-create`） |
| `question` | 提问，等 `reply` | 是 |

**语义约定**：`worker_done` 不等于"可合并"——可合并另发 `merge_ready`；`status` 不等于"完成"。

---

## 3. 命令

### 建 Run 与任务（协调者）

```powershell
& $ORCA orchestration run-create --json                      # 返回 run_id，协调者持着
& $ORCA orchestration task-create --spec-file .orca-outbox/t-001/spec.md `
    --task-title "基金页改版" --json
```

### 派发 worker（并发上限 3：协调者 + 2 worker）

```powershell
# 推荐：一条命令把 worktree + 会话 + 任务一起起来
& $ORCA orchestration worker-start --task <task_id> --agent pi `
    --worktree new-child --name fund-cache --json

# 或者先建 worktree，再派任务到已有终端
& $ORCA worktree create --name fund-cache --agent pi --json
& $ORCA orchestration dispatch --task <task_id> --to <terminal_handle> --json
```

`orca worktree create` 自带 `--agent pi|codex`，`--surface chat|terminal` 决定开成聊天还是 CLI。

### 发消息

```powershell
& $ORCA orchestration send --subject "S2 完成: 基金页" `
    --type worker_done `
    --body-file .orca-outbox/t-001/03-s2-done.md `
    --files-modified "app/assets/app.js,app/assets/index.html" `
    --json
```

- `--to` 省略 = 发给绑定的 Run（协调者）。指向具体人用 `--to run:<id>` / `--to dispatch:<id>`。
- **正文一律用 `--body-file`**：`orca.cmd` 明确拒绝转发 `orchestration send/reply` 的消息体（`cmd.exe` 会吃掉换行），所以必须直接调 `orca.exe`（上面的 `$ORCA`）。
- 加 `--json` 便于抓 `msg_id`，后面 `reply --id <msg_id>` 要用。

### 收消息

```powershell
& $ORCA orchestration check --json                    # 取最旧未读批次（并标记已读）
& $ORCA orchestration check --peek --json             # 只看不标记
& $ORCA orchestration check --wait --timeout-ms 600000 # 阻塞等（15s 一次 keepalive 到 stderr）
```

等待时过滤 keepalive：`... | jq "select(._keepalive|not)"`。

### 提问 / 回答

```powershell
# worker → 协调者
& $ORCA orchestration ask --subject "Q1 空态文案" --body-file .orca-outbox/t-001/q1.md --json
# 协调者 → worker
& $ORCA orchestration reply --id <msg_id> --body "用「还没有持仓」" --json
```

### 进度（不唤醒）

```powershell
& $ORCA orchestration task-update --task <task_id> --note "W1 已改完 fund 段，跑 node --check 通过"
& $ORCA orchestration task-list --json
```

### 决策门

```powershell
& $ORCA orchestration gate-create --task <task_id> --question "图标换不换" --json
& $ORCA orchestration gate-resolve --gate <gate_id> --decision "换" --json
```

---

## 4. 消息正文的落盘位置

```
.orca-outbox/                     # gitignore，不进提交
  t-001/
    spec.md                       # 任务说明（task-create --spec-file 用）
    01-s1-to-pi.md                # 序号 + 方向
    02-s2-contract.md             # 并发契约（见 AGENTS.md §4）
    03-s2-done.md
    04-review.md
```

规则：**序号只增不减**、**一条消息一个文件**、改主意就发新序号而不是改旧文件（旧文件是留痕）。仓库里只留该留的（`design/**`、评审结论），不留消息流水。

---

## 5. 三个典型流程

**S1 → S2（设计交实现）**
Codex 提交 `design/fund/spec.md` → `send --type handoff` 给 pi → pi 用 `check` 收，复述要点后回 `status` → 开工。

**S2 并行（2 个 worker）**
协调者写 `docs/agent/split/YYYYMMDD-fund.md` → 各 `worker-start` 带 `--type dispatch` 契约 → worker 各在自己 worktree 改 → 各回 `worker_done` → 各回 `merge_ready` → 协调者按 split 文件里的顺序 `git merge --no-ff` → 冲突自己解 → 跑验证。

**S3 评审（Codex 新会话）**
协调者 `orchestration send --chat new`（或 `worker-start --agent codex`）把「主分支合并后状态 + spec 路径 + 评审清单路径」发过去 → Codex 只读、出 `design/fund/review-YYYYMMDD.md` → 结论 `approve` 或 `changes-required`（逐条编号）→ 回 `status` 给 pi。

---

## 6. 前置条件

多 worktree 想真能跑起来，靠两件事：

1. **工具链**：`dl/` 被 gitignore。
   - **Windows worker 已解决**：用 `build.ps1`（本机 Android SDK + JDK17），不读 `dl/`。
   - **Linux/proot worker 未解决**：新 worktree 里没 `aapt`/`android.jar`，`build.sh` 直接失败。
2. **签名**：keystore 被 gitignore，每个 worktree 会各生成一把 key → 同包名装不上第二份。
   - **已解决**：统一用仓库外共享的 signing keystore（别名 `lilcount`）；
     `build.ps1` 从 `LILCOUNT_KEYSTORE` / `LILCOUNT_KS_PASS` 读取，`build.sh` 用 `KS=` 指过去。

推荐做法（在 `orca.yaml` 里设 workspace setup hook；工具链可软链，keystore 只通过环境变量指向仓库外）：

```yaml
# orca.yaml（待用户批准后落地）
environmentRecipes: {}
setup: |
  ln -sfn <工具链目录> "$PWD/dl" 2>/dev/null || true
  # 不要把 keystore 拷进 worktree；在构建会话里设置：
  # export LILCOUNT_KEYSTORE=<共享 keystore 路径>
  # export LILCOUNT_KS_PASS=<口令>
```

**仍然缺的那一块**：Linux/proot 侧的工具链软链（`orca.yaml` setup hook）。在它完成前，
**构建型 worker 只在 Windows 本机开**，或只开 1 个 worker 串行做。

---

## 7. 反模式

- ❌ 用聊天/记忆传递"上次说好的"→ ✅ 发 `status` 复述，对方确认。
- ❌ `worker_done` 里说"都改好了"→ ✅ 带 `--files-modified` + 自测输出。
- ❌ 同一个 `app.js` 派给两个 worker → ✅ 串行，或先拆模块。
- ❌ worker 自己 merge/rebase 主分支 → ✅ 交 `merge_ready` 就冻结。
- ❌ 用 `orca.cmd` 传正文 → ✅ 直接调 `orca.exe` + `--body-file`。
- ❌ 为了"看起来热闹"拆并行 → ✅ 先有 split 文件与接缝契约。
