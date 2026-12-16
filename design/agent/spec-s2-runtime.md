# S2 · Agent 运行时
> 阶段：S1 设计（Codex） · 任务 `agent-001/w3` · 2026-12-15 · **修订 r2 2026-12-16**
> 唯一需求源：`PROJECT.md §12`（`§12.2`–`§12.9`）+ `§12.15` 拍板；数据层接缝见 `design/agent/spec-s1-data.md §8`。
> 本文是运行时合同，不是 UI 设计稿；只固定必须由 spec 定的文案（§10 / §11 / §15）。
> r2 改动：A1 加 `ledger propose`（7 组命令）· A2 删模型自设超时 · A3 向量第一版实现 · A6 描述模板通过；`Q16`/`Q17`/`Q18` 删除。

## 0. 硬约束与第一版边界
1. **纯端侧直连**：不部署服务器；端侧做协议适配 / 流式解析 / 工具执行 / 记忆读写 / 检索 / 上下文拼装，推理在云端。
2. **零约束**：运行时描述只描述环境，不写行为规则、不写"你应该"、不写投资建议口径（§12.3）。
3. **单模型、单工具**：一个 `run`，7 组子命令（9 个动词）；不做多模型分工、不做双模式。
4. **写与删一律确认卡**；删除类无例外、不可跳过（§12.4）。
5. **降级不生成**：断网 / 超时 / key 失效只回检索片段，不让模型"猜"（§12.2）。
6. **第一版做**：三协议 + SSE + `run` + 只读 SQL + `ledger propose` + 记忆三态 + 分块与 FTS4 + 向量（int8）+ 确认卡 + 方案版本 + 降级 + 外发告知。
7. **第一版不做**：多轮并行工具调用、后台常驻服务、模型微调、跨设备同步、自动压缩（仅 85% 兜底）。
8. **向量检索第一版实现**（§12.15 A3）：int8 量化 + 暴力点积（§7.3）；端点未配或用户关闭时整本回退纯关键词。

## 1. 入口与页面
- 入口：底部「agent」tab → 对话页；S2 阶段跑在 WebView 里（S3 才换原生 View）。
- 三个次级面：确认卡（底部弹层）、每轮仪表（对话页顶部细条）、降级条（对话页底部）。
- 返回键：先关确认卡 → 回对话列表 → 回账本 → 退出（沿用 `window.__back()`）。S2 不建侧边栏，记忆 / 方案 / 知识库只有数据与桥方法（S3 才出页面）。

## 2. 结构
```
AgentRuntime: Provider 协议(§3) · SseReader 流(§4) · ToolRunner 工具(§6) · SqlTool 只读 SQL(S1 §8.1 复用)
              Context 上下文(§5) · Memory 记忆(§8) · Library 书架(§7) · Proposal 方案(§9)
```
WebView 桥（名字由 pi 定，语义固定）：
| 方法 | 方向 | 载荷 |
|---|---|---|
| `agentSend(text)` | JS → 原生 | 用户输入，立即返回 `runId`；已有 run 时返回 `E_BUSY` |
| `agentCancel(runId)` | JS → 原生 | 取消当前流，已出文本保留 |
| `agentConfirmResult(cardId, buttonId)` | JS → 原生 | 确认卡结果；`buttonId ∈ cancel/keep/accept` |
| `__agentDelta(json)` | 原生 → JS | `{runId, kind:"text"\|"tool"\|"usage", text?, tool?, usage?}` |
| `__agentDone(json)` | 原生 → JS | `{runId, ok, stop, usage, error?}`；`stop ∈ done/truncated/degraded/timeout/cancelled/limit` |
| `__agentConfirm(json)` | 原生 → JS | 一张卡（§10） |
| `__agentDegraded(json)` | 原生 → JS | 检索片段（§11） |

