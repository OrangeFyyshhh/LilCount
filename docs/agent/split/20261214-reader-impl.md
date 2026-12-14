# split: reader 实现（2026-12-14 · S2）

> 触发条件：并行 worker ≥ 2。协调者（Codex 设计会话）填写，是 S2 实现的唯一契约。
> 设计依据：`design/reader-nav/spec.md`（A）、`design/reader-parse/spec.md`（B）、`design/reader-view/spec.md`（C）、
> 接缝裁决 `docs/agent/split/20261214-reader.md` §2.1。**实现前先读这三份 spec，它们是合同。**

## 0. 并行划分

| worker | 负责 | 不碰 |
|---|---|---|
| **W1 `reader-web`** | `app/assets/index.html`、`app/assets/app.js`（A + C 全部） | `app/src/**`、`app/res/**`、`build.ps1`、`AndroidManifest.xml` |
| **W2 `reader-native`** | `app/src/com/orangefish/lilcount/*.java`（B 全部：新增 3 个类 + `MainActivity.java` 改动） | `app/assets/**`、`app/res/**`、`build.ps1`、`AndroidManifest.xml` |

- 可并行的依据：W1 只写 `assets/`，W2 只写 `src/`；**文件集合零交集**。
- 必须串行的部分（`index.html` 结构与其对应 `app.js` 逻辑）**全部归 W1**，因此 W1 内部不需要再拆。
- `AGENTS.md` §4 的公共区（`I` 图标表 / `S` / `save()` / `render*` 调度 / `localStorage` 键 / `TAB_ORDER` / `pages` /
  `mountTabWheel()`）**只有 W1 改**，且只按 A/C 的 spec 点名的位置改。

## 1. 接缝（唯一跨 worker 约定）

W1 与 W2 之间**只有一个接缝**：`app.js` 调用 `MainActivity.Bridge` 的 4 个新方法 + 2 个回推钩子。
名字、实参、返回形状按 `docs/agent/split/20261214-reader.md` §2.1 **逐字冻结**，两侧都不得改名或增删字段。

| 用途 | 名字 | 调用方式 | 返回 |
|---|---|---|---|
| 选书 | `pickBook` | `nativeCall("pickBook")`（零参） | `"__ASYNC__"` / `"__ERR__busy"` |
| 书架列表 | `listBooks` | `nativeCall("listBooks")`（零参） | `[BookDoc,…]` / `""` |
| 取正文 | `readChapter(id,href,offset,limit)` | **直调** `window.Native.readChapter(...)`（4 参） | `{"start","text","images","chars"}` / `null` |
| 导入回推 | `window.__bookImported(jsonString)` | 原生调，C 必须 `JSON.parse` | `{"ok":true,"doc":…}` / `{"ok":false,"error":"…","message":"…"}` |
| 进度回推 | `window.__bookProgress(jsonString)` | 原生调，第一版 W1 可不接 | `{"phase","pct"}` |

- `deleteBook(id)` **W2 实现，W1 第一版不调用**（C §3 列为「本版不做」）。
- 图片/封面 URL：`https://appassets.local/book/<id>/<name>`，`name` 只允许 `cover` 或以 `res/` 开头；书架封面带 `?w=240`。
- `readChapter` 的 `offset`/`limit` 是**源字符**（与 `chapters[].chars` 同口径），`limit` 由 W2 夹在 `1–200,000`。

## 2. 合并序

- W1 先合（`git merge --no-ff`），再合 W2；冲突由协调者解。**worker 不做任何 git 写操作。**
- 合并后由协调者跑一次 `build.ps1`（本机 SDK + JDK17 + 仓库外共享 keystore）与 `node --check`。

## 3. 交回前自测（各 worker 原始输出贴回执）

- **W1**：`node --check app/assets/app.js` exit 0；A spec §7 的 16 条、C spec §7 的 22 条能跑的都跑（jsdom 派发 PointerEvent），
  其中「写入式验证」必须在旧代码上变红（A §7.11：把 `/items.length` 改回 `/4` 时第 2、3 条变红）。
- **W2**：`javac` 能过（可用 `build.ps1` 的同一套参数单独编译 `src/**`，或直接跑 `build.ps1` 验证）；
  B spec §7 的验收条目（含 `mini.epub` / `noheading.txt` / `drm.epub` 三个用例）逐条贴结果。
- 两边都**不得**改 `versionCode` / `versionName` / `package`。

## 4. 改动上限

- **W1**：`git diff --numstat` 新增 ≤ 700 行（A ≤ 40 + C 的 `.shelf-*`/`.rd-*` CSS 与阅读器代码段）。
  超了要在回执里逐项解释；C spec §3 已列 15 条「本版不做」，**不许顺手加回来**。
- **W2**：新增 3 个 Java 类 + `MainActivity.java` 的点名改动；`MainActivity.java` 的新增 ≤ 60 行。
  B spec §8.2/§8.3 的函数签名**逐字照抄**，不许改名。

## 5. 备注

- 契约变更：协调者改本文件并发新的 `--type dispatch`，**不许口头改**。
- 有 worker 卡住：`--type escalation` 给协调者，不自行扩范围。
- 三个 spec 是合同；实现中发现 spec 写错 → 停手发 `escalation`，不自行改设计。
