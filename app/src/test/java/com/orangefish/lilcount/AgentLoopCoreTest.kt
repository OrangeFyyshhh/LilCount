package com.orangefish.lilcount

import android.content.Context
import com.orangefish.lilcount.agent.*
import java.io.*
import java.net.*
import java.util.*
import java.util.concurrent.*
import java.util.concurrent.atomic.AtomicReference
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AgentLoopCoreTest : S2ServicesTestBase() {
    private class Sink : AgentSink {
        val done = AtomicReference(""); val latch = CountDownLatch(1)
        override fun delta(json: String) {}; override fun confirm(json: String) {}
        override fun degraded(json: String) {}; override fun done(json: String) { done.set(json); latch.countDown() }
    }
    private fun textSse(text: String): String {
        fun ev(o: JSONObject) = "data: $o\n\n"
        return ev(JSONObject().put("choices", JSONArray().put(JSONObject().put("delta", JSONObject().put("content", text))))) +
            ev(JSONObject().put("choices", JSONArray().put(JSONObject().put("delta", JSONObject()).put("finish_reason", "stop")))) + "data: [DONE]\n\n"
    }
    private fun readRequest(sock: Socket): String {
        val src = BufferedInputStream(sock.getInputStream()); val head = ByteArrayOutputStream()
        while (true) {
            val b = src.read(); if (b < 0) break; head.write(b)
            if (head.size() >= 4 && head.toString("UTF-8").endsWith("\r\n\r\n")) break
        }
        var rem = Regex("(?i)content-length:\\s*(\\d+)").find(head.toString("UTF-8"))?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val buf = ByteArray(8192); val body = ByteArrayOutputStream()
        while (rem > 0) { val n = src.read(buf, 0, minOf(buf.size, rem)); if (n <= 0) break; body.write(buf, 0, n); rem -= n }
        return body.toString("UTF-8")
    }
    private inner class Mock(responses: List<String>) : AutoCloseable {
        val ss = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        val bodies: MutableList<String> = Collections.synchronizedList(ArrayList())
        @Volatile var lastSocket: Socket? = null
        init {
            Thread {
                try {
                    while (!ss.isClosed) {
                        val s = try { ss.accept() } catch (_: Exception) { break }
                        lastSocket = s
                        s.use { sock ->
                            val body = readRequest(sock); val i = bodies.size; bodies.add(body)
                            val bytes = responses[minOf(i, responses.lastIndex)].toByteArray(Charsets.UTF_8)
                            val out = sock.getOutputStream()
                            out.write(("HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\n" +
                                "Content-Length: ${bytes.size}\r\nConnection: close\r\n\r\n").toByteArray(Charsets.US_ASCII))
                            out.write(bytes); out.flush()
                        }
                    }
                } catch (_: Exception) {}
            }.apply { isDaemon = true }.start()
        }
        override fun close() { try { lastSocket?.close() } catch (_: Exception) {}; try { ss.close() } catch (_: Exception) {} }
    }
    private fun configure(port: Int, defaultModel: String = "def-model") {
        val profiles = JSONArray().put(
            JSONObject().put("id", "chat").put("name", "Chat").put("proto", "chat")
                .put("baseUrl", "http://127.0.0.1:$port/v1").put("key", "test-key")
                .put("model", defaultModel).put("ctxWindow", 128000).put("defaultEffort", "high")
        )
        appCtx.getSharedPreferences("agent", Context.MODE_PRIVATE).edit()
            .putString("profiles", profiles.toString()).putString("active", "chat").commit()
        putPref("agent.allowLan", "true")
    }
    private fun runLoop(text: String, s: Sink, ap: AgentPrefs = AgentPrefs(appCtx, ds)): JSONObject {
        val loop = AgentLoop(ap, svc, AgentHttp("test"), s)
        val raw = loop.send(text); assertFalse("send failed: $raw", raw.startsWith("ERROR"))
        assertTrue("wait done timeout", s.latch.await(10, TimeUnit.SECONDS))
        return JSONObject(s.done.get())
    }
    private fun roleContent(body: String, role: String, last: Boolean): String {
        val msgs = JSONObject(body).getJSONArray("messages")
        val range = if (last) msgs.length() - 1 downTo 0 else 0 until msgs.length()
        for (i in range) { val m = msgs.getJSONObject(i); if (m.optString("role") == role) return m.optString("content") }
        return ""
    }
    @Test fun requestUsesSessionModelAndOverrideChangesImmediately() {
        Mock(listOf(textSse("ok"), textSse("ok2"))).use { m ->
            configure(m.ss.localPort)
            val ap = AgentPrefs(appCtx, ds)
            ap.setSessionModel("session-m"); ap.setSessionEffort("max")
            assertEquals("session-m", ap.effectiveModel()); assertEquals("max", ap.effectiveEffort())
            assertEquals("done", runLoop("hi", Sink(), ap).getString("stop"))
            val b1 = JSONObject(m.bodies[0]); assertEquals("session-m", b1.getString("model"))
            assertFalse("non-whitelist host must not carry reasoning_effort", b1.has("reasoning_effort"))
            ap.setSessionModel(null); ap.setSessionEffort("low")
            assertEquals("def-model", ap.effectiveModel()); assertEquals("low", ap.effectiveEffort())
            assertEquals("done", runLoop("hi2", Sink(), ap).getString("stop"))
            val b2 = JSONObject(m.bodies[1]); assertEquals("def-model", b2.getString("model")); assertFalse(b2.has("reasoning_effort"))
        }
    }
    @Test fun ledgerCommandExpandsRequestBodyButStoresRawMessage() {
        Mock(listOf(textSse("本月餐饮 100 元"))).use { m ->
            configure(m.ss.localPort)
            assertEquals("done", runLoop("/查账 本月餐饮", Sink()).getString("stop"))
            val firstUser = roleContent(m.bodies[0], "user", true)
            assertTrue(firstUser, firstUser.contains("用户通过 /查账 发起查账请求")); assertTrue(firstUser, firstUser.contains("问题：本月餐饮"))
            rawDb().use { db -> db.rawQuery("SELECT content FROM agent_msg WHERE role='user' ORDER BY id DESC LIMIT 1", null).use { c ->
                assertTrue(c.moveToFirst()); assertEquals("/查账 本月餐饮", c.getString(0))
            } }
        }
    }
    @Test fun bookMentionInjectsCitationBlockAndUnmatchedDoesNot() {
        val id = "b0000000a"; val dir = File(File(appCtx.filesDir, "books"), id); dir.mkdirs()
        File(dir, "book.json").writeText("""{"title":"三体","chapters":[{"href":"c1","chars":10}]}""")
        rawDb().use { db -> db.execSQL("INSERT INTO book_chunk (book_id, chapter, ord, text) VALUES (?,?,?,?)", arrayOf<Any?>(id, 1, 0, "黑暗森林法则 与 复利")) }
        Mock(listOf(textSse("回答一"), textSse("回答二"))).use { m ->
            configure(m.ss.localPort)
            assertEquals("done", runLoop("@三体 黑暗森林", Sink()).getString("stop"))
            val sys = roleContent(m.bodies[0], "system", false)
            assertTrue(sys, sys.contains("## 引用书籍")); assertTrue(sys, sys.contains("《三体》"))
            assertTrue(sys, sys.contains("第 1 章")); assertTrue(sys, sys.contains("黑暗森林法则"))
            assertTrue(roleContent(m.bodies[0], "user", true).contains("@三体 黑暗森林"))
            assertEquals("done", runLoop("@不存在 你好", Sink()).getString("stop"))
            assertFalse(roleContent(m.bodies[1], "system", false).contains("## 引用书籍"))
        }
    }
    @Test fun cancelClosesImmediatelyAndPersistsPartialAssistantText() {
        val ss = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        val sent = CountDownLatch(1); var sockRef: Socket? = null
        Thread {
            try {
                val s = ss.accept(); sockRef = s; readRequest(s)
                val out = s.getOutputStream()
                out.write(("HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\nContent-Length: 100000\r\nConnection: close\r\n\r\n").toByteArray(Charsets.US_ASCII))
                val ev = "data: " + JSONObject().put("choices", JSONArray().put(JSONObject().put("delta", JSONObject().put("content", "部分回答")))) + "\n\n"
                out.write(ev.toByteArray(Charsets.UTF_8)); out.flush(); sent.countDown(); Thread.sleep(10_000)
            } catch (_: Exception) {}
        }.apply { isDaemon = true }.start()
        try {
            configure(ss.localPort)
            val sink = Sink(); val loop = AgentLoop(AgentPrefs(appCtx, ds), svc, AgentHttp("test"), sink)
            val raw = loop.send("写一段长文"); assertFalse(raw.startsWith("ERROR"))
            val runId = JSONObject(raw).getString("runId")
            assertTrue(sent.await(5, TimeUnit.SECONDS)); Thread.sleep(300)
            val t0 = System.currentTimeMillis(); assertEquals("ok", loop.cancel(runId))
            assertTrue("cancel must finish quickly", sink.latch.await(2, TimeUnit.SECONDS))
            assertTrue("cancel should not wait for read timeout", System.currentTimeMillis() - t0 < 2000)
            assertEquals("cancelled", JSONObject(sink.done.get()).getString("stop"))
            rawDb().use { db -> db.rawQuery("SELECT content FROM agent_msg WHERE role='assistant' ORDER BY id DESC LIMIT 1", null).use { c ->
                assertTrue("cancelled partial assistant text must be persisted", c.moveToFirst()); assertTrue(c.getString(0).contains("部分回答"))
            } }
        } finally { try { sockRef?.close() } catch (_: Exception) {}; try { ss.close() } catch (_: Exception) {} }
    }
}
