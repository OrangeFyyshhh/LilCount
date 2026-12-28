package com.orangefish.lilcount.agent

import android.database.sqlite.SQLiteDatabase
import com.orangefish.lilcount.DataStore
import org.json.JSONArray
import org.json.JSONObject

const val WS_DEFAULT = "default"
const val WS_BOOK_PREFIX = "book:"
const val SLOT_MAIN = "main"
const val SLOT_READER = "reader"
internal fun bookWorkspace(bookId: String): String = if (bookId.isBlank()) WS_DEFAULT else WS_BOOK_PREFIX + bookId
internal fun normWorkspace(raw: String?): String = when {
    raw == WS_DEFAULT -> WS_DEFAULT
    raw != null && raw.startsWith(WS_BOOK_PREFIX) && raw.length > WS_BOOK_PREFIX.length && raw.length <= 200 -> raw
    else -> WS_DEFAULT
}

/** 当前会话状态（spec ascii-core §2.2）：nullable override，null = 跟随配置默认。 */
data class SessionState(val sessionId: String, val profileId: String, val modelOverride: String?, val effortOverride: String?)

/** 会话历史列表项（agent-history §2.2）。 */
data class SessionSummary(val sessionId: String, val title: String, val updatedAt: Long, val count: Int)

/** D5 标题规则：trim → 连续空白压成一个空格 → ≤30 字原样，>30 字取前 30 字 + …；空则「新对话」。 */
internal fun sessionTitle(firstUser: String?): String {
    val s = firstUser?.trim()?.replace(Regex("\\s+"), " ") ?: ""
    if (s.isEmpty()) return "新对话"
    return if (s.codePointCount(0, s.length) <= 30) s
    else s.substring(0, s.offsetByCodePoints(0, 30)) + "…"
}

/** 排队中的一条用户消息（spec ascii-core §2.3）。 */
data class QueuedMessage(val id: String, val text: String, val createdAt: Long)

/**
 * 会话落盘（spec-s2 §5.4）：`agent_run` / `agent_msg`。
 *
 * 两张表都不进 SQL 白名单（spec §6：会话表不开放给模型），只由这里读写。
 * 全部写操作走 [DataStore.withDb]（同一条写连接、同一把锁，split §5.1 单写者）。
 */
internal class SessionStore(private val ds: DataStore?) {

    fun start(runId: String, at: Long, sessionId: String = "legacy", workspace: String = WS_DEFAULT) {
        ds?.withDb { db ->
            db.execSQL(
                "INSERT OR REPLACE INTO agent_run (id, started_at, session_id, workspace) VALUES (?,?,?,?)",
                arrayOf<Any?>(runId, at, sessionId, normWorkspace(workspace))
            )
        }
    }

    fun end(runId: String, stop: String, inTok: Int, outTok: Int, ctxTok: Int, toolsJson: String) {
        ds?.withDb { db ->
            db.execSQL(
                "UPDATE agent_run SET ended_at=?, stop=?, in_tokens=?, out_tokens=?, ctx_tokens=?, tools_json=? " +
                    "WHERE id=?",
                arrayOf<Any?>(System.currentTimeMillis(), stop, inTok, outTok, ctxTok, toolsJson, runId)
            )
        }
    }

    fun append(runId: String, role: String, content: String, toolJson: String?, at: Long) {
        ds?.withDb { db ->
            db.execSQL(
                "INSERT INTO agent_msg (run_id, role, content, tool_json, created_at) VALUES (?,?,?,?,?)",
                arrayOf<Any?>(runId, role, content, toolJson, at)
            )
        }
    }

    /** 最近 limit 条（按 id 升序返回，便于 W1 直接拼进 messages）；sessionId 非空时按会话过滤。 */
    fun recent(limit: Int, sessionId: String? = null): String {
        val n = if (limit < 1) 1 else if (limit > 500) 500 else limit
        val db: SQLiteDatabase = ds?.withDb { it } ?: return "{\"messages\":[]}"
        val rows = JSONArray()
        val sql = if (sessionId == null)
            "SELECT role, content, tool_json, created_at FROM agent_msg ORDER BY id DESC LIMIT $n"
        else
            "SELECT m.role, m.content, m.tool_json, m.created_at FROM agent_msg m JOIN agent_run r ON m.run_id=r.id " +
                "WHERE r.session_id=? ORDER BY m.id DESC LIMIT $n"
        val args = if (sessionId == null) null else arrayOf(sessionId)
        db.rawQuery(sql, args).use { c ->
            val buf = ArrayList<JSONObject>()
            while (c.moveToNext()) {
                buf.add(
                    JSONObject()
                        .put("role", c.getString(0))
                        .put("content", c.getString(1))
                        .put("tool", if (c.isNull(2)) JSONObject.NULL else c.getString(2))
                        .put("created_at", c.getLong(3))
                )
            }
            for (i in buf.indices.reversed()) rows.put(buf[i])
        }
        return JSONObject().put("messages", rows).toString()
    }

