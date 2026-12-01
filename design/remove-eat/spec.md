# remove-eat · 去掉「吃什么」页面

> 阶段：S1 设计（Codex） · 版本：0.35 基线 · 2026-11-30
> 目标：移除「吃什么」功能，App 只保留 账本 / 统计 / 查询 / 我的 四个 tab。

---

## 0. 硬约束

1. 基准视口 390×844；360 宽与刘海屏下 4 个 tab 等宽、无挤压。
2. 深浅色双份：删除后四个页面在深/浅色下都与当前一致。
3. 不新增色值、字体、图标、依赖、CSS 框架、构建步骤。
4. 不移除 `#confetti` 之外被其他功能复用的 DOM/CSS。
5. 不改变 `S.ledger`、`save()`、`localStorage` 键、`migrateKey()`、Manifest、版本号、包名。
6. 旧备份（含 `foods` / `picks` / `lastPick`）导入必须成功，多余字段静默忽略。

---

## 1. 入口与页面

- 底部 tab 从 5 个变为 4 个：`账本` → `统计` → `查询` → `我的`，顺序、图标、间距不变。
- 默认进入 `账本`；`window.__openLedger()`、桌面快捷方式 `open=ledger` 行为不变。
- `window.__back()` 语义不变：关弹层 → 回账本 → 退出。
- 不新增页面、占位页、空 tab。

---

## 2. 结构

删除：

```
section#p-eat.page                        // 整段
button.tab[data-tab="eat"]                // 底部 tab
#sheet* 中仅「吃什么」使用的节点（如 #result 弹层若只属于摇奖则删）
#confetti                                 // 若仅 roll() 使用则删
```

保留且不得改 id/class：

```
#p-ledger #p-stats #p-fund #p-me
#tabbar button[data-tab="ledger|stats|fund|me"]
#sheetLedger #sheetRecord #sheetMonth #sheetYear #sheetData ...
```

`pages` 对象变为：

```js
var pages = { ledger: $("p-ledger"), stats: $("p-stats"), fund: $("p-fund"), me: $("p-me") };
```

---

## 3. 交互与状态

- `switchTab(name)` 只接受 `ledger | stats | fund | me`；`eat` 不再存在。
- 底部 tab 点击、`resetView()`、`__back()`、`__openLedger()` 行为与现在一致。
- 导入备份：`obj.foods` / `obj.picks` / `obj.lastPick` 直接忽略；`S` 不再保留这三个字段。
- 清空数据：只清 `S.ledger` 与 `S.prefs` 中的既有字段；不再提示「候选」。
- 删除后不得出现任何 `$("foodList")` / `$("wheelStrip")` / `$("rollBtn")` 等空引用。

---

## 4. 文案

- 底部 tab：`账本`、`统计`、`查询`、`我的`（不变）。
- 「我的」底部版本行：`LilCount 0.35 · 记账 & 吃什么` → `LilCount 0.35 · 记账`。
- 清空确认：`清空所有账目和候选？这个操作没法撤销。` → `清空所有账目？这个操作没法撤销。`
- 「我的」设置项副标题（原指向已删除的摇奖/滚轮）：
  - 声音：`按键、摇奖、记账的提示音` → `按键、记账的提示音`
  - 震动：`滚轮和按键的触感反馈` → `按键的触感反馈`
- 不新增文案；不保留「吃什么」相关提示。

---

## 5. 视觉

- 只引用既有 token，不新增色值/圆角/字体。
- 4 个 tab 仍用 `.tab{flex:1}` 等分；图标沿用现有内联 SVG。
- 删除「吃什么」后页面底部留白保持不变；不因少一个 tab 改变 tabbar 高度。

---

## 6. 空态 / 异常 / 边缘

- **旧备份**：含 `foods` / `picks` / `lastPick` 的 JSON 导入成功，账本与偏好正常恢复；不出现报错 toast。
- **清空后**：账本空态、统计空态与现在一致。
- **深链**：`window.__openLedger()`、快捷方式、返回键均不受影响。
- **升级用户**：`localStorage` 里残留的 `foods` / `picks` 字段在读取时忽略；**不主动删除**旧数据（与 `strangeluv.*` 保留策略一致）。
- **无残留引用**：全仓库 grep `foodList|wheelStrip|rollBtn|eatAgain|eatLog|segGroup|foodInput|foodAdd|renderFoods|resetWheel|timeline|winnerName` 应为 0（`PROJECT.md` 历史记录除外）。

---

## 7. 验收标准

1. 底部 tab 恰好 4 个，顺序为 `账本 / 统计 / 查询 / 我的`，无 `吃什么`。
2. `document.getElementById("p-eat") === null`；`[data-tab="eat"] === null`。
3. 依次点四个 tab，再点「账本」，页面正确切换且无 JS 报错（`adb logcat` 无 `Uncaught`）。
4. 记一笔、编辑、删除、翻月、今日/本月、年度总结、分享卡、导出、导入、清空均正常。
5. 导入含 `{"ledger":[...],"foods":["拉面"],"picks":[...],"lastPick":"拉面"}` 的旧备份：成功 toast；账本数据恢复；`S` 中不再有 `foods` / `picks` / `lastPick`。
6. `node --check app/assets/app.js` 退出码 0；`.\build.ps1` 成功出 APK。
7. 深/浅色下 4 个 tab 等宽、无换行、无挤压；390 与 360 宽均成立。
8. 源码 grep：上述「吃什么」相关 id/函数命中 0（`PROJECT.md`/`README.md` 历史描述除外）。
9. `AndroidManifest.xml`、`versionCode`、`versionName`、包名、`localStorage` 键均无改动。
10. 旧 `localStorage` 中的 `foods` / `picks` 未被删除（不主动清理）。
11. 源码 grep `摇奖|滚轮` 命中 0（`PROJECT.md` / `README.md` 历史描述除外）。

---

## 8. 影响面

- `app/assets/index.html`：删 `#p-eat` 整段、`data-tab="eat"` 按钮、只属于摇奖的 modal 节点、`.wheel-*` / `.timeline` / `.tl-row` / `.confetti` 等 CSS（确认无其他引用后）。
- `app/assets/app.js`：删「吃什么」段（约 917–1098 行）、`renderTimeline()`（约 1317–1348 行）、`pages.eat`、`switchTab` eat 分支、启动调用、`S.foods` / `S.picks` / `S.lastPick`、`GROUPS` / `groupName` / `currentGroup` / `normFood`、`I.food` / `I.plate` / `I.fire`（确认无引用后）、导入/清空相关字段。
- `PROJECT.md` / `README.md`：去掉「吃什么」的功能描述；`PROJECT.md §11` 中相关待办一并删除。
- 不涉及 `app/src/**`、`app/res/**`、`build.*`、`AndroidManifest.xml`。

---

## 9. 交付给 pi 的边界

- 可自由发挥：删除顺序、是否抽辅助函数、注释更新。
- 不可自由发挥：不得保留隐藏的「吃什么」入口；不得改 `S.ledger` / `save()` / 键名；不得删旧 `localStorage` 字段；不得引入新文件/依赖。
- 若实现中发现与 spec 冲突，先发 `question`，不要自行改契约。
