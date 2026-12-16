package com.orangefish.lilcount

import com.orangefish.lilcount.agent.CmdParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** spec-s2-runtime.md §6：`run` 命令语言（7 组 / 9 个动词）。 */
class S2CmdParserTest {

    @Test
    fun `分词保留空串参数并处理转义`() {
        assertEquals(listOf("a", "", "b"), CmdParser.split("a \"\" b"))
        assertEquals(listOf("say \"hi\""), CmdParser.split("\"say \\\"hi\\\"\""))
        assertEquals(listOf("a\\b"), CmdParser.split("\"a\\\\b\""))
        assertEquals(listOf("x", "y"), CmdParser.split("  x   y  "))
    }

    @Test
    fun `引号不配对报 E_SYNTAX`() {
        val e = runCatching { CmdParser.parse("sql \"select 1") }.exceptionOrNull()
        assertTrue(e is CmdParser.Syntax)
        assertTrue((e as CmdParser.Syntax).detail.contains("引号"))
    }

    @Test
    fun `超过 4KB 报 E_SYNTAX`() {
        val e = runCatching { CmdParser.parse("sql \"" + "x".repeat(5000) + "\"") }.exceptionOrNull()
        assertTrue(e is CmdParser.Syntax)
    }

    @Test
    fun `sql 单参数`() {
        val c = CmdParser.parse("sql \"select * from v_month\"") as CmdParser.Cmd.Sql
        assertEquals("select * from v_month", c.query)
    }

    @Test
    fun `ledger propose`() {
        val c = CmdParser.parse("ledger propose \"{\\\"op\\\":\\\"add\\\"}\"") as CmdParser.Cmd.LedgerPropose
        assertEquals("{\"op\":\"add\"}", c.json)
    }

    @Test
    fun `book search 与 semantic 开关`() {
        val a = CmdParser.parse("book search \"持仓\"") as CmdParser.Cmd.BookSearch
        assertEquals("持仓", a.query)
        assertTrue(!a.semantic)
        val b = CmdParser.parse("book search \"持仓 成本\" --semantic") as CmdParser.Cmd.BookSearch
        assertEquals("持仓 成本", b.query)
        assertTrue(b.semantic)
    }

    @Test
    fun `book read 解析章与起止`() {
        val c = CmdParser.parse("book read bk_1 2 10-200") as CmdParser.Cmd.BookRead
        assertEquals("bk_1", c.bookId)
        assertEquals(2, c.chapter)
        assertEquals(10, c.start)
        assertEquals(200, c.end)
    }

    @Test
    fun `book read 反序区间报 E_SYNTAX`() {
        val e = runCatching { CmdParser.parse("book read bk_1 1 200-10") }.exceptionOrNull()
        assertTrue(e is CmdParser.Syntax)
    }

    @Test
    fun `http get 只允许 http 与 https`() {
        val c = CmdParser.parse("http get https://example.com/a?b=1") as CmdParser.Cmd.HttpGet
        assertEquals("https://example.com/a?b=1", c.url)
        assertTrue(runCatching { CmdParser.parse("http get file:///etc/passwd") }.exceptionOrNull() is CmdParser.Syntax)
        assertTrue(runCatching { CmdParser.parse("http get javascript:alert(1)") }.exceptionOrNull() is CmdParser.Syntax)
    }

    @Test
    fun `memory recall 与 propose`() {
        assertTrue(CmdParser.parse("memory recall m_1") is CmdParser.Cmd.MemoryRecall)
        val p = CmdParser.parse("memory propose \"我住在杭州\"") as CmdParser.Cmd.MemoryPropose
        assertEquals("我住在杭州", p.text)
    }

    @Test
    fun `proposal show 与 propose`() {
        assertTrue(CmdParser.parse("proposal show") is CmdParser.Cmd.ProposalShow)
        val p = CmdParser.parse("proposal propose \"{\\\"reason\\\":\\\"x\\\"}\"") as CmdParser.Cmd.ProposalPropose
        assertEquals("{\"reason\":\"x\"}", p.json)
    }

    @Test
    fun `未知子命令与缺参数都报 E_SYNTAX 并给 hint`() {
        val e1 = runCatching { CmdParser.parse("drop table ledger") }.exceptionOrNull() as CmdParser.Syntax
        assertTrue(e1.hint.contains("sql"))
        val e2 = runCatching { CmdParser.parse("sql") }.exceptionOrNull() as CmdParser.Syntax
        assertTrue(e2.detail.contains("缺参数"))
        val e3 = runCatching { CmdParser.parse("book write 1 2") }.exceptionOrNull() as CmdParser.Syntax
        assertTrue(e3.detail.contains("book"))
        val e4 = runCatching { CmdParser.parse("sql select 1") }.exceptionOrNull() as CmdParser.Syntax
        assertTrue(e4.detail.contains("双引号"))
    }

    @Test
    fun `空命令报 E_SYNTAX`() {
        assertTrue(runCatching { CmdParser.parse("   ") }.exceptionOrNull() is CmdParser.Syntax)
    }

    @Test
    fun `子命令大小写不敏感`() {
        assertTrue(CmdParser.parse("SQL \"select 1\"") is CmdParser.Cmd.Sql)
        assertTrue(CmdParser.parse("HTTP GET https://x.y") is CmdParser.Cmd.HttpGet)
    }
}