    /** 会话历史聚合（只列有消息的 session，按 updated_at DESC, session_id DESC；分页）。 */
    fun sessions(limit: Int, offset: Int, workspace: String = WS_DEFAULT): String {
        val ws = workspace
        val lim = limit.coerceIn(1, 100)
        val off = if (offset < 0) 0 else offset
        val empty = JSONObject().put("sessions", JSONArray()).put("total", 0).toString()
        val db: SQLiteDatabase = ds?.withDb { it } ?: return empty
        val out = ArrayList<SessionSummary>()
        db.rawQuery(
            "SELECT r.session_id, (SELECT m2.content FROM agent_msg m2 JOIN agent_run r2 ON m2.run_id=r2.id " +
                "WHERE r2.session_id=r.session_id AND r2.workspace=r.workspace AND m2.role='user' ORDER BY m2.id ASC LIMIT 1) AS first_user, " +
                "MAX(m.created_at) AS updated_at, COUNT(m.id) AS cnt FROM agent_run r JOIN agent_msg m ON m.run_id=r.id " +
                "WHERE r.workspace=? GROUP BY r.session_id ORDER BY updated_at DESC, r.session_id DESC LIMIT ? OFFSET ?",
            arrayOf(ws, lim.toString(), off.toString())
        ).use { c ->
            while (c.moveToNext()) {
                val first = if (c.isNull(1)) null else c.getString(1)
                out.add(SessionSummary(c.getString(0), sessionTitle(first), c.getLong(2), c.getInt(3)))
            }
        }
        var total = 0
        db.rawQuery(
            "SELECT COUNT(*) FROM (SELECT r.session_id FROM agent_run r JOIN agent_msg m ON m.run_id=r.id WHERE r.workspace=? GROUP BY r.session_id)",
            arrayOf(ws)
        ).use { c -> if (c.moveToFirst()) total = c.getInt(0) }
        val arr = JSONArray()
        for (s in out) arr.put(
            JSONObject().put("sessionId", s.sessionId).put("title", s.title)
                .put("updatedAt", s.updatedAt).put("count", s.count)
        )
        return JSONObject().put("sessions", arr).put("total", total).toString()
    }

    fun workspaces(): List<String> {
        val db: SQLiteDatabase = ds?.withDb { it } ?: return emptyList()
        val out = LinkedHashSet<String>()
        db.rawQuery("SELECT workspace FROM agent_run WHERE workspace != 'default' GROUP BY workspace ORDER BY MAX(started_at) DESC", null).use { c ->
            while (c.moveToNext()) { val w = normWorkspace(c.getString(0)); if (w != WS_DEFAULT) out.add(w) }
        }
        return out.toList()
    }

    fun workspaceOfSession(sessionId: String): String? {
        val db: SQLiteDatabase = ds?.withDb { it } ?: return null
        return db.rawQuery("SELECT workspace FROM agent_run WHERE session_id=? ORDER BY started_at DESC LIMIT 1", arrayOf(sessionId)).use { c ->
            if (c.moveToFirst()) normWorkspace(c.getString(0)) else null
        }
    }

    /* ---------------- agent_session / agent_queue（v5） ---------------- */
    fun getSession(): SessionState? {
        val db = ds?.withDb { it } ?: return null
        return db.rawQuery("SELECT session_id, profile_id, model, effort FROM agent_session WHERE id=1", null).use { c ->
            if (!c.moveToFirst()) null else SessionState(
                c.getString(0), c.getString(1),
                if (c.isNull(2)) null else c.getString(2), if (c.isNull(3)) null else c.getString(3)
            )
        }
    }
    fun putSession(s: SessionState): Boolean = ds?.withDb { db ->
        db.execSQL(
            "INSERT OR REPLACE INTO agent_session (id, session_id, profile_id, model, effort, updated_at) VALUES (1,?,?,?,?,?)",
            arrayOf<Any?>(s.sessionId, s.profileId, s.modelOverride, s.effortOverride, System.currentTimeMillis())
        ); true
    } ?: false
    fun queueList(): List<QueuedMessage> {
        val db = ds?.withDb { it } ?: return emptyList()
        val out = ArrayList<QueuedMessage>()
        db.rawQuery("SELECT id, text, created_at FROM agent_queue ORDER BY id ASC", null).use { c ->
            while (c.moveToNext()) out.add(QueuedMessage("q" + c.getLong(0), c.getString(1), c.getLong(2)))
        }
        return out
    }
    fun queueAdd(text: String, at: Long): QueuedMessage {
        val wrote = ds?.withDb { db ->
            db.execSQL("INSERT INTO agent_queue (text, created_at) VALUES (?,?)", arrayOf<Any?>(text, at))
            val rid = db.rawQuery("SELECT last_insert_rowid()", null).use { if (it.moveToFirst()) it.getLong(0) else 0L }
            QueuedMessage("q$rid", text, at)
        }
        return wrote ?: QueuedMessage("", text, at)
    }
    fun queueRemove(id: String): Boolean {
        val num = id.removePrefix("q").toLongOrNull() ?: return false
        return ds?.withDb { db -> db.delete("agent_queue", "id=?", arrayOf(num.toString())) > 0 } ?: false
    }
    fun queueClear(): Boolean = ds?.withDb { db -> db.delete("agent_queue", null, null); true } ?: false
}
