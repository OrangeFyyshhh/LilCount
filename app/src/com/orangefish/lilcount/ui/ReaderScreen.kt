package com.orangefish.lilcount.ui

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.VelocityTracker
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.orangefish.lilcount.DataStore
import com.orangefish.lilcount.R
import com.orangefish.lilcount.agent.*
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** R4：阅读器独立的白天 / 夜晚主题状态与存储（`lilcount.ui / reader.theme`）。 */
object ReaderTheme {
    const val PREFS = "lilcount.ui"
    const val KEY = "reader.theme"
    const val DAY = "day"
    const val NIGHT = "night"

    fun normalize(raw: String?): String? = if (raw == DAY || raw == NIGHT) raw else null

    fun resolve(saved: String?, appIsNight: Boolean): String =
        normalize(saved) ?: if (appIsNight) DAY else NIGHT

    fun load(ctx: Context): String? = try {
        normalize(ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null))
    } catch (_: Throwable) {
        null
    }

    fun save(ctx: Context, mode: String): Boolean = try {
        val m = normalize(mode) ?: return false
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, m).commit()
    } catch (_: Throwable) {
        false
    }
}

/** R4：用两份 ConfigurationContext 解析既有 tokens.xml，不复制色值、不受 app 主题影响。 */
class ReaderSkin(context: Context) {
    private val app = context.applicationContext ?: context
    private val dayCtx = app.createConfigurationContext(Configuration(app.resources.configuration).apply {
        uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or Configuration.UI_MODE_NIGHT_YES
    })
    private val nightCtx = app.createConfigurationContext(Configuration(app.resources.configuration).apply {
        uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or Configuration.UI_MODE_NIGHT_NO
    })

    fun color(night: Boolean, colorRes: Int): Int = (if (night) nightCtx else dayCtx).getColor(colorRes)
}

/**
 * 阅读进度（C4）：`book_progress` 表（`user_version` 2 → 3，Schema.DDL_V3）。
 * 旧 `lilcount.reader` 键只读不删；读不到就按 0 进度降级（Q1）。
 */
object ReaderProgress {
    private const val TAG = "LilCount.Reader"

    data class Pos(val chapter: Int, val off: Int, val chars: Int, val font: Int, val at: Long)

    /** 旧键里的一条进度（font = 旧字号档位）。 */
    data class Legacy(val id: String, val chapter: Int, val off: Int, val font: Int)

    fun load(store: DataStore?, bookId: String): Pos? = try {
        store?.withDb { db ->
            db.rawQuery("SELECT chapter, off, chars, font, at FROM book_progress WHERE book_id=?",
                arrayOf(bookId)).use { c ->
                if (c.moveToFirst()) Pos(c.getInt(0), c.getInt(1), c.getInt(2), c.getInt(3), c.getLong(4)) else null
            }
        }
    } catch (t: Throwable) {
        Log.w(TAG, "book_progress 读不出来，按 0 进度", t)
        null
    }

    fun save(store: DataStore?, bookId: String, pos: Pos): Boolean = try {
        store?.withDb { db ->
            db.execSQL("INSERT OR REPLACE INTO book_progress (book_id, chapter, off, chars, font, at) VALUES (?,?,?,?,?,?)",
                arrayOf<Any?>(bookId, pos.chapter, pos.off, pos.chars, pos.font, pos.at))
            true
        } ?: false
    } catch (t: Throwable) {
        Log.w(TAG, "book_progress 写不进去", t)
        false
    }

    /**
     * 0.40 `lilcount.reader` 原文 → 进度条目（纯函数，便于单测）。
     * 形如 `{v:1,type:1,pos:{"<book id>":{ch,off,at}}}`；坏条目跳过，整段坏 JSON 返回空表。
     */
    fun legacyEntries(raw: String?): List<Legacy> {
        if (raw.isNullOrBlank() || raw == "null") return emptyList()
        val text = try {
            val v = JSONTokener(raw).nextValue()
            if (v is String) v else raw
        } catch (_: Throwable) {
            raw
        }
        if (text.isBlank()) return emptyList()
        val o = try {
            JSONObject(text)
        } catch (_: Throwable) {
            return emptyList()
        }
        val pos = o.optJSONObject("pos") ?: return emptyList()
        val font = o.optInt("type", 1)
        val out = ArrayList<Legacy>()
        val keys = pos.keys()
        while (keys.hasNext()) {
            val id = keys.next()
            if (id.isEmpty()) continue
            val p = pos.optJSONObject(id) ?: continue
            val ch = p.optInt("ch", 0)
            val off = p.optInt("off", 0)
            if (ch < 0 || off < 0) continue
            out.add(Legacy(id, ch, off, font))
        }
        return out
    }

    /** 旧键导入新表：只补缺失的书（INSERT OR IGNORE），不覆盖新进度，也不删旧键。 */
    fun importLegacy(store: DataStore?, raw: String?): Int {
        val entries = legacyEntries(raw)
        if (entries.isEmpty()) return 0
        return try {
            store?.withDb { db ->
                var n = 0
                db.beginTransaction()
                try {
                    for (e in entries) {
                        db.execSQL("INSERT OR IGNORE INTO book_progress (book_id, chapter, off, chars, font, at) VALUES (?,?,?,?,?,?)",
                            arrayOf<Any?>(e.id, e.chapter, e.off, 0, e.font, 0L))
                        n++
                    }
                    db.setTransactionSuccessful()
                } finally {
                    db.endTransaction()
                }
                n
            } ?: 0
        } catch (t: Throwable) {
            Log.w(TAG, "旧阅读进度导入失败，保留旧键", t)
            0
        }
    }
}

/** 正文块：文本（带源字符起点）或图片。 */
sealed class RdBlock(val srcStart: Int) {
    class Text(val text: String, srcStart: Int) : RdBlock(srcStart)
    class Pic(val name: String, srcStart: Int) : RdBlock(srcStart)
}

/** 一页里的一行 / 一张图。 */
sealed class RdItem {
    class Line(val text: String, val srcOff: Int) : RdItem()
    class Pic(val name: String, val srcOff: Int, val height: Int) : RdItem()
}

class RdPage(val start: Int, val end: Int, val items: List<RdItem>)

/** 一章的只读快照（当前排版几何下已分页）。R5 滚动模式可直接读 blocks / imageDims。 */
internal class RdCached(val chapter: Int, val chars: Int, val blocks: List<RdBlock>,
                        val imageDims: Map<String, Pair<Int, Int>>, val pages: List<RdPage>, val segChars: Int = chars)

/**
 * 章节 HTML → 正文块（纯 Kotlin）。标签不计字符，实体算 1，代理对算 1，与 BookStore 的 walk/step 同口径。
 * `<img>` 记成图片块，其余标签只提供换行。
 */
object RdHtml {
    private val BLOCK = setOf("p", "div", "br", "h1", "h2", "h3", "h4", "h5", "h6", "blockquote",
        "ul", "ol", "li", "dl", "dt", "dd", "figure", "figcaption", "table", "tr", "td", "th", "caption")

    fun parse(html: String): List<RdBlock> {
        val out = ArrayList<RdBlock>()
        val sb = StringBuilder()
        var blockStart = 0
        var src = 0
        var i = 0
        fun flush() {
            if (sb.isNotEmpty()) {
                out.add(RdBlock.Text(sb.toString(), blockStart))
                sb.setLength(0)
            }
            blockStart = src
        }
        while (i < html.length) {
            val ch = html[i]
            if (ch == '<') {
                val j = html.indexOf('>', i)
                if (j < 0) break
                val tag = html.substring(i + 1, j).trim()
                val name = tag.trimStart('/').trim().substringBefore(' ').substringBefore('/').lowercase()
                if (name == "img") {
                    flush()
                    val srcName = attr(tag, "src")
                    if (srcName != null) out.add(RdBlock.Pic(imageName(srcName), src))
                    blockStart = src
                } else if (name in BLOCK) {
                    flush()
                    sb.append('\n')
                    blockStart = src
                }
                i = j + 1
            } else if (ch == '&') {
                val semi = html.indexOf(';', i + 1)
                if (semi in (i + 2)..(i + 11) &&
                    html.substring(i + 1, semi).all { it.isLetterOrDigit() || it == '#' }) {
                    sb.append(entity(html.substring(i + 1, semi)))
                    src++
                    i = semi + 1
                } else {
                    sb.append(ch)
                    src++
                    i++
                }
            } else if (Character.isHighSurrogate(ch) && i + 1 < html.length && Character.isLowSurrogate(html[i + 1])) {
                sb.append(ch).append(html[i + 1])
                src++
                i += 2
            } else {
                sb.append(ch)
                src++
                i++
            }
        }
        flush()
        return out
    }

    private fun attr(tag: String, key: String): String? {
        val i = tag.indexOf(" $key=\"")
        if (i < 0) return null
        val s = i + key.length + 3
        val e = tag.indexOf('"', s)
        return if (e < 0) null else tag.substring(s, e)
    }

    /** 正文图 URL → 书内相对名（去掉前缀与 ?w=） */
    fun imageName(src: String): String {
        var s = src
        val q = s.indexOf('?')
        if (q >= 0) s = s.substring(0, q)
        val k = s.indexOf("/book/")
        if (k >= 0) {
            val rest = s.substring(k + 6)
            val slash = rest.indexOf('/')
            if (slash >= 0) return rest.substring(slash + 1)
        }
        return s
    }

    private fun entity(name: String): String = when (name.lowercase()) {
        "amp" -> "&"
        "lt" -> "<"
        "gt" -> ">"
        "quot" -> "\""
        "apos", "#39" -> "'"
        "nbsp" -> " "
        else -> {
            if (name.startsWith("#x") || name.startsWith("#X")) {
                try {
                    String(Character.toChars(name.substring(2).toInt(16)))
                } catch (_: Throwable) {
                    " "
                }
            } else if (name.startsWith("#")) {
                try {
                    String(Character.toChars(name.substring(1).toInt()))
                } catch (_: Throwable) {
                    " "
                }
            } else " "
        }
    }
}

/** 分页（纯逻辑 + Paint 度量，可在 Robolectric 下单测）。 */
object RdPaginator {
    fun pageOf(pages: List<RdPage>, off: Int): Int {
        if (pages.isEmpty()) return 0
        var hit = 0
        for (i in pages.indices) {
            if (pages[i].start <= off) hit = i else break
        }
        return hit
    }

    fun paginate(
        blocks: List<RdBlock>,
        width: Int,
        height: Int,
        paint: Paint,
        lineHeight: Int,
        base: Int = 0,
        picHeight: (String) -> Int
    ): List<RdPage> {
        val w = max(1, width)
        val h = max(1, height)
        val lh = max(1, lineHeight)
        val pages = ArrayList<RdPage>()
        var items = ArrayList<RdItem>()
        var y = 0
        var pageStart = blocks.firstOrNull()?.srcStart ?: 0
        var pageEnd = pageStart

        fun flush() {
            if (items.isNotEmpty()) {
                pages.add(RdPage(pageStart + base, pageEnd + base, items))
                items = ArrayList()
                y = 0
            }
        }

        for (b in blocks) {
            when (b) {
                is RdBlock.Pic -> {
                    val ph = min(max(1, picHeight(b.name)), max(lh, (h * 0.6f).roundToInt()))
                    if (y + ph > h && items.isNotEmpty()) flush()
                    if (items.isEmpty()) pageStart = b.srcStart
                    items.add(RdItem.Pic(b.name, b.srcStart, ph))
                    y += ph
                    pageEnd = max(pageEnd, b.srcStart + 1)
                }
                is RdBlock.Text -> {
                    val t = b.text
                    var idx = 0
                    while (idx < t.length) {
                        if (t[idx] == '\n') {
                            idx++
                            continue
                        }
                        val nl = t.indexOf('\n', idx).let { if (it < 0) t.length else it }
                        var p = idx
                        while (p < nl) {
                            if (y + lh > h) flush()
                            if (items.isEmpty()) pageStart = b.srcStart + p
                            val n = try {
                                paint.breakText(t, p, nl, true, w.toFloat(), null)
                            } catch (_: Throwable) {
                                1
                            }
                            val take = max(1, if (n <= 0) 1 else n)
                            val end = min(nl, p + take)
                            val line = t.substring(p, end)
                            if (line.isNotBlank()) {
                                items.add(RdItem.Line(line, b.srcStart + p))
                                y += lh
                            } else if (y > 0) {
                                y += lh
                            }
                            pageEnd = max(pageEnd, b.srcStart + end)
                            p = end
                        }
                        idx = nl
                    }
                }
            }
        }
        flush()
        if (pages.isEmpty()) pages.add(RdPage(base, base, ArrayList()))
        return pages
    }
}

