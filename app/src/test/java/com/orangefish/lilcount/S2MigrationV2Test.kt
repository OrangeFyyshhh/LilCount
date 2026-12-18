package com.orangefish.lilcount

import android.database.sqlite.SQLiteDatabase
import java.io.File
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

/**
 * S2 `user_version` 1 → 2（spec-s2 §16 第 1、3 条）：
 * 十张新表建齐、连跑两次结构与行数不变、v1 库就地升级、`book_fts` tokenizer 来自探测。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class S2MigrationV2Test : S2TestBase() {

    private val RAW = """
        {"ledger":[{"id":"a","ts":1735689600000,"amount":12.34,"kind":"expense","cat":"food","note":"午餐"}],
         "portfolio":[],"prefs":{"sound":false}}
    """.trimIndent()

    private val V2_TABLES = listOf(
        "agent_run", "agent_msg", "book_chunk", "book_fts", "book_index", "book_vec",
        "memory", "proposal", "proposal_rev", "agent_badge"
    )

    @Before
    fun setUp() {
        appCtx = RuntimeEnvironment.getApplication()
        wipe()
    }

    @After
    fun tearDown() {
        closeStore()
    }

    private fun tables(db: SQLiteDatabase): Set<String> {
        val out = HashSet<String>()
        db.rawQuery("SELECT name FROM sqlite_master WHERE type IN ('table','view')", null).use { c ->
            while (c.moveToNext()) out.add(c.getString(0))
        }
        return out
    }

    private fun rows(db: SQLiteDatabase, names: List<String>): Map<String, Int> {
        val out = LinkedHashMap<String, Int>()
        for (n in names) db.rawQuery("SELECT COUNT(*) FROM $n", null).use {
            out[n] = if (it.moveToFirst()) it.getInt(0) else -1
        }
        return out
    }

    /* 第 1 条：1 → 2 建表 + 幂等（连跑两次表与行数不变） */
    @Test
    fun migratesToV2AndIsIdempotent() {
        openStore(RAW)
        rawDb().use { db ->
            assertEquals("user_version 必须是 5（ascii-core v5 会话/队列）", 5, userVersion(db))
            val t = tables(db)
            for (n in V2_TABLES) assertTrue("缺表 $n", t.contains(n))
            for (n in listOf("ledger", "portfolio", "pref", "meta", "v_ledger", "v_month", "v_cat", "v_portfolio")) {
                assertTrue("S1 对象丢失 $n", t.contains(n))
            }
            /* book_fts 列顺序与 spec-s1 §8.3 / spec-s2 §7.1 一致：chunk_id 在前 */
            val cols = ArrayList<String>()
            db.rawQuery("PRAGMA table_info(book_fts)", null).use { c ->
                while (c.moveToNext()) cols.add(c.getString(1))
            }
            assertEquals(listOf("chunk_id", "text"), cols)

            val before = rows(db, V2_TABLES)
            db.beginTransactionNonExclusive()
            try {
                Migration.migrateV2InTx(db)
                db.execSQL("PRAGMA user_version=2")
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
            assertEquals(2, userVersion(db))
            assertEquals("第二次跑表结构必须不变", t, tables(db))
            assertEquals("第二次跑行数必须不变", before, rows(db, V2_TABLES))
            assertEquals("S1 数据没被动", 1, count("ledger"))
        }
    }

    /* 第 3 条：book_fts 的 tokenizer 来自 FtsTokenizer 探测（icu 时 tokenize 不加引号） */
    @Test
    fun bookFtsUsesProbedTokenizer() {
        openStore(RAW)
        rawDb().use { db ->
            val tok = db.rawQuery("SELECT value FROM meta WHERE key='fts_tokenizer'", null).use {
                if (it.moveToFirst() && !it.isNull(0)) it.getString(0) else ""
            }
            assertTrue("fts_tokenizer 必须落库 icu/bigram，实际='$tok'", tok == "icu" || tok == "bigram")
            val sql = db.rawQuery("SELECT sql FROM sqlite_master WHERE name='book_fts'", null)
                .use { if (it.moveToFirst()) it.getString(0) else "" }
            assertTrue("book_fts 必须是 fts4: $sql", sql.contains("fts4"))
            if (tok == "icu") {
                assertTrue("icu 分支必须是 tokenize=icu: $sql", sql.contains("tokenize=icu"))
                assertTrue("icu 的值不能加引号: $sql", !sql.contains("tokenize=\"icu\"") && !sql.contains("tokenize='icu'"))
            } else {
                assertTrue("bigram 分支不带 tokenize=: $sql", !sql.contains("tokenize="))
            }
            println("S2 book_fts tokenizer（Robolectric SDK 34）: $tok")
        }
    }

    /* 第 1 条续：已有 v1 库就地升到 2（不重建 S1 表、数据不丢） */
    @Test
    fun upgradesExistingV1DbInPlace() {
        val file = File(appCtx.filesDir, "lilcount.db")
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.beginTransactionNonExclusive()
            try {
                Migration.migrateInTx(db, RAW)
                db.execSQL("PRAGMA user_version=1")
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
            assertEquals(1, userVersion(db))
            assertTrue("前置：v1 库不该有 memory", !tables(db).contains("memory"))
        }
        openStore(RAW)
        rawDb().use { db ->
            assertEquals(5, userVersion(db))
            val t = tables(db)
            for (n in V2_TABLES) assertTrue("v1→v2 缺表 $n", t.contains(n))
            assertEquals("S1 数据不丢", 1, count("ledger"))
        }
    }

    /* 白名单：S2 表可用、会话表与向量表不开放给模型 */
    @Test
    fun whitelistCoversS2TablesButNotAgentSession() {
        for (n in listOf("memory", "proposal", "proposal_rev", "book_chunk", "book_fts", "book_index")) {
            assertTrue("白名单缺 $n", Schema.TABLES.contains(n))
        }
        assertTrue("agent_run 不得进白名单", !Schema.TABLES.contains("agent_run"))
        assertTrue("agent_msg 不得进白名单", !Schema.TABLES.contains("agent_msg"))
        assertTrue("book_vec 不进白名单", !Schema.TABLES.contains("book_vec"))
        assertEquals(5, Schema.USER_VERSION)
    }
}
