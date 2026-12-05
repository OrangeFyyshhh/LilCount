# spec 增补 · 胶囊导航手势状态的收尾（M1R-4 / M1R-5）

> 本文件是 `design/tab-wheel/spec.md` 与 `design/tab-wheel/spec-gooey-c.md` 的**增量补丁**，只收紧两处
> 「手势状态谁来清、什么时候清」的边界；其余契约（§0 硬约束、§3.1 的 320ms 硬线、§5 交互契约）全部不变。
> 来源：`design/tab-wheel/review-gooey-c-20261205-r6.md` 的两个 major。0.39 已带病发布，本次修复随 0.39.1 出包。

---

## 0. 硬约束

1. **不加状态变量、不加定时器、不加「检测 + 修复」机制**：两处都只补 `pointerId` 判定（`coding-standard.md` §3）。
2. **不碰点名以外的代码**：改动只落在 `mountTabWheel()` 的 `pointerdown` / `pointerup` / `pointercancel` 三个 listener
   与 `heldPtr` 定义处的注释；不动 `endDrag()`、`cancelDrag()`、`armDragWindow()`、`tone()`、任何视觉 / 文案 / token。
3. **不改版本号**（`AGENTS.md` §2.5）：0.39.1 的 `versionCode` / `versionName` 由协调者拿到用户同意后改。
4. **视觉零变化**：本补丁无截图，shots 沿用 `design/tab-wheel/shots/`。
5. **0.39.1 与 0.39 同包名、同签名**，走 §11 双发；Gitee 侧覆盖 `dl/` 与 `update.json`，GitHub 侧新发 `v0.39.1`，不改写 `v0.39`。

## 1. 入口与页面

底部导航（`tab-wheel`），四个 tab 全部受影响；与页面内容无关。触发前提都是「一次没有配对
`pointerup` 的 `pointerdown`」（系统吞事件 / 多指）。

## 2. 结构

无 DOM 变化。涉及的状态只有两个既有变量：

| 变量 | 既有含义 | 本次补充的含义 |
|---|---|---|
| `drag` | 当前进行中的拖动会话，`drag.id` 是它的主指 | **一个 pointerId 同时只能属于一个会话**；不同 id 的新 down 视为上一会话已被系统结束，直接重建 |
| `heldPtr` | 物理按在屏上的**主指** id；非空期间 `warmAudio()` / `tone()` 不构造 `AudioContext` | 只能被**它自己那根手指**的 up / cancel / `endDrag` 清掉；第二根手指无权清 |

## 3. 交互与状态

### 3.1 `pointerdown`：残留 `drag` 不得吞掉新手势（M1R-4）

| 条件 | 旧行为 | 新行为 |
|---|---|---|
| `drag` 为空 | 建新会话 | 不变 |
| `drag.id === e.pointerId`（同一指针重复 down，异常序列） | 忽略 | **忽略**（不变） |
| `drag.id !== e.pointerId`（上一会话的 up 被系统吞掉） | **忽略 → 导航永久卡死** | **按新 down 正常重建会话**：`stopSettle()` / `resetDeform()` / `place()` 照旧，`drag` 整体覆盖 |

重建时的收尾（全部复用既有逻辑，不新写）：
- `armDragWindow()` 对同一对 window listener **先移除再重挂**（既有实现已如此），旧会话的鼠标兜底自然失效。
- 若旧会话已 `captured`，host 仍持有旧指针的捕获，其 up 补送时 `endDrag` 因 id 不匹配直接返回；`heldPtr` 由 §3.3 的 host listener 清掉，不需要额外释放。
- 旧会话若已进入 `dragging` 类：新 down 不清它，要到**新会话落位**（`endDrag` 的点击分支或 `land()`）才清，
  多出的时长 = 一次落位（≤ 320ms），期间只是「文字色不跳」，视觉无害；不另加代码。（r7 实测修正）

**接受的行为**：系统吞 up 之后用户看到的第一下可能仍没切页（点击在 `stopSettle` / 重建后由 `endDrag` 正常落位，
但若旧会话 `active` 已为真且 `pos` 残留，落位结果以残留 `pos` 为准）。这属「吞事件后的一次手势可能不理想」，
与派单口径一致，不另修；硬要求只有一条：**之后每一次新手势都能正常响应**。

