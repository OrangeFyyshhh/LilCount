package com.orangefish.lilcount.agent

import android.database.sqlite.SQLiteDatabase
import com.orangefish.lilcount.DataStore
import org.json.JSONArray
import org.json.JSONObject

/**
 * 会话落盘（spec-s2 §5.4）：`agent_run` / `agent_msg`。
 *
 * 两张表都不进 SQL 白名单（spec §6：会话表不开放给模型），只由这里读写。
 * 全部写操作走 [DataStore.withDb]（同一条写连接、同一把锁，split §5.1 单写者）。
 */
internal class SessionStore(private val ds: DataStore?) {

    fun start(runId: String, at: Long) {
        ds?.withDb { db ->
            db.execSQL(
                "INSERT OR REPLACE INTO agent_run (id, started_at) VALUES (?,?)",
                arrayOf<Any?>(runId, at)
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

    /** 最近 limit 条（按 id 升序返回，便于 W1 直接拼进 messages）。 */
    fun recent(limit: Int): String {
        val n = if (limit < 1) 1 else if (limit > 500) 500 else limit
        val db: SQLiteDatabase = ds?.withDb { it } ?: return "{\"messages\":[]}"
        val rows = JSONArray()
        db.rawQuery(
            "SELECT role, content, tool_json, created_at FROM agent_msg ORDER BY id DESC LIMIT $n", null
        ).use { c ->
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
}
