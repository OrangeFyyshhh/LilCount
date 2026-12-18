package com.orangefish.lilcount

import com.orangefish.lilcount.ui.AgentMessage
import com.orangefish.lilcount.ui.AgentRole
import com.orangefish.lilcount.ui.AgentRow
import com.orangefish.lilcount.ui.AgentUiState
import com.orangefish.lilcount.ui.ThoughtStepKind
import com.orangefish.lilcount.ui.ThoughtStepStatus
import com.orangefish.lilcount.ui.agentRows
import com.orangefish.lilcount.ui.finalAnswerOf
import com.orangefish.lilcount.ui.thoughtSteps
import com.orangefish.lilcount.ui.thoughtTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** D4 ThoughtLine 纯逻辑（spec §2–§4 / §7）；不碰 View，沿用 org.json 测试运行器。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class S4ThoughtLineTest {
    private var seq = 0L
    private fun msg(
        role: AgentRole,
        text: String = "",
        toolName: String = "",
        toolArgs: String = "",
        toolResult: String = "",
        toolRows: Int = -1,
        toolMs: Long = -1L,
        cancelledAfter: Boolean = false
    ) = AgentMessage(
        id = ++seq,
        role = role,
        text = text,
        toolName = toolName,
        toolArgs = toolArgs,
        toolResult = toolResult,
        toolRows = toolRows,
        toolMs = toolMs,
        cancelledAfter = cancelledAfter
    )

    private fun doneJson(runId: String = "r1", stop: String = "done") =
        "{\"runId\":\"$runId\",\"ok\":true,\"stop\":\"$stop\",\"usage\":{\"in\":1,\"out\":2,\"ctx\":3}," +
            "\"tools\":[],\"pending\":0}"

    /* ---------------- thoughtTime ---------------- */

    @Test
    fun thoughtTimeBoundaries() {
        assertEquals("0.0s", thoughtTime(0))
        assertEquals("0.0s", thoughtTime(-5))
        assertEquals("1.4s", thoughtTime(1_400))
        assertEquals("1.5s", thoughtTime(1_450))
        assertEquals("59.9s", thoughtTime(59_940))
        assertEquals("60.0s", thoughtTime(59_950))
        assertEquals("60.0s", thoughtTime(60_000))
        assertEquals("1分 0.1秒", thoughtTime(60_050))
        assertEquals("1分 12.4秒", thoughtTime(72_400))
    }

    /* ---------------- thoughtSteps ---------------- */

    @Test
    fun thoughtStepsCallResultAndThink() {
        val call = msg(AgentRole.TOOL_CALL, "运行 sql", toolName = "sql")
        val result = msg(AgentRole.TOOL_RESULT, "返回 12 行", toolName = "sql", toolResult = "返回 12 行", toolRows = 12)
        val items = listOf(call, result, msg(AgentRole.ASSISTANT, "答"))
        val done = thoughtSteps(items, running = false)
        assertEquals(2, done.size)
        assertEquals(ThoughtStepKind.CALL, done[0].kind)
        assertEquals("调用工具", done[0].text)
        assertEquals("sql", done[0].sub)
        assertEquals(ThoughtStepStatus.DONE, done[0].status)
        assertEquals(call.id, done[0].key)
        assertEquals(ThoughtStepKind.RESULT, done[1].kind)
        assertEquals("返回 12 条", done[1].text)
        assertEquals("", done[1].sub)
        assertEquals(ThoughtStepStatus.DONE, done[1].status)
        assertEquals("返回 12 行", done[1].detail)
        assertEquals(result.id, done[1].key)

        val running = thoughtSteps(items, running = true)
        assertEquals(3, running.size)
        assertEquals(ThoughtStepKind.THINK, running[2].kind)
        assertEquals(0L, running[2].key)
        assertEquals("生成回答", running[2].text)
        assertEquals(ThoughtStepStatus.RUNNING, running[2].status)
    }

    @Test
    fun thoughtStepsErrorAndCancelledAndDuration() {
        val err = msg(AgentRole.TOOL_RESULT, toolName = "sql", toolResult = "ERROR E_SQL: bad\nhint: check")
        val bare = msg(AgentRole.TOOL_RESULT, toolName = "sql", toolResult = "ERROR")
        val cancelled = msg(
            AgentRole.TOOL_RESULT, toolName = "sql", toolResult = "{}",
            toolRows = 3, cancelledAfter = true
        )
        val timed = msg(AgentRole.TOOL_RESULT, toolName = "sql", toolResult = "{}", toolMs = 1_200)
        val steps = thoughtSteps(listOf(err, bare, cancelled, timed), running = false)
        assertEquals(ThoughtStepKind.ERROR, steps[0].kind)
        assertEquals("出错", steps[0].text)
        assertEquals("E_SQL", steps[0].sub)
        assertEquals(ThoughtStepStatus.ERROR, steps[0].status)
        assertEquals("ERROR E_SQL: bad\nhint: check", steps[0].detail)
        assertEquals("工具", steps[1].sub)
        assertEquals(ThoughtStepKind.RESULT, steps[2].kind)
        assertEquals("返回 3 条", steps[2].text)
        assertEquals("已取消", steps[2].sub)
        assertEquals("1.2s", steps[3].sub)
        assertTrue(steps[0].detail.isNotEmpty())
    }

    @Test
    fun thoughtStepsCallPairingAndArgs() {
        val lone = msg(AgentRole.TOOL_CALL, toolName = "book")
        val a = msg(AgentRole.TOOL_CALL, toolName = "sql", toolArgs = "SELECT *\nFROM ledger")
        val ra = msg(AgentRole.TOOL_RESULT, toolName = "sql", toolResult = "ok")
        val steps = thoughtSteps(listOf(lone, a, ra), running = false)
        assertEquals(3, steps.size)
        assertEquals(ThoughtStepStatus.RUNNING, steps[0].status)
        assertEquals(ThoughtStepStatus.DONE, steps[1].status)
        assertEquals("sql · SELECT *", steps[1].sub)
        assertEquals(ThoughtStepKind.RESULT, steps[2].kind)
    }

    /* ---------------- finalAnswerOf ---------------- */

    @Test
    fun finalAnswerExcludesPreamble() {
        val pre = msg(AgentRole.ASSISTANT, "preamble")
        val call = msg(AgentRole.TOOL_CALL, toolName = "sql")
        val result = msg(AgentRole.TOOL_RESULT, toolName = "sql", toolResult = "{}", toolRows = 1)
        val final = msg(AgentRole.ASSISTANT, "final")
        assertEquals(final, finalAnswerOf(listOf(pre, call, result, final)))
        assertNull(finalAnswerOf(listOf(pre, call, result)))
        assertEquals(final, finalAnswerOf(listOf(msg(AgentRole.ASSISTANT, "a"), final)))
        assertNull(finalAnswerOf(listOf(call, result)))
        val sys = msg(AgentRole.SYSTEM, "note")
        assertEquals(final, finalAnswerOf(listOf(call, result, final, sys)))
    }

    /* ---------------- agentRows ---------------- */

    @Test
    fun agentRowsGroupsOneRunPerUserMessage() {
        val lead = msg(AgentRole.SYSTEM, "已记下")
        val u1 = msg(AgentRole.USER, "q1")
        val a1 = msg(AgentRole.ASSISTANT, "preamble")
        val c1 = msg(AgentRole.TOOL_CALL, toolName = "sql")
        val r1 = msg(AgentRole.TOOL_RESULT, toolName = "sql", toolResult = "返回 12 行", toolRows = 12)
        val c2 = msg(AgentRole.TOOL_CALL, toolName = "book")
        val r2 = msg(AgentRole.TOOL_RESULT, toolName = "book", toolResult = "ok")
        val sys = msg(AgentRole.SYSTEM, "note")
        val u2 = msg(AgentRole.USER, "q2")
        val a2 = msg(AgentRole.ASSISTANT, "final")
        val rows = agentRows(listOf(lead, u1, a1, c1, r1, c2, r2, sys, u2, a2))
        assertEquals(3, rows.size)
        assertTrue(rows[0] is AgentRow.System)
        assertEquals(lead.id, rows[0].key)
        val run1 = rows[1] as AgentRow.Run
        assertEquals(u1.id, run1.key)
        assertEquals(u1, run1.anchor)
        assertEquals(listOf(a1, c1, r1, c2, r2, sys), run1.items)
        val run2 = rows[2] as AgentRow.Run
        assertEquals(u2.id, run2.key)
        assertEquals(listOf(a2), run2.items)
    }

    /* ---------------- AgentUiState 接线 ---------------- */

    @Test
    fun onDoneWritesRunMsAndThoughtLineElapsed() {
        var now = 1_000L
        val s = AgentUiState { now }
        assertEquals(null, s.beginSend("你好", "r1"))
        val user = s.messages.single()
        assertEquals(-1L, user.runMs)
        now = 1_400L
        s.onDelta("{\"runId\":\"r1\",\"kind\":\"tool\",\"tool\":\"sql\",\"text\":\"返回 12 行\"}")
        val run = s.rows().single() as AgentRow.Run
        val live = s.thoughtLineFor(run)
        assertTrue(live.running)
        assertEquals(400L, live.elapsedMs)
        assertEquals(ThoughtStepKind.THINK, live.steps.last().kind)
        s.onDelta("{\"runId\":\"r1\",\"kind\":\"text\",\"text\":\"答\"}")
        s.flushPendingToLive()
        now = 3_300L
        s.onDone(doneJson())
        assertEquals(2_300L, user.runMs)
        assertNull(s.streaming)
        assertEquals(-1L, s.messages.first { it.role == AgentRole.TOOL_RESULT }.toolMs)
        val after = s.rows().single() as AgentRow.Run
        val line = s.thoughtLineFor(after)
        assertFalse(line.running)
        assertEquals(2_300L, line.elapsedMs)
        assertEquals(2, line.steps.size)
        assertEquals("答", com.orangefish.lilcount.ui.finalAnswerOf(after.items)?.text)
    }

    @Test
    fun onDoneWritesRunMsForCancelled() {
        var now = 5_000L
        val s = AgentUiState { now }
        s.beginSend("q", "r1")
        now = 6_250L
        s.requestStop()
        s.onDone(doneJson(stop = "cancelled"))
        assertEquals(1_250L, s.messages.first().runMs)
    }

    @Test
    fun parseRowsJsonCountsAndFallback() {
        fun rowsOf(text: String): Int {
            val s = AgentUiState { 1_000L }
            s.beginSend("q", "r1")
            s.onDelta("{\"runId\":\"r1\",\"kind\":\"tool\",\"tool\":\"sql\",\"text\":${org.json.JSONObject.quote(text)}}")
            return s.messages.last().toolRows
        }
        assertEquals(5, rowsOf("{\"ok\":true,\"rows_returned\":5}"))
        assertEquals(3, rowsOf("{\"n\":3}"))
        assertEquals(2, rowsOf("{\"hits\":[{\"a\":1},{\"a\":2}]}"))
        assertEquals(0, rowsOf("{\"rows_returned\":0,\"n\":9}"))
        assertEquals(12, rowsOf("返回 12 行"))
        assertEquals(-1, rowsOf("没有行数"))
    }

    @Test
    fun rowsGenAdvancesOnMessageChanges() {
        val s = AgentUiState { 1_000L }
        val g0 = s.rowsGen
        s.beginSend("q", "r1")
        assertTrue(s.rowsGen > g0)
        val g1 = s.rowsGen
        s.onDelta("{\"runId\":\"r1\",\"kind\":\"text\",\"text\":\"答\"}")
        s.flushPendingToLive()
        assertTrue(s.rowsGen > g1)
        val g2 = s.rowsGen
        s.addSystem("note")
        assertTrue(s.rowsGen > g2)
        val g3 = s.rowsGen
        s.onDone(doneJson())
        assertTrue(s.rowsGen > g3)
    }

    @Test
    fun historyToolRowBecomesResultStepWithoutCall() {
        val s = AgentUiState { 1_000L }
        val json = "{\"messages\":[" +
            "{\"role\":\"user\",\"content\":\"q\",\"created_at\":1}," +
            "{\"role\":\"tool\",\"content\":\"ERROR E_LIMIT: too many\",\"created_at\":2}," +
            "{\"role\":\"assistant\",\"content\":\"final\",\"created_at\":3}]}"
        assertEquals(3, s.loadHistory(json, older = false))
        val row = s.rows().single() as AgentRow.Run
        val line = s.thoughtLineFor(row)
        assertFalse(line.running)
        assertEquals(-1L, line.elapsedMs)
        assertEquals(1, line.steps.size)
        assertEquals(ThoughtStepKind.ERROR, line.steps[0].kind)
        assertEquals("E_LIMIT", line.steps[0].sub)
        assertEquals("final", com.orangefish.lilcount.ui.finalAnswerOf(row.items)?.text)
    }

    @Test
    fun isErrorOnlyForErrorToolResult() {
        assertTrue(msg(AgentRole.TOOL_RESULT, toolResult = "ERROR E_SQL").isError)
        assertFalse(msg(AgentRole.TOOL_RESULT, toolResult = "{}").isError)
        assertFalse(msg(AgentRole.TOOL_CALL, toolResult = "ERROR E_SQL").isError)
    }
}
