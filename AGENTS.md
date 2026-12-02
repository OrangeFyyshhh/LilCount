# AGENTS.md — LilCount 工作区协作规则

> **谁来这干活都先读这一份。** 细则在 `docs/agent/`；改代码前必读 §5 红线。
> 项目是什么、版本轨迹、踩坑记录都在 `PROJECT.md`；构建命令在 `README.md`。

---

## 1. 角色（一人一职，不重叠）

| 角色 | 干什么 | 不干什么 |
|---|---|---|
| **Codex** | ① 用 OpenMotion 做设计（界面/交互/视觉）② **新开会话**做评审 | 不写生产代码；不在同一会话里既设计又评审 |
| **pi** | 唯一写代码的角色：`app/assets/*`、`app/res/**`、`app/src/**`、构建脚本、`docs/**` | 不自行决定视觉；不自审了事 |
| **Orca worker** | 唯一的信息通道：任务派发、交接、提问、状态、评审回执（`orca orchestration …`） | 不承担实现 |
| **用户** | 唯一需求方与最终验收者 | — |

产出顺序固定：**设计（Codex）→ 实现（pi）→ 评审（Codex 新会话）→ 修复（pi）→ 验收（用户）**。

---

## 2. 硬禁令

1. **禁止使用 subagent**。任何 agent 都不得用 subagent / task-spawn 能力（pi 的内部派生也算）。需要"另一个脑子"或并行 → 只用 Orca orchestration。
2. **禁止跳过评审交付**：Codex 回 `approve` 前不得宣布完成，不得让用户装包验收。
3. **禁止绕过 Orca 私下交接**：跨 agent 的约定必须落成 orchestration 消息；聊天里的口头共识不算。
4. **禁止 worker 做 git 写操作**：`git commit/merge/rebase/push` 只属于协调者；worker 交完即冻结。
5. **禁止未经用户同意改 `versionCode` / `versionName`**，也禁止改 `package`（换包名 = 换 App）。
6. **禁止手写视觉值绕过 `design/<feature>/spec.md`**：颜色、圆角、间距、动效一律取自 spec 与既有 token。
7. **禁止引入 Gradle / 前端框架 / 构建步骤**：这个项目就是 aapt + javac + d8 + apksigner，零构建前端。
8. **禁止为联网新增环境变量**。需要代理时只在**当前 PowerShell 会话内临时**设，完事随会话消失；不许 `setx`、不许写 `$PROFILE`、不许往 `orca.yaml` / `.env` / 构建脚本里加新变量：
   ```powershell
   $env:HTTP_PROXY="http://127.0.0.1:7890"; $env:HTTPS_PROXY=$env:HTTP_PROXY
   ```
   本机 Clash 混合端口就是 7890（用户级 `HTTP_PROXY` / `HTTPS_PROXY` 已经指向它），所以**只临时复用这两个变量，不新增第三个**（不要 `ALL_PROXY`、`GIT_PROXY`、`NO_PROXY` 之类的新名字）。
   子进程（`gh` / `git` / `npm` / `curl`）会继承 `$env:`，够用。

---

## 3. 阶段流程与门禁

| 阶段 | 谁 | 产物 | 门禁 |
|---|---|---|---|
| S0 需求 | 用户 | 一句话目标 + 验收标准 | 用户说过 |
| S1 设计 | Codex + OpenMotion | `design/<feature>/spec.md` + `shots/*.png` | spec 六节齐（见 `docs/agent/design-spec.md`） |
| S2 实现 | pi（可 1–2 个 worker） | 代码 + 自测记录 | 自测命令真实跑过并贴输出 |
| S3 评审 | Codex **新会话**，只读 | `design/<feature>/review-YYYYMMDD.md` | 结论只能是 `approve` / `changes-required` |
| S4 修复 | pi | 逐条回应的代码或"不修理由" | 回到 S3，直到 `approve` |

评审对象是**合并后的主分支**，不是每个 worker 分支（N 个分支不做 N 次评审）。

---

## 4. 并发模型（上限 3 = 1 协调者 + 2 worker）

- 名额：**同时最多 3 个 pi 会话**（1 个协调者 + 2 个 worker）。第 4 个起只允许 Codex（设计/评审，不占写码名额）。
- **一个 worker 一个 worktree**，worker 只在里面改；协调者持主分支并负责合并、解冲突。
- **契约先于代码**：派发前协调者必须把「文件所有权 / 接缝函数签名 / 谁写 wiring / 交回前自测什么」写进 dispatch 消息，worker 开工前先复述一遍。
- **≥2 个 worker 就必须成文**：`docs/agent/split/YYYYMMDD-<feature>.md`（模板 `docs/agent/split/_template.md`）。没有这份文件 = 不许拆并行，只能串行。
- 公共区**只有协调者能改**：`I` 图标表、`S` 状态、`save()`、`render*` 调度、`localStorage` 键。
- 共享资源必须放在 worktree 之外：签名 keystore 用仓库外的共享路径（通过 `LILCOUNT_KEYSTORE` 传入），`dl/` 工具链被 gitignore。
  **Windows worker 用 `build.ps1` 即可构建（不依赖 `dl/`）；Linux/proot worker 仍缺 `dl/`，未解决前不要在本机以外开构建型 worker。**

