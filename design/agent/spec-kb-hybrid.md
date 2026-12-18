# S1 设计 · 知识库：关键词 + 向量/语义混合，默认开启（W3）

> 需求源：`PROJECT.md §12.25` R4；split：`docs/agent/split/20261218-parity-fixes.md` W3。
> 本文是唯一实现依据；与旧 spec 冲突处以本文为准。约束：最少代码、不新增依赖、保持 150 MB 体积守卫与既有 embedding 端点配置流程。

## 0. 结论（先看这里）

1. `agent.vector` 缺省值 `false` → `true`，所有读取方同一缺省；显式写过的 `false` 仍尊重。
2. `book search "<词>"` 默认混合：**关键词 FTS 先占位，向量语义补足剩余名额**（≤ 8 条）。`--semantic` 继续接受（等价默认）；新增 `--keyword` 强制只用关键词。
3. 任何向量不可用（显式关闭 / 未配端点 / embedder 返回 null 或抛异常 / 该库无匹配 dim 向量）→ 自动降级为关键词，结果带 `vec:"off"`，**不返回 `E_NOVEC`、不报错**。`--semantic` 同样降级（`E_NOVEC` 不再产生）。
4. 建索引：向量阶段失败不再让整本 `failed`；关键词照常入库，`book_index.state='done'`；已写批次保留；页面既有「重建索引」按钮即重试路径。150 MB 体积守卫仍 `failed`（旧测试不变）。
5. 知识库页：开关默认开；无端点也能打开并持久化 `true`，文案提示「未配端点时仅关键词」；不再 toast「先配端点」并回弹。

## 1. 默认值与读取方（`AgentPrefs` / `LibraryStore` / `LibraryPage`）

| 读取点 | 旧 | 新 |
|---|---|---|
| `AgentPrefs.vector()` | `bool("agent.vector", false)` | `bool("agent.vector", true)` |
| `AgentPrefs.saveSettingsJson` 的 `vector` | `o.has("vector")` 时 `optBoolean("vector", false)` | `o.has("vector")` 时 `optBoolean("vector", true)`；缺字段不写 pref（读缺省即 true） |
| `LibraryStore.buildVectors` | `prefBool(db0, "agent.vector", false)` | `prefBool(db0, "agent.vector", true)` |
| `LibraryStore.search` | `prefBool(db, "agent.vector", false)` | `prefBool(db, "agent.vector", true)` |
| `LibraryPage.load` | `boolPref(prefs, "agent.vector", false)` | `boolPref(prefs, "agent.vector", true)` |

- `pref` 表无 `agent.vector` 行 = true（旧库升级不改数据、不写迁移）；显式 `false`（`pref.value` 为 `false` 文本，或 `agentSettingsSave` 传 `"vector":false`）仍为 false。
- `AgentPrefs.bool()` 在 DB 未就绪时返回缺省值 `true`（兜底一致）。
- `settingsJson()` 已输出 `"vector": vector()`，不改；旧 WebView 设置页读它即显示开，与知识库页一致。

## 2. `book search`（`CmdParser` / `ToolRunner` / `LibraryStore.search`）

### 2.1 解析（`CmdParser`）

- 保留 `Cmd.BookSearch(query, semantic)` 旧字段语义：`semantic = args.any { it == "--semantic" }`（`S2CmdParserTest` 不改仍绿）。
- 新增带默认值的第三字段 `keywordOnly: Boolean = false`（旧构造兼容）：`--keyword` → `keywordOnly = true`；`q` 仍取非 `--` 参数；`--keyword` 与 `--semantic` 同现时 `--keyword` 生效。
- `USAGE` 与 `book search` 的 hint 串改为 `book search "<词>" [--semantic|--keyword]`。

### 2.2 分发（`ToolRunner`）

