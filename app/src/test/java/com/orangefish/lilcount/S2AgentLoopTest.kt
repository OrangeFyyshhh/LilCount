package com.orangefish.lilcount

import android.content.Context
import com.orangefish.lilcount.agent.AgentHttp
import com.orangefish.lilcount.agent.AgentLoop
import com.orangefish.lilcount.agent.AgentPrefs
import com.orangefish.lilcount.agent.AgentServices
import com.orangefish.lilcount.agent.AgentSink
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.util.Calendar
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** S4 修复：B1 降级账本片段 / B3 晚到 id 只执行一次 / B7 九轮不提前 limit。 */
class S2AgentLoopTest : S2ServicesTestBase() {

    private class Sink : AgentSink {
        val degraded = AtomicReference("")
        val done = AtomicReference("")
        val latch = CountDownLatch(1)
        override fun delta(json: String) {}
        override fun confirm(json: String) {}
        override fun degraded(json: String) { degraded.set(json) }
        override fun done(json: String) { done.set(json); latch.countDown() }
    }

    private class FakeServices : AgentServices {
        val sqlCalls: MutableList<String> = Collections.synchronizedList(ArrayList())
        override fun sessionStart(runId: String, at: Long) {}
        override fun sessionEnd(runId: String, stop: String, inTok: Int, outTok: Int, ctxTok: Int, toolsJson: String) {}
        override fun appendMessage(runId: String, role: String, content: String, toolJson: String?, at: Long) {}
        override fun recentMessages(limit: Int): String = "{\"messages\":[]}"
        override fun sql(query: String): String {
            sqlCalls.add(query)
            return "{\"ok\":true,\"columns\":[\"x\"],\"rows\":[[1]],\"rows_returned\":1,\"truncated\":false}"
        }
        override fun ledgerPropose(json: String, runId: String, turn: Int): String = "{}"
        override fun memoryRecall(id: String): String = "{}"
        override fun memoryPropose(text: String, runId: String, turn: Int): String = "{}"
        override fun memoryProfile(): String = "{\"lines\":[],\"text\":\"\"}"
        override fun memoryDecay(now: Long): Int = 0
        override fun bookSearch(query: String, semantic: Boolean): String = "{\"hits\":[]}"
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

    private fun configureServer(port: Int) {
        putPref("agent.provider", "\"chat\"")
        putPref("agent.model", "\"m\"")
        putPref("agent.allowLan", "true")
        appCtx.getSharedPreferences("agent", Context.MODE_PRIVATE).edit()
            .putString("key.chat", "k")
            .putString("baseUrl.chat", "http://127.0.0.1:$port/v1")
            .commit()
    }

    private fun chatEvent(delta: JSONObject, finish: String = ""): String {
        val choice = JSONObject().put("delta", delta)
        if (finish.isNotEmpty()) choice.put("finish_reason", finish)
        return "data: " + JSONObject().put("choices", JSONArray().put(choice)) + "\n\n"
    }

    private fun toolChunk(index: Int, id: String?, name: String?, args: String?): String {
        val item = JSONObject().put("index", index)
        if (id != null) item.put("id", id)
        val fn = JSONObject()
        if (name != null) fn.put("name", name)
        if (args != null) fn.put("arguments", args)
        item.put("function", fn)
        return chatEvent(JSONObject().put("tool_calls", JSONArray().put(item)))
    }

    private fun textResponse(text: String): String =
        chatEvent(JSONObject().put("content", text)) +
            chatEvent(JSONObject(), "stop") +
            "data: [DONE]\n\n"

    private fun toolResponse(id: String, args: String): String =
        toolChunk(0, id, "run", args) +
            chatEvent(JSONObject(), "tool_calls") +
            "data: [DONE]\n\n"

    private fun serve(responses: List<String>, requests: AtomicInteger): ServerSocket {
        val ss = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        val t = Thread {
            try {
                while (!ss.isClosed) {
                    val s = try { ss.accept() } catch (_: Exception) { break }
                    s.use { sock ->
                        val src = BufferedInputStream(sock.getInputStream())
                        val head = ByteArrayOutputStream()
                        var matched = 0
                        while (matched < 4) {
                            val b = src.read()
                            if (b < 0) break
                            head.write(b)
                            matched = when {
                                (matched == 0 || matched == 2) && b == 13 -> matched + 1
                                (matched == 1 || matched == 3) && b == 10 -> matched + 1
                                b == 13 -> 1
                                else -> 0
                            }
                        }
                        val h = head.toString("UTF-8")
                        var rem = Regex("(?i)content-length:\\s*(\\d+)").find(h)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                        val buf = ByteArray(4096)
                        while (rem > 0) {
                            val n = src.read(buf, 0, minOf(buf.size, rem))
                            if (n <= 0) break
                            rem -= n
                        }
                        val i = requests.getAndIncrement()
                        val body = responses[minOf(i, responses.lastIndex)].toByteArray(Charsets.UTF_8)
                        val out = sock.getOutputStream()
                        out.write(
                            ("HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\n" +
                                "Content-Length: ${body.size}\r\nConnection: close\r\n\r\n").toByteArray(Charsets.US_ASCII)
                        )
                        out.write(body)
                        out.flush()
                    }
                }
            } catch (_: Exception) {}
        }
        t.isDaemon = true
        t.start()
        return ss
    }

