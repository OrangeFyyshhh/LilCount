package com.orangefish.lilcount.agent

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.orangefish.lilcount.DataStore
import java.util.TimeZone
import org.json.JSONArray
import org.json.JSONObject

/**
 * 记忆（spec-s2 §8）：`memory` 三态 active / pending / archived。
 *
 * - 模型只能 `propose`（走确认卡，见 [CardRegistry]）；这里只做落库与读。
 * - `recall` 只认 active，其余一律 `E_NOTFOUND`（不泄露存在性），命中即 +1 `hit_count`。
 * - 衰减由调用方触发（冷启动 / 进 agent tab 一次），没有定时器：`decay(now)`。
 */
internal class MemoryStore(private val ds: DataStore?) {

    /** 卡片「记住」/「先放着」落库；state ∈ active / pending。 */
    fun insert(id: String, text: String, state: String, runId: String, turn: Int, now: Long): Boolean {
        val ok = ds?.withDb { db ->
            db.execSQL(
                "INSERT OR REPLACE INTO memory (id, text, state, source_run, source_turn, created_at, " +
                    "last_hit, hit_count, archived_at, updated_at) VALUES (?,?,?,?,?,?,NULL,0,NULL,?)",
                arrayOf<Any?>(id, text, state, runId, turn, now, now)
            )
            true
        }
        return ok == true
    }

    /** spec §6 `memory recall <id>`：只查 active；pending / archived → E_NOTFOUND。 */
    fun recall(id: String): String {
        val db = ds?.withDb { it } ?: return agentError("E_DENY", "数据层未就绪（local 模式或迁移未完成）")
        var text: String? = null
        var createdAt = 0L
        var sourceRun = ""
        var sourceTurn = 0
        var state = ""
        db.rawQuery(
            "SELECT text, state, created_at, source_run, source_turn FROM memory WHERE id=?", arrayOf(id)
        ).use { c ->
            if (c.moveToFirst()) {
                text = c.getString(0)
                state = c.getString(1)
                createdAt = c.getLong(2)
                sourceRun = c.getString(3)
                sourceTurn = c.getInt(4)
            }
        }
        if (text == null || state != "active") {
            return agentError("E_NOTFOUND", "记忆 $id 不存在")
        }
        val now = System.currentTimeMillis()
        db.execSQL(
            "UPDATE memory SET hit_count = hit_count + 1, last_hit = ?, updated_at = ? WHERE id=?",
            arrayOf<Any?>(now, now, id)
        )
        return JSONObject()
            .put("id", id)
            .put("text", text)
            .put("created_at", createdAt)
            .put("source_run", sourceRun)
            .put("source_turn", sourceTurn)
            .toString()
    }

    /**
     * 常驻极小档案（spec §8.4）：四行，全部派生，不建表、不走确认卡，预算 ≤ 80 token。
     *
     * 注：spec §8.4 写「`v_portfolio` 按 `amount_yuan` 取前 3」，但 S1 的 `v_portfolio` 只有
     * `code/name/raw/updated_at`（没有金额列，金额在 `raw` 的 JSON 里且口径未定）。这里退化为
     * 「最近更新的 3 个持仓」，不猜金额口径、不改 S1 视图。
     */
    fun profile(ctx: Context): String {
        val db = ds?.withDb { it }
        val lines = JSONArray()
        val callName = db?.let { prefText(it, "agent.callName", "") } ?: ""
        if (callName.isNotEmpty()) lines.put("称呼：" + callName)
        lines.put("时区：" + TimeZone.getDefault().id)
        val currency = db?.let { prefText(it, "agent.currency", "¥") } ?: "¥"
        lines.put("货币：" + currency)
        if (db != null) {
            val names = ArrayList<String>()
            db.rawQuery(
                "SELECT name, code FROM v_portfolio ORDER BY updated_at DESC, code ASC LIMIT 3", null
            ).use { c ->
                while (c.moveToNext()) {
                    val n = c.getString(0)
                    names.add(if (n.isNullOrEmpty()) c.getString(1) else n)
                }
            }
            if (names.isNotEmpty()) lines.put("常用账户：" + names.joinToString("、"))
        }
        val text = (0 until lines.length()).joinToString("\n") { lines.getString(it) }
        return JSONObject().put("lines", lines).put("text", text).toString()
    }

    /**
     * 衰减（spec §8.3，阈值 30/30/30 已定稿）：pending 超 30 天 → archived；
     * active 且 `hit_count=0` 且满 30 天 → archived；archived 满 30 天且 `hit_count<3` → 物理删除；
     * `hit_count>=3` 永不自动归档。返回受影响行数。
     */
    fun decay(now: Long): Int {
        val db = ds?.withDb { it } ?: return 0
        val cut = now - 30L * 24 * 60 * 60 * 1000
        var changed = 0
        db.beginTransactionNonExclusive()
        try {
            changed += exec(db,
                "UPDATE memory SET state='archived', archived_at=?, updated_at=? " +
                    "WHERE state='pending' AND created_at<=?",
                arrayOf<Any?>(now, now, cut))
            changed += exec(db,
                "UPDATE memory SET state='archived', archived_at=?, updated_at=? " +
                    "WHERE state='active' AND hit_count=0 AND created_at<=?",
                arrayOf<Any?>(now, now, cut))
            changed += exec(db,
                "DELETE FROM memory WHERE state='archived' AND archived_at IS NOT NULL " +
                    "AND archived_at<=? AND hit_count<3",
                arrayOf<Any?>(cut))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return changed
    }

    fun get(id: String): JSONObject? {
        val db = ds?.withDb { it } ?: return null
        var out: JSONObject? = null
        db.rawQuery("SELECT id, text, state FROM memory WHERE id=?", arrayOf(id)).use { c ->
            if (c.moveToFirst()) {
                out = JSONObject().put("id", c.getString(0)).put("text", c.getString(1))
                    .put("state", c.getString(2))
            }
        }
        return out
    }

    fun count(state: String): Int {
        val db = ds?.withDb { it } ?: return 0
        db.rawQuery("SELECT COUNT(*) FROM memory WHERE state=?", arrayOf(state)).use {
            return if (it.moveToFirst()) it.getInt(0) else 0
        }
    }

    private fun exec(db: SQLiteDatabase, sql: String, args: Array<Any?>): Int {
        db.execSQL(sql, args)
        db.rawQuery("SELECT changes()", null).use { return if (it.moveToFirst()) it.getInt(0) else 0 }
    }
}