- `is Cmd.BookSearch -> svc.bookSearch(parsed.query, !parsed.keywordOnly)`：默认与 `--semantic` 传 `true`（混合）；`--keyword` 传 `false`（纯关键词）。
- `AgentServices.bookSearch(query, semantic)` 接口与 `AgentServicesImpl` **不改**。
- `DESC` 的 `book search` 段更新为：
  - 默认混合：关键词命中优先（`score` 为 `null`），向量语义补足（`score` 为相似度）；返回 `vec:"on|off"`。
  - 向量未开启 / 未配端点 / 失败时自动退回关键词并带 `vec:"off"`，不报错。
  - `--keyword` 只用关键词；`--semantic` 兼容旧写法（同默认）。
  - 错误码列表去掉 `E_NOVEC`（不再产生）。

### 2.3 `LibraryStore.search(query, semantic)`

- `semantic=false`：只做 FTS（旧调用不变）；返回仍带 `vec:"off"`。
- `semantic=true`：先 FTS（关键词命中、`score=null`），再尝试语义补足：
  1. `prefBool(db, "agent.vector", true)` 为 false → 跳过，`vec:"off"`；
  2. `try { embedder(listOf(q))?.firstOrNull() } catch (_: Exception) { null }` 为 null → `vec:"off"`；
  3. 现有 `hasVec` 检查（`v.dim = qq.dim` 且书 `state='done'`）；无 → `vec:"off"`；
  4. 有 → `vec:"on"`；`hits.size < MAX_HITS` 时按点积降序补足未命中的 chunk（按 `chunk_id` 去重、总数 ≤ 8），向量分写入 `score`；关键词命中始终排前且 `score=null`。
- **绝不返回 `E_NOVEC`**；无命中仍是 `{"hits":[],"n":0,"vec":…}`；空 query 也带 `vec:"off"`；`indexing` 计数不变。
- 成本取舍：默认每次 `book search` 做 1 条 query embedding（仅 `semantic=true` 且 pref 开且已配端点时；`--keyword` 不发网络）+ 本地 int8 暴力点积。不做查询向量缓存、不新增相似度阈值（与旧 `--semantic` 行为一致）。

## 3. 建索引与失败降级（`LibraryStore.build` / `buildVectors`）

- `buildVectors(bookId)`：
  - `prefBool(db0, "agent.vector", true)` 为 false → 直接 return（0 向量，仍 `done`）。
  - 每批：`val vecs = try { embedder(...) } catch (_: Exception) { null }`；`vecs == null || vecs.size != batch.size` → **立即 return（降级）**，不抛异常，已写批次保留。
  - 150 MB 体积守卫超限 / `ds.withDb` 未就绪 → 仍抛（整本 `failed`，行为不变，`vectorBudgetGuardRejectsOversize` 覆盖）。
- `build()`：`buildVectors(bookId)` 之后照旧 `markState(bookId, "done", 100, null)`。
- 未配端点：`AgentWiring` 的 embedder 返回 null → 第一批即降级 → 关键词完成、`state='done'`、0 向量。
- 部分失败（第 N 批失败）：前 N-1 批向量在 `book_vec`、全部 chunk/FTS 在、`state='done'`；用户点「重建索引」（既有按钮）重试。
- `buildWithRetry` 不变（embedder 失败不再走重试；预算/DB 异常仍重试 1 次后 `failed`）。

## 4. 知识库页（`ui/pages/LibraryPage.kt`）

- 状态：`vectorOn = boolPref(prefs, "agent.vector", true)`；`endpointReady = embedUrl.isNotBlank() && embedModel.isNotBlank()`；`vecActive = vectorOn && endpointReady`。
- 开关（`toggleRow("向量检索", …)`）：
  - 删除「`on` 且无端点 → toast「先配端点」+ 回弹」分支；任何点击都 `writePrefs({"agent.vector": on})` 后 `load()`。
  - 副文案：`!vectorOn` → `"关闭时只用关键词"`；`vectorOn && !endpointReady` → `"未配端点，当前仅关键词"`；否则 `"用 embedding 找相似内容"`。
  - toast：关 → `"已关闭，仅关键词"`；开且无端点 → `"已开启；未配端点时仅关键词"`；开且有端点 → `"已开启"`；写失败 → `"设置写不进去"`（不变）。
