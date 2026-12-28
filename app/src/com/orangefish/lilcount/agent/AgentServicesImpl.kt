package com.orangefish.lilcount.agent

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.orangefish.lilcount.DataStore
import com.orangefish.lilcount.SqlTool
import org.json.JSONArray
import org.json.JSONObject

/** spec §6 的错误回传格式：`ERROR <code>: <原文>` + `hint: <一行>`。 */
internal fun agentError(code: String, msg: String, hint: String = ""): String =
    "ERROR $code: $msg" + if (hint.isEmpty()) "" else "\nhint: $hint"

internal fun prefText(db: SQLiteDatabase, key: String, def: String): String =
    db.rawQuery("SELECT value FROM pref WHERE key=?", arrayOf(key)).use { c ->
        if (c.moveToFirst() && !c.isNull(0)) {
            val raw = c.getString(0)
            /* pref.value 是 JSON.stringify 文本：字符串带引号，布尔/数字裸文本（S1 §3.2.5） */
            if (raw.length >= 2 && raw.startsWith("\"") && raw.endsWith("\"")) {
                try { return JSONArray("[$raw]").getString(0) } catch (_: Exception) {}
            }
            raw
        } else def
    }

internal fun prefBool(db: SQLiteDatabase, key: String, def: Boolean): Boolean {
    val v = prefText(db, key, if (def) "true" else "false")
    return when (v) {
        "true" -> true
        "false" -> false
        else -> def
    }
}

internal fun prefInt(db: SQLiteDatabase, key: String, def: Int): Int =
    prefText(db, key, def.toString()).toIntOrNull() ?: def

/**
 * [AgentServices] 的唯一实现（split §2 接缝）。
 *
 * 所有落库动作都经 [DataStore.withDb]（同一条写连接、同一把锁）；`ds == null`（未就绪 / 测试未建库）
 * 时读接口返回 `E_DENY`，写接口安静丢弃，不崩。
 */
internal class AgentServicesImpl(
    private val ctx: Context,
    embedder: (List<String>) -> List<FloatArray>?,
    private val ds: DataStore?
) : AgentServices {

    private val session = SessionStore(ds)
    private val memory = MemoryStore(ds)
    private val library = LibraryStore(ctx, ds, embedder)
    private val proposal = ProposalStore(ds)
    private val proactive = ProactiveStore(ds)
    private val cards = CardRegistry(ds, memory, proposal, proactive)

    /* ---------------- 会话（§5.4） ---------------- */

    override fun sessionStart(runId: String, at: Long) = session.start(runId, at)

    override fun sessionStart(runId: String, at: Long, sessionId: String?) =
        session.start(runId, at, sessionId ?: "legacy")

    override fun sessionEnd(runId: String, stop: String, inTok: Int, outTok: Int, ctxTok: Int, toolsJson: String) =
        session.end(runId, stop, inTok, outTok, ctxTok, toolsJson)

    override fun appendMessage(runId: String, role: String, content: String, toolJson: String?, at: Long) =
        session.append(runId, role, content, toolJson, at)

    override fun recentMessages(limit: Int): String = session.recent(limit)

    override fun recentMessages(limit: Int, sessionId: String?): String = session.recent(limit, sessionId)

    override fun historySessions(limit: Int, offset: Int): String = session.sessions(limit, offset)

    override fun sessionStart(runId: String, at: Long, sessionId: String?, workspace: String) =
        session.start(runId, at, sessionId ?: "legacy", normWorkspace(workspace))

    override fun historySessions(limit: Int, offset: Int, workspace: String): String =
        session.sessions(limit, offset, normWorkspace(workspace))

    override fun workspaces(): List<String> = session.workspaces()

    override fun workspaceOfSession(sessionId: String): String? = session.workspaceOfSession(sessionId)

    /* ---------------- 工具（§6） ---------------- */

    /** spec §6 `sql`：复用 S1 的 [SqlTool.run]（白名单已含 S2 的 memory / proposal / book_*）。 */
    override fun sql(query: String): String {
        val dbFile = ds?.dbFile ?: return agentError("E_DENY", "数据层未就绪（local 模式或迁移未完成）", SqlTool.HINT)
        val ready = ds.withDb { true } ?: return agentError(
            "E_DENY", "数据层未就绪（local 模式或迁移未完成）", SqlTool.HINT
        )
        if (ready != true) return agentError("E_DENY", "数据层未就绪", SqlTool.HINT)
        return SqlTool.run(dbFile, query)
    }

    override fun ledgerPropose(json: String, runId: String, turn: Int): String =
        cards.addLedger(json, runId, turn)

    override fun memoryRecall(id: String): String = memory.recall(id)

    override fun memoryPropose(text: String, runId: String, turn: Int): String =
        cards.addMemory(text, runId, turn)

    override fun memoryProfile(): String = memory.profile(ctx)

    override fun memoryDecay(now: Long): Int = memory.decay(now)

    override fun bookSearch(query: String, semantic: Boolean): String = library.search(query, semantic)

    override fun bookRead(bookId: String, chapter: Int, start: Int, end: Int): String =
        library.read(bookId, chapter, start, end)

    override fun bookIndexStatus(): String = library.statusJson()

    override fun enqueueBookIndex(bookId: String) = library.enqueue(bookId)

    override fun dropBookIndex(bookId: String) {
        ds?.withDb { db ->
            db.beginTransactionNonExclusive()
            try {
                library.dropBookRows(db, bookId)
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
            true
        }
    }

    override fun proposalShow(): String = proposal.show()

    override fun proposalPropose(json: String, runId: String, turn: Int): String =
        cards.addProposal(json, runId, turn)

    /* ---------------- 确认卡（§10） ---------------- */

    override fun pendingCards(): Int = cards.pending()

    override fun confirmResolve(cardId: String, button: String): String = cards.resolve(cardId, button)

    /* ---------------- 主动指正（§12） ---------------- */

    override fun proactiveAfterWrite(): String? = proactive.afterWrite()

    /* ---------------- 测试 / 自检可见 ---------------- */

    internal fun pendingCardsJson(): String = cards.snapshot()

    internal fun clearPendingCards() = cards.clear()

    internal fun bookDeleteCard(bookId: String, title: String): String = cards.addBookDelete(bookId, title)

    internal fun unreadBadges(): Int = proactive.unread()

    internal fun memoryCount(state: String): Int = memory.count(state)

    internal fun proposalVersion(): Int = proposal.version()

    internal fun proposalRevs(): Int = proposal.revCount()

    internal fun plainText(html: String): String = library.plainText(html)

    internal fun chunkText(text: String): List<LibraryStore.Chunk> = library.chunk(text)

    internal fun dropBookRows(db: SQLiteDatabase, bookId: String) = library.dropBookRows(db, bookId)
}

/** 供测试构造（不经过 [AgentServicesFactory] 的 DataStore.agentHost 兜底）。 */
internal fun createForTest(
    ctx: Context,
    ds: DataStore?,
    embedder: (List<String>) -> List<FloatArray>? = { null }
): AgentServicesImpl = AgentServicesImpl(ctx, embedder, ds)

/** 卡快照（W1 需要把内存里的卡补推给刚重载的 WebView；S2 只读，不落盘）。 */
internal fun AgentServices.cardsJson(): String =
    (this as? AgentServicesImpl)?.pendingCardsJson() ?: JSONObject().put("cards", JSONArray()).toString()
