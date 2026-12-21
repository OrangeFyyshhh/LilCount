package com.orangefish.lilcount

import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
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

/** R3：阅读器目录当前章居中 + 卡片反色区分（design/reader-toc/spec.md §7 / §8.4）。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ReaderTocTest {
    private fun field(o: Any, n: String): Any? = o.javaClass.getDeclaredField(n).apply { isAccessible = true }.get(o)
    private fun setField(o: Any, n: String, v: Any?) {
        o.javaClass.getDeclaredField(n).apply { isAccessible = true }.set(o, v)
    }
    private fun layout(v: View, w: Int, h: Int) {
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, w, h)
    }
    private fun chaptersJson(n: Int, title: (Int) -> String = { "第${it + 1}章" }): JSONArray = JSONArray().also { a ->
        for (i in 0 until n) a.put(JSONObject().put("title", title(i)).put("chars", 100).put("href", "c$i"))
    }
    private fun newReader(chapters: JSONArray, chapter: Int): ReaderScreen {
        val r = ReaderScreen(RuntimeEnvironment.getApplication(), null, { "[]" }, { _, _, _, _ -> null }, { _, _ -> null }, { false }, {}, {})
        setField(r, "chapters", chapters)
        setField(r, "chapter", chapter)
        return r
    }
    private fun openToc(r: ReaderScreen) {
        ReaderScreen::class.java.getDeclaredMethod("openToc").apply { isAccessible = true }.invoke(r)
        val c = RuntimeEnvironment.getApplication()
        layout(r, c.dp(390f), c.dp(844f))
        ShadowLooper.idleMainLooper()
    }
    private fun scrollView(r: ReaderScreen): ScrollView {
        var found: ScrollView? = null
        fun walk(x: View) {
            if (x is ScrollView) found = x
            if (x is ViewGroup) for (i in 0 until x.childCount) walk(x.getChildAt(i))
        }
        walk(r)
        return found ?: error("scroll view not found")
    }
    private fun rowList(sv: ScrollView, n: Int): LinearLayout {
        var found: LinearLayout? = null
        fun walk(x: View) {
            if (x is LinearLayout && x.childCount == n &&
                (0 until x.childCount).all { x.getChildAt(it) is TextView }
            ) found = x
            if (x is ViewGroup) for (i in 0 until x.childCount) walk(x.getChildAt(i))
        }
        walk(sv)
        return found ?: error("toc list not found")
    }
    private fun rows(sv: ScrollView, n: Int): List<TextView> {
        val list = rowList(sv, n)
        return (0 until list.childCount).map { list.getChildAt(it) as TextView }
    }
    private fun topIn(v: View, ancestor: View): Int {
        var top = 0
        var p: View? = v
        while (p != null && p !== ancestor) { top += p.top; p = p.parent as? View }
        return top
    }
    private fun bg(tv: TextView): GradientDrawable = tv.background as GradientDrawable
    /* §7.1 / §8.4.1 tocCenterScroll 纯函数 */
    @Test fun tocCenterScrollFormula() {
        assertEquals(750, tocCenterScroll(1000, 100, 600, 3000))
        assertEquals(0, tocCenterScroll(0, 100, 600, 3000))
        assertEquals(2400, tocCenterScroll(2900, 100, 600, 3000))
        assertEquals(0, tocCenterScroll(100, 100, 600, 500))
        assertEquals(0, tocCenterScroll(100, 100, 0, 3000))
        assertEquals(0, tocCenterScroll(100, 100, -10, 3000))
        assertEquals(0, tocCenterScroll(100, 0, 600, 3000))
        assertEquals(0, tocCenterScroll(100, -5, 600, 3000))
        assertEquals(0, tocCenterScroll(-500, 100, 600, 3000))
        assertEquals(2400, tocCenterScroll(10000, 100, 600, 3000))
    }
    /* §7.2 / §8.4.2 打开自动居中：中间章 / 首章 / 末章 / 不足一屏 */
    @Test fun opensCenteredAndClamps() {
        val mid = newReader(chaptersJson(30), 15)
        openToc(mid)
        val sv = scrollView(mid)
        val row = rows(sv, 30)[15]
        val expected = tocCenterScroll(topIn(row, sv), row.height, sv.height, sv.getChildAt(0).height)
        assertTrue("expected > 0", expected > 0)
        assertEquals(expected, sv.scrollY)
        val first = newReader(chaptersJson(30), 0)
        openToc(first)
        assertEquals(0, scrollView(first).scrollY)
        val last = newReader(chaptersJson(30), 29)
        openToc(last)
        val svLast = scrollView(last)
        assertEquals(svLast.getChildAt(0).height - svLast.height, svLast.scrollY)
        val short = newReader(chaptersJson(3), 1)
        openToc(short)
        val svShort = scrollView(short)
        assertTrue(svShort.getChildAt(0).height <= svShort.height)
        assertEquals(0, svShort.scrollY)
    }
    /* §7.3 / §7.4 / §8.4.3 卡片反色与几何 */
    @Test fun currentCardInvertedAndOthersSurface2() {
        val r = newReader(chaptersJson(12), 4)
        val c = r.context
        openToc(r)
        val rs = rows(scrollView(r), 12)
        for (i in rs.indices) {
            val row = rs[i]
            val gd = bg(row)
            val lp = row.layoutParams as LinearLayout.LayoutParams
            assertEquals(c.dp(T.radius.card).toFloat(), gd.cornerRadius, 0.01f)
            assertEquals(c.dp(T.size.touch), row.minHeight)
            assertEquals(c.dp(T.space.m), row.paddingLeft)
            assertEquals(c.dp(T.space.m), row.paddingRight)
            assertEquals(c.dp(T.space.s), row.paddingTop)
            assertEquals(c.dp(T.space.s), row.paddingBottom)
            assertEquals(if (i < rs.size - 1) c.dp(T.space.s) else 0, lp.bottomMargin)
            assertEquals("${i + 1}. 第${i + 1}章" + if (i == 4) " · 当前" else "", row.text.toString())
            assertEquals(row.text.toString(), row.contentDescription)
            if (i == 4) {
                assertEquals(c.color(T.color.accent), gd.color?.defaultColor)
                assertEquals(c.color(T.color.onAccent), row.currentTextColor)
                assertTrue(row.text.endsWith(" · 当前"))
            } else {
                assertEquals(c.color(T.color.surface2), gd.color?.defaultColor)
                assertEquals(c.color(T.color.ink), row.currentTextColor)
                assertFalse(row.text.endsWith(" · 当前"))
            }
        }
    }
    /* §7.5 / §8.4.5 空标题回退 / 空目录 / 越界 */
    @Test fun blankTitleEmptyAndOutOfRange() {
        val arr = JSONArray()
            .put(JSONObject().put("title", "").put("chars", 10).put("href", "c0"))
            .put(JSONObject().put("title", "   ").put("chars", 10).put("href", "c1"))
        val r = newReader(arr, 0)
        openToc(r)
        val rs = rows(scrollView(r), 2)
        assertEquals("1. 第 1 章 · 当前", rs[0].text.toString())
        assertEquals("2. 第 2 章", rs[1].text.toString())
        val empty = newReader(JSONArray(), 0)
        openToc(empty)
        val svEmpty = scrollView(empty)
        assertEquals(0, svEmpty.scrollY)
        val texts = buildList {
            fun walk(x: View) {
                if (x is TextView) add(x)
                if (x is ViewGroup) for (i in 0 until x.childCount) walk(x.getChildAt(i))
            }
            walk(svEmpty)
        }
        assertEquals(1, texts.size)
        assertEquals("目录 · 共 0 章", texts[0].text.toString())
        val oor = newReader(chaptersJson(5), 99)
        val c = oor.context
        openToc(oor)
        val svOor = scrollView(oor)
        assertEquals(0, svOor.scrollY)
        for (row in rows(svOor, 5)) {
            assertEquals(c.color(T.color.surface2), bg(row).color?.defaultColor)
            assertEquals(c.color(T.color.ink), row.currentTextColor)
            assertFalse(row.text.endsWith(" · 当前"))
        }
    }
    /* §7.6 / §8.4.4 点选跳章 */
    @Test fun clickRowJumpsToChapter() {
        val r = newReader(chaptersJson(12), 3)
        openToc(r)
        rows(scrollView(r), 12)[5].performClick()
        ShadowLooper.idleMainLooper()
        assertEquals(5, field(r, "chapter") as Int)
        val sheet = field(r, "sheet")
        val closed = field(r, "tocOpen") == false || (sheet is BottomSheet && sheet.isClosing)
        assertTrue("sheet should be dismissed or closing", closed)
    }
    /* §7.9 长标题 / 长目录 */
    @Test fun longTitleWrapsAndThousandChaptersNoExtraContainers() {
        val r1 = newReader(chaptersJson(1) { "长".repeat(80) }, 0)
        openToc(r1)
        val row = rows(scrollView(r1), 1)[0]
        assertEquals(Int.MAX_VALUE, row.maxLines)
        assertNull(row.ellipsize)
        val r2 = newReader(chaptersJson(1000), 500)
        openToc(r2)
        val list = rowList(scrollView(r2), 1000)
        assertEquals(1000, list.childCount)
        assertTrue((0 until list.childCount).all { list.getChildAt(it) is TextView })
    }
}
