package com.orangefish.lilcount

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.graphics.Paint
import com.orangefish.lilcount.ui.RdBlock
import com.orangefish.lilcount.ui.RdItem
import com.orangefish.lilcount.ui.RdHtml
import com.orangefish.lilcount.ui.RdPaginator
import com.orangefish.lilcount.ui.ReaderProgress
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * S3-W4：阅读器（进度表迁移 / 旧键导入 / HTML 分页）与分享卡的可验证部分。
 * 视觉与真机手势见 spec-s3-ui-sidebar §12 第 11、12 条，这里只钉数据与纯逻辑。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class S3ReaderTest {

    private lateinit var appCtx: Context
    private var store: DataStore? = null

    companion object {
        const val RAW = """{"ledger":[{"id":"a","ts":1735689600000,"amount":12.34,"kind":"expense","cat":"food","note":"午餐"}],"portfolio":[],"prefs":{}}"""
    }

    @Before
    fun setUp() {
        appCtx = RuntimeEnvironment.getApplication()
        for (s in arrayOf("", "-wal", "-shm")) File(File(appCtx.filesDir, "lilcount.db").path + s).delete()
    }

    @After
    fun tearDown() {
        store?.shutdown()
        store = null
    }

    private fun openStore(raw: String = RAW): DataStore {
        val latch = CountDownLatch(1)
        val ds = DataStore(appCtx) { latch.countDown() }
        ds.dataBootstrap(raw)
        assertTrue("__dataReady 未回推", latch.await(20, TimeUnit.SECONDS))
        store = ds
        return ds
    }

    private fun userVersion(db: SQLiteDatabase): Int =
        db.rawQuery("PRAGMA user_version", null).use { if (it.moveToFirst()) it.getInt(0) else -1 }

    private fun hasTable(db: SQLiteDatabase, name: String): Boolean =
        db.rawQuery("SELECT name FROM sqlite_master WHERE type='table' AND name=?", arrayOf(name)).use { it.moveToFirst() }

    private fun count(db: SQLiteDatabase, table: String): Int =
        db.rawQuery("SELECT COUNT(*) FROM $table", null).use { if (it.moveToFirst()) it.getInt(0) else -1 }

    /* ---------------- 迁移：2 → 3 只加 book_progress，旧表与数据不动，可重跑 ---------------- */

    @Test
    fun upgradesV2ToV3InPlaceAndIsIdempotent() {
        val file = File(appCtx.filesDir, "lilcount.db")
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.beginTransactionNonExclusive()
            try {
                Migration.migrateInTx(db, RAW)
                Migration.migrateV2InTx(db)
                db.execSQL("PRAGMA user_version=2")
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
            assertEquals(2, userVersion(db))
            assertFalse("前置：v2 库不该有 book_progress", hasTable(db, "book_progress"))
        }
        val ds = openStore()
        ds.withDb { db ->
            assertEquals(5, userVersion(db))
            assertTrue(hasTable(db, "book_progress"))
            assertEquals("S1 数据不丢", 1, count(db, "ledger"))
            assertEquals("S2 表不丢", true, hasTable(db, "memory"))
            val cols = ArrayList<String>()
            db.rawQuery("PRAGMA table_info(book_progress)", null).use { c ->
                while (c.moveToNext()) cols.add(c.getString(1))
            }
            assertEquals(listOf("book_id", "chapter", "off", "chars", "font", "at"), cols)
            /* 进度表是内部表：不开放给模型 SQL */
            assertFalse(Schema.TABLES.contains("book_progress"))
            /* 幂等：再跑一次迁移不改结构、不动数据 */
            db.beginTransactionNonExclusive()
            try {
                Migration.migrateTo(db, 2)
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
            assertEquals(5, userVersion(db))
            assertEquals(1, count(db, "ledger"))
            assertEquals(true, hasTable(db, "book_progress"))
        }
    }

    /* ---------------- 「置位 → 重启 → 对齐」：needsReconcile 的 v2 库重启后也升到 3 ---------------- */

    @Test
    fun reconcileRestartMigratesV2ToV3() {
        val file = File(appCtx.filesDir, "lilcount.db")
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.beginTransactionNonExclusive()
            try {
                Migration.migrateInTx(db, RAW)
                Migration.migrateV2InTx(db)
                db.execSQL("PRAGMA user_version=2")
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
        val prefs = appCtx.getSharedPreferences("lilcount.data", Context.MODE_PRIVATE)
        prefs.edit().putBoolean("needsReconcile", true).commit()
        val ds = openStore()
        ds.withDb { db ->
            assertEquals(5, userVersion(db))
            assertTrue(hasTable(db, "book_progress"))
            assertEquals("对齐后账目仍来自镜像", 1, count(db, "ledger"))
        }
        assertFalse("reconcile 成功后标志必须清掉", prefs.getBoolean("needsReconcile", false))
    }

    /* ---------------- 旧 lilcount.reader 键 → book_progress（只补缺失，不覆盖，不删旧键） ---------------- */

    @Test
    fun legacyProgressImportsOnceWithoutOverwriting() {
        val ds = openStore()
        /* evaluateJavascript 回来的是 JSON 字符串字面量 */
        val legacy = "\"{\\\"v\\\":1,\\\"type\\\":2,\\\"pos\\\":{\\\"b1234567890\\\":{\\\"ch\\\":3,\\\"off\\\":42,\\\"at\\\":1735689600000}}}\""
        assertEquals(1, ReaderProgress.importLegacy(ds, legacy))
        val first = ReaderProgress.load(ds, "b1234567890")
        assertNotNull(first)
        assertEquals(3, first!!.chapter)
        assertEquals(42, first.off)
        assertEquals(2, first.font)
        /* 新进度已存在时旧键不得覆盖 */
        ReaderProgress.save(ds, "b1234567890", ReaderProgress.Pos(4, 7, 100, 1, 1L))
        assertEquals(1, ReaderProgress.importLegacy(ds, legacy))
        val again = ReaderProgress.load(ds, "b1234567890")!!
        assertEquals(4, again.chapter)
        assertEquals(7, again.off)
    }

    @Test
    fun legacyEntriesSkipBadJson() {
        assertEquals(0, ReaderProgress.legacyEntries(null).size)
        assertEquals(0, ReaderProgress.legacyEntries("not json").size)
        assertEquals(0, ReaderProgress.legacyEntries("{}").size)
        val ok = ReaderProgress.legacyEntries("{\"v\":1,\"pos\":{\"x\":{\"ch\":1,\"off\":2},\"y\":{\"ch\":-1}}}")
        assertEquals(1, ok.size)
        assertEquals("x", ok[0].id)
        assertEquals(1, ok[0].chapter)
        assertEquals(2, ok[0].off)
    }

    /* ---------------- 正文解析 / 分页（字号变化保持字符偏移） ---------------- */

    @Test
    fun htmlParseKeepsSourceOffsets() {
        val blocks = RdHtml.parse(
            "<p>你好&amp;世界</p><p><img src=\"https://appassets.local/book/b1234567890/res/a.png?w=640\"></p><p>尾</p>"
        )
        val texts = blocks.filterIsInstance<RdBlock.Text>()
        val pics = blocks.filterIsInstance<RdBlock.Pic>()
        assertEquals(1, pics.size)
        assertEquals("res/a.png", pics[0].name)
        assertTrue(texts.isNotEmpty())
        assertEquals("你好&世界", texts[0].text.trim())
        var last = -1
        for (b in blocks) {
            val at = when (b) {
                is RdBlock.Text -> b.srcStart
                is RdBlock.Pic -> b.srcStart
            }
            assertTrue("源偏移必须递增：$last → $at", at >= last)
            last = at
        }
    }

    @Test
    fun paginationKeepsOffsetWhenFontChanges() {
        val sb = StringBuilder()
        for (i in 0 until 400) sb.append("第").append(i).append("段文字，用来撑满好几页。\n")
        val blocks = RdHtml.parse("<p>" + sb + "</p>")
        fun paint(size: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size }

        val small = paint(16f)
        val pagesSmall = RdPaginator.paginate(blocks, 300, 600, small, 24) { 120 }
        assertTrue(pagesSmall.size > 1)
        val big = paint(22f)
        val pagesBig = RdPaginator.paginate(blocks, 300, 600, big, 32) { 120 }
        assertTrue(pagesBig.size > pagesSmall.size)
        var prev = -1
        for (p in pagesSmall) {
            assertTrue(p.start >= prev)
            prev = p.start
        }
        /* 同一个字符偏移在换字号后仍落在包含它的那一页 */
        for (probe in listOf(0, 50, 400, 1500)) {
            val idx = RdPaginator.pageOf(pagesBig, probe)
            assertTrue(idx in pagesBig.indices)
            assertTrue("offset $probe 应在第 $idx 页内（start=${pagesBig[idx].start}, next=${pagesBig.getOrNull(idx + 1)?.start}）",
                (idx == 0 || pagesBig[idx].start <= probe) &&
                    (idx == pagesBig.size - 1 || pagesBig[idx + 1].start > probe))
        }
        /* 每页的内容不超页高，且图片项有高度 */
        for (p in pagesBig) {
            var h = 0
            for (it in p.items) {
                h += when (it) {
                    is RdItem.Line -> 32
                    is RdItem.Pic -> it.height
                }
            }
            assertTrue("页高溢出：$h", h <= 600)
        }
    }
}
