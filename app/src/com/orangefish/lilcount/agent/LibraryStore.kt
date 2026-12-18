package com.orangefish.lilcount.agent

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.orangefish.lilcount.DataStore
import com.orangefish.lilcount.FtsTokenizer
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.ThreadFactory
import org.json.JSONArray
import org.json.JSONObject

/**
 * 书架数据面（spec-s2 §7）：分块 / FTS4 / int8 向量 / 后台建索引。
 *
 * - 分块输入是 `BookStore` 已产出的章文件（`books/<id>/cN.html`），**不重写解析器**；
 *   去标签函数 [plainText] 同时给 `book read` 用，保证字符偏移与索引一致（§7.1）。
 * - `book_fts` 的 tokenize 由 S1 的 `FtsTokenizer` 探测结果决定（建表在 `Migration.ensureBookFts`）。
 * - 向量：int8 量化 + 暴力点积，不引第三方库；`pref.agent.vector` 缺省开，关闭时只做关键词。
 */
internal class LibraryStore(
    private val ctx: Context,
    private val ds: DataStore?,
    private val embedder: (List<String>) -> List<FloatArray>?
) {

    companion object {
        const val CHUNK_SIZE = 800
        const val CHUNK_OVERLAP = 120
        const val MAX_HITS = 8
        const val READ_LIMIT = 8192
        /** 向量 + 原文的硬上限（spec §7.3「体积守卫」） */
        const val VEC_BUDGET_BYTES = 150L * 1024 * 1024

        private val BREAK_CHARS = charArrayOf('。', '！', '？', '\n')
        private val BLOCK_TAGS = setOf(
            "p", "div", "br", "li", "tr", "h1", "h2", "h3", "h4", "h5", "h6",
            "blockquote", "ul", "ol", "dl", "dt", "dd", "figure", "figcaption",
            "table", "thead", "tbody", "td", "th", "caption", "section", "article"
        )
        /** 与 `BookStore.ID_RE` 同口径（那边是包内可见，agent 子包读不到；这里只做只读校验） */
        private val ID_RE = Regex("^b[0-9a-f]{8,24}$")
    }

    data class Chunk(val ord: Int, val start: Int, val end: Int, val text: String)

    private val booksDir = File(ctx.filesDir, "books")
    private val queue = Executors.newSingleThreadExecutor(
        ThreadFactory { r -> Thread(r, "lilcount-book-index").apply { isDaemon = true } }
    )

    /* ---------------- 去标签（book read 与分块共用） ---------------- */

    /**
     * spec §7.1：保留文本节点、丢标签、解 `&amp; &lt; &gt; &quot; &#39; &nbsp;`、
     * 连续空白压成一个空格。块级标签换成 `\n`（段落边界给分块用），行内标签直接丢掉。
     */
    fun plainText(html: String): String {
        val sb = StringBuilder(html.length)
        var i = 0
        val n = html.length
        while (i < n) {
            val c = html[i]
            if (c == '<') {
                val j = html.indexOf('>', i)
                if (j < 0) { i = n; break }
                val name = tagName(html, i, j)
                if (BLOCK_TAGS.contains(name)) sb.append('\n')
                i = j + 1
                continue
            }
            if (c == '&') {
                val semi = html.indexOf(';', i + 1)
                if (semi > i + 1 && semi - i <= 10) {
                    val dec = entity(html.substring(i + 1, semi))
                    if (dec != null) { sb.append(dec); i = semi + 1; continue }
                }
                sb.append(c); i++; continue
            }
            sb.append(c)
            i++
        }
        return collapse(sb.toString())
    }

    private fun tagName(s: String, i: Int, j: Int): String {
        var k = i + 1
        while (k < j && (s[k] == '/' || s[k] == ' ')) k++
        var e = k
        while (e < j && !s[e].isWhitespace() && s[e] != '/' && s[e] != '>') e++
        return s.substring(k, e).lowercase()
    }

    private fun entity(name: String): Char? = when (name.lowercase()) {
        "amp" -> '&'
        "lt" -> '<'
        "gt" -> '>'
        "quot" -> '"'
        "apos", "#39" -> '\''
        "nbsp" -> ' '
        else -> {
            if (name.startsWith("#")) {
                val code = name.substring(1).toIntOrNull()
                if (code != null && code in 1..0xFFFF) code.toChar() else null
            } else null
        }
    }

    /** 连续空白压成一个空格；`\n` 保留（段落边界），连续的 `\n` 与空白一起压成一个 `\n`。 */
    private fun collapse(s: String): String {
        val out = StringBuilder(s.length)
        var pendingNl = false
        var pendingSp = false
        for (c in s) {
            if (c == '\n') { pendingNl = true; continue }
            if (c.isWhitespace()) { pendingSp = true; continue }
            if (out.isNotEmpty()) {
                if (pendingNl) out.append('\n') else if (pendingSp) out.append(' ')
            }
            pendingNl = false
            pendingSp = false
            out.append(c)
        }
        return out.toString()
    }

    /* ---------------- 分块 ---------------- */

    /**
     * 800 字符 / 重叠 120；优先在段落边界（`\n` 或 `。！？`）切，切不动才硬切（spec §7.1）。
     * 返回的 start/end 是该块在整章纯文本里的下标（左闭右开），`book read` 用同一坐标系。
     */
    fun chunk(text: String): List<Chunk> {
        val n = text.length
        if (n == 0) return emptyList()
        val out = ArrayList<Chunk>()
        var pos = 0
        var ord = 0
        while (pos < n) {
            var end = minOf(pos + CHUNK_SIZE, n)
            if (end < n) {
                val lower = pos + CHUNK_SIZE / 2
                val cut = findCut(text, lower, end)
                if (cut > pos) end = cut
            }
            val body = text.substring(pos, end).trim()
            if (body.isNotEmpty()) out.add(Chunk(ord++, pos, end, body))
            if (end >= n) break
            var next = end - CHUNK_OVERLAP
            if (next <= pos) next = pos + 1
            pos = next
        }
        return out
    }

    private fun findCut(text: String, lower: Int, end: Int): Int {
        var i = end - 1
        while (i >= lower) {
            if (BREAK_CHARS.contains(text[i])) return i + 1
            i--
        }
        return -1
    }

    /* ---------------- 书文档 ---------------- */

    private fun bookDir(id: String): File = File(booksDir, id)

    fun doc(id: String): JSONObject? {
        if (!ID_RE.matches(id)) return null
        val f = File(bookDir(id), "book.json")
        if (!f.isFile) return null
        return try { JSONObject(f.readText()) } catch (_: Exception) { null }
    }

    private fun chapterHrefs(doc: JSONObject): List<String> {
        val out = ArrayList<String>()
        val arr = doc.optJSONArray("chapters") ?: return out
        for (i in 0 until arr.length()) {
            val href = arr.optJSONObject(i)?.optString("href") ?: continue
            if (Regex("^c[1-9][0-9]{0,4}$").matches(href)) out.add(href)
        }
        return out
    }

    private fun chapterText(id: String, href: String): String? {
        val f = File(bookDir(id), "$href.html")
        if (!f.isFile) return null
        return try { plainText(f.readText()) } catch (_: Exception) { null }
    }

    /* ---------------- 建索引（后台串行，一次一本） ---------------- */

    fun enqueue(bookId: String) {
        if (!ID_RE.matches(bookId)) return
        ds?.withDb { db ->
            db.execSQL(
                "INSERT OR REPLACE INTO book_index (book_id, state, pct, err, updated_at) VALUES (?,?,?,?,?)",
                arrayOf<Any?>(bookId, "pending", 0, null, System.currentTimeMillis())
            )
        }
        queue.execute { buildWithRetry(bookId) }
    }

    private fun buildWithRetry(bookId: String) {
        try {
            build(bookId)
        } catch (e: Exception) {
            try {
                build(bookId)
            } catch (e2: Exception) {
                markState(bookId, "failed", 0, e2.message ?: e2.toString())
            }
        }
    }

    private fun build(bookId: String) {
        val d = doc(bookId)
        if (d == null) {
            markState(bookId, "failed", 0, "book.json 不存在")
            return
        }
        markState(bookId, "running", 0, null)
        val hrefs = chapterHrefs(d)
        val all = ArrayList<Pair<Int, Chunk>>()
        for ((idx, href) in hrefs.withIndex()) {
            val text = chapterText(bookId, href) ?: continue
            for (c in chunk(text)) all.add((idx + 1) to c)
            val pct = if (hrefs.isEmpty()) 100 else (idx + 1) * 100 / hrefs.size
            markState(bookId, "running", minOf(pct, 95), null)
        }
        /* 原文 + FTS 同一事务替换：先清旧行再写（spec §7.1「删除书时同事务删」的另一半） */
        val ok = ds?.withDb { db ->
            db.beginTransactionNonExclusive()
            try {
                dropBookRows(db, bookId)
                for ((chapter, c) in all) {
                    db.execSQL(
                        "INSERT INTO book_chunk (book_id, chapter, ord, text) VALUES (?,?,?,?)",
                        arrayOf<Any?>(bookId, chapter, c.ord, c.text)
                    )
                    val chunkId = lastInsertRowId(db)
                    db.execSQL(
                        "INSERT INTO book_fts (chunk_id, text) VALUES (?,?)",
                        arrayOf<Any?>(chunkId.toString(), FtsTokenizer.prepareText(c.text))
                    )
                }
                db.setTransactionSuccessful()
                true
            } finally {
                db.endTransaction()
            }
        } ?: return
        if (ok != true) return
        buildVectors(bookId)
        markState(bookId, "done", 100, null)
    }

    /** 向量（spec §7.3）：`pref.agent.embedBatch`（默认 32）一批，成功即提交；embedder 失败即降级停止并保留已写批次。 */
    private fun buildVectors(bookId: String) {
        val db0 = ds?.withDb { it } ?: return
        if (!prefBool(db0, "agent.vector", true)) return
        val batchSize = prefInt(db0, "agent.embedBatch", 32).coerceIn(1, 128)
        val rows = ArrayList<Pair<Long, String>>()
        db0.rawQuery(
            "SELECT id, text FROM book_chunk WHERE book_id=? ORDER BY chapter, ord", arrayOf(bookId)
        ).use { c ->
            while (c.moveToNext()) rows.add(c.getLong(0) to c.getString(1))
        }
        if (rows.isEmpty()) return
        var i = 0
        while (i < rows.size) {
            val batch = rows.subList(i, minOf(i + batchSize, rows.size))
            val vecs = try { embedder(batch.map { it.second }) } catch (_: Exception) { null }
            if (vecs == null || vecs.size != batch.size) return
            val written = ds.withDb { db ->
                db.beginTransactionNonExclusive()
                try {
                    if (!hasBudget(db, vecs)) {
                        throw IllegalStateException("向量体积超过 150 MB，请关向量或删书")
                    }
                    for (k in batch.indices) {
                        val q = Quant.q(vecs[k])
                        db.execSQL(
                            "INSERT OR REPLACE INTO book_vec (chunk_id, q, dim, scale, updated_at) VALUES (?,?,?,?,?)",
                            arrayOf<Any?>(batch[k].first, q.bytes, q.dim, q.scale, System.currentTimeMillis())
                        )
                    }
                    db.setTransactionSuccessful()
                    true
                } finally {
                    db.endTransaction()
                }
            }
            if (written != true) throw IllegalStateException("数据层未就绪")
            i += batchSize
        }
    }

    /** 体积守卫：已写 `length(q)` + 原文 `length(text)`（FTS 索引随原文规模增长）合计不得超 150 MB。 */
    private fun hasBudget(db: SQLiteDatabase, incoming: List<FloatArray>): Boolean {
        var used = 0L
        db.rawQuery("SELECT IFNULL(SUM(length(q)),0) FROM book_vec", null).use {
            if (it.moveToFirst()) used += it.getLong(0)
        }
        db.rawQuery("SELECT IFNULL(SUM(length(text)),0) FROM book_chunk", null).use {
            if (it.moveToFirst()) used += it.getLong(0)
        }
        for (v in incoming) used += v.size
        return used <= VEC_BUDGET_BYTES
    }

    fun dropBookRows(db: SQLiteDatabase, bookId: String) {
        db.execSQL(
            "DELETE FROM book_fts WHERE chunk_id IN (SELECT id FROM book_chunk WHERE book_id=?)",
            arrayOf<Any?>(bookId)
        )
        db.execSQL(
            "DELETE FROM book_vec WHERE chunk_id IN (SELECT id FROM book_chunk WHERE book_id=?)",
            arrayOf<Any?>(bookId)
        )
        db.execSQL("DELETE FROM book_chunk WHERE book_id=?", arrayOf<Any?>(bookId))
        db.execSQL("DELETE FROM book_index WHERE book_id=?", arrayOf<Any?>(bookId))
    }

    private fun lastInsertRowId(db: SQLiteDatabase): Long =
        db.rawQuery("SELECT last_insert_rowid()", null).use { if (it.moveToFirst()) it.getLong(0) else 0L }

    private fun markState(bookId: String, state: String, pct: Int, err: String?) {
        ds?.withDb { db ->
            db.execSQL(
                "INSERT OR REPLACE INTO book_index (book_id, state, pct, err, updated_at) VALUES (?,?,?,?,?)",
                arrayOf<Any?>(bookId, state, pct, err, System.currentTimeMillis())
            )
        }
    }

    fun statusJson(): String {
        val db = ds?.withDb { it } ?: return JSONObject().put("books", JSONArray()).toString()
        val arr = JSONArray()
        db.rawQuery(
            "SELECT book_id, state, pct, err FROM book_index ORDER BY book_id", null
        ).use { c ->
            while (c.moveToNext()) {
                arr.put(
                    JSONObject()
                        .put("book", c.getString(0))
                        .put("state", c.getString(1))
                        .put("pct", c.getInt(2))
                        .put("err", if (c.isNull(3)) JSONObject.NULL else c.getString(3))
                )
            }
        }
        return JSONObject().put("books", arr).toString()
    }

    /* ---------------- 检索 ---------------- */

    /** spec §6 `book search "<词>" [--semantic|--keyword]`：≤ 8 条，默认混合，关键词优先占位、向量补足，向量不可用降级。 */
    fun search(query: String, semantic: Boolean): String {
        val db = ds?.withDb { it } ?: return agentError("E_DENY", "数据层未就绪（local 模式或迁移未完成）")
        val q = query.trim()
        if (q.isEmpty()) return JSONObject().put("hits", JSONArray()).put("n", 0).put("vec", "off").toString()

        val tokenizer = FtsTokenizer.current(db)
        val match = if (tokenizer == "icu") q else FtsTokenizer.bigramQuery(q)
        val terms = q.split(' ', '\t', '\n', '\r').filter { it.isNotEmpty() }
        val hits = LinkedHashMap<Long, JSONObject>()
        if (match.isNotEmpty()) {
            db.rawQuery(
                "SELECT c.id, c.book_id, c.chapter, c.ord, c.text " +
                    "FROM book_fts JOIN book_chunk c ON c.id = book_fts.chunk_id " +
                    "WHERE book_fts MATCH ? " +
                    "AND c.book_id IN (SELECT book_id FROM book_index WHERE state='done') " +
                    "ORDER BY c.book_id, c.chapter, c.ord LIMIT $MAX_HITS",
                arrayOf(match)
            ).use { c ->
                while (c.moveToNext()) {
                    hits[c.getLong(0)] = hitJson(
                        c.getString(1), c.getInt(2), c.getLong(0), snippet(c.getString(4), terms), null
                    )
                }
            }
        }

        var vecState = "off"
        if (semantic && prefBool(db, "agent.vector", true)) {
            val queryVec = try { embedder(listOf(q))?.firstOrNull() } catch (_: Exception) { null }
            if (queryVec != null) {
                val qq = Quant.q(queryVec)
                val hasVec = db.rawQuery(
                    "SELECT 1 FROM book_vec v JOIN book_chunk c ON c.id = v.chunk_id " +
                        "WHERE v.dim = ? " +
                        "AND c.book_id IN (SELECT book_id FROM book_index WHERE state='done') LIMIT 1",
                    arrayOf(qq.dim.toString())
                ).use { it.moveToFirst() }
                if (hasVec) {
                    vecState = "on"
                    if (hits.size < MAX_HITS) {
                        val scored = ArrayList<Triple<Long, Double, Long>>()   // chunkId, score, bookIdHash
                        db.rawQuery(
                            "SELECT v.chunk_id, v.q, v.scale, c.book_id, c.chapter, c.text FROM book_vec v " +
                                "JOIN book_chunk c ON c.id = v.chunk_id " +
                                "WHERE v.dim = ? " +
                                "AND c.book_id IN (SELECT book_id FROM book_index WHERE state='done')",
                            arrayOf(qq.dim.toString())
                        ).use { c ->
                            while (c.moveToNext()) {
                                val score = Quant.dot(qq, c.getBlob(1), c.getDouble(2))
                                scored.add(Triple(c.getLong(0), score, c.getLong(0)))
                            }
                        }
                        scored.sortByDescending { it.second }
                        for (s in scored) {
                            if (hits.size >= MAX_HITS) break
                            if (hits.containsKey(s.first)) continue
                            val row = db.rawQuery(
                                "SELECT book_id, chapter, text FROM book_chunk WHERE id=?", arrayOf(s.first.toString())
                            ).use { c -> if (c.moveToFirst()) Triple(c.getString(0), c.getInt(1), c.getString(2)) else null }
                                ?: continue
                            hits[s.first] = hitJson(row.first, row.second, s.first, snippet(row.third, terms), s.second)
                        }
                    }
                }
            }
        }

        val arr = JSONArray()
        for (v in hits.values) arr.put(v)
        val out = JSONObject().put("hits", arr).put("n", arr.length()).put("vec", vecState)
        val indexing = countIndexing(db)
        if (indexing > 0) out.put("indexing", indexing)
        return out.toString()
    }

    private fun countIndexing(db: SQLiteDatabase): Int =
        db.rawQuery("SELECT COUNT(*) FROM book_index WHERE state<>'done'", null).use {
            if (it.moveToFirst()) it.getInt(0) else 0
        }

    private fun hitJson(bookId: String, chapter: Int, chunkId: Long, snippet: String, score: Double?): JSONObject {
        val title = doc(bookId)?.optString("title").orEmpty()
        val o = JSONObject()
            .put("book", bookId)
            .put("title", title)
            .put("chapter", chapter)
            .put("chunk", chunkId)
            .put("snippet", snippet)
        if (score == null) o.put("score", JSONObject.NULL) else o.put("score", score)
        return o
    }

    /**
     * 片段（spec §7.2 / §16 第 10 条要求 `snippet` 含 `⟦持仓⟧`）：
     * 不直接用 FTS4 的 `snippet()`——`book_fts.text` 存的是 `FtsTokenizer.prepareText` 预切结果，
     * bigram 下会输出 `⟦持⟧⟦仓⟧` 与二元组序列，而不是原文。这里改用 `book_chunk.text` 原文切窗口，
     * 再把查询词原文标上 `⟦ ⟧`；命中词找不到时退回块首，不编造句子。
     */
    fun snippet(text: String, terms: List<String>, width: Int = 60): String {
        if (text.isEmpty()) return ""
        val usable = terms.filter { it.isNotEmpty() }.sortedByDescending { it.length }
        var hitAt = -1
        var hitTerm = ""
        for (t in usable) {
            val i = text.indexOf(t, ignoreCase = true)
            if (i >= 0 && (hitAt < 0 || i < hitAt)) { hitAt = i; hitTerm = t }
        }
        if (hitAt < 0) {
            val head = text.take(width)
            return if (text.length > width) head + "…" else head
        }
        val from = maxOf(0, hitAt - 12)
        val to = minOf(text.length, from + width)
        val body = text.substring(from, to)
        val marked = StringBuilder(body.length + 8)
        var i = 0
        while (i < body.length) {
            var matched = ""
            for (t in usable) {
                if (t.isNotEmpty() && body.regionMatches(i, t, 0, t.length, ignoreCase = true)) {
                    matched = t; break
                }
            }
            if (matched.isEmpty()) { marked.append(body[i]); i++ }
            else { marked.append('⟦').append(body, i, i + matched.length).append('⟧'); i += matched.length }
        }
        val prefix = if (from > 0) "…" else ""
        val suffix = if (to < text.length) "…" else ""
        return prefix + marked + suffix
    }

    /** spec §6 `book read <书id> <章> <起-止>`：章 1-based，起止是章内纯文本字符偏移（1-based 闭区间）。 */
    fun read(bookId: String, chapter: Int, start: Int, end: Int): String {
        val d = doc(bookId) ?: return agentError("E_NOTFOUND", "书 $bookId 不存在")
        val hrefs = chapterHrefs(d)
        if (chapter < 1 || chapter > hrefs.size) {
            return agentError("E_NOTFOUND", "第 $chapter 章不存在（共 ${hrefs.size} 章）")
        }
        val text = chapterText(bookId, hrefs[chapter - 1])
            ?: return agentError("E_NOTFOUND", "第 $chapter 章正文缺失")
        val len = text.length
        val s = start.coerceIn(1, maxOf(1, len))
        val e = end.coerceIn(s, maxOf(s, len))
        var body = if (len == 0) "" else text.substring(s - 1, e)
        if (body.toByteArray(Charsets.UTF_8).size > READ_LIMIT) {
            body = body.substring(0, minOf(body.length, READ_LIMIT / 3))
        }
        return JSONObject()
            .put("book", bookId)
            .put("chapter", chapter)
            .put("start", s)
            .put("end", e)
            .put("text", body)
            .toString()
    }
}

