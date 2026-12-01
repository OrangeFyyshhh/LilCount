# split: <feature> (<YYYY-MM-DD>)

> 触发条件：并行 worker ≥ 2。复制本文件为 `docs/agent/split/YYYYMMDD-<feature>.md` 再填。
> 契约先于代码：协调者填完这 6 行再派发；worker 开工前先复述一遍。

- **W1** pi@`<worktree>`：负责 `<文件/段>`；新增 `<函数签名>`；不碰 `<公共区>`
- **W2** pi@`<worktree>`：负责 `<文件/段>`；新增 `<函数签名>`；不碰 `<公共区>`
- **接缝**：<谁新增哪个 DOM 节点 / 谁导出哪个函数 / 那唯一一处 wiring 由谁写>
- **公共区**（只有协调者改）：`I` 图标表 / `S` 状态 / `save()` / `render*` 调度 / `localStorage` 键 / Manifest / 版本号
- **合并序**：<W1 → W2 → 主分支，`git merge --no-ff`>
- **交回前自测**：`node --check app/assets/app.js`；<本任务特有的验证，e.g. 断网态截图、旧键迁移回归>

## 备注

- 契约变更：发新的 `--type dispatch` 消息并改本文件，**不许口头改**。
- 有 worker 卡住：`--type escalation` 给协调者，不自行扩范围。