    /* B1：E_NET 降级后 __agentDegraded.snippets 必须有账本片段（数组行） */
    @Test
    fun degradedSnippetsContainLedgerMonthAndExpense() {
        val c = Calendar.getInstance()
        c.set(2026, Calendar.DECEMBER, 16, 12, 0, 0)
        c.set(Calendar.MILLISECOND, 0)
        insertLedger("d1", c.timeInMillis, 12345L)
        val port = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }
        configureServer(port)
        val sink = Sink()
        val loop = AgentLoop(AgentPrefs(appCtx, ds), svc, AgentHttp("test"), sink)
        assertTrue(!loop.send("我上个月餐饮花了多少").startsWith("ERROR"))
        assertTrue("等 done 超时", sink.latch.await(15, TimeUnit.SECONDS))
        val snippets = JSONObject(sink.degraded.get()).getJSONArray("snippets")
        var ledger = ""
        for (i in 0 until snippets.length()) {
            val s = snippets.getJSONObject(i)
            if (s.getString("src").startsWith("账本 · ")) {
                ledger = s.getString("src") + "|" + s.getString("text")
                break
            }
        }
        assertTrue("必须出现账本片段: ${sink.degraded.get()}", ledger.isNotEmpty())
        assertTrue("片段要带月份: $ledger", ledger.contains("2026-12"))
        assertTrue("片段要带支出: $ledger", ledger.contains("支出"))
    }

    /* B3：id 晚到 → 参数完整，ToolRunner 只执行一次 */
    @Test
    fun lateToolCallIdRunsToolOnceWithCompleteArgs() {
        val fullArgs = JSONObject().put("cmd", "sql \"select 1\"").toString()
        val cut = fullArgs.length / 2
        val chat = toolChunk(0, null, "run", fullArgs.substring(0, cut)) +
            toolChunk(0, "call_1", null, fullArgs.substring(cut)) +
            chatEvent(JSONObject(), "tool_calls") +
            "data: [DONE]\n\n"
        val reqs = AtomicInteger()
        val ss = serve(listOf(chat, textResponse("好")), reqs)
        try {
            configureServer(ss.localPort)
            val fake = FakeServices()
            val sink = Sink()
            val loop = AgentLoop(AgentPrefs(appCtx, ds), fake, AgentHttp("test"), sink)
            assertTrue(!loop.send("查一下").startsWith("ERROR"))
            assertTrue("等 done 超时", sink.latch.await(15, TimeUnit.SECONDS))
            assertEquals("工具必须只执行一次: ${fake.sqlCalls}", listOf("select 1"), fake.sqlCalls.toList())
            assertEquals("done 应为 done: ${sink.done.get()}", "done", JSONObject(sink.done.get()).getString("stop"))
        } finally {
            ss.close()
        }
    }

    /* B7：9 轮各调 1 次工具不应以 stop=limit 提前结束 */
    @Test
    fun nineRoundsWithOneToolEachDoNotStopAtLimit() {
        val args = JSONObject().put("cmd", "sql \"select 1\"").toString()
        val responses = ArrayList<String>()
        for (i in 1..9) responses.add(toolResponse("c$i", args))
        responses.add(textResponse("好了"))
        val reqs = AtomicInteger()
        val ss = serve(responses, reqs)
        try {
            configureServer(ss.localPort)
            val fake = FakeServices()
            val sink = Sink()
            val loop = AgentLoop(AgentPrefs(appCtx, ds), fake, AgentHttp("test"), sink)
            assertTrue(!loop.send("慢慢查").startsWith("ERROR"))
            assertTrue("等 done 超时", sink.latch.await(20, TimeUnit.SECONDS))
            val done = JSONObject(sink.done.get())
            assertEquals("9 轮 9 次工具不应 limit: ${sink.done.get()}", "done", done.getString("stop"))
            assertEquals("9 轮应执行 9 次工具: ${fake.sqlCalls}", 9, fake.sqlCalls.size)
        } finally {
            ss.close()
        }
    }
}