### 3.2 `pointermove` / `endDrag` / `lostpointercapture`

不变。它们本来就有 `drag.id !== e.pointerId` 的早退，旧指针的残余事件在重建后被自然忽略。

### 3.3 `pointerup` / `pointercancel`：只清自己的 `heldPtr`（M1R-5）

两个 host listener 都按下面顺序执行：

1. `own = (heldPtr !== null && e.pointerId === heldPtr)`。
2. `orphaned = !drag && own` —— 只有「抢页取消了拖动、手指随后抬起」且**是主指自己抬起**才补预热。
3. `if (own) heldPtr = null;`
4. `if (orphaned) warmNext();`
5. `endDrag(e, cancelled)` 照旧调用（非当前指针由 `endDrag` 内部早退，语义不变）。

| 场景 | 期望 |
|---|---|
| 主指 up，`drag` 非空 | `heldPtr` 清空，`endDrag` 正常落位 |
| 主指 up，`drag` 已被抢页清空 | `heldPtr` 清空，补一次预热（M1R-3 语义不变） |
| 第二根手指 up / cancel，主指仍按住 | `heldPtr` **保留**，不预热；主指的 `tone()` 仍因 `heldPtr !== null` 不构造 |
| 第二根手指 up，主指的 up 被系统吞掉、`heldPtr` 残留旧 id | `heldPtr` 保留（不是它的）。但下一次**正常手势**的 up 走到 `endDrag` 时会无条件清 `heldPtr`，随后 `land()` 预热恢复；代价是**多静音一次**，不是永久静音（r7 实测修正，与旧注释的真实适用范围一致） |

### 3.4 `heldPtr` 定义处注释（同步改）

`app.js` `heldPtr` 声明上方的块注释，原句「up 被系统吞掉也无妨：下一次 pointerup 会清掉，代价只是多静音一次」
描述的是旧行为且轻描淡写，替换为下面两句（其余三行不动）：

```
   系统吞掉 up 时 drag 会残留，下一次 pointerdown 按 id 判定后重建会话，heldPtr 由同 id 的 up 清；
   第二根手指的 up 不清它（M1R-4 / M1R-5）。 */
```

## 4. 文案

无用户可见文案变化。

## 5. 视觉

无视觉变化；不新增 token。

## 6. 空态 / 异常 / 边缘

| 边缘 | 行为 / 取舍 |
|---|---|
| 主指 up 被系统吞掉后 `heldPtr` 残留 | 真实触摸的 pointerId 在 Chrome 里按「按下的手指序号」循环复用，下一次单指按下很可能**同 id**。此时新 down 被 §3.1 的同 id 早退忽略（不重建），`heldPtr` 也不覆盖；要到下一次 up 走 `endDrag`（id 匹配）才收尾并清 `heldPtr`，随后预热恢复。期间多静音一次，这正是旧注释那句话的真实适用范围——**只对 `heldPtr` 成立，对 `drag` 不成立**（`drag` 残留时若新 down 是不同 id，必须靠 §3.1 的重建才能解锁） |
| 重建时旧会话 `abandon=true`（纵向滚动） | 旧会话未捕获，其 up 不到 host；`heldPtr` 仍是旧 id，新 down 若 id 不同则不覆盖 → 本次手势内不构造 AC（偏安全侧，可接受） |
| 鼠标在 host 外松手 | `armDragWindow` 的 window 兜底按 `drag.id` 过滤；会话重建后旧 id 的 up 不再匹配，与新会话互不干扰 |
| 重建瞬间正在吸附 | `stopSettle()` 照旧打断（既有行为） |
| 抢页（`__back` / `switchTab`）与 M1R-4 同帧 | `cancelDrag()` 不变；重建后的新会话照常可被下一次抢页取消 |
| `heldPtr` 残留且用户此后只用键盘 | 键盘 `silent` 不发声也不需要 context；无影响 |

## 7. 验收标准

