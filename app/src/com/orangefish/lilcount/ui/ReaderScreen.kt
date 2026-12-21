package com.orangefish.lilcount.ui

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.orangefish.lilcount.DataStore
import com.orangefish.lilcount.R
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
                        val imageDims: Map<String, Pair<Int, Int>>, val pages: List<RdPage>)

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

/** 一页的绘制与点击分区：左 1/3 上一页、右 1/3 下一页、中间 1/3 呼出控制层。 */
class ReaderPageView(context: Context) : View(context) {
    var page: RdPage? = null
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

    private val imageHits = ArrayList<Pair<RectF, RdItem.Pic>>()
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val placeholderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val imagePaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private var downX = 0f
    private var downY = 0f

    val contentWidth: Int get() = max(1, width - paddingLeft - paddingRight)
    val contentHeight: Int get() = max(1, height - paddingTop - paddingBottom)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val pg = page ?: return
        val p = paint ?: return
        imageHits.clear()
        var y = paddingTop.toFloat()
        for (item in pg.items) {
            when (item) {
                is RdItem.Line -> {
                    canvas.drawText(item.text, paddingLeft.toFloat(), y - p.fontMetrics.top, p)
                    y += lineHeight
                }
                is RdItem.Pic -> {
                    val left = paddingLeft.toFloat()
                    val right = (width - paddingRight).toFloat()
                    val rect = RectF(left, y, right, y + item.height)
                    val bmp = bitmapFor(item.name)
                    if (bmp != null) {
                        canvas.drawBitmap(bmp, null, rect, imagePaint)
                    } else {
                        fillPaint.color = placeholderBg
                        canvas.drawRoundRect(rect, context.dp(T.radius.chip).toFloat(),
                            context.dp(T.radius.chip).toFloat(), fillPaint)
                        placeholderPaint.color = placeholderInk
                        placeholderPaint.textSize = context.sp(T.font.caption)
                        val label = if (isFailed(item.name)) "图片没加载出来 · 点一下重试" else "图片加载中…"
                        canvas.drawText(label, rect.centerX(),
                            rect.centerY() - placeholderPaint.fontMetrics.top / 2, placeholderPaint)
                    }
                    imageHits.add(rect to item)
                    y += item.height
                }
            }
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                return true
            }
            MotionEvent.ACTION_UP -> {
                val dx = event.x - downX
                val dy = event.y - downY
                if (abs(dx) > context.dp(T.gesture.slop) && abs(dx) > abs(dy)) {
                    if (dx < 0) onNext() else onPrev()
                    return true
                }
                for ((rect, pic) in imageHits) {
                    if (rect.contains(event.x, event.y)) {
                        onImageTap(pic.name, isFailed(pic.name))
                        return true
                    }
                }
                when {
                    event.x < width / 3f -> onPrev()
                    event.x > width * 2f / 3f -> onNext()
                    else -> onToggleControls()
                }
                return true
            }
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
    private val pageView = ReaderPageView(context)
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
    private var controlsOn = false
    private var opened = false
    private var loading = false
    private var generation = 0
    private var back: BackDispatcher.Registration? = null
    private var sheet: BottomSheet? = null
    private var tocOpen = false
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
        buildFooter()
        buildTopBar()
        addView(stateHost, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        stateHost.visibility = View.GONE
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
        pageView.setPadding(h, safeTop + context.dp(T.space.l), h, safeBottom + context.dp(T.space.xxl + T.space.l))
        topBar.setPadding(h, safeTop + context.dp(T.space.s), h, context.dp(T.space.s))
        footer.setPadding(h, 0, h, safeBottom + context.dp(T.space.m))
    }

    private fun applyFont() {
        textPaint.color = readerColor(T.color.ink)
        textPaint.textSize = context.sp(fonts[fontLevel.coerceIn(0, fonts.size - 1)])
        textPaint.isSubpixelText = true
        pageView.lineHeight = max(1, (textPaint.textSize * LINE_SPACING).roundToInt())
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
        for ((tv, res) in themed) tv.setTextColor(readerColor(res))
        sheet?.colorOf = { readerColor(it) }
        zoom?.setBackgroundColor(readerColor(T.color.scrim))
        pageView.invalidate()
        stateHost.invalidate()
        invalidate()
    }

    /* ---------------- 打开 / 关闭 ---------------- */

    fun isReaderOpen(): Boolean = opened

    fun show(bookId: String, chapterIndex: Int) {
        readerNight = ReaderTheme.resolve(ReaderTheme.load(context), context.isNight()) == ReaderTheme.NIGHT
        applyReaderTheme()
        if (opened) close(silent = true)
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
        if (!opened) return
        if (!silent) saveProgress()
        handler.removeCallbacks(saveRun)
        handler.removeCallbacks(bigRun)
        generation++
        opened = false
        loading = false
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
        if (zoom != null) {
            closeZoom()
            return true
        }
        if (tocOpen) {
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
            pageView.visibility = View.GONE
            return
        }
        bookTitle = d.optString("title", "未命名")
        chapters = d.optJSONArray("chapters") ?: JSONArray()
        if (chapters.length() == 0) {
            stateHost.showEmpty("这本书是空的", "没有可读的章节", null, null)
            stateHost.visibility = View.VISIBLE
            pageView.visibility = View.GONE
            return
        }
        pageView.visibility = View.VISIBLE
        val pos = if (resume) ReaderProgress.load(store, bookId) else null
        chapter = (pos?.chapter ?: chapter).coerceIn(0, chapters.length() - 1)
        /* 总是从章首读全章再定位：改字号 / 恢复进度都按字符偏移，不按页码。 */
        loadChapter(0, resume)
    }

