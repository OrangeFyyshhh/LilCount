package com.orangefish.lilcount

import android.database.SQLException
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import java.util.Calendar
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

/**
 * S1 迁移（spec-s1-data.md §3.2 / §8.2）：把 lilcount.v1 原文一次性搬进 SQLite。
 *
 * - 仅当 user_version==0 才迁移；建表 + 数据 + user_version=1 在同一个
 *   BEGIN IMMEDIATE 事务（§3.2.2，事务由 DataStore 开/提交，本对象只做事务内动作）。
 * - 坏行跳过、计数写 meta.migrate_skipped，其余继续（§3.2.3）。
 * - 幂等：重跑用 INSERT OR REPLACE，meta 覆盖写不累加（§3.2.6）。
 * - 失败：异常抛回 DataStore 回滚事务，user_version 保持 0，不删库不删键。
 */
object Migration {

    /** 规范化后的账本行；amount 为分 */
    data class LedgerRow(
        val id: String,
        val ts: Long,
        val day: String,
        val month: String,
        val amountCents: Long,
        val kind: String,
        val cat: String,
        val note: String
    )

    private val KINDS = setOf("expense", "income", "save")

    /**
     * 记录规范化（§3.2.3，导入复用同一口径）：
     * 缺 kind / 未知 kind → expense；缺 cat → other；缺 note → ""；
     * 缺 id → legacy-<index>-<ts>（重跑稳定）；非对象、ts 非有限正整数、
     * 金额非有限/为负/分值为非安全整数 → 返回 null（坏行）。
     */
    fun normalize(rec: Any?, index: Int): LedgerRow? {
        if (rec !is JSONObject) return null
        val tsRaw = rec.opt("ts")
        if (tsRaw !is Number) return null
        val tsD = tsRaw.toDouble()
        if (!tsD.isFinite() || tsD <= 0.0 || tsD != Math.floor(tsD) || tsD > 9007199254740991.0) return null
        val ts = tsD.toLong()
        val amtRaw = rec.opt("amount")
        if (amtRaw !is Number) return null
        val amt = amtRaw.toDouble()
        if (!amt.isFinite() || amt < 0.0) return null
        val cents = Math.round(amt * 100.0)
        if (cents < 0L || cents > 9007199254740991L) return null
        val kindRaw = rec.opt("kind")
        val kind = if (kindRaw is String && KINDS.contains(kindRaw)) kindRaw else "expense"
        val catRaw = rec.opt("cat")
        val cat = when (catRaw) {
            is String -> catRaw
            is Number -> if (catRaw.toDouble().isFinite()) catRaw.toString() else "other"
            else -> "other"
        }
        val noteRaw = rec.opt("note")
        val note = when (noteRaw) {
            is String -> noteRaw
            is Number -> if (noteRaw.toDouble().isFinite()) noteRaw.toString() else ""
            else -> ""
        }
        val idRaw = rec.opt("id")
        var id = when (idRaw) {
            is String -> idRaw
            is Number -> if (idRaw.toDouble().isFinite()) idRaw.toString() else ""
            else -> ""
        }
        if (id.isEmpty()) id = "legacy-$index-$ts"
        val c = Calendar.getInstance()
        c.timeInMillis = ts
        val day = String.format(Locale.US, "%04d-%02d-%02d",
            c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))
        val month = String.format(Locale.US, "%04d-%02d", c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1)
        return LedgerRow(id, ts, day, month, cents, kind, cat, note)
    }

    /** portfolio 规范化（§3.2.4）：只收 x 为对象且 code truthy；raw 原样；name 非字符串空；updatedAt 有限否则 0。 */
    fun normalizePortfolio(x: Any?): PortfolioRow? {
        if (x !is JSONObject) return null
        val c = x.opt("code")
        val code = when (c) {
            is String -> c
            is Number -> if (c.toDouble().isFinite() && c.toDouble() != 0.0) c.toString() else return null
            is Boolean -> if (c) "true" else return null
            else -> return null
        }
        if (code.isEmpty()) return null
        val name = x.opt("name") as? String ?: ""
        val ua = x.opt("updatedAt")
        val updatedAt = if (ua is Number && ua.toDouble().isFinite()) ua.toLong() else 0
        return PortfolioRow(code, name, x.toString(), updatedAt)
    }

    /**
     * 单事务内的迁移动作（调用方已 BEGIN，且在 user_version 写入/COMMIT 前调用）。
     * 不碰 user_version，不提交事务。
     */
    fun migrateInTx(db: SQLiteDatabase, raw: String, probeSql: String = FtsTokenizer.PROBE_SQL) {
        val data = parse(raw)
        Schema.DDL.forEach { db.execSQL(it) }
        /* 单事务 + 预编译（§3.2.8）：整批迁移复用同一组 SQLiteStatement */
        val insLedger = db.compileStatement(
            "INSERT OR REPLACE INTO ledger (id, ts, day, month, amount_cents, kind, cat, note) VALUES (?,?,?,?,?,?,?,?)")
        val insPortfolio = db.compileStatement(
            "INSERT OR REPLACE INTO portfolio (code, name, raw, updated_at) VALUES (?,?,?,?)")
        val insPref = db.compileStatement("INSERT OR REPLACE INTO pref (key, value) VALUES (?,?)")
        val insMeta = db.compileStatement("INSERT OR REPLACE INTO meta (key, value) VALUES (?,?)")
        try {
            var skipped = 0
            for ((i, rec) in data.ledger.withIndex()) {
                val row = normalize(rec, i)
                if (row == null) { skipped++; continue }
                insLedger.clearBindings()
                insLedger.bindString(1, row.id)
                insLedger.bindLong(2, row.ts)
                insLedger.bindString(3, row.day)
                insLedger.bindString(4, row.month)
                insLedger.bindLong(5, row.amountCents)
                insLedger.bindString(6, row.kind)
                insLedger.bindString(7, row.cat)
                insLedger.bindString(8, row.note)
                insLedger.execute()
            }
            for (p in data.portfolio) {
                insPortfolio.clearBindings()
                insPortfolio.bindString(1, p.code)
                insPortfolio.bindString(2, p.name)
                insPortfolio.bindString(3, p.raw)
                insPortfolio.bindLong(4, p.updatedAt)
                insPortfolio.execute()
            }
            /* pref：先默认 sound/haptic，再用 S.prefs 合并覆盖（§3.2.5）；值为 JSON.stringify 文本 */
            for ((k, v) in listOf("sound" to "true", "haptic" to "true")) {
                insPref.clearBindings(); insPref.bindString(1, k); insPref.bindString(2, v); insPref.execute()
            }
            for ((k, v) in data.prefs) {
                insPref.clearBindings(); insPref.bindString(1, k); insPref.bindString(2, v); insPref.execute()
            }
            insMeta.clearBindings()
            insMeta.bindString(1, Schema.META_MIGRATE_SKIPPED)
            insMeta.bindString(2, skipped.toString())
            insMeta.execute()
            /* FTS4 探测（§8.2）：已有值复用，不再探测 */
            val ftsExisting = db.rawQuery("SELECT value FROM meta WHERE key=?",
                arrayOf(Schema.META_FTS_TOKENIZER)).use { c ->
                    if (c.moveToFirst() && !c.isNull(0)) c.getString(0) else null
                }
            if (ftsExisting == null) {
                val probeResult = probeFts(db, probeSql)
                if (probeResult != null) {
                    Log.i("LilCount.Data", "fts probe: $probeResult")
                    insMeta.clearBindings()
                    insMeta.bindString(1, Schema.META_FTS_TOKENIZER)
                    insMeta.bindString(2, probeResult)
                    insMeta.execute()
                }
            }
        } finally {
            insLedger.close(); insPortfolio.close(); insPref.close(); insMeta.close()
        }
    }

    /** 写失败恢复（§3.3）：从当前 lilcount.v1 快照整表对齐，再开放 SQL。调用方已 BEGIN。 */
    fun reconcileInTx(db: SQLiteDatabase, raw: String) {
        db.execSQL("DELETE FROM ledger")
        db.execSQL("DELETE FROM portfolio")
        db.execSQL("DELETE FROM pref")
        migrateInTx(db, raw)
    }

    /**
     * S2 追加迁移（`user_version` 1 → 2，spec-s2-runtime.md §5.4 / §7 / §8 / §9 / §12）：
     * 只加表，不动 S1 表/视图；调用方已 BEGIN，且在同一事务里推进 user_version。
     * 幂等：全部 `IF NOT EXISTS`，连跑两次表结构与行数不变。
     */
    fun migrateV2InTx(db: SQLiteDatabase) {
        Schema.DDL_V2.forEach { db.execSQL(it) }
        ensureBookFts(db)
    }

    /**
     * S3 追加迁移（`user_version` 2 → 3，spec-s3-ui-sidebar.md §10）：只加 book_progress，不动旧表。
     * 调用方已 BEGIN；幂等（IF NOT EXISTS），连跑两次表结构与行数不变。
     */
    fun migrateV3InTx(db: SQLiteDatabase) {
        Schema.DDL_V3.forEach { db.execSQL(it) }
    }

    /**
     * S4 追加迁移（`user_version` 3 → 4，spec-memory-updated-at §1）：记忆表补 updated_at 并回填旧行。
     * 只加一列且幂等（列已存在不重复 ALTER）；`updated_at=0` 的行回填为 created_at，非 0 不改写。
     * 调用方已 BEGIN。
     */
    fun migrateV4InTx(db: SQLiteDatabase) {
        var hasCol = false
        db.rawQuery("PRAGMA table_info(memory)", null).use { c ->
            while (c.moveToNext()) {
                if (c.getString(1) == "updated_at") { hasCol = true; break }
            }
        }
        if (!hasCol) db.execSQL("ALTER TABLE memory ADD COLUMN updated_at INTEGER NOT NULL DEFAULT 0")
        db.execSQL("UPDATE memory SET updated_at = created_at WHERE updated_at = 0")
    }

    /** ascii-core v5 迁移（spec ascii-core §2.4）：只加 agent_session / agent_queue，幂等，不动旧表。 */
    fun migrateV5InTx(db: SQLiteDatabase) {
        Schema.DDL_V5.forEach { db.execSQL(it) }
    }

    /** agent-history v6（spec §2.1）：agent_run 补 session_id 列，旧行归 legacy，建会话索引；幂等。 */
    fun migrateV6InTx(db: SQLiteDatabase) {
        var hasCol = false
        db.rawQuery("PRAGMA table_info(agent_run)", null).use { c ->
            while (c.moveToNext()) {
                if (c.getString(1) == "session_id") { hasCol = true; break }
            }
        }
        if (!hasCol) db.execSQL("ALTER TABLE agent_run ADD COLUMN session_id TEXT NOT NULL DEFAULT 'legacy'")
        db.execSQL("UPDATE agent_run SET session_id='legacy' WHERE session_id IS NULL OR session_id=''")
        Schema.DDL_V6.forEach { db.execSQL(it) }
    }

    /** reader-ask-ai v7：agent_run 补 workspace 列与索引，旧行全归 default，幂等。 */
    fun migrateV7InTx(db: SQLiteDatabase) {
        var hasCol = false
        db.rawQuery("PRAGMA table_info(agent_run)", null).use { c ->
            while (c.moveToNext()) if (c.getString(1) == "workspace") { hasCol = true; break }
        }
        if (!hasCol) db.execSQL("ALTER TABLE agent_run ADD COLUMN workspace TEXT NOT NULL DEFAULT 'default'")
        db.execSQL("UPDATE agent_run SET workspace='default' WHERE workspace IS NULL OR workspace=''")
        Schema.DDL_V7.forEach { db.execSQL(it) }
    }

    /** 从 from 版本一路升到 [Schema.USER_VERSION]（只加不改；调用方已 BEGIN 并负责写 user_version）。 */
    fun migrateTo(db: SQLiteDatabase, from: Int) {
        if (from < 2) migrateV2InTx(db)
        if (from < 3) migrateV3InTx(db)
        if (from < 4) migrateV4InTx(db)
        if (from < 5) migrateV5InTx(db)
        if (from < 6) migrateV6InTx(db)
        if (from < 7) migrateV7InTx(db)
    }

    /**
     * 建 `book_fts`：tokenize 取 `FtsTokenizer` 的探测结果（spec-s2 §7.1 / spec-s1 §8.2）。
     * `tokenize=icu` 的值不加引号；ICU 报 `unknown tokenizer` → 落 `meta.fts_tokenizer="bigram"` 并改走
     * bigram 建表。其它异常不静默切换，抛回调用方（事务回滚，下次启动重试）。
     * API 24 的 FTS4 ICU 仍未验证（PROJECT.md §11 S1 遗留 1），这里只能保证探测失败时能回退。
     */
    fun ensureBookFts(db: SQLiteDatabase): String {
        if (FtsTokenizer.current(db) == "icu") {
            try {
                db.execSQL(
                    "CREATE VIRTUAL TABLE IF NOT EXISTS book_fts USING fts4(chunk_id UNINDEXED, text, tokenize=icu)"
                )
                return "icu"
            } catch (e: SQLException) {
                if (e.message?.contains("unknown tokenizer", ignoreCase = true) != true) throw e
                Log.w("LilCount.Data", "book_fts icu 不可用，回退 bigram")
                db.execSQL(
                    "INSERT OR REPLACE INTO meta (key, value) VALUES (?,?)",
                    arrayOf<Any?>(Schema.META_FTS_TOKENIZER, "bigram")
                )
            }
        }
        db.execSQL(FtsTokenizer.BIGRAM_TABLE_SQL)
        return "bigram"
    }

    fun putLedger(db: SQLiteDatabase, row: LedgerRow) {
        db.execSQL(
            "INSERT OR REPLACE INTO ledger (id, ts, day, month, amount_cents, kind, cat, note) " +
                "VALUES (?,?,?,?,?,?,?,?)",
            arrayOf<Any?>(row.id, row.ts, row.day, row.month, row.amountCents, row.kind, row.cat, row.note)
        )
    }

    fun putPortfolio(db: SQLiteDatabase, p: PortfolioRow) {
        db.execSQL(
            "INSERT OR REPLACE INTO portfolio (code, name, raw, updated_at) VALUES (?,?,?,?)",
            arrayOf<Any?>(p.code, p.name, p.raw, p.updatedAt)
        )
    }

    /** 探测 FTS4 ICU；返回 "icu" / "bigram"；其它异常不静默切 bigram，返回 null（§8.2）。 */
    fun probeFts(db: SQLiteDatabase, probeSql: String = FtsTokenizer.PROBE_SQL): String? {
        return try {
            db.execSQL(probeSql)
            try { db.execSQL("DROP TABLE temp.__fts_probe") } catch (_: Exception) {}
            "icu"
        } catch (e: SQLException) {
            if (e.message?.contains("unknown tokenizer", ignoreCase = true) == true) "bigram"
            else {
                Log.w("LilCount.Data", "fts probe failed: " + e.message)
                null
            }
        }
    }

    /** 输入是 lilcount.v1 原文（空串 = 空数据）。解析失败 = 抛异常不推进 user_version（§3.1）。 */
    fun parse(raw: String): Parsed {
        if (raw.isBlank()) return Parsed(emptyList(), emptyList(), emptyList())
        val obj = JSONObject(raw)
        val ledger = mutableListOf<Any?>()
        val la = obj.optJSONArray("ledger")
        if (la != null) for (i in 0 until la.length()) ledger.add(la.opt(i))
        val portfolio = mutableListOf<PortfolioRow>()
        val pa = obj.optJSONArray("portfolio")
        if (pa != null) {
            for (i in 0 until pa.length()) normalizePortfolio(pa.opt(i))?.let { portfolio.add(it) }
        }
        val prefs = mutableListOf<Pair<String, String>>()
        val p = obj.optJSONObject("prefs")
        if (p != null) {
            val keys = p.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                prefs.add(k to jsonText(p.opt(k)))
            }
        }
        return Parsed(ledger, portfolio, prefs)
    }

    /** 与 JS JSON.stringify 同口径的文本：字符串带引号，布尔/数字裸文本，对象/数组原样。 */
    fun jsonText(v: Any?): String = when (v) {
        null, JSONObject.NULL -> "null"
        is String -> JSONObject.quote(v)
        is Boolean, is Number -> v.toString()
        is JSONObject, is JSONArray -> v.toString()
        else -> JSONObject.quote(v.toString())
    }

    data class Parsed(
        val ledger: List<Any?>,
        val portfolio: List<PortfolioRow>,
        val prefs: List<Pair<String, String>>
    )

    data class PortfolioRow(val code: String, val name: String, val raw: String, val updatedAt: Long)

    /**
     * import.apply 的整包校验（§3.5）：每条都必须能规范化，任意一条非法则整包拒绝。
     * 旧备份缺 kind → expense；缺 id → legacy-<index>-<ts>；未知 kind 归 expense。
     */
    fun validateImport(ledger: JSONArray): List<LedgerRow> {
        val rows = ArrayList<LedgerRow>(ledger.length())
        for (i in 0 until ledger.length()) {
            val row = normalize(ledger.opt(i), i) ?: throw IllegalArgumentException("ledger[$i] 无法规范化")
            rows.add(row)
        }
        return rows
    }
}
