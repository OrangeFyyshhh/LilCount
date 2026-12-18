package com.orangefish.lilcount
import com.orangefish.lilcount.agent.*
import java.io.File
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
/** spec-kb-hybrid：向量默认开 / 默认混合检索 / 向量失败降级 / 命令分发与恒带 vec 字段。 */
class S4KbHybridTest : S2ServicesTestBase() {
    private val BOOK_ID = "b0123456789abcdef"
    private val wordBag: (List<String>) -> List<FloatArray>? = { texts ->
        texts.map { t -> FloatArray(8) { i -> when (i) {
            0 -> if (t.contains("持仓")) 0.9f else -0.2f
            1 -> if (t.contains("成本")) 0.8f else -0.1f
            2 -> if (t.contains("基金")) 0.7f else -0.3f
            else -> i * 0.01f - 0.05f
        } } }
    }
    private val semanticEmbedder: (List<String>) -> List<FloatArray>? = { texts ->
        texts.map { t -> when {
            t == "持仓" -> floatArrayOf(1f, 0f, 0f)
            t.contains("持仓") -> floatArrayOf(0.2f, 0f, 0f)
            t.contains("基金") -> floatArrayOf(0.9f, 0f, 0f)
            else -> floatArrayOf(0.1f, 0f, 0f)
        } }
    }
    private class RecordingServices : AgentServices {
        val searches = ArrayList<Pair<String, Boolean>>()
        override fun sessionStart(runId: String, at: Long) {}
        override fun sessionEnd(runId: String, stop: String, inTok: Int, outTok: Int, ctxTok: Int, toolsJson: String) {}
        override fun appendMessage(runId: String, role: String, content: String, toolJson: String?, at: Long) {}
        override fun recentMessages(limit: Int): String = "{\"messages\":[]}"
        override fun sql(query: String): String = "{}"
        override fun ledgerPropose(json: String, runId: String, turn: Int): String = "{}"
        override fun memoryRecall(id: String): String = "{}"
        override fun memoryPropose(text: String, runId: String, turn: Int): String = "{}"
        override fun memoryProfile(): String = "{}"
        override fun memoryDecay(now: Long): Int = 0
        override fun bookSearch(query: String, semantic: Boolean) =
            "{\"hits\":[],\"n\":0,\"vec\":\"off\"}".also { searches.add(query to semantic) }
        override fun bookRead(bookId: String, chapter: Int, start: Int, end: Int): String = "{}"
        override fun bookIndexStatus(): String = "{\"books\":[]}"
        override fun enqueueBookIndex(bookId: String) {}
        override fun dropBookIndex(bookId: String) {}
        override fun proposalShow(): String = "{}"
        override fun proposalPropose(json: String, runId: String, turn: Int): String = "{}"
        override fun pendingCards(): Int = 0
        override fun confirmResolve(cardId: String, button: String): String = "{}"
        override fun proactiveAfterWrite(): String? = null
    }
    private fun writeBook(texts: List<String>) {
        val dir = File(File(appCtx.filesDir, "books"), BOOK_ID).apply { mkdirs() }
        val ch = texts.indices.joinToString(",") { """{"title":"第${it + 1}章","href":"c${it + 1}","chars":${texts[it].length}}""" }
        File(dir, "book.json").writeText("""{"id":"$BOOK_ID","title":"测试之书","author":"某人","fmt":"txt","cover":"","chapters":[$ch],"totalChars":${texts.sumOf { it.length }}}""")
        for ((i, t) in texts.withIndex()) File(dir, "c${i + 1}.html").writeText(t)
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
    @Test fun vectorDefaultsOnWithoutPref() {
        val ap = AgentPrefs(appCtx, ds)
        assertTrue("空 pref 时 vector() 应为 true", ap.vector())
        assertTrue("settingsJson 的 vector 应为 true", JSONObject(ap.settingsJson()).getBoolean("vector"))
        svc = createForTest(appCtx, ds, wordBag)
        writeBook(listOf("<p>基金持仓成本。</p>"))
        svc.enqueueBookIndex(BOOK_ID)
        assertEquals("done", waitIndexed())
        assertTrue("默认建索引应产出向量", count("book_vec") > 0)
        assertEquals("on", JSONObject(svc.bookSearch("持仓", true)).getString("vec"))
    }
    @Test fun hybridMergesKeywordAndSemantic() {
        svc = createForTest(appCtx, ds, semanticEmbedder)
        writeBook(listOf("<p>持仓成本。</p>", "<p>基金投资。</p>"))
        svc.enqueueBookIndex(BOOK_ID)
        assertEquals("done", waitIndexed())
        val o = JSONObject(svc.bookSearch("持仓", true))
        assertEquals("on", o.getString("vec"))
        val hits = o.getJSONArray("hits")
        assertTrue("至少两条命中（关键词 + 语义）", hits.length() >= 2)
        assertTrue("首条必须为关键词命中且 score=null", hits.getJSONObject(0).isNull("score"))
        assertTrue(hits.getJSONObject(0).getString("snippet").contains("⟦持仓⟧"))
        val ids = HashSet<Long>()
        var semanticHit = false
        for (i in 0 until hits.length()) {
            val h = hits.getJSONObject(i)
            assertTrue("chunk_id 不重复", ids.add(h.getLong("chunk")))
            if (!h.isNull("score")) semanticHit = true
        }
        assertTrue("必须包含语义补足命中（score 非 null）", semanticHit)
        assertTrue("总数不超过 8", hits.length() <= 8)
    }
    @Test fun noEndpointDegradesIndexAndSearch() {
        svc = createForTest(appCtx, ds) { null }
        writeBook(listOf("<p>基金持仓成本。</p>"))
        svc.enqueueBookIndex(BOOK_ID)
        assertEquals("done", waitIndexed())
        assertTrue("关键词块必须入库", count("book_chunk") > 0)
        assertEquals("无端点时不产向量", 0, count("book_vec"))
        val on = svc.bookSearch("持仓", true)
        assertTrue("不应返回 ERROR: $on", !on.startsWith("ERROR"))
        assertEquals("off", JSONObject(on).getString("vec"))
        assertTrue(JSONObject(on).getJSONArray("hits").length() >= 1)
        assertEquals("off", JSONObject(svc.bookSearch("持仓", false)).getString("vec"))
    }
    @Test fun embedderExceptionDegrades() {
        svc = createForTest(appCtx, ds) { throw IllegalStateException("embed boom") }
        writeBook(listOf("<p>基金持仓成本。</p>"))
        svc.enqueueBookIndex(BOOK_ID)
        assertEquals("done", waitIndexed())
        assertTrue("关键词块必须入库", count("book_chunk") > 0)
        assertEquals("异常时不产向量", 0, count("book_vec"))
        val s = svc.bookSearch("持仓", true)
        assertTrue("不应返回 ERROR: $s", !s.startsWith("ERROR"))
        assertEquals("off", JSONObject(s).getString("vec"))
        assertTrue(JSONObject(s).getJSONArray("hits").length() >= 1)
    }
    @Test fun partialEmbedFailureKeepsKeywordAndDone() {
        putPref("agent.embedBatch", "1")
        var calls = 0
        svc = createForTest(appCtx, ds) { texts ->
            calls++
            if (calls == 1) texts.map { floatArrayOf(0.5f, 0.2f, 0.1f) } else null
        }
        writeBook(listOf("<p>" + "基金持仓成本。".repeat(200) + "</p>"))
        svc.enqueueBookIndex(BOOK_ID)
        assertEquals("done", waitIndexed())
        assertTrue("至少要切出 2 块", count("book_chunk") >= 2)
        assertEquals("已写第一批向量必须保留", 1, count("book_vec"))
    }
    @Test fun explicitOffPersistsAndStaysKeyword() {
        val ap = AgentPrefs(appCtx, ds)
        ap.saveSettingsJson("""{"provider":"chat","vector":false}""")
        assertFalse("显式 false 应持久化", ap.vector())
        assertFalse("settingsJson 应回 false", JSONObject(ap.settingsJson()).getBoolean("vector"))
        svc = createForTest(appCtx, ds, wordBag)
        writeBook(listOf("<p>基金持仓成本。</p>"))
        svc.enqueueBookIndex(BOOK_ID)
        assertEquals("done", waitIndexed())
        assertEquals("关向量时建索引不产向量", 0, count("book_vec"))
        val s = svc.bookSearch("持仓", true)
        assertTrue("不应返回 ERROR: $s", !s.startsWith("ERROR"))
        val o = JSONObject(s)
        assertEquals("off", o.getString("vec"))
        val hits = o.getJSONArray("hits")
        assertTrue(hits.length() >= 1)
        for (i in 0 until hits.length()) assertTrue("仅关键词时 score=null", hits.getJSONObject(i).isNull("score"))
    }
    @Test fun saveSettingsWithoutVectorKeepsDefault() {
        val ap = AgentPrefs(appCtx, ds)
        ap.saveSettingsJson("""{"provider":"chat"}""")
        assertTrue("缺 vector 字段时保持默认 true", ap.vector())
        assertTrue(JSONObject(ap.settingsJson()).getBoolean("vector"))
    }
    @Test fun cmdParserKeywordFlag() {
        val plain = CmdParser.parse("book search \"持仓\"") as CmdParser.Cmd.BookSearch
        assertEquals("持仓", plain.query)
        assertFalse(plain.semantic)
        assertFalse(plain.keywordOnly)
        val sem = CmdParser.parse("book search \"持仓\" --semantic") as CmdParser.Cmd.BookSearch
        assertTrue(sem.semantic)
        assertFalse(sem.keywordOnly)
        val kw = CmdParser.parse("book search \"持仓 成本\" --keyword") as CmdParser.Cmd.BookSearch
        assertEquals("持仓 成本", kw.query)
        assertTrue(kw.keywordOnly)
        assertFalse(kw.semantic)
        val both = CmdParser.parse("book search \"持仓\" --semantic --keyword") as CmdParser.Cmd.BookSearch
        assertTrue("--keyword 与 --semantic 同现时 --keyword 生效", both.keywordOnly)
    }
    @Test fun toolRunnerHybridDispatch() {
        val fake = RecordingServices()
        val runner = ToolRunner(fake, AgentHttp("test"))
        runner.run("book search \"持仓\"", "run-1", 1)
        runner.run("book search \"持仓\" --semantic", "run-1", 1)
        runner.run("book search \"持仓\" --keyword", "run-1", 1)
        assertEquals(listOf("持仓" to true, "持仓" to true, "持仓" to false), fake.searches)
        val desc = runner.description
        assertTrue("description 含 --semantic", desc.contains("--semantic"))
        assertTrue("description 含 --keyword", desc.contains("--keyword"))
        assertTrue("description 含默认混合说明", desc.contains("默认混合"))
        assertTrue("description 不再提 E_NOVEC", !desc.contains("E_NOVEC"))
    }
    @Test fun vecFieldAlwaysPresent() {
        val o = JSONObject(svc.bookSearch("持仓", false))
        assertEquals("off", o.getString("vec"))
        assertEquals("无书时 0 命中", 0, o.getInt("n"))
        assertEquals("空 query 也带 vec:off", "off", JSONObject(svc.bookSearch("  ", true)).getString("vec"))
    }
}
