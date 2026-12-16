# AGENTS.md — LilCount 工作区协作规则

> **谁来这干活都先读这一份。** 细则在 `docs/agent/`；改代码前必读 §5 红线。
> 项目是什么、版本轨迹、踩坑记录都在 `PROJECT.md`；构建命令在 `README.md`。
> **推送到 GitHub / Gitee / 阿里云 OSS 前，必读 §10 脱敏规则。发版默认双发 GitHub Release + Gitee，见 §11。**

---

## 1. 角色（一人一职，不重叠）

| 角色 | 干什么 | 不干什么 |
|---|---|---|
| **Codex** | ① 用 OpenMotion 做设计（界面/交互/视觉）② **新开会话**做评审 | 不写生产代码；不在同一会话里既设计又评审 |
| **pi** | 唯一写代码的角色：`app/**`（含 `app/assets/*`、`app/res/**`、`app/src/**`）、`build.gradle.kts` / `settings.gradle.kts`、构建脚本、`docs/**` | 不自行决定视觉；不自审了事 |
| **Orca worker** | 唯一的信息通道：任务派发、交接、提问、状态、评审回执（`orca orchestration …`） | 不承担实现 |
| **用户** | 唯一需求方与最终验收者 | — |

产出顺序固定：**需求（pi + 用户）→ 设计（Codex）→ 实现（pi worker，由 Codex 派发）→ 评审（Codex 新会话，含脱敏）→ 修复（pi）→ 验收（用户）**。

### 1.1 工作流（2026-12-15 用户定案）

1. **需求（pi + 用户）**：pi 与用户把零散想法理顺、把小需求逐条问清，形成可判定的验收标准，写进 `PROJECT.md` 对应小节。
   pi 不自行扩需求、不自行决定视觉、不自行拍板范围。
2. **转告设计（pi → Codex）**：**每个小需求转告一个 Codex**，走 orchestration（`dispatch` / `handoff`），
   正文含 `docs/agent/handoff-protocol.md` 的 9 项字段。聊天里的口头共识不算。
3. **设计（Codex）**：Codex 是设计者，产出 `design/<feature>/spec.md`（视觉稿用 OpenMotion 出 `shots/`）。
   设计过程中发现需求矛盾或范围要缩减，标 `Q` 交回，**不自行拍板**。
4. **派发实现（Codex → pi）**：**由 Codex 把 spec 拆成实现任务并派给 pi worker**（`orchestration worker-start --agent pi`）。
   派单必须写清文件所有权 / 接缝签名 / 谁写 wiring / 交回前自测什么（§4）。**pi 不自行从 spec 直接开工。**
5. **实现（pi worker）**：各在自己 worktree 改代码，自测命令真实跑过并贴原始输出，交 `worker_done` + `merge_ready` 后冻结。
6. **评审（Codex 新会话，只读）**：评审对象是**合并后的主分支**，出 `design/<feature>/review-YYYYMMDD.md`，
   结论只能是 `approve` / `changes-required`（逐条编号）。
   **评审必须含脱敏核查**：跑完 `§10.6` 三条命令，把输出贴进评审，结论里单列 G 项。
7. **修复（pi）**：逐条回应（改代码或写"不修理由"），回到第 6 步，直到 `approve`。
8. **验收（用户）**：`approve` 之前不得宣布完成、不得让用户装包。

**写代码的规范是硬约束，见 `docs/agent/coding-standard.md`**：编码前明确假设、存疑主动提问、
最简实现不脑补、精准修改不乱重构、可验证目标循环验证。派单与评审都按那里的检查点判真假。

---

## 2. 硬禁令