**可以并行**（文件不重叠）：`res/**` ↔ `src/**/*.java`；`docs/**` / `design/**` 与代码；"新 HTML 块" + "独立 JS 函数"两段（先定接缝）。
**必须串行**：`app.js` 内任意两处改动；`index.html` 结构与其对应 `app.js` 逻辑；`localStorage` schema 与迁移；Manifest / 版本号 / 构建脚本。

---

## 5. 工程红线（本项目特有）

- **构建链路**：`aapt(资源) → javac → d8 → aapt package → 塞 classes.dex → zipalign → apksigner`。
  两条脚本同序：本机用 `build.ps1`（本机 SDK + JDK17，不依赖 `dl/`），Linux/手机用 `build.sh`（需 `dl/bt`、`dl/plat`）。
  **签名 keystore 走绝对路径共享**（通过环境变量传入），别用仓库内的那份，否则每个 worktree 各生成一把 key。
- **新增 `res/` 资源**必须先 `aapt package -m -J out/gen` 生成 `R.java` 再 `javac`，否则 `package R does not exist`。
- **删 UI 元素要清引用**（0.16 栽过：删了元素仍被 `$("x")` 引用 → 整个 IIFE 中断白屏）。
- **`app.js` 有多段历史重复代码**（持仓 / 外观 / 分享卡各两份），改这类模块**两处同改**。
- **WebView 不能用 `file://`**（localStorage 失效、早期闪退），页面走 `https://appassets.local` + `shouldInterceptRequest`。
- **外网请求必须走 `Native.httpGet`**，浏览器侧 `fetch` 会被 CORS 挡。
- **本地数据键是 `lilcount.*`**，迁移函数 `migrateKey()` 从 `strangeluv.*` 搬；旧键不得删除。
- **版本号写在 `app/AndroidManifest.xml`**，`./build.sh LilCount <ver>` 只决定文件名。
- 无 Gradle、无测试框架，验证靠 `node --check app.js` + `build.ps1`（会核包名/显示名）+ jsdom 脚本 + 真机。

---

## 6. 交接协议（摘要，细则见 `docs/agent/handoff-protocol.md`）

每条交接的消息体必须含：**阶段 / 任务ID / 目标与验收 / 产物路径 / 约束与红线 / 未决问题 / 期望对方产出**。

```powershell
# 必须直接调 orca.exe：orca.cmd 拒绝转发 orchestration send/reply 的消息体
$ORCA = "<Orca 安装目录>\resources\bin\orca.exe"
& $ORCA orchestration send --subject "S1 设计就绪: 基金页改版" `
  --body-file .orca-outbox/t-001/02-s1-to-pi.md --type handoff --json
```

- `--type` 只能是：`status | dispatch | worker_done | merge_ready | escalation | handoff | decision_gate | question`。
- `send` **会唤醒**对方；只留进度用 `orchestration task-update --note`（不唤醒）。
- 消息正文落 `.orca-outbox/<task>/<seq>-<stage>.md`（已 gitignore），`--body-file` 指过去。
- 收端：`orca orchestration check`（默认取最旧未读批次）。

---

## 7. 文件所有权

| 路径 | 主人 |
|---|---|
| `app/assets/index.html`、`app/assets/app.js` | pi（同一时刻只有一个 pi 会话） |
| `app/res/**`、`app/src/**`、`build.sh`、`setup.sh` | pi（可与 HTML/JS 并行，只要不重叠） |
| `design/**` | Codex 产出，pi 只读 |
| `docs/**`、`AGENTS.md` | pi；协议类改动需用户点头 |
| `PROJECT.md` | 每版收尾时由 pi 更新（版本轨迹 + 踩坑） |

---

## 8. 命令速查

```powershell
$ORCA = "<Orca 安装目录>\resources\bin\orca.exe"

& $ORCA status                                   # Orca 起来了吗
& $ORCA orchestration run-create                 # 建一个 Run（协调者）
& $ORCA orchestration task-create --spec-file .orca-outbox/t-001/spec.md --task-title "基金页改版"
& $ORCA orchestration worker-start --task <task_id> --agent pi --worktree new-child --name fund-cache
& $ORCA orchestration check --wait --timeout-ms 600000   # 等回执
& $ORCA orchestration ask --body-file .orca-outbox/t-001/q.md   # 问协调者
& $ORCA orchestration reply --id <msg_id> --body "..."
& $ORCA worktree list / worktree ps               # 看并行情况（可视化）
& $ORCA agent list                               # 看开着的会话
```

```powershell
# 联网（github / gh / 下载依赖）走本机 Clash 混合端口：只临时设，别新增或持久化环境变量
$env:HTTP_PROXY="http://127.0.0.1:7890"; $env:HTTPS_PROXY=$env:HTTP_PROXY
```

Agent id：`pi`、`codex`、`hermes`（`orca agent installed` 可查）。

---

## 9. 待办

`PROJECT.md §11` 是唯一的待办清单；`docs/agent/` 里提到的未完成前置（共享工具链与 keystore 的 setup hook）也记在那里。
