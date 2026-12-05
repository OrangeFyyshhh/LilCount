# review: tab-wheel M1R-4 / M1R-5（0.39.1）· 2026-12-05 · r7 · $REVIEWER(Codex 新会话)

结论：approve

评审对象：`main` @ `e1b8353`（merge of `b4adea9`，基线 `2c62a7b`），只读。
合同：`design/tab-wheel/spec-gooey-c-addendum-20261205.md`（下称增补 spec）；父 spec `spec.md` / `spec-gooey-c.md` §3.1 / §5 未被触碰。
来源缺陷：`review-gooey-c-20261205-r6.md` §7 的 M1R-4 / M1R-5。
改动面：`app/assets/app.js` +9/−6（4 个 hunk，全部落在增补 spec §8 点名的位置），`PROJECT.md` +6/−4，`node --check` exit 0，`git diff --check` exit 0。

---

## 1. 回答派单的 7 个问题

### Q1 增补 spec §7.1–7.9 每条是否成立 —— 全部成立（证据为本人复跑，非转述）

| # | 判定 | 证据（`main @ e1b8353` 的 `app.js`，blob `83c5b7e`，与主工作区文件哈希一致） |
|---|---|---|
| 7.1 | ✅ | worker 探针 7.1a–c PASS：`p-fund` / `wheel ready` / 胶囊 2.000。另冷启动变体 7.1r PASS（见 §7.9） |
| 7.2 | ✅ | 7.2a–d PASS：`wheel ready dragging`、pos 1.556→1.111→0.667→0.222、落位 `p-ledger`、胶囊 0 |
| 7.3 | ✅ | 7.3 PASS：第二指抬后 120ms `ac=0` |
| 7.4 | ✅ | 7.4a–c PASS：`ac=0`、`tones=0`、`wheel ready dragging` |
| 7.5 | ✅ | 7.5a 12/12、7.5b `.settling` 12/12、7.5c 首击静音 `0,1,1,…`、7.5d 拖动矩阵 24/24 |
| 7.6 | ✅ | 五条复位路径（`__back` / `__openLedger` / `pointercancel` / 纵向 abandon / `lostpointercapture`）全部 PASS，读数与旧代码逐字相同 |
| 7.7 | ✅ | 7.7a–c PASS：同 id up 后 `wheel ready`、预热恢复 `ac=1`、下一次点按 `p-me tones=1` |
| 7.8 | ✅ | `git diff --numstat`：`9 6 app/assets/app.js`；hunk 只在 `:104`（注释）、`:527`（`pointerdown`）、`:605`、`:612`（两个 host listener）。`endDrag` / `cancelDrag` / `armDragWindow` / `tone` 零改动 |
| 7.9 | ✅ | 同一探针跑 `2c62a7b`：17/26，9 条变红（7.2a–d、7.1r-a/c、7.3、7.4a/b）。见 §3 |
| 7.10 | — | 真机项，环境阻塞未验（与 r6 §8 同） |

worker 探针复跑命令：`node wheel-m1r4-5.js <repo>/app/assets/app.js` → `26/26 PASS, 0 FAIL`；`node wheel-m1r4-5.js app-base.js` → `17/26 PASS, 9 FAIL`。本人复跑结果与 `02-selftest.md` 逐行一致。

### Q2 §3.1「重建收尾复用既有逻辑」是否成立 —— 成立（三条都读代码 + 探针验证）