    private fun loadChapter(startOff: Int = 0, resume: Boolean = false, landAtEnd: Boolean = false) {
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
        if (segmentStart == 0) chapterCache[chapter] = RdCached(chapter, chars, lastBlocks, imageDims, pages)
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
                        data = RdCached(t, chChars, blocks, dims, pg)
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
        handler.removeCallbacks(bigRun)
        generation++
        loading = false
        stateHost.visibility = View.GONE
        chapter = c.chapter
        chars = c.chars
        lastBlocks = c.blocks
        imageDims = c.imageDims
        pages = c.pages
        segmentStart = 0
        pageIndex = if (landAtEnd) max(0, pages.size - 1) else RdPaginator.pageOf(pages, 0)
        refreshPage()
        prefetchAdjacent()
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
        val pg = pages.getOrNull(pageIndex) ?: return
        pageView.page = pg
        pageView.invalidate()
        for (item in pg.items) if (item is RdItem.Pic) ensureImage(item.name)
        val chChars = chars
        val f = if (chChars > 0) (pg.start.toFloat() / chChars).coerceIn(0f, 1f) else 0f
        renderFooter(f, "${pageIndex + 1}/${pages.size} 页")
        scheduleSave()
    }

    /* ---------------- 翻页 / 字号 ---------------- */

    private fun chapterTitle(): String =
        chapters.optJSONObject(chapter)?.optString("title", "")?.takeIf { it.isNotBlank() }
            ?: "第 ${chapter + 1} 章"

    private fun turnEffect(forward: Boolean) {
        pageView.alpha = 0f
        pageView.translationX = context.dp(T.space.m).toFloat() * if (forward) 1f else -1f
        pageView.animate().alpha(1f).translationX(0f)
            .setDuration(context.motionDuration(T.motion.fast)).start()
    }

    private fun nextPage() {
        if (!canTurn() || pages.isEmpty()) return
        if (pageIndex < pages.size - 1) {
            pageIndex++
            refreshPage()
            turnEffect(true)
            return
        }
        val end = pages.last().end
        if (end < chars) {
            loadChapter(end, false)
            return
        }
        if (chapter < chapters.length() - 1) {
            if (goToChapter(chapter + 1, landAtEnd = false)) turnEffect(true)
        } else {
            Toast.show(this, "已经是最后一页")
        }
    }

    private fun prevPage() {
        if (!canTurn() || pages.isEmpty()) return
        if (pageIndex > 0) {
            pageIndex--
            refreshPage()
            turnEffect(false)
            return
        }
        if (segmentStart > 0) {
            loadChapter(max(0, segmentStart - MAX_CHAPTER), false)
            return
        }
        if (chapter > 0) {
            if (goToChapter(chapter - 1, landAtEnd = true)) turnEffect(false)
        } else {
            Toast.show(this, "已经是第一页")
        }
    }

    private fun cycleFont() {
        val keep = pages.getOrNull(pageIndex)?.start ?: 0
        fontLevel = (fontLevel + 1) % fonts.size
        applyFont()
        clearChapterCache()
        repaginate(keep)
        Toast.show(this, "字号 ${fonts[fontLevel].sizeSp.toInt()}")
    }

    private fun toggleControls() {
        controlsOn = !controlsOn
        topBar.visibility = if (controlsOn) View.VISIBLE else View.INVISIBLE
    }

    /* ---------------- 目录 ---------------- */

    private fun openToc() {
        if (tocOpen) return
        tocOpen = true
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
                pageView.invalidate()
            }
        }, "lilcount-reader-img").start()
    }

    private fun retryImage(name: String) {
        imageCache.remove(name)?.let { if (!it.isRecycled) it.recycle() }
        failedImages.remove(name)
        imageLoading.remove(name)
        ensureImage(name)
        pageView.invalidate()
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
        val pg = pages.getOrNull(pageIndex)
        ReaderProgress.save(store, bookId, ReaderProgress.Pos(
            chapter, pg?.start ?: 0, chars, fontLevel, System.currentTimeMillis()
        ))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (opened && pages.isNotEmpty() && (w != oldw || h != oldh)) {
            val keep = pages.getOrNull(pageIndex)?.start ?: 0
            clearChapterCache()
            repaginate(keep)
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        handler.removeCallbacksAndMessages(null)
        back?.cancel()
        back = null
        for (b in imageCache.values) if (!b.isRecycled) b.recycle()
        imageCache.clear()
        clearChapterCache()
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
