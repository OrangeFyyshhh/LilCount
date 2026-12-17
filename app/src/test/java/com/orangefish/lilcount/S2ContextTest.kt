package com.orangefish.lilcount

import com.orangefish.lilcount.agent.ContextBuilder
import com.orangefish.lilcount.agent.Turn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** spec-s2-runtime.md §5：描述模板 / 上下文 / 仪表 / 85% 压缩阈值。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class S2ContextTest {

    /** 只为 memoryProfile 存在的空壳；[ContextBuilder] 只经它读档案。 */
    private fun builder(profile: String = "{\"lines\":[],\"text\":\"\"}"): ContextBuilder {
        val stub = object : com.orangefish.lilcount.agent.AgentServices {
            override fun sessionStart(runId: String, at: Long) = Unit
            override fun sessionEnd(runId: String, stop: String, inTok: Int, outTok: Int, ctxTok: Int, toolsJson: String) = Unit
            override fun appendMessage(runId: String, role: String, content: String, toolJson: String?, at: Long) = Unit
            override fun recentMessages(limit: Int): String = "{\"messages\":[]}"
            override fun sql(query: String): String = "{}"
            override fun ledgerPropose(json: String, runId: String, turn: Int): String = "{}"
            override fun memoryRecall(id: String): String = "{}"
            override fun memoryPropose(text: String, runId: String, turn: Int): String = "{}"
            override fun memoryProfile(): String = profile
            override fun memoryDecay(now: Long): Int = 0
            override fun bookSearch(query: String, semantic: Boolean): String = "{\"hits\":[]}"
            override fun bookRead(bookId: String, chapter: Int, start: Int, end: Int): String = "{}"
            override fun bookIndexStatus(): String = "{}"
            override fun enqueueBookIndex(bookId: String) = Unit
            override fun dropBookIndex(bookId: String) = Unit
            override fun proposalShow(): String = "{}"
            override fun proposalPropose(json: String, runId: String, turn: Int): String = "{}"
            override fun pendingCards(): Int = 0
            override fun confirmResolve(cardId: String, button: String): String = "{}"
            override fun proactiveAfterWrite(): String? = null
        }
        return ContextBuilder(stub)
    }

    @Test
    fun `描述模板零规则：不出现你应该或必须`() {
        val d = builder().description
        assertFalse(d.contains("你应该"))
        assertFalse(d.contains("不要"))
        assertFalse(d.contains("必须"))
        assertFalse(d.contains("请"))
        assertTrue(d.contains("`run`"))
        assertTrue(d.contains("`ledger`"))
        assertTrue(d.contains("`v_month`"))
        /* 工具语法表在 run 的 description 里，不占这 200 字 */
        assertFalse(d.contains("book search \""))
    }

    @Test
    fun `档案为空时不注入额外空行`() {
        val b = builder("{\"lines\":[],\"text\":\"\"}")
        assertEquals(b.description, b.systemText())
    }

    @Test
    fun `档案非空时追加在描述之后`() {
        val b = builder("{\"lines\":[\"称呼：小林\"],\"text\":\"称呼：小林\"}")
        assertTrue(b.systemText().endsWith("称呼：小林"))
        assertTrue(b.systemText().startsWith(b.description))
    }

    @Test
    fun `token 估算按 cjk 07 与其它 025`() {
        assertEquals(7, ContextBuilder.estimateTokens("一二三四五六七八九十"))
        assertEquals(2, ContextBuilder.estimateTokens("abcdefgh"))
        assertEquals(0, ContextBuilder.estimateTokens(""))
    }

    @Test
    fun `85 百分比才压缩`() {
        val b = builder()
        assertFalse(b.needsCompact(100, 128000))
        assertFalse(b.needsCompact(108000, 128000))   /* 84.4% */
        assertTrue(b.needsCompact(109000, 128000))    /* 85.2% */
        assertFalse(b.needsCompact(100, 0))
    }

    @Test
    fun `压缩提示固定文案且输入平铺对话`() {
        val b = builder()
        assertEquals("把以下对话压成不超过 300 字的事实摘要，保留数字与日期。", b.compactSystem)
        val t = b.compactInput(listOf(Turn("user", "花了 28.5"), Turn("assistant", "记下了")))
        assertTrue(t.contains("用户：花了 28.5"))
        assertTrue(t.contains("助手：记下了"))
    }

    @Test
    fun `仪表一行含 ctx in out 秒数与工具分组`() {
        val g = builder().gauge(
            ctxTok = 12400, window = 128000, inTok = 3100, outTok = 412,
            ms = 2400, tools = listOf("sql", "sql", "book"), compacted = false
        )
        assertEquals("ctx 12.4k/128.0k · in 3.1k out 412 · 2.4s · tools 3 (sql 2, book 1)", g)
        val c = builder().gauge(1000, 2000, 10, 20, 500, emptyList(), true)
        assertTrue(c.endsWith("· compacted"))
        assertTrue(c.contains("tools 0"))
    }

    @Test
    fun `仪表不含金额与成本`() {
        val g = builder().gauge(100, 200, 10, 20, 1000, listOf("sql"), false)
        assertFalse(g.contains("¥"))
        assertFalse(g.contains("$"))
        assertFalse(g.contains("cost"))
    }
}