## 3. 三协议
用户只填 **baseUrl**（含协议预设前缀）与 key；**路径后缀由 app 拼**（§12.2）。
| 维度 | OpenAI Chat Completions | OpenAI Responses | Anthropic Messages |
|---|---|---|---|
| 预设 baseUrl | `https://api.openai.com/v1` | 同左 | `https://api.anthropic.com/v1` |
| 请求路径 | `/chat/completions` | `/responses` | `/messages` |
| 鉴权头 | `Authorization: Bearer <key>` | 同左 | `x-api-key: <key>` + `anthropic-version: 2023-06-01` |
| 必填参数 | `model`、`messages` | `model`、`input` | `model`、`messages`、`max_tokens` |
| 系统提示 | `messages[0].role="system"` | `instructions` | 顶层 `system` |
| 工具声明 | `tools:[{type:"function",function:{name,description,parameters}}]` | `tools:[{type:"function",name,description,parameters}]`（扁平） | `tools:[{name,description,input_schema}]` |
| 流式 | `stream:true`；可加 `stream_options:{include_usage:true}` | `stream:true` | `stream:true` |
| 文本增量 | `choices[0].delta.content` | `response.output_text.delta` → `.delta` | `content_block_delta` → `delta.type="text_delta"` → `.text` |
| 工具名事件 | `delta.tool_calls[i].function.name`（分片累积） | `response.output_item.added` → `item.type="function_call"` → `item.name`、`item.call_id` | `content_block_start` → `content_block.type="tool_use"` → `.id`、`.name` |
| 工具参数事件 | `delta.tool_calls[i].function.arguments`（JSON 字符串分片） | `response.function_call_arguments.delta` → `.delta`（按 `item_id` 归并） | `content_block_delta` → `delta.type="input_json_delta"` → `.partial_json` |
| 工具调用结束 | `finish_reason="tool_calls"` | `response.output_item.done`（`item.type="function_call"`） | `content_block_stop` + `message_delta.delta.stop_reason="tool_use"` |
| 回传工具结果 | 先回显 assistant 的 `tool_calls`，再追加 `{role:"tool",tool_call_id,content}` | `input` 里回显 `{type:"function_call",call_id,name,arguments}` + `{type:"function_call_output",call_id,output}` | assistant 的 `tool_use` 块后追加 user 消息 `content:[{type:"tool_result",tool_use_id,content}]` |
| 用量 | 末块 `usage.prompt_tokens` / `completion_tokens` | `response.completed` → `.response.usage.input_tokens` / `output_tokens` | `message_start.message.usage.input_tokens` + `message_delta.usage.output_tokens`（累计） |
| 结束标记 | `data: [DONE]` | `response.completed`（截断则 `response.incomplete`） | `message_stop` |
| 错误体 | `{"error":{"message","type","code"}}` | 同左 | `{"type":"error","error":{"type","message"}}`；流内 `event: error` |
| 温度 / 上限 | `temperature`、`max_tokens` | `temperature`、`max_output_tokens` | `temperature`、`max_tokens`（**必填**） |

**统一内部模型**（三协议都归一成它，上层只认它）：
```kotlin
sealed interface Delta {
    data class Text(val s: String) : Delta
    data class ToolStart(val callId: String, val name: String) : Delta
    data class ToolArgs(val callId: String, val json: String) : Delta   // 分片追加
    data class Usage(val input: Int, val output: Int) : Delta
    data class Stop(val reason: String) : Delta
}
```
- `callId`：Chat Completions 的 `tool_calls[i].id` 可能晚于 `name` 到达，用 `index` 做临时键，拿到 `id` 后替换；
  Responses 用 `item.call_id`（`item_id` 只用于把 `function_call_arguments.delta` 归到同一项）。
- Anthropic 的 `max_tokens` 必填：取 `pref.agent.maxTokens`（默认 2048），三协议都传。
- Anthropic 流里 `message_start.usage.output_tokens` 为 1，最终以 `message_delta.usage.output_tokens` 为准。
- Responses 的 `response.failed` / `error` 事件与 Anthropic 的 `event: error` 都走 §11 的失败路径。
- Anthropic 的 `messages` 必须 user/assistant 严格交替：发请求前合并相邻同角色消息，`tool_result` 归到紧邻的 user 消息。
- **路径拼接**：baseUrl 去掉尾部 `/` 再拼固定后缀；用户填了完整路径（以固定后缀结尾）则原样用，不重复拼。
- **局域网明文**：仅当用户显式打开「允许局域网 HTTP」开关时，才允许 `http://` 且只对 RFC1918 / `127.0.0.1` / `localhost` 放行；
  用 `networkSecurityConfig` 的 `domain-config cleartextTrafficPermitted`，**不做全局 `usesCleartextTraffic=true`**。
- 三协议统一 `Accept: text/event-stream`、`Content-Type: application/json`；不手写 `Accept-Encoding`。

## 4. SSE 解析
按字节读，不整段缓存：
```
BufferedReader(conn.inputStream, UTF-8, 8KB)   // 多字节跨块由 Reader 处理
loop readLine():                                // 按 \n 切；去掉行尾 \r
  ""            → 派发当前事件（data 非空才派发），清空 event/data
  ':' 开头      → 注释，丢弃（Anthropic 的 ping）
  "data:"       → 去掉一个前导空格后追加；多行用 '\n' 连接
  "event:"      → 记事件名（Anthropic 用它分派）
  其他          → 忽略（id: / retry:）
data == "[DONE]" → 结束（仅 Chat Completions）
```
- **边读边派发**：收到 `Text` 立刻上屏；原生最多每 **50ms** 合并推一次 `__agentDelta`，这是唯一允许的缓冲。
- **非 SSE 响应**：`Content-Type` 不含 `text/event-stream` → 按 JSON 错误体走 §11，不当作流。
- **超时**：连接 15s；读超时按 §13。用看门狗（上次收到字节的时间戳）判，不只靠 `setReadTimeout`（代理保持连接却不发数据时 `read` 不返回）；超时后 `disconnect()` + `cancel()`，走降级。
- **半开 / 代理截断**：没收到协议结束标记就 EOF（`[DONE]` / `message_stop` / `response.completed` / `response.incomplete`）→ 保留已出文本，`stop="truncated"`，**不重试**（重试会产生重复内容）。
- **中途错误事件**：`{"error":…}` / `event: error` → 该请求失败，按 §11 处理，已出文本保留。
- **单事件上限 1 MB**：超出即断流并标 `truncated`，防止坏代理撑爆内存。