- 体积卡第三行：
  - `ratio >= 1f` → 原 `"索引已满，关掉向量或删几本书"`；
  - `vectorOn && !endpointReady` → `"向量已开，未配 embedding 端点，当前仅关键词检索"`；
  - `vectorOn` → 原 `"向量检索已开，导入后自动建索引"`；
  - else → 原 `"当前只用关键词检索"`。
  - 若 `vecActive` 且存在 `state='done'` 但 `book_vec` 为 0 的书：追加一行 caption `"配置端点后，已有书点「重建索引」生成向量"`（不自动批量调 API，避免意外额度；用户逐本触发）。
- 每本书卡：
  - 新增 `vecCount = longSql("SELECT COUNT(*) FROM book_vec WHERE chunk_id IN (SELECT id FROM book_chunk WHERE book_id='…')")`（转义同 `blocks`）。
  - chip 判定顺序：`state=="failed"` → `"失败"`；`state=="running"` → `"建索引 $pct%"`；`state!="done"` → `"排队中"`；`!vecActive` → `"仅关键词"`；`blocks > 0 && vecCount >= blocks` → `"已就绪"`；`vecCount > 0` → `"部分向量"`；else → `"仅关键词"`。
  - chip 颜色：`"已就绪"` → `accent` / `onAccent`；failed → `surface3` / `danger`；其余 → `surface2` / `ink2`（沿用现有 token，不新增）。
  - 既有「重建索引 / 重试」按钮、err 行、`endpoint` 行与 `alpha` 逻辑不变。
- 端点配置 sheet「保存」成功：端点或模型有变化 → toast `"已保存，已有书需重建索引"`；无变化 → 原 `"已保存"`。

## 5. 文案汇总

| 位置 | 文案 |
|---|---|
| 开关副文案（开+无端点） | 未配端点，当前仅关键词 |
| 开关 toast（开+无端点） | 已开启；未配端点时仅关键词 |
| 开关 toast（关） | 已关闭，仅关键词 |
| 体积卡（开+无端点） | 向量已开，未配 embedding 端点，当前仅关键词检索 |
| 体积卡提示（done 但 0 向量） | 配置端点后，已有书点「重建索引」生成向量 |
| chip | 仅关键词 / 部分向量 / 已就绪 / 建索引 N% / 排队中 / 失败 |
| 端点保存 toast（有变化） | 已保存，已有书需重建索引 |

## 6. 边界 / 异常

- 旧库无 `agent.vector` → 读 true；不迁移、不写 pref。
- 显式 `false` → `AgentPrefs.vector()` false、`settingsJson.vector` false、建索引不建向量、搜索关键词 + `vec:"off"`。
- 空 query → `{"hits":[],"n":0,"vec":"off"}`。
- dim 不符 / 无向量 → `vec:"off"`，关键词仍回（旧测不变）。
- 150 MB 守卫 → 仍 `failed`（旧测不变）。
- DB 未就绪 → 搜索仍 `E_DENY`（既有行为不变）。

## 7. 测试

新增 `app/src/test/java/com/orangefish/lilcount/S4KbHybridTest.kt`（继承 `S2ServicesTestBase`；可复制 `S2LibraryTest` 的写书/等索引辅助）：

