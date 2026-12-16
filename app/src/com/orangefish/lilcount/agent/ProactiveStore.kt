package com.orangefish.lilcount.agent

import android.database.sqlite.SQLiteDatabase
import com.orangefish.lilcount.DataStore
import java.util.Calendar
import java.util.Locale
import org.json.JSONObject

/**
 * 主动指正（spec-s2 §12）：纯本地规则，不调模型。
 *
 * 固定 4 条：① 本月支出 > 近 3 月均值 × 1.3；② 单笔 > 月均 × 3；
 * ③ 存钱比例环比降 > 50%；④ 单分类占月支出 > 60%。
 * 命中 → 写 `agent_badge`，不弹窗、不推通知、不改账本。
 * `pref.agent.proactive=false` 时清空角标（关掉即清空）。
 */
internal class ProactiveStore(private val ds: DataStore?) {

    companion object {
        const val KIND = "proactive"
        const val RULE_SPEND_UP = "spend_up"
        const val RULE_BIG_ONE = "big_one"
        const val RULE_SAVE_DOWN = "save_down"
        const val RULE_CAT_DOMINANT = "cat_dominant"
    }

    /** 写操作提交后调用；返回角标文本（无命中 / 关闭时 null）。 */
    fun afterWrite(): String? {
        val db = ds?.withDb { it } ?: return null
        if (!prefBool(db, "agent.proactive", true)) {
            clear(db)
            return null
        }
        val now = System.currentTimeMillis()
        val cur = monthOf(now)
        val prev = ArrayList<String>()
        var c = Calendar.getInstance()
        c.timeInMillis = now
        c.set(Calendar.DAY_OF_MONTH, 1)
        for (i in 1..3) {
            c.add(Calendar.MONTH, -1)
            prev.add(monthOf(c.timeInMillis))
        }
        val curSpend = sum(db, cur, "expense")
        val curSave = sum(db, cur, "save")
        val curIncome = sum(db, cur, "income")
        val prevSpendAvg = prev.sumOf { sum(db, it, "expense") } / 3.0
        val hit = ArrayList<Pair<String, String>>()

        if (prevSpendAvg > 0 && curSpend > prevSpendAvg * 1.3) {
            hit.add(RULE_SPEND_UP to "本月支出 ¥" + yuan(curSpend) + "，比近 3 个月平均高")
        }
        if (prevSpendAvg > 0) {
            val big = maxOne(db, cur)
            if (big > prevSpendAvg * 3) hit.add(RULE_BIG_ONE to "有一笔 ¥" + yuan(big) + "，超过月均 3 倍")
        }
        if (curIncome > 0) {
            val ratio = curSave.toDouble() / curIncome
            var prevSave = 0L
            var prevIncome = 0L
            for (m in prev) { prevSave += sum(db, m, "save"); prevIncome += sum(db, m, "income") }
            val prevRatio = if (prevIncome > 0) prevSave.toDouble() / prevIncome else 0.0
            if (prevRatio > 0 && ratio < prevRatio * 0.5) {
                hit.add(RULE_SAVE_DOWN to "存钱比例降到 " + Math.round(ratio * 100) + "%，比上月低一半以上")
            }
        }
        if (curSpend > 0) {
            val top = topCat(db, cur)
            if (top != null && top.second > curSpend * 0.6) {
                hit.add(RULE_CAT_DOMINANT to top.first + " 占了本月支出的 " +
                    Math.round(top.second * 100.0 / curSpend) + "%")
            }
        }
        if (hit.isEmpty()) return null
        val text = hit.joinToString("；") { it.second }
        db.execSQL(
            "INSERT OR REPLACE INTO agent_badge (id, kind, text, created_at, read) VALUES (?,?,?,?,0)",
            arrayOf<Any?>(KIND + "-" + cur, hit[0].first, text, now)
        )
        return text
    }

    fun unread(): Int {
        val db = ds?.withDb { it } ?: return 0
        db.rawQuery("SELECT COUNT(*) FROM agent_badge WHERE read=0", null).use {
            return if (it.moveToFirst()) it.getInt(0) else 0
        }
    }

    fun clear(db: SQLiteDatabase) {
        db.execSQL("DELETE FROM agent_badge")
    }

    /* ---------------- 派生 ---------------- */

    private fun monthOf(ts: Long): String {
        val c = Calendar.getInstance()
        c.timeInMillis = ts
        return String.format(Locale.US, "%04d-%02d", c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1)
    }

    private fun sum(db: SQLiteDatabase, month: String, kind: String): Long =
        db.rawQuery(
            "SELECT IFNULL(SUM(amount_cents),0) FROM ledger WHERE month=? AND kind=?", arrayOf(month, kind)
        ).use { if (it.moveToFirst()) it.getLong(0) else 0L }

    private fun maxOne(db: SQLiteDatabase, month: String): Long =
        db.rawQuery(
            "SELECT IFNULL(MAX(amount_cents),0) FROM ledger WHERE month=? AND kind='expense'", arrayOf(month)
        ).use { if (it.moveToFirst()) it.getLong(0) else 0L }

    private fun topCat(db: SQLiteDatabase, month: String): Pair<String, Long>? =
        db.rawQuery(
            "SELECT cat, SUM(amount_cents) AS s FROM ledger WHERE month=? AND kind='expense' " +
                "GROUP BY cat ORDER BY s DESC LIMIT 1", arrayOf(month)
        ).use { if (it.moveToFirst()) it.getString(0) to it.getLong(1) else null }

    private fun yuan(cents: Long): String = String.format(Locale.US, "%.2f", cents / 100.0)
}