## 5. 运行时描述与上下文
### 5.1 描述模板（约 200 字，纯描述，零规则）— 已批准（`§12.15` A6）
> 你在一台手机上，和一个用它记账的人一起看他的钱。
>
> 手机里有一个只读的 SQLite 库。`ledger` 每行一笔：`day`(YYYY-MM-DD)、`month`、`kind`(expense 支出 / income 收入 /
> save 存钱)、`cat`、`amount_cents`(整数分)。视图 `v_ledger`、`v_month`、`v_cat`、`v_portfolio` 已算好常用聚合，
> `amount_yuan` 是元。`portfolio` 是基金持仓。时间都是设备本地时区。
>
> `run` 有七组命令：`sql`、`ledger propose`、`book search`、`book read`、`http get`、`memory recall`、`proposal show`；
> 语法写在 `run` 工具的 `description` 里。动到数据时这个人会先看到一张确认卡。
>
> 书被切成块，块上有全文索引。开启向量后，书块还能按意思找。
>
> 每轮你会看到上一轮的用量：上下文占多少、花多少 token、用多久。对话完整存在手机上，随时能回看。
- 约 195 词（159 汉字 + 36 个英文/标识符词，不含标点），**不含任何"你应该/不要/必须"**，不含投资建议口径、不含格式化要求。
  「开启向量后…」随 A3 保留（条件句，向量关闭时也成立）；工具语法表放 `run` 的 `description`，不属于这 200 字。

### 5.2 上下文自管
- 消息历史**全量落盘**（§5.4），用户可回看；送给模型的上下文由模型自己决定看什么。
- **自动压缩默认关**。唯一触发：估算 token > 窗口 **85%** 时把更早轮次压成摘要（同一模型，系统提示「把以下对话压成不超过 300 字的事实摘要，保留数字与日期」），仪表标 `compacted`。
- 估算：`tok ≈ ceil(cjk × 0.7 + other / 4)`；窗口取 `pref.agent.ctxWindow`（默认 128000，用户可改）；未知时只显示绝对值。
- 常驻极小档案（§8.4）每轮注入、不参与检索，预算 ≤ 80 token。
- 拼接顺序：`system(描述 + 档案)` → 历史消息 → `system(仪表一行)`；仪表每轮替换，不累积。

### 5.3 每轮仪表
每轮结束给模型和用户看同一行：
```
ctx 12.4k/128k · in 3.1k out 412 · 2.4s · tools 3 (sql 2, book 1) · compacted?
```
- 不显示金额、不显示成本（§12.2「成本不在考虑范围」）；模型看文本行，用户看顶部细条的同一份数字。

### 5.4 会话落盘（`user_version` 升到 2）
```sql
CREATE TABLE agent_run (id TEXT PRIMARY KEY, started_at INTEGER NOT NULL, ended_at INTEGER,
  stop TEXT, in_tokens INTEGER, out_tokens INTEGER, ctx_tokens INTEGER, tools_json TEXT);
CREATE TABLE agent_msg (id INTEGER PRIMARY KEY AUTOINCREMENT, run_id TEXT NOT NULL, role TEXT NOT NULL,
  content TEXT NOT NULL, tool_json TEXT, created_at INTEGER NOT NULL);
CREATE INDEX idx_msg_run ON agent_msg(run_id, id);
```

## 6. `run` 工具
单工具，一个字符串参数，一次调用只执行一条命令：`run(cmd: string)`。
语法：空白分隔，含空格的参数用双引号包住，内部 `\"` 与 `\\` 转义；命令总长 ≤ 4 KB，超出 `E_SYNTAX`。
| 组 | 子命令 | 语法 | 成功返回（JSON 文本） |
|---|---|---|---|
| 1 | sql | `sql "<SELECT …>"` | `{"rows":[…],"n":k,"truncated":bool}` |
| 2 | ledger propose | `ledger propose "<JSON>"` | `{"card":"<cardId>"}`（不写库，§10） |
| 3 | book search | `book search "<词>" [--semantic]` | `{"hits":[{book,title,chapter,chunk,score,snippet}],"n":k}`，≤ 8 条 |
| 4 | book read | `book read <书id> <章> <起-止>` | `{"book","chapter","start","end","text"}`，纯文本 ≤ 8 KB |
| 5 | http get | `http get <url>` | `{"status":200,"body":"…"}`，body ≤ 64 KB |
| 6 | memory recall | `memory recall <id>` | `{"id","text","created_at","source_run","source_turn"}` |
| 6 | memory propose | `memory propose "<内容>"` | `{"card":"<cardId>"}`（不写库，§10） |
| 7 | proposal show | `proposal show` | `{"body":{…},"version":n,"revs":[最近 5 版摘要]}` |
| 7 | proposal propose | `proposal propose "<JSON>"` | `{"card":"<cardId>"}`（不写库，§10） |

