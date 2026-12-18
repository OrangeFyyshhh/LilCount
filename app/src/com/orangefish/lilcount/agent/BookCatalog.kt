package com.orangefish.lilcount.agent

import android.content.Context
import com.orangefish.lilcount.DataStore
import java.io.File
import org.json.JSONObject

/** `@书名` 书目录、提及解析与限书检索片段（spec ascii-core §4.4）。 */
object BookCatalog {
    data class Ref(val id: String, val title: String, val chapters: Int = 0)
    data class Citation(val bookId: String, val title: String, val chapter: Int, val snippet: String)
    private val ID_RE = Regex("^b[0-9a-f]{8,24}$")
    private class Hit(val bookId: String, val chapter: Int, val ord: Int, val text: String)

    fun list(ctx: Context): List<Ref> {
        val kids = File(ctx.filesDir, "books").listFiles() ?: return emptyList()
        val out = ArrayList<Ref>()
        for (d in kids.sortedBy { it.name }) {
            if (!d.isDirectory || !ID_RE.matches(d.name)) continue
            val f = File(d, "book.json")
            if (!f.isFile) continue
            val doc = try { JSONObject(f.readText()) } catch (_: Exception) { continue }
            val title = doc.optString("title", "").trim().ifEmpty { d.name }
            out.add(Ref(d.name, title, doc.optJSONArray("chapters")?.length() ?: 0))
        }
        return out
    }

    private fun titles(books: List<Ref>): List<String> =
        books.map { it.title.trim() }.filter { it.isNotEmpty() }.distinct().sortedByDescending { it.length }

    /** "@" 后最长书名匹配；重名书全部返回；未命中的 "@" 留在原文。 */
    fun mentions(text: String, books: List<Ref>): List<Ref> {
        val ts = titles(books)
        val out = LinkedHashMap<String, Ref>()
        var i = 0
        while (i < text.length) {
            val hit = if (text[i] == '@') ts.firstOrNull { text.startsWith(it, i + 1) } else null
            if (hit != null) {
                for (b in books) if (b.title.trim() == hit) out.putIfAbsent(b.id, b)
                i += 1 + hit.length
            } else i++
        }
        return out.values.toList()
    }

    /** 去掉命中的 "@书名" 片段，压缩空白；未命中的原样保留。 */
    fun stripMentions(text: String, books: List<Ref>): String {
        val ts = titles(books)
        val sb = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val hit = if (text[i] == '@') ts.firstOrNull { text.startsWith(it, i + 1) } else null
            if (hit != null) i += 1 + hit.length
            else sb.append(text[i++])
        }
        return sb.toString().replace(Regex("\\s+"), " ").trim()
    }

    fun filter(query: String, books: List<Ref>): List<Ref> {
        val q = query.trim().lowercase()
        return books.filter { q.isEmpty() || it.title.lowercase().contains(q) || it.id.lowercase().contains(q) }.take(20)
    }

    internal fun snippets(ctx: Context, ds: DataStore?, bookIds: List<String>, query: String, limit: Int): List<Citation> {
        val max = limit.coerceIn(0, 4)
        val ids = bookIds.filter { ID_RE.matches(it) }.distinct()
        val terms = query.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (max == 0 || ids.isEmpty() || terms.isEmpty()) return emptyList()
        val titles = list(ctx).associate { it.id to it.title }
        val marks = ids.joinToString(",") { "?" }
        val found = LinkedHashMap<Long, Hit>()
        ds?.withDb { db ->
            for (term in terms) {
                val like = "%" + term.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"
                db.rawQuery(
                    "SELECT id, book_id, chapter, ord, text FROM book_chunk " +
                        "WHERE book_id IN ($marks) AND text LIKE ? ESCAPE '\\' ORDER BY chapter, ord",
                    (ids + like).toTypedArray()
                ).use { c ->
                    while (c.moveToNext()) {
                        val id = c.getLong(0)
                        if (!found.containsKey(id)) {
                            found[id] = Hit(c.getString(1), c.getInt(2), c.getInt(3), c.getString(4))
                        }
                    }
                }
            }
        }
        return found.values.sortedWith(compareBy({ it.chapter }, { it.ord }, { it.bookId })).take(max)
            .map { Citation(it.bookId, titles[it.bookId] ?: it.bookId, it.chapter, snippet(it.text, terms)) }
    }

    private fun snippet(text: String, terms: List<String>, max: Int = 160): String {
        var hit = -1
        for (t in terms) {
            val i = text.indexOf(t, ignoreCase = true)
            if (i >= 0 && (hit < 0 || i < hit)) hit = i
        }
        if (hit < 0) hit = 0
        val from = maxOf(0, hit - 40)
        return text.substring(from, minOf(text.length, from + max)).trim().take(max)
    }
}