| 条目 | 代码阅读（`e1b8353`） | 探针证据 |
|---|---|---|
| `armDragWindow` 先移除再重挂 | `:374-382`：函数第一行 `offDragWindow()`，然后新建 `dragWinUp/Cancel` 并 `addEventListener`；`offDragWindow` 用保存的引用 `removeEventListener` 后置 null。旧会话的兜底在重建时被摘掉，重挂的新闭包按新 `drag.id` 过滤 | A1–A4：旧会话 id=1 → 新 down id=2 重建 → id=2 拖动 → 旧 id=1 的 up 派到 `window`，新会话仍在拖动（A2）；新 id=2 的 up 派到 `window`（鼠标带外松手路径）正常结束（A3）；之后点按正常（A4） |
| `endDrag` 的 id 早退 | `:576`：`if (!drag \|\| drag.id !== e.pointerId) return;` 在任何副作用之前 | B1–B3：旧 id=11 的 up 补送（派到 host）后新会话仍 `dragging`，新指针继续拖 pos 0.889→1.333。旧代码上 B1–B3 全红 |
| `resetDeform()` 清 `dragging` 类 | `:366` 的 `resetDeform()` 只清 `blobW/blobSy/blobSk`，**不清类**；清类的是 `endDrag :588` 的 `releaseMoveClasses()`（点击路径）与 `land()`。`pointerdown` 的 `resetDeform()+place()` 只把胶囊几何归零 | C1–C3：旧会话停在 `dragging`（C1），新 down（id 不同）**同步**读数 `dragging` 仍在（C2 读数），新会话 up 后 `wheel ready`（C3）。旧代码上 C3 红（停在 `wheel ready dragging`，页面不动） |

> 对 spec 措辞的一处修正（不影响结论）：§3.1 第三条写「新 down 的 `resetDeform()` + `place()` 会把它清掉」——实测**新 down 那一刻 `dragging` 类还在**，要等新会话落位（`endDrag` 的点击分支或 `land()`）才清。多出的时长 = 一次点按的落位时间（≤ 320ms），期间 `dragging` 的 CSS 效果是「文字色不跳」，视觉上无害。记 nit（§2 n2）。

### Q3 §3.3 五步顺序是否逐字实现、`orphaned` 判定是否正确 —— 是

`pointerup`（`:604-609`）与 `pointercancel`（`:611-616`）各自逐字对应：
```
var own = heldPtr !== null && e.pointerId === heldPtr;   (1)
var orphaned = !drag && own;                               (2)
if (own) heldPtr = null;                                   (3)
if (orphaned) warmNext();                                  (4)
endDrag(e, …)                                              (5)
```
`orphaned` 只在「`drag` 已空（被抢页）且 `own`（主指自己抬）」为真。探针（冷 context，使预热可观测）：
- D1a：抢页后主指仍按住 → `ac=0`（`cancelDrag` 的 `warmNext` 被 `heldPtr` 挡住）
- D1b：第二指 up 后 150ms → `ac=0`（旧代码此处 `ac=1` 红：第二指清了 `heldPtr`）
- D1c/d：主指 up → `ac=1`，且 `log=ac(D1)` 唯一一次
- D2a/b：主指按住中第二指 cancel → 主指跨格 `ac=0`，会话仍 `dragging`

### Q4 回归 —— 无

7.5（12 次点按 + 24 次拖动矩阵）、7.6（五条复位路径）在新旧代码上读数逐字相同。
5 秒长拖动（本人探针 E1–E4，worker 探针未覆盖）：25 × 200ms 来回移动，期间 `dragging` 持续、`ac=0`；抬手落位 `p-me cap=3.000`（查询→我的，左移一格，就近落位正确）；之后点按正常。旧代码同一条也 PASS（该路径未被本次改动触及，属回归护栏）。

### Q5 简洁性（清单 I）—— 通过

- 新增 9 行（上限 60）；改动只落在点名的 3 个 listener + 1 处注释。
- 无新增状态变量（`own` / `orphaned` 是 listener 内的局部量，`orphaned` 原已存在）；无定时器；无「检测 + 修复」机制（`pointerdown` 的 id 判定是覆盖写，不是看门狗）。
- 热路径 `pointermove` 零改动；`pointerdown` 多一次 `drag.id` 比较；`pointerup/cancel` 多一次 id 比较——都是 O(1)、不在帧内循环。
- 写入式验证有 redness 证据：旧代码 9 红（worker 探针）+ 8 红（本人探针 A1/A2/B1–B3/C3/D1b）。
- 正常路径回归（连点、慢拖、长拖）已跑。