1. **禁止使用 subagent**。任何 agent 都不得用 subagent / task-spawn 能力（pi 的内部派生也算）。需要"另一个脑子"或并行 → 只用 Orca orchestration。
2. **禁止跳过评审交付**：Codex 回 `approve` 前不得宣布完成，不得让用户装包验收。
3. **禁止绕过 Orca 私下交接**：跨 agent 的约定必须落成 orchestration 消息；聊天里的口头共识不算。
4. **禁止 worker 做 git 写操作**：`git commit/merge/rebase/push` 只属于协调者；worker 交完即冻结。
5. **禁止未经用户同意改 `versionCode` / `versionName`**，也禁止改 `package`（换包名 = 换 App）。
6. **禁止手写视觉值绕过 `design/<feature>/spec.md`**：颜色、圆角、间距、动效一律取自 spec 与既有 token。
7. **禁止引入前端框架**：UI 不许上 React / Vue / 任何前端构建链。构建链路自 2026-12-15 起改为 **Gradle + Kotlin + AGP**（用户已授权，替代原 `aapt → javac → d8 → apksigner` 手搓链路，见 `PROJECT.md §12.1`）；S0 已于 2026-12-16 验收，旧链路已从 `build.ps1` 移除。
8. **禁止为联网新增环境变量**。需要代理时只在**当前 PowerShell 会话内临时**设，完事随会话消失；不许 `setx`、不许写 `$PROFILE`、不许往 `orca.yaml` / `.env` / 构建脚本里加新变量：
   ```powershell
   $env:HTTP_PROXY="http://127.0.0.1:7890"; $env:HTTPS_PROXY=$env:HTTP_PROXY
   ```
   本机 Clash 混合端口就是 7890（用户级 `HTTP_PROXY` / `HTTPS_PROXY` 已经指向它），所以**只临时复用这两个变量，不新增第三个**（不要 `ALL_PROXY`、`GIT_PROXY`、`NO_PROXY` 之类的新名字）。
   子进程（`gh` / `git` / `npm` / `curl`）会继承 `$env:`，够用。

9. **禁止把真实密钥写进任何会离开本机的载体**：仓库文件、提交、文档、spec/评审、Orca 消息、截图、构建日志、Release 说明、OSS 对象。本机“模型接入厂商的 API Key”属于用户私有信息，**任何形式都不许出现**（§10）。

---

## 3. 阶段流程与门禁

| 阶段 | 谁 | 产物 | 门禁 |
|---|---|---|---|
| S0 需求 | pi + 用户 | 一句话目标 + 验收标准（写进 `PROJECT.md`） | 用户说过 |
| S1 设计 | Codex + OpenMotion | `design/<feature>/spec.md` + `shots/*.png` | spec 六节齐（见 `docs/agent/design-spec.md`） |
| S2 实现 | pi worker（**由 Codex 派发**，可 1–2 个） | 代码 + 自测记录 | 自测命令真实跑过并贴输出 |
| S3 评审 | Codex **新会话**，只读 | `design/<feature>/review-YYYYMMDD.md`（**含 §10.6 脱敏核查输出**） | 结论只能是 `approve` / `changes-required` |
| S4 修复 | pi | 逐条回应的代码或"不修理由" | 回到 S3，直到 `approve` |

评审对象是**合并后的主分支**，不是每个 worker 分支（N 个分支不做 N 次评审）。

---

## 4. 并发模型（上限 3 = 1 协调者 + 2 worker）

- 名额：**同时最多 3 个 pi 会话**（1 个协调者 + 2 个 worker）。第 4 个起只允许 Codex（设计/评审，不占写码名额）。
- **一个 worker 一个 worktree**，worker 只在里面改；协调者持主分支并负责合并、解冲突。
- **契约先于代码**：派发前协调者必须把「文件所有权 / 接缝函数签名 / 谁写 wiring / 交回前自测什么」写进 dispatch 消息，worker 开工前先复述一遍。
- **≥2 个 worker 就必须成文**：`docs/agent/split/YYYYMMDD-<feature>.md`（模板 `docs/agent/split/_template.md`）。没有这份文件 = 不许拆并行，只能串行。
- 公共区**只有协调者能改**：`I` 图标表、`S` 状态、`save()`、`render*` 调度、`localStorage` 键。
- 共享资源必须放在 worktree 之外：签名 keystore 用仓库外的共享路径（通过 `LILCOUNT_KEYSTORE` 传入）。
  **本工作区只有 Windows 本机 worker**，一律用 `build.ps1`（本机 SDK + JDK17，不读 `dl/`）；不开非 Windows worker，也不讨论或补 Linux、proot、WSL、`dl/` 工具链。