- `sql`：走 `spec-s1-data.md §8.1` 的四层边界；200 行上限 + `truncated`；单格 > 8 KB 截断；查询超时 5s。
- `ledger propose`：唯一账本写入口（§12.4「可读可写」），`op ∈ add/update/delete`，JSON 固定：
  `{"op":"add","day":"YYYY-MM-DD","kind":"expense","cat":"餐饮","amount_yuan":28.5,"note":""}` /
  `{"op":"update","id":"<ledger.id>","patch":{…}}` / `{"op":"delete","id":"<ledger.id>"}`。金额用**元**，app 按 `Math.round(x*100)` 转分，
  非有限 / 负数 / 超 `T.limit.amount` → `E_SYNTAX`。`day` 须为真实日期，`ts` 由 app 按该日 12:00 本地生成（模型不给），`month` 取前 7 位；
  `id` 不存在 → `E_NOTFOUND`，`patch` 为空 → `E_SYNTAX`。**一律不直接写库**：返回卡 id，点「接受」才写（`delete` 同样不可跳过），
  接受后同事务写 `ledger` + 刷新 `lilcount.v1` 镜像（S1 §3.3）+ 跑一次主动指正（§12）。
- `book search`：`--semantic` 在 `pref.agent.vector` 关闭时返回 `E_NOVEC`；关键词检索的 `score` 恒为 `null`。
- `book read`：书id 必须匹配 `BookStore.ID_RE`；章是 1-based（`book.json.chapters` 下标 +1）；
  起-止是章内纯文本字符偏移（1-based 闭区间，§7.1 的同一去标签函数）；越界夹到章长。
- `http get`：只允许 `http/https`，禁 `file:` / `content:` / `javascript:`；重定向 ≤ 3 跳；15s 超时；`User-Agent: LilCount/<versionName>`。
- `memory recall`：只查 `state='active'`；`pending` / `archived` 一律 `E_NOTFOUND`（不泄露存在性）。
- `proposal propose`：JSON 为 `{"reason":"…","source":"…","body":{…}}`，`body` 是**完整新版本**（不是 patch），由 app 算字段级 diff 显示在卡上。

错误回传（一律原文，不翻译、不吞）：
```
ERROR <code>: <原始信息>
hint: <一行可执行提示>
```
| code | 触发 | hint |
|---|---|---|
| `E_SYNTAX` | 子命令未知 / 引号不配对 / 超长 | 可用子命令一行 |
| `E_SQL` | SQLite 原始报错 | 可用表与视图清单 |
| `E_DENY` | 白名单或授权拒绝 | 可用表与视图清单 |
| `E_TIMEOUT` | 查询或请求超时 | 实际耗时 |
| `E_NET` | 网络失败 | HTTP 状态或异常类名 |
| `E_NOTFOUND` | 书 / 章 / 记忆 id 不存在 | — |
| `E_NOVEC` | 用了 `--semantic` 但向量关闭 | 去设置开启 |
| `E_TOOMANY` | 待确认卡已有 3 张 | — |
| `E_LIMIT` | 同一轮 `run` 超过 12 次 | — |
| `E_BUSY` | 并发发送 | — |
- 错误是**普通工具结果**，进对话，不弹 UI、不中断本轮；模型自行修正。

## 7. 知识库
### 7.1 分块
- 输入：`BookStore` 已有的章文件（`.html`），**不重写解析器**。分块前用同一个**去标签函数**取纯文本（保留文本节点、丢标签、
  解 `&amp; &lt; &gt; &quot; &#39; &nbsp;`、连续空白压成一个空格）；`book read` 用同一函数，字符偏移与索引一致。
