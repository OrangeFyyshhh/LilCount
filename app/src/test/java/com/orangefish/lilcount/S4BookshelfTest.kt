package com.orangefish.lilcount

import android.graphics.Bitmap
import android.graphics.Color
import android.os.Looper
import com.orangefish.lilcount.ui.pages.DeletePump
import com.orangefish.lilcount.ui.pages.ShelfCovers
import com.orangefish.lilcount.ui.pages.ShelfLogic
import com.orangefish.lilcount.ui.pages.ShelfProgress
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowBitmapFactory
import java.io.File
import java.util.Calendar
import java.util.concurrent.CountDownLatch

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class S4BookshelfTest {
    private fun book(id: String, cover: Any? = JSONObject.NULL) = JSONObject()
        .put("id", id).put("title", "题$id").put("author", "")
        .put("chapters", JSONArray().put(JSONObject().put("title", "c1").put("chars", 100))
            .put(JSONObject().put("title", "c2").put("chars", 100)))
        .put("cover", cover)

    @Test
    fun sortByAtDescStableAndDayLabel() {
        val books = listOf(book("b1"), book("b2"), book("b3"), book("b4"), book("b5"))
        val p = mapOf(
            "b1" to ShelfProgress(0, 0, 100, 0),
            "b2" to ShelfProgress(0, 50, 100, 100),
            "b3" to ShelfProgress(0, 50, 100, 300),
            "b4" to ShelfProgress(0, 50, 100, 0)
        )
        assertEquals(listOf("b3", "b2", "b1", "b4", "b5"),
            ShelfLogic.sortBooks(books, p).map { it.getString("id") })
        val tie = books.associate { it.getString("id") to ShelfProgress(0, 0, 100, 50) }
        assertEquals(listOf("b1", "b2", "b3", "b4", "b5"),
            ShelfLogic.sortBooks(books, tie).map { it.getString("id") })
        assertEquals(-1L, ShelfLogic.atOf(ShelfProgress(0, 0, 0, 0)))
        assertEquals(100L, ShelfLogic.atOf(ShelfProgress(0, 0, 0, 100)))
        fun at(y: Int, m: Int, d: Int) = Calendar.getInstance().apply { set(y, m, d, 12, 0, 0) }.timeInMillis
        val now = at(2026, Calendar.DECEMBER, 18)
        assertEquals("今天", ShelfLogic.dayLabel(at(2026, Calendar.DECEMBER, 18), now))
        assertEquals("昨天", ShelfLogic.dayLabel(at(2026, Calendar.DECEMBER, 17), now))
        assertEquals("12月5日", ShelfLogic.dayLabel(at(2026, Calendar.DECEMBER, 5), now))
    }

    @Test
    fun pctFormulaClampsAndFallbackChars() {
        val ch = JSONArray().put(JSONObject().put("chars", 100)).put(JSONObject().put("chars", 200))
        assertEquals(0, ShelfLogic.pct(ch, null))
        assertEquals(0, ShelfLogic.pct(ch, ShelfProgress(0, 0, 100, 1)))
        assertEquals(25, ShelfLogic.pct(ch, ShelfProgress(0, 50, 100, 1)))
        assertEquals(50, ShelfLogic.pct(ch, ShelfProgress(1, 0, 200, 1)))
        assertEquals(100, ShelfLogic.pct(ch, ShelfProgress(1, 999, 200, 1)))
        assertEquals(50, ShelfLogic.pct(ch, ShelfProgress(9, 0, 200, 1)))
        val none = JSONArray().put(JSONObject().put("chars", 0))
        assertEquals(50, ShelfLogic.pct(none, ShelfProgress(0, 50, 100, 1)))
    }

    @Test
    fun coverRulesFileGuardAndPreviewHtml() {
        val ctx = RuntimeEnvironment.getApplication()
        assertFalse(ShelfLogic.hasCover(JSONObject().put("cover", JSONObject.NULL)))
        assertFalse(ShelfLogic.hasCover(JSONObject()))
        assertFalse(ShelfLogic.hasCover(JSONObject().put("cover", "")))
        assertTrue(ShelfLogic.hasCover(JSONObject().put("cover", "cover")))
        assertNull(ShelfLogic.coverFile(ctx.filesDir, "../b12345678"))
        assertNull(ShelfLogic.coverFile(ctx.filesDir, "B12345678"))
        assertNull(ShelfLogic.coverFile(ctx.filesDir, "b12345678"))
        val f = File(ctx.filesDir, "books/b12345678/res/cover").apply { parentFile!!.mkdirs(); writeText("x") }
        assertEquals(f, ShelfLogic.coverFile(ctx.filesDir, "b12345678"))
        val html = ShelfLogic.preview("<p>你好<b>世界</b></p>")
        assertTrue(html.toString().contains("你好世界"))
        assertFalse(html.toString().contains("<p>"))
        assertFalse(html.toString().contains("<b>"))
    }

    @Test
    fun coversAsyncDecodeCacheMissingAndFailure() {
        val ctx = RuntimeEnvironment.getApplication()
        ShelfCovers.clear()
        val f = File(ctx.filesDir, "books/b12345678/res/cover").apply { parentFile!!.mkdirs() }
        val src = Bitmap.createBitmap(500, 300, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        f.outputStream().use { src.compress(Bitmap.CompressFormat.PNG, 100, it) }
        var missing: Any? = "unset"
        ShelfCovers.load("b12345678", File(ctx.filesDir, "books/b12345678/res/nope")) { missing = it }
        assertNull(missing)
        val latch = CountDownLatch(1)
        var decoded: Bitmap? = null
        ShelfCovers.load("b12345678", f) { decoded = it; latch.countDown() }
        assertNull("未命中缓存必须异步", decoded)
        val deadline = System.currentTimeMillis() + 5000
        while (latch.count > 0 && System.currentTimeMillis() < deadline) {
            Thread.sleep(20); shadowOf(Looper.getMainLooper()).idle()
        }
        assertEquals(0, latch.count)
        assertNotNull(decoded)
        assertTrue(decoded!!.width in 1..300)
        var hit: Bitmap? = null
        ShelfCovers.load("b12345678", f) { hit = it }
        assertNotNull("命中缓存应同步回调", hit)
        val bad = File(ctx.filesDir, "books/b87654321/res/cover").apply { parentFile!!.mkdirs(); writeText("bad") }
        val failed = CountDownLatch(1)
        var first: Bitmap? = src
        ShadowBitmapFactory.setAllowInvalidImageData(false)
        try {
            ShelfCovers.load("b87654321", bad) { first = it; failed.countDown() }
            while (failed.count > 0 && System.currentTimeMillis() < deadline) {
                Thread.sleep(20); shadowOf(Looper.getMainLooper()).idle()
            }
            assertNull(first)
            var again: Any? = "unset"
            ShelfCovers.load("b87654321", bad) { again = it }
            assertNull("失败标记后不再异步", again)
        } finally {
            ShadowBitmapFactory.setAllowInvalidImageData(true)
        }
    }

    @Test
    fun deletePumpThrottlesToCapRetriesAndKeepsHead() {
        val pump = DeletePump(2)
        var pending = 0
        val sent = ArrayList<String>()
        val req: (String, String) -> Unit = { id, _ -> sent.add(id); pending++ }
        pump.enqueue(listOf("b1" to "1", "b2" to "2", "b3" to "3", "b4" to "4", "b5" to "5"))
        pump.drain({ pending }, req)
        assertEquals(listOf("b1", "b2"), sent)
        assertEquals(3, pump.pending())
        repeat(3) { pending--; pump.drain({ pending }, req) }
        assertEquals(listOf("b1", "b2", "b3", "b4", "b5"), sent)
        assertEquals(0, pump.pending())
        val p2 = DeletePump(2)
        p2.enqueue(listOf("x" to "", "y" to ""))
        var calls = 0
        p2.drain({ 0 }, { _, _ -> calls++; Unit })
        assertEquals(1, calls)
        assertEquals(2, p2.pending())
        p2.drain({ 0 }, { _, _ -> calls++; Unit })
        assertEquals(2, calls)
        assertEquals(2, p2.pending())
    }
}