/** R5：阅读器全局设置（pref 表两键，缺省与坏值回落默认，不删旧键）。 */
object ReaderSettings {
    const val KEY_FORMAT = "reader.format"; const val KEY_STYLE = "reader.style"; const val FORMAT_PAGE = "page"; const val FORMAT_SCROLL = "scroll"
    const val STYLE_SMOOTH = "smooth"; const val STYLE_PAPER = "paper"
    data class Prefs(val format: String = FORMAT_PAGE, val style: String = STYLE_SMOOTH)
    fun normFormat(raw: String?): String = if (raw == FORMAT_SCROLL) FORMAT_SCROLL else FORMAT_PAGE
    fun normStyle(raw: String?): String = if (raw == STYLE_PAPER) STYLE_PAPER else STYLE_SMOOTH
    fun load(store: DataStore?): Prefs = try {
        val m = store?.withDb { db -> val out = HashMap<String, String>(); db.rawQuery("SELECT key, value FROM pref WHERE key IN (?,?)", arrayOf(KEY_FORMAT, KEY_STYLE)).use { c -> while (c.moveToNext()) { val raw = c.getString(1); out[c.getString(0)] = if (raw.length >= 2 && raw.startsWith("\"") && raw.endsWith("\"")) try { JSONArray("[$raw]").getString(0) } catch (_: Throwable) { raw } else raw } }; out } ?: emptyMap()
        Prefs(normFormat(m[KEY_FORMAT]), normStyle(m[KEY_STYLE]))
    } catch (_: Throwable) { Prefs() }
    fun save(store: DataStore?, prefs: Prefs): Boolean = try {
        if (store == null) false else { val op = JSONObject().put("op", "prefs.set").put("prefs", JSONObject().put(KEY_FORMAT, normFormat(prefs.format)).put(KEY_STYLE, normStyle(prefs.style))).toString(); val r = store.dataApply(op); r == "ok" || r == "queued" }
    } catch (_: Throwable) { false }
}
/** 翻页手势松手判定（纯函数，便于单测）。 */
object ReaderTurn {
    const val COMPLETE = 0.30f
    fun progress(dxPx: Float, widthPx: Int): Float = (abs(dxPx) / max(1, widthPx)).coerceIn(0f, 1f)
    fun shouldComplete(progress: Float, vx: Float, dir: Int, flingPx: Float): Boolean = progress >= COMPLETE || vx * dir <= -flingPx
}
/** 滚动格式的连续排版：行 / 图 + 顶部 y + 段内源偏移（与 RdPaginator 同断行口径，不持 Context）。 */
sealed class RdFlowItem {
    abstract val srcOff: Int; abstract val y: Int; abstract val h: Int
    class Line(val text: String, override val srcOff: Int, val srcLen: Int, override val y: Int, override val h: Int) : RdFlowItem()
    class Pic(val name: String, override val srcOff: Int, override val y: Int, override val h: Int) : RdFlowItem() { val srcLen: Int get() = 1 }
}
class RdFlow(val items: List<RdFlowItem>, val height: Int) {
    fun indexAt(y: Int): Int { var lo = 0; var hi = items.size - 1; var hit = 0; while (lo <= hi) { val mid = (lo + hi) ushr 1; if (items[mid].y <= y) { hit = mid; lo = mid + 1 } else hi = mid - 1 }; return hit }
    private fun srcLen(it: RdFlowItem): Int = if (it is RdFlowItem.Line) it.srcLen else 1
    fun yAt(off: Int): Int { if (items.isEmpty()) return 0; var i = 0; for (k in items.indices) { if (items[k].srcOff <= off) i = k else break }; val it = items[i]; val len = srcLen(it); if (off < it.srcOff) return it.y; val f = if (len <= 0) 1f else ((off - it.srcOff).toFloat() / len).coerceIn(0f, 1f); return (it.y + it.h * f).roundToInt().coerceIn(0, height) }
    fun offAt(y: Int): Int { if (items.isEmpty()) return 0; val it = items[indexAt(y)]; val len = srcLen(it); val f = if (it.h <= 0) 1f else ((y - it.y).toFloat() / it.h).coerceIn(0f, 1f); return it.srcOff + (len * f).roundToInt() }
    companion object {
        fun layout(blocks: List<RdBlock>, width: Int, paint: Paint, lineHeight: Int, picHeight: (String) -> Int): RdFlow {
            if (blocks.isEmpty()) return RdFlow(emptyList(), 0)
            val w = max(1, width); val lh = max(1, lineHeight); val out = ArrayList<RdFlowItem>(); var y = 0
            for (b in blocks) when (b) {
                is RdBlock.Pic -> { val ph = max(1, picHeight(b.name)); out.add(RdFlowItem.Pic(b.name, b.srcStart, y, ph)); y += ph }
                is RdBlock.Text -> { val t = b.text; var idx = 0; while (idx < t.length) { if (t[idx] == '\n') { idx++; continue }; val nl = t.indexOf('\n', idx).let { if (it < 0) t.length else it }; var p = idx; while (p < nl) { val n = try { paint.breakText(t, p, nl, true, w.toFloat(), null) } catch (_: Throwable) { 1 }; val end = min(nl, p + max(1, if (n <= 0) 1 else n)); val line = t.substring(p, end); if (line.isNotBlank()) { out.add(RdFlowItem.Line(line, b.srcStart + p, end - p, y, lh)); y += lh }; p = end }; idx = nl } }
            }
            return RdFlow(out, if (out.isEmpty()) 0 else out.last().y + out.last().h)
        }
    }
}
/** 滚动格式正文：单层自绘 + OverScroller；只画视口内行；滚动不重排。 */
class ReaderScrollView(context: Context) : View(context) {
    var paint: Paint? = null; var lineHeight: Int = 1; var bitmapFor: (String) -> Bitmap? = { null }; var isFailed: (String) -> Boolean = { false }
    var placeholderBg: Int = context.color(T.color.surface2); var placeholderInk: Int = context.color(T.color.ink3)
    val contentWidth: Int get() = max(1, width - paddingLeft - paddingRight); val contentHeight: Int get() = max(1, height - paddingTop - paddingBottom)
    var onNeedImage: (String) -> Unit = {}; var onImageTap: (String, Boolean) -> Unit = { _, _ -> }; var onToggleControls: () -> Unit = {}
    var onScroll: () -> Unit = {}; var onNeedNext: () -> Unit = {}; var onNeedPrev: () -> Unit = {}
    private var flow: RdFlow? = null; private var top = 0; private var maxScroll = 0; private var velocity: VelocityTracker? = null
    private val scroller = android.widget.OverScroller(context); private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val placeholderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val imagePaint = Paint(Paint.FILTER_BITMAP_FLAG); private val hits = ArrayList<Pair<RectF, RdFlowItem.Pic>>()
    private var downX = 0f; private var downY = 0f; private var dragTop = 0; private var dragging = false; private var horizontal = false
    private var nextFired = false; private var prevFired = false; private var pendingNext = false; private var stale = false
    fun setFlow(flow: RdFlow, anchorOff: Int = 0) { clearSelection(); this.flow = flow; maxScroll = max(0, flow.height - contentHeight); top = if (anchorOff == Int.MAX_VALUE) maxScroll else flow.yAt(anchorOff).coerceIn(0, maxScroll); nextFired = false; prevFired = false; pendingNext = false; dragging = false; horizontal = false; stale = true; recycleVel(); scroller.forceFinished(true); buildSel(flow); invalidate(); onScroll() }
    private fun buildSel(f: RdFlow) {
        val out = ArrayList<SelLine>()
        for (i in f.items.indices) { val it = f.items[i] as? RdFlowItem.Line ?: continue; val n = f.items.getOrNull(i + 1) as? RdFlowItem.Line; out.add(SelLine(out.size, it.text, it.srcOff, it.y, it.h, paddingLeft.toFloat(), n == null || n.srcOff > it.srcOff + it.srcLen)) }
        selLines = out
    }
    var selRange: SelRange? = null; var selLines: List<SelLine> = emptyList(); var selRects: List<SelRect> = emptyList()
    var selectionColor: Int = context.color(T.color.highlight); var handleColor: Int = context.color(T.color.accent)
    var onSelChanged: ((SelRange?, List<SelRect>, Boolean) -> Unit)? = null
    internal var dragEdge: Boolean? = null; internal var suppressOriginalTap = false; internal var longPressConsumedGesture = false
    private val selPaint = Paint(Paint.ANTI_ALIAS_FLAG); private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val selDetector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onLongPress(e: MotionEvent) { onSelLongPress(e.x, e.y) }
    })
    internal fun offsetY(): Float = (paddingTop - top).toFloat()
    fun clearSelection() { selRange = null; selRects = emptyList(); dragEdge = null; suppressOriginalTap = false; longPressConsumedGesture = false; invalidate() }
    internal fun recomputeSelRects() { val r = selRange; selRects = if (r == null || paint == null) emptyList() else ReaderSelection.highlightRects(selLines, r, paint!!, offsetY()) }
    internal fun selectAt(x: Float, y: Float): Boolean {
        val p = paint ?: return false; if (hits.any { it.first.contains(x, y) }) return false
        val h = ReaderSelection.hitTest(selLines, x, y, p, offsetY()) ?: return false
        val r = ReaderSelection.initialRange(selLines, h.first, h.second)
        if (r.isEmpty() || ReaderSelection.extractText(selLines, r).isEmpty()) { clearSelection(); return false }
        selRange = r; recomputeSelRects(); invalidate(); return true
    }
    private fun onSelLongPress(x: Float, y: Float) { if (selectAt(x, y)) { suppressOriginalTap = true; longPressConsumedGesture = true; dragEdge = false; onSelChanged?.invoke(selRange, selRects, false) } }
    private fun handleCenters(): Pair<android.graphics.PointF, android.graphics.PointF>? {
        if (selRange == null || selRects.isEmpty()) return null; val dy = context.dp(T.space.xs).toFloat()
        return android.graphics.PointF(selRects.first().left, selRects.first().bottom + dy) to android.graphics.PointF(selRects.last().right, selRects.last().bottom + dy)
    }
    private fun drawSelHighlights(canvas: Canvas) { if (selRects.isEmpty()) return; selPaint.color = selectionColor; for (r in selRects) canvas.drawRect(r.left, r.top, r.right, r.bottom, selPaint) }
    private fun drawSelOverlay(canvas: Canvas) {
        if (selRange == null || selRects.isEmpty()) return; val r = context.dp(T.space.m) / 2f; handlePaint.color = handleColor
        handleCenters()?.let { canvas.drawCircle(it.first.x, it.first.y, r, handlePaint); canvas.drawCircle(it.second.x, it.second.y, r, handlePaint) }
    }
    private fun selTouch(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                selDetector.onTouchEvent(e); if (selRange == null) return false
                val hc = handleCenters(); val tr = context.dp(T.size.touch) / 2f; var hit: Boolean? = null
                if (hc != null) { val d0 = Math.hypot((e.x - hc.first.x).toDouble(), (e.y - hc.first.y).toDouble()); val d1 = Math.hypot((e.x - hc.second.x).toDouble(), (e.y - hc.second.y).toDouble()); if (minOf(d0, d1) <= tr) hit = d0 <= d1 }
                cancelMotion()
                if (hit != null) { dragEdge = hit; longPressConsumedGesture = false; onSelChanged?.invoke(selRange, selRects, true) }
                else { dragEdge = null; suppressOriginalTap = true; longPressConsumedGesture = false }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                selDetector.onTouchEvent(e); if (dragEdge == null && !(selRange != null && suppressOriginalTap)) return false
                val cur = selRange ?: return true; val h = ReaderSelection.hitTest(selLines, e.x, e.y, paint ?: return true, offsetY())
                if (h != null) { selRange = if (dragEdge == true) ReaderSelection.adjust(cur, cur.endRow, cur.endChar, h.first, h.second) else ReaderSelection.adjust(cur, cur.startRow, cur.startChar, h.first, h.second); recomputeSelRects(); invalidate(); onSelChanged?.invoke(selRange, selRects, true) }
                return true
            }
            MotionEvent.ACTION_UP -> {
                selDetector.onTouchEvent(e)
                if (dragEdge != null) { dragEdge = null; suppressOriginalTap = false; recycleVel(); val r = selRange; if (r == null || r.isEmpty() || ReaderSelection.extractText(selLines, r).isEmpty()) clearSelection() else recomputeSelRects(); onSelChanged?.invoke(selRange, selRects, false); invalidate(); return true }
                if (suppressOriginalTap) { suppressOriginalTap = false; if (longPressConsumedGesture) { longPressConsumedGesture = false; onSelChanged?.invoke(selRange, selRects, false) } else { clearSelection(); onSelChanged?.invoke(null, emptyList(), false) }; recycleVel(); return true }
                return false
            }
            MotionEvent.ACTION_CANCEL -> { selDetector.onTouchEvent(e); if (dragEdge != null || suppressOriginalTap) { dragEdge = null; suppressOriginalTap = false; longPressConsumedGesture = false; onSelChanged?.invoke(selRange, selRects, false) }; return false }
        }
        return false
    }
    fun position(): Int = flow?.offAt(top) ?: 0
    fun cancelMotion() { scroller.forceFinished(true); pendingNext = false; dragging = false; horizontal = false; recycleVel(); invalidate() }
    private fun recycleVel() { velocity?.recycle(); velocity = null }
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (selTouch(event)) return true
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> { scroller.forceFinished(true); pendingNext = false; stale = false; downX = event.x; downY = event.y; dragTop = top; dragging = false; horizontal = false; nextFired = false; prevFired = false; recycleVel(); velocity = VelocityTracker.obtain(); velocity?.addMovement(event); return true }
            MotionEvent.ACTION_POINTER_DOWN -> { dragging = false; horizontal = true; recycleVel(); return true }
            MotionEvent.ACTION_MOVE -> {
                velocity?.addMovement(event); if (event.pointerCount > 1) { dragging = false; horizontal = true; return true }
                val dx = event.x - downX; val dy = event.y - downY
                if (!dragging && !horizontal && !stale) { if (abs(dx) > context.dp(T.gesture.slop) && abs(dx) > abs(dy)) horizontal = true else if (abs(dy) > context.dp(T.gesture.slop) && abs(dy) >= abs(dx)) dragging = true }
                if (dragging) {
                    maxScroll = max(0, (flow?.height ?: 0) - contentHeight); val want = dragTop - dy; val clamped = want.roundToInt().coerceIn(0, maxScroll); val over = want - clamped
                    if (clamped != top) { top = clamped; invalidate(); onScroll() }
                    if (clamped <= 0 && over < 0 && !prevFired && -over >= context.dp(T.space.xxl)) { prevFired = true; onNeedPrev() }
                    if (clamped >= maxScroll && over > 0 && !nextFired && over >= context.dp(T.space.l)) { nextFired = true; onNeedNext() }
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                velocity?.addMovement(event); if (horizontal || stale) { recycleVel(); return true }
                if (dragging) { val vy = try { velocity?.computeCurrentVelocity(1000); velocity?.yVelocity ?: 0f } catch (_: Throwable) { 0f }; recycleVel(); dragging = false; if (abs(vy) > context.dp(T.gesture.fling)) startFling(-vy); return true }
                recycleVel(); if (abs(event.x - downX) <= context.dp(T.gesture.slop) && abs(event.y - downY) <= context.dp(T.gesture.slop)) tap(event.x, event.y); return true
            }
            MotionEvent.ACTION_CANCEL -> { recycleVel(); dragging = false; horizontal = false; return true }
        }
        return super.onTouchEvent(event)
    }
    private fun tap(x: Float, y: Float) {
        for ((rect, pic) in hits) if (rect.contains(x, y)) { onImageTap(pic.name, isFailed(pic.name)); return }
        maxScroll = max(0, (flow?.height ?: 0) - contentHeight)
        when { x < width / 3f -> if (top <= 0) onNeedPrev() else startScroll(-(contentHeight * 0.85f).roundToInt()); x > width * 2f / 3f -> if (top >= maxScroll) onNeedNext() else startScroll((contentHeight * 0.85f).roundToInt()); else -> onToggleControls() }
    }
    private fun startScroll(delta: Int) { maxScroll = max(0, (flow?.height ?: 0) - contentHeight); val target = (top + delta).coerceIn(0, maxScroll); if (target == top) return; scroller.startScroll(0, top, 0, target - top, context.motionDuration(T.motion.base).toInt()); invalidate() }
    private fun startFling(vTop: Float) { maxScroll = max(0, (flow?.height ?: 0) - contentHeight); val v = vTop.roundToInt(); scroller.fling(0, top, 0, v, 0, 0, 0, maxScroll); pendingNext = v > 0 && top < maxScroll && scroller.finalY >= maxScroll; invalidate() }
    override fun computeScroll() {
        if (!scroller.computeScrollOffset()) return
        val y = scroller.currY.coerceIn(0, maxScroll); if (y != top) { top = y; invalidate(); onScroll() }
        if (pendingNext && top >= maxScroll) { pendingNext = false; scroller.forceFinished(true); if (!nextFired) { nextFired = true; onNeedNext() }; return }
        if (!scroller.isFinished) postInvalidateOnAnimation()
    }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas); val f = flow ?: return; val p = paint ?: return; hits.clear(); canvas.save(); canvas.clipRect(paddingLeft, paddingTop, width - paddingRight, height - paddingBottom)
        drawSelHighlights(canvas); canvas.translate(paddingLeft.toFloat(), (paddingTop - top).toFloat())
        val cw = contentWidth; val fmTop = p.fontMetrics.top; val bottomY = top + contentHeight; val start = f.indexAt(top)
        for (i in start until f.items.size) {
            val it = f.items[i]; if (it.y > bottomY) break; if (it.y + it.h < top) continue
            when (it) {
                is RdFlowItem.Line -> canvas.drawText(it.text, 0f, it.y - fmTop, p)
                is RdFlowItem.Pic -> {
                    val rect = RectF(0f, it.y.toFloat(), cw.toFloat(), (it.y + it.h).toFloat()); val bmp = bitmapFor(it.name)
                    if (bmp != null) canvas.drawBitmap(bmp, null, rect, imagePaint) else { fillPaint.color = placeholderBg; canvas.drawRoundRect(rect, context.dp(T.radius.chip).toFloat(), context.dp(T.radius.chip).toFloat(), fillPaint); placeholderPaint.color = placeholderInk; placeholderPaint.textSize = context.sp(T.font.caption); val label = if (isFailed(it.name)) "图片没加载出来 · 点一下重试" else "图片加载中…"; canvas.drawText(label, rect.centerX(), rect.centerY() - placeholderPaint.fontMetrics.top / 2, placeholderPaint); if (!isFailed(it.name)) onNeedImage(it.name) }
                    val vTop = paddingTop + it.y - top; val vr = RectF(paddingLeft.toFloat(), vTop.toFloat(), (width - paddingRight).toFloat(), (vTop + it.h).toFloat()); if (vr.bottom > paddingTop && vr.top < height - paddingBottom) hits.add(vr to it)
                }
            }
        }
        canvas.restore(); drawSelOverlay(canvas)
    }
}
/** 一页的绘制与点击分区：左 1/3 上一页、右 1/3 下一页、中间 1/3 呼出控制层。 */
class ReaderPageView(context: Context) : View(context) {
    @JvmField var page: RdPage? = null
    var paint: Paint? = null
    var lineHeight: Int = 1
    var bitmapFor: (String) -> Bitmap? = { null }
    var isFailed: (String) -> Boolean = { false }
    var onImageTap: (String, Boolean) -> Unit = { _, _ -> }
    var onPrev: () -> Unit = {}
    var onNext: () -> Unit = {}
    var onToggleControls: () -> Unit = {}
    var placeholderBg: Int = context.color(T.color.surface2)
    var placeholderInk: Int = context.color(T.color.ink3)
    var style: String = ReaderSettings.STYLE_SMOOTH; var neighbor: (Int) -> RdPage? = { null }
    var curlBack: Int = context.color(T.color.surface3); var curlBack2: Int = context.color(T.color.surface2)
    var curlEdge: Int = context.color(T.color.sep); var curlShadow: Int = context.color(T.color.scrim)