### Q6 `PROJECT.md` 表述 —— 准确

`PROJECT.md:241-248`：标题句改为「0.39.1 已修（代价不是「多静音一次」）」；M1R-4 写明「`drag` 残留 → 旧 `pointerdown` 的 `if (drag) return` 让新序列无法覆盖 → 整条底部导航失效」；M1R-5 写明「第二根手指抬起会清掉主指的 `heldPtr` → 主指按住时跨格音在窗口内构造 `AudioContext`」；修法写明「只补 pointerId 判定、不新增状态变量」。旧句「两处都只需改 pointerId 判定」保留为「修法是两处都只补 pointerId 判定」，与代码一致。全文不再出现「代价只是多静音一次」（`git grep` 只剩 `:241` 的否定引用）。

一处精度问题见 §2 n3（「已修」与 Manifest 仍是 0.39 的关系）。

### Q7 脱敏（清单 H）—— 通过

对 `e1b8353` 跑 `AGENTS.md` §10.6 三条（`:!out :!dl`）：

```
$ git grep -n -I -E '([A-Za-z]:[\\/][^\\/]|/Users/|/home/[A-Za-z])' e1b8353 -- . ':!out' ':!dl'
e1b8353:AGENTS.md:172:| 本机指纹 | 绝对路径（`D:\RuoYi\…`、`C:\Users\<name>\…`、`/home/<name>/…`）…
e1b8353:AGENTS.md:215:git grep -n -I -E '([A-Za-z]:[\\/][^\\/]|/Users/|/home/[A-Za-z])' -- . ':!out' ':!dl'

$ git grep -n -I -E '(sk-[A-Za-z0-9_-]{16,}|sk-ant-|…|xox[baprs]-)' e1b8353 -- . ':!out' ':!dl'
e1b8353:AGENTS.md:170:| 代码托管凭据 | GitHub PAT（`ghp_…` / `github_pat_…`）…
e1b8353:AGENTS.md:217:git grep -n -I -E '(sk-[A-Za-z0-9_-]{16,}|…' -- . ':!out' ':!dl'

$ git grep -n -I -E '(api[_-]?key|secret|token|passw(or)?d|口令|密钥)\s*[:=]\s*[\x22\x27][^<\x22\x27]{8,}' e1b8353 -- . ':!out' ':!dl'
（无输出）
```
前两条各 2 行命中全部是 `AGENTS.md` 自身的规则说明与命令原文（`D:\RuoYi\…` 是 §10.2 允许的占位写法），基线已有，非本次引入；第三条空。
对 `git diff 2c62a7b e1b8353` 的新增行再筛一遍（盘符路径 / `sk-` / `LTAI` / `AKIA` / `ghp_` / `/Users/` / `/home/`）：无输出。
`git status` 无 `*.keystore` / `.env` / `secrets*` 未跟踪文件。评审文件本身不含绝对路径、用户名、设备序列号。

---

## 2. 观察项（不阻塞，无需在本版处理）

