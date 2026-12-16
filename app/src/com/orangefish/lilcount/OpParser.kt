package com.orangefish.lilcount

import android.database.sqlite.SQLiteDatabase
import org.json.JSONObject

/**
 * 写操作（spec §1 / split §1 的 opJson 五种）：ledger.upsert / ledger.delete /
 * import.apply / ledger.clear / prefs.set。
 *
 * 单条操作调用方自己开事务（§3.3）；迁移路径里由 DataStore 在同一事务内调用 applyOne。
 * 任何一条 op 非法 → 抛 IllegalArgumentException，调用方回滚整笔并返回 "error"。
 */
object OpParser {

    fun parse(opJson: String): JSONObject {
        val o = try { JSONObject(opJson) } catch (e: Exception) {
            throw IllegalArgumentException("op 不是合法 JSON")
        }
        val op = o.optString("op", "")
        if (op.isEmpty()) throw IllegalArgumentException("缺 op 字段")
        return o
    }

    /** 在调用方已开启的事务内应用一笔（JSON 字符串入口）。 */
    fun applyOne(db: SQLiteDatabase, opJson: String) {
        applyOne(db, parse(opJson))
    }

    private fun applyOne(db: SQLiteDatabase, o: JSONObject) {
        when (val op = o.getString("op")) {
            "ledger.upsert" -> {
                val rec = o.optJSONObject("record") ?: throw IllegalArgumentException("ledger.upsert 缺 record")
                val row = Migration.normalize(rec, 0) ?: throw IllegalArgumentException("record 无法规范化")
                Migration.putLedger(db, row)
            }
            "ledger.delete" -> {
                val id = o.optString("id", "")
                if (id.isEmpty()) throw IllegalArgumentException("ledger.delete 缺 id")
                db.execSQL("DELETE FROM ledger WHERE id=?", arrayOf(id))
            }
            "import.apply" -> {
                val data = o.optJSONObject("data") ?: throw IllegalArgumentException("import.apply 缺 data")
                val ledger = data.optJSONArray("ledger") ?: throw IllegalArgumentException("import.apply 缺 ledger")
                val rows = Migration.validateImport(ledger)   // 任一非法整包拒绝（§3.5）
                db.execSQL("DELETE FROM ledger")
                for (r in rows) Migration.putLedger(db, r)
                val pf = data.optJSONArray("portfolio")
                if (pf != null) {   // 缺省保留现值；存在则整表替换（§3.5）
                    db.execSQL("DELETE FROM portfolio")
                    for (i in 0 until pf.length()) {
                        Migration.normalizePortfolio(pf.opt(i))?.let { Migration.putPortfolio(db, it) }
                    }
                }
                val prefs = data.optJSONObject("prefs")
                if (prefs != null) putPrefs(db, prefs)   // 只合并备份里出现的键（§3.5）
            }
            "ledger.clear" -> db.execSQL("DELETE FROM ledger")
            "prefs.set" -> {
                val prefs = o.optJSONObject("prefs") ?: throw IllegalArgumentException("prefs.set 缺 prefs")
                putPrefs(db, prefs)
            }
            else -> throw IllegalArgumentException("未知 op: $op")
        }
    }

    private fun putPrefs(db: SQLiteDatabase, prefs: JSONObject) {
        val keys = prefs.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            db.execSQL(
                "INSERT OR REPLACE INTO pref (key, value) VALUES (?,?)",
                arrayOf(k, Migration.jsonText(prefs.opt(k)))
            )
        }
    }
}