    private val imageHits = ArrayList<Pair<RectF, RdItem.Pic>>()
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val placeholderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val imagePaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val curlPath = android.graphics.Path(); private val bandPath = android.graphics.Path()
    private val shaderPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = context.hairline().toFloat() }
    private var downX = 0f
    private var downY = 0f
    private var grabY = 0f; private var turnDir = 0; private var turnP = 0f; private var turnPage: RdPage? = null
    private var dragging = false; private var swallow = false; private var anim: ValueAnimator? = null; private var animComplete = false; private var velocity: VelocityTracker? = null

    val contentWidth: Int get() = max(1, width - paddingLeft - paddingRight)
    val contentHeight: Int get() = max(1, height - paddingTop - paddingBottom)
    companion object { const val CURL_BOW = 0.06f; const val CURL_BAND = 0.045f; const val CURL_SHADOW = 0.06f }
    fun setPage(pg: RdPage?) {
        clearSelection(); cancelTurn(); page = pg
        val out = ArrayList<SelLine>(); var y = paddingTop; val items = pg?.items.orEmpty()
        for (i in items.indices) when (val it = items[i]) {
            is RdItem.Line -> { val n = items.getOrNull(i + 1) as? RdItem.Line; out.add(SelLine(out.size, it.text, it.srcOff, y, lineHeight, paddingLeft.toFloat(), n == null || n.srcOff > it.srcOff + it.text.length)); y += lineHeight }
            is RdItem.Pic -> y += it.height
        }
        selLines = out; invalidate()
    }
    var selRange: SelRange? = null; var selLines: List<SelLine> = emptyList(); var selRects: List<SelRect> = emptyList()
    var selectionColor: Int = context.color(T.color.highlight); var handleColor: Int = context.color(T.color.accent)
    var onSelChanged: ((SelRange?, List<SelRect>, Boolean) -> Unit)? = null
    internal var dragEdge: Boolean? = null; internal var suppressOriginalTap = false; internal var longPressConsumedGesture = false
    private val selPaint = Paint(Paint.ANTI_ALIAS_FLAG); private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val selDetector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onLongPress(e: MotionEvent) { onSelLongPress(e.x, e.y) }
    })
    internal fun offsetY(): Float = 0f
    fun clearSelection() { selRange = null; selRects = emptyList(); dragEdge = null; suppressOriginalTap = false; longPressConsumedGesture = false; invalidate() }
    internal fun recomputeSelRects() { val r = selRange; selRects = if (r == null || paint == null) emptyList() else ReaderSelection.highlightRects(selLines, r, paint!!, offsetY()) }
    internal fun selectAt(x: Float, y: Float): Boolean {
        val p = paint ?: return false; if (imageHits.any { it.first.contains(x, y) }) return false
        val h = ReaderSelection.hitTest(selLines, x, y, p, offsetY()) ?: return false
        val r = ReaderSelection.initialRange(selLines, h.first, h.second)
        if (r.isEmpty() || ReaderSelection.extractText(selLines, r).isEmpty()) { clearSelection(); return false }
        selRange = r; recomputeSelRects(); invalidate(); return true
    }
    private fun onSelLongPress(x: Float, y: Float) { if (selectAt(x, y)) { suppressOriginalTap = true; longPressConsumedGesture = true; dragEdge = false; onSelChanged?.invoke(selRange, selRects, false) } }
    private fun handleCenters(): Pair<android.graphics.PointF, android.graphics.PointF>? {
        if (selRange == null || selRects.isEmpty()) return null; val dy = context.dp(T.space.xs).toFloat()
        return android.graphics.PointF(selRects.first().left, selRects.first().bottom + dy) to android.graphics.PointF(selRects.last().right, selRects.last().bottom + dy)
    }
    private fun drawSelHighlights(canvas: Canvas) { if (selRects.isEmpty()) return; selPaint.color = selectionColor; for (r in selRects) canvas.drawRect(r.left, r.top, r.right, r.bottom, selPaint) }
    private fun drawSelOverlay(canvas: Canvas) {
        if (selRange == null || selRects.isEmpty()) return; val r = context.dp(T.space.m) / 2f; handlePaint.color = handleColor
        handleCenters()?.let { canvas.drawCircle(it.first.x, it.first.y, r, handlePaint); canvas.drawCircle(it.second.x, it.second.y, r, handlePaint) }
    }
    private fun selTouch(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                selDetector.onTouchEvent(e); if (selRange == null) return false
                val hc = handleCenters(); val tr = context.dp(T.size.touch) / 2f; var hit: Boolean? = null
                if (hc != null) { val d0 = Math.hypot((e.x - hc.first.x).toDouble(), (e.y - hc.first.y).toDouble()); val d1 = Math.hypot((e.x - hc.second.x).toDouble(), (e.y - hc.second.y).toDouble()); if (minOf(d0, d1) <= tr) hit = d0 <= d1 }
                cancelTurn()
                if (hit != null) { dragEdge = hit; longPressConsumedGesture = false; onSelChanged?.invoke(selRange, selRects, true) }
                else { dragEdge = null; suppressOriginalTap = true; longPressConsumedGesture = false }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                selDetector.onTouchEvent(e); if (dragEdge == null && !(selRange != null && suppressOriginalTap)) return false
                val cur = selRange ?: return true; val h = ReaderSelection.hitTest(selLines, e.x, e.y, paint ?: return true, offsetY())
                if (h != null) { selRange = if (dragEdge == true) ReaderSelection.adjust(cur, cur.endRow, cur.endChar, h.first, h.second) else ReaderSelection.adjust(cur, cur.startRow, cur.startChar, h.first, h.second); recomputeSelRects(); invalidate(); onSelChanged?.invoke(selRange, selRects, true) }
                return true
            }
            MotionEvent.ACTION_UP -> {
                selDetector.onTouchEvent(e)
                if (dragEdge != null) { dragEdge = null; suppressOriginalTap = false; recycleVel(); val r = selRange; if (r == null || r.isEmpty() || ReaderSelection.extractText(selLines, r).isEmpty()) clearSelection() else recomputeSelRects(); onSelChanged?.invoke(selRange, selRects, false); invalidate(); return true }
                if (suppressOriginalTap) { suppressOriginalTap = false; if (longPressConsumedGesture) { longPressConsumedGesture = false; onSelChanged?.invoke(selRange, selRects, false) } else { clearSelection(); onSelChanged?.invoke(null, emptyList(), false) }; recycleVel(); return true }
                return false
            }
            MotionEvent.ACTION_CANCEL -> { selDetector.onTouchEvent(e); if (dragEdge != null || suppressOriginalTap) { dragEdge = null; suppressOriginalTap = false; longPressConsumedGesture = false; onSelChanged?.invoke(selRange, selRects, false) }; return false }
        }
        return false
    }
    fun cancelTurn() { val a = anim; anim = null; a?.cancel(); turnP = 0f; turnPage = null; turnDir = 0; dragging = false; swallow = false; recycleVel(); invalidate() }
    private fun recycleVel() { velocity?.recycle(); velocity = null }
    private fun resetTurn() { turnP = 0f; turnPage = null; turnDir = 0; dragging = false; invalidate() }
    private fun commitTurn(dir: Int) { resetTurn(); if (dir > 0) onNext() else onPrev(); invalidate() }
    private fun startTurn(dir: Int, target: RdPage, from: Float, to: Float, complete: Boolean) {
        anim?.cancel(); anim = null; turnDir = dir; turnPage = target; animComplete = complete; if (from != turnP) turnP = from
        val dur = context.motionDuration(when { !complete -> T.motion.base; style == ReaderSettings.STYLE_PAPER -> T.motion.slow; else -> T.motion.base })
        if (dur <= 0L || from == to) { turnP = to; if (complete) commitTurn(dir) else resetTurn(); invalidate(); return }
        val a = ValueAnimator.ofFloat(from, to); a.duration = dur; a.interpolator = android.view.animation.PathInterpolator(T.motion.ease.x1, T.motion.ease.y1, T.motion.ease.x2, T.motion.ease.y2)
        a.addUpdateListener { turnP = it.animatedValue as Float; invalidate() }
        a.addListener(object : android.animation.AnimatorListenerAdapter() { override fun onAnimationEnd(animation: android.animation.Animator) { if (anim !== animation) return; anim = null; if (animComplete) commitTurn(turnDir) else resetTurn() } })
        anim = a; a.start()
    }
    private fun tapTurn(dir: Int) { val nb = neighbor(dir); if (nb == null) { if (dir > 0) onNext() else onPrev(); return }; if (grabY <= 0f) grabY = height / 2f; startTurn(dir, nb, 0f, 1f, true) }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas); paint ?: return; imageHits.clear(); val tp = turnPage
        if (tp != null && turnP > 0f) { if (turnP >= 1f) drawPage(canvas, tp, false) else drawTurn(canvas, turnP, turnDir, tp) } else { val pg = page ?: return; drawPage(canvas, pg, true) }
        if (turnPage == null || turnP == 0f) drawSelOverlay(canvas)
    }
    private fun drawPage(canvas: Canvas, pg: RdPage, recordHits: Boolean) {
        val p = paint ?: return; if (recordHits) drawSelHighlights(canvas); var y = paddingTop.toFloat()
        for (item in pg.items) when (item) {
            is RdItem.Line -> { canvas.drawText(item.text, paddingLeft.toFloat(), y - p.fontMetrics.top, p); y += lineHeight }
            is RdItem.Pic -> {
                val rect = RectF(paddingLeft.toFloat(), y, (width - paddingRight).toFloat(), y + item.height); val bmp = bitmapFor(item.name)
                if (bmp != null) canvas.drawBitmap(bmp, null, rect, imagePaint) else { fillPaint.color = placeholderBg; canvas.drawRoundRect(rect, context.dp(T.radius.chip).toFloat(), context.dp(T.radius.chip).toFloat(), fillPaint); placeholderPaint.color = placeholderInk; placeholderPaint.textSize = context.sp(T.font.caption); val label = if (isFailed(item.name)) "图片没加载出来 · 点一下重试" else "图片加载中…"; canvas.drawText(label, rect.centerX(), rect.centerY() - placeholderPaint.fontMetrics.top / 2, placeholderPaint) }
                if (recordHits) imageHits.add(rect to item); y += item.height
            }
        }
    }
    private fun drawTurn(canvas: Canvas, prog: Float, dir: Int, target: RdPage) {
        val cur = page ?: return; val wView = width.toFloat()
        if (style != ReaderSettings.STYLE_PAPER) {
            val dxCur = if (dir > 0) -prog * wView else prog * wView; val dxTgt = if (dir > 0) (1f - prog) * wView else -(1f - prog) * wView
            canvas.save(); canvas.translate(dxCur, 0f); drawPage(canvas, cur, false); canvas.restore(); canvas.save(); canvas.translate(dxTgt, 0f); drawPage(canvas, target, false); canvas.restore(); return
        }
        drawPage(canvas, target, false)
        val L = paddingLeft.toFloat(); val R = (width - paddingRight).toFloat(); val T = paddingTop.toFloat(); val B = (height - paddingBottom).toFloat()
        val w = max(1f, R - L); val h = max(1f, B - T); val c = if (dir > 0) R - prog * w else L + prog * w; val s = kotlin.math.sin((kotlin.math.PI * prog).toFloat()); val bow = h * CURL_BOW * s; val gy = grabY.coerceIn(T, B)
        val topX = if (dir > 0) c + 0.35f * bow else c - 0.35f * bow; val ctrlX = if (dir > 0) c - 1.7f * bow else c + 1.7f * bow; val botX = if (dir > 0) c - 0.35f * bow else c + 0.35f * bow; val edgeX = if (dir > 0) L else R
        curlPath.reset(); curlPath.moveTo(edgeX, T); curlPath.lineTo(topX, T); curlPath.quadTo(ctrlX, gy, botX, B); curlPath.lineTo(edgeX, B); curlPath.close()
        canvas.save(); canvas.clipPath(curlPath); drawPage(canvas, cur, false); canvas.restore()
        val sgn = if (dir > 0) 1f else -1f; val bw = w * CURL_BAND * s
        if (bw > 0.5f) { makeBand(topX, ctrlX, botX, T, B, gy, bw * sgn); shaderPaint.shader = LinearGradient(c, T, c + bw * sgn, T, intArrayOf(curlBack2, curlBack), null, Shader.TileMode.CLAMP); canvas.drawPath(bandPath, shaderPaint) }
        curlPath.reset(); curlPath.moveTo(topX, T); curlPath.quadTo(ctrlX, gy, botX, B); edgePaint.color = curlEdge; canvas.drawPath(curlPath, edgePaint)
        val sw = w * CURL_SHADOW * s
        if (sw > 0.5f) { makeBand(topX, ctrlX, botX, T, B, gy, sw * sgn); shaderPaint.shader = LinearGradient(c, T, c + sw * sgn, T, intArrayOf(curlShadow, Color.argb(0, Color.red(curlShadow), Color.green(curlShadow), Color.blue(curlShadow))), null, Shader.TileMode.CLAMP); canvas.drawPath(bandPath, shaderPaint) }
        shaderPaint.shader = null
    }
    private fun makeBand(tx: Float, cx: Float, bx: Float, T: Float, B: Float, gy: Float, shift: Float) { bandPath.reset(); bandPath.moveTo(tx, T); bandPath.quadTo(cx, gy, bx, B); bandPath.lineTo(bx + shift, B); bandPath.quadTo(cx + shift, gy, tx + shift, T); bandPath.close() }
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (selTouch(event)) return true
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (anim != null) { val complete = animComplete; val d = turnDir; val a = anim; anim = null; a?.cancel(); if (complete) commitTurn(d) else resetTurn(); swallow = true; recycleVel(); return true }
                swallow = false; dragging = false; turnP = 0f; turnPage = null; turnDir = 0; downX = event.x; downY = event.y; grabY = event.y; recycleVel(); velocity = VelocityTracker.obtain(); velocity?.addMovement(event); return true
            }
            MotionEvent.ACTION_POINTER_DOWN -> { if (dragging || turnP > 0f) resetTurn(); swallow = true; recycleVel(); return true }
            MotionEvent.ACTION_MOVE -> {
                velocity?.addMovement(event); if (swallow) return true; if (event.pointerCount > 1) { resetTurn(); swallow = true; return true }
                val dx = event.x - downX; val dy = event.y - downY
                if (!dragging && turnDir == 0 && abs(dx) > context.dp(T.gesture.slop) && abs(dx) > abs(dy)) { val d = if (dx < 0) 1 else -1; val nb = neighbor(d); turnDir = d; if (nb != null) { turnPage = nb; dragging = true } }
                if (dragging) { turnP = ReaderTurn.progress(dx, width); invalidate() }
                return true
            }
            MotionEvent.ACTION_UP -> {
                velocity?.addMovement(event); if (swallow) { swallow = false; recycleVel(); return true }
                val vx = try { velocity?.computeCurrentVelocity(1000); velocity?.xVelocity ?: 0f } catch (_: Throwable) { 0f }; recycleVel()
                if (dragging) { val complete = ReaderTurn.shouldComplete(turnP, vx, turnDir, context.dp(T.gesture.fling).toFloat()); dragging = false; val tp = turnPage; val d = turnDir; if (tp != null) startTurn(d, tp, turnP, if (complete) 1f else 0f, complete) else resetTurn(); return true }
                val dx = event.x - downX; val dy = event.y - downY
                if (abs(dx) > context.dp(T.gesture.slop) && abs(dx) > abs(dy)) { if (dx < 0) onNext() else onPrev(); return true }
                for ((rect, pic) in imageHits) if (rect.contains(event.x, event.y)) { onImageTap(pic.name, isFailed(pic.name)); return true }
                when { event.x < width / 3f -> tapTurn(-1); event.x > width * 2f / 3f -> tapTurn(1); else -> onToggleControls() }
                return true
            }
            MotionEvent.ACTION_CANCEL -> { recycleVel(); swallow = false; dragging = false; resetTurn(); return true }
        }
        return super.onTouchEvent(event)
    }
}
/**
 * 全屏阅读器（spec-s3-ui-sidebar §10）：分页正文、中央控制层、目录抽屉、字号、进度。
 * 由 MainActivity 挂到根容器，书目 / 章节 / 图片文件都由壳转发（ui 包不碰 BookStore）。
 */
