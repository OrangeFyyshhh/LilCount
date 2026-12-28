package com.orangefish.lilcount

import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.os.Looper
import android.os.SystemClock
import android.text.Spanned
import android.text.style.ClickableSpan
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.orangefish.lilcount.agent.*
import com.orangefish.lilcount.ui.*
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class ReaderAskSelectionTest : S2TestBase() {
    @Before fun setUp() {
        appCtx = RuntimeEnvironment.getApplication(); wipe()
        appCtx.getSharedPreferences("agent", Context.MODE_PRIVATE).edit().clear().commit()
        appCtx.getSharedPreferences("lilcount.ui", Context.MODE_PRIVATE).edit().clear().commit()
        ReaderTheme.save(appCtx, ReaderTheme.NIGHT)
        BackDispatcher.reset()
    }
    @After fun tearDown() {
        closeStore(); wipe()
        appCtx.getSharedPreferences("agent", Context.MODE_PRIVATE).edit().clear().commit()
        appCtx.getSharedPreferences("lilcount.ui", Context.MODE_PRIVATE).edit().clear().commit()
        BackDispatcher.reset()
    }
    private fun paint() = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 20f }
    private fun lines(): List<SelLine> = listOf(
        SelLine(0, "中文 abc,测试", 0, 10, 30, 16f, false),
        SelLine(1, "第二行😀文字", 7, 40, 30, 16f, true),
        SelLine(2, "第三行结束", 20, 70, 30, 16f, true)
    )
    private fun all(v: View): List<View> = buildList { fun w(x: View) { add(x); if (x is ViewGroup) for (i in 0 until x.childCount) w(x.getChildAt(i)) }; w(v) }
    private fun field(o: Any, n: String): Any? = o.javaClass.getDeclaredField(n).apply { isAccessible = true }.get(o)
    private fun bg(v: View): Int = (v.background as? GradientDrawable)?.color?.defaultColor ?: (v.background as? android.graphics.drawable.ColorDrawable)?.color ?: Color.TRANSPARENT
    private fun layout(v: View, w: Int, h: Int) { v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); v.layout(0, 0, w, h) }
    private fun waitUntil(cond: () -> Boolean) {
        val end = System.currentTimeMillis() + 8000
        while (!cond() && System.currentTimeMillis() < end) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(15) }
        shadowOf(Looper.getMainLooper()).idle(); assertTrue("等待超时", cond())
    }
    private fun longPress(v: View, x: Float, y: Float) {
        v.javaClass.getDeclaredMethod("onSelLongPress", Float::class.javaPrimitiveType, Float::class.javaPrimitiveType).apply { isAccessible = true }.invoke(v, x, y)
    }
    private fun touch(v: View, action: Int, x: Float, y: Float) {
        val t = SystemClock.uptimeMillis(); val e = MotionEvent.obtain(t, t, action, x, y, 0)
        try { assertTrue(v.onTouchEvent(e)) } finally { e.recycle() }
    }
    private fun newReader(ctx: Context = appCtx, store: DataStore? = null, closed: AtomicInteger = AtomicInteger(), ids: List<String> = listOf("b1")): ReaderScreen {
        val list = JSONArray()
        for (id in ids) list.put(JSONObject().put("id", id).put("title", if (id == "b1") "夜航西飞" else "书$id").put("chapters", JSONArray().put(JSONObject().put("title", "第一章").put("href", "c1").put("chars", 5000))))
        val r = ReaderScreen(ctx, store, { list.toString() }, { id, _, _, _ ->
            val p1 = "甲段原文内容用于继续上次提问测试与英文HelloWord混合".repeat(6)
            val p2 = "乙段完全不同原文内容用于新会话引用测试".repeat(4)
            JSONObject().put("start", 0).put("chars", 5000).put("images", JSONArray()).put("text", "<p>$p1</p><p>$p2</p>").toString()
        }, { _, _ -> null }, { true }, {}, { closed.incrementAndGet() })
        layout(r, ctx.dp(390f), ctx.dp(844f)); return r
    }
    private fun openPage(r: ReaderScreen) {
        r.show("b1", 0)
        val pv = r.pageView
        waitUntil { pv.selLines.isNotEmpty() && field(r, "stateHost").let { (it as View).visibility == View.GONE } }
        layout(r, r.context.dp(390f), r.context.dp(844f))
    }
    private fun tag(v: View, t: String): View = v.findViewWithTag(t) ?: error("找不到 tag=$t")
    private fun nextIntent(): android.content.Intent? = shadowOf(appCtx as android.app.Application).nextStartedActivity
    private fun cfg(port: Int, ds: DataStore) {
        ds.dataApply(JSONObject().put("op", "prefs.set").put("prefs", JSONObject().put("agent.provider", "chat").put("agent.model", "m").put("agent.allowLan", true)).toString())
        appCtx.getSharedPreferences("agent", Context.MODE_PRIVATE).edit()
            .putString("profiles", """[{"id":"chat","name":"Chat","proto":"chat","baseUrl":"http://127.0.0.1:$port/v1","key":"k","model":"m","ctxWindow":128000,"defaultEffort":"high"}]""").putString("active", "chat").commit()
    }
    private val sink = object : AgentSink { override fun delta(json: String) {}; override fun done(json: String) {}; override fun confirm(json: String) {}; override fun degraded(json: String) {} }

    @Test fun A1_hitInitialWordSurrogateAndCjkRadius() {
        val ls = lines(); val p = paint()
        assertNull(ReaderSelection.hitTest(emptyList(), 0f, 0f, p))
        assertEquals(0, ReaderSelection.hitTest(ls, 1f, 20f, p)!!.first); assertEquals(0, ReaderSelection.hitTest(ls, 1f, 20f, p)!!.second)
        assertEquals(ls.last().rowIndex, ReaderSelection.hitTest(ls, ls[2].left, 999f, p)!!.first)
        val midX = ls[1].left + p.measureText("第二行", 0, 3)
        val h = ReaderSelection.hitTest(ls, midX, 50f, p)!!; assertEquals(1, h.first)
        for (k in 0..40) { val x = ls[1].left + k * 2f; val c = ReaderSelection.hitTest(ls, x, 50f, p)!!.second; assertFalse("代理对切开 idx=$c", c == 4 && ls[1].text.length > 4 && Character.isLowSurrogate(ls[1].text[c - 1])) }
        val emojiIdx = ls[1].text.indexOf("😀")
        for (k in -10..10) { val x = ls[1].left + p.measureText(ls[1].text, 0, emojiIdx) + k * 1.5f; val c = ReaderSelection.hitTest(ls, x, 50f, p)!!.second; assertFalse(c == emojiIdx + 1) }
        val r = ReaderSelection.initialRange(ls, 0, ls[0].text.indexOf('b'))
        assertEquals("abc", ls[0].text.substring(r.startChar, r.endChar))
        val punct = ReaderSelection.initialRange(ls, 0, ls[0].text.indexOf(',')); assertEquals(",", ls[0].text.substring(punct.startChar, punct.endChar))
        val longC = listOf(SelLine(0, "一".repeat(30) + "abc", 0, 0, 30, 0f, true))
        val cr = ReaderSelection.initialRange(longC, 0, 15)
        val ncp = longC[0].text.codePointCount(cr.startChar, cr.endChar); assertTrue(ncp in 2..17); assertTrue(longC[0].text.substring(cr.startChar, cr.endChar).all { it == '一' })
        assertTrue(ReaderSelection.initialRange(longC, 0, 31).let { it.startChar <= it.endChar })
    }

    @Test fun A2_A3_adjustRectsExtractAndVisibility() {
        val ls = lines(); val p = paint()
        assertEquals(SelRange(0, 1, 0, 4), ReaderSelection.adjust(SelRange(0, 0, 0, 0), 0, 1, 0, 4))
        val cross = ReaderSelection.adjust(SelRange(0, 0, 0, 2), 2, 5, 0, 3)
        assertTrue(cross.startRow < cross.endRow || cross.startRow == cross.endRow && cross.startChar <= cross.endChar)
        val rev = ReaderSelection.adjust(SelRange(0, 0, 0, 2), 1, 10, 0, 2); assertEquals(SelRange(0, 2, 1, 10), rev)
        val range = SelRange(0, 1, 2, 3); val rects = ReaderSelection.highlightRects(ls, range, p)
        assertEquals(3, rects.size); for (r in rects) assertEquals(30f, r.bottom - r.top, 0.1f)
        assertEquals(ls[0].left + p.measureText(ls[0].text, 0, 1), rects[0].left, 0.5f)
        val joined = ReaderSelection.extractText(ls, range)
        assertTrue(joined.startsWith(ls[0].text.substring(1))); assertTrue(joined.contains("\n") || !ls[0].isParagraphEnd)
        assertEquals("甲乙", ReaderSelection.extractText(listOf(SelLine(0, "甲", 0, 0, 10, 0f, false), SelLine(1, "乙", 0, 10, 10, 0f, false)), SelRange(0, 0, 1, 1)))
        assertEquals("甲\n乙", ReaderSelection.extractText(listOf(SelLine(0, "甲", 0, 0, 10, 0f, true), SelLine(1, "乙", 0, 10, 10, 0f, false)), SelRange(0, 0, 1, 1)))
        val emo = "😀".repeat(10); val cut = ReaderSelection.extractText(listOf(SelLine(0, emo, 0, 0, 10, 0f, true)), SelRange(0, 0, 0, emo.length), 5)
        assertEquals(5, cut.codePointCount(0, cut.length)); assertTrue(cut.codePointAt(0) == 0x1F600 && cut.codePointAt(cut.length - 2) == 0x1F600)
        assertEquals("", ReaderSelection.extractText(listOf(SelLine(0, "   ", 0, 0, 10, 0f, false)), SelRange(0, 0, 0, 3)))
        val vis = SelRange(1, 0, 1, 2)
        assertTrue(ReaderSelection.isVisible(ls, vis, 35f, 75f, 0f)); assertFalse(ReaderSelection.isVisible(ls, vis, 75f, 120f, 0f))
        assertTrue(ReaderSelection.isVisible(ls, vis, 15f, 55f, -20f)); assertFalse(ReaderSelection.isVisible(ls, SelRange(1, 1, 1, 1), 0f, 100f))
    }

    @Test fun A4_A5_pagingLongPressHandleDragUniqueActionAndAskCard() {
        val closed = AtomicInteger(); val r = newReader(closed = closed); openPage(r)
        val pv = r.pageView; val ln = pv.selLines.first { it.text.length > 8 }
        longPress(pv, ln.left + 10f, ln.top + ln.height / 2f)
        assertNotNull(pv.selRange)
        val bar = tag(r, "reader-sel-action") as TextView
        assertEquals(View.VISIBLE, bar.visibility); assertEquals("问 AI", bar.text.toString()); assertEquals("问 AI", bar.contentDescription)
        assertEquals(1, all(r).count { it.tag == "reader-sel-action" || it.contentDescription == "问 AI" })
        assertTrue(bar !is ViewGroup)
        val before = pv.selRange!!
        val sx = pv.selRects.first().left; val sy = pv.selRects.first().bottom + r.context.dp(T.space.xs)
        touch(pv, MotionEvent.ACTION_DOWN, sx, sy); touch(pv, MotionEvent.ACTION_MOVE, sx + r.context.dp(40f), sy); assertEquals(View.GONE, bar.visibility)
        touch(pv, MotionEvent.ACTION_UP, sx + r.context.dp(40f), sy)
        val after = pv.selRange!!; assertTrue(before.startChar != after.startChar || before.endChar != after.endChar || before.startRow != after.startRow); assertEquals(View.VISIBLE, bar.visibility)
        // 非手柄处 tap 只清选区不翻页
        val pgIdx = field(r, "pageIndex") as Int
        touch(pv, MotionEvent.ACTION_DOWN, r.context.dp(180f).toFloat(), ln.top + 10f); touch(pv, MotionEvent.ACTION_UP, r.context.dp(180f).toFloat(), ln.top + 10f)
        assertNull(pv.selRange); assertEquals(pgIdx, field(r, "pageIndex") as Int)
        longPress(pv, ln.left + 10f, ln.top + ln.height / 2f)
        bar.performClick()
        assertEquals(View.GONE, bar.visibility); assertNull(pv.selRange); assertTrue(r.isReaderOpen()); assertEquals(0, closed.get())
        val card = tag(r, "reader-ask-card")
        val et = all(card).filterIsInstance<EditText>().first { it.hint?.toString() == "就选中内容提问…" }
        assertNotNull(et)
        assertTrue(all(card).filterIsInstance<TextView>().any { it.text == "取消" }); assertTrue(all(card).filterIsInstance<TextView>().any { it.text == "提问" })
        assertTrue(r.dispatchTouchEvent(MotionEvent.obtain(SystemClock.uptimeMillis(), SystemClock.uptimeMillis(), MotionEvent.ACTION_DOWN, 2f, 2f, 0)))
        assertNotNull(r.findViewWithTag("reader-ask-card"))
        val cancel = all(r).filterIsInstance<TextView>().first { it.tag == "reader-ask-cancel" }; cancel.performClick()
        assertNull(r.findViewWithTag("reader-ask-card")); assertTrue(r.isReaderOpen()); r.close()
    }

    @Test fun A6_selectionLifecycleThemeAndNoPersistence() {
        val store = openStore(EMPTY); val r = newReader(store = store); openPage(r)
        val pv = r.pageView; val ln = pv.selLines.first { it.text.length > 8 }
        fun tables() = store.withDb { db -> db.rawQuery("SELECT name FROM sqlite_master WHERE type='table'", null).use { c -> val l = ArrayList<String>(); while (c.moveToNext()) l.add(c.getString(0)); l.sorted() } }
        val t0 = tables()
        longPress(pv, ln.left + 10f, ln.top + 10f); assertNotNull(pv.selRange)
        r.setReaderMode(ReaderTheme.DAY)
        assertNotNull(pv.selRange); assertEquals(r.readerColor(T.color.highlight), pv.selectionColor); assertEquals(r.readerColor(T.color.accent), pv.handleColor)
        r.setReaderMode(ReaderTheme.NIGHT)
        assertEquals(r.readerColor(T.color.highlight), pv.selectionColor)
        assertEquals(t0, tables())
        store.withDb { db -> db.rawQuery("SELECT key FROM pref WHERE key LIKE '%sel%' OR key LIKE '%highlight%'", null).use { assertFalse(it.moveToNext()) } }
        r.javaClass.getDeclaredMethod("cycleFont").apply { isAccessible = true }.invoke(r)
        assertNull(pv.selRange); assertEquals(View.GONE, (tag(r, "reader-sel-action") as View).visibility)
        longPress(pv, ln.left + 10f, ln.top + 10f); assertNotNull(pv.selRange)
        r.close(); assertFalse(r.isReaderOpen()); openPage(r)
        assertNull(pv.selRange); assertNull(r.findViewWithTag("reader-ask-card")); r.close(true)
    }

    @Test fun A7_scrollSelectionAndScrollOutClears() {
        val store = openStore(EMPTY); assertTrue(ReaderSettings.save(store, ReaderSettings.Prefs(ReaderSettings.FORMAT_SCROLL, ReaderSettings.STYLE_SMOOTH)))
        val r = newReader(store = store); r.show("b1", 0)
        waitUntil { r.scrollView.selLines.isNotEmpty() && (field(r, "stateHost") as View).visibility == View.GONE }
        val sv = r.scrollView; val ln = sv.selLines.first { it.text.length > 8 }
        longPress(sv, ln.left + 10f, ln.top + sv.offsetY() + ln.height / 2f)
        assertNotNull(sv.selRange); assertEquals(View.VISIBLE, (tag(r, "reader-sel-action") as View).visibility)
        sv.javaClass.getDeclaredField("top").apply { isAccessible = true; setInt(sv, ln.top + 20000) }
        sv.onScroll(); assertNull(sv.selRange); assertEquals(View.GONE, (tag(r, "reader-sel-action") as View).visibility); r.close(true)
    }

    @Test fun A8_themeMatrixAndA8bMarkdownRenderingLinkSafetyAndColorOf() {
        val base = RuntimeEnvironment.getApplication()
        for (appNight in listOf(true, false)) for (readerNight in listOf(false, true)) {
            val cfg = android.content.res.Configuration(base.resources.configuration).apply { uiMode = (uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK.inv()) or if (appNight) android.content.res.Configuration.UI_MODE_NIGHT_YES else android.content.res.Configuration.UI_MODE_NIGHT_NO }
            val ctx = base.createConfigurationContext(cfg)
            val r = newReader(ctx); openPage(r)
            r.setReaderMode(if (readerNight) ReaderTheme.NIGHT else ReaderTheme.DAY)
            assertEquals(r.readerColor(T.color.highlight), r.pageView.selectionColor); assertEquals(r.readerColor(T.color.accent), r.pageView.handleColor)
            val ln = r.pageView.selLines.first { it.text.length > 8 }
            longPress(r.pageView, ln.left + 10f, ln.top + 10f); (tag(r, "reader-sel-action") as TextView).performClick()
            val card = tag(r, "reader-ask-card"); val input = all(card).filterIsInstance<EditText>().first()
            assertEquals(r.readerColor(T.color.surface2), bg(card)); assertEquals(r.readerColor(T.color.ink), input.currentTextColor)
            r.close(true)
        }
        // A8b + colorOf：app 墨黑 + 阅读白天，Markdown 子 View 取阅读纸白文字色；默认 AgentMarkdown 保持 app 全局色
        ReaderTestServer { _, _, _, out -> writeSseHttp(out, sseText("# 结论\n\n这是 **重点** 与 `code`，见 [站点](https://example.com/a)，另附 [坏链](javascript:alert(1))\n\n| 列A | 列B |\n|---|---|\n| 1 | 2 |\n\n" + "长文".repeat(700))) }.use { srv ->
            openStore(EMPTY); cfg(srv.port, ds)
            val ctx = base
            val r = newReader(ctx, ds); val w = AgentWiring(ctx, ds, sink); r.setAgentWiring(w); openPage(r)
            r.setReaderMode(ReaderTheme.DAY)
            val ln = r.pageView.selLines.first { it.text.length > 8 }
            longPress(r.pageView, ln.left + 10f, ln.top + 10f); (tag(r, "reader-sel-action") as TextView).performClick()
            val card = tag(r, "reader-ask-card"); val input = all(card).filterIsInstance<EditText>().first { it.tag == "reader-ask-input" }
            input.setText("总结"); all(card).filterIsInstance<TextView>().first { it.tag == "reader-ask-submit" }.performClick()
            waitUntil { field(r, "askState").let { (it as ReaderAskState).activeRunId == null && it.turns.isNotEmpty() && it.turns[0].answer.length > 1400 } }
            val bubble = tag(card, "reader-ask-ai-msg"); assertTrue(bubble is LinearLayout && bubble.childCount > 0)
            val tvs = all(bubble).filterIsInstance<TextView>(); val joined = tvs.joinToString("\n") { it.text.toString() }
            assertFalse(joined.contains("**") || joined.contains("# 结论") || joined.contains("|---") || joined.contains("---|"))
            assertTrue(joined.contains("结论") && joined.contains("重点") && joined.contains("列A") && joined.contains("长文".repeat(20)))
            assertFalse(tvs.any { it.text.toString().startsWith("展开全文") })
            val spans = tvs.flatMap { tv -> (tv.text as? Spanned)?.getSpans(0, tv.text.length, ClickableSpan::class.java)?.toList().orEmpty() ?: emptyList() }
            assertEquals(1, spans.size)
            val para = tvs.first { it.text.contains("重点") }; assertEquals(r.readerColor(T.color.ink), para.currentTextColor); assertNotEquals(ctx.color(T.color.ink), para.currentTextColor)
            val plain = LinearLayout(ctx); AgentMarkdown.bind(ctx, plain, "默认 **粗体**", false, {})
            assertEquals(ctx.color(T.color.ink), all(plain).filterIsInstance<TextView>().first().currentTextColor)
            r.close(true)
        }
    }

    @Test fun A14_sessionChoiceContinueFreshAndBookOnlyHistory() {
        openStore(EMPTY); val s = createForTest(appCtx, ds)
        s.sessionStart("rb1", 10, "sB1old", "book:b1"); s.appendMessage("rb1", "user", "旧问题", null, 10); s.appendMessage("rb1", "assistant", "旧回答", null, 11)
        s.sessionStart("rb2", 20, "sB2old", "book:b2"); s.appendMessage("rb2", "user", "另一本书的问题", null, 20); s.appendMessage("rb2", "assistant", "另一答", null, 21)
        s.sessionStart("rd", 30, "sDefOld", WS_DEFAULT); s.appendMessage("rd", "user", "主聊天默认问题", null, 30)
        ReaderTestServer { _, _, _, out -> writeSseHttp(out, sseText("新回答")) }.use { srv ->
            cfg(srv.port, ds); val r = newReader(ids = listOf("b1", "b2", "b3")); val w = AgentWiring(appCtx, ds, sink); r.setAgentWiring(w)
            r.show("b1", 0); waitUntil { r.pageView.selLines.isNotEmpty() && (field(r, "stateHost") as View).visibility == View.GONE }
            val lnA = r.pageView.selLines.first { it.text.contains("甲段") }
            longPress(r.pageView, lnA.left + 2f, lnA.top + 10f); (tag(r, "reader-sel-action") as TextView).performClick()
            val choice = tag(r, "reader-ask-session-choice"); waitUntil { choice.visibility == View.VISIBLE }
            val snip = all(tag(r, "reader-ask-card")).filterIsInstance<TextView>().first { it.tag == "reader-ask-quote-text" }.text.toString()
            assertTrue("quoteSnippet=$snip", snip.contains("甲段"))
            all(r).filterIsInstance<TextView>().first { it.tag == "reader-ask-continue" }.performClick()
            waitUntil { all(r).any { it is TextView && it.text.toString().contains("旧问题") } && all(r).any { it is TextView && it.text.toString().contains("旧回答") } }
            assertEquals(View.GONE, choice.visibility); assertTrue(all(r).none { it is TextView && it.text.toString().contains("另一本书的问题") })
            assertEquals("sB1old", w.prefs.currentSessionId(SLOT_READER)); assertEquals("book:b1", w.prefs.workspaceOf(SLOT_READER))
            val card = tag(r, "reader-ask-card"); all(card).filterIsInstance<EditText>().first().setText("继续追问")
            all(card).filterIsInstance<TextView>().first { it.tag == "reader-ask-submit" }.performClick()
            waitUntil { (field(r, "askState") as ReaderAskState).activeRunId == null && all(r).any { it is TextView && it.text.toString().contains("新回答") } }
            rawDb().use { db -> db.rawQuery("SELECT session_id, workspace FROM agent_run ORDER BY started_at DESC LIMIT 1", null).use { c -> assertTrue(c.moveToFirst()); assertEquals("sB1old", c.getString(0)); assertEquals("book:b1", c.getString(1)) } }
            all(r).filterIsInstance<TextView>().first { it.tag == "reader-ask-history" }.performClick()
            waitUntil { all(r).count { it.tag == "reader-ask-history-item" } >= 1 }
            val htexts = all(r).filter { it.tag == "reader-ask-history-item" }.flatMap { all(it).filterIsInstance<TextView>().map { t -> t.text.toString() } }
            assertTrue(htexts.any { it.contains("旧问题") }); assertFalse(htexts.any { it.contains("另一本书") || it.contains("主聊天默认问题") })
            all(r).filterIsInstance<TextView>().first { it.tag == "reader-ask-new" }.performClick()
            assertEquals(0, (field(r, "threadBox") as LinearLayout).childCount)
            all(r).filterIsInstance<TextView>().first { it.tag == "reader-ask-close" }.performClick()
            // 选另一段原文 B，新会话同书文件夹且引用卡更新
            val lnB = r.pageView.selLines.first { it.text.contains("乙段") }
            longPress(r.pageView, lnB.left + 2f, lnB.top + 10f); (tag(r, "reader-sel-action") as TextView).performClick()
            tag(r, "reader-ask-fresh").performClick()
            all(r).filterIsInstance<EditText>().first().setText("B段问题")
            all(r).filterIsInstance<TextView>().first { it.tag == "reader-ask-submit" }.performClick()
            waitUntil { (field(r, "askState") as ReaderAskState).activeRunId == null && all(r).any { it is TextView && it.text.toString().contains("新回答") } }
            rawDb().use { db -> db.rawQuery("SELECT session_id, workspace FROM agent_run ORDER BY started_at DESC LIMIT 1", null).use { c -> assertTrue(c.moveToFirst()); assertNotEquals("sB1old", c.getString(0)); assertEquals("book:b1", c.getString(1)) } }
            assertTrue(all(tag(r, "reader-ask-card")).filterIsInstance<TextView>().first { it.tag == "reader-ask-quote-text" }.text.toString().contains("乙段"))
            // 换书 b3 无历史不显示选择条
            r.close(true); r.show("b3", 0); waitUntil { r.pageView.selLines.isNotEmpty() && (field(r, "stateHost") as View).visibility == View.GONE }
            val ln3 = r.pageView.selLines.first { it.text.length > 8 }
            longPress(r.pageView, ln3.left + 10f, ln3.top + 10f); (tag(r, "reader-sel-action") as TextView).performClick()
            Thread.sleep(300); shadowOf(Looper.getMainLooper()).idle()
            assertEquals(View.GONE, tag(r, "reader-ask-session-choice").visibility)
            r.close(true)
        }
    }

    @Test fun A14b_streamingFinalFrameToolFilterAndLinkConfirmSheet() {
        openStore(EMPTY)
        ReaderTestServer { _, _, _, out -> writeSseHttp(out, sseText("**前半", "后半**\n\n[外链](https://example.com/x)")) }.use { srv ->
            cfg(srv.port, ds); val r = newReader(); val w = AgentWiring(appCtx, ds, sink); r.setAgentWiring(w); openPage(r)
            val ln = r.pageView.selLines.first { it.text.length > 8 }
            longPress(r.pageView, ln.left + 10f, ln.top + 10f); (tag(r, "reader-sel-action") as TextView).performClick()
            val card = tag(r, "reader-ask-card"); val input = all(card).filterIsInstance<EditText>().first()
            input.setText("渲染"); all(card).filterIsInstance<TextView>().first { it.tag == "reader-ask-submit" }.performClick()
            waitUntil { (field(r, "askState") as ReaderAskState).activeRunId == null && (field(r, "askState") as ReaderAskState).turns.isNotEmpty() }
            val bubble = tag(card, "reader-ask-ai-msg")
            val finalText = all(bubble).filterIsInstance<TextView>().joinToString("") { it.text.toString() }
            assertTrue(finalText.contains("前半后半")); assertFalse(finalText.contains("**"))
            val tvLink = all(bubble).filterIsInstance<TextView>().first { (it.text as? Spanned)?.getSpans(0, it.text.length, ClickableSpan::class.java)?.isNotEmpty() == true }
            val sp = tvLink.text as Spanned; val span = sp.getSpans(0, sp.length, ClickableSpan::class.java).first { it is ClickableSpan }
            shadowOf(Looper.getMainLooper()).idle(); span.onClick(tvLink); shadowOf(Looper.getMainLooper()).idle()
            assertTrue(all(r).any { it.contentDescription == "打开外部链接" }); assertTrue(all(r).any { it is TextView && it.text.toString().contains("example.com") })
            assertNull(nextIntent())
            val linkCancel = all(r).filterIsInstance<TextView>().first { it.text == "取消" && it.tag != "reader-ask-cancel" }
            linkCancel.performClick(); shadowOf(Looper.getMainLooper()).idle()
            assertNotNull(r.findViewWithTag<View>("reader-ask-card")); assertNull(nextIntent())
            val ls = field(r, "linkSheet") as? BottomSheet; ls?.dismiss(immediate = true); shadowOf(Looper.getMainLooper()).idle()
            span.onClick(tvLink); shadowOf(Looper.getMainLooper()).idle()
            all(r).filterIsInstance<TextView>().first { it.text == "打开链接" }.performClick()
            val intent = nextIntent(); assertNotNull(intent); assertEquals(android.content.Intent.ACTION_VIEW, intent!!.action)
            assertEquals("https://example.com/x", intent.dataString); assertTrue(intent.extras == null)
            r.javaClass.getDeclaredMethod("showReaderLinkSheet", String::class.java).apply { isAccessible = true }.invoke(r, "javascript:alert(1)")
            assertTrue((field(r, "linkSheet") as? BottomSheet)?.isOpen != true)
            r.close(true)
        }
        // 工具 delta 只更新状态行，工具正文与伪造链接绝不进 aiBubble
        val gate = java.util.concurrent.CountDownLatch(1)
        ReaderTestServer { _, _, _, out ->
            out.write("HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\nConnection: close\r\n\r\n".toByteArray()); out.flush()
            gate.await(5, TimeUnit.SECONDS); runCatching { writeSseHttp(out, sseText("晚答")) }
        }.use { srv2 ->
            closeStore(); openStore(EMPTY); cfg(srv2.port, ds); val r2 = newReader(); val w2 = AgentWiring(appCtx, ds, sink); r2.setAgentWiring(w2); openPage(r2)
            val ln2 = r2.pageView.selLines.first { it.text.length > 8 }
            longPress(r2.pageView, ln2.left + 10f, ln2.top + 10f); (tag(r2, "reader-sel-action") as TextView).performClick()
            val card2 = tag(r2, "reader-ask-card"); all(card2).filterIsInstance<EditText>().first().setText("工具测试")
            all(card2).filterIsInstance<TextView>().first { it.tag == "reader-ask-submit" }.performClick()
            val st2 = field(r2, "askState") as ReaderAskState; val rid = st2.activeRunId!!
            val listener = field(r2, "readerListener") as ReaderAskListener
            listener.onReaderDelta(JSONObject().put("runId", rid).put("kind", "tool").put("text", "FAKE_TOOL_MARK **伪工具** [x](javascript:alert(1))").toString())
            shadowOf(Looper.getMainLooper()).idle()
            val b2 = tag(card2, "reader-ask-ai-msg")
            assertFalse(all(b2).filterIsInstance<TextView>().any { it.text.contains("FAKE_TOOL_MARK") })
            assertTrue(all(card2).filterIsInstance<TextView>().any { it.tag == "reader-ask-status" && it.text.toString() == "正在查书…" })
            w2.cancelReader(rid); gate.countDown(); waitUntil { st2.activeRunId == null }
            r2.close(true)
        }
        // 纯状态与工具 delta 防注入（不经过工具正文）
        val st = ReaderAskState(); assertTrue(st.beginRun("rr1", "q", "quote")); assertFalse(st.beginRun("rr2", "q2", "q"))
        assertTrue(st.onToolStatus("rr1")); assertEquals("正在查书…", st.turns[0].status); assertEquals("", st.turns[0].answer.toString())
        assertTrue(st.appendDelta("rr1", "正文")); assertEquals("正文", st.turns[0].answer.toString()); assertFalse(st.appendDelta("rrX", "脏数据"))
        assertTrue(st.finish("rr1", "done", null)); assertEquals("", st.turns[0].status)
        val pairs = pairHistoryMessages("""{"messages":[{"role":"user","content":"问1"},{"role":"assistant","content":"答1"},{"role":"tool","content":"伪答"},{"role":"user","content":"问2"}]}""")
        assertEquals(listOf("问1" to "答1", "问2" to ""), pairs)
        st.loadPairs("sx", pairs); assertEquals(2, st.turns.size); st.resetForNewSession(); assertTrue(st.turns.isEmpty() && st.sessionId == null)
    }

    private fun disp(v: View, action: Int, x: Float, y: Float): Boolean {
        val t = SystemClock.uptimeMillis(); val e = MotionEvent.obtain(t, t, action, x, y, 0)
        try { return v.dispatchTouchEvent(e) } finally { e.recycle() }
    }
    private fun topIn(v: View, root: View): Int { var y = 0; var c: View? = v; while (c != null && c !== root) { y += c.top; c = c.parent as? View }; return y }
    private fun openAskUi(r: ReaderScreen) {
        val ln = r.pageView.selLines.first { it.text.contains("甲段") }
        longPress(r.pageView, ln.left + 2f, ln.top + 10f); (tag(r, "reader-sel-action") as TextView).performClick()
    }

    @Test fun A16_directSubmitWithoutChoiceSwitchesUiAndRunToRecentSession() {
        openStore(EMPTY); val s = createForTest(appCtx, ds)
        s.sessionStart("raA", 100, "sOldA", "book:b1"); s.appendMessage("raA", "user", "旧会话A的问题AAA", null, 100); s.appendMessage("raA", "assistant", "会话A的回答AAA", null, 101)
        s.sessionStart("rbB", 200, "sNewB", "book:b1"); s.appendMessage("rbB", "user", "最近会话B的问题BBB", null, 200); s.appendMessage("rbB", "assistant", "会话B的回答BBB", null, 201)
        ReaderTestServer { _, _, _, out -> writeSseHttp(out, sseText("B会话的新回答")) }.use { srv ->
            cfg(srv.port, ds); val r = newReader(); val w = AgentWiring(appCtx, ds, sink); r.setAgentWiring(w); openPage(r)
            openAskUi(r); tag(r, "reader-ask-history").performClick()
            waitUntil { all(r).count { it.tag == "reader-ask-history-item" } >= 2 }
            all(r).filter { it.tag == "reader-ask-history-item" }.first { row -> all(row).filterIsInstance<TextView>().any { it.text.toString().contains("旧会话A") } }.performClick()
            waitUntil { (field(r, "askState") as ReaderAskState).sessionId == "sOldA" && all(r).any { it is TextView && it.text.toString().contains("会话A的回答AAA") } }
            tag(r, "reader-ask-close").performClick(); assertNull(r.findViewWithTag<View>("reader-ask-card")); assertEquals("sOldA", w.prefs.currentSessionId(SLOT_READER))
            openAskUi(r)
            waitUntil { field(r, "recentSessionId") == "sNewB" && (field(r, "askState") as ReaderAskState).sessionId == "sOldA" && tag(r, "reader-ask-session-choice").visibility == View.VISIBLE }
            val card = tag(r, "reader-ask-card"); val input = all(card).filterIsInstance<EditText>().first { it.tag == "reader-ask-input" }
            input.setText("直接提问的新问题Q"); all(card).filterIsInstance<TextView>().first { it.tag == "reader-ask-submit" }.performClick()
            waitUntil { val st = field(r, "askState") as ReaderAskState; st.activeRunId == null && st.turns.any { it.answer.toString().contains("B会话的新回答") } }
            val boxTexts = all(tag(r, "reader-ask-thread-box")).filterIsInstance<TextView>().joinToString("\n") { it.text.toString() }
            assertFalse("界面残留旧会话 A 问答: $boxTexts", boxTexts.contains("旧会话A的问题AAA") || boxTexts.contains("会话A的回答AAA"))
            assertTrue("界面未展示最近会话 B 上下文: $boxTexts", boxTexts.contains("最近会话B的问题BBB") && boxTexts.contains("会话B的回答BBB"))
            assertTrue(boxTexts.contains("直接提问的新问题Q") && boxTexts.contains("B会话的新回答"))
            assertEquals(1, (field(r, "askState") as ReaderAskState).turns.count { it.question == "直接提问的新问题Q" }); assertEquals("", input.text.toString())
            assertEquals("sNewB", w.prefs.currentSessionId(SLOT_READER))
            rawDb().use { db -> db.rawQuery("SELECT session_id FROM agent_run ORDER BY started_at DESC LIMIT 1", null).use { c -> assertTrue(c.moveToFirst()); assertEquals("sNewB", c.getString(0)) } }
            r.close(true)
        }
    }

    @Test fun A17_linkSheetBackdropTouchClosesSheetOnlyAndOutsideSequenceSwallowed() {
        val r = newReader(); openPage(r); openAskUi(r); layout(r, r.context.dp(390f), r.context.dp(844f))
        val pg = field(r, "pageIndex") as Int
        assertTrue(disp(r, MotionEvent.ACTION_DOWN, 1f, 1f)); assertTrue(disp(r, MotionEvent.ACTION_MOVE, 1f, 20f)); assertTrue(disp(r, MotionEvent.ACTION_UP, 1f, 20f))
        assertEquals(pg, field(r, "pageIndex") as Int); assertNotNull(r.findViewWithTag<View>("reader-ask-card")); assertFalse(field(r, "outsideTouchActive") as Boolean)
        r.javaClass.getDeclaredMethod("showReaderLinkSheet", String::class.java).apply { isAccessible = true }.invoke(r, "https://example.com/m")
        shadowOf(Looper.getMainLooper()).idle(); val ls = field(r, "linkSheet") as BottomSheet; assertTrue(ls.isOpen)
        layout(r, r.context.dp(390f), r.context.dp(844f))
        assertTrue(disp(r, MotionEvent.ACTION_DOWN, 1f, 1f)); assertTrue(disp(r, MotionEvent.ACTION_UP, 1f, 1f))
        val bd = all(r).first { it.contentDescription == "关闭弹层" }; val rq = bd.javaClass.getDeclaredField("mRunQueue").apply { isAccessible = true }.get(bd)
        if (rq != null) rq.javaClass.getMethod("executeActions", android.os.Handler::class.java).invoke(rq, android.os.Handler(Looper.getMainLooper()))
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse("点遮罩未关闭 linkSheet", ls.isOpen); assertNotNull(r.findViewWithTag<View>("reader-ask-card")); r.close(true)
    }

    @Test fun A18_historyBoundedScrollAndKeyboardBottomLimit() {
        openStore(EMPTY); val s = createForTest(appCtx, ds)
        for (i in 0 until 15) { val sid = "sH$i"; s.sessionStart("rh$i", 1000L + i, sid, "book:b1"); s.appendMessage("rh$i", "user", "历史问题第${i}号内容", null, 1000L + i); s.appendMessage("rh$i", "assistant", "历史回答第${i}号内容", null, 3000L + i) }
        val r = newReader(); r.setAgentWiring(AgentWiring(appCtx, ds, sink)); openPage(r); openAskUi(r)
        tag(r, "reader-ask-history").performClick(); waitUntil { all(r).count { it.tag == "reader-ask-history-item" } == 15 }
        layout(r, r.context.dp(390f), r.context.dp(844f))
        val l = r.context.dp(T.space.l); val topLimit = (field(r, "safeTop") as Int) + l; val noKbBottom = r.height - (field(r, "safeBottom") as Int) - l; val card = tag(r, "reader-ask-card")
        assertTrue("历史模式卡片超出可用高: h=${card.height}, avail=${noKbBottom - topLimit}", card.height <= noKbBottom - topLimit)
        var p = (field(r, "historyListBox") as View).parent; var hScroll: android.widget.ScrollView? = null
        while (p != null && p !== card) { if (p is android.widget.ScrollView) { hScroll = p; break }; p = p.parent }
        assertNotNull("历史列表未放进 ScrollView", hScroll); assertTrue(hScroll!!.height in 1..(noKbBottom - topLimit))
        for (bTag in listOf("reader-ask-new", "reader-ask-history-back")) { val b = tag(r, bTag); val bt = topIn(b, r); assertTrue("$bTag 出屏: top=$bt bottom=${bt + b.height} limit=$noKbBottom", bt >= topLimit && bt + b.height <= noKbBottom) }
        r.close(true)
    }

    @Test fun A19_keyboardBottomLimitKeepsMultiTurnCardAboveIme() {
        openStore(EMPTY); val r = newReader(); openPage(r); openAskUi(r)
        val st = field(r, "askState") as ReaderAskState; st.loadPairs("sK", (1..6).map { "第${it}轮问题".repeat(10) to "第${it}轮详细回答".repeat(30) })
        r.javaClass.getDeclaredMethod("rebuildThread").apply { isAccessible = true }.invoke(r)
        val card = tag(r, "reader-ask-card"); val disp0 = (r.context.getSystemService(Context.WINDOW_SERVICE) as android.view.WindowManager).defaultDisplay; val sh = shadowOf(disp0)
        val kbBottom = r.context.dp(460f); sh.setHeight(kbBottom)
        try {
            r.javaClass.getDeclaredMethod("positionAskCard").apply { isAccessible = true }.invoke(r)
            val vis = android.graphics.Rect(); r.getWindowVisibleDisplayFrame(vis); val lp = card.layoutParams as ViewGroup.MarginLayoutParams
            assertEquals(kbBottom, vis.bottom)
            assertTrue("键盘下卡片底部越界: top=${lp.topMargin} ch=${card.measuredHeight} bottom=${lp.topMargin + card.measuredHeight} limit=$kbBottom", lp.topMargin + card.measuredHeight <= kbBottom)
            assertTrue(all(card).filterIsInstance<EditText>().first { it.tag == "reader-ask-input" }.measuredHeight > 0)
        } finally { sh.setHeight(r.context.resources.displayMetrics.heightPixels) }
        r.close(true)
    }

    @Test fun A20_backDispatcherLinkSheetAndAskCardPriority() {
        val r = newReader(); openPage(r); openAskUi(r)
        r.javaClass.getDeclaredMethod("showReaderLinkSheet", String::class.java).apply { isAccessible = true }.invoke(r, "https://example.com/b")
        shadowOf(Looper.getMainLooper()).idle(); val ls = field(r, "linkSheet") as BottomSheet
        assertTrue(ls.isOpen && BackDispatcher.dispatch()); assertFalse(ls.isOpen); assertNotNull(r.findViewWithTag<View>("reader-ask-card"))
        var overlayHits = 0; val reg = BackDispatcher.register(BackDispatcher.LEVEL_OVERLAY) { overlayHits++; true }
        assertTrue(BackDispatcher.dispatch()); assertEquals(1, overlayHits); assertNotNull(r.findViewWithTag<View>("reader-ask-card")); reg.cancel()
        r.close(true)
        openStore(EMPTY); val gate = java.util.concurrent.CountDownLatch(1); val hit = java.util.concurrent.CountDownLatch(1)
        ReaderTestServer { _, _, _, out -> out.write("HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\nConnection: close\r\n\r\n".toByteArray()); out.flush(); hit.countDown(); gate.await(30, TimeUnit.SECONDS) }.use { srv ->
            try {
                cfg(srv.port, ds); val r2 = newReader(); val w2 = AgentWiring(appCtx, ds, sink); r2.setAgentWiring(w2); openPage(r2); openAskUi(r2)
                (tag(r2, "reader-ask-input") as EditText).setText("慢run取消验证")
                tag(r2, "reader-ask-submit").performClick(); assertTrue(hit.await(5, TimeUnit.SECONDS)); assertTrue(w2.isReaderRunning())
                assertTrue(BackDispatcher.dispatch()); assertNull(r2.findViewWithTag<View>("reader-ask-card")); assertTrue(r2.isReaderOpen())
                waitUntil { !w2.isReaderRunning() }; r2.close(true)
            } finally { gate.countDown() }
        }
    }

    private fun withRecentBBlock(block: (ReaderScreen, AgentWiring, EditText, View) -> Unit) {
        openStore(EMPTY); val s = createForTest(appCtx, ds)
        s.sessionStart("raA", 100, "sOldA", "book:b1"); s.appendMessage("raA", "user", "旧会话A的问题AAA", null, 100); s.appendMessage("raA", "assistant", "会话A的回答AAA", null, 101)
        s.sessionStart("rbB", 200, "sNewB", "book:b1"); s.appendMessage("rbB", "user", "最近会话B的问题BBB", null, 200); s.appendMessage("rbB", "assistant", "会话B的回答BBB", null, 201)
        ReaderTestServer { _, _, _, out -> writeSseHttp(out, sseText("B会话的新回答")) }.use { srv ->
            cfg(srv.port, ds); val r = newReader(); val w = AgentWiring(appCtx, ds, sink); r.setAgentWiring(w); openPage(r)
            openAskUi(r); tag(r, "reader-ask-history").performClick(); waitUntil { all(r).count { it.tag == "reader-ask-history-item" } >= 2 }
            all(r).filter { it.tag == "reader-ask-history-item" }.first { row -> all(row).filterIsInstance<TextView>().any { it.text.toString().contains("旧会话A") } }.performClick()
            waitUntil { (field(r, "askState") as ReaderAskState).sessionId == "sOldA" && all(r).any { it is TextView && it.text.toString().contains("会话A的回答AAA") } }
            tag(r, "reader-ask-close").performClick(); openAskUi(r)
            waitUntil { field(r, "recentSessionId") == "sNewB" && (field(r, "askState") as ReaderAskState).sessionId == "sOldA" && tag(r, "reader-ask-session-choice").visibility == View.VISIBLE }
            try { block(r, w, tag(r, "reader-ask-input") as EditText, tag(r, "reader-ask-submit")) } finally { r.close(true) }
        }
    }
    private fun assertSingleRunIn(sid: String, q: String, r: ReaderScreen, w: AgentWiring) {
        val st = field(r, "askState") as ReaderAskState
        assertEquals(1, st.turns.count { it.question == q }); assertEquals(sid, st.sessionId); assertEquals(sid, w.prefs.currentSessionId(SLOT_READER))
        val boxTexts = all(tag(r, "reader-ask-thread-box")).filterIsInstance<TextView>().joinToString("\n") { it.text.toString() }
        assertEquals(1, boxTexts.split(q).size - 1); assertTrue(boxTexts.contains("最近会话B的问题BBB")); assertFalse(boxTexts.contains("旧会话A的问题AAA"))
        rawDb().use { db -> db.rawQuery("SELECT session_id FROM agent_run WHERE id LIKE 'rr%'", null).use { c -> var n = 0; while (c.moveToNext()) { assertEquals(sid, c.getString(0)); n++ }; assertEquals(1, n) } }
    }

    @Test fun A22_pendingDirectSubmitIgnoresSecondSubmit() = withRecentBBlock { r, w, input, submit ->
        input.setText("连点提交的问题Q"); shadowOf(Looper.getMainLooper()).idle(); submit.performClick()
        Thread.sleep(80)
        assertFalse("切换窗口内提交按钮未禁用", submit.isEnabled)
        assertEquals("切换窗口内选择条未隐藏", View.GONE, tag(r, "reader-ask-session-choice").visibility)
        submit.performClick(); shadowOf(Looper.getMainLooper()).idle()
        waitUntil { val st = field(r, "askState") as ReaderAskState; st.activeRunId == null && st.turns.any { it.question == "连点提交的问题Q" && it.answer.toString().contains("B会话的新回答") } }
        Thread.sleep(150); shadowOf(Looper.getMainLooper()).idle()
        assertEquals("", input.text.toString()); assertSingleRunIn("sNewB", "连点提交的问题Q", r, w)
    }

    @Test fun A23_pendingDirectSubmitIgnoresFreshInWindow() = withRecentBBlock { r, w, input, submit ->
        input.setText("窗口内改点新会话Q"); shadowOf(Looper.getMainLooper()).idle(); submit.performClick()
        tag(r, "reader-ask-fresh").performClick()
        assertEquals("窗口内点新会话不应改写 prefs 会话", "sOldA", w.prefs.currentSessionId(SLOT_READER))
        Thread.sleep(80); shadowOf(Looper.getMainLooper()).idle()
        waitUntil { val st = field(r, "askState") as ReaderAskState; st.activeRunId == null && st.turns.any { it.question == "窗口内改点新会话Q" && it.answer.toString().contains("B会话的新回答") } }
        assertSingleRunIn("sNewB", "窗口内改点新会话Q", r, w)
    }

    @Test fun A24_positionAskCardRealLayoutTwoRoundsStaysAboveKeyboard() {
        openStore(EMPTY); val r = newReader(); openPage(r); openAskUi(r)
        val st = field(r, "askState") as ReaderAskState; st.loadPairs("sK", (1..6).map { "第${it}轮问题".repeat(10) to "第${it}轮详细回答".repeat(30) })
        val rebuild = r.javaClass.getDeclaredMethod("rebuildThread").apply { isAccessible = true }; rebuild.invoke(r)
        val pos = r.javaClass.getDeclaredMethod("positionAskCard").apply { isAccessible = true }
        val syncMode = r.javaClass.getDeclaredMethod("syncAskMode").apply { isAccessible = true }
        val card = tag(r, "reader-ask-card"); val disp0 = (r.context.getSystemService(Context.WINDOW_SERVICE) as android.view.WindowManager).defaultDisplay; val sh = shadowOf(disp0)
        val dmH = r.context.resources.displayMetrics.heightPixels; val inp = tag(r, "reader-ask-input") as EditText
        val cancel = tag(r, "reader-ask-cancel"); val submit = tag(r, "reader-ask-submit")
        try {
            for ((vw, vh, kh) in listOf(intArrayOf(360, 640, 360), intArrayOf(360, 640, 380), intArrayOf(390, 844, 380))) {
                val w = r.context.dp(vw.toFloat()); val h = r.context.dp(vh.toFloat()); val kb = r.context.dp(kh.toFloat())
                sh.setHeight(h); layout(r, w, h); val topNoKb = card.top
                sh.setHeight(kb); pos.invoke(r); layout(r, w, h); pos.invoke(r); layout(r, w, h)
                assertTrue("${vw}x$vh kb=$kh 卡片底部越界: top=${card.top} h=${card.height} bottom=${card.top + card.height} limit=$kb", card.top + card.height <= kb)
                assertTrue("取消越界: bottom=${topIn(cancel, r) + cancel.height} limit=$kb", topIn(cancel, r) + cancel.height <= kb)
                assertTrue("提问越界: bottom=${topIn(submit, r) + submit.height} limit=$kb", topIn(submit, r) + submit.height <= kb)
                st.mode = ReaderAskMode.HISTORY; syncMode.invoke(r); pos.invoke(r); layout(r, w, h)
                val hn = tag(r, "reader-ask-new"); assertTrue("历史模式新提问越界: ${topIn(hn, r) + hn.height} > $kb", topIn(hn, r) + hn.height <= kb)
                st.mode = ReaderAskMode.QA; syncMode.invoke(r)
                sh.setHeight(h); pos.invoke(r); layout(r, w, h)
                assertEquals(2, inp.minLines); assertEquals(4, inp.maxLines); assertEquals("键盘收起锚点未复原", topNoKb, card.top)
            }
        } finally { sh.setHeight(dmH) }
        r.close(true)
    }

    @Test fun A21_readerConfirmResultSkipsMainSystemMessageButToasts() {
        openStore(EMPTY); val act = MainActivity()
        val ascreen = AgentScreen(appCtx, AgentWiring(appCtx, ds, sink)); val rv = android.widget.FrameLayout(appCtx)
        for ((n, v) in listOf("agentScreen" to ascreen, "rootView" to rv)) MainActivity::class.java.getDeclaredField(n).apply { isAccessible = true }.set(act, v)
        val m = MainActivity::class.java.getDeclaredMethod("onConfirmResult", ConfirmCardData::class.java, String::class.java, String::class.java).apply { isAccessible = true }
        val st = field(ascreen, "state") as AgentUiState; val tf = Toast::class.java.getDeclaredField("lastText").apply { isAccessible = true }
        m.invoke(act, ConfirmCardData("c1", "ledger", "t", "", "", "", emptyList(), "rrRun1"), "ok", "{\"kind\":\"ledger\"}"); shadowOf(Looper.getMainLooper()).idle()
        assertEquals("rr 确认结果写进了主聊天系统消息", 0, st.messages.size); assertEquals("已记下", tf.get(null))
        m.invoke(act, ConfirmCardData("c2", "ledger", "t", "", "", "", emptyList(), "rMain1"), "ok", "{\"kind\":\"ledger\"}"); shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, st.messages.size)
    }
}