**可以并行**（文件不重叠）：`res/**` ↔ `src/**`（Java / Kotlin）；`docs/**` / `design/**` 与代码；"新 HTML 块" + "独立 JS 函数"两段（先定接缝）；S0 之后的 Kotlin 模块之间（先定接缝）。
**必须串行**：`app.js` 内任意两处改动；`index.html` 结构与其对应 `app.js` 逻辑；`localStorage` schema 与迁移；SQLite schema 与迁移；Manifest / 版本号 / 构建脚本 / Gradle 配置（`build.gradle.kts`、`settings.gradle.kts`、`gradle.properties`）。

---

## 5. 工程红线（本项目特有）

- **构建链路（2026-12-15 起）**：**Gradle + Kotlin + AGP**，替换原 `aapt(资源) → javac → d8 → aapt package → 塞 classes.dex → zipalign → apksigner`。
  **唯一构建入口仍是 `build.ps1`**（Windows 本机，内部改为调 Gradle；本机 SDK + JDK17，不依赖 `dl/`）。`build.sh` / `setup.sh` / `dl/` 是历史遗留，不维护、不验证，不作为交付或评审依据；不要为 Linux/proot 再开任务或提问。
  **S0 已验收（2026-12-16）**：Gradle + Kotlin + AGP 是**唯一**构建链路（Gradle 8.13 / AGP 8.13.2 / Kotlin 2.3.20）；
  旧 `aapt → javac → d8 → aapt package → 塞 classes.dex → zipalign → apksigner` 已从 `build.ps1` 移除，只存在于 0.40.0 及更早的提交里。
  `build.ps1` 仍是唯一入口（内部调 `gradlew.bat`），`-Version` 仍只决定输出文件名。
  `R` 由 AGP 自动生成（Kotlin 里用 `R.xxx`，包名以 `namespace` 为准），新增 `res/` 不再需要 `aapt package -m -J`。
  **签名 keystore 走绝对路径共享**（通过环境变量传入），别用仓库内的那份，否则每个 worktree 各生成一把 key。
- **构建凭据（用户已授权，2026-12-04）**：协调者（Codex）可以**直接读取本机的 `LILCOUNT_KEYSTORE` / `LILCOUNT_KS_PASS`**
  来完成 `build.ps1` 出签名包，不必每次再问用户。边界是硬的，越界等同泄漏：
  - 只在本机进程内使用，**只在执行构建命令的那一刻以环境变量形式注入**；
  - **绝不进入对话上下文**：不 `echo`、不 `Write-Host`、不复述、不贴进任何文件 / 日志 / 命令回显；
  - **绝不上传**到 GitHub / Gitee / OSS 或任何外部服务，也不写进 `AGENTS.md` / `PROJECT.md` / spec / 评审 / Release 说明；
  - 构建输出里的 keystore 路径按 §10.4 抹成 `<toolchain>`，口令与真实路径都不出现在可转发的内容里；
  - **变量未设置时不必回头问用户**（2026-12-16 用户授权）：可直接到本机工具链目录读取 keystore 与口令文件，
    目录与文件名记在**未跟踪、不入库**的 `<repo>/.local-toolchain`（已 gitignore）——绝对路径按 §10.1 不写进任何入库文件。
    读到后**只在执行构建命令的那一刻注入进程环境变量**，不回显、不复述、不写进任何文件 / 日志 / 消息。
  - 仍然禁止：猜口令；把口令或 keystore 的真实路径贴进对话 / Orca 消息 / 文档 / spec / 评审 / 截图 / 构建输出。