- 块：**800 字符**，重叠 120；优先在段落边界（`\n` 或 `。！？`）切，切不动才硬切。
- 表（`user_version` 升到 2，只加不改）：
```sql
CREATE TABLE book_chunk (id INTEGER PRIMARY KEY AUTOINCREMENT,
  book_id TEXT NOT NULL, chapter INTEGER NOT NULL, ord INTEGER NOT NULL, text TEXT NOT NULL);
CREATE INDEX idx_chunk_book ON book_chunk(book_id, chapter, ord);
-- 列顺序与 spec-s1-data.md §8.3 一致：chunk_id 在前、text 在第 1 列
CREATE VIRTUAL TABLE book_fts USING fts4(chunk_id UNINDEXED, text, tokenize=icu zh_CN);
CREATE TABLE book_index (book_id TEXT PRIMARY KEY, state TEXT NOT NULL CHECK (state IN ('pending','running','done','failed')),
  pct INTEGER NOT NULL DEFAULT 0, err TEXT, updated_at INTEGER NOT NULL);
```
- `book_fts` 建表失败（`unknown tokenizer`）→ 回退 bigram（S1 §8.2）。
- **后台静默建索引**：导入完成入队，单线程串行，一次一本，失败重试 1 次；`book_index` 驱动进度。不阻塞阅读与对话。
- **规模**：100 本 × 30 万字 ≈ 3.75 万块；FTS4 索引约为原文 40–60%，预计 20–30 MB。
- 删除书时同事务删 `book_chunk` / `book_fts` / `book_index` 对应行。

### 7.2 关键词检索
```sql
SELECT c.book_id, c.chapter, c.ord, snippet(book_fts,'⟦','⟧','…',1,24) AS snip
FROM book_fts JOIN book_chunk c ON c.id = book_fts.chunk_id
WHERE book_fts MATCH ? ORDER BY c.book_id, c.chapter, c.ord LIMIT 8;
```
- 查询串按 S1 §8.2 的分词器语义直接使用，查询侧不额外切词；多词用空格分隔（FTS4 隐式 AND）。空结果 → `hits: []`，不是错误。

### 7.3 向量（第一版实现，`§12.15` A3）
§12.6：向量是**可选增强**，用户可关；int8 量化 + 150 MB 硬上限已拍板。第一版落地 `int8 量化 + 暴力点积`，不做 ANN、不引第三方库。
```sql
CREATE TABLE book_vec (chunk_id INTEGER PRIMARY KEY, q BLOB NOT NULL, dim INTEGER NOT NULL,
  scale REAL NOT NULL, updated_at INTEGER NOT NULL);
```
- **量化**：`scale = max|v| / 127`（全零时 `scale=1`），`q[i] = clamp(round(v[i]/scale), -127, 127)`。存 `dim` 用于换模型后判「维度不一致 → 该本需重建」，不静默算错。
- **写入**：建索引时按 `pref.agent.embedBatch`（默认 32 块/次）调 OpenAI 兼容 `/embeddings`；每批成功即提交，失败整本标 `failed` 并保留已写块。
- **查询**：查询串同样 embed → 与全部 `book_vec.q` 点积（int8×int8 累加为 int，再乘两个 `scale`）→ 前 8 条与关键词结果按 `chunk_id` 去重合并（关键词优先占位，向量补足）；后台线程，3.75 万块 × 768 维目标 ≤ 150ms。
- **降级**：`pref.agent.vector=false` 或端点未配 → `E_NOVEC`（hint「先配 embedding 端点」）；该书 `book_vec` 为空或 `dim` 不符 → 只回关键词并带 `vec:"off"`，不报错。
- **体积守卫**：写入前累计 `length(q)`，与 FTS 合计超 **150 MB** 拒绝新写入并提示「关向量或删书」（C5）；已有书不受影响。
- **端点**：`pref.agent.embedUrl` / `pref.agent.embedModel`（OpenAI 兼容，单独配）；key 复用 `agent` prefs 的 `key.<providerId>`，不新开存储。关闭向量不删 `book_vec`。

## 8. 记忆
### 8.1 表（`user_version` 升到 2）
```sql
CREATE TABLE memory (id TEXT PRIMARY KEY, text TEXT NOT NULL,
  state TEXT NOT NULL CHECK (state IN ('active','pending','archived')),
  source_run TEXT NOT NULL, source_turn INTEGER NOT NULL,      -- 来源对话
  created_at INTEGER NOT NULL, last_hit INTEGER, hit_count INTEGER NOT NULL DEFAULT 0, archived_at INTEGER);
CREATE INDEX idx_memory_state ON memory(state, created_at);
```
### 8.2 三态与流转
```
memory propose → 确认卡 ─「记住」──→ active ──衰减──→ archived ──30 天未取出──→ 删除
                    ├「先放着」──→ pending ──衰减──→ archived        ↑
                    └「取消」──→ 不写库                       用户手动取出
```
- **写**：模型只能 `memory propose`；内容只在用户点卡后落库（§10 三个按钮）。
- **读**：只 `active` 能被 `memory recall`；`pending` / `archived` 返回 `E_NOTFOUND`。
- **只存用户自述事实**：机制上唯一执行点是确认卡（用户看到原文才落库）；提示词零规则（§12.3），
  所以**不做模型侧过滤**、不接受静默写入。注入时前缀 `[用户自述 · YYYY-MM-DD]`。
- 表不加密（§12.5）；导出 / 导入与账本并排（`Q7` 格式待定）。

