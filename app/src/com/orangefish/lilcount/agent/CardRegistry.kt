package com.orangefish.lilcount.agent

import android.database.sqlite.SQLiteDatabase
import com.orangefish.lilcount.DataStore
import com.orangefish.lilcount.Migration
import com.orangefish.lilcount.Schema
import java.util.Calendar
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

/**
 * 确认卡（spec-s2 §10）：登记在 W2、渲染在 W1；**接受后才落库**。
 *
 * - 只在内存（进程死亡即丢卡，不补做、不落盘；split §7.4）。
 * - 一次一卡排队，待确认上限 3 张，第 4 个写操作返回 `E_TOOMANY`。
 * - `cancel` 不写任何行；`keep` 只对 memory 有效（→ pending）。
 * - ledger 接受：同一事务写 `ledger`，并在结果里带回 `mirror`（= 新的 `lilcount.v1` 原文），
 *   由 W1 写回 WebView 的 localStorage 镜像（S1 §3.3 的镜像口径）；随后跑一次主动指正。
 */
internal class CardRegistry(
    private val ds: DataStore?,
    private val memory: MemoryStore,
    private val proposal: ProposalStore,
    private val proactive: ProactiveStore
) {

    companion object {
        const val MAX_PENDING = 3
        /** 金额上限：9 位整数 + 2 位小数（spec-s3-ui-nav `T.limit.amount`），超了 E_SYNTAX */
        const val MAX_AMOUNT_YUAN = 999_999_999.99
        private val KINDS = setOf("ledger", "memory", "proposal", "book_delete")
        /** 方案页读取待处理建议用（内存卡不落盘；最后一次构造的实例胜出，同 DataStore.agentHost）。 */
        @Volatile private var host: CardRegistry? = null
        internal fun pendingJson(): String = host?.snapshot() ?: "{\"cards\":[]}"
    }

    init { host = this }

    private data class Card(
        val id: String,
        val kind: String,
        val title: String,
        val diff: String,
        val reason: String,
        val source: String,
        val buttons: JSONArray,
        /** ledger: 已规范化的 op（add / update / delete） */
        val op: JSONObject? = null,
        /** memory / proposal: 落库正文 */
        val text: String = "",
        val runId: String = "",
        val turn: Int = 0
    )

    private val cards = LinkedHashMap<String, Card>()
    private var seq = 0

    fun pending(): Int = synchronized(this) { cards.size }

    fun snapshot(): String = synchronized(this) {
        val arr = JSONArray()
        for (c in cards.values) arr.put(toJson(c))
        JSONObject().put("cards", arr).put("n", arr.length()).toString()
    }

    /* ---------------- 登记（都不写库） ---------------- */

    /** spec §6 `ledger propose "<JSON>"`：返回卡 id，不写库。 */
    fun addLedger(json: String, runId: String, turn: Int): String = synchronized(this) {
        if (cards.size >= MAX_PENDING) return agentError("E_TOOMANY", "待确认卡已有 $MAX_PENDING 张")
        val raw = try { JSONObject(json) } catch (_: Exception) {
            return agentError("E_SYNTAX", "ledger propose 的 JSON 无法解析")
        }
        val op = raw.optString("op")
        val normalized: JSONObject
        val diff: String
        when (op) {
            "add" -> {
                val day = raw.optString("day")
                val ts = dayNoon(day) ?: return agentError("E_SYNTAX", "day 须为真实日期 YYYY-MM-DD")
                val amount = raw.optDouble("amount_yuan", Double.NaN)
                if (!amount.isFinite() || amount < 0 || amount > MAX_AMOUNT_YUAN) {
                    return agentError("E_SYNTAX", "amount_yuan 须为 0–$MAX_AMOUNT_YUAN 的数")
                }
                val cents = Math.round(amount * 100.0)
                val kind = raw.optString("kind", "expense")
                if (kind != "expense" && kind != "income" && kind != "save") {
                    return agentError("E_SYNTAX", "kind 只能是 expense / income / save")
                }
                val cat = raw.optString("cat").ifEmpty { "other" }
                val note = raw.optString("note")
                val c = Calendar.getInstance()
                c.timeInMillis = ts
                val month = String.format(Locale.US, "%04d-%02d", c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1)
                val id = "a" + System.currentTimeMillis() + "-" + (++seq)
                normalized = JSONObject()
                    .put("op", "add")
                    .put("id", id)
                    .put("ts", ts)
                    .put("day", day)
                    .put("month", month)
                    .put("amount_cents", cents)
                    .put("kind", kind)
                    .put("cat", cat)
                    .put("note", note)
                diff = "+ $day · $cat · ¥" + String.format(Locale.US, "%.2f", amount)
            }
            "update" -> {
                val id = raw.optString("id")
                if (id.isEmpty()) return agentError("E_SYNTAX", "update 缺 id")
                val patch = raw.optJSONObject("patch")
                if (patch == null || patch.length() == 0) return agentError("E_SYNTAX", "patch 为空")
                val old = rowOf(id) ?: return agentError("E_NOTFOUND", "账本记录 $id 不存在")
                val next = JSONObject(old.toString())
                val keys = patch.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    when (k) {
                        "day" -> {
                            val d = patch.optString(k)
                            val ts = dayNoon(d) ?: return agentError("E_SYNTAX", "day 须为真实日期 YYYY-MM-DD")
                            val c = Calendar.getInstance()
                            c.timeInMillis = ts
                            next.put("ts", ts).put("day", d)
                                .put("month", String.format(Locale.US, "%04d-%02d",
                                    c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1))
                        }
                        "amount_yuan" -> {
                            val a = patch.optDouble(k, Double.NaN)
                            if (!a.isFinite() || a < 0 || a > MAX_AMOUNT_YUAN) {
                                return agentError("E_SYNTAX", "amount_yuan 越界")
                            }
                            next.put("amount_cents", Math.round(a * 100.0))
                        }
                        "kind" -> {
                            val v = patch.optString(k)
                            if (v != "expense" && v != "income" && v != "save") {
                                return agentError("E_SYNTAX", "kind 只能是 expense / income / save")
                            }
                            next.put("kind", v)
                        }
                        "cat" -> next.put("cat", patch.optString(k).ifEmpty { "other" })
                        "note" -> next.put("note", patch.optString(k))
                        else -> return agentError("E_SYNTAX", "patch 里不认识字段 $k")
                    }
                }
                normalized = JSONObject().put("op", "update").put("next", next)
                diff = "− " + ledgerLine(old) + "\n+ " + ledgerLine(next)
            }
            "delete" -> {
                val id = raw.optString("id")
                if (id.isEmpty()) return agentError("E_SYNTAX", "delete 缺 id")
                val old = rowOf(id) ?: return agentError("E_NOTFOUND", "账本记录 $id 不存在")
                normalized = JSONObject().put("op", "delete").put("id", id)
                diff = "− " + ledgerLine(old) + "\n删了就找不回来"
            }
            else -> return agentError("E_SYNTAX", "op 只能是 add / update / delete")
        }
        val id = nextId("c")
        cards[id] = Card(
            id = id, kind = "ledger", title = "记这笔？", diff = diff,
            reason = "", source = "账本", buttons = buttons(false, "记下"), op = normalized,
            runId = runId, turn = turn
        )
        JSONObject().put("card", id).toString()
    }

    /** spec §6 `memory propose "<内容>"`：返回卡 id，不写库。 */
    fun addMemory(text: String, runId: String, turn: Int): String = synchronized(this) {
        if (cards.size >= MAX_PENDING) return agentError("E_TOOMANY", "待确认卡已有 $MAX_PENDING 张")
        val body = text.trim()
        if (body.isEmpty()) return agentError("E_SYNTAX", "memory propose 内容为空")
        val id = nextId("c")
        cards[id] = Card(
            id = id, kind = "memory", title = "记住这件事？", diff = "+ " + body,
            reason = "", source = "对话", buttons = buttons(true, "记住"), text = body,
            runId = runId, turn = turn
        )
        JSONObject().put("card", id).toString()
    }

    /** spec §6 `proposal propose "<JSON>"`：JSON = `{reason, source, body}`，body 是完整新版本。 */
    fun addProposal(json: String, runId: String, turn: Int): String = synchronized(this) {
        if (cards.size >= MAX_PENDING) return agentError("E_TOOMANY", "待确认卡已有 $MAX_PENDING 张")
        val raw = try { JSONObject(json) } catch (_: Exception) {
            return agentError("E_SYNTAX", "proposal propose 的 JSON 无法解析")
        }
        val body = proposal.normalizeBody(raw.optJSONObject("body"))
            ?: return agentError("E_SYNTAX", "body 必须是 {targets,trades,dca} 且不含其它字段")
        val reason = raw.optString("reason")
        val source = raw.optString("source")
        val db = ds?.withDb { it } ?: return agentError("E_DENY", "数据层未就绪（local 模式或迁移未完成）")
        val (old, _, _) = proposal.current(db)
        val id = nextId("c")
        cards[id] = Card(
            id = id, kind = "proposal", title = "更新方案？", diff = proposal.diff(old, body),
            reason = reason, source = source, buttons = buttons(false, "接受"), text = body.toString(),
            runId = runId, turn = turn
        )
        JSONObject().put("card", id).toString()
    }

    /** 书籍删除卡（spec §10 的第四类触发点；S2 由用户在阅读器里删书时走 W1 的入口）。 */
    fun addBookDelete(bookId: String, title: String): String = synchronized(this) {
        if (cards.size >= MAX_PENDING) return agentError("E_TOOMANY", "待确认卡已有 $MAX_PENDING 张")
        val id = nextId("c")
        cards[id] = Card(
            id = id, kind = "book_delete", title = "删掉《$title》？", diff = "− 《$title》\n删了就找不回来",
            reason = "", source = "书架", buttons = buttons(false, "删除"), text = bookId
        )
        JSONObject().put("card", id).toString()
    }

    /* ---------------- 结算 ---------------- */

    /**
     * spec §10 `agentConfirmResult(cardId, buttonId)`。
     * 返回 `{"ok":true,"kind":…}`；账本类额外带 `"mirror"`（新的 `lilcount.v1` 原文，W1 写回 localStorage）。
     */
    fun resolve(cardId: String, button: String): String {
        val card = synchronized(this) {
            val c = cards[cardId] ?: return agentError("E_NOTFOUND", "确认卡 $cardId 不存在或已处理")
            c
        }
        if (button == "cancel") {
            synchronized(this) { cards.remove(cardId) }
            return JSONObject().put("ok", true).put("kind", card.kind).put("action", "cancel").toString()
        }
        val result: String = when (card.kind) {
            "ledger" -> acceptLedger(card)
            "memory" -> acceptMemory(card, button)
            "proposal" -> acceptProposal(card)
            "book_delete" -> if (button == "accept") {
                JSONObject().put("ok", true).put("kind", card.kind).put("action", "delete")
                    .put("book", card.text).toString()
            } else agentError("E_SYNTAX", "这本书的卡只有 cancel / accept")
            else -> agentError("E_SYNTAX", "未知卡类型 ${card.kind}")
        }
        if (result.startsWith("ERROR")) return result
        synchronized(this) { cards.remove(cardId) }
        return result
    }

    private fun acceptLedger(card: Card): String {
        val op = card.op ?: return agentError("E_SYNTAX", "卡内缺少操作")
        val db = ds?.withDb { it } ?: return agentError("E_DENY", "数据层未就绪（local 模式或迁移未完成）")
        db.beginTransactionNonExclusive()
        try {
            when (op.getString("op")) {
                "add" -> {
                    Migration.putLedger(
                        db,
                        Migration.LedgerRow(
                            op.getString("id"), op.getLong("ts"), op.getString("day"),
                            op.getString("month"), op.getLong("amount_cents"),
                            op.getString("kind"), op.getString("cat"), op.getString("note")
                        )
                    )
                }
                "update" -> {
                    val n = op.getJSONObject("next")
                    Migration.putLedger(
                        db,
                        Migration.LedgerRow(
                            n.getString("id"), n.getLong("ts"), n.getString("day"),
                            n.getString("month"), n.getLong("amount_cents"),
                            n.getString("kind"), n.getString("cat"), n.getString("note")
                        )
                    )
                }
                "delete" -> db.execSQL("DELETE FROM ledger WHERE id=?", arrayOf(op.getString("id")))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        /* 镜像（S1 §3.3）：DB 已提交，把同形的 lilcount.v1 原文带回给 W1 写 localStorage */
        val mirror = ds.snapshot()
        /* 主动指正（spec §12）：写操作提交后静默跑一次 */
        proactive.afterWrite()
        return JSONObject().put("ok", true).put("kind", "ledger").put("action", "accept")
            .put("mirror", mirror).toString()
    }

    private fun acceptMemory(card: Card, button: String): String {
        val state = when (button) {
            "accept" -> "active"
            "keep" -> "pending"
            else -> return agentError("E_SYNTAX", "memory 卡只接受 accept / keep / cancel")
        }
        val id = nextId("m")
        if (!memory.insert(id, card.text, state, card.runId, card.turn, System.currentTimeMillis())) {
            return agentError("E_DENY", "数据层未就绪（local 模式或迁移未完成）")
        }
        return JSONObject().put("ok", true).put("kind", "memory").put("action", button)
            .put("id", id).put("state", state).toString()
    }

    private fun acceptProposal(card: Card): String {
        val db = ds?.withDb { it } ?: return agentError("E_DENY", "数据层未就绪（local 模式或迁移未完成）")
        val body = try { JSONObject(card.text) } catch (_: Exception) {
            return agentError("E_SYNTAX", "卡内方案正文损坏")
        }
        db.beginTransactionNonExclusive()
        try {
            val err = proposal.commit(
                db, body, card.reason.ifEmpty { "模型提议" },
                card.source.ifEmpty { null }, System.currentTimeMillis()
            )
            if (err != null) return err
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return JSONObject().put("ok", true).put("kind", "proposal").put("action", "accept")
            .put("version", proposal.version()).toString()
    }

    /* ---------------- 内部 ---------------- */

    private fun toJson(c: Card): JSONObject = JSONObject()
        .put("cardId", c.id)
        .put("kind", c.kind)
        .put("title", c.title)
        .put("diff", c.diff)
        .put("reason", c.reason)
        .put("source", c.source)
        .put("buttons", c.buttons)

    private fun buttons(keep: Boolean, acceptLabel: String): JSONArray {
        val arr = JSONArray()
        arr.put(JSONObject().put("id", "cancel").put("label", "取消").put("style", "secondary"))
        if (keep) arr.put(JSONObject().put("id", "keep").put("label", "先放着").put("style", "secondary"))
        arr.put(JSONObject().put("id", "accept").put("label", acceptLabel).put("style", "primary"))
        return arr
    }

    private fun nextId(prefix: String): String = prefix + System.currentTimeMillis() + "-" + (++seq)

    /** 取账本行（规范化成 add 同形的字段集）；不存在返回 null。 */
    private fun rowOf(id: String): JSONObject? {
        val db: SQLiteDatabase = ds?.withDb { it } ?: return null
        db.rawQuery(
            "SELECT id, ts, day, month, amount_cents, kind, cat, note FROM ledger WHERE id=?", arrayOf(id)
        ).use { c ->
            if (!c.moveToFirst()) return null
            return JSONObject()
                .put("id", c.getString(0)).put("ts", c.getLong(1)).put("day", c.getString(2))
                .put("month", c.getString(3)).put("amount_cents", c.getLong(4))
                .put("kind", c.getString(5)).put("cat", c.getString(6)).put("note", c.getString(7))
        }
    }

    private fun ledgerLine(r: JSONObject): String =
        r.getString("day") + " · " + r.getString("cat") + " · ¥" +
            String.format(Locale.US, "%.2f", r.getLong("amount_cents") / 100.0)

    /** `YYYY-MM-DD` → 该日 12:00 本地时间戳（spec §6：ts 由 app 生成，模型不给）；非法日期返回 null。 */
    private fun dayNoon(day: String): Long? {
        val m = Regex("^(\\d{4})-(\\d{2})-(\\d{2})$").find(day) ?: return null
        val y = m.groupValues[1].toInt()
        val mo = m.groupValues[2].toInt()
        val d = m.groupValues[3].toInt()
        if (mo < 1 || mo > 12 || d < 1 || d > 31) return null
        val c = Calendar.getInstance()
        c.isLenient = false
        return try {
            c.clear()
            c.set(y, mo - 1, d, 12, 0, 0)
            c.timeInMillis
        } catch (_: Exception) {
            null
        }
    }

    /** C1：清空所有数据时同步清掉内存卡（确认卡与方案页 pending 都读这里）。 */
    fun clear() {
        synchronized(this) { cards.clear() }
    }

    /** 单测 / 自检用：卡表内容（不含 body 正文） */
    fun debugIds(): List<String> = synchronized(this) { cards.keys.toList() }
}
