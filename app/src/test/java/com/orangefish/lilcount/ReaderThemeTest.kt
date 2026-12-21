package com.orangefish.lilcount

import android.content.Context
import android.graphics.Paint
import android.graphics.drawable.*
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import com.orangefish.lilcount.ui.*
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.json.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/** R4：阅读器白天 / 夜晚模式（design/reader-theme/spec.md §7 第 1–6 条）。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ReaderThemeTest {
    private fun field(o: Any, n: String): Any? = o.javaClass.getDeclaredField(n).apply { isAccessible = true }.get(o)
    private fun bg(v: View): Int = when (val d = v.background) {
        is ColorDrawable -> d.color
        is GradientDrawable -> d.color!!.defaultColor
        else -> error("no solid background")
    }
    private fun findText(v: View, s: String): TextView? {
        if (v is TextView && v.text.toString() == s) return v
        if (v is ViewGroup) for (i in 0 until v.childCount) findText(v.getChildAt(i), s)?.let { return it }
        return null
    }
    private fun layout(v: View, w: Int, h: Int) {
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, w, h)
    }
    private fun waitReady(r: ReaderScreen) {
        val end = System.currentTimeMillis() + 4000
        while (System.currentTimeMillis() < end) {
            ShadowLooper.idleMainLooper()
            if (field(r, "loading") == false && (field(r, "pages") as List<*>).isNotEmpty()) return
            Thread.sleep(10)
        }
        error("reader not ready")
    }
    private fun newReader(): Pair<ReaderScreen, AtomicInteger> {
        val c = RuntimeEnvironment.getApplication(); val calls = AtomicInteger()
        val list = JSONArray().put(JSONObject().put("id", "b1").put("title", "书").put("chapters",
            JSONArray().put(JSONObject().put("title", "第1章").put("href", "c1").put("chars", 200)))).toString()
        val raw = JSONObject().put("start", 0).put("images", JSONArray())
            .put("text", "<p>" + "阅读器白天夜晚切换只换色不重排分页位置保持不变测试文字".repeat(30) + "</p>").toString()
        val r = ReaderScreen(c, null, { list }, { _, _, _, _ -> calls.incrementAndGet(); raw }, { _, _ -> null }, { true }, {}, {})
        layout(r, c.dp(390f), c.dp(844f)); return r to calls
    }
    @Test fun normalizeAndResolve() {
        assertEquals("day", ReaderTheme.normalize("day")); assertEquals("night", ReaderTheme.normalize("night"))
        for (raw in listOf(null, "", "ink", "paper", "dark", "x")) assertNull(ReaderTheme.normalize(raw))
        assertEquals("night", ReaderTheme.resolve(null, false)); assertEquals("day", ReaderTheme.resolve(null, true))
        assertEquals("day", ReaderTheme.resolve("day", true)); assertEquals("night", ReaderTheme.resolve("night", false))
        assertEquals("day", ReaderTheme.resolve("bogus", true)); assertEquals("night", ReaderTheme.resolve("bogus", false))
    }
    @Test fun persistsWithoutTouchingOtherKeys() {
        val ctx = RuntimeEnvironment.getApplication(); val prefs = ctx.getSharedPreferences("lilcount.ui", Context.MODE_PRIVATE)
        prefs.edit().putString("scheme", "paper").putBoolean("flag.x", true).putString("other", "keep").commit()
        assertTrue(ReaderTheme.save(ctx, "day")); assertEquals("day", prefs.getString("reader.theme", null)); assertEquals("day", ReaderTheme.load(ctx))
        assertTrue(ReaderTheme.save(ctx, "night")); assertEquals("night", prefs.getString("reader.theme", null)); assertEquals("night", ReaderTheme.load(ctx))
        assertFalse(ReaderTheme.save(ctx, "bogus")); assertEquals("night", prefs.getString("reader.theme", null))
        assertEquals("paper", prefs.getString("scheme", null)); assertTrue(prefs.getBoolean("flag.x", false)); assertEquals("keep", prefs.getString("other", null))
    }
    @Test fun skinResolvesBothTokenSets() {
        val ctx = RuntimeEnvironment.getApplication(); val skin = ReaderSkin(ctx)
        assertEquals(0xFFF5F5F5.toInt(), skin.color(false, R.color.t_bg)); assertEquals(0xFF050505.toInt(), skin.color(true, R.color.t_bg))
        assertEquals(0xFF0A0A0A.toInt(), skin.color(false, R.color.t_ink)); assertEquals(0xFFF2F2F2.toInt(), skin.color(true, R.color.t_ink))
        val pairs = listOf(
            Triple(R.color.t_surface, 0xFFFFFFFF.toInt(), 0xFF0C0C0C.toInt()), Triple(R.color.t_surface2, 0xFFECECEC.toInt(), 0xFF141414.toInt()),
            Triple(R.color.t_ink2, 0xFF4A4A4A.toInt(), 0xFFB6B6B6.toInt()), Triple(R.color.t_ink3, 0xFF6A6A6A.toInt(), 0xFF808080.toInt()),
            Triple(R.color.t_accent, 0xFF0A0A0A.toInt(), 0xFFFFFFFF.toInt()), Triple(R.color.t_on_accent, 0xFFFFFFFF.toInt(), 0xFF050505.toInt())
        )
        for ((res, day, night) in pairs) { assertEquals(day, skin.color(false, res)); assertEquals(night, skin.color(true, res)) }
        assertEquals(0xFF050505.toInt(), ctx.getColor(R.color.t_bg))
    }
    @Test fun switchKeepsPageAndUpdatesColors() {
        val (r, calls) = newReader(); r.show("b1", 0); waitReady(r)
        val pv = field(r, "pageView") as ReaderPageView; val paint = field(r, "textPaint") as Paint
        val pg = pv.page!!; val ch0 = field(r, "chapter") as Int; val idx0 = field(r, "pageIndex") as Int
        val before = calls.get(); assertEquals(ReaderTheme.NIGHT, r.readerMode()); assertTrue(r.setReaderMode(ReaderTheme.DAY))
        assertSame(pg, pv.page); assertEquals(0xFF0A0A0A.toInt(), paint.color); assertEquals(ReaderTheme.DAY, r.readerMode())
        assertEquals("day", ReaderTheme.load(r.context)); assertEquals(ch0, field(r, "chapter")); assertEquals(idx0, field(r, "pageIndex")); assertEquals(before, calls.get())
        assertEquals(r.readerColor(T.color.bg), bg(r)); assertEquals(r.readerColor(T.color.bg), bg(field(r, "topBar") as View))
        val header = field(r, "headerTitle") as TextView
        assertEquals(r.readerColor(T.color.ink), header.currentTextColor)
        assertEquals(r.readerColor(T.color.ink3), (field(r, "footerText") as TextView).currentTextColor)
        assertEquals(r.readerColor(T.color.surface2), bg(field(r, "footerBar") as View)); assertEquals(r.readerColor(T.color.accent), bg(field(r, "footerBarFill") as View))
        assertEquals(r.readerColor(T.color.surface2), pv.placeholderBg); assertEquals(r.readerColor(T.color.ink3), pv.placeholderInk)
        val top = field(r, "topBar") as ViewGroup
        for (i in 0 until top.childCount) { val tv = top.getChildAt(i) as? TextView ?: continue; if (tv !== header) assertEquals(r.readerColor(T.color.ink2), tv.currentTextColor) }
        assertTrue(r.setReaderMode(ReaderTheme.NIGHT)); assertSame(pg, pv.page); assertEquals(0xFFF2F2F2.toInt(), paint.color); assertEquals(before, calls.get())
        assertFalse(r.setReaderMode("bogus")); assertEquals(ReaderTheme.NIGHT, r.readerMode())
    }
    @Test fun sheetAndStateUseColorOf() {
        val ctx = RuntimeEnvironment.getApplication(); val skin = ReaderSkin(ctx)
        val host = FrameLayout(ctx); val sheet = BottomSheet(host, "标题", View(ctx)) {}
        val backdrop = field(sheet, "backdrop") as View; val panel = field(sheet, "panel") as View
        val title = field(sheet, "titleView") as TextView; val grabber = field(sheet, "grabber") as View
        assertEquals(ctx.color(T.color.scrim), bg(backdrop)); assertEquals(ctx.color(T.color.surface), bg(panel))
        assertEquals(ctx.color(T.color.ink), title.currentTextColor); assertEquals(ctx.color(T.color.sep), bg(grabber))
        sheet.colorOf = { skin.color(false, it) }
        assertEquals(skin.color(false, T.color.scrim), bg(backdrop)); assertEquals(skin.color(false, T.color.surface), bg(panel))
        assertEquals(skin.color(false, T.color.ink), title.currentTextColor); assertEquals(skin.color(false, T.color.sep), bg(grabber))
        sheet.colorOf = { skin.color(true, it) }; assertEquals(skin.color(true, T.color.surface), bg(panel))
        val sv = StateView(ctx); sv.showError("原因") {}; assertEquals(ctx.color(T.color.ink), findText(sv, "打不开")!!.currentTextColor)
        sv.colorOf = { skin.color(false, it) }; sv.showEmpty("空", "说明", "按钮") {}
        assertEquals(skin.color(false, T.color.ink), findText(sv, "空")!!.currentTextColor)
        assertEquals(skin.color(false, T.color.ink3), findText(sv, "说明")!!.currentTextColor)
        val btn = findText(sv, "按钮")!!
        assertEquals(skin.color(false, T.color.onAccent), btn.currentTextColor); assertEquals(skin.color(false, T.color.accent), bg(btn))
        sv.showError("原因") {}; assertEquals(skin.color(false, T.color.ink), findText(sv, "打不开")!!.currentTextColor)
        sv.showLoading(); ShadowLooper.idleMainLooper(StateView.LOADING_DELAY_MS, TimeUnit.MILLISECONDS)
        var row: View? = null
        fun walk(x: View) { if (x.javaClass == View::class.java && x.background is GradientDrawable) row = x; if (x is ViewGroup) for (i in 0 until x.childCount) walk(x.getChildAt(i)) }
        walk(sv); assertEquals(skin.color(false, T.color.surface2), bg(row!!))
    }
}