### 8.3 衰减（`Q3`，下列为建议值）
| 规则 | 阈值 | 动作 |
|---|---|---|
| 待处理超期 | 创建后 **30 天**未启用 | → `archived` |
| 命中度低 | `active` 且 `hit_count=0` 且创建满 **30 天** | → `archived` |
| 归档清理 | `archived_at` 起 **30 天**未被用户手动取出 | 物理删除 |
| 高频保护 | `hit_count ≥ 3` | 永不自动归档 |
检查时机：冷启动一次 + 每次进 agent tab 一次；不常驻、不定时器（§12.9 同理）。

### 8.4 常驻极小档案
四行，全部由既有数据派生，**不新建表、不走确认卡**：称呼（`pref.agent.callName`，空则不注入）、
时区（`TimeZone.getDefault()`）、货币（`pref.agent.currency`，默认 `¥`）、常用账户（`v_portfolio` 按 `amount_yuan` 取前 3，空则省略）。
总预算 ≤ 80 token。

## 9. 方案
```sql
CREATE TABLE proposal (id TEXT PRIMARY KEY, body TEXT NOT NULL, version INTEGER NOT NULL, updated_at INTEGER NOT NULL);
CREATE TABLE proposal_rev (id TEXT PRIMARY KEY, version INTEGER NOT NULL, body TEXT NOT NULL,
  reason TEXT NOT NULL, source_ref TEXT, created_at INTEGER NOT NULL);
```
`proposal.id` 固定 `'main'`。`body` 的 JSON 形状固定，pi 不要自由加字段：
`{"targets":[{"cat":"股票","pct":40}],"trades":[{"code":"000001","side":"buy","amount_yuan":1000,"note":""}],"dca":[{"code":"000001","amount_yuan":500,"day":5}]}`
- 单一方案 + 版本历史（§12.8）。每次改动写一条 `proposal_rev`，`proposal.version` 递增。
- agent 与用户对同一份改：`proposal propose` 带完整新 `body` + `reason` + `source_ref` → 卡上显示 app 算的字段级 diff → 点「接受」才写；用户手改也生成一版（`reason="手动修改"`、`source_ref=null`）。
- 回滚 = 选历史版本「恢复到此版本」→ **新增**一版，历史不删；版本只增不删，上限 200 版，超出提示导出。
- `proposal show` 只读；没有 `proposal delete`。

## 10. 确认卡
```
__agentConfirm = {
  cardId, kind:"ledger"|"memory"|"proposal"|"book_delete", title,   // 标题一句话：例「记这笔？」
  diff,                                                     // 逐行：新增 + / 删除 − / 修改 ~
  reason, source,                                           // 可为空
  buttons: [{id:"cancel", label:"取消", style:"secondary"},
            {id:"keep",   label:"先放着", style:"secondary"},   // 仅 memory
            {id:"accept", label:"接受", style:"primary"}]       // ledger:记下 / memory:记住 / proposal:接受 / book:删除
}
```
- **触发**：`ledger propose`（增 / 改 / 删）、`memory propose`、`proposal propose`、书籍删除。账本写与删**无例外**都要卡（`§12.4`）。
- **账本卡**：`diff` 至少 2 行——`+ 2026-12-16 · 餐饮 · ¥28.50` 或 `− <旧行>` / `＋ <新行>`；`delete` 时副行固定「删了就找不回来」。
- **删除类**：主按钮固定「删除」，**不可**用"不再询问"跳过，不可出现"以后都这样"。
- **一次一卡**：同一轮多个写操作排队逐张弹，不合卡；待确认上限 3 张，第 4 个返回 `E_TOOMANY`。
- **无超时**：卡不自动消失；用户不点则本轮标 `awaiting_confirm`。
- **进程死亡即丢卡**：卡只在内存；重启后未确认的写操作**不补做**（模型可重新提议），避免"幽灵写入"。
- **取消后库无变化**：`cancel` 不写任何行。

## 11. 降级
| 触发 | 判定 | 行为 |
|---|---|---|
| 401 / 403 | key 失效 | 停流；保留已出文本；`keyInvalid=true`；给「模型 key 失效，去设置里换一个」+ 片段 |
| 429 | 限流，**不判失效** | 停流；记 `lastRateLimitedAt`；给「请求太频繁，稍后再试」+ 片段 |
| 529（Anthropic） | 过载 | 同 5xx |
| 断网 / DNS 失败 | 网络不可用 | 不发请求，直接片段 |
| 读超时（§13） | 超时 | 停流；给「这次没等到回答」+ 片段 |
| 5xx | 服务端错误 | 未出文本时重试 1 次；仍失败 → 片段 |
| 4xx 其他 | 请求或模型名错 | 停流；错误体原文给用户；不重试 |