- **新增 `res/` 资源**：`R` 由 AGP 自动生成，直接加就行（包名以 `namespace` 为准）；旧链路那条「先 `aapt package -m -J out/gen` 生成 `R.java` 再 `javac`」已作废。
- **删 UI 元素要清引用**（0.16 栽过：删了元素仍被 `$("x")` 引用 → 整个 IIFE 中断白屏）。
- **`app.js` 有多段历史重复代码**（持仓 / 外观 / 分享卡各两份），改这类模块**两处同改**。
- **WebView 不能用 `file://`**（localStorage 失效、早期闪退），页面走 `https://appassets.local` + `shouldInterceptRequest`。**仅在 UI 换原生 View（S3）之前有效**，之后整条作废。
- **外网请求必须走 `Native.httpGet`**，浏览器侧 `fetch` 会被 CORS 挡。**同上，S3 后作废**；agent 的网络请求走原生 OkHttp。
- **本地数据键是 `lilcount.*`**，迁移函数 `migrateKey()` 从 `strangeluv.*` 搬；旧键不得删除。迁 SQLite（S1）后旧键同样保留不删。
- **版本号写在 `app/AndroidManifest.xml`**，`build.ps1 -Version <ver>` 只决定文件名。
- 验证：S3 之前仍是 `node --check app.js` + `build.ps1`（会核包名/显示名）+ jsdom 脚本 + 真机；S0 之后可加 JUnit / Robolectric 单测（Gradle 自带）。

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
| `app/assets/index.html`、`app/assets/app.js` | pi（同一时刻只有一个 pi 会话）；S3 换原生 View 后作废 |
| `app/res/**`、`app/src/**`、`build.ps1` | pi（可与 HTML/JS 并行，只要不重叠；`build.sh` / `setup.sh` 已冻结） |
| `build.gradle.kts`、`settings.gradle.kts`、`gradle.properties`、`gradle/**` | pi；Gradle 配置改动**必须串行**，且与 Manifest / 版本号同批 |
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

`PROJECT.md §11` 是唯一的待办清单。工具链/签名前置已按「仅 Windows 本机 worker」定案（见 §4、§5），不再作为待办；Linux/proot 相关问题不再提出。

---

## 10. 脱敏规则（隐私 / 密钥 / 本机信息）

**默认原则：没被用户明确批准公开的，一律视为私有。** 拿不准就按私有处理，先问用户，不要“觉得没事就提交”。

仓库有三处出口，规则同时生效：**GitHub**（源码、提交、Issue、Release、Actions 日志）、**Gitee**（APK、`update.json`，当前更新主源）与**阿里云 OSS**（尚未启用，将来只放构建产物）。Gitee / OSS 只传构建产物，**任何情况下都不上传源码、日志、`.git`、keystore、`.orca-outbox/`**。

### 10.1 绝不入库 / 绝不上传

| 类别 | 具体项 |
|---|---|
| 模型与云厂商凭据 | 各家 LLM 的 API Key（OpenAI / Anthropic / DeepSeek / Moonshot / 智谱 / 通义 / MiniMax / 火山方舟 / SiliconFlow 等）、`apiKey` / `api_key` / `accessKey` / `secretKey` / `token` 的值、带 Key 的 `baseUrl`、`config.json` / `.env` 里的凭据块 |
| 云账号凭据 | 阿里云 `AK` / `SK`（`LTAI…`）、OSS `ossutil` 配置、腾讯云 `SecretId` / `SecretKey`、AWS `AKIA…`、备案与实名信息 |
| 代码托管凭据 | GitHub PAT（`ghp_…` / `github_pat_…`）、Gitee 私人令牌 / `checkGitee` 账号口令、`gh` 的 `hosts.yml`、SSH 私钥、`~/.git-credentials`、Windows `cmdkey` 里的 git 凭据 |
| 签名材料 | keystore 文件本体、口令、`LILCOUNT_KS_PASS` / `KSPASS` 的值、证书私钥 |
| 本机指纹 | 绝对路径（`D:\RuoYi\…`、`C:\Users\<name>\…`、`/home/<name>/…`）、用户名、机器名、hostname、内网 IP、MAC 地址、ADB 设备序列号、剪贴板内容、浏览器 profile 路径 |
| 个人身份 | 真实姓名、手机号、身份证、邮箱（GitHub noreply 除外）、住址、学校/单位、社交账号、照片、聊天记录 |
| 用户数据 | 记账 JSON、基金持仓、导出备份、`lilcount.v1` 的真实内容、任何真实账单截图 |
| 未公开计划 | 未发布版本的路线图、未公开的合作/报价、用户的私人备注 |

