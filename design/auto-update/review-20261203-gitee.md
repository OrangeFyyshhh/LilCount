# 评审：更新源从 OSS 切到 Gitee

**结论：`approve`（0 blocker / 0 major / 0 minor）**

- 评审基线：`main` 工作区干净，`HEAD = 24333ef`。
- 评审对象：`d806094..24333ef`，范围确认为 4 个文件、+37/-22。

## 1. 必查项

| 结论 | 核对点 | 证据 |
|---|---|---|
| 通过 | `UPDATE_JSON_URL` 只保留一处；代码内无残留 OSS / GitHub 硬编码更新地址 | `app/assets/app.js:1765` 是唯一更新检查地址；逐文件 diff 只改该常量与失败态渲染；全量定位后 GitHub 地址仅保留在 spec §8.4 的兜底源示例 `design/auto-update/spec.md:346`，属预期结构示例 |
| 通过 | `updSourceLabel` 覆盖 Gitee / GitHub / OSS / 未知 URL；主按钮不会进入 URL 为空的取值 | `app/assets/app.js:1878-1883` 按 URL 推导；`app/assets/app.js:1809-1811` 要求两个 URL 不能同时为空，`app/assets/app.js:1871-1875` 会互相兜底，`app/assets/app.js:2043` 另有一次空 URL 防御 |
| 通过 | `github.url` 为空串时次按钮不会调用 `beginDownload("")` | `github.url=""` 时 `updSourceUrl(true)` 回落到 `oss.url`；若两源同址则 `secondary.hidden = true`（`app/assets/app.js:1960-1966`）。次按钮点击里也有 `beginDownload` 的空 URL 防御（`app/assets/app.js:2216`、`app/assets/app.js:2043`） |
| 通过 | 离开 failed 态后 `secondary.hidden` 可恢复 | failed 前统一 `secondary.hidden = !upd.info`（`app/assets/app.js:1939`）；failed 分支可改写为隐藏（`app/assets/app.js:1964`）；回到 downloading / verifying / ready / need_permission / available 会重新走这一行，且此时 `upd.info` 存在，按钮恢复显示 |
| 通过 | SHA-256、versionCode 校验、冷启动只查一次、`pending_v2` 逻辑零改动 | 逐文件 diff 确认原生代码、Manifest、index.html、构建脚本未触碰；检查与待装包逻辑仍在 `app/assets/app.js:1976-2039`、`app/assets/app.js:2130-2165`；`updatekeys.js` 通过 |
| 通过 | 文档与代码一致，无「OSS 为主源」残留 | `PROJECT.md:197-204` 写 Gitee 主源、GitHub 兜底；`design/auto-update/spec.md:1`、`design/auto-update/spec.md:333-351` 同步为 Gitee 主源；`oss` / `github` 仅保留为结构字段名与将来 OSS 结构说明 |

## 2. 脱敏复核

- `AGENTS.md` 的三处出口说明、Gitee 凭据类型与泄漏清理条款已同步（`AGENTS.md:152`、`AGENTS.md:160`、`AGENTS.md:198`）。
- §10.6 三条自检在本评审中只命中 `AGENTS.md` 自身示例和本仓库路径示例，未发现真实密钥、令牌、口令或真实用户数据。
- `app/assets/app.js:1765` 的 Gitee owner / 仓库名属于客户端更新接口地址。若该 Gitee 仓库公开（当前真机可直连 `update.json`），公开是可接受的；若以后仓库转私有，这个地址必须按敏感配置处理。

## 3. 自测结果

| 命令（路径脱敏） | 结果 |
|---|---|
| `node --check app/assets/app.js` | PASS，exit 0 |
| `node <toolchain>/jsdomtest/update.js <repo>` | 116 PASS / 0 FAIL，exit 0 |
| `node <toolchain>/jsdomtest/updatekeys.js <repo>` | 20 PASS / 0 FAIL，exit 0 |
| `node <toolchain>/jsdomtest/nativebridge.js <repo>` | 85 PASS / 0 FAIL，exit 0 |
| `git diff d806094..24333ef --stat` | 4 files changed，+37/-22 |

## 4. 真机补充

任务说明中已提供并采信的真机验证：0.38 冷启动弹 0.38.1、应用内下载 100%、系统安装器安装成功、冷启动后 `files/update` 为空且 `pending_v2` 记录清理干净。本次评审未发现需要额外真机反验的代码路径。