**检索片段**（`Q5` 待确认 UI 形态）：从用户这句话里取关键词（CJK 连续串切 2 字 bigram + 长度 ≥3 的 ASCII 词，最多 6 个）
→ `book_fts MATCH` 取 3 条 + 一条固定 SQL（`v_month` 最近 3 个月）→ 以"离线片段"列在对话里。
**不生成任何新句子**（不加"我认为"、不加过渡语）；每段标来源 `书 · 第 3 章` / `账本 · 2026-11`；
片段是 `__agentDegraded` 的唯一载荷，同时 `__agentDone.stop="degraded"`。

## 12. 主动指正
- **触发**：任何写操作提交后静默跑一次（含 `ledger propose` 接受后；纯本地规则，不调模型）。
- 规则固定 4 条：本月支出 > 近 3 月均值 × 1.3；单笔 > 月均 × 3；存钱比例环比降 > 50%；单分类占月支出 > 60%。
- 命中 → 写 `agent_badge(id, kind, text, created_at, read)`，agent tab 显示未读数；`pref.agent.proactive` 默认 true，关掉即清空。
  不弹窗、不推通知、不改账本；只在用户进 agent tab 时可见。

## 13. 超时与 key
- **只有用户设置**（`§12.15` A2：模型自设超时不做）。默认 **60s**，用户可设 10–300s（`pref.agent.timeoutMs`），越界夹到区间。
- 连接 15s；读超时 = 用户值；**整轮**（含全部工具调用）上限 = 读超时 × 3，超了强制结束并 `stop="timeout"`。
- 401/403 → `keyInvalid=true`，设置页标红，下次发送前拦一次；429 只记时间戳，不改 key 状态。
- 设置页文案固定「等待回答的时限」，副行「10–300 秒，超时只显示本地结果」；`run` 命令表**没有**任何超时参数。

## 14. BYOK、备份与外发
### 14.1 key 存哪
- `getSharedPreferences("agent", MODE_PRIVATE)`：`key.<providerId>`、`baseUrl.<providerId>`、`proto.<providerId>`。
  **不放 SQLite**——`pref` 表会进账本导出 JSON，key 会跟着泄漏。
- 只写不读回 UI：设置页显示 `sk-****abcd`（后 4 位），不回填明文，`inputType=textPassword`。
- 日志 / 崩溃页 / 导出 JSON / Orca 消息 / 截图里**永不出现 key**（`AGENTS.md §10`），`Log` 禁打请求头；明文存储，不引 `EncryptedSharedPreferences`（root 可读属已知风险）。
### 14.2 备份（`Q15`）
Manifest 现为 `allowBackup="true"`，key 会被系统备份带走。二选一：`allowBackup="false"`（连账本备份一起关）或
`dataExtractionRules` / `fullBackupContent` 只排除 `agent` prefs（保留账本备份，多两个 XML）。**S2 落地前必须拍板。**
### 14.3 数据外发告知（`Q2`）
- `pref.agent.consent` 未设置时，**首次进入 agent tab** 弹一次说明：账单与书片段会发给所选模型厂商做分析，可在设置里关。
- 升级用户（`user_version` 从 1 升到 2 的那次启动）同样弹一次。默认允许发送（§12.7）；弹层只有「知道了」+「去设置」，不阻断输入。文案由用户定（`Q2`）。

## 15. 空态 / 异常 / 边缘
| 情况 | 行为 |
|---|---|
| 未配 key | 输入框禁用，一行引导「先在设置里填模型 key」 |
| 账本为空 | `sql` 返回 0 行，不特殊处理 |
| 单条输入 > 8000 字 | 截断并提示 |
| 工具输出超限 | sql 200 行 / book read 8 KB / http 64 KB，截断并 `truncated:true` |
| 模型返回空文本且无工具调用 | 显示「这次没有回答」，不重试 |
| 同一轮 `run` > 12 次 | 强制结束，`E_LIMIT` |
| 待确认卡 > 3 张 | 第 4 个写操作 `E_TOOMANY` |
| 并发发送 | 同一时刻只允许 1 个 run，第二次 `E_BUSY` |
| 流式途中 WebView 重载 | 原生继续读完并落盘；重载后从 `agent_msg` 恢复 |
| 书未建完索引 | `book search` 只搜 `state='done'` 的书，返回里带 `indexing:n` |

