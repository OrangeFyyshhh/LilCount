package com.orangefish.lilcount.agent

import android.os.Handler
import android.os.Looper
import java.util.concurrent.atomic.AtomicBoolean
import org.json.JSONArray
import org.json.JSONObject

/**
 * 原生 → JS 的四个回推（名字固定，spec §2 桥表）。公开接口，`MainActivity` 直接实现。
 */
interface AgentSink {
    fun delta(json: String)
    fun done(json: String)
    fun confirm(json: String)
    fun degraded(json: String)
}

/**
 * 单轮编排（spec-s2 §2 / §4 / §6 / §10 / §11 / §13 / §15）：
 * 拼上下文 → 请求 → 边读边推文本 → 执行 `run` → 回传工具结果 → 再请求，直到没有工具调用。
 *
 * 硬约束都在这里：
 * - 同一时刻只允许 1 个 run，第二次 `E_BUSY`（§15）。
 * - 每轮 `run` 最多 12 次（`E_LIMIT`，§15）。
 * - 整轮（含全部工具调用）上限 = 读超时 × 3，超了强制结束并 `stop="timeout"`（§13）。
 * - 文本增量最多每 50ms 合并推一次（§4，唯一允许的缓冲）。
 * - 断网 / 超时 / key 失效只给检索片段，不生成任何新句子（§11）。
 */
