# 评审清单（Codex 新会话 · 硬门禁）

评审是**交付前唯一的闸门**：Codex 没回 `approve`，pi 不许说"完成"，不许让用户装包。

---

## 1. 谁评、评什么

| 项 | 规则 |
|---|---|
| 谁 | **Codex 新会话**（`--chat new` / `worker-start --agent codex`），不是做设计的那个会话 |
| 为什么新会话 | 设计会话看过自己想要的稿，会替实现找理由；新会话只对 spec 与代码负责 |
| 评什么 | **合并后的主分支**，不是 worker 分支 |
| 权限 | 只读。发现要改的地方写进结论，不自己动手 |
| 输入 | `design/<feature>/spec.md`、`shots/`、主分支 diff、pi 的自测输出 |
| 输出 | `design/<feature>/review-YYYYMMDD.md` + 一条 `--type status` 消息 |
| 结论 | 只能是 `approve` 或 `changes-required`（后者逐条编号 + 严重级别） |

严重级别：`blocker`（不许交付）/ `major`（本版必须修）/ `minor`（可记入待办）/ `nit`（可忽略）。

---

## 2. 清单

### A. 对照 spec
- [ ] spec 第 7 节每条验收标准逐条打勾，附证据（截图/代码位置）
- [ ] 结构、命名与 spec 第 2 节一致；不一致处是否在消息里报备过
- [ ] 文案与 spec 第 4 节逐字一致（含标点、数字格式）
- [ ] 动效时长与曲线上限合规（160–320ms，弹簧曲线）

### B. 视觉与主题
- [ ] 深色 + 浅色都验过；手动切换与跟随系统结果一致
- [ ] 没有新增色值/字体/依赖（或 spec 里有"新增 token"节且用户同意）
- [ ] 圆角（卡片 22 / 内块 16）、间距、字阶与既有页面同源
- [ ] 语义色未误用：收入绿、亏损粉、存钱青、强调蓝
- [ ] 系统状态栏 / 导航栏配色随主题（`Native.setScheme`）

### C. 状态覆盖
- [ ] 空态（零数据）不是"看起来坏了"
- [ ] 断网 / 接口失败 / 超时：有降级文案与缓存兜底（基金估值走这条）
- [ ] 超长文案、超大金额、负数、四舍五入边界
- [ ] 日期边界：未来月禁用、跨天切换、月末 31 号
- [ ] 弹层与返回键：`window.__back()` 语义仍为「关弹层 → 回账本 → 退出」

### D. 数据与迁移
- [ ] `localStorage` 键仍是 `lilcount.*`；新字段有默认值，旧数据能读
- [ ] `migrateKey()` 仍在（`strangeluv.*` → `lilcount.*`），旧键未被删除
- [ ] 导出/导入的 JSON 结构变了就要同时改两边，且老备份能导入
- [ ] `S` / `save()` 的改动没引入写放大（每键一次写、不写脏值）

### E. 代码卫生（本项目高发区）
- [ ] **重复段两处同改**：持仓 / 外观 / 分享卡在 `app.js` 各存在两份
- [ ] 删掉的 UI 元素没有残留 `$("id").innerHTML` 之类引用（0.16 白屏事故）
- [ ] 新增图标进 `I` 映射表，没有散落的 SVG 字符串
- [ ] 没有 `console.log`、没有注释掉的死代码、没有 `debugger`
- [ ] 无框架依赖，无构建步骤，`node --check app.js` 通过

### I. 简洁性与改动边界（`docs/agent/coding-standard.md` 第 3 / 4 / 5 条）

> 这一节的存在理由：0.39 的同一处改动连续打回 3 次，每次都是「缺陷修好了，但方案比问题本身复杂」。
> 判据全部可执行，不靠感觉。

- [ ] `git diff --numstat <base> -- <file>` 的新增行不超派单写的上限；超了有逐项解释
- [ ] `git diff` 只碰派单点名的函数/段落；注释、空白、无关函数零改动
- [ ] 没有为「以后可能需要」预留的钩子、开关、参数
- [ ] 状态变量数量说得清：每个新增状态变量都能回答「不加它会怎样」
- [ ] 逻辑上可自愈的问题没有写成「检测 + 修复」机制（例：`pointerdown` 覆盖写 vs 看门狗）
- [ ] 热路径（`pointermove` / `scroll` / `render*`）没有新增能挪走的工作
- [ ] 交回贴了验收命令的**原始输出**，不是「已通过」
- [ ] **写入式验证**：新增断言在修复前的代码上会变红（有 redness 证据）
- [ ] 正常路径回归跑过：长按、连点、慢拖这类「用户日常动作」，不只跑缺陷用例