### 10.2 允许出现的写法

- 占位符：`<your-api-key>`、`<repo>`、`<toolchain>`、`<jdk>`、`/path/to/…`、`sk-****`（只露后 4 位）。
- 公开可查的信息：包名 `com.orangefish.lilcount`、仓库地址 `github.com/OrangeFyyshhh/LilCount`、GitHub noreply 邮箱、版本号、依赖的公开接口域名。
- 本机专属配置：只走**环境变量**（`LILCOUNT_KEYSTORE`、`LILCOUNT_KS_PASS` 等），文档里只写变量名和占位符，不写实际值。
- 本机 Clash 的 `127.0.0.1:7890` 是既有约定，可写；**其它内网 IP、端口、主机名一律不写**。

### 10.3 入口管控

- `.gitignore` 必须覆盖：`*.keystore` / `*.jks` / `*.p12`、`*.env` / `.env.*`、`local.properties`、`*.log`、`secrets*` / `*.secret`、`ossutilconfig`（`.orca-outbox/`、`out/`、`dl/` 已有）。
- 新增任何含凭据的本地文件，**先加 `.gitignore` 再用**；不要先建后补。
- 示例/模板文件只放占位符（`example.env` 里写 `<your-api-key>`），不放真实值。
- GitHub Actions 里的 AK/SK 只能放 **Actions Secrets**，不写进 `workflow.yml`，日志里不 `echo` 凭据。

### 10.4 各环节的脱敏动作

| 环节 | 动作 |
|---|---|
| 写 spec / 评审 / 文档 | 路径写 `<repo>` / `<toolchain>`；命令示例用占位符；不贴真实配置 |
| 贴构建 / 测试输出 | 先抹掉 keystore 路径、用户名、设备序列号；`build.ps1` 的 `KEYSTORE <path>` 行必须替换为 `<toolchain>` |
| Orca 消息正文 | 按公开标准写（会被转发和截图） |
| 截图 | 不截含 Key、真实账单、通知栏、账号名的区域；截图前清通知栏 |
| Release 说明 | 只写功能与升级注意事项，不写内部路径、账号、未公开计划 |
| 发送给外部模型/工具 | 只发与任务相关的最小代码片段，不发整个 `.env`、`config`、`hosts.yml` |

### 10.5 发现泄漏时（谁发现谁先停手）

1. **立即停止推送/上传**，不要先“再推一次修好它”——历史里的 Key 依然是泄漏。
2. 判断范围：`git log -S '<片段>' --all`、`git log --all -- '*.env' '*.keystore'`，确认是工作区、某次提交、还是整段历史。
3. 私密信息（API Key / AK / 口令）**先去厂商后台吊销并轮换**，再谈清理；清理不能替代轮换。
4. 未推送的：改工作区 + `git commit --amend` 或重建该提交；已推送的：需要用户同意后改写历史（`git filter-repo`）并强推，同时通知所有 clone。
5. Gitee / OSS 上的：删除对象或改提交并强推，检查是否被 CDN / 浏览器缓存；`update.json` 里若含敏感字段，立即覆盖。
6. 在 `PROJECT.md §10` 记一条踩坑（写“某类信息曾泄漏、已如何处置”，**不写密钥本身**），评审清单 G 项会核查。

### 10.6 提交前自检（协调者在 `git commit` / `git push` 前跑）