internal class AgentLoop(
    private val prefs: AgentPrefs,
    private val svc: AgentServices,
    private val http: AgentHttp,
    private val sink: AgentSink,
    private val slot: String = SLOT_MAIN
) {

    private val ctxb = ContextBuilder(svc)
    private val tools = ToolRunner(svc, http)
    private val main = Handler(Looper.getMainLooper())

    @Volatile private var current: Run? = null
    private var seq = 0

    /** 正在跑的 run（桥 `agentSend` 立刻回 `runId`，正文在后台线程跑）。 */
    inner class Run(
        val id: String,
        val input: String,
        val model: String,
        val effort: String,
        val baseUrl: String,
        val sessionId: String,
        val workspace: String = WS_DEFAULT,
        val contextBlock: String = ""
    ) {
        val cancelled = AtomicBoolean(false)
        val pendingText = StringBuilder()
        @Volatile var flushScheduled = false
        @Volatile var closed = false
        @Volatile var open: AgentHttp.Open? = null
    }

    fun busy(): Boolean = current != null

    /**
     * 桥 `agentSend(text)`：立即返回 `{"runId":…}`；已有 run 时返回 `ERROR E_BUSY`。
     * 用户输入超过 8000 字截断并提示（§15）。
     */
    fun send(text: String): String = send(text, "")

    fun send(text: String, contextBlock: String): String {
        if (current != null) return agentError("E_BUSY", "上一轮还没结束")
        if (!prefs.configured()) {
            return agentError("E_SYNTAX", "还没配好模型", "先去设置里填 key 和模型名")
        }
        var body = text.trim()
        var truncatedInput = false
        if (body.length > MAX_INPUT) {
            body = body.substring(0, MAX_INPUT)
            truncatedInput = true
        }
        if (body.isEmpty()) return agentError("E_SYNTAX", "空输入")
        val sess = prefs.commitDraft(slot)
        val prefix = if (slot == SLOT_READER) "rr" else "r"
        val run = Run(
            prefix + System.currentTimeMillis() + "-" + (++seq), body,
            prefs.effectiveModel(sess.sessionId), prefs.effectiveEffort(sess.sessionId),
            prefs.baseUrl(prefs.provider()), sess.sessionId, prefs.workspaceOf(slot), contextBlock
        )
        current = run
        val t = Thread({ execute(run, truncatedInput) }, "lilcount-agent-run")
        t.isDaemon = true
        t.start()
        return JSONObject().put("runId", run.id).toString()
    }

    /** 桥 `agentCancel(runId)`：停流，已出文本保留（spec §2）。 */
    fun cancel(runId: String): String {
        val r = current ?: return "ok"
        if (runId.isNotEmpty() && runId != r.id) return "ok"
        r.cancelled.set(true)
        r.open?.close()
        return "ok"
    }

    /* ---------------- 主流程 ---------------- */

    private fun execute(run: Run, truncatedInput: Boolean) {
        val startedAt = System.currentTimeMillis()
        svc.sessionStart(run.id, startedAt, run.sessionId, run.workspace)
        var inTok = 0
        var outTok = 0
        var ctxTok = 0
        var stop = "done"
        var errLine: String? = null
        val toolNames = ArrayList<String>()
        var compacted = false
        var textOut = StringBuilder()

        try {
            svc.appendMessage(run.id, "user", run.input, null, startedAt)
            val isReader = slot == SLOT_READER
            val parsedCmd = if (isReader) null else UserCmd.parse(run.input)
            val baseRaw = parsedCmd?.args ?: run.input
            val requestText = if (isReader) (if (run.contextBlock.isBlank()) run.input else run.contextBlock)
                else parsedCmd?.let { UserCmd.expand(it) } ?: run.input
            var citationBlock = ""
            if (!isReader && baseRaw.contains('@')) {
                val books = prefs.bookRefs()
                val refs = BookCatalog.mentions(baseRaw, books)
                if (refs.isNotEmpty()) {
                    val q = BookCatalog.stripMentions(baseRaw, books)
                    val hits = if (q.isNotEmpty()) prefs.citationSnippets(refs.map { it.id }, q) else emptyList()
                    citationBlock = ctxb.citationBlock(refs, hits)
                }
            }
            if (truncatedInput) {
                emitDelta(run, JSONObject().put("kind", "usage").put("note", "输入超过 $MAX_INPUT 字，已截断"))
            }
            val readMs = prefs.timeoutMs()
            val deadline = startedAt + readMs.toLong() * 3
            tools.reset()   /* E_LIMIT 按「同一轮」计数（spec §15），不按每次请求 */
            val turns = ArrayList(ctxb.history(40, run.sessionId))
            val lastUser = turns.indexOfLast { it.role == "user" }
            if (lastUser >= 0) turns[lastUser] = turns[lastUser].copy(text = requestText)
            else turns.add(Turn("user", requestText))

            /* 85% 兜底压缩（§5.2）：默认关，只在超阈值时压一次 */
            var est = ctxb.estimateAll(turns)
            if (ctxb.needsCompact(est, prefs.ctxWindow()) && turns.size > 2) {
                val before = turns.size
                val summary = compact(turns, readMs, run.model)
                if (summary != null) {
                    turns.clear()
                    turns.add(Turn("user", "[早前对话摘要] " + summary))
                    compacted = true
                    est = ctxb.estimateAll(turns)
                    if (before == 0) compacted = false
                }
            }

            var round = 0
            while (true) {
                if (run.cancelled.get()) { stop = "cancelled"; break }
                val remain = deadline - System.currentTimeMillis()
                if (remain <= 0) { stop = "timeout"; break }

                val turnNo = ++round
                val gaugeLine = ctxb.gauge(est, prefs.ctxWindow(), inTok, outTok, System.currentTimeMillis() - startedAt, toolNames, compacted)
                val req = ChatRequest(
                    model = run.model,
                    system = ctxb.systemText() + citationBlock + "\n\n" + gaugeLine,
                    turns = turns.toList(),
                    maxTokens = prefs.maxTokens(),
                    toolName = "run",
                    toolDesc = tools.description,
                    toolSchema = ToolRunner.SCHEMA,
                    effort = run.effort,
                    baseUrl = run.baseUrl
                )
                ctxTok = est
                val res = streamOnce(run, req, minOf(remain, readMs.toLong()).toInt(), readMs)
                if (res.text.isNotEmpty()) textOut.append(res.text)
                if (res.inTok > 0) inTok = res.inTok
                if (res.outTok > 0) outTok = res.outTok

                if (res.failure != null) {
                    /* 失败：已出文本保留，按 §11 分流 */
                    stop = res.failure.stop
                    errLine = res.failure.message
                    if (stop == "cancelled" && res.text.isNotEmpty()) {
                        svc.appendMessage(run.id, "assistant", res.text, null, System.currentTimeMillis())
                    }
                    break
                }

                if (res.toolCalls.isEmpty()) {
                    stop = if (res.truncated) "truncated" else "done"
                    if (res.text.isEmpty() && textOut.isEmpty()) {
                        /* §15：模型返回空文本且无工具调用 → 显示「这次没有回答」，不重试 */
                        errLine = "这次没有回答"
                    }
                    svc.appendMessage(run.id, "assistant", res.text, null, System.currentTimeMillis())
                    break
                }

                /* 工具轮：回显 assistant 的调用，再逐个执行 */
                val toolJson = JSONArray()
                val results = ArrayList<Turn>()
                for (c in res.toolCalls) {
                    toolJson.put(JSONObject().put("id", c.id).put("name", c.name).put("args", c.args))
                }
                turns.add(Turn("assistant", res.text, res.toolCalls))
                svc.appendMessage(run.id, "assistant", res.text, toolJson.toString(), System.currentTimeMillis())
                for (c in res.toolCalls) {
                    if (run.cancelled.get()) break
                    toolNames.add(toolNameOf(c.name))
                    val rawArgs = c.args.ifEmpty { "{}" }
                    val argsObj = try { JSONObject(rawArgs) } catch (_: Exception) { null }
                    val out = if (argsObj == null) {
                        agentError("E_SYNTAX", "run 参数不是合法 JSON：$rawArgs", "参数必须是 {\"cmd\":\"…\"}")
                    } else {
                        tools.run(argsObj.optString("cmd", ""), run.id, turnNo)
                    }
                    emitDelta(
                        run,
                        JSONObject().put("kind", "tool")
                            .put("tool", toolNameOf(c.name))
                            .put("text", firstLine(out))
                    )
                    results.add(Turn("tool", out, toolCallId = c.id, toolName = c.name))
                    pushCards(run)
                    if (out.startsWith("ERROR E_LIMIT")) { stop = "limit"; break }
                }
                turns.addAll(results)
                if (stop == "limit") break
                if (run.cancelled.get()) { stop = "cancelled"; break }
                if (System.currentTimeMillis() > deadline) { stop = "timeout"; break }
            }
        } catch (e: Throwable) {
            stop = "degraded"
            errLine = e.javaClass.simpleName + ": " + (e.message ?: "")
        } finally {
            flush(run)
            val pending = svc.pendingCards()
            val endedAt = System.currentTimeMillis()
            val toolsJson = JSONArray(toolNames).toString()
            svc.sessionEnd(run.id, if (pending > 0) "awaiting_confirm" else stop, inTok, outTok, ctxTok, toolsJson)
            if (textOut.isNotEmpty()) {
                /* 会话表已有逐轮 assistant 落盘；这里不重复写整段 */
            }
            val done = JSONObject()
                .put("runId", run.id)
                .put("ok", stop == "done" || stop == "truncated" || stop == "cancelled")
                .put("stop", stop)
                .put(
                    "usage", JSONObject()
                        .put("in", inTok).put("out", outTok).put("ctx", ctxTok)
                )
                .put("tools", JSONArray(toolNames))
                .put("pending", pending)
            if (errLine != null) done.put("error", errLine)
            if (stop == "degraded" || stop == "timeout") {
                emitDegraded(run, if (stop == "timeout") "timeout" else "offline", errLine)
            }
            run.closed = true
            current = null
            sink.done(done.toString())
            if (endedAt - startedAt > 0) {
                /* 主动指正：只在本轮确实写了数据时跑（确认卡接受时 W2 自己跑，这里补静默一次） */
                try { svc.proactiveAfterWrite() } catch (_: Exception) {}
            }
        }
    }

    /* ---------------- 一次流式请求 ---------------- */

    private class Failure(val stop: String, val message: String, val degrade: Boolean)

    private class StreamResult(
        val text: String,
        val toolCalls: List<ToolCall>,
        val inTok: Int,
        val outTok: Int,
        val truncated: Boolean,
        val failure: Failure?
    )

    private fun streamOnce(run: Run, req: ChatRequest, readMs: Int, userReadMs: Int): StreamResult {
        val provider = Provider.of(prefs.provider())
        val id = provider.id
        val url = AgentHttp.joinPath(run.baseUrl, provider.path)
        if (!prefs.urlAllowed(url)) {
            return StreamResult(
                "", emptyList(), 0, 0, false,
                Failure("degraded", "明文 http 只允许局域网地址，且需先在设置里开启", true)
            )
        }
        provider.reset()
        var body: String
        try {
            body = provider.body(req)
        } catch (e: Exception) {
            return StreamResult("", emptyList(), 0, 0, false, Failure("degraded", "请求拼装失败：" + e.message, true))
        }
        var attempt = 0
        while (true) {
            val sb = StringBuilder()
            val calls = LinkedHashMap<String, ToolCall>()
            val argBuf = HashMap<String, StringBuilder>()
            var inTok = 0
            var outTok = 0
            var sawTerminal = false
            var truncated = false
            var stopReason = ""
            var failure: Failure? = null
            var open: AgentHttp.Open? = null
            try {
                open = http.open(url, "POST", provider.headers(prefs.key(id)), body, AgentHttp.CONNECT_MS, userReadMs)
                run.open = open
                if (run.cancelled.get()) open.close()
                val code = open.code
                val ctype = open.contentType.lowercase()
                if (code >= 400) {
                    val raw = open.text()
                    val msg = provider.errorText(raw)
                    failure = when {
                        code == 401 || code == 403 -> {
                            prefs.flag("agent.keyInvalid", true)
                            Failure("degraded", "模型 key 失效（HTTP $code）：$msg", true)
                        }
                        code == 429 -> {
                            prefs.flag("agent.lastRateLimitedAt", System.currentTimeMillis())
                            Failure("degraded", "请求太频繁（HTTP 429）：$msg", true)
                        }
                        code >= 500 -> {
                            if (attempt == 0 && sb.isEmpty()) {
                                attempt++
                                Failure("retry", "服务端错误（HTTP $code）：$msg", false)
                            } else Failure("degraded", "服务端错误（HTTP $code）：$msg", true)
                        }
                        else -> Failure("error", "请求被拒（HTTP $code）：$msg", true)
                    }
                } else if (!ctype.contains("text/event-stream")) {
                    /* §4：非 SSE 响应按 JSON 错误体走 §11，不当作流 */
                    val raw = open.text()
                    failure = Failure("error", "不是流式响应：${provider.errorText(raw)}", true)
                } else {
                    val sse = SseReader()
                    val timedOut = open.lines(readMs) { line ->
                        if (run.cancelled.get()) return@lines
                        val ev = sse.line(line) ?: return@lines
                        if (sse.overflow) { truncated = true; return@lines }
                        if (provider.isTerminal(ev)) { sawTerminal = true; return@lines }
                        for (d in provider.onEvent(ev)) {
                            when (d) {
                                is Delta.Text -> {
                                    sb.append(d.s)
                                    queueText(run, d.s)
                                }
                                is Delta.ToolStart -> {
                                    val cur = calls[d.callId]
                                    calls[d.callId] = ToolCall(d.callId, d.name, cur?.args ?: "")
                                }
                                is Delta.ToolArgs -> {
                                    argBuf.getOrPut(d.callId) { StringBuilder() }.append(d.json)
                                    val cur = calls[d.callId] ?: ToolCall(d.callId, "", "")
                                    calls[d.callId] = cur.copy(args = argBuf[d.callId].toString())
                                }
                                is Delta.Usage -> {
                                    if (d.input > 0) inTok = d.input
                                    if (d.output > 0) outTok = d.output
                                }
                                is Delta.Stop -> stopReason = d.reason
                            }
                        }
                    }
                    if (timedOut) failure = Failure("timeout", "读超时（${readMs}ms 没有新数据）", true)
                    else if (!sawTerminal && failure == null) {
                        /* §4 半开 / 代理截断：没有结束标记就 EOF → 保留已出文本，truncated，不重试 */
                        truncated = true
                    }
                }
            } catch (e: AgentHttp.NetFail) {
                failure = if (e.kind == "E_TIMEOUT") Failure("timeout", e.message ?: "超时", true)
                else Failure("degraded", e.message ?: "网络失败", true)
            } catch (e: Exception) {
                failure = Failure("degraded", e.javaClass.simpleName + ": " + (e.message ?: ""), true)
            } finally {
                if (run.open === open) run.open = null
                open?.close()
                flush(run)
            }

            if (run.cancelled.get()) {
                return StreamResult(sb.toString(), emptyList(), inTok, outTok, false, Failure("cancelled", "已取消", false))
            }
            if (failure?.stop == "retry") {
                /* §11：5xx 且未出文本时重试 1 次 */
                continue
            }
            if (failure != null) return StreamResult(sb.toString(), emptyList(), inTok, outTok, truncated, failure)
            if (stopReason == "length" || stopReason == "max_tokens") truncated = true
            val list = calls.values.filter { it.name.isNotEmpty() }
            return StreamResult(sb.toString(), list, inTok, outTok, truncated, null)
        }
    }

    /** 85% 兜底压缩：同一模型再请求一次，要一段不超过 300 字的事实摘要。 */
    private fun compact(turns: List<Turn>, readMs: Int, model: String): String? {
        val provider = Provider.of(prefs.provider())
        val id = provider.id
        val req = ChatRequest(
            model = model,
            system = ctxb.compactSystem,
            turns = listOf(Turn("user", ctxb.compactInput(turns))),
            maxTokens = 600,
            toolName = "run",
            toolDesc = tools.description,
            toolSchema = ToolRunner.SCHEMA
        )
        provider.reset()
        val body = try { provider.body(req) } catch (_: Exception) { return null }
        val url = AgentHttp.joinPath(prefs.baseUrl(id), provider.path)
        if (!prefs.urlAllowed(url)) return null
        val sb = StringBuilder()
        var open: AgentHttp.Open? = null
        try {
            open = http.open(
                url, "POST",
                provider.headers(prefs.key(id)), body, AgentHttp.CONNECT_MS, readMs
            )
            if (open.code >= 400) return null
            if (!open.contentType.lowercase().contains("text/event-stream")) return null
            val sse = SseReader()
            open.lines(readMs) { line ->
                val ev = sse.line(line) ?: return@lines
                if (provider.isTerminal(ev)) return@lines
                for (d in provider.onEvent(ev)) if (d is Delta.Text) sb.append(d.s)
            }
        } catch (_: Exception) {
            return null
        } finally {
            open?.close()
        }
        val s = sb.toString().trim()
        return if (s.isEmpty()) null else s
    }

    /* ---------------- 文本合流（§4：最多每 50ms 一次） ---------------- */

    private fun queueText(run: Run, s: String) {
        synchronized(run.pendingText) { run.pendingText.append(s) }
        if (run.flushScheduled) return
        run.flushScheduled = true
        main.postDelayed({ run.flushScheduled = false; flush(run) }, FLUSH_MS)
    }

    private fun flush(run: Run) {
        val s = synchronized(run.pendingText) {
            if (run.pendingText.isEmpty()) return
            val v = run.pendingText.toString()
            run.pendingText.setLength(0)
            v
        }
        emitDelta(run, JSONObject().put("kind", "text").put("text", s))
    }

    private fun emitDelta(run: Run, extra: JSONObject) {
        val o = JSONObject().put("runId", run.id)
        val keys = extra.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            o.put(k, extra.opt(k))
        }
        sink.delta(o.toString())
    }

    /** 把新登记的确认卡推给网页（一张一个 `__agentConfirm`，spec §10 一次一卡）。 */
    private fun pushCards(run: Run) {
        val json = try { svc.cardsJson() } catch (_: Exception) { return }
        val arr = try { JSONObject(json).optJSONArray("cards") } catch (_: Exception) { null } ?: return
        for (i in 0 until arr.length()) {
            val c = arr.optJSONObject(i) ?: continue
            val id = c.optString("cardId", "")
            if (id.isEmpty() || pushed.contains(id)) continue
            pushed.add(id)
            sink.confirm(c.put("runId", run.id).toString())
        }
    }

    private val pushed = HashSet<String>()

    /** §11 检索片段：关键词 → book_fts 3 条 + v_month 最近 3 个月；不生成任何新句子。 */
    private fun emitDegraded(run: Run, reason: String, detail: String?) {
        val snippets = JSONArray()
        val kw = keywords(run.input)
        if (kw.isNotEmpty()) {
            val r = try { svc.bookSearch(kw.joinToString(" "), false) } catch (_: Exception) { null }
            if (r != null && !r.startsWith("ERROR")) {
                try {
                    val hits = JSONObject(r).optJSONArray("hits")
                    if (hits != null) {
                        var n = 0
                        for (i in 0 until hits.length()) {
                            if (n >= 3) break
                            val h = hits.optJSONObject(i) ?: continue
                            snippets.put(
                                JSONObject()
                                    .put("src", "书 · " + h.optString("title", h.optString("book", "")) + " 第 " + h.optInt("chapter", 0) + " 章")
                                    .put("text", h.optString("snippet", ""))
                            )
                            n++
                        }
                    }
                } catch (_: Exception) {}
            }
        }
        val m = try {
            svc.sql("select month, expense_yuan, income_yuan, save_yuan, n from v_month order by month desc limit 3")
        } catch (_: Exception) { null }
        if (m != null && !m.startsWith("ERROR")) {
            try {
                val mo = JSONObject(m)
                val rows = mo.optJSONArray("rows")
                val cols = mo.optJSONArray("columns")
                val colIdx = HashMap<String, Int>()
                if (cols != null) for (j in 0 until cols.length()) colIdx[cols.optString(j, "")] = j
                fun addSnippet(month: String, expense: Double, income: Double, save: Double, n: Int) {
                    snippets.put(
                        JSONObject()
                            .put("src", "账本 · " + month)
                            .put(
                                "text", "支出 " + expense + " · 收入 " + income +
                                    " · 存钱 " + save + " · " + n + " 笔"
                            )
                    )
                }
                if (rows != null) {
                    for (i in 0 until rows.length()) {
                        val arr = rows.optJSONArray(i)
                        if (arr != null) {
                            fun cell(name: String, pos: Int): Any? {
                                val j = colIdx[name] ?: (if (colIdx.isEmpty()) pos else return null)
                                if (j < 0 || j >= arr.length()) return null
                                val v = arr.opt(j)
                                return if (v == null || v == JSONObject.NULL) null else v
                            }
                            fun num(name: String, pos: Int): Double = when (val v = cell(name, pos)) {
                                is Number -> v.toDouble()
                                is String -> v.toDoubleOrNull() ?: 0.0
                                else -> 0.0
                            }
                            addSnippet(
                                cell("month", 0)?.toString().orEmpty(),
                                num("expense_yuan", 1), num("income_yuan", 2),
                                num("save_yuan", 3), num("n", 4).toInt()
                            )
                        } else {
                            val o = rows.optJSONObject(i) ?: continue
                            addSnippet(
                                o.optString("month", ""),
                                o.optDouble("expense_yuan", 0.0), o.optDouble("income_yuan", 0.0),
                                o.optDouble("save_yuan", 0.0), o.optInt("n", 0)
                            )
                        }
                    }
                }
            } catch (_: Exception) {}
        }
        val o = JSONObject().put("runId", run.id).put("reason", reason).put("snippets", snippets)
        if (detail != null) o.put("error", detail)
        sink.degraded(o.toString())
    }

    /** 关键词（§11）：CJK 连续串切 2 字 bigram + 长度 ≥3 的 ASCII 词，最多 6 个。 */
    private fun keywords(text: String): List<String> {
        val out = LinkedHashSet<String>()
        val ascii = StringBuilder()
        var cjkRun = StringBuilder()
        fun flushAscii() {
            if (ascii.length >= 3) out.add(ascii.toString().lowercase())
            ascii.setLength(0)
        }
        fun flushCjk() {
            val s = cjkRun.toString()
            if (s.length == 2) out.add(s)
            else if (s.length > 2) for (i in 0 until s.length - 1) {
                out.add(s.substring(i, i + 2))
                if (out.size >= 6) break
            }
            cjkRun = StringBuilder()
        }
        for (ch in text) {
            if (isCjk(ch)) {
                flushAscii()
                cjkRun.append(ch)
            } else if (ch.isLetterOrDigit()) {
                flushCjk()
                ascii.append(ch)
            } else {
                flushAscii()
                flushCjk()
            }
            if (out.size >= 6) break
        }
        flushAscii()
        flushCjk()
        return out.take(6)
    }

    private fun isCjk(ch: Char): Boolean {
        val c = ch.code
        return (c in 0x3000..0x303F) || (c in 0x3400..0x4DBF) || (c in 0x4E00..0x9FFF) ||
            (c in 0xF900..0xFAFF) || (c in 0xFF00..0xFFEF)
    }

    private fun toolNameOf(name: String): String = if (name.isEmpty()) "run" else name

    private fun firstLine(s: String): String {
        val i = s.indexOf('\n')
        val t = if (i < 0) s else s.substring(0, i)
        return if (t.length > 120) t.substring(0, 120) else t
    }

    companion object {
        const val MAX_INPUT = 8000
        const val FLUSH_MS = 50L
    }
}