class ReaderScreen(
    context: Context,
    private val store: DataStore?,
    private val listBooks: () -> String,
    private val readChapter: (String, String, Int, Int) -> String?,
    private val imageFile: (String, String) -> File?,
    private val deleteBook: (String) -> Boolean,
    private val reimport: () -> Unit,
    private val onClosed: () -> Unit
) : FrameLayout(context) {

    private val handler = Handler(Looper.getMainLooper())
    private val skin = ReaderSkin(context)
    private var readerNight = ReaderTheme.resolve(ReaderTheme.load(context), context.isNight()) == ReaderTheme.NIGHT
    private val themed = ArrayList<Pair<TextView, Int>>()
    internal val pageView = ReaderPageView(context)
    internal val scrollView = ReaderScrollView(context)
    private val stateHost = StateView(context)
    private val topBar = LinearLayout(context)
    private val headerTitle = TextView(context)
    private val footer = LinearLayout(context)
    private val footerText = TextView(context)
    private lateinit var footerBar: FrameLayout
    private val footerBarFill = View(context)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val fonts = listOf(T.font.body, T.font.read, T.font.title, T.font.num)
    private var bookId = ""
    private var bookTitle = ""
    private var chapters = JSONArray()
    private var chapter = 0
    private var fontLevel = 1
    private var pages: List<RdPage> = emptyList()
    private var pageIndex = 0
    private var lastBlocks: List<RdBlock> = emptyList()
    private var chars = 0
    private var segmentStart = 0
    private var segChars = 0
    private var format = ReaderSettings.FORMAT_PAGE
    private var style = ReaderSettings.STYLE_SMOOTH
    private var flow: RdFlow? = null
    private var controlsOn = false
    private var opened = false
    private var loading = false
    private var generation = 0
    private var back: BackDispatcher.Registration? = null
    private var sheet: BottomSheet? = null
    private var tocOpen = false
    private var settingsOpen = false
    private var zoom: FrameLayout? = null
    private val imageCache = HashMap<String, Bitmap>()
    private val imageLoading = HashSet<String>()
    private val failedImages = HashSet<String>()
    private var imageDims: Map<String, Pair<Int, Int>> = emptyMap()
    private val chapterCache = object : LinkedHashMap<Int, RdCached>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, RdCached>?) = size > CACHE_MAX }
    private val prefetching: MutableSet<Int> = HashSet()
    private var prefetchGen = 0
    private var safeTop = 0
    private var safeBottom = 0
    private val saveRun = Runnable { saveProgress() }
    private var lastChromeAt = 0L
    private var askWiring: AgentWiring? = null; private var askState = ReaderAskState(); private var askQuote: SelectionQuote? = null
    private var askCard: LinearLayout? = null; private var choiceMade = false; private var recentSessionId: String? = null; private var askCardGen = 0; private var askSwitching = false
    private var threadBox: LinearLayout? = null; private var threadScroll: ScrollView? = null; private var threadCapH = 300
    private var askInput: EditText? = null; private var submitBtn: TextView? = null; private var cancelBtn: TextView? = null; private var askErrorView: TextView? = null
    private var qaPanel: LinearLayout? = null; private var historyPanel: LinearLayout? = null; private var historyListBox: LinearLayout? = null; private var historyEmpty: TextView? = null
    private var askFooter: LinearLayout? = null; private var askChoiceBar: LinearLayout? = null
    private val askBgs = ArrayList<Triple<View, Int, Float>>(); private val askTints = ArrayList<Pair<TextView, Int>>()
    private var askLayoutListener: android.view.ViewTreeObserver.OnGlobalLayoutListener? = null
    private var outsideTouchActive = false; private var linkSheet: BottomSheet? = null
    private var histItems = ArrayList<HistoryItem>(); private var histTotal = 0; private var histLoading = false
    private lateinit var selActionBar: TextView
    private val scrollUi = Runnable { lastChromeAt = System.currentTimeMillis(); refreshChrome() }
    private val bigRun = Runnable {
        if (loading) stateHost.showEmpty("这本书有点大，再等等", "正在排版…", null, null)
    }

    init {
        setBackgroundColor(readerColor(T.color.bg))
        pageView.placeholderBg = readerColor(T.color.surface2)
        pageView.placeholderInk = readerColor(T.color.ink3)
        stateHost.colorOf = { readerColor(it) }
        visibility = View.GONE
        pageView.paint = textPaint
        pageView.onPrev = { prevPage() }
        pageView.onNext = { nextPage() }
        pageView.onToggleControls = { toggleControls() }
        pageView.onImageTap = { name, failed ->
            if (failed) retryImage(name) else openImage(name)
        }
        pageView.bitmapFor = { name -> imageCache[name] }
        pageView.isFailed = { name -> failedImages.contains(name) }
        addView(pageView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        scrollView.paint = textPaint
        scrollView.visibility = View.INVISIBLE
        scrollView.placeholderBg = readerColor(T.color.surface2)
        scrollView.placeholderInk = readerColor(T.color.ink3)
        scrollView.bitmapFor = { name -> imageCache[name] }
        scrollView.isFailed = { name -> failedImages.contains(name) }
        scrollView.onNeedImage = { ensureImage(it) }
        scrollView.onImageTap = { name, failed -> if (failed) retryImage(name) else openImage(name) }
        scrollView.onToggleControls = { toggleControls() }
        scrollView.onScroll = { onScrollChanged() }
        scrollView.onNeedNext = { scrollNext() }
        scrollView.onNeedPrev = { scrollPrev() }
        pageView.curlBack = readerColor(T.color.surface3); pageView.curlBack2 = readerColor(T.color.surface2)
        pageView.curlEdge = readerColor(T.color.sep); pageView.curlShadow = readerColor(T.color.scrim)
        pageView.style = style
        pageView.neighbor = { dir -> pages.getOrNull(pageIndex + dir) }
        addView(scrollView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        buildFooter()
        buildTopBar()
        addView(stateHost, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        stateHost.visibility = View.GONE
        pageView.selectionColor = readerColor(T.color.highlight); pageView.handleColor = readerColor(T.color.accent)
        scrollView.selectionColor = readerColor(T.color.highlight); scrollView.handleColor = readerColor(T.color.accent)
        pageView.onSelChanged = { r, rects, d -> onTextSel(pageView, r, rects, d) }
        scrollView.onSelChanged = { r, rects, d -> onTextSel(scrollView, r, rects, d) }
        selActionBar = TextView(context).apply {
            tag = "reader-sel-action"; text = "问 AI"; contentDescription = "问 AI"; applyFont(T.font.caption, null)
            gravity = Gravity.CENTER; minHeight = context.dp(T.size.touch); elevation = context.dp(T.space.s).toFloat()
            setPadding(context.dp(T.space.l), context.dp(T.space.s), context.dp(T.space.l), context.dp(T.space.s))
            visibility = View.GONE; setOnClickListener { openAskFromSelection() }
        }
        addView(selActionBar, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)); paintAskThemes()
        setOnApplyWindowInsetsListener { _, insets ->
            safeTop = insets.topPx()
            safeBottom = insets.bottomPx()
            applyMetrics()
            insets
        }
        addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> applyMetrics() }
        applyFont()
    }

    private fun buildTopBar() {
        topBar.orientation = LinearLayout.HORIZONTAL
        topBar.gravity = Gravity.CENTER_VERTICAL
        topBar.setBackgroundColor(readerColor(T.color.bg))
        topBar.visibility = View.INVISIBLE
        val backBtn = TextView(context).apply {
            text = "‹"
            applyFont(T.font.title, null)
            setTextColor(readerColor(T.color.ink2))
            themed.add(this to T.color.ink2)
            gravity = Gravity.CENTER
            contentDescription = "返回"
            isClickable = true
            setOnClickListener { close() }
        }
        topBar.addView(backBtn, LinearLayout.LayoutParams(context.dp(T.size.touch), context.dp(T.size.touch)))
        headerTitle.apply {
            applyFont(T.font.body, null)
            setTextColor(readerColor(T.color.ink))
            themed.add(this to T.color.ink)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        topBar.addView(headerTitle, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        topBar.addView(action("目录") { openToc() })
        topBar.addView(action("Aa") { cycleFont() })
        topBar.addView(action("设置") { openSettings() })
        addView(topBar, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.TOP
        })
    }

    private fun action(label: String, onClick: () -> Unit): TextView = TextView(context).apply {
        text = label
        applyFont(T.font.body, null)
        setTextColor(readerColor(T.color.ink2))
        themed.add(this to T.color.ink2)
        gravity = Gravity.CENTER
        minimumWidth = context.dp(T.size.touch)
        setPadding(context.dp(T.space.s), context.dp(T.space.s), context.dp(T.space.s), context.dp(T.space.s))
        contentDescription = label
        isClickable = true
        setOnClickListener { onClick() }
    }

    private fun buildFooter() {
        footer.orientation = LinearLayout.VERTICAL
        footerText.apply {
            applyFont(T.font.micro, null)
            setTextColor(readerColor(T.color.ink3))
            themed.add(this to T.color.ink3)
        }
        footer.addView(footerText, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        val track = FrameLayout(context).apply {
            setBackgroundColor(readerColor(T.color.surface2))
        }
        footerBarFill.setBackgroundColor(readerColor(T.color.accent))
        track.addView(footerBarFill, FrameLayout.LayoutParams(0, context.dp(T.size.meter)))
        footer.addView(track, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, context.dp(T.size.meter)).apply {
            topMargin = context.dp(T.space.xs)
        })
        footerBar = track
        addView(footer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.BOTTOM
        })
    }

    private fun applyMetrics() {
        val h = context.dp(T.space.l)
        val top = safeTop + context.dp(T.space.l)
        val bottom = safeBottom + context.dp(T.space.xxl + T.space.l)
        pageView.setPadding(h, top, h, bottom)
        scrollView.setPadding(h, top, h, bottom)
        topBar.setPadding(h, safeTop + context.dp(T.space.s), h, context.dp(T.space.s))
        footer.setPadding(h, 0, h, safeBottom + context.dp(T.space.m))
    }

    private fun applyFont() {
        textPaint.color = readerColor(T.color.ink)
        textPaint.textSize = context.sp(fonts[fontLevel.coerceIn(0, fonts.size - 1)])
        textPaint.isSubpixelText = true
        val lh = max(1, (textPaint.textSize * LINE_SPACING).roundToInt())
        pageView.lineHeight = lh
        scrollView.lineHeight = lh
    }

    /* ---------------- 阅读主题（R4） ---------------- */

    internal fun readerColor(colorRes: Int): Int = skin.color(readerNight, colorRes)

    fun readerMode(): String = if (readerNight) ReaderTheme.NIGHT else ReaderTheme.DAY

    fun setReaderMode(mode: String): Boolean {
        val m = ReaderTheme.normalize(mode) ?: return false
        if (m == readerMode()) return true
        if (!ReaderTheme.save(context, m)) {
            Toast.show(this, "设置写不进去")
            return false
        }
        readerNight = m == ReaderTheme.NIGHT
        applyReaderTheme()
        return true
    }

    private fun applyReaderTheme() {
        setBackgroundColor(readerColor(T.color.bg))
        topBar.setBackgroundColor(readerColor(T.color.bg))
        footerBar.setBackgroundColor(readerColor(T.color.surface2))
        footerBarFill.setBackgroundColor(readerColor(T.color.accent))
        textPaint.color = readerColor(T.color.ink)
        pageView.placeholderBg = readerColor(T.color.surface2)
        pageView.placeholderInk = readerColor(T.color.ink3)
        scrollView.placeholderBg = readerColor(T.color.surface2)
        scrollView.placeholderInk = readerColor(T.color.ink3)
        pageView.curlBack = readerColor(T.color.surface3); pageView.curlBack2 = readerColor(T.color.surface2)
        pageView.curlEdge = readerColor(T.color.sep); pageView.curlShadow = readerColor(T.color.scrim)
        for ((tv, res) in themed) tv.setTextColor(readerColor(res))
        pageView.selectionColor = readerColor(T.color.highlight); pageView.handleColor = readerColor(T.color.accent)
        scrollView.selectionColor = readerColor(T.color.highlight); scrollView.handleColor = readerColor(T.color.accent)
        if (linkSheet?.isOpen == true) { linkSheet?.dismiss(immediate = true); linkSheet = null }
        paintAskThemes(); if (askCard != null) rebuildThread()
        sheet?.colorOf = { readerColor(it) }
        zoom?.setBackgroundColor(readerColor(T.color.scrim))
        pageView.invalidate()
        scrollView.invalidate()
        stateHost.invalidate()
        invalidate()
    }

    /* ---------------- 打开 / 关闭 ---------------- */

    fun isReaderOpen(): Boolean = opened

    fun show(bookId: String, chapterIndex: Int) {
        readerNight = ReaderTheme.resolve(ReaderTheme.load(context), context.isNight()) == ReaderTheme.NIGHT
        applyReaderTheme()
        if (opened) close(silent = true)
        val sp = ReaderSettings.load(store)
        format = sp.format; style = sp.style; pageView.style = style
        settingsOpen = false
        scrollView.cancelMotion(); pageView.cancelTurn()
        clearChapterCache()
        this.bookId = bookId
        val pos = ReaderProgress.load(store, bookId)
        fontLevel = (pos?.font ?: 1).coerceIn(0, fonts.size - 1)
        applyFont()
        chapter = if (chapterIndex < 0 && pos != null) pos.chapter else max(0, chapterIndex)
        segmentStart = 0
        opened = true
        visibility = View.VISIBLE
        controlsOn = false
        topBar.visibility = View.INVISIBLE
        back = BackDispatcher.register(BackDispatcher.LEVEL_PAGE) { onBack() }
        loadBook(chapterIndex < 0)
    }

    fun close(silent: Boolean = false) {
        closeAskCard(); clearTextSelection()
        if (!opened) return
        if (!silent) saveProgress()
        handler.removeCallbacks(saveRun)
        handler.removeCallbacks(bigRun)
        generation++
        opened = false
        loading = false
        handler.removeCallbacks(scrollUi)
        scrollView.cancelMotion(); pageView.cancelTurn()
        settingsOpen = false
        sheet?.dismiss(immediate = true)
        sheet = null
        tocOpen = false
        closeZoom()
        back?.cancel()
        back = null
        visibility = View.GONE
        for (b in imageCache.values) if (!b.isRecycled) b.recycle()
        imageCache.clear()
        imageLoading.clear()
        failedImages.clear()
        clearChapterCache()
        if (!silent) onClosed()
    }

    private fun onBack(): Boolean {
        if (linkSheet?.isOpen == true) { linkSheet?.dismiss(); return true }
        if (askCard != null) { closeAskCard(); return true }
        if (zoom != null) {
            closeZoom()
            return true
        }
        if (tocOpen || settingsOpen) {
            sheet?.dismiss()
            return true
        }
        if (controlsOn) {
            toggleControls()
            return true
        }
        close()
        return true
    }

    /* ---------------- 书目 / 章节 ---------------- */

    private fun loadBook(resume: Boolean) {
        val list = try {
            JSONArray(listBooks())
        } catch (_: Throwable) {
            null
        }
        if (list == null) {
            stateHost.showError("书架读不出来") { loadBook(resume) }
            stateHost.visibility = View.VISIBLE
            return
        }
        var doc: JSONObject? = null
        for (i in 0 until list.length()) {
            val o = list.optJSONObject(i) ?: continue
            if (o.optString("id") == bookId) {
                doc = o
                break
            }
        }
        val d = doc
        if (d == null) {
            stateHost.showEmpty("这本书不在了", "可能已经从书架删除", "从书架移除") {
                deleteBook(bookId)
                close()
            }
            stateHost.visibility = View.VISIBLE
            pageView.visibility = View.INVISIBLE; scrollView.visibility = View.INVISIBLE
            return
        }
        bookTitle = d.optString("title", "未命名")
        chapters = d.optJSONArray("chapters") ?: JSONArray()
        if (chapters.length() == 0) {
            stateHost.showEmpty("这本书是空的", "没有可读的章节", null, null)
            stateHost.visibility = View.VISIBLE
            pageView.visibility = View.INVISIBLE; scrollView.visibility = View.INVISIBLE
            return
        }
        showActiveView()
        val pos = if (resume) ReaderProgress.load(store, bookId) else null
        chapter = (pos?.chapter ?: chapter).coerceIn(0, chapters.length() - 1)
        /* 总是从章首读全章再定位：改字号 / 恢复进度都按字符偏移，不按页码。 */
        loadChapter(0, resume)
    }

    private fun loadChapter(startOff: Int = 0, resume: Boolean = false, landAtEnd: Boolean = false) {
        clearTextSelection()
        val ch = chapters.optJSONObject(chapter) ?: return
        chars = ch.optInt("chars", 0)
        val href = ch.optString("href", "")
        if (href.isEmpty()) {
            loading = false
            generation++
            stateHost.showEmpty("这一章是空的", "换个章节试试", null, null)
            stateHost.visibility = View.VISIBLE
            return
        }
        loading = true
        val gen = ++generation
        stateHost.showLoading()
        stateHost.visibility = View.VISIBLE
        handler.removeCallbacks(bigRun)
        handler.postDelayed(bigRun, 1500L)
        segmentStart = startOff
        Thread({
            val raw = try {
                readChapter(bookId, href, startOff, MAX_CHAPTER)
            } catch (_: Throwable) {
                null
            }
            handler.post { if (gen == generation) onChapter(raw, startOff, resume, landAtEnd) }
        }, "lilcount-reader").start()
    }

    private fun onChapter(raw: String?, startOff: Int, resume: Boolean, landAtEnd: Boolean) {
        loading = false
        handler.removeCallbacks(bigRun)
        stateHost.visibility = View.GONE
        if (raw == null) {
            stateHost.showError("这一章读不出来") { loadChapter(startOff, resume, landAtEnd) }
            stateHost.visibility = View.VISIBLE
            return
        }
        val json = try {
            JSONObject(raw)
        } catch (_: Throwable) {
            stateHost.showEmpty("这本书打不开", "文件可能损坏，重新导入试试", "重新导入") { reimport() }
            stateHost.visibility = View.VISIBLE
            return
        }
        imageDims = parseImages(json.optJSONArray("images"))
        val text = json.optString("text", "")
        lastBlocks = RdHtml.parse(text)
        if (lastBlocks.isEmpty()) {
            lastBlocks = listOf(RdBlock.Text("这一章是空的", 0))
        }
        val width = pageView.contentWidth
        if (width <= 1 || pageView.contentHeight <= 1) {
            pageView.post { onChapter(raw, startOff, resume, landAtEnd) }
            return
        }
        segmentStart = json.optInt("start", startOff)
        segChars = json.optInt("chars", 0)
        val keepOff = if (resume) ReaderProgress.load(store, bookId)?.off ?: 0 else if (landAtEnd) chars else startOff
        repaginate(keepOff)
    }

    private fun parseImages(arr: JSONArray?): Map<String, Pair<Int, Int>> {
        if (arr == null) return emptyMap()
        val m = HashMap<String, Pair<Int, Int>>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val name = o.optString("name", "")
            if (name.isEmpty()) continue
            m[name] = Pair(o.optInt("w", 0), o.optInt("h", 0))
        }
        return m
    }

    private fun repaginate(keepOff: Int) {
        if (format == ReaderSettings.FORMAT_SCROLL) {
            pages = emptyList(); pageIndex = 0
            flow = buildFlow()
            scrollView.setFlow(flow!!, (keepOff - segmentStart).coerceIn(0, max(0, segChars)))
            cacheCurrent(); prefetchAdjacent(); refreshChrome(); scheduleSave()
            return
        }
        val width = pageView.contentWidth
        val height = pageView.contentHeight
        pages = RdPaginator.paginate(lastBlocks, width, height, textPaint, pageView.lineHeight, segmentStart) { name ->
            picHeight(name, imageDims, width)
        }
        pageIndex = RdPaginator.pageOf(pages, keepOff).coerceIn(0, max(0, pages.size - 1))
        refreshPage()
        cacheCurrent()
        prefetchAdjacent()
    }

    private fun picHeight(name: String, dims: Map<String, Pair<Int, Int>>, width: Int): Int {
        val d = dims[name]
        val iw = if (d == null || d.first <= 0) width else d.first
        val ih = if (d == null || d.second <= 0) width else d.second
        return (width.toFloat() * ih / iw).roundToInt().coerceAtLeast(1)
    }
    private fun canTurn(): Boolean = !loading && stateHost.visibility != View.VISIBLE
    private fun cachedChapter(index: Int): RdCached? = chapterCache[index]
    private fun cacheCurrent() {
        if (segmentStart == 0) chapterCache[chapter] = RdCached(chapter, chars, lastBlocks, imageDims, pages, segChars)
    }
    private fun clearChapterCache() { chapterCache.clear(); prefetching.clear(); prefetchGen++ }
    private fun prefetchAdjacent() {
        if (!opened) return
        val w = pageView.contentWidth
        val h = pageView.contentHeight
        if (w <= 1 || h <= 1) return
        val gen = prefetchGen
        val size = textPaint.textSize
        val lh = pageView.lineHeight
        val bid = bookId
        val n = chapters.length()
        for (t in intArrayOf(chapter - 1, chapter + 1)) {
            if (t !in 0 until n) continue
            if (chapterCache.containsKey(t) || t in prefetching) continue
            val chObj = chapters.optJSONObject(t)
            val href = chObj?.optString("href", "") ?: ""
            if (href.isEmpty()) continue
            val chChars = chObj?.optInt("chars", 0) ?: 0
            prefetching.add(t)
            Thread({
                val raw = try { readChapter(bid, href, 0, MAX_CHAPTER) } catch (_: Throwable) { null }
                var data: RdCached? = null
                if (raw != null) {
                    try {
                        val json = JSONObject(raw)
                        val dims = parseImages(json.optJSONArray("images"))
                        var blocks = RdHtml.parse(json.optString("text", ""))
                        if (blocks.isEmpty()) blocks = listOf(RdBlock.Text("这一章是空的", 0))
                        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; isSubpixelText = true }
                        val pg = RdPaginator.paginate(blocks, w, h, paint, lh, 0) { name -> picHeight(name, dims, w) }
                        data = RdCached(t, chChars, blocks, dims, pg, json.optInt("chars", 0))
                    } catch (_: Throwable) { data = null }
                }
                val result = data
                handler.post {
                    prefetching.remove(t)
                    if (result != null && gen == prefetchGen && opened) chapterCache[t] = result
                }
            }, "lilcount-reader-prefetch").start()
        }
    }
    private fun goToChapter(target: Int, landAtEnd: Boolean = false): Boolean {
        if (target < 0 || target >= chapters.length()) return false
        val cached = chapterCache[target]
        if (cached != null) {
            showCached(cached, landAtEnd)
            return true
        }
        chapter = target
        loadChapter(0, false, landAtEnd)
        return false
    }
    private fun showCached(c: RdCached, landAtEnd: Boolean) {
        clearTextSelection()
        handler.removeCallbacks(bigRun)
        generation++
        loading = false
        stateHost.visibility = View.GONE
        chapter = c.chapter
        chars = c.chars
        lastBlocks = c.blocks
        imageDims = c.imageDims
        segmentStart = 0; segChars = c.segChars
        if (format == ReaderSettings.FORMAT_SCROLL) {
            pages = emptyList(); pageIndex = 0
            flow = buildFlow()
            scrollView.setFlow(flow!!, if (landAtEnd) Int.MAX_VALUE else 0)
            cacheCurrent(); prefetchAdjacent(); refreshChrome(); scheduleSave()
        } else if (c.pages.isEmpty()) {
            repaginate(if (landAtEnd) chars else 0)
        } else {
            pages = c.pages
            pageIndex = if (landAtEnd) max(0, pages.size - 1) else RdPaginator.pageOf(pages, 0)
            refreshPage(); prefetchAdjacent()
        }
    }
    private fun renderFooter(fraction: Float, pageText: String?) {
        val n = chapters.length()
        val f = fraction.coerceIn(0f, 1f)
        val pct = if (n > 0) (((chapter + f) / n) * 100).roundToInt().coerceIn(0, 100) else 0
        footerText.text = "第 ${chapter + 1} / $n 章 · $pct%" + (if (pageText != null) " · $pageText" else "")
        headerTitle.text = if (bookTitle.isEmpty()) chapterTitle() else "$bookTitle · ${chapterTitle()}"
        footerBarFill.layoutParams = FrameLayout.LayoutParams((footerBar.width * f).roundToInt().coerceAtLeast(0), context.dp(T.size.meter))
        footerBarFill.requestLayout()
    }

    private fun refreshPage() {
        clearTextSelection()
        val pg = pages.getOrNull(pageIndex) ?: return
        pageView.setPage(pg)
        pageView.invalidate()
        for (item in pg.items) if (item is RdItem.Pic) ensureImage(item.name)
        val chChars = chars
        val f = if (chChars > 0) (pg.start.toFloat() / chChars).coerceIn(0f, 1f) else 0f
        renderFooter(f, "${pageIndex + 1}/${pages.size} 页")
        scheduleSave()
    }

    /* ---------------- 翻页 / 字号 ---------------- */

    private fun currentPosition(): Pair<Int, Int> { val off = if (format == ReaderSettings.FORMAT_SCROLL) segmentStart + scrollView.position() else pages.getOrNull(pageIndex)?.start ?: 0; return chapter to off }
    private fun refreshChrome() { val off = currentPosition().second; val f = if (chars > 0) (off.toFloat() / chars).coerceIn(0f, 1f) else 0f; renderFooter(f, if (format == ReaderSettings.FORMAT_SCROLL) null else "${pageIndex + 1}/${pages.size} 页"); scheduleSave() }
    private fun onScrollChanged() {
        scheduleSave(); val now = System.currentTimeMillis(); if (now - lastChromeAt >= 100L) { lastChromeAt = now; refreshChrome() } else { handler.removeCallbacks(scrollUi); handler.postDelayed(scrollUi, 120L) }
        val sr = scrollView.selRange
        if (format == ReaderSettings.FORMAT_SCROLL && sr != null) {
            if (!ReaderSelection.isVisible(scrollView.selLines, sr, scrollView.paddingTop.toFloat(), (scrollView.height - scrollView.paddingBottom).toFloat(), scrollView.offsetY())) clearTextSelection()
            else { scrollView.selRects = ReaderSelection.highlightRects(scrollView.selLines, sr, textPaint, scrollView.offsetY()); scrollView.invalidate() }
        }
    }
    private fun buildFlow(): RdFlow { val w = scrollView.contentWidth; val cap = max(1, scrollView.contentHeight); return RdFlow.layout(lastBlocks, w, textPaint, scrollView.lineHeight) { name -> min(picHeight(name, imageDims, w), cap) } }
    private fun showActiveView() { val page = format == ReaderSettings.FORMAT_PAGE; pageView.visibility = if (page) View.VISIBLE else View.INVISIBLE; scrollView.visibility = if (page) View.INVISIBLE else View.VISIBLE }
    private fun applyFormat(next: String) {
        val target = ReaderSettings.normFormat(next); if (target == format) return
        clearTextSelection()
        val keep = currentPosition().second; pageView.cancelTurn(); scrollView.cancelMotion(); format = target
        if (lastBlocks.isNotEmpty() && !loading) { if (format == ReaderSettings.FORMAT_SCROLL) { pages = emptyList(); pageIndex = 0; flow = buildFlow(); scrollView.setFlow(flow!!, (keep - segmentStart).coerceIn(0, max(0, segChars))) } else repaginate(keep) }
        showActiveView(); refreshChrome()
    }
    private fun applyStyle(next: String) { clearTextSelection(); val target = ReaderSettings.normStyle(next); if (target == style) return; style = target; pageView.style = target; pageView.cancelTurn(); pageView.invalidate() }
    private fun scrollNext() { if (!canTurn()) return; if (segmentStart + segChars < chars) { loadChapter(min(chars, segmentStart + segChars), false); return }; if (chapter < chapters.length() - 1) goToChapter(chapter + 1, landAtEnd = false) else Toast.show(this, "已经是最后一页") }
    private fun scrollPrev() { if (!canTurn()) return; if (segmentStart > 0) { loadChapter(max(0, segmentStart - MAX_CHAPTER), false); return }; if (chapter > 0) goToChapter(chapter - 1, landAtEnd = true) else Toast.show(this, "已经是第一页") }
    private fun openSettings() {
        if (tocOpen || settingsOpen || sheet != null) return
        clearTextSelection()
        settingsOpen = true; scrollView.cancelMotion(); pageView.cancelTurn()
        sheet = BottomSheet(this, "阅读设置", buildSettingsContent(), colorOf = { readerColor(it) }) { sheet = null; settingsOpen = false }
        sheet?.show()
    }
    private fun addLabel(box: LinearLayout, text: String, top: Float, bottom: Float): TextView {
        val tv = TextView(context).apply { this.text = text; applyFont(T.font.micro, null); setTextColor(readerColor(T.color.ink3)) }
        box.addView(tv, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = context.dp(top); bottomMargin = context.dp(bottom) })
        return tv
    }
    private fun addSeg(box: LinearLayout, seg: LinearLayout) { box.addView(seg, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)) }
    private fun buildSettingsContent(): LinearLayout {
        val box = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        addLabel(box, "阅读模式", 0f, T.space.s)
        val mode = if (readerMode() == ReaderTheme.NIGHT) 1 else 0
        addSeg(box, readerSeg(listOf("白天", "夜晚"), mode, true) { i -> if (!setReaderMode(if (i == 0) ReaderTheme.DAY else ReaderTheme.NIGHT)) Toast.show(this, "设置写不进去"); sheet?.setContent("阅读设置", buildSettingsContent()) })
        addLabel(box, "翻页格式", T.space.l, T.space.s)
        val fmtSel = if (format == ReaderSettings.FORMAT_SCROLL) 0 else 1
        addSeg(box, readerSeg(listOf("滚动", "左右翻页"), fmtSel, true) { i -> val next = if (i == 0) ReaderSettings.FORMAT_SCROLL else ReaderSettings.FORMAT_PAGE; if (next != format) { if (!ReaderSettings.save(store, ReaderSettings.Prefs(next, style))) Toast.show(this, "设置写不进去"); applyFormat(next); sheet?.setContent("阅读设置", buildSettingsContent()) } })
        addLabel(box, "翻页风格", T.space.l, T.space.s)
        val styleEnabled = format == ReaderSettings.FORMAT_PAGE; val stSel = if (style == ReaderSettings.STYLE_PAPER) 0 else 1
        addSeg(box, readerSeg(listOf("仿真书卷", "平滑"), stSel, styleEnabled) { i -> val next = if (i == 0) ReaderSettings.STYLE_PAPER else ReaderSettings.STYLE_SMOOTH; if (styleEnabled && next != style) { if (!ReaderSettings.save(store, ReaderSettings.Prefs(format, next))) Toast.show(this, "设置写不进去"); applyStyle(next); sheet?.setContent("阅读设置", buildSettingsContent()) } })
        val hint = addLabel(box, "仅左右翻页时生效", T.space.xs, 0f); hint.visibility = if (styleEnabled) View.GONE else View.VISIBLE
        return box
    }
    private fun readerSeg(labels: List<String>, selected: Int, enabled: Boolean, onSelect: (Int) -> Unit): LinearLayout {
        val box = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; setBackground(rounded(readerColor(T.color.surface2), context.dp(T.radius.chip).toFloat())); setPadding(context.dp(T.space.xs), context.dp(T.space.xs), context.dp(T.space.xs), context.dp(T.space.xs)) }
        for (i in labels.indices) {
            val on = i == selected
            val bg = when { !enabled -> if (on) T.color.surface3 else T.color.surface2; on -> T.color.accent; else -> T.color.surface2 }
            val fg = when { !enabled -> T.color.ink3; on -> T.color.onAccent; else -> T.color.ink2 }
            val tv = TextView(context).apply { text = labels[i]; applyFont(T.font.caption, null); setTextColor(readerColor(fg)); gravity = Gravity.CENTER; minHeight = context.dp(T.size.touch - T.space.s); setBackground(rounded(readerColor(bg), context.dp(T.radius.chip).toFloat())); contentDescription = labels[i]; isClickable = enabled; isEnabled = enabled; alpha = 1f; if (enabled) setOnClickListener { onSelect(i) } }
            box.addView(tv, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        }
        return box
    }
    private fun chapterTitle(): String =
        chapters.optJSONObject(chapter)?.optString("title", "")?.takeIf { it.isNotBlank() }
            ?: "第 ${chapter + 1} 章"

    private fun nextPage() {
        if (!canTurn() || pages.isEmpty()) return
        if (pageIndex < pages.size - 1) { pageIndex++; refreshPage(); return }
        val end = pages.last().end
        if (end < chars) { loadChapter(end, false); return }
        if (chapter < chapters.length() - 1) goToChapter(chapter + 1, landAtEnd = false)
        else Toast.show(this, "已经是最后一页")
    }

    private fun prevPage() {
        if (!canTurn() || pages.isEmpty()) return
        if (pageIndex > 0) { pageIndex--; refreshPage(); return }
        if (segmentStart > 0) { loadChapter(max(0, segmentStart - MAX_CHAPTER), false); return }
        if (chapter > 0) goToChapter(chapter - 1, landAtEnd = true)
        else Toast.show(this, "已经是第一页")
    }

    private fun cycleFont() {
        clearTextSelection()
        val keep = currentPosition().second
        fontLevel = (fontLevel + 1) % fonts.size
        applyFont()
        clearChapterCache()
        if (format == ReaderSettings.FORMAT_SCROLL) {
            scrollView.cancelMotion(); pages = emptyList(); pageIndex = 0
            flow = buildFlow()
            scrollView.setFlow(flow!!, (keep - segmentStart).coerceIn(0, max(0, segChars)))
            refreshChrome(); cacheCurrent(); prefetchAdjacent()
        } else repaginate(keep)
        saveProgress()
        Toast.show(this, "字号 ${fonts[fontLevel].sizeSp.toInt()}")
    }

    private fun toggleControls() {
        controlsOn = !controlsOn
        topBar.visibility = if (controlsOn) View.VISIBLE else View.INVISIBLE
    }

    /* ---------------- 目录 ---------------- */

    private fun openToc() {
        if (tocOpen || settingsOpen || sheet != null) return
        clearTextSelection()
        tocOpen = true
        scrollView.cancelMotion(); pageView.cancelTurn()
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val radius = context.dp(T.radius.card).toFloat()
        var current: View? = null
        val n = chapters.length()
        for (i in 0 until n) {
            val ch = chapters.optJSONObject(i) ?: continue
            val on = i == chapter
            val title = ch.optString("title", "").takeIf { it.isNotBlank() } ?: "第 ${i + 1} 章"
            val row = TextView(context).apply {
                text = (i + 1).toString() + ". " + title + if (on) " · 当前" else ""
                applyFont(T.font.body, null)
                setTextColor(readerColor(if (on) T.color.onAccent else T.color.ink))
                background = rounded(readerColor(if (on) T.color.accent else T.color.surface2), radius)
                minHeight = context.dp(T.size.touch)
                gravity = Gravity.CENTER_VERTICAL
                setPadding(context.dp(T.space.m), context.dp(T.space.s), context.dp(T.space.m), context.dp(T.space.s))
                isClickable = true
                contentDescription = text
                setOnClickListener {
                    sheet?.dismiss()
                    goToChapter(i)
                }
            }
            list.addView(row, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = context.dp(T.space.s)
            })
            if (on) current = row
        }
        if (list.childCount > 0) {
            (list.getChildAt(list.childCount - 1).layoutParams as LinearLayout.LayoutParams).bottomMargin = 0
        }
        list.addOnLayoutChangeListener(object : View.OnLayoutChangeListener {
            override fun onLayoutChange(v: View, l: Int, t: Int, r: Int, b: Int, ol: Int, ot: Int, or: Int, ob: Int) {
                val sv = tocScrollAncestor(v) ?: return
                if (sv.height <= 0 || v.height <= 0) return
                v.removeOnLayoutChangeListener(this)
                val cur = current ?: return
                var top = 0
                var p: View? = cur
                while (p != null && p !== sv) {
                    top += p.top
                    p = p.parent as? View
                }
                sv.scrollTo(0, tocCenterScroll(top, cur.height, sv.height, sv.getChildAt(0).height))
            }
        })
        sheet = BottomSheet(this, "目录 · 共 ${chapters.length()} 章", list, colorOf = { readerColor(it) }) {
            sheet = null
            tocOpen = false
        }
        sheet?.show()
    }

    /* ---------------- 图片 ---------------- */

    private fun ensureImage(name: String) {
        if (imageCache.containsKey(name) || imageLoading.contains(name)) return
        imageLoading.add(name)
        val width = pageView.contentWidth
        Thread({
            var bmp: Bitmap? = null
            try {
                val f = imageFile(bookId, name)
                if (f != null) bmp = decode(f, width)
            } catch (_: Throwable) {
                bmp = null
            }
            val result = bmp
            handler.post {
                imageLoading.remove(name)
                if (result != null) {
                    imageCache[name] = result
                    failedImages.remove(name)
                } else {
                    failedImages.add(name)
                }
                pageView.invalidate(); scrollView.invalidate()
            }
        }, "lilcount-reader-img").start()
    }

    private fun retryImage(name: String) {
        imageCache.remove(name)?.let { if (!it.isRecycled) it.recycle() }
        failedImages.remove(name)
        imageLoading.remove(name)
        ensureImage(name)
        pageView.invalidate(); scrollView.invalidate()
    }

    private fun decode(f: File, maxWidth: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= maxWidth) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeFile(f.path, opts)
    }

    private fun openImage(name: String) {
        val bmp = imageCache[name] ?: return
        clearTextSelection()
        closeZoom()
        val host = FrameLayout(context).apply { setBackgroundColor(readerColor(T.color.scrim)) }
        val zv = ZoomView(context).apply {
            bitmap = bmp
            onClose = { closeZoom() }
        }
        host.addView(zv, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(host, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        zoom = host
    }

    private fun closeZoom() {
        val z = zoom ?: return
        removeView(z)
        zoom = null
    }

    /* ---------------- 进度 ---------------- */

    private fun scheduleSave() {
        handler.removeCallbacks(saveRun)
        handler.postDelayed(saveRun, 400L)
    }

    private fun saveProgress() {
        if (bookId.isEmpty() || !opened) return
        ReaderProgress.save(store, bookId, ReaderProgress.Pos(chapter, currentPosition().second, chars, fontLevel, System.currentTimeMillis()))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        clearTextSelection(); positionAskCard()
        if (!opened || (lastBlocks.isEmpty() && pages.isEmpty()) || (w == oldw && h == oldh)) return
        val keep = currentPosition().second
        clearChapterCache()
        if (format == ReaderSettings.FORMAT_SCROLL) {
            scrollView.cancelMotion(); flow = buildFlow()
            scrollView.setFlow(flow!!, (keep - segmentStart).coerceIn(0, max(0, segChars)))
            refreshChrome(); cacheCurrent(); prefetchAdjacent()
        } else repaginate(keep)
        saveProgress()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        closeAskCard(); clearTextSelection()
        handler.removeCallbacksAndMessages(null)
        scrollView.cancelMotion(); pageView.cancelTurn()
        back?.cancel()
        back = null
        for (b in imageCache.values) if (!b.isRecycled) b.recycle()
        imageCache.clear()
        clearChapterCache()
    }

    /* ---------------- 选中文字与问 AI（M2） ---------------- */

    fun setAgentWiring(w: AgentWiring) { askWiring = w }
    private fun clearTextSelection() {
        pageView.clearSelection(); scrollView.clearSelection()
        if (::selActionBar.isInitialized) selActionBar.visibility = View.GONE
    }

    private fun onTextSel(v: View, range: SelRange?, rects: List<SelRect>, dragging: Boolean) {
        if (controlsOn && range != null && !dragging) { controlsOn = false; topBar.visibility = View.INVISIBLE }; val bar = selActionBar
        val active = if (v === pageView) pageView.selRange != null else scrollView.selRange != null
        if (range == null || rects.isEmpty() || dragging || controlsOn || askCard != null || !active) { bar.visibility = View.GONE; return }
        bar.measure(MeasureSpec.makeMeasureSpec(max(1, width), MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        val bw = bar.measuredWidth; val bh = bar.measuredHeight.coerceAtLeast(context.dp(T.size.touch)); val l = context.dp(T.space.l)
        val left = (((rects.first().left + rects.last().right) / 2f - bw / 2f).toInt()).coerceIn(l, maxOf(l, width - bw - l))
        val topLimit = safeTop + l; val aboveTop = (rects.first().top - context.dp(T.space.s) - bh).toInt()
        val top = if (aboveTop >= topLimit) aboveTop else maxOf(topLimit, minOf((height - safeBottom - l - bh).toInt(), (rects.last().bottom + context.dp(T.space.s)).toInt()))
        bar.layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { leftMargin = left; topMargin = top }
        bar.visibility = View.VISIBLE
    }

    private fun openAskFromSelection() {
        val usePage = pageView.selRange != null
        val lines = if (usePage) pageView.selLines else scrollView.selLines
        val r = (if (usePage) pageView.selRange else scrollView.selRange) ?: return
        val rects = if (usePage) pageView.selRects else scrollView.selRects
        val text = ReaderSelection.extractText(lines, r, ReaderSelection.MAX_QUOTE_CHARS); if (text.isBlank()) { clearTextSelection(); return }
        val anchor = rects.firstOrNull()?.top ?: (safeTop + context.dp(T.space.l)).toFloat()
        clearTextSelection(); openAskCard(SelectionQuote(bookId, bookTitle, chapter, chapterTitle(), text, anchor))
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        val card = askCard; val overlayOpen = linkSheet?.isOpen == true || sheet?.isOpen == true || zoom != null
        if (card != null && !overlayOpen) {
            if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
                outsideTouchActive = !(ev.x >= card.left && ev.x < card.right && ev.y >= card.top && ev.y < card.bottom)
                if (outsideTouchActive) { hideAskKeyboard(); return true }
            } else if (outsideTouchActive) {
                if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) outsideTouchActive = false
                return true
            }
        } else outsideTouchActive = false
        return super.dispatchTouchEvent(ev)
    }

    private val readerListener = object : ReaderAskListener {
        override fun onReaderDelta(json: String) {
            if (askCard == null) return
            try { val o = JSONObject(json); val rid = o.optString("runId"); when (o.optString("kind")) {
                "text" -> if (askState.appendDelta(rid, o.optString("text"))) updateTurnRow(rid, false)
                "tool" -> if (askState.onToolStatus(rid)) updateTurnRow(rid, false)
            } } catch (_: Exception) {}
        }
        override fun onReaderDone(json: String) {
            try { val o = JSONObject(json); val rid = o.optString("runId")
                if (askState.finish(rid, o.optString("stop", "done"), o.optString("error").takeIf { it.isNotBlank() })) updateTurnRow(rid, true)
            } catch (_: Exception) {}
        }
        override fun onReaderDegraded(json: String) {
            try { if (askCard != null && JSONObject(json).optString("runId") == askState.activeRunId) { askState.errorText = "网络或模型暂时不可用，已保留部分回答"; renderAskError() } } catch (_: Exception) {}
        }
    }

    private fun bgAsk(v: View, res: Int, rad: Float) { askBgs.add(Triple(v, res, rad)); v.background = rounded(readerColor(res), context.dp(rad).toFloat()) }
    private fun askTv(text: String, tok: FontToken, colorRes: Int, tagStr: String? = null, onClick: (() -> Unit)? = null): TextView = TextView(context).apply {
        tag = tagStr; this.text = text; applyFont(tok, null); setTextColor(readerColor(colorRes)); askTints.add(this to colorRes); gravity = Gravity.CENTER_VERTICAL
        if (onClick != null) { minHeight = context.dp(T.size.touch); isClickable = true; setOnClickListener { onClick() } }
    }
    private fun askLp(h: Int = LayoutParams.WRAP_CONTENT, top: Float = T.space.xs) = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, h).apply { topMargin = context.dp(top) }

    private fun paintAskThemes() {
        for ((v, res, rad) in askBgs) v.background = rounded(readerColor(res), context.dp(rad).toFloat())
        for ((t, res) in askTints) t.setTextColor(readerColor(res))
        if (::selActionBar.isInitialized) { selActionBar.setTextColor(readerColor(T.color.ink)); selActionBar.background = rounded(readerColor(T.color.surface), context.dp(T.radius.pill).toFloat(), strokePx = context.hairline(), strokeColor = readerColor(T.color.line)) }
        askInput?.setHintTextColor(readerColor(T.color.ink3))
        askCard?.background = rounded(readerColor(T.color.surface2), context.dp(T.radius.sheet).toFloat(), strokePx = context.hairline(), strokeColor = readerColor(T.color.line))
    }

    private fun openAskCard(quote: SelectionQuote) {
        closeAskCard(); if (zoom != null) closeZoom()
        askQuote = quote; askState = ReaderAskState(); choiceMade = false; recentSessionId = null
        val w = askWiring
        if (w != null) w.prefs.setWorkspace(bookWorkspace(quote.bookId), SLOT_READER)
        val card = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; tag = "reader-ask-card"; setPadding(context.dp(T.space.m), context.dp(T.space.m), context.dp(T.space.m), context.dp(T.space.m)); elevation = context.dp(T.space.s).toFloat() }
        val header = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val tagChip = askTv("问 AI", T.font.micro, T.color.ink2, "reader-ask-tag").apply { bgAsk(this, T.color.surface3, T.radius.chip); setPadding(context.dp(T.space.s), context.dp(T.space.xs), context.dp(T.space.s), context.dp(T.space.xs)) }
        header.addView(tagChip)
        header.addView(askTv(chapterTitle(), T.font.micro, T.color.ink3, "reader-ask-source").apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = context.dp(T.space.s) })
        header.addView(askTv("历史", T.font.caption, T.color.accent, "reader-ask-history") { openReaderHistory() }.apply { contentDescription = "阅读问答历史"; gravity = Gravity.CENTER; setPadding(context.dp(T.space.s), 0, context.dp(T.space.s), 0) })
        header.addView(askTv("×", T.font.title, T.color.ink2, "reader-ask-close") { closeAskCard() }.apply { contentDescription = "关闭问答框"; gravity = Gravity.CENTER }, LinearLayout.LayoutParams(context.dp(T.size.touch), context.dp(T.size.touch)))
        card.addView(header, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        val choiceBar = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; tag = "reader-ask-session-choice"; visibility = View.GONE; setPadding(0, context.dp(T.space.xs), 0, context.dp(T.space.xs)) }
        choiceBar.addView(askTv("本书已有阅读问答", T.font.micro, T.color.ink3))
        val cRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        cRow.addView(askTv("继续上次", T.font.caption, T.color.ink, "reader-ask-continue") { continueRecentSession() }.apply { gravity = Gravity.CENTER; bgAsk(this, T.color.surface, T.radius.pill); setPadding(context.dp(T.space.m), context.dp(T.space.s), context.dp(T.space.m), context.dp(T.space.s)) })
        cRow.addView(askTv("新会话", T.font.caption, T.color.onAccent, "reader-ask-fresh") { chooseFreshSession() }.apply { gravity = Gravity.CENTER; bgAsk(this, T.color.accent, T.radius.pill); setPadding(context.dp(T.space.m), context.dp(T.space.s), context.dp(T.space.m), context.dp(T.space.s)) }, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginStart = context.dp(T.space.s) })
        choiceBar.addView(cRow, askLp(LayoutParams.WRAP_CONTENT))
        card.addView(choiceBar, askLp(LayoutParams.WRAP_CONTENT, 0f)); askChoiceBar = choiceBar

        val qBox = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; bgAsk(this, T.color.surface, T.radius.card); setPadding(context.dp(T.space.s), context.dp(T.space.s), context.dp(T.space.s), context.dp(T.space.s)) }
        qBox.addView(askTv("《${quote.bookTitle}》 · ${chapterTitle()}", T.font.micro, T.color.ink2, "reader-ask-quote-title"))
        qBox.addView(askTv(quote.shortSnippet(80), T.font.caption, T.color.ink3, "reader-ask-quote-text").apply { maxLines = 2 }, askLp(LayoutParams.WRAP_CONTENT, 0f))
        card.addView(qBox, askLp(LayoutParams.WRAP_CONTENT))

        val qa = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; tag = "reader-ask-qa-panel" }
        val box = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; tag = "reader-ask-thread-box" }
        val ts = object : ScrollView(context) { override fun onMeasure(w: Int, h: Int) { super.onMeasure(w, MeasureSpec.makeMeasureSpec(threadCapH, MeasureSpec.AT_MOST)) } }
        ts.tag = "reader-ask-thread-scroll"; ts.addView(box); ts.visibility = View.GONE; qa.addView(ts, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        val input = EditText(context).apply {
            tag = "reader-ask-input"; hint = "就选中内容提问…"; minLines = 2; maxLines = 4; gravity = Gravity.TOP or Gravity.START
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE; isVerticalScrollBarEnabled = true
            applyFont(T.font.body, null); setTextColor(readerColor(T.color.ink)); setHintTextColor(readerColor(T.color.ink3)); bgAsk(this, T.color.surface, T.radius.card)
            setPadding(context.dp(T.space.m), context.dp(T.space.m), context.dp(T.space.m), context.dp(T.space.m))
            addTextChangedListener(object : android.text.TextWatcher { override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}; override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) { refreshAskButtons() }; override fun afterTextChanged(e: android.text.Editable?) {} })
        }
        qa.addView(input, askLp(LayoutParams.WRAP_CONTENT)); card.addView(qa, askLp(LayoutParams.WRAP_CONTENT)); qaPanel = qa; threadBox = box; threadScroll = ts; askInput = input

        val hp = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; tag = "reader-ask-history-panel"; visibility = View.GONE }
        val hAct = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        hAct.addView(askTv("新提问", T.font.caption, T.color.accent, "reader-ask-new") { chooseFreshSession() }.apply { gravity = Gravity.CENTER; setPadding(context.dp(T.space.m), 0, context.dp(T.space.m), 0) })
        hAct.addView(askTv("返回", T.font.caption, T.color.ink2, "reader-ask-history-back") { askState.mode = ReaderAskMode.QA; syncAskMode() }.apply { gravity = Gravity.CENTER; setPadding(context.dp(T.space.m), 0, context.dp(T.space.m), 0) }, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginStart = context.dp(T.space.s) })
        hp.addView(hAct)
        val hList = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val hs = object : ScrollView(context) { override fun onMeasure(w: Int, h: Int) { super.onMeasure(w, MeasureSpec.makeMeasureSpec(threadCapH, MeasureSpec.AT_MOST)) } }
        hs.tag = "reader-ask-history-scroll"; hs.addView(hList); hp.addView(hs, askLp(LayoutParams.WRAP_CONTENT, 0f)); historyListBox = hList
        val hEmpty = askTv("还没有阅读问答", T.font.micro, T.color.ink3, "reader-ask-history-empty").apply { visibility = View.GONE }; hp.addView(hEmpty); historyEmpty = hEmpty
        card.addView(hp, askLp(LayoutParams.WRAP_CONTENT)); historyPanel = hp

        card.addView(askTv("", T.font.caption, T.color.accent, "reader-ask-error").apply { visibility = View.GONE }); askErrorView = card.getChildAt(card.childCount - 1) as TextView
        val foot = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        foot.addView(askTv("取消", T.font.body, T.color.ink2, "reader-ask-cancel") {
            val rid = askState.activeRunId; if (rid != null) { askWiring?.cancelReader(rid); refreshAskButtons() } else closeAskCard()
        }.apply { contentDescription = "取消"; gravity = Gravity.CENTER; setPadding(context.dp(T.space.m), context.dp(T.space.s), context.dp(T.space.m), context.dp(T.space.s)) })
        foot.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
        foot.addView(askTv("提问", T.font.caption, T.color.onAccent, "reader-ask-submit") { submitAsk() }.apply { contentDescription = "提问"; gravity = Gravity.CENTER; bgAsk(this, T.color.accent, T.radius.pill); setPadding(context.dp(T.space.l), context.dp(T.space.s), context.dp(T.space.l), context.dp(T.space.s)) })
        card.addView(foot, askLp(LayoutParams.WRAP_CONTENT, T.space.s)); askFooter = foot; askCard = card; cancelBtn = foot.getChildAt(0) as TextView; submitBtn = foot.getChildAt(2) as TextView
        paintAskThemes(); refreshAskButtons()
        addView(card, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)); positionAskCard()
        card.alpha = 0f; card.animate().alpha(1f).setDuration(context.motionDuration(T.motion.fast)).setInterpolator(android.view.animation.PathInterpolator(T.motion.ease.x1, T.motion.ease.y1, T.motion.ease.x2, T.motion.ease.y2)).start()
        val listener = object : android.view.ViewTreeObserver.OnGlobalLayoutListener { override fun onGlobalLayout() { positionAskCard() } }
        askLayoutListener = listener; viewTreeObserver.addOnGlobalLayoutListener(listener)
        if (w != null) {
            w.addReaderListener(readerListener)
            val gen = askCardGen; val ws = bookWorkspace(quote.bookId); val sid = w.prefs.currentSessionId(SLOT_READER); val restore = !w.prefs.isDraft(SLOT_READER)
            Thread {
                val hs = runCatching { w.historySessions(1, 0, ws) }.getOrDefault("{}")
                val o = try { JSONObject(hs) } catch (_: Exception) { null }
                val total = o?.optInt("total", 0) ?: 0
                val first = try { o?.optJSONArray("sessions")?.optJSONObject(0)?.optString("sessionId", "") } catch (_: Exception) { "" }.orEmpty()
                val hist = if (restore) runCatching { w.historyFor(sid, 60) }.getOrNull() else null
                handler.post {
                    if (gen != askCardGen || askCard == null) return@post
                    if (hist != null && askState.turns.isEmpty() && !choiceMade && !askSwitching) { askState.loadPairs(sid, pairHistoryMessages(hist)); rebuildThread() }
                    if (total > 0) { recentSessionId = first; if (!choiceMade && !askSwitching) askChoiceBar?.visibility = View.VISIBLE }
                    positionAskCard()
                }
            }.apply { isDaemon = true; start() }
        }
        focusAskInput()
    }

    private fun focusAskInput() { val inp = askInput ?: return; inp.requestFocus(); (context.getSystemService(Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager)?.showSoftInput(inp, 0) }
    private fun hideAskKeyboard() { (context.getSystemService(Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager)?.hideSoftInputFromWindow((askInput ?: this).windowToken, 0) }

    private fun rebuildThread() {
        val box = threadBox ?: return; box.removeAllViews(); val turns = askState.turns
        threadScroll?.visibility = if (turns.isEmpty()) View.GONE else View.VISIBLE
        for (t in turns) {
            val wrap = FrameLayout(context).apply { tag = "reader-ask-user-msg"; addView(askTv(t.question, T.font.caption, T.color.ink).apply { bgAsk(this, T.color.surface, T.radius.card); setPadding(context.dp(T.space.s), context.dp(T.space.s), context.dp(T.space.s), context.dp(T.space.s)) }, FrameLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.END)) }
            box.addView(wrap, askLp(LayoutParams.WRAP_CONTENT, T.space.s))
            val ai = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; tag = "reader-ask-ai-msg" }
            box.addView(ai, askLp(LayoutParams.WRAP_CONTENT, T.space.s))
            if (t.answer.isNotEmpty()) { ai.visibility = View.VISIBLE; AgentMarkdown.bind(context, ai, t.answer.toString(), t.streaming, { showReaderLinkSheet(it) }, { readerColor(it) }) } else ai.visibility = View.GONE
            val st = askTv(t.status, T.font.micro, T.color.ink3, "reader-ask-status"); st.visibility = if (t.status.isBlank()) View.GONE else View.VISIBLE
            box.addView(st, askLp(LayoutParams.WRAP_CONTENT, T.space.xs))
        }
        refreshAskButtons(); positionAskCard()
    }

    private fun updateTurnRow(rid: String, done: Boolean) {
        val i = askState.turns.indexOfLast { it.runId == rid }; val box = threadBox ?: return
        if (i < 0 || box.childCount <= 3 * i + 2) return
        val t = askState.turns[i]; val ai = box.getChildAt(3 * i + 1) as? LinearLayout ?: return; val st = box.getChildAt(3 * i + 2) as? TextView
        if (t.answer.isNotEmpty()) {
            ai.visibility = View.VISIBLE
            if (done) AgentMarkdown.bindLive(context, ai, t.answer.toString(), true, android.os.SystemClock.uptimeMillis(), { showReaderLinkSheet(it) }, { readerColor(it) })
            else AgentMarkdown.bindLive(context, ai, t.answer.toString(), false, android.os.SystemClock.uptimeMillis(), { showReaderLinkSheet(it) }, { readerColor(it) })
        } else ai.visibility = View.GONE
        if (st != null) { st.text = t.status; st.visibility = if (t.status.isBlank()) View.GONE else View.VISIBLE }
        if (done) { refreshAskButtons(); renderAskError() }
    }

    private fun refreshAskButtons() {
        val busy = askState.activeRunId != null || askSwitching; val hasQ = askInput?.text?.toString()?.trim()?.isNotEmpty() == true
        submitBtn?.let { it.isEnabled = !busy && hasQ; it.alpha = if (it.isEnabled) 1f else 0.45f; it.text = if (askState.activeRunId != null) "思考中…" else "提问"; it.contentDescription = "提问" }
        cancelBtn?.let { it.text = if (askState.activeRunId != null) "停止" else "取消"; it.contentDescription = if (askState.activeRunId != null) "停止生成" else "取消" }
        renderAskError()
    }
    private fun renderAskError() { askErrorView?.let { it.text = askState.errorText.orEmpty(); it.visibility = if (askState.errorText.isNullOrBlank()) View.GONE else View.VISIBLE } }

    private fun submitAsk() {
        if (askState.activeRunId != null || askSwitching) return
        val q = askInput?.text?.toString()?.trim().orEmpty(); if (q.isEmpty()) return
        val target = recentSessionId
        if (!choiceMade && target != null && askState.sessionId != target) { askSwitching = true; refreshAskButtons(); askChoiceBar?.visibility = View.GONE; continueRecentSession(q); return }
        sendAskNow(q)
    }

    private fun sendAskNow(q: String) {
        if (askState.activeRunId != null || askSwitching) return
        val input = askInput ?: return
        val quote = askQuote ?: return
        val w = askWiring ?: run { askState.errorText = "智能体还没准备好，稍后再试"; renderAskError(); return }
        if (!w.prefs.configured()) { askState.errorText = "请先到智能体页设置里填模型 key"; renderAskError(); return }
        if (!choiceMade && recentSessionId != null) { w.prefs.openSession(recentSessionId!!, SLOT_READER); askState.sessionId = recentSessionId; choiceMade = true; askChoiceBar?.visibility = View.GONE }
        val raw = w.sendReader(q, quote.contextBlock(q), quote.bookId)
        if (raw.startsWith("ERROR")) {
            askState.errorText = when {
                raw.contains("E_BUSY") -> "上一轮还没结束"
                raw.contains("E_SYNTAX") || raw.contains("还没配好模型") -> "请先到智能体页设置里填模型 key"
                else -> raw.lineSequence().firstOrNull().orEmpty().replace(Regex("^ERROR\\s+[^:：]*[:：]\\s*"), "").ifEmpty { raw }
            }
            renderAskError(); return
        }
        val rid = try { JSONObject(raw).optString("runId", "") } catch (_: Exception) { "" }
        if (rid.isNotEmpty() && askState.beginRun(rid, q, quote.text)) {
            askState.sessionId = w.prefs.currentSessionId(SLOT_READER); choiceMade = true; askChoiceBar?.visibility = View.GONE
            input.setText(""); hideAskKeyboard(); rebuildThread(); threadScroll?.post { threadScroll?.fullScroll(View.FOCUS_DOWN) }
        } else { askState.errorText = "上一轮还没结束"; renderAskError() }
    }

    private fun continueRecentSession(pending: String? = null) {
        val w = askWiring ?: return; val ws = bookWorkspace(askQuote?.bookId.orEmpty()); val gen = askCardGen; val known = recentSessionId
        Thread {
            val target = known ?: runCatching { JSONObject(w.historySessions(1, 0, ws)).optJSONArray("sessions")?.optJSONObject(0)?.optString("sessionId", "") }.getOrNull().orEmpty()
            val raw = if (target.isNotBlank()) runCatching { w.historyFor(target, 60) }.getOrNull() else null
            handler.post {
                if (gen != askCardGen || askCard == null) return@post
                if (pending != null) {
                    val valid = askSwitching && !choiceMade; askSwitching = false
                    if (valid && target.isNotBlank() && raw != null) w.prefs.openSession(target, SLOT_READER)
                    if (!valid || target.isBlank() || raw == null || w.prefs.currentSessionId(SLOT_READER) != target) {
                        if (!choiceMade && recentSessionId != null) askChoiceBar?.visibility = View.VISIBLE
                        refreshAskButtons(); return@post
                    }
                    askState.loadPairs(target, pairHistoryMessages(raw))
                } else if (raw != null && target.isNotBlank()) { w.prefs.openSession(target, SLOT_READER); askState.loadPairs(target, pairHistoryMessages(raw)) }
                askSwitching = false
                choiceMade = true; askChoiceBar?.visibility = View.GONE; askState.mode = ReaderAskMode.QA; syncAskMode(); rebuildThread(); pending?.let { sendAskNow(it) }
            }
        }.apply { isDaemon = true; start() }
    }

    private fun chooseFreshSession() {
        if (askSwitching) return
        val w = askWiring ?: return
        w.prefs.setWorkspace(bookWorkspace(askQuote?.bookId.orEmpty()), SLOT_READER); w.prefs.newSession(SLOT_READER)
        askState.resetForNewSession(); choiceMade = true; askChoiceBar?.visibility = View.GONE
        askState.mode = ReaderAskMode.QA; syncAskMode(); rebuildThread(); focusAskInput()
    }

    private fun syncAskMode() {
        val hist = askState.mode == ReaderAskMode.HISTORY
        qaPanel?.visibility = if (hist) View.GONE else View.VISIBLE; historyPanel?.visibility = if (hist) View.VISIBLE else View.GONE
        askFooter?.visibility = if (hist) View.GONE else View.VISIBLE
        if (hist) renderReaderHistory(); positionAskCard()
    }

    private fun openReaderHistory() {
        if (askSwitching) return
        if (askState.activeRunId != null) { askState.errorText = "先停止这一轮"; renderAskError(); return }
        askState.mode = ReaderAskMode.HISTORY; choiceMade = true; askChoiceBar?.visibility = View.GONE
        syncAskMode(); loadReaderHistory(true)
    }

    private fun loadReaderHistory(reset: Boolean) {
        val w = askWiring ?: return; if (histLoading) return
        histLoading = true; if (reset) histItems.clear(); renderReaderHistory()
        val gen = askCardGen; val off = histItems.size; val ws = bookWorkspace(askQuote?.bookId.orEmpty())
        Thread {
            val raw = runCatching { w.historySessions(20, off, ws) }.getOrDefault("{\"sessions\":[],\"total\":0}")
            handler.post {
                if (gen != askCardGen || askCard == null) return@post
                histLoading = false
                histTotal = try { JSONObject(raw).optInt("total", 0) } catch (_: Exception) { 0 }
                val parsed = parseHistorySessions(raw); if (reset) histItems.clear()
                val seen = histItems.mapTo(HashSet()) { it.sessionId }; histItems.addAll(parsed.filter { it.sessionId !in seen })
                renderReaderHistory(); positionAskCard()
            }
        }.apply { isDaemon = true; start() }
    }

    private fun renderReaderHistory() {
        val box = historyListBox ?: return; box.removeAllViews(); val now = System.currentTimeMillis()
        for (item in histItems) {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL; tag = "reader-ask-history-item"; minimumHeight = context.dp(T.size.touch); isClickable = true; contentDescription = item.title
                setPadding(context.dp(T.space.xs), context.dp(T.space.s), context.dp(T.space.xs), context.dp(T.space.s))
                setOnClickListener { openReaderHistorySession(item.sessionId) }
            }
            row.addView(askTv(item.title, T.font.body, T.color.ink).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
            row.addView(askTv("${historyTime(item.updatedAt, now)} · ${item.count} 条", T.font.micro, T.color.ink3))
            box.addView(row, askLp(LayoutParams.WRAP_CONTENT, 0f))
        }
        if (histTotal > histItems.size || histLoading) box.addView(askTv(if (histLoading) "正在加载…" else "加载更多", T.font.caption, T.color.accent, "reader-ask-load-more") { if (!histLoading) loadReaderHistory(false) }.apply { gravity = Gravity.CENTER })
        historyEmpty?.visibility = if (histTotal == 0 && !histLoading) View.VISIBLE else View.GONE
    }

    private fun openReaderHistorySession(sid: String) {
        if (askSwitching) return
        val w = askWiring ?: return; val gen = askCardGen
        Thread {
            val raw = w.historyFor(sid, 60)
            handler.post {
                if (gen != askCardGen || askCard == null) return@post
                w.prefs.openSession(sid, SLOT_READER); askState.loadPairs(sid, pairHistoryMessages(raw))
                askState.mode = ReaderAskMode.QA; syncAskMode(); rebuildThread()
            }
        }.apply { isDaemon = true; start() }
    }

    private fun positionAskCard() {
        val card = askCard ?: return; if (width <= 0 || height <= 0) return
        val l = context.dp(T.space.l); val cw = minOf(width - 2 * l, context.dp(420f)).coerceAtLeast(1); val topLimit = safeTop + l
        val vis = Rect(); getWindowVisibleDisplayFrame(vis); val kb = vis.bottom
        val bottomLimit = maxOf(topLimit + context.dp(T.size.touch), if (kb > 0 && kb < height - context.dp(80f)) kb else height - safeBottom - l)
        val avail = (bottomLimit - topLimit).coerceAtLeast(1); val minCap = context.dp(80f)
        threadCapH = ((avail * 0.55f).toInt()).coerceAtMost(context.dp(320f)).coerceAtLeast(minCap)
        val inp = askInput; if (inp != null && (inp.minLines != 2 || inp.maxLines != 4)) { inp.minLines = 2; inp.maxLines = 4 }
        val msW = MeasureSpec.makeMeasureSpec(cw, MeasureSpec.EXACTLY); val msU = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        card.measure(msW, msU); var guard = 0
        while (card.measuredHeight > avail && guard++ < 12) {
            val next = (threadCapH - (card.measuredHeight - avail)).coerceAtLeast(minCap)
            when {
                next < threadCapH -> threadCapH = next
                inp != null && inp.maxLines > 1 && askState.mode != ReaderAskMode.HISTORY -> { inp.minLines = 1; inp.maxLines = 1 }
                threadCapH > 0 -> threadCapH /= 2
                else -> break
            }
            card.measure(msW, msU)
        }
        val ch = card.measuredHeight.coerceAtMost(avail); val anchor = (askQuote?.anchorTop ?: topLimit.toFloat()); val s = context.dp(T.space.s)
        val below = bottomLimit - (anchor + s).toInt(); val above = (anchor - s).toInt() - topLimit
        var top = when { below >= ch -> (anchor + s).toInt(); above >= ch && above > below -> (anchor - ch - s).toInt(); else -> topLimit }
        if (top + ch > bottomLimit) top = maxOf(topLimit, bottomLimit - ch)
        val lp = (card.layoutParams as? LayoutParams) ?: LayoutParams(cw, LayoutParams.WRAP_CONTENT)
        lp.width = cw; lp.height = if (card.measuredHeight <= avail) LayoutParams.WRAP_CONTENT else avail; lp.leftMargin = ((width - cw) / 2).coerceIn(l, maxOf(l, width - cw - l)); lp.topMargin = top.coerceIn(topLimit, maxOf(topLimit, bottomLimit - ch)); card.layoutParams = lp
    }

    private fun closeAskCard() {
        askCardGen++; linkSheet?.dismiss(immediate = true); linkSheet = null
        askWiring?.removeReaderListener(readerListener)
        askState.activeRunId?.let { askWiring?.cancelReader(it) }
        hideAskKeyboard()
        askLayoutListener?.let { try { viewTreeObserver.removeOnGlobalLayoutListener(it) } catch (_: Exception) {} }; askLayoutListener = null
        askCard?.let { removeView(it) }; askCard = null; askBgs.clear(); askTints.clear()
        threadBox = null; threadScroll = null; askInput = null; submitBtn = null; cancelBtn = null; askErrorView = null
        qaPanel = null; historyPanel = null; historyListBox = null; historyEmpty = null; askFooter = null; askChoiceBar = null
        outsideTouchActive = false; histItems.clear(); histTotal = 0; histLoading = false; askSwitching = false
    }

    private fun showReaderLinkSheet(url: String) {
        if (!AgentMarkdown.isSafeLink(url) || linkSheet?.isOpen == true) return
        val content = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        fun ltv(s: String, col: Int) = TextView(context).apply { text = s; applyFont(T.font.caption, null); setTextColor(readerColor(col)) }
        fun lbtn(s: String, onClick: () -> Unit) = ltv(s, T.color.accent).apply { gravity = Gravity.CENTER; minHeight = context.dp(T.size.touch); isClickable = true; setOnClickListener { onClick() }; setBackground(rounded(readerColor(T.color.surface2), context.dp(T.radius.chip).toFloat())); setPadding(context.dp(T.space.m), 0, context.dp(T.space.m), 0) }
        content.addView(ltv(android.net.Uri.parse(url).host.orEmpty().ifBlank { url }, T.color.ink2))
        content.addView(ltv(url, T.color.accent).apply { setTextIsSelectable(true) }, askLp(LayoutParams.WRAP_CONTENT))
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(lbtn("取消") { linkSheet?.dismiss() })
        row.addView(lbtn("打开链接") {
            if (AgentMarkdown.isSafeLink(url)) runCatching { val it = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)); if (context !is android.app.Activity) it.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK); context.startActivity(it) }.onFailure { Toast.show(this@ReaderScreen, "无法打开链接") }
            linkSheet?.dismiss(); linkSheet = null
        }, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginStart = context.dp(T.space.s) })
        content.addView(row, askLp(LayoutParams.WRAP_CONTENT, T.space.m))
        linkSheet = BottomSheet(this, "打开外部链接", content, colorOf = { readerColor(it) }) { linkSheet = null }; linkSheet?.show()
    }

    companion object {
        /** BookStore.readChapterJson 的 limit 上限。 */
        const val MAX_CHAPTER = 200000
        /** 行距是排版比例（不是色值 / 圆角 token）；T 里没有行距 token。 */
        const val LINE_SPACING = 1.45f
        /** 章节缓存上限（LRU）。 */
        const val CACHE_MAX = 3
    }
}

