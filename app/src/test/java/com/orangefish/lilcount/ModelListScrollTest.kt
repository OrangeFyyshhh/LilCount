package com.orangefish.lilcount

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.orangefish.lilcount.agent.AgentPrefs
import com.orangefish.lilcount.ui.BottomSheet
import com.orangefish.lilcount.ui.T
import com.orangefish.lilcount.ui.color
import com.orangefish.lilcount.ui.dp
import com.orangefish.lilcount.ui.pages.ModelListScrollView
import com.orangefish.lilcount.ui.pages.SettingsPage
import com.orangefish.lilcount.ui.pages.SidebarDeps
import com.orangefish.lilcount.ui.pages.modelListThumb
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ModelListScrollTest {

    @Before
    @After
    fun clearAgentPrefs() {
        RuntimeEnvironment.getApplication().getSharedPreferences("agent", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun layout(v: View, w: Int, h: Int) {
        v.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)
        )
        v.layout(0, 0, w, h)
    }

    private fun listWithRows(ctx: Context, width: Int, height: Int, rowH: Int, count: Int): ModelListScrollView {
        val list = ModelListScrollView(ctx)
        val rows = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        repeat(count) { rows.addView(View(ctx), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, rowH)) }
        list.addView(rows, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        layout(list, width, height)
        return list
    }

    private class RecordingParent(ctx: Context) : FrameLayout(ctx) {
        var disallow: Boolean? = null
        override fun requestDisallowInterceptTouchEvent(disallowIntercept: Boolean) {
            disallow = disallowIntercept
            super.requestDisallowInterceptTouchEvent(disallowIntercept)
        }
    }

    private data class RR(
        val left: Float, val top: Float, val right: Float, val bottom: Float,
        val rx: Float, val ry: Float, val color: Int
    )

    private class RecordingCanvas : Canvas() {
        val rects = ArrayList<RR>()
        private var ty = 0f
        private val saved = HashMap<Int, Float>().apply { put(1, 0f) }
        override fun save(): Int = super.save().also { saved[it] = ty }
        override fun restore() { super.restore(); saved[getSaveCount()]?.let { ty = it } }
        override fun restoreToCount(saveCount: Int) { super.restoreToCount(saveCount); saved[saveCount]?.let { ty = it } }
        override fun translate(dx: Float, dy: Float) { super.translate(dx, dy); ty += dy }
        override fun drawRoundRect(
            left: Float, top: Float, right: Float, bottom: Float,
            rx: Float, ry: Float, paint: Paint
        ) {
            rects.add(RR(left, top + ty, right, bottom + ty, rx, ry, paint.color))
        }
    }

    private fun <T : View> find(v: View, cls: Class<T>): T? {
        if (cls.isInstance(v)) return cls.cast(v)
        if (v is ViewGroup) for (i in 0 until v.childCount) find(v.getChildAt(i), cls)?.let { return it }
        return null
    }

    private fun pointInPanel(panel: View, v: View, x: Float, y: Float): Pair<Float, Float> {
        var px = x
        var py = y
        var cur: View = v
        while (cur !== panel) {
            px += cur.left
            py += cur.top
            cur = cur.parent as View
        }
        return px to py
    }

    private fun dragInPanel(panel: View, x: Float, fromY: Float, toY: Float) {
        val t = SystemClock.uptimeMillis()
        panel.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, fromY, 0))
        for (i in 1..8) {
            val y = fromY + (toY - fromY) * i / 8
            panel.dispatchTouchEvent(MotionEvent.obtain(t, t + i * 20L, MotionEvent.ACTION_MOVE, x, y, 0))
        }
        panel.dispatchTouchEvent(MotionEvent.obtain(t, t + 500L, MotionEvent.ACTION_UP, x, toY, 0))
    }

    @Test
    fun thumbGeometryIsExactAndClamped() {
        assertNull(modelListThumb(0, 836, 0, 232f, 24f))
        assertNull(modelListThumb(240, 240, 0, 232f, 24f))
        assertNull(modelListThumb(240, 100, 0, 232f, 24f))
        assertNull(modelListThumb(240, 836, 0, 0f, 24f))

        val h = 232f * 240 / 836
        val mid = modelListThumb(240, 836, 298, 232f, 24f)!!
        assertEquals(h, mid.height, 0.001f)
        assertTrue(mid.height in 24f..232f)
        assertEquals((232f - h) * 298 / 596, mid.top, 0.001f)
        assertEquals(0f, modelListThumb(240, 836, 0, 232f, 24f)!!.top, 0.001f)
        val bottom = modelListThumb(240, 836, 596, 232f, 24f)!!
        assertEquals(232f, bottom.top + bottom.height, 0.001f)
        assertEquals(0f, modelListThumb(240, 836, -50, 232f, 24f)!!.top, 0.001f)
        assertEquals(bottom.top, modelListThumb(240, 836, 9999, 232f, 24f)!!.top, 0.001f)
        assertEquals(24f, modelListThumb(240, 4400, 0, 232f, 24f)!!.height, 0.001f)
    }

    @Test
    fun actionDownDisallowsParentIntercept() {
        val ctx = RuntimeEnvironment.getApplication()
        val parent = RecordingParent(ctx)
        val list = ModelListScrollView(ctx)
        list.addView(View(ctx), ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ctx.dp(1000f)))
        parent.addView(list)
        layout(parent, ctx.dp(300f), ctx.dp(240f))
        val t = SystemClock.uptimeMillis()
        list.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, 20f, 20f, 0))
        assertEquals(true, parent.disallow)
    }

    @Test
    fun scrollbarDrawsOnlyWhenOverflowing() {
        val ctx = RuntimeEnvironment.getApplication()
        val w = ctx.dp(300f)
        val h = ctx.dp(240f)
        val inset = ctx.dp(T.space.xs)
        val barW = ctx.dp(T.size.meter)
        val left = (w - inset - barW).toFloat()
        val radius = barW / 2f

        val list = listWithRows(ctx, w, h, ctx.dp(44f), 19)
        val canvas = RecordingCanvas()
        list.drawScrollbar(canvas)
        assertEquals(2, canvas.rects.size)
        val track = canvas.rects[0]
        assertEquals(ctx.color(T.color.sep), track.color)
        assertEquals(left, track.left, 0.001f)
        assertEquals(left + barW, track.right, 0.001f)
        assertEquals(inset.toFloat(), track.top, 0.001f)
        assertEquals((h - inset).toFloat(), track.bottom, 0.001f)
        assertEquals(radius, track.rx, 0.001f)
        assertEquals(radius, track.ry, 0.001f)
        val thumb = canvas.rects[1]
        assertEquals(ctx.color(T.color.ink2), thumb.color)
        assertEquals(left, thumb.left, 0.001f)
        assertEquals(left + barW, thumb.right, 0.001f)
        assertEquals(inset.toFloat(), thumb.top, 0.001f)
        assertEquals((h - 2 * inset).toFloat() * h / (ctx.dp(44f) * 19), thumb.bottom - thumb.top, 0.001f)

        val bottomCanvas = RecordingCanvas()
        list.scrollTo(0, ctx.dp(44f) * 19 - h)
        list.drawScrollbar(bottomCanvas)
        assertEquals((h - inset).toFloat(), bottomCanvas.rects[1].bottom, 0.001f)

        val shortList = listWithRows(ctx, w, h, ctx.dp(100f), 1)
        val shortCanvas = RecordingCanvas()
        shortList.drawScrollbar(shortCanvas)
        assertEquals(0, shortCanvas.rects.size)
    }

    @Test
    fun scrollbarStaysInViewportAfterListScrolled() {
        val ctx = RuntimeEnvironment.getApplication()
        val w = ctx.dp(300f)
        val h = ctx.dp(240f)
        val inset = ctx.dp(T.space.xs)
        val barW = ctx.dp(T.size.meter)
        val left = (w - inset - barW).toFloat()
        val parent = FrameLayout(ctx)
        val list = ModelListScrollView(ctx)
        val rows = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        repeat(19) { rows.addView(View(ctx), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ctx.dp(44f))) }
        list.addView(rows, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        parent.addView(list, FrameLayout.LayoutParams(w, h))
        layout(parent, w, h)
        list.scrollTo(0, ctx.dp(44f) * 8)
        assertTrue(list.scrollY > 0)

        val canvas = RecordingCanvas()
        parent.draw(canvas)
        assertEquals(2, canvas.rects.size)
        val track = canvas.rects[0]
        assertEquals(left, track.left, 0.001f)
        assertEquals(inset.toFloat(), track.top, 0.001f)
        assertEquals((h - inset).toFloat(), track.bottom, 0.001f)
        val thumb = canvas.rects[1]
        assertEquals(left, thumb.left, 0.001f)
        val thumbGeom = modelListThumb(h, rows.height, list.scrollY, (h - 2 * inset).toFloat(), ctx.dp(T.space.xl).toFloat())!!
        assertEquals((inset + thumbGeom.top), thumb.top, 0.001f)
        assertEquals((inset + thumbGeom.top + thumbGeom.height), thumb.bottom, 0.001f)
        assertTrue(thumb.top >= inset && thumb.bottom <= h - inset)
    }

    @Test
    fun bottomSheetDragsOutsideListEvenWhenListScrolled() {
        val ctx = RuntimeEnvironment.getApplication()
        val host = FrameLayout(ctx)
        val list = ModelListScrollView(ctx)
        val rows = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        repeat(19) { rows.addView(View(ctx), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ctx.dp(44f))) }
        list.addView(rows, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val content = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        content.addView(View(ctx), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ctx.dp(80f)))
        content.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ctx.dp(240f)))
        val sheet = BottomSheet(host, "模型配置", content) {}
        sheet.show()
        val w = ctx.dp(390f)
        layout(host, w, ctx.dp(844f))
        val panel = (0 until host.childCount).map { host.getChildAt(it) }.first { it.contentDescription == "模型配置" }
        panel.animate().cancel()
        panel.translationY = 0f
        list.scrollTo(0, ctx.dp(100f))
        assertEquals(ctx.dp(100f), list.scrollY)

        val t = SystemClock.uptimeMillis()
        val x = w / 2f
        val y = ctx.dp(20f).toFloat()
        panel.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, y, 0))
        val y2 = y + ctx.dp(T.gesture.slop + 20f)
        panel.dispatchTouchEvent(MotionEvent.obtain(t, t + 10, MotionEvent.ACTION_MOVE, x, y2, 0))
        panel.dispatchTouchEvent(MotionEvent.obtain(t, t + 20, MotionEvent.ACTION_MOVE, x, y2, 0))
        assertTrue(panel.translationY > 0f)
        sheet.dismiss(immediate = true)
    }

    @Test
    fun nestedListDragsOnlyListAndKeepsSheetStill() {
        val ctx = RuntimeEnvironment.getApplication()
        val host = FrameLayout(ctx)
        val list = ModelListScrollView(ctx)
        val rows = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        var rowClicks = 0
        repeat(19) { i ->
            rows.addView(View(ctx).apply {
                if (i == 0) setOnClickListener { rowClicks++ }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ctx.dp(44f)))
        }
        list.addView(rows, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val content = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        content.addView(View(ctx), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ctx.dp(80f)))
        content.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ctx.dp(240f)))
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        activity.setContentView(host)
        val sheet = BottomSheet(host, "模型配置", content) {}
        sheet.show()
        val w = ctx.dp(390f)
        layout(host, w, ctx.dp(844f))
        ShadowLooper.idleMainLooper()
        layout(host, w, ctx.dp(844f))
        val panel = (0 until host.childCount).map { host.getChildAt(it) }.first { it.contentDescription == "模型配置" }
        panel.animate().cancel()
        panel.translationY = 0f
        assertTrue(rows.height > list.height)
        val x = ctx.dp(195f).toFloat()
        val listTop = pointInPanel(panel, list, 0f, 0f).second
        val row0 = rows.getChildAt(0)
        val (rx, ry) = pointInPanel(panel, row0, row0.width / 2f, row0.height / 2f)

        val clickT = SystemClock.uptimeMillis()
        panel.dispatchTouchEvent(MotionEvent.obtain(clickT, clickT, MotionEvent.ACTION_DOWN, rx, ry, 0))
        panel.dispatchTouchEvent(MotionEvent.obtain(clickT, clickT + 20, MotionEvent.ACTION_MOVE, rx, ry + ctx.dp(2f), 0))
        panel.dispatchTouchEvent(MotionEvent.obtain(clickT, clickT + 40, MotionEvent.ACTION_UP, rx, ry + ctx.dp(2f), 0))
        ShadowLooper.idleMainLooper()
        assertEquals(1, rowClicks)
        assertEquals(0, list.scrollY)
        assertEquals(0f, panel.translationY)

        val upStart = listTop + ctx.dp(220f)
        val upEnd = listTop + ctx.dp(40f)
        dragInPanel(panel, x, upStart, upEnd)
        assertTrue(list.scrollY > 0)
        assertEquals(0f, panel.translationY)

        dragInPanel(panel, x, listTop + ctx.dp(10f), listTop + ctx.dp(235f))
        assertEquals(0, list.scrollY)
        assertEquals(0f, panel.translationY)

        val maxScroll = rows.height - list.height
        repeat(5) { dragInPanel(panel, x, upStart, upEnd) }
        assertEquals(maxScroll, list.scrollY)
        assertEquals(0f, panel.translationY)

        dragInPanel(panel, x, upStart, upEnd)
        assertEquals(maxScroll, list.scrollY)
        assertEquals(0f, panel.translationY)

        dragInPanel(panel, x, listTop + ctx.dp(40f), listTop + ctx.dp(160f))
        assertTrue(list.scrollY in 1 until maxScroll)
        assertEquals(0f, panel.translationY)
        sheet.dismiss(immediate = true)
    }

    @Test
    fun settingsBuildsModelListScrollViewWithRows() {
        val ctx = RuntimeEnvironment.getApplication()
        val ap = AgentPrefs(ctx, null)
        ap.ensureMigrated()
        val models = JSONArray()
        repeat(19) { models.put(JSONObject().put("id", "model-$it").put("ctx", 128000)) }
        ap.putModelsCache(ap.activeProfile().id, JSONObject().put("models", models).put("truncated", false).toString())
        val page = SettingsPage(ctx, SidebarDeps(null, "1", 1))
        SettingsPage::class.java.getDeclaredMethod("openModelSheet").apply { isAccessible = true }.invoke(page)

        val list = find(page, ModelListScrollView::class.java)
        assertNotNull(list)
        list!!
        val lp = list.layoutParams as LinearLayout.LayoutParams
        assertEquals(ctx.dp(240f), lp.height)
        assertEquals(ctx.dp(T.space.xs), lp.topMargin)
        assertEquals(View.OVER_SCROLL_NEVER, list.overScrollMode)
        assertFalse(list.isVerticalScrollBarEnabled)
        val rows = list.getChildAt(0) as LinearLayout
        assertEquals(19, rows.childCount)
        val host = SettingsPage::class.java.getDeclaredField("modelRowsHost").apply { isAccessible = true }.get(page)
        assertSame(rows, host)
    }
}
