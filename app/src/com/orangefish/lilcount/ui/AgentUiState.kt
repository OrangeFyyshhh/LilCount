package com.orangefish.lilcount.ui
import com.orangefish.lilcount.agent.QueuedMessage
import com.orangefish.lilcount.agent.SessionState
import org.json.JSONArray
import org.json.JSONObject
/**
 * agent 对话页唯一状态源（core §2.2）：消息、流式、确认卡队列、降级、仪表、key 状态、错误。
 * 只由 `__agentDelta` / `__agentDone` / `__agentConfirm` / `__agentDegraded` 驱动；本地输入不改写消息列表。
 * 纯 Kotlin（无 Android 依赖），便于 JVM 单测。
 */
enum class AgentRole { USER, ASSISTANT, TOOL_CALL, TOOL_RESULT, SYSTEM }
enum class AgentKeyState { MISSING, INVALID, OK }
enum class DegradeReason { OFFLINE, TIMEOUT, KEY_INVALID, RATE_LIMITED }
enum class ConfirmStatus { PENDING, SUBMITTING, FAILED, DONE }
data class AgentSource(
    val label: String,
    val text: String,
    val bookId: String = "",
    val chapter: Int = 0,
    val offset: Int = 0
)
data class AgentMessage(
    val id: Long,
    val role: AgentRole,
    var text: String,
    val toolName: String = "",
    val toolArgs: String = "",
    val toolResult: String = "",
    val toolRows: Int = -1,
    val toolMs: Long = -1,
    var streaming: Boolean = false,
    var stopped: Boolean = false,
    var unfinished: Boolean = false,
    var cancelledAfter: Boolean = false,
    var unsaved: Boolean = false,
    var copyable: Boolean = false,
    val sources: List<AgentSource> = emptyList(),
    val ts: Long = 0L
) {
    val isTool: Boolean get() = role == AgentRole.TOOL_CALL || role == AgentRole.TOOL_RESULT
}
data class StreamingState(
    val runId: String,
    val startedAt: Long,
    var chars: Int = 0,
    var firstTokenAt: Long = 0L,
    var lastDeltaAt: Long = 0L,
    val pending: StringBuilder = StringBuilder(),
    val tools: MutableList<String> = ArrayList()
)
data class MeterState(
    val ctx: Int,
    val ctxWindow: Int,
    val inTok: Int,
    val outTok: Int,
    val ms: Long,
    val tools: List<String>,
    val compacted: Boolean,
    val stop: String
)
data class ConfirmButton(val id: String, val label: String, val primary: Boolean)
data class ConfirmCardData(
    val cardId: String,
    val kind: String,
    val title: String,
    val diff: String,
    val reason: String,
    val source: String,
    val buttons: List<ConfirmButton>,
    val runId: String = ""
) {
    fun labelOf(id: String): String = buttons.firstOrNull { it.id == id }?.label ?: id
}
data class DegradedState(
    val reason: DegradeReason,
    val snippets: List<AgentSource> = emptyList(),
    val error: String? = null,
    val dismissible: Boolean = false,
    val retryAt: Long = 0L
)
class AgentUiState(private val clock: () -> Long = { System.currentTimeMillis() }) {
    companion object {
        const val CONFIRM_MAX = 3
        const val RATE_LIMIT_DEFAULT_MS = 30_000L
    }
    val messages = ArrayList<AgentMessage>()
    var streaming: StreamingState? = null
        private set
    var busy: Boolean = false
        private set
    var runId: String? = null
        private set
    var meter: MeterState? = null
        private set
    var degraded: DegradedState? = null
        private set
    var error: String? = null
        private set
    var keyState: AgentKeyState = AgentKeyState.MISSING
        private set
    var configured: Boolean = false
        private set
    var model: String = ""
        private set
    var sessionModel: String = ""
    var sessionEffort: String = ""
    @set:JvmName("setQueueItems")
    var queue: List<QueuedMessage> = emptyList()
    fun applySession(s: SessionState, effectiveModel: String, effectiveEffort: String) {
        sessionModel = effectiveModel
        sessionEffort = effectiveEffort
    }
    fun setQueue(items: List<QueuedMessage>) { queue = items }
    var ctxWindow: Int = 128_000
        private set
    var libraryEmpty: Boolean = false
        private set
    var consentNeeded: Boolean = false
        private set
    var historyEmpty: Boolean = true
        private set
    val confirmQueue = ArrayDeque<ConfirmCardData>()
    var currentConfirm: ConfirmCardData? = null
        private set
    var confirmStatus: ConfirmStatus = ConfirmStatus.PENDING
        private set
    var confirmError: String? = null
        private set
    var lastUserInput: String = ""
        private set
    var stopRequested: Boolean = false
        private set
    private var seq = 0L
    private val seenHistory = HashSet<String>()
    private var historyLoaded = false
    private fun nextId(): Long = ++seq
    fun now(): Long = clock()
    /* ---------------- 设置面 ---------------- */
    fun applySettings(
        configured: Boolean,
        keyInvalid: Boolean,
        ctxWindow: Int,
        libraryEmpty: Boolean,
        consent: Boolean,
        model: String = ""
    ) {
        this.configured = configured
        this.model = model.trim()
        this.ctxWindow = if (ctxWindow > 0) ctxWindow else 128_000
        this.libraryEmpty = libraryEmpty
        this.consentNeeded = !consent
        keyState = when {
            !configured -> AgentKeyState.MISSING
            keyInvalid -> AgentKeyState.INVALID
            else -> AgentKeyState.OK
        }
        if (keyInvalid && degraded?.reason != DegradeReason.KEY_INVALID) {
            degraded = DegradedState(DegradeReason.KEY_INVALID, dismissible = false)
        }
        if (!keyInvalid && degraded?.reason == DegradeReason.KEY_INVALID) degraded = null
    }
    fun markKeyInvalid() {
        keyState = AgentKeyState.INVALID
        degraded = DegradedState(DegradeReason.KEY_INVALID, dismissible = false)
    }
    fun clearKeyInvalid() {
        if (keyState == AgentKeyState.INVALID) keyState = if (configured) AgentKeyState.OK else AgentKeyState.MISSING
        if (degraded?.reason == DegradeReason.KEY_INVALID) degraded = null
    }
    fun consentGiven() { consentNeeded = false }
    /* ---------------- 历史 ---------------- */
    /** 从 `agentHistory(limit)` 的 JSON 合并消息；older=true 时把新增的旧消息插到最前。返回新增条数。 */
    fun loadHistory(json: String, older: Boolean): Int {
        // C4：首屏（!older）只在空状态加载一次；重建接回 retained 的会话已有本次新消息，
        // 不再从 DB 重取最新一页追加（否则会因未进 seenHistory 而重复且在末尾乱序）。
        if (!older && (historyLoaded || messages.isNotEmpty())) return 0
        val o = parse(json) ?: return 0
        val arr = o.optJSONArray("messages") ?: return 0
        val fresh = ArrayList<AgentMessage>()
        for (i in 0 until arr.length()) {
            val m = arr.optJSONObject(i) ?: continue
            val role = m.optString("role", "")
            val content = m.optString("content", "")
            val tool = if (m.isNull("tool")) "" else m.optString("tool", "")
            val ts = m.optLong("created_at", 0L)
            val key = "$role|$ts|${content.hashCode()}|${tool.hashCode()}"
            if (!seenHistory.add(key)) continue
            val msg = when (role) {
                "user" -> AgentMessage(nextId(), AgentRole.USER, content, ts = ts)
                "assistant" -> AgentMessage(nextId(), AgentRole.ASSISTANT, content, ts = ts)
                "tool" -> AgentMessage(
                    nextId(), AgentRole.TOOL_RESULT, content,
                    toolName = toolName(tool), toolResult = content, ts = ts
                )
                else -> continue
            }
            fresh.add(msg)
        }
        if (fresh.isEmpty()) {
            historyLoaded = true
            historyEmpty = messages.isEmpty()
            return 0
        }
        if (older) {
            for (i in fresh.indices.reversed()) messages.add(0, fresh[i])
        } else {
            messages.addAll(fresh)
        }
        historyLoaded = true
        historyEmpty = messages.isEmpty()
        return fresh.size
    }
    fun historyLoaded(): Boolean = historyLoaded
    fun historyCount(): Int = seenHistory.size
    private fun toolName(toolJson: String): String = try {
        val a = JSONArray(toolJson)
        if (a.length() > 0) a.optJSONObject(0)?.optString("name", "") ?: "" else ""
    } catch (_: Exception) {
        ""
    }
    /* ---------------- 发送 / 流式 ---------------- */
    /** 发送成功后立即上屏用户气泡并进入 busy；返回 null 表示成功，否则是错误码。 */
    fun beginSend(text: String, runId: String): String? {
        if (busy) return "E_BUSY"
        this.runId = runId
        busy = true
        stopRequested = false
        lastUserInput = text
        messages.add(AgentMessage(nextId(), AgentRole.USER, text, ts = clock()))
        streaming = StreamingState(runId, clock())
        return null
    }
    fun requestStop() {
        stopRequested = true
    }
    fun onDelta(json: String) {
        val o = parse(json) ?: return
        val rid = o.optString("runId", "")
        val cur = streaming
        if (cur == null || (rid.isNotEmpty() && rid != cur.runId) || (runId != null && rid.isNotEmpty() && rid != runId)) return
        cur.lastDeltaAt = clock()
        when (o.optString("kind", "")) {
            "text" -> {
                val t = o.optString("text", "")
                if (t.isNotEmpty()) cur.pending.append(t)
            }
            "tool" -> {
                flushPendingToLive()
                val name = o.optString("tool", "run")
                val out = o.optString("text", "")
                cur.tools.add(name)
                messages.add(
                    AgentMessage(
                        nextId(), AgentRole.TOOL_CALL,
                        "运行 $name", toolName = name, ts = clock()
                    )
                )
                val rows = parseRows(out)
                messages.add(
                    AgentMessage(
                        nextId(), AgentRole.TOOL_RESULT,
                        out, toolName = name, toolResult = out, toolRows = rows,
                        cancelledAfter = stopRequested, ts = clock()
                    )
                )
            }
            "usage" -> {
                flushPendingToLive()
                val note = o.optString("note", "")
                if (note.isNotEmpty()) messages.add(AgentMessage(nextId(), AgentRole.SYSTEM, note, ts = clock()))
            }
        }
    }
    /** 每帧最多一次：把同帧所有 delta 合并进当前气泡。返回是否有变化。 */
    fun flushPendingToLive(): Boolean {
        val cur = streaming ?: return false
        val text = synchronized(cur.pending) {
            if (cur.pending.isEmpty()) return false
            val s = cur.pending.toString()
            cur.pending.setLength(0)
            s
        }
        var live = messages.lastOrNull { it.role == AgentRole.ASSISTANT && it.streaming }
        if (live == null) {
            live = AgentMessage(nextId(), AgentRole.ASSISTANT, "", streaming = true, ts = clock())
            messages.add(live)
        }
        live.text += text
        cur.chars += text.length
        if (cur.firstTokenAt == 0L) cur.firstTokenAt = clock()
        return true
    }
    fun onDone(json: String) {
        val o = parse(json) ?: return
        flushPendingToLive()
        val cur = streaming
        val rid = o.optString("runId", "")
        if (runId != null && rid.isNotEmpty() && rid != runId) return
        val stop = o.optString("stop", "done")
        val live = messages.lastOrNull { it.role == AgentRole.ASSISTANT && it.streaming }
        live?.streaming = false
        if (stop == "cancelled") {
            if (live != null) live.stopped = true else addSystem("已停止")
        }
        if (stop == "timeout") live?.unfinished = true
        if (stop == "truncated") live?.unfinished = true
        val usage = o.optJSONObject("usage")
        val tools = ArrayList<String>()
        o.optJSONArray("tools")?.let { a -> for (i in 0 until a.length()) tools.add(a.optString(i, "")) }
        val elapsed = if (cur != null) maxOf(0L, clock() - cur.startedAt) else 0L
        if (usage != null && stop != "degraded" && stop != "timeout") {
            meter = MeterState(
                ctx = usage.optInt("ctx", 0),
                ctxWindow = ctxWindow,
                inTok = usage.optInt("in", 0),
                outTok = usage.optInt("out", 0),
                ms = elapsed,
                tools = tools,
                compacted = false,
                stop = stop
            )
        }
        val pending = o.optInt("pending", 0)
        if (pending > 0) messages.add(
            AgentMessage(nextId(), AgentRole.SYSTEM, "有 $pending 张确认卡等你点", ts = clock())
        )
        val err = if (o.isNull("error")) null else o.optString("error", "")
        if (!err.isNullOrBlank()) {
            when {
                stop == "timeout" || stop == "degraded" -> {
                    degraded = degradeFor(stop, err)
                }
                stop == "error" || stop == "done" || stop == "truncated" || stop == "limit" -> {
                    messages.add(
                        AgentMessage(
                            nextId(), AgentRole.SYSTEM, err,
                            copyable = true, ts = clock()
                        )
                    )
                }
            }
        }
        when (stop) {
            "timeout" -> if (degraded == null) degraded = DegradedState(DegradeReason.TIMEOUT)
            "degraded" -> if (degraded == null) degraded = degradeFor(stop, err)
            "truncated" -> messages.add(AgentMessage(nextId(), AgentRole.SYSTEM, "回答被截断了", ts = clock()))
            "limit" -> messages.add(AgentMessage(nextId(), AgentRole.SYSTEM, "这一轮工具调用太多了，停在这里", ts = clock()))
        }
        busy = false
        runId = null
        streaming = null
        stopRequested = false
    }
    private fun degradeFor(stop: String, err: String?): DegradedState {
        val e = err.orEmpty()
        val reason = when {
            e.contains("401") || e.contains("403") -> {
                keyState = AgentKeyState.INVALID
                DegradeReason.KEY_INVALID
            }
            e.contains("429") -> DegradeReason.RATE_LIMITED
            stop == "timeout" -> DegradeReason.TIMEOUT
            else -> DegradeReason.OFFLINE
        }
        val dismissible = reason == DegradeReason.RATE_LIMITED
        val retryAt = if (reason == DegradeReason.RATE_LIMITED) clock() + RATE_LIMIT_DEFAULT_MS else 0L
        val old = degraded
        return DegradedState(
            reason, if (old != null && old.reason == reason) old.snippets else emptyList(),
            e.ifBlank { old?.error }, dismissible, retryAt
        )
    }
    fun onDegraded(json: String) {
        val o = parse(json) ?: return
        val rawReason = o.optString("reason", "")
        val err = if (o.isNull("error")) null else o.optString("error", "")
        val reason = when {
            err != null && (err.contains("401") || err.contains("403")) -> {
                keyState = AgentKeyState.INVALID
                DegradeReason.KEY_INVALID
            }
            err != null && err.contains("429") -> DegradeReason.RATE_LIMITED
            rawReason == "timeout" -> DegradeReason.TIMEOUT
            else -> DegradeReason.OFFLINE
        }
        val snippets = ArrayList<AgentSource>()
        o.optJSONArray("snippets")?.let { a ->
            for (i in 0 until a.length()) {
                val s = a.optJSONObject(i) ?: continue
                snippets.add(AgentSource(s.optString("src", ""), s.optString("text", "")))
            }
        }
        degraded = DegradedState(
            reason, snippets, err,
            dismissible = reason == DegradeReason.RATE_LIMITED,
            retryAt = if (reason == DegradeReason.RATE_LIMITED) clock() + RATE_LIMIT_DEFAULT_MS else 0L
        )
    }
    fun dismissDegraded() {
        val d = degraded ?: return
        if (d.dismissible) degraded = null
    }
    fun retryDegraded() {
        degraded = null
    }
    /* ---------------- 确认卡 ---------------- */
    /** 登记一张卡；超过 3 张返回 E_TOOMANY。 */
    fun enqueueConfirm(json: String): String? {
        val o = parse(json) ?: return "E_SYNTAX"
        val cardId = o.optString("cardId", "")
        if (cardId.isEmpty()) return "E_SYNTAX"
        if (currentConfirm?.cardId == cardId || confirmQueue.any { it.cardId == cardId }) return null
        val total = (if (currentConfirm == null) 0 else 1) + confirmQueue.size
        if (total >= CONFIRM_MAX) {
            error = "E_TOOMANY: 待确认卡已有 $CONFIRM_MAX 张"
            return "E_TOOMANY"
        }
        val buttons = ArrayList<ConfirmButton>()
        o.optJSONArray("buttons")?.let { a ->
            for (i in 0 until a.length()) {
                val b = a.optJSONObject(i) ?: continue
                buttons.add(
                    ConfirmButton(
                        b.optString("id", ""),
                        b.optString("label", b.optString("id", "")),
                        b.optString("style", "") == "primary"
                    )
                )
            }
        }
        confirmQueue.add(
            ConfirmCardData(
                cardId, o.optString("kind", ""), o.optString("title", "确认一下"),
                o.optString("diff", ""), o.optString("reason", ""),
                o.optString("source", ""), buttons, o.optString("runId", "")
            )
        )
        if (currentConfirm == null) advanceConfirm()
        return null
    }
    fun advanceConfirm(): ConfirmCardData? {
        currentConfirm = if (confirmQueue.isEmpty()) null else confirmQueue.removeFirst()
        confirmStatus = ConfirmStatus.PENDING
        confirmError = null
        return currentConfirm
    }
    fun confirmSubmitting() {
        confirmStatus = ConfirmStatus.SUBMITTING
        confirmError = null
    }
    fun confirmFailed(message: String) {
        confirmStatus = ConfirmStatus.FAILED
        confirmError = message.ifBlank { "处理失败，再试一次" }
    }
    fun confirmDone() {
        confirmStatus = ConfirmStatus.DONE
    }
    fun remainingConfirms(): Int = confirmQueue.size
    /* ---------------- 新对话 ---------------- */
    fun newConversation(): Boolean {
        if (busy) return false
        messages.clear()
        meter = null
        degraded = null
        error = null
        streaming = null
        runId = null
        stopRequested = false
        historyEmpty = false
        return true
    }
    /** 清空所有数据（C1）：把内存里的会话 / 仪表 / 降级 / 错误 / 流式 / 待确认队列一起归零。 */
    fun resetAll() {
        messages.clear()
        streaming = null
        busy = false
        runId = null
        meter = null
        degraded = null
        error = null
        keyState = AgentKeyState.MISSING
        configured = false
        model = ""
        ctxWindow = 128_000
        libraryEmpty = false
        consentNeeded = false
        historyEmpty = true
        confirmQueue.clear()
        currentConfirm = null
        confirmStatus = ConfirmStatus.PENDING
        confirmError = null
        lastUserInput = ""
        stopRequested = false
        seenHistory.clear()
        historyLoaded = false
    }
    fun setError(text: String?) { error = text }
    fun addSystem(text: String) {
        if (text.isBlank()) return
        messages.add(AgentMessage(nextId(), AgentRole.SYSTEM, text, ts = clock()))
    }
    /* ---------------- 解析小工具 ---------------- */
    private fun parse(json: String?): JSONObject? = try {
        if (json.isNullOrBlank()) null else JSONObject(json)
    } catch (_: Exception) {
        null
    }
    /** 工具结果首行里带回的行数（没有就 -1）。 */
    private fun parseRows(firstLine: String): Int {
        val m = Regex("(\\d+)\\s*行").find(firstLine) ?: return -1
        return m.groupValues[1].toIntOrNull() ?: -1
    }
    /** 仪表数字：12.4k / 128k（整千不带小数），与 S2 §5.3 例子一致。 */
    fun kilo(n: Int): String {
        if (n < 1000) return n.toString()
        val v = n / 1000.0
        return if (v == Math.floor(v)) v.toInt().toString() + "k" else String.format(java.util.Locale.US, "%.1fk", v)
    }
}