/** 全屏看图：双指缩放、双击回 1×、下滑关闭。只用 Matrix。 */
private class ZoomView(context: Context) : View(context) {
    var bitmap: Bitmap? = null
    var onClose: () -> Unit = {}
    private val draw = Matrix()
    private var scale = 1f
    private var tx = 0f
    private var ty = 0f
    private val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            scale = (scale * detector.scaleFactor).coerceIn(1f, 5f)
            if (scale == 1f) {
                tx = 0f
                ty = 0f
            }
            invalidate()
            return true
        }
    })
    private val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDoubleTap(e: MotionEvent): Boolean {
            scale = if (scale > 1f) 1f else 2f
            if (scale == 1f) {
                tx = 0f
                ty = 0f
            }
            invalidate()
            return true
        }

        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
            if (scale > 1f) {
                tx -= dx
                ty -= dy
                invalidate()
            } else if (dy > context.dp(T.gesture.fly)) {
                onClose()
            }
            return true
        }
    })
    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        gestures.onTouchEvent(event)
        return true
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val bmp = bitmap ?: return
        val fit = min(width.toFloat() / bmp.width, height.toFloat() / bmp.height)
        draw.reset()
        draw.postScale(fit * scale, fit * scale)
        draw.postTranslate((width - bmp.width * fit * scale) / 2f + tx,
            (height - bmp.height * fit * scale) / 2f + ty)
        canvas.drawBitmap(bmp, draw, null)
    }
}

/** 当前章卡片中心对齐目录视口中心所需的 scrollY；结果夹在 [0, max(0, contentHeight - viewport)]。 */
internal fun tocCenterScroll(rowTop: Int, rowHeight: Int, viewport: Int, contentHeight: Int): Int {
    if (viewport <= 0 || rowHeight <= 0) return 0
    val maxScroll = max(0, contentHeight - viewport)
    return (rowTop + rowHeight / 2 - viewport / 2).coerceIn(0, maxScroll)
}

private fun tocScrollAncestor(v: View): ScrollView? {
    var p = v.parent
    while (p is View) {
        if (p is ScrollView) return p
        p = p.parent
    }
    return null
}
