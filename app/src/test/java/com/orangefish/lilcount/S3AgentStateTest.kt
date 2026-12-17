package com.orangefish.lilcount

import com.orangefish.lilcount.ui.AgentKeyState
import com.orangefish.lilcount.ui.AgentRole
import com.orangefish.lilcount.ui.AgentUiState
import com.orangefish.lilcount.ui.ConfirmStatus
import com.orangefish.lilcount.ui.DegradeReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * S3 W2：agent 对话页状态（core §2.2–§2.13 / nav §3.1–§3.3）。
 * 只验证状态机与队列、节流合并、降级分流、历史去重；不碰 View。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class S3AgentStateTest {

    private fun state() = AgentUiState { 1_000L }

    private fun start(s: AgentUiState) {
        assertNull(s.beginSend("你好", "r1"))
    }

    private fun text(s: AgentUiState, t: String) {
        s.onDelta("{\"runId\":\"r1\",\"kind\":\"text\",\"text\":\"$t\"}")
    }

    /* ---------------- §2.4 流式合并 ---------------- */

    @Test
    fun deltasMergeUntilOneFlushPerFrame() {
        val s = state()
        start(s)
        text(s, "你")
        text(s, "好")
        assertEquals(1, s.messages.size) // 只有用户气泡，流式尚未上屏
        assertTrue(s.flushPendingToLive())
        assertEquals(2, s.messages.size)
        assertEquals("你好", s.messages[1].text)
        assertEquals(2, s.streaming?.chars)
        assertFalse(s.flushPendingToLive())
        text(s, "！")
        assertTrue(s.flushPendingToLive())
        assertEquals("你好！", s.messages[1].text)
    }

    @Test
    fun foreignRunDeltaIsIgnored() {
        val s = state()
        start(s)
        s.onDelta("{\"runId\":\"other\",\"kind\":\"text\",\"text\":\"x\"}")
        assertFalse(s.flushPendingToLive())
    }

    /* ---------------- §2.3 工具调用与结果成对 ---------------- */

    @Test
    fun toolDeltaCreatesPairedCallAndResult() {
        val s = state()
        start(s)
        text(s, "查一下")
        s.onDelta("{\"runId\":\"r1\",\"kind\":\"tool\",\"tool\":\"sql\",\"text\":\"返回 12 行\"}")
        assertEquals(4, s.messages.size) // user + assistant + call + result
        assertEquals(AgentRole.TOOL_CALL, s.messages[2].role)
        assertEquals("sql", s.messages[2].toolName)
        assertEquals(AgentRole.TOOL_RESULT, s.messages[3].role)
        assertEquals(12, s.messages[3].toolRows)
    }

    /* ---------------- §2.8 仪表 ---------------- */

    @Test
    fun doneFillsMeterAndClearsBusy() {
        val s = state()
        start(s)
        text(s, "答")
        s.onDone(
            "{\"runId\":\"r1\",\"ok\":true,\"stop\":\"done\",\"usage\":{\"in\":3100,\"out\":412,\"ctx\":12400}," +
                "\"tools\":[\"sql\",\"book\"],\"pending\":0}"
        )
        assertFalse(s.busy)
        assertNull(s.runId)
        assertNull(s.streaming)
        assertNotNull(s.meter)
        assertEquals(12400, s.meter!!.ctx)
        assertEquals(3100, s.meter!!.inTok)
        assertEquals(412, s.meter!!.outTok)
        assertEquals(2, s.meter!!.tools.size)
        assertFalse(s.messages.last().streaming)
    }

    @Test
    fun timeoutKeepsTextAndMarksUnfinished() {
        val s = state()
        start(s)
        text(s, "半截")
        s.flushPendingToLive()
        s.onDone(
            "{\"runId\":\"r1\",\"ok\":false,\"stop\":\"timeout\",\"usage\":{\"in\":1,\"out\":2,\"ctx\":3}," +
                "\"tools\":[],\"pending\":0,\"error\":\"读超时\"}"
        )
        assertEquals("半截", s.messages[1].text)
        assertTrue(s.messages[1].unfinished)
        assertEquals(DegradeReason.TIMEOUT, s.degraded?.reason)
        assertNull(s.meter) // 降级 / 超时不刷仪表
    }

    @Test
    fun cancelledMarksStoppedAndKeepsText() {
        val s = state()
        start(s)
        text(s, "已出")
        s.flushPendingToLive()
        s.requestStop()
        s.onDone("{\"runId\":\"r1\",\"ok\":true,\"stop\":\"cancelled\",\"usage\":{\"in\":0,\"out\":0,\"ctx\":0},\"tools\":[],\"pending\":0}")
        assertTrue(s.messages[1].stopped)
        assertEquals("已出", s.messages[1].text)
        assertNull(s.degraded)
    }

    /* ---------------- §2.12 降级分流 ---------------- */

    @Test
    fun rateLimitedIsNotKeyInvalid() {
        val s = state()
        start(s)
        s.onDone(
            "{\"runId\":\"r1\",\"ok\":false,\"stop\":\"degraded\",\"usage\":{\"in\":0,\"out\":0,\"ctx\":0}," +
                "\"tools\":[],\"pending\":0,\"error\":\"请求太频繁（HTTP 429）\"}"
        )
        assertEquals(DegradeReason.RATE_LIMITED, s.degraded?.reason)
        assertTrue(s.degraded!!.dismissible)
        assertFalse(s.keyState == AgentKeyState.INVALID)
    }

    @Test
    fun unauthorizedMarksKeyInvalid() {
        val s = state()
        s.applySettings(configured = true, keyInvalid = false, ctxWindow = 128_000, libraryEmpty = false, consent = true)
        start(s)
        s.onDone(
            "{\"runId\":\"r1\",\"ok\":false,\"stop\":\"degraded\",\"usage\":{\"in\":0,\"out\":0,\"ctx\":0}," +
                "\"tools\":[],\"pending\":0,\"error\":\"模型 key 失效（HTTP 401）\"}"
        )
        assertEquals(AgentKeyState.INVALID, s.keyState)
        assertEquals(DegradeReason.KEY_INVALID, s.degraded?.reason)
        assertFalse(s.degraded!!.dismissible)
    }

    @Test
    fun degradedPayloadCarriesSnippetsAndReason() {
        val s = state()
        s.onDegraded(
            "{\"runId\":\"r1\",\"reason\":\"timeout\",\"error\":\"超时\"," +
                "\"snippets\":[{\"src\":\"书 · 第 3 章\",\"text\":\"原文\"}]}"
        )
        assertEquals(DegradeReason.TIMEOUT, s.degraded?.reason)
        assertEquals(1, s.degraded?.snippets?.size)
        assertEquals("书 · 第 3 章", s.degraded?.snippets?.get(0)?.label)
        assertFalse(s.degraded!!.dismissible)
        s.dismissDegraded()
        assertNotNull(s.degraded) // 超时不可关
        s.retryDegraded()
        assertNull(s.degraded)
    }

    @Test
    fun rateLimitedDegradedIsDismissible() {
        val s = state()
        s.onDegraded("{\"runId\":\"r1\",\"reason\":\"offline\",\"error\":\"HTTP 429\"}")
        assertEquals(DegradeReason.RATE_LIMITED, s.degraded?.reason)
        assertTrue(s.degraded!!.dismissible)
        s.dismissDegraded()
        assertNull(s.degraded)
    }

    /* ---------------- §2.7 / nav §3.1 确认卡队列 ---------------- */

    private fun card(id: String) =
        "{\"cardId\":\"$id\",\"kind\":\"memory\",\"title\":\"记住？\",\"diff\":\"+ x\"," +
            "\"reason\":\"你提到过\",\"source\":\"对话\",\"buttons\":[" +
            "{\"id\":\"cancel\",\"label\":\"取消\",\"style\":\"secondary\"}," +
            "{\"id\":\"keep\",\"label\":\"先放着\",\"style\":\"secondary\"}," +
            "{\"id\":\"accept\",\"label\":\"记住\",\"style\":\"primary\"}]}"

    @Test
    fun confirmQueueCapsAtThree() {
        val s = state()
        assertNull(s.enqueueConfirm(card("c1")))
        assertNull(s.enqueueConfirm(card("c2")))
        assertNull(s.enqueueConfirm(card("c3")))
        assertEquals("E_TOOMANY", s.enqueueConfirm(card("c4")))
        assertEquals("c1", s.currentConfirm?.cardId)
        assertEquals(2, s.remainingConfirms())
        s.advanceConfirm()
        assertEquals("c2", s.currentConfirm?.cardId)
        s.advanceConfirm()
        s.advanceConfirm()
        assertNull(s.currentConfirm)
    }

    @Test
    fun duplicateCardIsIgnored() {
        val s = state()
        assertNull(s.enqueueConfirm(card("c1")))
        assertNull(s.enqueueConfirm(card("c1")))
        assertEquals(0, s.remainingConfirms())
    }

    @Test
    fun confirmStatusTransitions() {
        val s = state()
        s.enqueueConfirm(card("c1"))
        assertEquals(ConfirmStatus.PENDING, s.confirmStatus)
        s.confirmSubmitting()
        assertEquals(ConfirmStatus.SUBMITTING, s.confirmStatus)
        s.confirmFailed("写不进去")
        assertEquals(ConfirmStatus.FAILED, s.confirmStatus)
        assertEquals("写不进去", s.confirmError)
        s.confirmDone()
        assertEquals(ConfirmStatus.DONE, s.confirmStatus)
    }

    /* ---------------- §2.5 历史与分页 ---------------- */

    @Test
    fun historyMergesAndPrependsWithoutDuplicates() {
        val s = state()
        val page1 = "{\"messages\":[" +
            "{\"role\":\"user\",\"content\":\"a\",\"created_at\":10}," +
            "{\"role\":\"assistant\",\"content\":\"b\",\"created_at\":20}]}"
        assertEquals(2, s.loadHistory(page1, older = false))
        assertTrue(s.historyLoaded())
        val page2 = "{\"messages\":[" +
            "{\"role\":\"user\",\"content\":\"z\",\"created_at\":5}," +
            "{\"role\":\"user\",\"content\":\"a\",\"created_at\":10}," +
            "{\"role\":\"assistant\",\"content\":\"b\",\"created_at\":20}]}"
        assertEquals(1, s.loadHistory(page2, older = true))
        assertEquals(3, s.messages.size)
        assertEquals("z", s.messages[0].text)
        assertEquals("a", s.messages[1].text)
    }

    @Test
    fun historyEmptyWhenNoMessages() {
        val s = state()
        assertEquals(0, s.loadHistory("{\"messages\":[]}", older = false))
        assertTrue(s.historyLoaded())
        assertTrue(s.historyEmpty)
    }

    /* ---------------- C4：保留状态重建后不重复加载本次会话消息 ---------------- */

    @Test
    fun retainedSessionDoesNotDuplicateOnHistoryReload() {
        val s = state()
        assertEquals(0, s.loadHistory("{\"messages\":[]}", older = false))
        assertTrue(s.historyLoaded())
        start(s)
        text(s, "答")
        s.onDone(
            "{\"runId\":\"r1\",\"ok\":true,\"stop\":\"done\",\"usage\":{\"in\":1,\"out\":1,\"ctx\":2}," +
                "\"tools\":[],\"pending\":0}"
        )
        assertEquals(2, s.messages.size)
        // 重建新页接回 retained 后再取最新一页 DB 行（时间戳与本地不同，key 对不上 seenHistory）
        val dbRows = "{\"messages\":[" +
            "{\"role\":\"user\",\"content\":\"你好\",\"created_at\":2000}," +
            "{\"role\":\"assistant\",\"content\":\"答\",\"created_at\":2001}]}"
        assertEquals(0, s.loadHistory(dbRows, older = false))
        assertEquals(2, s.messages.size)
        assertEquals(AgentRole.USER, s.messages[0].role)
        assertEquals("你好", s.messages[0].text)
        assertEquals(AgentRole.ASSISTANT, s.messages[1].role)
        assertEquals("答", s.messages[1].text)
    }

    @Test
    fun retainedLocalMessagesSkipReloadEvenBeforeHistoryLoaded() {
        val s = state()
        start(s)
        text(s, "答")
        s.onDone(
            "{\"runId\":\"r1\",\"ok\":true,\"stop\":\"timeout\",\"usage\":{\"in\":1,\"out\":1,\"ctx\":2}," +
                "\"tools\":[],\"pending\":0}"
        )
        assertEquals(2, s.messages.size)
        val dbRows = "{\"messages\":[" +
            "{\"role\":\"user\",\"content\":\"你好\",\"created_at\":2000}]}"
        assertEquals(0, s.loadHistory(dbRows, older = false))
        assertEquals(2, s.messages.size)
    }

    /* ---------------- §2.11 空态 / 新对话 ---------------- */

    @Test
    fun settingsDriveKeyState() {
        val s = state()
        s.applySettings(configured = false, keyInvalid = false, ctxWindow = 128_000, libraryEmpty = true, consent = false)
        assertEquals(AgentKeyState.MISSING, s.keyState)
        assertTrue(s.consentNeeded)
        assertTrue(s.libraryEmpty)
        s.applySettings(configured = true, keyInvalid = true, ctxWindow = 64_000, libraryEmpty = false, consent = true)
        assertEquals(AgentKeyState.INVALID, s.keyState)
        assertEquals(DegradeReason.KEY_INVALID, s.degraded?.reason)
        assertEquals(64_000, s.ctxWindow)
        s.clearKeyInvalid()
        assertEquals(AgentKeyState.OK, s.keyState)
        assertNull(s.degraded)
    }

    @Test
    fun newConversationIsBlockedWhileBusy() {
        val s = state()
        start(s)
        assertFalse(s.newConversation())
        s.onDone("{\"runId\":\"r1\",\"ok\":true,\"stop\":\"done\",\"usage\":{\"in\":0,\"out\":0,\"ctx\":0},\"tools\":[],\"pending\":0}")
        assertTrue(s.newConversation())
        assertTrue(s.messages.isEmpty())
        assertNull(s.meter)
    }

    @Test
    fun resetAllClearsMessagesMeterDegradeAndConfirmQueue() {
        val s = state()
        s.applySettings(configured = true, keyInvalid = false, ctxWindow = 64_000, libraryEmpty = false, consent = true)
        start(s)
        text(s, "半天")
        assertNull(s.enqueueConfirm(card("c1")))
        assertNull(s.enqueueConfirm(card("c2")))
        s.onDegraded("{\"runId\":\"r1\",\"reason\":\"offline\",\"error\":\"断网\"}")
        assertTrue(s.messages.isNotEmpty())
        assertTrue(s.busy)
        s.resetAll()
        assertTrue(s.messages.isEmpty())
        assertNull(s.streaming)
        assertNull(s.meter)
        assertNull(s.degraded)
        assertNull(s.error)
        assertFalse(s.busy)
        assertNull(s.runId)
        assertNull(s.currentConfirm)
        assertTrue(s.confirmQueue.isEmpty())
        assertEquals(AgentKeyState.MISSING, s.keyState)
        assertFalse(s.configured)
        assertTrue(s.historyEmpty)
        assertFalse(s.historyLoaded())
    }

    @Test
    fun kiloMatchesSpecExample() {
        val s = state()
        assertEquals("0", s.kilo(0))
        assertEquals("999", s.kilo(999))
        assertEquals("1k", s.kilo(1000))
        assertEquals("12.4k", s.kilo(12_400))
        assertEquals("128k", s.kilo(128_000))
    }
}
