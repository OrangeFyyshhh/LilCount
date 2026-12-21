package com.orangefish.lilcount

import android.content.Context
import android.graphics.Paint
import com.orangefish.lilcount.ui.RdBlock
import com.orangefish.lilcount.ui.RdFlow
import com.orangefish.lilcount.ui.RdFlowItem
import com.orangefish.lilcount.ui.RdItem
import com.orangefish.lilcount.ui.RdPaginator
import com.orangefish.lilcount.ui.ReaderSettings
import com.orangefish.lilcount.ui.ReaderTurn
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

/** R5：阅读器设置 / 滚动排版 / 翻页阈值（design/reader-settings/spec.md §7.1）。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class ReaderSettingsTest {
    private lateinit var appCtx: Context
    private var store: DataStore? = null

    @Before fun setUp() {
        appCtx = RuntimeEnvironment.getApplication()
        for (s in arrayOf("", "-wal", "-shm")) File(File(appCtx.filesDir, "lilcount.db").path + s).delete()
    }

    @After fun tearDown() { store?.shutdown(); store = null }

    private fun openStore(): DataStore {
        val latch = CountDownLatch(1)
        val ds = DataStore(appCtx) { latch.countDown() }
        ds.dataBootstrap("""{"ledger":[],"portfolio":[],"prefs":{}}""")
        assertTrue(latch.await(20, TimeUnit.SECONDS)); store = ds; return ds
    }

    private fun paint(size: Float = 16f) = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size }

    private fun sampleBlocks(): List<RdBlock> {
        val sb = StringBuilder()
        for (i in 0 until 400) sb.append("第").append(i).append("段文字，用来撑满好几页并检验偏移。\n")
        val out = ArrayList<RdBlock>()
        val t1 = "开头一段\n" + sb
        out.add(RdBlock.Text(t1, 0))
        out.add(RdBlock.Pic("res/a.png", t1.length))
        out.add(RdBlock.Text("结尾一段文字\n" + sb.substring(0, 200), t1.length + 1))
        return out
    }

    /* 1. 默认与归一化 */
    @Test fun defaultsAndNormalization() {
        assertEquals("page", ReaderSettings.normFormat(null))
        assertEquals("page", ReaderSettings.normFormat(""))
        assertEquals("page", ReaderSettings.normFormat("page"))
        assertEquals("scroll", ReaderSettings.normFormat("scroll"))
        assertEquals("page", ReaderSettings.normFormat("SCROLL"))
        assertEquals("page", ReaderSettings.normFormat("x"))
        assertEquals("smooth", ReaderSettings.normStyle(null))
        assertEquals("smooth", ReaderSettings.normStyle(""))
        assertEquals("smooth", ReaderSettings.normStyle("smooth"))
        assertEquals("paper", ReaderSettings.normStyle("paper"))
        assertEquals("smooth", ReaderSettings.normStyle("PAPER"))
        assertEquals("smooth", ReaderSettings.normStyle("x"))
        assertEquals(ReaderSettings.Prefs("page", "smooth"), ReaderSettings.load(null))
    }

    /* 2. 存取往返 + 不破坏其它键 */
    @Test fun saveLoadRoundTripKeepsOtherKeys() {
        val ds = openStore()
        assertEquals("ok", ds.dataApply("""{"op":"prefs.set","prefs":{"sound":false}}"""))
        assertTrue(ReaderSettings.save(ds, ReaderSettings.Prefs("scroll", "paper")))
        assertEquals(ReaderSettings.Prefs("scroll", "paper"), ReaderSettings.load(ds))
        ds.withDb { db ->
            db.rawQuery("SELECT value FROM pref WHERE key=?", arrayOf("reader.format")).use { c ->
                assertTrue(c.moveToFirst()); assertEquals("\"scroll\"", c.getString(0))
            }
            db.rawQuery("SELECT value FROM pref WHERE key=?", arrayOf("sound")).use { c ->
                assertTrue(c.moveToFirst()); assertEquals("false", c.getString(0))
            }
        }
    }

    /* 3. 坏值 / 旧数据兼容 */
    @Test fun badAndOldDataFallBack() {
        val ds = openStore()
        ds.withDb { db ->
            db.execSQL("INSERT OR REPLACE INTO pref (key, value) VALUES (?,?)", arrayOf("reader.format", "\"garbage\""))
            db.execSQL("INSERT OR REPLACE INTO pref (key, value) VALUES (?,?)", arrayOf("reader.style", "\"paper\""))
        }
        assertEquals(ReaderSettings.Prefs("page", "paper"), ReaderSettings.load(ds))
        ds.withDb { db ->
            db.execSQL("DELETE FROM pref WHERE key=?", arrayOf("reader.style"))
            db.execSQL("INSERT OR REPLACE INTO pref (key, value) VALUES (?,?)", arrayOf("reader.format", "\"page\""))
        }
        assertEquals(ReaderSettings.Prefs("page", "smooth"), ReaderSettings.load(ds))
        ds.withDb { db -> db.execSQL("DELETE FROM pref WHERE key IN (?,?)", arrayOf("reader.format", "reader.style")) }
        assertEquals(ReaderSettings.Prefs("page", "smooth"), ReaderSettings.load(ds))
    }

    /* 4. RdFlow.layout 几何 */
    @Test fun flowLayoutGeometryMatchesPaginatorLines() {
        val blocks = sampleBlocks()
        val p = paint()
        val flow = RdFlow.layout(blocks, 300, p, 24) { 120 }
        assertTrue(flow.items.size > 10)
        var prev = -1
        for (it in flow.items) { assertTrue("y 必须严格递增：$prev → ${it.y}", it.y > prev); prev = it.y }
        val last = flow.items.last()
        assertEquals(last.y + last.h, flow.height)
        val pageLines = RdPaginator.paginate(blocks, 300, 600, p, 24) { 120 }.sumOf { pg -> pg.items.count { it is RdItem.Line } }
        assertEquals(pageLines, flow.items.count { it is RdFlowItem.Line })
        assertEquals(0, RdFlow.layout(emptyList(), 300, p, 24) { 120 }.items.size)
        assertEquals(0, RdFlow.layout(emptyList(), 300, p, 24) { 120 }.height)
        assertEquals(0, flow.indexAt(-1))
        val mid = flow.items.size / 2
        assertEquals(mid, flow.indexAt(flow.items[mid].y))
        assertEquals(flow.items.size - 1, flow.indexAt(flow.height + 10))
    }

    /* 5. RdFlow 偏移映射 */
    @Test fun flowOffsetMapping() {
        val flow = RdFlow.layout(sampleBlocks(), 300, paint(), 24) { 120 }
        var lastY = -1; var lastOff = -1
        for (it in flow.items.filterIsInstance<RdFlowItem.Line>()) {
            assertEquals(it.y, flow.yAt(it.srcOff))
            for (k in listOf(0, it.srcLen / 2, it.srcLen - 1).distinct()) {
                val off = it.srcOff + k
                assertTrue("offAt(yAt($off)) 误差过大", abs(flow.offAt(flow.yAt(off)) - off) <= 1)
            }
        }
        var prevY = -1; var prevOff = -1
        for (off in 0..flow.items.last().let { it.srcOff + 10 } step 7) {
            val y = flow.yAt(off); assertTrue(y >= prevY); prevY = y
            val o = flow.offAt(y); assertTrue(o >= prevOff); prevOff = o
        }
        assertEquals(flow.height, flow.yAt(Int.MAX_VALUE / 2))
        assertTrue(flow.offAt(flow.height) >= flow.items.last().srcOff)
        val empty = RdFlow.layout(emptyList(), 300, paint(), 24) { 120 }
        assertEquals(0, empty.yAt(100)); assertEquals(0, empty.offAt(100))
        val odd = RdFlow.layout(sampleBlocks(), 0, paint(), 0) { 120 }
        odd.yAt(0); odd.offAt(0)
        assertTrue(odd.height >= 0)
    }

    /* 6. 跨格式位置保持 + 百分比公式 */
    @Test fun crossFormatKeepsPosition() {
        val blocks = sampleBlocks()
        val p = paint()
        val pages = RdPaginator.paginate(blocks, 300, 600, p, 24) { 120 }
        val flow = RdFlow.layout(blocks, 300, p, 24) { 120 }
        assertTrue(pages.size > 1)
        for (pg in pages) {
            val probes = listOf(pg.start, (pg.start + pg.end) / 2, pg.end.coerceAtMost(pg.start + 40)).distinct()
            for (off in probes) {
                val mapped = flow.offAt(flow.yAt(off))
                assertEquals("off=$off 映射后跳页", RdPaginator.pageOf(pages, off), RdPaginator.pageOf(pages, mapped))
            }
        }
        val chars = 1000
        fun f(off: Int) = if (chars > 0) (off.toFloat() / chars).coerceIn(0f, 1f) else 0f
        assertEquals(0f, f(0)); assertEquals(1f, f(chars))
    }

    /* 7. 松手阈值 */
    @Test fun turnThreshold() {
        assertTrue(ReaderTurn.shouldComplete(0.30f, 0f, 1, 900f))
        assertFalse(ReaderTurn.shouldComplete(0.29f, 0f, 1, 900f))
        assertTrue(ReaderTurn.shouldComplete(0.10f, -900f, 1, 900f))
        assertFalse(ReaderTurn.shouldComplete(0.10f, 900f, 1, 900f))
        assertTrue(ReaderTurn.shouldComplete(0.30f, 0f, -1, 900f))
        assertFalse(ReaderTurn.shouldComplete(0.29f, 0f, -1, 900f))
        assertTrue(ReaderTurn.shouldComplete(0.10f, 900f, -1, 900f))
        assertFalse(ReaderTurn.shouldComplete(0.10f, -900f, -1, 900f))
        assertEquals(0.3f, ReaderTurn.progress(120f, 400), 0.0001f)
        assertEquals(1f, ReaderTurn.progress(-500f, 400), 0.0001f)
        assertEquals(1f, ReaderTurn.progress(50f, 0), 0.0001f)
    }
}
