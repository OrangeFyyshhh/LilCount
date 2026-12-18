package com.orangefish.lilcount.ui.pages
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.text.Html
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.orangefish.lilcount.ui.BottomSheet
import com.orangefish.lilcount.ui.T
import com.orangefish.lilcount.ui.UiFlags
import com.orangefish.lilcount.ui.applyFont
import com.orangefish.lilcount.ui.color
import com.orangefish.lilcount.ui.dp
import com.orangefish.lilcount.ui.hairline
import com.orangefish.lilcount.ui.rounded
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Calendar
/** 书架（sidebar §4）：列表 / 导入 / 长按多选删除（走 `book_delete` 确认卡）/ 章节预览。 */
class BookshelfPage(context: Context, deps: SidebarDeps) : SidebarPage(context, deps, "书架") {
    private val selected = LinkedHashSet<String>()
    private val titles = HashMap<String, String>()
    private val pump = DeletePump(2)
    private var progress: Map<String, ShelfProgress> = emptyMap()
    private var books: JSONArray = JSONArray()
    private lateinit var selectionBar: LinearLayout
    private lateinit var listHost: LinearLayout
    private var sheet: BottomSheet? = null
    override fun topBarAction(): View? =
        tv("导入", T.font.body, T.color.accent).apply {
            val p = c.dp(T.space.m)
            setPadding(p, p, p, p)
            minimumHeight = c.dp(T.size.touch)
            gravity = Gravity.CENTER
            contentDescription = "导入书籍"
            setOnClickListener { deps.onPickBook() }
        }
    override fun load() {
        content.removeAllViews()
        selectionBar = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            setPadding(0, c.dp(T.space.s), 0, c.dp(T.space.s))
        }
        content.addView(selectionBar, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        listHost = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        content.addView(listHost, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        val raw = deps.listBooks()
        books = try {
            JSONArray(raw)
        } catch (_: Throwable) {
            showError("书架读不出来，退出重进试试") { load() }
            return
        }
        titles.clear()
        val valid = ArrayList<JSONObject>()
        for (i in 0 until books.length()) {
            val o = books.optJSONObject(i) ?: continue
            val id = o.optString("id", "")
            if (id.isEmpty()) continue
            titles[id] = o.optString("title", "未命名")
            valid.add(o)
        }
        if (valid.isEmpty()) {
            showEmpty("书架还是空的", "选一个 TXT 或 EPUB，只留在这台手机上", "导入") { deps.onPickBook() }
            return
        }
        progress = loadProgress()
        showContent()
        paintSelection()
        paintList(ShelfLogic.sortBooks(valid, progress))
        pump.drain({ pendingCount() }, { id, title -> deps.onRequestBookDelete(id, title) })
    }
    private fun loadProgress(): Map<String, ShelfProgress> = try {
        deps.store?.withDb { db ->
            val map = HashMap<String, ShelfProgress>()
            db.rawQuery("SELECT book_id, chapter, off, chars, at FROM book_progress", null).use { c ->
                while (c.moveToNext()) {
                    map[c.getString(0)] = ShelfProgress(c.getInt(1), c.getInt(2), c.getInt(3), c.getLong(4))
                }
            }
            map
        } ?: emptyMap()
    } catch (_: Throwable) {
        emptyMap()
    }
    private fun pendingCount(): Int = try {
        val o = JSONObject(deps.pendingCards())
        if (o.has("n") && !o.isNull("n")) o.optInt("n", 0) else (o.optJSONArray("cards")?.length() ?: 0)
    } catch (_: Throwable) {
        0
    }
    private fun paintSelection() {
        selectionBar.removeAllViews()
        if (selected.isEmpty()) {
            selectionBar.visibility = View.GONE
            return
        }
        selectionBar.visibility = View.VISIBLE
        selectionBar.addView(tv("已选 ${selected.size} 本", T.font.body, T.color.ink),
            LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        selectionBar.addView(tv("取消", T.font.caption, T.color.ink2).apply {
            val p = c.dp(T.space.m)
            setPadding(p, p, p, p)
            setOnClickListener {
                selected.clear()
                load()
            }
        })
        selectionBar.addView(tv("删除", T.font.caption, T.color.danger).apply {
            val p = c.dp(T.space.m)
            setPadding(p, p, p, p)
            contentDescription = "删除所选"
            setOnClickListener {
                pump.enqueue(selected.map { it to (titles[it] ?: "") })
                selected.clear()
                load()
            }
        })
    }
    private fun paintList(valid: List<JSONObject>) {
        listHost.removeAllViews()
        for (o in valid) {
            val id = o.optString("id")
            val title = o.optString("title", "未命名")
            val author = o.optString("author", "")
            val chapters = o.optJSONArray("chapters") ?: JSONArray()
            var total = 0
            for (i in 0 until chapters.length()) total += chapters.optJSONObject(i)?.optInt("chars", 0) ?: 0
            val pct = ShelfLogic.pct(chapters, progress[id])
            val row = LinearLayout(c).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = c.dp(T.size.row + T.space.l)
                setPadding(0, c.dp(T.space.s), 0, c.dp(T.space.s))
                isClickable = true
                isLongClickable = true
                contentDescription = title
                setOnClickListener {
                    if (selected.isNotEmpty()) {
                        toggle(id)
                    } else openDetail(o)
                }
                setOnLongClickListener {
                    toggle(id)
                    true
                }
            }
            val coverSize = c.dp(T.size.touch + T.space.m)
            val cover = FrameLayout(c).apply {
                setBackground(rounded(c.color(T.color.surface2), c.dp(T.radius.chip).toFloat()))
                clipToOutline = true
            }
            cover.addView(TextView(c).apply {
                text = title.take(1)
                applyFont(T.font.title, T.color.ink2)
                gravity = Gravity.CENTER
            }, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            val coverImg = ImageView(c).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                visibility = View.GONE
                contentDescription = null
            }
            cover.addView(coverImg, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            row.addView(cover, LinearLayout.LayoutParams(coverSize, coverSize)
                .apply { marginEnd = c.dp(T.space.m) })
            if (ShelfLogic.hasCover(o)) {
                ShelfLogic.coverFile(c.filesDir, id)?.let { f ->
                    ShelfCovers.load(id, f) { bmp ->
                        if (bmp != null) {
                            coverImg.setImageBitmap(bmp)
                            coverImg.visibility = View.VISIBLE
                        }
                    }
                }
            }
            val col = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
            col.addView(tv(title, T.font.body, T.color.ink).apply {
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
            val sub = if (author.isBlank()) "${chapters.length()} 章 · ${if (pct > 0) "$pct%" else "未读"}"
            else "$author · ${if (pct > 0) "$pct%" else "未读"}"
            col.addView(tv(sub, T.font.caption, T.color.ink3).apply {
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
            row.addView(col, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            val at = ShelfLogic.atOf(progress[id])
            if (at > 0) {
                row.addView(tv(ShelfLogic.dayLabel(at, System.currentTimeMillis()), T.font.micro, T.color.ink3).apply {
                    setPadding(c.dp(T.space.s), 0, c.dp(T.space.s), 0)
                })
            }
            if (selected.isNotEmpty()) {
                row.addView(tv(if (selected.contains(id)) "✓" else "○", T.font.body,
                    if (selected.contains(id)) T.color.accent else T.color.ink3))
            }
            listHost.addView(row)
            listHost.addView(View(c).apply { setBackgroundColor(c.color(T.color.sep)) },
                LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, c.hairline()))
        }
    }
    private fun toggle(id: String) {
        if (!selected.add(id)) selected.remove(id)
        paintSelection()
        load()
    }
    private fun openDetail(doc: JSONObject) {
        val id = doc.optString("id")
        val chapters = doc.optJSONArray("chapters") ?: JSONArray()
        val body = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        body.addView(tv("${chapters.length()} 章 · ${doc.optString("author", "")}",
            T.font.caption, T.color.ink3))
        if (ShelfLogic.pct(chapters, progress[id]) > 0) {
            body.addView(tv("继续阅读", T.font.body, T.color.accent).apply {
                minimumHeight = c.dp(T.size.touch)
                gravity = Gravity.CENTER_VERTICAL
                contentDescription = "继续阅读"
                setOnClickListener {
                    sheet?.dismiss()
                    deps.onOpenReader(id, -1)
                }
            })
        }
        val preview = TextView(c).apply {
            applyFont(T.font.caption, T.color.ink2)
            setPadding(0, c.dp(T.space.m), 0, 0)
            setLineSpacing(0f, 1.35f)
        }
        body.addView(preview, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        for (i in 0 until minOf(chapters.length(), 30)) {
            val ch = chapters.optJSONObject(i) ?: continue
            val href = ch.optString("href", "")
            val row = tv((i + 1).toString() + ". " + ch.optString("title", "第 ${i + 1} 章"),
                T.font.body, T.color.ink).apply {
                minimumHeight = c.dp(T.size.touch)
                gravity = Gravity.CENTER_VERTICAL
                isClickable = true
                setOnClickListener {
                    if (UiFlags.reader(c)) {
                        sheet?.dismiss()
                        deps.onOpenReader(id, i)
                        return@setOnClickListener
                    }
                    val html = try {
                        val json = JSONObject(deps.readChapter(id, href, 0, 1200))
                        if (json.isNull("text")) "" else json.optString("text", "")
                    } catch (_: Throwable) {
                        ""
                    }
                    preview.text = if (html.isNotBlank()) ShelfLogic.preview(html) else "这一章读不出来"
                }
            }
            body.addView(row)
        }
        sheet?.dismiss(immediate = true)
        sheet = BottomSheet(this, doc.optString("title", "书籍"), body) { sheet = null }
        sheet?.show()
    }
    override fun onBackFromSheet(): Boolean {
        val s = sheet
        if (s != null && s.isOpen) {
            s.dismiss()
            return true
        }
        return false
    }
}

internal data class ShelfProgress(val chapter: Int, val off: Int, val chars: Int, val at: Long)

internal object ShelfLogic {
    fun atOf(p: ShelfProgress?): Long = if (p != null && p.at > 0) p.at else -1L
    fun sortBooks(books: List<JSONObject>, progress: Map<String, ShelfProgress>): List<JSONObject> =
        books.withIndex().sortedWith(compareByDescending<IndexedValue<JSONObject>> {
            atOf(progress[it.value.optString("id")])
        }.thenBy { it.index }).map { it.value }
    fun pct(chapters: JSONArray, p: ShelfProgress?): Int {
        if (p == null) return 0
        val n = chapters.length()
        if (n <= 0) return 0
        val ch = p.chapter.coerceIn(0, n - 1)
        var chars = chapters.optJSONObject(ch)?.optInt("chars", 0) ?: 0
        if (chars <= 0) chars = p.chars
        val f = if (chars > 0) (p.off.toFloat() / chars).coerceIn(0f, 1f) else 0f
        return Math.round((ch + f) / n * 100).coerceIn(0, 100)
    }
    fun hasCover(doc: JSONObject): Boolean = !doc.isNull("cover") && doc.optString("cover", "").isNotEmpty()
    fun coverFile(filesDir: File, id: String): File? {
        if (!Regex("^b[0-9a-f]{8,24}$").matches(id)) return null
        val f = File(filesDir, "books/$id/res/cover")
        return if (f.isFile) f else null
    }
    fun dayLabel(at: Long, now: Long): String {
        fun midnight(ts: Long): Long {
            val cal = Calendar.getInstance()
            cal.timeInMillis = ts
            cal.set(Calendar.HOUR_OF_DAY, 0); cal.set(Calendar.MINUTE, 0)
            cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
            return cal.timeInMillis
        }
        val diff = Math.round((midnight(now) - midnight(at)) / 86400000.0)
        return when (diff) {
            0L -> "今天"
            1L -> "昨天"
            else -> {
                val cal = Calendar.getInstance().apply { timeInMillis = at }
                "${cal.get(Calendar.MONTH) + 1}月${cal.get(Calendar.DAY_OF_MONTH)}日"
            }
        }
    }
    fun preview(html: String): CharSequence = Html.fromHtml(html, Html.FROM_HTML_MODE_LEGACY)
}

internal class DeletePump(private val cap: Int = 2) {
    private val queue = ArrayDeque<Pair<String, String>>()
    private var draining = false
    fun pending(): Int = queue.size
    fun enqueue(items: List<Pair<String, String>>) { queue.addAll(items) }
    fun drain(pendingCount: () -> Int, request: (String, String) -> Unit) {
        if (draining) return
        draining = true
        try {
            while (queue.isNotEmpty() && pendingCount() < cap) {
                val before = pendingCount()
                val head = queue.first()
                request(head.first, head.second)
                if (pendingCount() <= before) return
                queue.removeFirst()
            }
        } finally {
            draining = false
        }
    }
}

internal object ShelfCovers {
    private const val MAX = 24
    private val cache = object : LinkedHashMap<String, Bitmap>(MAX, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap>?) = size > MAX
    }
    private val failed = HashSet<String>()
    private val waiting = HashMap<String, MutableList<(Bitmap?) -> Unit>>()
    private val main = Handler(Looper.getMainLooper())

    fun load(id: String, file: File?, onResult: (Bitmap?) -> Unit) {
        if (file == null || !file.isFile) { onResult(null); return }
        var start = false
        var immediate = false
        var hit: Bitmap? = null
        synchronized(this) {
            val bmp = cache[id]
            when {
                bmp != null -> { hit = bmp; immediate = true }
                failed.contains(id) -> { immediate = true }
                else -> {
                    val list = waiting.getOrPut(id) { ArrayList() }
                    list.add(onResult)
                    if (list.size == 1) start = true
                }
            }
        }
        if (immediate) { onResult(hit); return }
        if (!start) return
        Thread({
            val bmp = decode(file)
            synchronized(this) { if (bmp != null) cache[id] = bmp else failed.add(id) }
            main.post {
                val cbs = synchronized(this) { waiting.remove(id) ?: emptyList() }
                for (cb in cbs) cb(bmp)
            }
        }, "shelf-cover").apply { isDaemon = true; start() }
    }

    private fun decode(file: File): Bitmap? = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        val long = maxOf(bounds.outWidth, bounds.outHeight)
        var sample = 1
        while (long / (sample * 2) >= 240) sample *= 2
        BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
    } catch (_: Throwable) {
        null
    }

    fun clear() {
        synchronized(this) { cache.clear(); failed.clear(); waiting.clear() }
    }
}