全部可用 jsdom 派发 PointerEvent 判真假；`node --check app/assets/app.js` 必须 exit 0。

| # | 步骤 | 期望 |
|---|---|---|
| 7.1 | 冷启动点「查询」；在「我的」派 `pointerdown`(id=22) **不派 up**；在「查询」派 `pointerdown`+`pointerup`(id=23) | `page` 切到 `p-fund`，`cls` 不含 `dragging`，胶囊在「查询」 |
| 7.2 | 承 7.1，拖动 (id=24, 4 步 × 40px) | 胶囊跟手，落位切页 |
| 7.3 | 冷启动点「查询」落位 → 按住「统计」(id=1) → 第二指 (id=2, `isPrimary=false`) 按下并抬起 → 等 120ms | `ac === 0` |
| 7.4 | 冷启动冷拖 (id=1) 跨一格 → 第二指 down+up → 等 120ms → 主指再跨一格 | `ctx === 0`、`tones === 0`、`cls` 仍含 `dragging` |
| 7.5 | 单指正常点按 12 次 / 拖动矩阵 24 次 | 与 r6 基线一致：切页、落位音、`.settling` 均正常 |
| 7.6 | 抢页五条复位路径（返回键 / `switchTab` / 冷启动 / 纵向 abandon / `lostpointercapture`） | 与 r6 基线一致 |
| 7.7 | 吞 up 后**同一 id** 再 down/up（模拟真机 pointerId 复用） | `heldPtr` 被清，下一次预热 / 落位音恢复，不出现「永久静音」 |
| 7.8 | `git diff --numstat` | 新增行 ≤ 60，改动只落在 `app/assets/app.js` 上述位置 |
| 7.9 | 旧代码跑 7.1 / 7.3 / 7.4 | **变红**（写入式验证：断言在旧代码上不通过才算有效） |
| 7.10 | 真机：按住拖动中系统吞一次 up（通知栏下拉 / 来电）→ 抬手 → 再点 / 再拖 | 导航立即恢复响应，无需返回或重进 |

## 8. 影响面

| 文件 | 位置 | 改动 |
|---|---|---|
| `app/assets/app.js` | `heldPtr` 声明上方块注释（约 `:100-104`） | 注释改写（§3.4） |
| `app/assets/app.js` | `mountTabWheel()` 的 `pointerdown`（约 `:526`） | `if (drag && drag.id === e.pointerId) return;` |
| `app/assets/app.js` | `pointerup` / `pointercancel` 两个 host listener（约 `:603-613`） | 按 §3.3 的五步顺序重写，各自 ≤ 6 行 |
| `PROJECT.md` | §10 踩坑 / 0.39 收尾遗留 | 修复后由 pi 改掉「代价只是多静音一次」的旧说法，记录 M1R-4 / M1R-5 的真实代价（§7.1–7.2 的导航卡死 / §7.3–7.4 的窗口内构造） |

- 不动 `index.html`、不动 `S` / `save()` / `localStorage`、不动 Manifest 与版本号。
- 接缝：无跨文件接缝；单 worker 串行即可（`app.js` 内改动必须串行，`AGENTS.md` §4）。
- 发版：修完 → S3 评审 → 用户同意后改版本号 → `build.ps1` → §11 双发。

---

## 9. 给 pi 的派单要点

- **假设**：系统吞 up 后，下一次 `pointerdown` 的 `e.pointerId` 与残留 `drag.id` 不同（jsdom 与 CDP 实测如此；真机单指复用同 id 的情况走 §6 第一行：新 down 被同 id 早退忽略，靠下一次 up 经 `endDrag` 收尾，所以不卡——`drag` **不会**被覆盖，r7 实测修正）；鼠标场景吞 up 时 `armDragWindow` 的 window 兜底通常已兜住，残留主要发生在触摸。
- **改动上限**：新增 ≤ 60 行，实际预期 ≤ 20。
- **未决问题**：无。
- **验收**：§7 全部，原始输出贴回执；`node --check` exit 0。
- **不修的东西**：`warmNext()` 注释 m1（r6 记 minor；不在本单范围，另派）。