1. [minor] 增补 spec §9「假设」第二条的理由句「真机单指复用同 id 的情况走 §6 第一行，`drag` 已被新 down 覆盖所以不卡」与代码矛盾：同 id 的 down 被 `app.js:527` 早退，`drag` **不会**被覆盖。实际不卡的真实机制是：下一次正常手势的 up 走到 `endDrag`，`drag.id` 匹配 → 收尾 + `heldPtr = null`（`:579`）。探针 F1 验证行为（同 id 重复 down 被忽略 → 同 id up 结束会话 → 下一次点按正常），只是 spec 把「为什么」写错了。属 spec 文档表述，代码行为正确，建议下次动 spec 时顺手改一句。
2. [nit] 增补 spec §3.1 第三条「新 down 的 `resetDeform()` + `place()` 会把它（`dragging` 类）清掉」——实测新 down 那一刻类还在（C2 读数 `wheel ready dragging`），要到新会话落位才清（C3）。`resetDeform()` 本身只清几何变量。时长 ≤ 一次落位（320ms），视觉无害。
3. [nit] 增补 spec §3.3 表格第 4 行与 §6 第一行把 `heldPtr` 残留的后果写成「预热一直被挡 / 直到同 id 的事件到来」——偏悲观。实测（边角探针 G1）：吞 up(id=71) → 新会话(id=72)被抢页 → 72 抬起时 `own=false` 不清；但**下一次正常点按的 `endDrag :579` 会无条件清 `heldPtr`**，随后 `land()` 预热成功，读数 `tones=0,1,1`（只多静音一次，不是永久静音）。行为比 spec 声称的好，不需要修。
4. [nit] `PROJECT.md:241`「0.39.1 已修」——`e1b8353` 的 `AndroidManifest.xml` 仍是 `versionCode=40 / versionName=0.39`，0.39.1 尚未出包，「已修」指代码层。按 §11.2 顺序发版时自然对齐，发版后若收尾记录再改一版可写成「已修（待出包）」。
5. r6 的 m1（`warmNext()` 注释 `:113-114` 只覆盖 1/4 调用点）仍未修——增补 spec §9 明确「不修、另派」，不计入本次；提醒别丢。

---

## 3. 写入式验证（redness）

| 探针 | 新代码 `e1b8353` | 旧代码 `2c62a7b` |
|---|---|---|
| worker `wheel-m1r4-5.js`（26 条） | 26/26 PASS | 17/26，9 红：7.2a-d、7.1r-a/c、7.3、7.4a/b |
| 本人 `r7-probe.js`（21 条：A 重建/兜底、B id 早退、C dragging 清理、D orphaned、E 5 秒长拖、F 同 id） | 21/21 PASS | 13/21，8 红：A1/A2、B1–B3、C3、D1b |
| 本人 `r7-edge.js`（读数型，G1 heldPtr 残留链、G2 正常落位） | `ac=1`，后续 `tones=0,1,1` | — |

7.5 / 7.6 / 7.7 / E / F 在新旧代码上结果相同（回归护栏，不是区分性断言），真正承重的区分性断言是 7.1r、7.2、7.3、7.4 与本人的 A/B/C/D1b。

---

## 4. 清单逐项

- A 对照 spec：7.1–7.9 逐条打勾（§1）；结构/命名与 §2 一致；无文案；无动效变化。
- B 视觉与主题：无视觉变化（spec §5），无新增 token。
- C 状态覆盖：多指 / 吞 up / 抢页 / 长拖 / 纵向 abandon / `lostpointercapture` 均覆盖。
- D 数据与迁移：未触碰 `S` / `save()` / `localStorage`。
- E 代码卫生：无 `console.log` / `debugger` / 死代码；`node --check` exit 0；无重复段（`mountTabWheel` 只此一份）。
- I 简洁性：见 Q5。
- F 构建与版本：未改 Manifest（符合 spec §0.3，版本号待用户同意）；未构建（评审只读，未接触签名材料）。
- G 流程合规：dispatch / 自测 / merge_ready 留痕在 `.orca-outbox/t-0391/`；单 worker 串行，无需 split 文档；合并由协调者完成；本评审未用 subagent。
- H 脱敏：见 Q7。

---

## 5. 给 pi / 协调者的话

- 代码无需再改。下一步按 `AGENTS.md` §11.2：征得用户同意改 `versionCode` / `versionName` → `build.ps1` → 真机跑 §7.10（按住拖动中系统吞一次 up → 抬手 → 再点/再拖应立即恢复）→ 双发。
- 真机复验时顺手看一眼 §2 n3 的链（吞 up 后紧接着被抢页）是否也只多静音一次。
- spec 的三处措辞（n1–n3）与 `warmNext()` 注释（n5）可合成一张小单另派，不随 0.39.1。