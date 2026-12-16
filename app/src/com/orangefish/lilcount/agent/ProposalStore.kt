package com.orangefish.lilcount.agent

import android.database.sqlite.SQLiteDatabase
import com.orangefish.lilcount.DataStore
import org.json.JSONArray
import org.json.JSONObject

/**
 * 方案（spec-s2 §9）：单一方案 `proposal.id='main'` + 只增不删的版本历史。
 *
 * - 每次改动写一条 `proposal_rev`，`proposal.version` 递增；回滚 = **新增**一版，历史不删。
 * - 版本上限 200，超出提示导出（不静默删历史）。
 * - `proposal show` 只读；没有 `proposal delete`。
 */
internal class ProposalStore(private val ds: DataStore?) {

    companion object {
        const val MAIN_ID = "main"
        const val MAX_REVS = 200
        /** body 的固定形状（spec §9）：pi 不要自由加字段 */
        private val BODY_KEYS = setOf("targets", "trades", "dca")
    }

    /** 当前版本（不存在时给空 body / version 0）。 */
    fun current(db: SQLiteDatabase): Triple<JSONObject, Int, Long> {
        db.rawQuery("SELECT body, version, updated_at FROM proposal WHERE id=?", arrayOf(MAIN_ID)).use { c ->
            if (c.moveToFirst()) {
                val body = try { JSONObject(c.getString(0)) } catch (_: Exception) { emptyBody() }
                return Triple(body, c.getInt(1), c.getLong(2))
            }
        }
        return Triple(emptyBody(), 0, 0L)
    }

    fun emptyBody(): JSONObject =
        JSONObject().put("targets", JSONArray()).put("trades", JSONArray()).put("dca", JSONArray())

    /** 只接受固定形状：`targets` / `trades` / `dca` 三个数组，缺省补空数组；多余字段 → null（E_SYNTAX）。 */
    fun normalizeBody(raw: JSONObject?): JSONObject? {
        if (raw == null) return null
        val keys = raw.keys()
        while (keys.hasNext()) if (!BODY_KEYS.contains(keys.next())) return null
        val out = JSONObject()
        for (k in listOf("targets", "trades", "dca")) {
            val v = raw.opt(k)
            out.put(k, if (v is JSONArray) v else JSONArray())
        }
        return out
    }

    fun show(): String {
        val db = ds?.withDb { it } ?: return agentError("E_DENY", "数据层未就绪（local 模式或迁移未完成）")
        val (body, version, _) = current(db)
        val revs = JSONArray()
        db.rawQuery(
            "SELECT version, reason, created_at FROM proposal_rev ORDER BY version DESC LIMIT 5", null
        ).use { c ->
            while (c.moveToNext()) {
                revs.put(
                    JSONObject()
                        .put("version", c.getInt(0))
                        .put("reason", c.getString(1))
                        .put("created_at", c.getLong(2))
                )
            }
        }
        return JSONObject().put("body", body).put("version", version).put("revs", revs).toString()
    }

    /**
     * 落一版（调用方已持锁，见 [CardRegistry] 的接受路径）。
     * 返回 null = 成功，否则返回错误文本（版本到顶）。
     */
    fun commit(db: SQLiteDatabase, body: JSONObject, reason: String, sourceRef: String?, now: Long): String? {
        val (_, version, _) = current(db)
        if (version >= MAX_REVS) {
            return agentError("E_TOOMANY", "方案已有 $MAX_REVS 版，请先导出再改")
        }
        val next = version + 1
        db.execSQL(
            "INSERT OR REPLACE INTO proposal (id, body, version, updated_at) VALUES (?,?,?,?)",
            arrayOf<Any?>(MAIN_ID, body.toString(), next, now)
        )
        db.execSQL(
            "INSERT OR REPLACE INTO proposal_rev (id, version, body, reason, source_ref, created_at) " +
                "VALUES (?,?,?,?,?,?)",
            arrayOf<Any?>("$MAIN_ID-$next", next, body.toString(), reason, sourceRef, now)
        )
        return null
    }

    fun revCount(): Int {
        val db = ds?.withDb { it } ?: return 0
        db.rawQuery("SELECT COUNT(*) FROM proposal_rev", null).use {
            return if (it.moveToFirst()) it.getInt(0) else 0
        }
    }

    fun version(): Int {
        val db = ds?.withDb { it } ?: return 0
        return current(db).second
    }

    /** 字段级 diff（卡上逐行显示）：只比固定形状的三个数组。 */
    fun diff(old: JSONObject, new: JSONObject): String {
        val lines = JSONArray()
        for (k in listOf("targets", "trades", "dca")) {
            val a = old.optJSONArray(k) ?: JSONArray()
            val b = new.optJSONArray(k) ?: JSONArray()
            for (i in 0 until b.length()) {
                val s = b.opt(i)?.toString() ?: continue
                if (!containsRaw(a, s)) lines.put("+ $s")
            }
            for (i in 0 until a.length()) {
                val s = a.opt(i)?.toString() ?: continue
                if (!containsRaw(b, s)) lines.put("− $s")
            }
        }
        if (lines.length() == 0) lines.put("~ 内容无变化")
        return (0 until lines.length()).joinToString("\n") { lines.getString(it) }
    }

    private fun containsRaw(arr: JSONArray, s: String): Boolean {
        for (i in 0 until arr.length()) if (arr.opt(i)?.toString() == s) return true
        return false
    }
}
