package com.orangefish.lilcount

import android.graphics.Paint
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.orangefish.lilcount.ui.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.util.Collections
import java.util.concurrent.*
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.roundToInt
/** R2：阅读器自动切换章节 + 相邻章预加载（design/reader-auto-chapter/spec.md §7 第 1–13 条）。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ReaderAutoChapterTest {
    private data class Ch(val title: String, val href: String, val text: String, val images: JSONArray = JSONArray(), val chars: Int = text.replace(Regex("<[^>]+>"), "").length)
    private class Fake(val chapters: List<Ch>) {
        val calls = ConcurrentHashMap<String, AtomicInteger>()
        val latches = ConcurrentHashMap<String, CountDownLatch>()
        val failing = Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())
        val listJson = JSONArray().put(JSONObject().put("id", "b1").put("title", "测试书").put("chapters",
            JSONArray().also { a -> chapters.forEach { a.put(JSONObject().put("title", it.title).put("href", it.href).put("chars", it.chars)) } })).toString()
        fun read(href: String, off: Int): String? {
            calls.computeIfAbsent(href) { AtomicInteger() }.incrementAndGet()
            latches[href]?.await(5, TimeUnit.SECONDS)
            if (failing.contains(href)) return null
            val c = chapters.firstOrNull { it.href == href } ?: return null
            return JSONObject().put("start", off).put("text", c.text).put("images", c.images).put("chars", c.chars).toString()
        }
        fun count(href: String) = calls[href]?.get() ?: 0
        fun called() = calls.filterValues { it.get() > 0 }.keys.toSet()
    }
    private fun para(len: Int) = "阅读器自动切换章节和相邻章预取测试文字".let { b -> StringBuilder().apply { while (length < len) append(b) }.substring(0, len) }
    private fun html(p: Int, l: Int) = (0 until p).joinToString("") { (if (it > 0) "</p><p>" else "<p>") + para(l) } + "</p>"
    private fun ch(t: String, h: String, x: String, img: JSONArray = JSONArray()) = Ch(t, h, x, img)
    private fun layout(v: View, w: Int, h: Int) {
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, w, h)
    }
    private fun newReader(fake: Fake, w: Int = 390, h: Int = 844): ReaderScreen {
        val c = RuntimeEnvironment.getApplication()
        return ReaderScreen(c, null, { fake.listJson }, { _, href, off, _ -> fake.read(href, off) }, { _, _ -> null }, { true }, {}, {})
            .also { layout(it, c.dp(w.toFloat()), c.dp(h.toFloat())) }
    }
    private fun waitUntil(ms: Long = 4000, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) { ShadowLooper.idleMainLooper(); if (cond()) return; Thread.sleep(10) }
        ShadowLooper.idleMainLooper(); assertTrue("等待条件超时", cond())
    }
    private fun tap(r: ReaderScreen, right: Boolean) {
        val t = SystemClock.uptimeMillis(); val x = r.width * if (right) 0.9f else 0.1f; val y = r.height * 0.5f
        r.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, y, 0))
        r.dispatchTouchEvent(MotionEvent.obtain(t, t + 10, MotionEvent.ACTION_UP, x, y, 0))
    }
    private fun textViews(v: View): List<Pair<View, String>> = buildList {
        fun walk(x: View) { if (x is TextView) add(x to (x.text?.toString() ?: "")); if (x is ViewGroup) for (i in 0 until x.childCount) walk(x.getChildAt(i)) }
        walk(v)
    }
    private fun hasText(v: View, s: String) = textViews(v).any { it.second == s }
    private fun field(o: Any, n: String): Any? = o.javaClass.getDeclaredField(n).apply { isAccessible = true }.get(o)
    private fun setField(o: Any, n: String, v: Any?) { o.javaClass.getDeclaredField(n).apply { isAccessible = true }.set(o, v) }
    private fun chapter(r: ReaderScreen) = field(r, "chapter") as Int
    private fun pageIndex(r: ReaderScreen) = field(r, "pageIndex") as Int
    private fun loading(r: ReaderScreen) = field(r, "loading") as Boolean
    @Suppress("UNCHECKED_CAST") private fun pages(r: ReaderScreen) = field(r, "pages") as List<RdPage>
    private fun cache(r: ReaderScreen) = field(r, "chapterCache") as Map<*, *>
    @Suppress("UNCHECKED_CAST") private fun prefetching(r: ReaderScreen) = field(r, "prefetching") as Set<Int>
    private fun stateHost(r: ReaderScreen) = field(r, "stateHost") as View
    private fun footerText(r: ReaderScreen) = field(r, "footerText") as TextView
    private fun footerBar(r: ReaderScreen) = field(r, "footerBar") as View
    private fun footerFill(r: ReaderScreen) = field(r, "footerBarFill") as View
    private fun ready(r: ReaderScreen, c: Int? = null) = waitUntil { !loading(r) && pages(r).isNotEmpty() && (c == null || chapter(r) == c) }
    private fun cycleFont(r: ReaderScreen) { ReaderScreen::class.java.getDeclaredMethod("cycleFont").apply { isAccessible = true }.invoke(r) }

    /* §7.1 预取相邻章 */
    @Test fun prefetchesAdjacent() {
        val fake = Fake((1..5).map { ch("第${it}章", "c$it", html(31, 60)) })
        val r = newReader(fake); r.show("b1", 0); ready(r, 0)
        waitUntil { fake.count("c2") == 1 && prefetching(r).isEmpty() }
        assertTrue(pages(r).size > 1); assertEquals(setOf("c1", "c2"), fake.called())
        assertEquals(0, fake.count("c3") + fake.count("c4") + fake.count("c5"))
    }
    /* §7.2 缓存命中不重读、不出现加载态 */
    @Test fun cachedSwitchDoesNotReload() {
        val fake = Fake((1..5).map { ch("第${it}章", "c$it", html(31, 60)) })
        val r = newReader(fake); r.show("b1", 0); ready(r, 0)
        waitUntil { fake.count("c2") == 1 && prefetching(r).isEmpty() }
        val n = pages(r).size; assertTrue(n > 1)
        repeat(n) { tap(r, true); ShadowLooper.idleMainLooper(); assertTrue(stateHost(r).visibility != View.VISIBLE) }
        assertEquals(1, chapter(r)); assertEquals(0, pageIndex(r)); assertEquals(1, fake.count("c2"))
        assertEquals("第 2 / 5 章 · 20% · 1/${pages(r).size} 页", footerText(r).text.toString())
    }
    /* §7.3 回退落到上一章最后一页（D1） */
    @Test fun prevLandsOnLastPage() {
        val fake = Fake((1..3).map { ch("第${it}章", "c$it", html(61, 60)) })
        val r = newReader(fake); r.show("b1", 1); ready(r, 1)
        waitUntil { fake.count("c1") == 1 && fake.count("c3") == 1 && prefetching(r).isEmpty() }
        assertEquals(3, pages(r).size); val before = fake.count("c1")
        tap(r, false); ShadowLooper.idleMainLooper()
        assertEquals(0, chapter(r)); assertEquals(2, pageIndex(r)); assertEquals(before, fake.count("c1"))
        val f = footerText(r).text.toString(); assertTrue(f, f.startsWith("第 1 / 3 章") && f.endsWith("3/3 页"))
    }
    /* §7.4 边界提示保留 */
    @Test fun boundariesKeepToasts() {
        val fake = Fake((1..3).map { ch("第${it}章", "c$it", html(2, 20)) })
        val r = newReader(fake); r.show("b1", 0); ready(r, 0)
        waitUntil { fake.count("c2") == 1 && prefetching(r).isEmpty() }
        val before = fake.count("c1"); tap(r, false); ShadowLooper.idleMainLooper()
        assertEquals(0, chapter(r)); assertEquals(0, pageIndex(r)); assertEquals(before, fake.count("c1")); assertTrue(hasText(r, "已经是第一页"))
        tap(r, true); ready(r, 1); waitUntil { fake.count("c3") == 1 && prefetching(r).isEmpty() }
        tap(r, true); ready(r, 2); val last = fake.count("c3"); tap(r, true); ShadowLooper.idleMainLooper()
        assertEquals(2, chapter(r)); assertEquals(last, fake.count("c3")); assertTrue(hasText(r, "已经是最后一页"))
    }
    /* §7.5 缓存上限 3（LRU） */
    @Test fun cacheLruMaxThree() {
        val fake = Fake((1..6).map { ch("第${it}章", "c$it", html(2, 20)) })
        val r = newReader(fake); r.show("b1", 0); ready(r, 0)
        for (t in 1..5) {
            waitUntil { cache(r).containsKey(t) && prefetching(r).isEmpty() }; tap(r, true)
            waitUntil { chapter(r) == t && !loading(r) }; assertTrue(cache(r).size <= 3)
        }
        assertTrue(cache(r).containsKey(5)); assertEquals(3, cache(r).size)
        for (t in intArrayOf(4, 3, 2)) { tap(r, false); waitUntil { chapter(r) == t && !loading(r) && prefetching(r).isEmpty() } }
        assertEquals(2, fake.count("c3")); assertTrue(cache(r).size <= 3)
    }
    /* §7.6 加载中重复触发被忽略 */
    @Test fun repeatedTurnWhileLoadingIgnored() {
        val fake = Fake((1..4).map { ch("第${it}章", "c$it", html(2, 20)) })
        val latch = CountDownLatch(1); fake.latches["c2"] = latch
        val r = newReader(fake)
        try {
            r.show("b1", 0); ready(r, 0); tap(r, true); assertEquals(1, chapter(r))
            tap(r, true); ShadowLooper.idleMainLooper(); Thread.sleep(60); ShadowLooper.idleMainLooper()
            assertEquals(1, chapter(r)); assertEquals(0, fake.count("c3"))
        } finally { latch.countDown() }
        waitUntil { chapter(r) == 1 && !loading(r) && footerText(r).text.toString().startsWith("第 2 / 4 章") }
    }
    /* §7.7 字号变化清缓存并重新预取 */
    @Test fun fontChangeClearsCache() {
        val fake = Fake((1..3).map { ch("第${it}章", "c$it", html(28, 60)) })
        val r = newReader(fake); r.show("b1", 0); ready(r, 0)
        waitUntil { fake.count("c2") == 1 && prefetching(r).isEmpty() }; val before = pages(r).size
        cycleFont(r); waitUntil { fake.count("c2") >= 2 && prefetching(r).isEmpty() }
        cycleFont(r); waitUntil { fake.count("c2") >= 3 && prefetching(r).isEmpty() }
        assertNotEquals(before, pages(r).size); assertTrue(fake.count("c2") >= 2)
    }
    /* §7.8 尺寸变化清缓存并重新预取 */
    @Test fun sizeChangeClearsCache() {
        val fake = Fake((1..3).map { ch("第${it}章", "c$it", html(31, 60)) })
        val r = newReader(fake); r.show("b1", 0); ready(r, 0)
        waitUntil { fake.count("c2") == 1 && prefetching(r).isEmpty() }
        val c = RuntimeEnvironment.getApplication(); layout(r, c.dp(360f), c.dp(800f))
        waitUntil { fake.count("c2") >= 2 && prefetching(r).isEmpty() }; assertTrue(fake.count("c2") >= 2)
    }
    /* §7.9 纯图片章可继续前进 */
    @Test fun imageOnlyChapterAdvances() {
        val img = JSONArray().put(JSONObject().put("name", "res/pic.png").put("w", 100).put("h", 100))
        val fake = Fake(listOf(ch("第1章", "c1", "<img src=\"https://appassets.local/book/b1/res/pic.png\">", img),
            ch("第2章", "c2", html(2, 20)), ch("第3章", "c3", html(2, 20))))
        val r = newReader(fake); r.show("b1", 0); ready(r, 0); assertEquals(0, fake.chapters[0].chars)
        tap(r, true); waitUntil { chapter(r) == 1 && !loading(r) && footerText(r).text.toString().startsWith("第 2 / 3 章") }
        assertFalse(hasText(r, "这一章是空的"))
    }
    /* §7.10 空 href 章 */
    @Test fun emptyHrefSkipsAndBlocks() {
        val fake = Fake(listOf(ch("第1章", "c1", html(2, 20)), ch("第2章", "", html(2, 20)), ch("第3章", "c3", html(2, 20))))
        val r = newReader(fake); r.show("b1", 0); ready(r, 0); waitUntil { prefetching(r).isEmpty() }
        assertEquals(0, fake.count("")); tap(r, true); ShadowLooper.idleMainLooper()
        assertEquals(1, chapter(r)); assertEquals(View.VISIBLE, stateHost(r).visibility); assertTrue(hasText(r, "这一章是空的"))
        tap(r, false); tap(r, true); ShadowLooper.idleMainLooper(); assertEquals(1, chapter(r))
    }
    /* §7.11 读失败走既有错误态、预取失败静默 */
    @Test fun readFailureAndSilentPrefetch() {
        val fake = Fake((1..3).map { ch("第${it}章", "c$it", html(2, 20)) }); fake.failing.add("c2")
        val r = newReader(fake); r.show("b1", 0); ready(r, 0); waitUntil { fake.count("c2") == 1 && prefetching(r).isEmpty() }
        assertEquals(View.GONE, stateHost(r).visibility); assertFalse(hasText(r, "这一章读不出来")); assertFalse(cache(r).containsKey(1))
        tap(r, true); waitUntil { hasText(r, "这一章读不出来") && hasText(r, "重试") }; assertEquals(1, chapter(r))
        fake.failing.remove("c2"); textViews(r).first { it.second == "重试" }.first.performClick()
        waitUntil { chapter(r) == 1 && !loading(r) && footerText(r).text.toString().startsWith("第 2 / 3 章") }
        assertEquals(View.GONE, stateHost(r).visibility)
    }
    /* §7.12 分段绝对偏移（纯函数） */
    @Test fun paginatorBaseOffsets() {
        val blocks = RdHtml.parse(html(20, 50)); val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 18f }
        val zero = RdPaginator.paginate(blocks, 300, 600, p, 26) { 120 }
        val m = RdPaginator::class.java.declaredMethods.firstOrNull { it.name == "paginate" && it.parameterCount == 7 }
        assertTrue("paginate 应支持 base", m != null)
        val pic: (String) -> Int = { 120 }
        @Suppress("UNCHECKED_CAST") val shifted = m!!.invoke(RdPaginator, blocks, 300, 600, p, 26, 5000, pic) as List<RdPage>
        assertTrue(zero.isNotEmpty()); assertEquals(zero.size, shifted.size)
        for (i in zero.indices) {
            assertTrue(shifted[i].start >= 5000 && shifted[i].end >= shifted[i].start)
            assertEquals(zero[i].start, shifted[i].start - 5000); assertEquals(zero[i].end, shifted[i].end - 5000)
        }
    }
    /* §7.13 renderFooter 公式 */
    @Test fun renderFooterFormula() {
        val r = newReader(Fake((1..12).map { ch("第${it}章", "c$it", html(2, 10)) }))
        val arr = JSONArray(); for (i in 0 until 12) arr.put(JSONObject().put("title", "第${i + 1}章").put("href", "c${i + 1}").put("chars", 20))
        setField(r, "chapters", arr); setField(r, "chapter", 2); setField(r, "bookTitle", "测试书")
        val ft = footerText(r); val bar = footerBar(r); val fill = footerFill(r); assertTrue(bar.width > 0)
        val render = ReaderScreen::class.java.getDeclaredMethod("renderFooter", Float::class.javaPrimitiveType, String::class.java)
            .apply { isAccessible = true }
        fun call(f: Float, t: String?) { render.invoke(r, f, t) }
        call(0f, null); assertEquals("第 3 / 12 章 · 17%", ft.text.toString()); assertFalse(ft.text.contains("页")); assertEquals(0, fill.layoutParams.width)
        call(0.5f, "3/12 页"); assertEquals("第 3 / 12 章 · 21% · 3/12 页", ft.text.toString()); assertEquals((bar.width * 0.5f).roundToInt(), fill.layoutParams.width)
        call(1f, "3/12 页"); assertEquals("第 3 / 12 章 · 25% · 3/12 页", ft.text.toString()); assertEquals(bar.width, fill.layoutParams.width)
        call(-1f, null); assertEquals("第 3 / 12 章 · 17%", ft.text.toString()); assertEquals(0, fill.layoutParams.width)
        call(2f, null); assertEquals("第 3 / 12 章 · 25%", ft.text.toString()); assertEquals(bar.width, fill.layoutParams.width)
    }
}
