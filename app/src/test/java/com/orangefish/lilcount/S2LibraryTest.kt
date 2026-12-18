package com.orangefish.lilcount

import com.orangefish.lilcount.agent.LibraryStore
import com.orangefish.lilcount.agent.Quant
import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 知识库（spec-s2 §7 / §16 第 10–11、23 条）：分块 800/120 + 段落优先、去标签与 `book read` 同函数、
 * FTS 关键词命中带 `⟦…⟧`、`--semantic` 关闭时 `E_NOVEC`、向量按 `chunk_id` 去重合并、
 * int8 往返误差 ≤ scale、维度不符降级、只搜 `state='done'`。
 */
class S2LibraryTest : S2ServicesTestBase() {

    private val BOOK_ID = "b0123456789abcdef"

    /** 简单词袋 embedding（维度 8，不联外网）：只够验证合并与量化。 */
    override fun embedder(): (List<String>) -> List<FloatArray>? = { texts ->
        texts.map { t ->
            FloatArray(8) { i ->
                when (i) {
                    0 -> if (t.contains("持仓")) 0.9f else -0.2f
                    1 -> if (t.contains("成本")) 0.8f else -0.1f
                    2 -> if (t.contains("基金")) 0.7f else -0.3f
                    else -> i * 0.01f - 0.05f
                }
            }
        }
    }

    private fun writeBook(chapterTexts: List<String>) {
        val dir = File(File(appCtx.filesDir, "books"), BOOK_ID)
        dir.mkdirs()
        val chapters = chapterTexts.indices.joinToString(",") {
            """{"title":"第${it + 1}章","href":"c${it + 1}","chars":${chapterTexts[it].length}}"""
        }
        File(dir, "book.json").writeText(
            """{"id":"$BOOK_ID","title":"测试之书","author":"某人","fmt":"txt","cover":"",
                "chapters":[$chapters],"totalChars":${chapterTexts.sumOf { it.length }}}"""
        )
        for ((i, t) in chapterTexts.withIndex()) File(dir, "c${i + 1}.html").writeText(t)
    }