1. `vectorDefaultsOnWithoutPref`：空 pref → `AgentPrefs(appCtx, ds).vector()` true、`settingsJson().getBoolean("vector")` true；默认建索引（mock embedder）产出 `book_vec > 0`；`bookSearch(q, true)` → `vec:"on"`。
2. `hybridMergesKeywordAndSemantic`：mock embedder 使「不含关键词的 chunk」语义分最高；`bookSearch(q, true)` → 首条为关键词命中且 `score=null`，同时含语义命中且 `score` 非 null，chunk_id 不重复，`n ≤ 8`，`vec:"on"`。
3. `noEndpointDegradesIndexAndSearch`：默认 `embedder = { null }` → 索引 `state=done`、`book_vec=0`、`book_chunk>0`；`bookSearch(q, true)` 非 ERROR、有命中、`vec:"off"`；`bookSearch(q, false)` 也 `vec:"off"`。
4. `embedderExceptionDegrades`：embedder 抛异常 → `state=done`、关键词命中、`vec:"off"`。
5. `partialEmbedFailureKeepsKeywordAndDone`：`putPref("agent.embedBatch","1")`，embedder 第 1 批成功、之后返回 null → `state=done`、`book_chunk` 全部、`book_vec=1`。
6. `explicitOffPersistsAndStaysKeyword`：`AgentPrefs.saveSettingsJson({"provider":"chat","vector":false})` → `vector()` false、`settingsJson().getBoolean("vector")` false；建索引 0 向量；`bookSearch(q, true)` 仅关键词、`vec:"off"`、非 ERROR。
7. `saveSettingsWithoutVectorKeepsDefault`：`saveSettingsJson` 不带 `vector` → `vector()` 仍 true。
8. `cmdParserKeywordFlag`：`--keyword` → `keywordOnly=true`；无 flag → `semantic=false`；`--semantic` → `semantic=true`。
9. `toolRunnerHybridDispatch`：记录型 `AgentServices` 假实现 + `AgentHttp("test")` 构造 `ToolRunner`；`book search "持仓"`、`book search "持仓" --semantic` 传给 svc 的 `semantic=true`；`book search "持仓" --keyword` 传 `false`；`description` 含 `--semantic`、`--keyword` 与默认混合说明。
10. `vecFieldAlwaysPresent`：`bookSearch(q, false)` 也带 `vec:"off"`。

旧测最小同步（仅 `S2LibraryTest.kt` 两处，原因是缺省值翻转；其余用例一字不改、必须全绿）：

- `semanticWithoutVectorIsNoVec`：旧用例依赖旧缺省 false。改为先 `putPref("agent.vector", "false")`，再断言 `bookSearch("持仓", true)` 降级为关键词且 `vec:"off"`（不再断言 `E_NOVEC`，本文 §2/§3 明确允许降级）。
- `emptyBookVecDegradesQuietly`：新缺省 true 下建索引会生成向量，原「前置：book_vec 必须为空」不再成立。在建索引后加 `DELETE FROM book_vec` 以构造「空 book_vec」场景，断言不变。

写入式验证：新断言在旧代码上应失败（缺省开 → 旧 `vector()` false；混合 → 旧 `embedder` 不参与默认分支；降级 done → 旧 `failed`/`E_NOVEC`；`--keyword` → 旧无此字段；`vec` 恒在 → 旧仅 `semantic` 分支输出）。

## 8. 影响面 / 文件所有权

- 改：`agent/AgentPrefs.kt`、`agent/LibraryStore.kt`、`agent/ToolRunner.kt`、`agent/CmdParser.kt`、`ui/pages/LibraryPage.kt`；`S2LibraryTest.kt`（两处最小同步）、新增 `S4KbHybridTest.kt`。
- 不改：`AgentServices.kt` / `AgentServicesImpl.kt` / `AgentWiring.kt` / `AgentHttp.kt` / `MainActivity.java` / `AgentScreen.kt` / `Schema.kt` / `Migration.kt` / `MemoryStore.kt` / `BookshelfPage.kt` / `PageKit.kt` / `T.kt` / `res/values*/tokens.xml` / `app/assets/**` / Gradle / Manifest / 版本号 / 包名。
- 改动上限：`git diff --numstat` ≤ 300 新增 / ≤ 150 删除（含测试，不含 `design/`）。

## 9. 验收

1. `.\gradlew.bat testDebugUnitTest --no-daemon` 全绿（≥ 222 + 新增）。
2. `node --check app/assets/app.js` exit 0。
3. `git diff --numstat` 在上限内；`git status --short` 仅列出的文件。
4. `book search` 结果恒有 `hits[].{book,title,chapter,chunk,score,snippet}` + `n` + `vec`（+ 可选 `indexing`）。
5. §10.6 三条脱敏命令无输出。