/** int8 量化（spec §7.3）：`scale = max|v| / 127`（全零时 1），`q[i] = clamp(round(v[i]/scale), -127, 127)`。 */
internal object Quant {
    data class Packed(val bytes: ByteArray, val dim: Int, val scale: Double)

    fun q(v: FloatArray): Packed {
        var max = 0.0
        for (x in v) {
            val a = Math.abs(x.toDouble())
            if (a > max) max = a
        }
        val scale = if (max == 0.0) 1.0 else max / 127.0
        val out = ByteArray(v.size)
        for (i in v.indices) {
            var r = Math.round(v[i] / scale)
            if (r > 127) r = 127
            if (r < -127) r = -127
            out[i] = r.toByte()
        }
        return Packed(out, v.size, scale)
    }

    /** 反量化（单测用：往返误差必须 ≤ scale）。 */
    fun dequant(p: Packed): DoubleArray = DoubleArray(p.bytes.size) { p.bytes[it] * p.scale }

    /** int8×int8 累加为整数，再乘两个 scale。 */
    fun dot(a: Packed, b: ByteArray, bScale: Double): Double {
        val n = minOf(a.bytes.size, b.size)
        var acc = 0L
        for (i in 0 until n) acc += a.bytes[i].toLong() * b[i].toLong()
        return acc * a.scale * bScale
    }
}