    private fun waitIndexed(timeoutMs: Long = 30_000): String {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val st = JSONObject(svc.bookIndexStatus()).getJSONArray("books")
            for (i in 0 until st.length()) {
                val o = st.getJSONObject(i)
                if (o.getString("book") == BOOK_ID && o.getString("state") == "done") return "done"
            }
            Thread.sleep(50)
        }
        return JSONObject(svc.bookIndexStatus()).toString()
    }

    /* 第 4 条：分块 800/120 + 段落优先 + 偏移与纯文本一致 */
    @Test
    fun chunkingIs800With120OverlapAndPrefersParagraph() {
        val text = (0 until 200).joinToString("\n") { "这是一段测试文字，用来凑够长度。" }
        val chunks = svc.chunkText(text)
        assertTrue("至少要切出 3 块", chunks.size >= 3)
        for ((i, c) in chunks.withIndex()) {
            assertTrue("第 $i 块超过 800 字符（${c.text.length}）", c.text.length <= LibraryStore.CHUNK_SIZE)
            assertEquals("第 $i 块偏移与正文不一致", text.substring(c.start, c.end).trim(), c.text)
        }
        for (i in 0 until chunks.size - 1) {
            val tail = text.substring(chunks[i].start, chunks[i].end).trimEnd()
            assertTrue("第 $i 块未在段落边界切开（尾='${tail.takeLast(6)}'）", tail.last() in "。！？")
        }
        for (i in 1 until chunks.size) {
            val overlap = chunks[i - 1].end - chunks[i].start
            assertTrue("第 $i 块重叠应为 120，实际 $overlap", overlap in 1..LibraryStore.CHUNK_OVERLAP + 1)
        }
    }

    /* 第 4 条续：去标签函数（book read 共用） */
    @Test
    fun plainTextStripsTagsAndDecodesEntities() {
        val text = svc.plainText("<p>持仓&amp;成本</p><div>基金&nbsp;收益</div>")
        assertTrue("标签必须去掉: $text", !text.contains("<"))
        assertTrue("实体必须解: $text", text.contains("持仓&成本") && text.contains("基金 收益"))
        assertTrue("连续空白压成一个: $text", !text.contains("  "))
        assertTrue("块级标签保留段落边界: $text", text.contains("\n"))
        assertEquals("空输入给空串", "", svc.plainText(""))
    }

    /* 第 5 条：关键词命中带 ⟦…⟧、score 恒 null、0 命中不是错误 */
    @Test
    fun keywordSearchReturnsHighlightedSnippet() {
        writeBook(listOf("<p>基金持仓成本是投资的重要概念。</p>", "<p>另一章讲别的。</p>"))
        svc.enqueueBookIndex(BOOK_ID)
        assertEquals("done", waitIndexed())
        val hits = JSONObject(svc.bookSearch("持仓", false)).getJSONArray("hits")
        assertTrue("至少一条命中", hits.length() >= 1)
        val h = hits.getJSONObject(0)
        assertEquals(BOOK_ID, h.getString("book"))
        assertEquals("测试之书", h.getString("title"))
        assertEquals(1, h.getInt("chapter"))
        assertTrue("snippet 必须带 ⟦…⟧: " + h.getString("snippet"), h.getString("snippet").contains("⟦持仓⟧"))
        assertTrue("关键词检索 score 恒为 null", h.isNull("score"))
        assertEquals("0 命中不是错误", 0, JSONObject(svc.bookSearch("量子力学", false)).getInt("n"))
    }

    /* 第 5 条续：--semantic 在向量显式关闭时降级为关键词、vec:"off" */
    @Test
    fun semanticWithoutVectorIsNoVec() {
        writeBook(listOf("<p>基金持仓成本。</p>"))
        putPref("agent.vector", "false")
        svc.enqueueBookIndex(BOOK_ID)
        assertEquals("done", waitIndexed())
        val o = JSONObject(svc.bookSearch("持仓", true))
        assertEquals("向量显式关闭时 vec 必须为 off", "off", o.getString("vec"))
        assertTrue("降级后关键词命中仍在", o.getJSONArray("hits").length() >= 1)
    }

    /* 第 23 条：向量开启 → vec:"on"、按 chunk_id 去重、关键词优先占位 */
    @Test
    fun semanticMergesWithKeywordByChunkId() {
        writeBook(listOf("<p>基金持仓成本是投资的重要概念。</p>", "<p>无关的一段文字。</p>"))
        putPref("agent.vector", "true")
        svc.enqueueBookIndex(BOOK_ID)
        assertEquals("done", waitIndexed())
        assertTrue("向量必须落库", count("book_vec") >= 1)
        val o = JSONObject(svc.bookSearch("持仓", true))
        assertEquals("on", o.getString("vec"))
        val hits = o.getJSONArray("hits")
        val ids = HashSet<Long>()
        for (i in 0 until hits.length()) assertTrue("chunk_id 重复", ids.add(hits.getJSONObject(i).getLong("chunk")))
        assertTrue("关键词结果必须优先占位", hits.getJSONObject(0).isNull("score"))
        assertTrue(hits.getJSONObject(0).getString("snippet").contains("持仓"))
    }

    /* 第 6 条：int8 量化往返误差 ≤ scale；全零 scale=1；clamp 生效 */
    @Test
    fun quantRoundTripErrorWithinScale() {
        val v = floatArrayOf(0.123f, -3.4f, 127f, -127.9f, 0f, 1e-6f)
        val p = Quant.q(v)
        assertEquals(6, p.dim)
        var maxAbs = 0.0
        for (x in v) maxAbs = maxOf(maxAbs, Math.abs(x.toDouble()))
        assertEquals("scale = max|v|/127", maxAbs / 127.0, p.scale, 1e-12)
        val back = Quant.dequant(p)
        for (i in v.indices) {
            val err = Math.abs(back[i] - v[i])
            assertTrue("第 $i 维往返误差 $err 超过 scale ${p.scale}", err <= p.scale + 1e-12)
        }
        val z = Quant.q(floatArrayOf(0f, 0f))
        assertEquals("全零 scale=1", 1.0, z.scale, 0.0)
        assertTrue(z.bytes.all { it.toInt() == 0 })
        assertTrue("clamp 到 ±127", p.bytes.any { it.toInt() == 127 } || p.bytes.any { it.toInt() == -127 })
        assertTrue("同向量自乘为正", Quant.dot(p, p.bytes, p.scale) > 0)
    }

    /* 第 6 条续：维度不符 → 只回关键词、不报错、不出向量分 */
    @Test
    fun dimensionMismatchDegradesQuietly() {
        writeBook(listOf("<p>基金持仓成本。</p>"))
        putPref("agent.vector", "true")
        svc.enqueueBookIndex(BOOK_ID)
        assertEquals("done", waitIndexed())
        rawDb().use { db -> db.execSQL("UPDATE book_vec SET dim = 999") }
        val o = JSONObject(svc.bookSearch("持仓", true))
        assertEquals("维度不符时只回关键词", "off", o.getString("vec"))
        val hits = o.getJSONArray("hits")
        assertTrue("关键词命中仍在", hits.length() >= 1)
        for (i in 0 until hits.length()) assertTrue("维度不符时不该出现向量分", hits.getJSONObject(i).isNull("score"))
    }

    /* 第 6 条续：book_vec 为空 → 只回关键词、vec:"off" */
    @Test
    fun emptyBookVecDegradesQuietly() {
        writeBook(listOf("<p>基金持仓成本。</p>"))
        svc.enqueueBookIndex(BOOK_ID)
        assertEquals("done", waitIndexed())
        rawDb().use { db -> db.execSQL("DELETE FROM book_vec") }
        putPref("agent.vector", "true")
        assertEquals("前置：book_vec 必须为空", 0, count("book_vec"))
        val o = JSONObject(svc.bookSearch("持仓", true))
        assertEquals("空 book_vec 时 vec 必须为 off", "off", o.getString("vec"))
        val hits = o.getJSONArray("hits")
        assertTrue("关键词命中仍在", hits.length() >= 1)
        for (i in 0 until hits.length()) assertTrue("空向量时不该出现向量分", hits.getJSONObject(i).isNull("score"))
    }

    /* 删书后索引三表必须清空，bookSearch 不再命中；删不存在的书不抛异常 */
    @Test
    fun dropBookIndexClearsChunkFtsAndIndex() {
        writeBook(listOf("<p>基金持仓成本是投资的重要概念。</p>"))
        svc.enqueueBookIndex(BOOK_ID)
        assertEquals("done", waitIndexed())
        assertTrue("前置：删前必须能搜到", JSONObject(svc.bookSearch("持仓", false)).getJSONArray("hits").length() >= 1)
        BookStore.delete(appCtx, BOOK_ID)
        svc.dropBookIndex(BOOK_ID)
        assertEquals("删书后不再命中", 0, JSONObject(svc.bookSearch("持仓", false)).getJSONArray("hits").length())
        rawDb().use { db ->
            for (t in listOf("book_chunk", "book_fts", "book_index")) {
                db.rawQuery("SELECT COUNT(*) FROM $t", null).use { c ->
                    assertTrue(c.moveToFirst()); assertEquals("$t 应为 0 行", 0, c.getInt(0))
                }
            }
        }
        svc.dropBookIndex("bffffffffffffffff")
    }

    /* 第 11 条：book read 纯文本、无标签、越界夹到章长、非法 id E_NOTFOUND */
    @Test
    fun bookReadReturnsPlainText() {
        writeBook(listOf("<p>" + "甲".repeat(300) + "</p>", "<p>第二章内容。</p>"))
        val o = JSONObject(svc.bookRead(BOOK_ID, 1, 1, 200))
        assertEquals(1, o.getInt("start"))
        assertEquals(200, o.getInt("end"))
        assertEquals(200, o.getString("text").length)
        assertTrue("不能含标签", !o.getString("text").contains("<"))
        val over = JSONObject(svc.bookRead(BOOK_ID, 1, 1, 999999))
        assertEquals("越界夹到章长", 300, over.getInt("end"))
        assertEquals(300, over.getString("text").length)
        assertError("ERROR E_NOTFOUND", svc.bookRead(BOOK_ID, 9, 1, 10))
        assertError("ERROR E_NOTFOUND", svc.bookRead("../../etc", 1, 1, 10))
    }

    /* 只搜 state='done' 的书，返回里带 indexing 计数 */
    @Test
    fun onlyDoneBooksAreSearchable() {
        writeBook(listOf("<p>基金持仓成本。</p>"))
        rawDb().use { db ->
            db.execSQL(
                "INSERT OR REPLACE INTO book_index (book_id, state, pct, err, updated_at) VALUES (?,?,?,?,?)",
                arrayOf<Any?>(BOOK_ID, "running", 40, null, System.currentTimeMillis())
            )
        }
        val o = JSONObject(svc.bookSearch("持仓", false))
        assertEquals("running 的书不参与检索", 0, o.getInt("n"))
        assertEquals("返回里带 indexing 计数", 1, o.getInt("indexing"))
    }

    /* 体积守卫：累计超 150 MB → 整本标 failed，错误要说清怎么办 */
    @Test
    fun vectorBudgetGuardRejectsOversize() {
        writeBook(listOf("<p>基金持仓成本。</p>"))
        putPref("agent.vector", "true")
        rawDb().use { db ->
            db.execSQL(
                "INSERT OR REPLACE INTO book_vec (chunk_id, q, dim, scale, updated_at) VALUES (?,?,?,?,?)",
                arrayOf<Any?>(999_999L, ByteArray(1024), 8, 1.0, 0L)
            )
            db.execSQL("UPDATE book_vec SET q = zeroblob(151*1024*1024) WHERE chunk_id=999999")
        }
        svc.enqueueBookIndex(BOOK_ID)
        val deadline = System.currentTimeMillis() + 30_000
        var failed = false
        var msg = ""
        while (System.currentTimeMillis() < deadline && !failed) {
            val st = JSONObject(svc.bookIndexStatus()).getJSONArray("books")
            for (i in 0 until st.length()) {
                val o = st.getJSONObject(i)
                if (o.getString("book") == BOOK_ID && o.getString("state") == "failed") {
                    failed = true
                    msg = if (o.isNull("err")) "" else o.getString("err")
                }
            }
            if (!failed) Thread.sleep(50)
        }
        assertTrue("超预算必须标 failed，实际: " + svc.bookIndexStatus(), failed)
        assertTrue("错误里要说清怎么办: $msg", msg.contains("150") || msg.contains("向量"))
        rawDb().use { db -> db.execSQL("DELETE FROM book_vec") }
    }
}
