package com.orangefish.lilcount.ui.pages
import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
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
/** 书架（sidebar §4）：列表 / 导入 / 长按多选删除（走 `book_delete` 确认卡）/ 章节预览。 */
class BookshelfPage(context: Context, deps: SidebarDeps) : SidebarPage(context, deps, "书架") {
    private val selected = LinkedHashSet<String>()
    private val titles = HashMap<String, String>()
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
        showContent()
        paintSelection()
        paintList(valid)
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
                for (id in selected.toList()) deps.onRequestBookDelete(id, titles[id] ?: "")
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
            val pct = progressOf(id, chapters)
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
            val cover = TextView(c).apply {
                text = title.take(1)
                applyFont(T.font.title, T.color.ink2)
                gravity = Gravity.CENTER
                setBackground(rounded(c.color(T.color.surface2), c.dp(T.radius.chip).toFloat()))
            }
            row.addView(cover, LinearLayout.LayoutParams(c.dp(T.size.touch + T.space.m), c.dp(T.size.touch + T.space.m))
                .apply { marginEnd = c.dp(T.space.m) })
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
    /** 书架进度：新的 book_progress 表（章节 + 章内字符偏移），公式与 0.40 阅读器一致。 */
    private fun progressOf(id: String, chapters: JSONArray): Int {
        val row = try {
            deps.store?.withDb { db ->
                db.rawQuery("SELECT chapter, off, chars FROM book_progress WHERE book_id=?", arrayOf(id)).use { c ->
                    if (c.moveToFirst()) intArrayOf(c.getInt(0), c.getInt(1), c.getInt(2)) else null
                }
            }
        } catch (_: Throwable) {
            null
        } ?: return 0
        val n = chapters.length()
        if (n <= 0) return 0
        val ch = row[0].coerceIn(0, n - 1)
        var chars = chapters.optJSONObject(ch)?.optInt("chars", 0) ?: 0
        if (chars <= 0) chars = row[2]
        val f = if (chars > 0) (row[1].toFloat() / chars).coerceIn(0f, 1f) else 0f
        return Math.round((ch + f) / n * 100).coerceIn(0, 100)
    }
    private fun openDetail(doc: JSONObject) {
        val id = doc.optString("id")
        val chapters = doc.optJSONArray("chapters") ?: JSONArray()
        val body = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        body.addView(tv("${chapters.length()} 章 · ${doc.optString("author", "")}",
            T.font.caption, T.color.ink3))
        if (progressOf(id, chapters) > 0) {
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
                    val json = try {
                        JSONObject(deps.readChapter(id, href, 0, 1200))
                    } catch (_: Throwable) {
                        null
                    }
                    preview.text = json?.optString("text", "")?.takeIf { it.isNotBlank() } ?: "这一章读不出来"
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
