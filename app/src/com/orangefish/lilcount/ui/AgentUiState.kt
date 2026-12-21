package com.orangefish.lilcount.ui
import com.orangefish.lilcount.agent.EffortLevel
import com.orangefish.lilcount.agent.QueuedMessage
import com.orangefish.lilcount.agent.SessionState
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.Locale
/**
 * agent 对话页唯一状态源（core §2.2）：消息、流式、确认卡队列、降级、仪表、key 状态、错误。
 * 只由 `__agentDelta` / `__agentDone` / `__agentConfirm` / `__agentDegraded` 驱动；本地输入不改写消息列表。
 * 纯 Kotlin（无 Android 依赖），便于 JVM 单测。
 */
data class HistoryItem(val sessionId: String, val title: String, val updatedAt: Long, val count: Int)
fun parseHistorySessions(json: String): List<HistoryItem> {
    val out = ArrayList<HistoryItem>()
    val arr = try { JSONObject(json).optJSONArray("sessions") } catch (_: Exception) { null } ?: return out
    for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        val sid = o.optString("sessionId", "")
        if (sid.isEmpty()) continue
        val title = o.optString("title", "").ifEmpty { "新对话" }
        out.add(HistoryItem(sid, title, o.optLong("updatedAt", 0L), o.optInt("count", 0)))
    }
    return out
}
fun historyTime(ts: Long, now: Long): String {
    val c = Calendar.getInstance().apply { timeInMillis = ts }
    val n = Calendar.getInstance().apply { timeInMillis = now }
    val hhmm = String.format(Locale.US, "%02d:%02d", c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE))
    val sameYear = c.get(Calendar.YEAR) == n.get(Calendar.YEAR)
    if (sameYear && c.get(Calendar.DAY_OF_YEAR) == n.get(Calendar.DAY_OF_YEAR)) return hhmm
    val y = Calendar.getInstance().apply { timeInMillis = now; add(Calendar.DAY_OF_YEAR, -1) }
    if (c.get(Calendar.YEAR) == y.get(Calendar.YEAR) && c.get(Calendar.DAY_OF_YEAR) == y.get(Calendar.DAY_OF_YEAR))
        return "昨天 $hhmm"
    if (sameYear) return String.format(Locale.US, "%02d-%02d", c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))
    return String.format(Locale.US, "%04d-%02d-%02d", c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))
}
enum class PromptSheet { NONE, MODEL, EFFORT, AT, SLASH, QUICK }
enum class SendMode { DISABLED, SEND, STOP, QUEUE }
enum class QuickKind { AT, SLASH, ATTACH }
data class PromptUiState(
    var input: String = "",
    var sheet: PromptSheet = PromptSheet.NONE,
    var selectedIndex: Int = 0,
    var effortDraft: EffortLevel? = null,
    var pulling: Boolean = false,
    var modelLabel: String = "",
    var effortLabel: String = "中",
    var busy: Boolean = false,
    var configured: Boolean = true,
    var configName: String = "",
    var defaultModel: String = "",
    var modelZero: Boolean = false
) {
    fun openSheet(sheet: PromptSheet) {
        this.sheet = sheet
        selectedIndex = 0
        if (sheet == PromptSheet.MODEL) modelZero = false
    }
    fun closeSheet() {
        sheet = PromptSheet.NONE
        selectedIndex = 0
    }
    fun select(index: Int, count: Int) {
        selectedIndex = if (count <= 0) 0 else index.coerceIn(0, count - 1)
    }
    fun moveSelection(delta: Int, count: Int) { select(selectedIndex + delta, count) }
    fun changePulling(value: Boolean) { pulling = value }
}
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
    val ts: Long = 0L,
    var runMs: Long = -1L
) {
    val isTool: Boolean get() = role == AgentRole.TOOL_CALL || role == AgentRole.TOOL_RESULT
    val isError: Boolean get() = role == AgentRole.TOOL_RESULT && toolResult.startsWith("ERROR")
}
enum class ThoughtStepKind { CALL, RESULT, ERROR, THINK }
enum class ThoughtStepStatus { RUNNING, DONE, ERROR }
data class ThoughtStep(
    val key: Long, val kind: ThoughtStepKind, val text: String,
    val sub: String = "", val status: ThoughtStepStatus = ThoughtStepStatus.DONE, val detail: String = ""
)
data class ThoughtLineData(val steps: List<ThoughtStep>, val running: Boolean, val elapsedMs: Long) {
    val canExpand: Boolean get() = steps.isNotEmpty()
}
sealed class AgentRow {
    abstract val key: Long
    data class Run(val anchor: AgentMessage, val items: List<AgentMessage>) : AgentRow() {
        override val key: Long get() = anchor.id
    }
    data class System(val msg: AgentMessage) : AgentRow() {
        override val key: Long get() = msg.id
    }
}
fun thoughtTime(ms: Long): String {
    val t = ((if (ms < 0) 0 else ms) + 50) / 100
    return if (t <= 600) "${t / 10}.${t % 10}s" else "${t / 600}分 ${(t % 600) / 10}.${t % 10}秒"
}
private fun firstLineOf(s: String): String {
    val i = s.indexOf('\n')
    val line = if (i < 0) s else s.substring(0, i)
    return if (line.length > 120) line.substring(0, 120) else line
}
private fun errorCodeOf(s: String): String {
    val rest = s.removePrefix("ERROR").trimStart()
    val end = rest.indexOfFirst { it == ':' || it.isWhitespace() }
    return (if (end < 0) rest else rest.substring(0, end)).ifEmpty { "工具" }
}
fun thoughtSteps(items: List<AgentMessage>, running: Boolean): List<ThoughtStep> {
    val out = ArrayList<ThoughtStep>()
    val consumed = HashSet<Int>()
    for ((i, m) in items.withIndex()) {
        when (m.role) {
            AgentRole.TOOL_CALL -> {
                var paired = false
                for (j in i + 1 until items.size) {
                    val r = items[j]
                    if (r.role == AgentRole.TOOL_RESULT && !consumed.contains(j) &&
                        (m.toolName.isEmpty() || r.toolName.isEmpty() || r.toolName == m.toolName)
                    ) {
                        consumed.add(j)
                        paired = true
                        break
                    }
                }
                val name = m.toolName.ifEmpty { "run" }
                val sub = name + if (m.toolArgs.isNotEmpty()) " · " + firstLineOf(m.toolArgs) else ""
                val status = if (paired) ThoughtStepStatus.DONE else ThoughtStepStatus.RUNNING
                out.add(ThoughtStep(m.id, ThoughtStepKind.CALL, "调用工具", sub, status, ""))
            }
            AgentRole.TOOL_RESULT -> if (m.isError) {
                out.add(ThoughtStep(m.id, ThoughtStepKind.ERROR, "出错", errorCodeOf(m.toolResult), ThoughtStepStatus.ERROR, m.toolResult))
            } else {
                val text = "返回" + if (m.toolRows >= 0) " ${m.toolRows} 条" else ""
                val sub = when {
                    m.toolMs >= 0 -> thoughtTime(m.toolMs)
                    m.cancelledAfter -> "已取消"
                    else -> ""
                }
                out.add(ThoughtStep(m.id, ThoughtStepKind.RESULT, text, sub, ThoughtStepStatus.DONE, m.toolResult))
            }
            else -> {}
        }
    }
    if (running) out.add(ThoughtStep(0L, ThoughtStepKind.THINK, "生成回答", status = ThoughtStepStatus.RUNNING))
    return out
}
fun finalAnswerOf(items: List<AgentMessage>): AgentMessage? {
    val lastTool = items.indexOfLast { it.role == AgentRole.TOOL_CALL || it.role == AgentRole.TOOL_RESULT }
    if (lastTool < 0) return items.lastOrNull { it.role == AgentRole.ASSISTANT }
    for (i in items.indices.reversed()) {
        if (i > lastTool && items[i].role == AgentRole.ASSISTANT) return items[i]
    }
    return null
}
fun agentRows(messages: List<AgentMessage>): List<AgentRow> {
    val out = ArrayList<AgentRow>()
    var anchor: AgentMessage? = null
    var items = ArrayList<AgentMessage>()
    fun flush() {
        val a = anchor ?: return
        out.add(AgentRow.Run(a, items))
        anchor = null
        items = ArrayList()
    }
    for (m in messages) {
        if (m.role == AgentRole.USER) {
            flush(); anchor = m
        } else if (anchor != null) {
            items.add(m)
        } else if (m.role == AgentRole.SYSTEM) {
            out.add(AgentRow.System(m))
        }
    }
    flush()
    return out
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
    var rowsGen: Int = 0
    var sessionModel: String = ""
    var sessionEffort: String = ""
    val prompt = PromptUiState()
    @set:JvmName("setQueueItems")
    var queue: List<QueuedMessage> = emptyList()
    fun applySession(s: SessionState, effectiveModel: String, effectiveEffort: String) {
        sessionModel = effectiveModel
        sessionEffort = effectiveEffort
        prompt.modelLabel = effectiveModel
        prompt.effortLabel = EffortLevel.parse(effectiveEffort)?.label ?: "中"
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
        rowsGen++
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
        rowsGen++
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
                rowsGen++
            }
            "usage" -> {
                flushPendingToLive()
                val note = o.optString("note", "")
                if (note.isNotEmpty()) {
                    messages.add(AgentMessage(nextId(), AgentRole.SYSTEM, note, ts = clock()))
                    rowsGen++
                }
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
            rowsGen++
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
        if (cur != null) messages.lastOrNull { it.role == AgentRole.USER }?.runMs = elapsed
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
        rowsGen++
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
        rowsGen++
        meter = null
        degraded = null
        error = null
        streaming = null
        runId = null
        stopRequested = false
        historyEmpty = false
        return true
    }
    /** 切到历史会话前清空对话内存态（agent-history §2.6）；busy 时拒绝且不动状态。 */
    fun resetForHistory(): Boolean {
        if (busy) return false
        messages.clear()
        seenHistory.clear()
        historyLoaded = false
        historyEmpty = true
        meter = null
        degraded = null
        error = null
        streaming = null
        runId = null
        stopRequested = false
        rowsGen++
        return true
    }
    /** 清空所有数据（C1）：把内存里的会话 / 仪表 / 降级 / 错误 / 流式 / 待确认队列一起归零。 */
    fun resetAll() {
        messages.clear()
        rowsGen++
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
        rowsGen++
    }
    /* ---------------- ThoughtLine ---------------- */
    fun rows(): List<AgentRow> = agentRows(messages)
    fun thoughtLineFor(row: AgentRow.Run): ThoughtLineData {
        val s = streaming
        val running = s != null && row.anchor.id == lastUserAnchorId()
        val elapsedMs = if (s != null && running) maxOf(0L, now() - s.startedAt) else row.anchor.runMs
        return ThoughtLineData(thoughtSteps(row.items, running), running, elapsedMs)
    }
    private fun lastUserAnchorId(): Long = messages.lastOrNull { it.role == AgentRole.USER }?.id ?: -1L
    /* ---------------- 解析小工具 ---------------- */
    private fun parse(json: String?): JSONObject? = try {
        if (json.isNullOrBlank()) null else JSONObject(json)
    } catch (_: Exception) {
        null
    }
    /** 工具结果首行里带回的行数（没有就 -1）：先看 JSON 字段，再回退正则。 */
    private fun parseRows(firstLine: String): Int {
        try {
            val o = JSONObject(firstLine)
            if (o.has("rows_returned") && !o.isNull("rows_returned")) {
                return o.optInt("rows_returned", -1)
            }
            if (o.has("n") && !o.isNull("n")) return o.optInt("n", -1)
            o.optJSONArray("hits")?.let { return it.length() }
        } catch (_: Exception) {
        }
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