### F. 构建与版本
- [ ] `AndroidManifest.xml` 的 `versionCode` / `versionName` 已按用户同意的方式递增
- [ ] 新增 `res/` 资源后 `aapt package -m -J out/gen` 能生成 `R.java`（否则 javac 报 `package R does not exist`）
- [ ] `build.ps1 -Version <ver>` 能跑通，产物在 `out/`（唯一构建入口；`build.sh` / `dl/` 不验证）
- [ ] `shortcuts.xml` 的 `targetPackage` / `targetClass` 与 `package` 一致

### G. 流程合规
- [ ] 交接走了 orchestration（有消息留痕），没有私下口头共识
- [ ] 并行的任务有 `docs/agent/split/YYYYMMDD-*.md` 且接缝与实现一致
- [ ] worker 没有做 git 写操作；合并由协调者完成
- [ ] **没有使用 subagent**（任何形式）
- [ ] `PROJECT.md` 版本轨迹与坑点已更新（若本版有新增）

### H. 脱敏（AGENTS.md §10）
- [ ] 跑过 §10.6 的三条 `git grep`，输出为空或只剩占位符
- [ ] 本版新增的文档 / 评审 / 消息正文里没有本机绝对路径、用户名、设备序列号
- [ ] 没有新增密钥文件（`*.keystore` / `*.jks` / `.env` / `secrets*`）；`git status` 无此类未跟踪文件
- [ ] 构建 / 测试日志贴进文档前，`KEYSTORE <path>` 一类行已替换为 `<toolchain>`
- [ ] 截图不含通知栏、账号名、真实账单或 Key
- [ ] 若本版涉及推送，确认只推源码到 GitHub，OSS 只传 APK 与 `update.json`

---

## 3. 结论模板

`design/<feature>/review-YYYYMMDD.md`：

```md
# review: fund-cache · 2026-11-07 · $REVIEWER(Codex 新会话)

结论：changes-required

## 打回项
1. [blocker] 断网时 `renderFund()` 抛异常，整块白屏 —— app.js:1832
   证据：shots/ 缺断网态；spec §6 要求「离线 · 时间」角标
2. [major] 主色用了 #0B85FF，与 token --blue #0A84FF 不一致 —— index.html:240
3. [minor] 空态文案与 spec §4 不同（"还没有持仓" vs "暂无持仓"）

## 通过项
- A/B/C/D 全过；E 中重复段两处已同改

## 给 pi 的建议
先修 1、2；3 一并改。改完只需重跑 `node --check` + 断网态截图。
```

消息体（发回协调者/pi）：

```powershell
& $ORCA orchestration send --subject "S3 评审: changes-required (1 blocker, 1 major)" `
  --type status --body-file .orca-outbox/t-001/04-review.md `
  --report-path design/fund/review-20261107.md --json
```

---

## 4. 修复规则（pi 侧）

- 每条 `blocker` / `major` 必须修，或在回执里写明"不修 + 理由 + 风险"，等用户裁决。**不许静默跳过。**
- `minor` / `nit` 可以进 `PROJECT.md §11` 待办，但要在回执里列出。
- 改完只重跑受影响的验证，不重跑全套（除非改的是公共区）。
- 修完回到 S3：**同一条评审线继续**还是**再开新会话**？改动只涉及上一条结论的条目 → 原会话继续；改动波及公共区或新增文件 → 新会话重评。

---

## 5. 反例

| 反例 | 后果 |
|---|---|
| 设计会话顺手评了实现 | 自己的稿怎么都对，问题留到用户手上 |
| 评审只看 diff 不看 spec | 实现与设计悄悄漂移，谁都没错 |
| 结论写"整体没问题，建议优化一下性能" | 无法判定 → 等于没评 |
| pi 一条条解释"其实这样更好"再驳回 blocker | 评审失效；异议走 `escalation` 给用户，不跟评审吵 |
| 评审直接改代码 | 审计线断了，谁改的说不清 |