```powershell
# 1) 本机绝对路径 / 用户名
git grep -n -I -E '([A-Za-z]:[\\/][^\\/]|/Users/|/home/[A-Za-z])' -- . ':!out' ':!dl'
# 2) 常见密钥前缀
git grep -n -I -E '(sk-[A-Za-z0-9_-]{16,}|sk-ant-|sk-proj-|AIza[0-9A-Za-z_-]{30,}|ghp_[A-Za-z0-9]{30,}|github_pat_|AKIA[0-9A-Z]{16}|LTAI[0-9A-Za-z]{12,}|xox[baprs]-)'
# 3) 凭据字段被赋了真值（而不是占位符）
git grep -n -I -E '(api[_-]?key|secret|token|passw(or)?d|口令|密钥)\s*[:=]\s*[\x22\x27][^<\x22\x27]{8,}'
```

三条都应无输出；有输出就逐条确认是不是占位符。**评审 G 项必须核对这一步的输出。**
（命令按 PowerShell 可粘贴执行写成：引号用 `\x22\x27`，不要用 bash 的 `'"'"'` 拼接。）

### 10.7 范围界定（已定案，不再询问）

- **只查入库内容**。`.orca-outbox/`、`out/`、`dl/`、`design/**/shots/` 等被 gitignore 的本地文件不做脱敏、不做清理，也不为此提问。
- **不清理历史提交**，除非用户明确要求；历史里的泄漏按 §10.5 先吊销轮换。
- **项目没有 Linux 协作者**。不讨论 Linux / proot / WSL 构建，不补 `dl/` 工具链，不开非 Windows worker。
- 以上定案写在 `AGENTS.md` 里，后续会话直接执行，不再向用户确认。

---

## 11. 发版规则（已定案，不再询问）

**默认双发：GitHub Release + Gitee，两边都要有，缺一不可。** 这是既有约定，不需要每次再问用户。

### 11.1 双发的分工

| 渠道 | 放什么 | 作用 |
|---|---|---|
| **GitHub Release** | `v<版本号>` 标签 + `LilCount-<版本号>.apk` | 项目主仓库归档、对外可追溯；国内直连不通，**不作为 App 的更新源** |
| **Gitee `master`** | `update.json` + `dl/LilCount-<版本号>.apk` | **App 实际更新源**（`app.js` 的 `UPDATE_JSON_URL`），国内直连可用 |

两边必须是**同一个 APK 文件**（同一份 `sha256`），不许各自重打。

### 11.2 一次发版的固定顺序

1. 改 `app/AndroidManifest.xml` 的 `versionCode` / `versionName`（**必须先经用户同意**，见 §2.5）。
2. `build.ps1 -Version <版本号>` 出签名包 → `out/LilCount-<版本号>.apk`。
3. `node --check app/assets/app.js` + jsdom 脚本 + 真机冒烟；确认包内 `UPDATE_JSON_URL` 指向 Gitee。
4. 算 `sha256` 与 `size`，写 `update.json`（`oss.url` 填 Gitee APK 地址，`github.url` 填 GitHub Release 资源地址）。
5. 推到 Gitee `master`：`update.json` + `dl/LilCount-<版本号>.apk`。
6. 发 GitHub Release：打 `v<版本号>` 标签，附同一个 APK，说明按 §11.3 写。
7. 两边都复核：Gitee 上 `update.json` 的 `sha256` == 实际 APK；GitHub Release 资源 `sha256` 也 == 同一个值。
8. 真机装上一版 → 冷启动应弹新版本 → 下载安装走通。

### 11.3 Release 说明格式

- 标题：`LilCount <版本号> - <一句话主题>`（与历史 Release 一致）。
- 正文写：改了什么、升级注意事项；末尾附 `文件 / 大小 / SHA-256 / 签名证书指纹 / 包名 / versionCode / versionName`。
- **不写**：本机路径、账号、keystore 口令、内网地址、未公开计划（§10.4）。

### 11.4 失败与回滚

- 只推成功一边 = 未完成发版，必须补齐另一边。
- 发错了包：Gitee 用新提交覆盖 `dl/` 与 `update.json`；GitHub 删除该 Release 资源后重传，**不改写已发布标签的历史提交**（除非用户明确要求）。
- 任何一边发现敏感信息，按 §10.5 先停手、再吊销轮换。