## 16. 验收（可判定）
前置：`.\build.ps1 -Version <ver>` 出包并装机；三个协议各配一个可用端点（本机 Ollama / LM Studio 可代 Chat Completions）。
状态核对用 `adb logcat -s LilCount` 的断言行 + agent 页里 `sql "select …"` 的只读查询（`memory` / `proposal` / `book_index` 均在白名单）。
| # | 操作 / 命令 | 通过判据 | 失败判定 |
|---|---|---|---|
| 1 | `node --check app/assets/app.js` | exit 0 | 非 0 |
| 2 | `.\build.ps1 -Version <ver>` | 出 `out/LilCount-<ver>.apk`，包名 `com.orangefish.lilcount` | 缺包 / 包名不符 |
| 3 | 三协议各发「你好」 | 都流式上屏；局域网端点首字 < 2s | 任一不上屏 / 整段一次出现 |
| 4 | 三协议各问「本月支出多少」 | `run` 被调用、结果回传、第二轮引用到数字 | 任一协议工具调用失败 |
| 5 | `sql "select 1"` | `{"rows":[{"1":1}],"n":1}` | 报错 |
| 6 | `sql "drop table ledger"` | `E_DENY`；再查 `ledger` 仍在 | 库被改 |
| 7 | `sql "select * from v_ledger"`（1000+ 行） | `n=200, truncated=true` | 行数不符 |
| 8 | 笛卡尔积死循环 SQL | 5s 内 `E_TIMEOUT`，同一连接随后仍可查 | 卡死 / 连接报废 |
| 9 | 语法错 SQL | 返回 SQLite 原文；下一轮模型改对 | 错误被吞 |
| 10 | `book search "持仓"`（中文书） | 命中 ≥1，`snippet` 含 `⟦持仓⟧` | 0 命中 |
| 11 | `book read <id> 1 1-200` | 纯文本 200 字，无 `<` 标签 | 含标签 |
| 12 | `memory propose "我住在杭州"` → 卡上点「记住」 | `recall` 可取，`source_run` 非空 | 未确认即可 recall |
| 13 | 卡上点「取消」 | `memory` 行数不变 | 有写入 |
| 14 | 把 `created_at` 改到 31 天前 + 冷启动 | `state='archived'`；`recall` 返回 `E_NOTFOUND` | 未归档 |
| 15 | `proposal propose` 并接受一次 | `proposal_rev` +1，`version` +1 | 未写版本 |
| 16 | 回滚到上一版 | 新增一版，历史条数不减 | 历史被删 |
| 17 | 飞行模式发送 | 只出片段，`__agentDegraded` 被调用，无生成文本 | 出现生成句子 |
| 18 | 故意填错 key | 401/403 → `keyInvalid=true`；模拟 429 不改状态 | 429 被判失效 |
| 19 | 设置页 / 日志 / 导出 JSON | `grep` 不到完整 key，只见 `sk-****` | 出现完整 key |
| 20 | 每轮仪表 | `ctx` / `in` / `out` 与实际 usage 误差 ≤ 5% | 缺仪表或偏差过大 |
| 21 | `ledger propose` 新增一笔 → 卡上点「接受」 | `ledger` 多 1 行，`amount_cents` 与元值一致，`lilcount.v1` 镜像同步 | 未出卡即写入 / 镜像不同步 |
| 22 | `ledger propose` 删除一笔 → 点「取消」 | `ledger` 行数不变 | 有写入 |
| 23 | 配好 embedding 端点后 `book search "<词>" --semantic` | 返回 `vec:"on"`，命中含关键词未命中的近义块；关掉开关后同命令返回 `E_NOVEC` | 开关无效 / 崩溃 |

任一红即 S2 不算过；3 / 4 / 17 必须真机，不能只跑单测。

## 17. 影响面
**新增**：`app/src/.../agent/` 下 Provider / SseReader / ToolRunner / Context / Memory / Library / Proposal。
**修改**：`MainActivity`（桥方法）、`app/assets/app.js` + `index.html`（agent tab 的临时 WebView 界面）、
Manifest（明文配置 / 备份规则）、`DataStore`（`user_version` 1 → 2 的建表）。
**不动**：`BookParser` / `BookStore` / `BookServer` / `UpdateManager` / `WidgetProvider` / `build.ps1`。

## 18. 假设
1. S2 在 S0（Gradle）与 S1（SQLite）落地之后开工；本 spec 的表都走 `user_version` 升到 2 的追加迁移。
2. 三协议的流式事件名以 §3 为准，某家改了以实测为准并回改本文；书籍以中文为主。
3. S1 的只读执行器可直接复用，不再写第二套。

## 19. 未决问题（需用户拍板）
- `Q2` §14.3 数据外发授权弹窗的文案与时机（新用户 / 升级用户各一次）。
- `Q3` §8.3 的衰减阈值（30 / 30 / 30 天、`hit_count ≥ 3`）是否照此定稿。
- `Q4` 书籍版权免责声明文案（§12.6：请支持正版书籍，所有用户行为均与本 app 及开发者无关）。
- `Q5` 断网降级时"只返回检索片段"的 UI 形态（列表 / 引用块 / 折叠）。
- `Q7` 记忆与方案的 JSON 导出格式细节。
- `Q15` BYOK 的备份风险：`allowBackup="false"`，还是加备份规则只排除 `agent`？

**r2 已拍板删除**（`§12.15`）：`Q1`（模板通过 → §5.1）、`Q16`（向量实现 → §7.3）、`Q17`（`ledger propose` → §6）、`Q18`（不自设超时 → §13）。
