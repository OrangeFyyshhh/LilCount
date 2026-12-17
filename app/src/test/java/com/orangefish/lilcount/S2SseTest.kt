package com.orangefish.lilcount

import com.orangefish.lilcount.agent.SseReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** spec-s2-runtime.md §4：SSE 逐行解析。 */
class S2SseTest {

    private fun feed(vararg lines: String): List<SseReader.Event> {
        val r = SseReader()
        val out = ArrayList<SseReader.Event>()
        for (l in lines) r.line(l)?.let { out.add(it) }
        r.flush()?.let { out.add(it) }
        return out
    }

    @Test
    fun `单行 data 在空行处派发`() {
        val ev = feed("data: {\"a\":1}", "")
        assertEquals(1, ev.size)
        assertEquals("{\"a\":1}", ev[0].data)
        assertNull(ev[0].name)
    }

    @Test
    fun `多行 data 用换行连接成一个事件`() {
        val ev = feed("data: line1", "data: line2", "")
        assertEquals(1, ev.size)
        assertEquals("line1\nline2", ev[0].data)
    }

    @Test
    fun `注释行丢弃且不派发`() {
        val ev = feed(": ping", "", ": keep-alive", "")
        assertTrue(ev.isEmpty())
    }

    @Test
    fun `event 名与 data 一起带出`() {
        val ev = feed("event: content_block_delta", "data: {\"x\":2}", "")
        assertEquals(1, ev.size)
        assertEquals("content_block_delta", ev[0].name)
        assertEquals("{\"x\":2}", ev[0].data)
    }

    @Test
    fun `没有 data 的事件不派发`() {
        val ev = feed("event: ping", "")
        assertTrue(ev.isEmpty())
    }

    @Test
    fun `id 与 retry 忽略`() {
        val ev = feed("id: 7", "retry: 1000", "data: ok", "")
        assertEquals(1, ev.size)
        assertEquals("ok", ev[0].data)
    }

    @Test
    fun `DONE 是普通 data 事件由协议层判终结`() {
        val ev = feed("data: [DONE]", "")
        assertEquals("[DONE]", ev[0].data)
    }

    @Test
    fun `EOF 时半截事件由 flush 交出`() {
        val r = SseReader()
        assertNull(r.line("data: half"))
        val ev = r.flush()
        assertEquals("half", ev?.data)
    }

    @Test
    fun `超过 1MB 置 overflow`() {
        val r = SseReader()
        val big = "x".repeat(1024 * 1024 + 16)
        r.line("data: " + big)
        assertTrue(r.overflow)
        r.line("data: " + "y".repeat(4096))
        val after = r.flush()
        assertTrue("溢出后不得再返回更大事件: ${after?.data?.length}", after == null || after.data.length <= 1024 * 1024)
    }

    @Test
    fun `行尾 CR 由 readLine 去掉后不影响解析`() {
        val ev = feed("data: v", "")
        assertEquals("v", ev[0].data)
    }
}
