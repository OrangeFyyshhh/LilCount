package com.orangefish.lilcount

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.orangefish.lilcount.agent.*
import com.orangefish.lilcount.ui.*
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

internal fun sseText(vararg parts: String): String = buildString {
    for (p in parts) append("data: ").append(JSONObject().put("choices", JSONArray().put(JSONObject().put("delta", JSONObject().put("content", p))))).append("\n\n")
    append("data: ").append(JSONObject().put("choices", JSONArray().put(JSONObject().put("delta", JSONObject()).put("finish_reason", "stop")))).append("\n\ndata: [DONE]\n\n")
}
internal fun sseTool(id: String, cmd: String): String {
    val fn = JSONObject().put("name", "run").put("arguments", JSONObject().put("cmd", cmd).toString())
    val tc = JSONObject().put("index", 0).put("id", id).put("type", "function").put("function", fn)
    return "data: " + JSONObject().put("choices", JSONArray().put(JSONObject().put("delta", JSONObject().put("tool_calls", JSONArray().put(tc))))) +
        "\n\ndata: " + JSONObject().put("choices", JSONArray().put(JSONObject().put("delta", JSONObject()).put("finish_reason", "tool_calls"))) + "\n\ndata: [DONE]\n\n"
}
internal fun writeSseHttp(out: OutputStream, body: String, code: Int = 200) {
    val bytes = body.toByteArray(Charsets.UTF_8)
    out.write(("HTTP/1.1 $code " + (if (code == 200) "OK" else "Too Many Requests") + "\r\nContent-Type: text/event-stream\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n").toByteArray(Charsets.US_ASCII))
    out.write(bytes); out.flush()
}
internal class ReaderTestServer(val handler: (String, Int, Socket, OutputStream) -> Unit) : Closeable {
    val ss = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
    val requests = CopyOnWriteArrayList<String>()
    private val seq = AtomicInteger()
    @Volatile private var on = true
    private val acceptor = Thread {
        while (on) {
            val s = try { ss.accept() } catch (_: Exception) { break }
            Thread {
                try {
                    s.use { sock ->
                        val inp = BufferedInputStream(sock.getInputStream())
                        val head = ByteArrayOutputStream(); var m = 0
                        while (m < 4) { val b = inp.read(); if (b < 0) break; head.write(b); m = if ((m == 0 || m == 2) && b == 13) m + 1 else if ((m == 1 || m == 3) && b == 10) m + 1 else if (b == 13) 1 else 0 }
                        val hs = head.toString("UTF-8")
                        var rem = Regex("(?i)content-length:\\s*(\\d+)").find(hs)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                        val buf = ByteArray(rem.coerceAtLeast(1)); var p = 0
                        while (p < rem) { val n = inp.read(buf, p, rem - p); if (n <= 0) break; p += n }
                        val body = String(buf, 0, p, Charsets.UTF_8)
                        val i = seq.getAndIncrement(); requests.add(body)
                        try { handler(body, i, sock, sock.getOutputStream()) } catch (_: Throwable) {}
                    }
                } catch (_: Throwable) {}
            }.apply { isDaemon = true }.start()
        }
    }.apply { isDaemon = true; start() }
    val port: Int get() = ss.localPort
    override fun close() { on = false; runCatching { ss.close() } }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class ReaderWorkspaceTest : S2TestBase() {
    private val extDelta = CopyOnWriteArrayList<String>()
    private val extDone = CopyOnWriteArrayList<String>()
    private val extConfirm = CopyOnWriteArrayList<String>()
    private val noopSink = object : AgentSink {
        override fun delta(json: String) { extDelta.add(json) }
        override fun done(json: String) { extDone.add(json) }
        override fun confirm(json: String) { extConfirm.add(json) }
        override fun degraded(json: String) {}
    }
    @Before fun setUp() {
        appCtx = RuntimeEnvironment.getApplication(); wipe()
        appCtx.getSharedPreferences("agent", Context.MODE_PRIVATE).edit().clear().commit()
        File(appCtx.filesDir, "books").deleteRecursively()
        BackDispatcher.reset()
        extDelta.clear(); extDone.clear(); extConfirm.clear()
    }
    @After fun tearDown() {
        closeStore(); wipe()
        appCtx.getSharedPreferences("agent", Context.MODE_PRIVATE).edit().clear().commit()
        File(appCtx.filesDir, "books").deleteRecursively()
        BackDispatcher.reset()
    }
    private fun sp() = appCtx.getSharedPreferences("agent", Context.MODE_PRIVATE)
    private fun configure(port: Int) {
        putPref("agent.provider", "\"chat\""); putPref("agent.model", "\"m\""); putPref("agent.allowLan", "true")
        sp().edit().putString("profiles", """[{"id":"chat","name":"Chat","proto":"chat","baseUrl":"http://127.0.0.1:$port/v1","key":"k","model":"m","ctxWindow":128000,"defaultEffort":"high"}]""").putString("active", "chat").commit()
    }
    private fun svc() = createForTest(appCtx, ds)
    private fun seed(s: AgentServices, rid: String, sid: String, q: String, a: String, ws: String, at: Long = 1000L) {
        s.sessionStart(rid, at, sid, ws)
        s.appendMessage(rid, "user", q, null, at); s.appendMessage(rid, "assistant", a, null, at + 1)
    }
    private fun sessions(raw: String): Pair<Int, List<JSONObject>> {
        val o = JSONObject(raw); val a = o.getJSONArray("sessions")
        return o.getInt("total") to (0 until a.length()).map { a.getJSONObject(it) }
    }
    private fun waitUntil(cond: () -> Boolean) {
        val end = System.currentTimeMillis() + 8000
        while (!cond() && System.currentTimeMillis() < end) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(15) }
        shadowOf(Looper.getMainLooper()).idle(); assertTrue("等待条件超时", cond())
    }
    private fun all(v: View): List<View> = buildList { fun w(x: View) { add(x); if (x is ViewGroup) for (i in 0 until x.childCount) w(x.getChildAt(i)) }; w(v) }

    @Test fun A9_v6ToV7WorkspaceOnlyAndIdempotent() {
        val f = File(appCtx.filesDir, "lilcount.db")
        SQLiteDatabase.openOrCreateDatabase(f, null).use { db ->
            db.beginTransactionNonExclusive()
            try {
                Migration.migrateInTx(db, EMPTY); Migration.migrateV2InTx(db); Migration.migrateV3InTx(db)
                Migration.migrateV4InTx(db); Migration.migrateV5InTx(db); Migration.migrateV6InTx(db)
                db.execSQL("INSERT INTO agent_run (id, started_at, session_id) VALUES ('r1', 10, 'legacy'), ('r2', 20, 's_old1')")
                db.execSQL("INSERT INTO agent_msg (run_id, role, content, created_at) VALUES ('r1','user','旧一',10), ('r2','user','旧二',20)")
                db.execSQL("PRAGMA user_version=6"); db.setTransactionSuccessful()
            } finally { db.endTransaction() }
        }
        openStore(EMPTY)
        assertEquals(7, Schema.USER_VERSION)
        rawDb().use { db ->
            assertEquals(7, userVersion(db))
            db.rawQuery("SELECT session_id, workspace FROM agent_run ORDER BY id", null).use { c ->
                assertTrue(c.moveToFirst()); assertEquals("legacy", c.getString(0)); assertEquals(WS_DEFAULT, c.getString(1))
                assertTrue(c.moveToNext()); assertEquals("s_old1", c.getString(0)); assertEquals(WS_DEFAULT, c.getString(1))
            }
            assertEquals(2, db.rawQuery("SELECT COUNT(*) FROM agent_msg", null).use { if (it.moveToFirst()) it.getInt(0) else 0 })
        }
        val s = SessionStore(ds)
        assertEquals(2, sessions(s.sessions(20, 0, "default")).first)
        assertEquals(0, sessions(s.sessions(20, 0, "reader")).first)
        fun shape() = rawDb().use { db ->
            val cols = ArrayList<String>(); db.rawQuery("PRAGMA table_info(agent_run)", null).use { c -> while (c.moveToNext()) cols.add(c.getString(1) + ":" + c.getString(2)) }
            val idx = ArrayList<String>(); db.rawQuery("PRAGMA index_list(agent_run)", null).use { c -> while (c.moveToNext()) idx.add(c.getString(1)) }
            Triple(cols, idx.sorted(), count("agent_run") to count("agent_msg"))
        }
        val before = shape()
        ds.withDb { db ->
            db.beginTransactionNonExclusive()
            try { Migration.migrateV7InTx(db); Migration.migrateV7InTx(db); db.setTransactionSuccessful() } finally { db.endTransaction() }
        }
        assertEquals(before, shape())
        val runCols = before.first.map { it.substringBefore(':') }
        assertTrue(runCols.contains("workspace") && !runCols.contains("book_id"))
        assertTrue(before.second.contains("idx_run_ws_session"))
    }

    @Test fun A10_A11_slotsFilteringOpenSessionAndMirrorProtection() {
        openStore(EMPTY)
        val ap = AgentPrefs(appCtx, ds); val s = svc()
        val wsA = bookWorkspace("b1"); val wsB = bookWorkspace("b2")
        assertEquals("book:b1", wsA)
        assertEquals(WS_DEFAULT, normWorkspace("reader")); assertEquals("book:b1", normWorkspace("book:b1"))
        assertEquals(WS_DEFAULT, normWorkspace("book:")); assertEquals(WS_DEFAULT, bookWorkspace("")); assertEquals(WS_DEFAULT, normWorkspace(null))
        val mainId = ap.currentSessionId(SLOT_MAIN)
        ap.setWorkspace(wsA, SLOT_READER)
        val dA = ap.commitDraft(SLOT_READER)
        s.sessionStart("rA0", 10, dA.sessionId, wsA); s.appendMessage("rA0", "user", "A第一问", null, 10)
        assertEquals(wsA, ap.workspaceOf(SLOT_READER)); assertFalse(ap.isDraft(SLOT_READER))
        assertEquals(dA.sessionId, ap.setWorkspace(wsA, SLOT_READER).sessionId); assertFalse(ap.isDraft(SLOT_READER))
        val dA2 = ap.newSession(SLOT_READER); assertEquals(wsA, ap.workspaceOf(SLOT_READER)); assertNotEquals(dA.sessionId, dA2.sessionId)
        s.sessionStart("rA1", 30, dA2.sessionId, wsA); seed(s, "rA2", dA2.sessionId, "二", "答", wsA, 31)
        ap.commitDraft(SLOT_READER)
        val apMirror = rawDb().use { db -> db.rawQuery("SELECT session_id FROM agent_session WHERE id=1", null).use { if (it.moveToFirst()) it.getString(0) else null } }
        assertNotEquals(dA2.sessionId, apMirror)
        assertEquals(WS_DEFAULT, ap.workspaceOf(SLOT_MAIN)); assertEquals(mainId, ap.currentSessionId(SLOT_MAIN))
        ap.setWorkspace(wsB, SLOT_READER); assertTrue(ap.isDraft(SLOT_READER)); assertNotEquals(dA2.sessionId, ap.currentSessionId(SLOT_READER))
        ap.setWorkspace(wsA, SLOT_READER)
        seed(s, "rD1", "sD1", "D1问", "D1答", WS_DEFAULT, 1); seed(s, "rD2", "sD2", "D2问", "D2答", WS_DEFAULT, 2)
        seed(s, "rB1", "sB1", "B1问", "B1答", wsB, 3)
        assertEquals(2, sessions(s.historySessions(20, 0, WS_DEFAULT)).first)
        val (ta, la) = sessions(s.historySessions(20, 0, wsA))
        assertTrue(ta >= 2); assertTrue(la.none { it.getString("sessionId") in setOf("sD1", "sD2", "sB1") })
        assertEquals(1, sessions(s.historySessions(1, 0, wsA)).second.size); assertTrue(sessions(s.historySessions(20, 0, wsB)).first == 1)
        assertEquals(setOf(wsA, wsB), s.workspaces().filter { it in setOf(wsA, wsB) }.toSet())
        ap.setWorkspace(wsA, SLOT_MAIN); ap.openSession(dA2.sessionId, SLOT_MAIN)
        assertEquals(dA2.sessionId, ap.currentSessionId(SLOT_MAIN)); assertEquals(wsA, ap.workspaceOf(SLOT_MAIN))
        assertEquals(dA2.sessionId, ap.commitDraft(SLOT_MAIN).sessionId)
        ap.setWorkspace(WS_DEFAULT, SLOT_MAIN); val nd = ap.newSession(SLOT_MAIN)
        ap.commitDraft(SLOT_MAIN); assertEquals(WS_DEFAULT, ap.workspaceOf(SLOT_MAIN))
        val mirrorNow = rawDb().use { db -> db.rawQuery("SELECT session_id FROM agent_session WHERE id=1", null).use { if (it.moveToFirst()) it.getString(0) else null } }
        assertEquals(nd.sessionId, mirrorNow)
        ap.openSession(dA2.sessionId, SLOT_READER); assertEquals(wsA, ap.workspaceOf(SLOT_READER))
        ap.setWorkspace(wsB, SLOT_READER)
        ap.put(JSONObject().put("agent.history.workspace", wsB))
        assertEquals(wsB, AgentPrefs(appCtx, ds).text("agent.history.workspace", WS_DEFAULT))
        assertNotEquals(apMirror, dA2.sessionId)
    }
    private fun countOccur(s: String, sub: String): Int = s.split(sub).size - 1

    @Test fun A11_openSessionResolvesBookWorkspaceAndSubsequentRunKeepsIt() {
        openStore(EMPTY)
        val s = svc(); seed(s, "ra1", "sA1", "书A1问题", "答A", bookWorkspace("b1"), 50)
        seed(s, "rd1", "sD1", "默认问题", "答D", WS_DEFAULT, 40)
        val ap = AgentPrefs(appCtx, ds)
        ap.openSession("sA1", SLOT_MAIN); assertEquals("sA1", ap.currentSessionId(SLOT_MAIN)); assertEquals("book:b1", ap.workspaceOf(SLOT_MAIN))
        ap.openSession("sD1", SLOT_READER); assertEquals(WS_DEFAULT, ap.workspaceOf(SLOT_READER))
        ap.setWorkspace(bookWorkspace("b1"), SLOT_READER); assertEquals("book:b1", ap.workspaceOf(SLOT_READER))
        ReaderTestServer { _, _, _, out -> writeSseHttp(out, sseText("好")) }.use { srv ->
            configure(srv.port); val sink = object : AgentSink {
                var d = CountDownLatch(1)
                override fun delta(json: String) {} override fun done(json: String) { d.countDown() } override fun confirm(json: String) {} override fun degraded(json: String) {}
            }
            val loop = AgentLoop(ap, s, AgentHttp("test"), sink)
            loop.send("继续问")
            assertTrue(sink.d.await(8, TimeUnit.SECONDS))
            rawDb().use { db -> db.rawQuery("SELECT workspace FROM agent_run ORDER BY started_at DESC LIMIT 1", null).use { c -> assertTrue(c.moveToFirst()); assertEquals("book:b1", c.getString(0)) } }
        }
    }

    @Test fun A12_readerContextInjectionStorageSeparationAndInstanceSinks() {
        openStore(EMPTY)
        val bodies = CopyOnWriteArrayList<String>()
        ReaderTestServer { body, _, _, out -> bodies.add(body); writeSseHttp(out, sseText("这是 **重点**")) }.use { srv ->
            configure(srv.port)
            val p = AgentPrefs(appCtx, ds); p.setWorkspace(bookWorkspace("b1"), SLOT_READER)
            val mSink = object : AgentSink { var d = CountDownLatch(1); var deltas = 0; override fun delta(json: String) { deltas++ } override fun done(json: String) { d.countDown() } override fun confirm(json: String) {} override fun degraded(json: String) {} }
            val rSink = object : AgentSink { var d = CountDownLatch(1); var deltas = 0; var answer = ""; override fun delta(json: String) { val o = JSONObject(json); if (o.optString("kind") == "text") { deltas++; answer += o.optString("text") } } override fun done(json: String) { d.countDown() } override fun confirm(json: String) {} override fun degraded(json: String) {} }
            val loopM = AgentLoop(p, svc(), AgentHttp("t"), mSink)
            val loopR = AgentLoop(p, svc(), AgentHttp("t"), rSink, SLOT_READER)
            val ctxB = SelectionQuote("b1", "夜航", 0, "第一章", "原文内容XYZ", 0f).contextBlock("这段什么意思")
            val raw = loopR.send("这段什么意思", ctxB); assertFalse(raw.startsWith("ERROR"))
            assertTrue(rSink.d.await(8, TimeUnit.SECONDS))
            val rid = JSONObject(raw).getString("runId"); assertTrue(rid.startsWith("rr")); assertTrue(rSink.answer.contains("重点")); assertTrue(rSink.deltas > 0)
            rawDb().use { db ->
                db.rawQuery("SELECT workspace FROM agent_run WHERE id=?", arrayOf(rid)).use { c -> assertTrue(c.moveToFirst()); assertEquals("book:b1", c.getString(0)) }
                db.rawQuery("SELECT content FROM agent_msg WHERE run_id=? AND role='user'", arrayOf(rid)).use { c -> assertTrue(c.moveToFirst()); assertEquals("这段什么意思", c.getString(0)) }
            }
            assertTrue(bodies[0].contains("原文内容XYZ") && bodies[0].contains("夜航") && bodies[0].contains("这段什么意思"))
            rSink.d = CountDownLatch(1); rSink.answer = ""
            loopR.send("再问一句"); assertTrue(rSink.d.await(8, TimeUnit.SECONDS))
            assertTrue(bodies[1].contains("再问一句") && bodies[1].contains("这段什么意思"))
            assertEquals(0, countOccur(bodies[1], "【阅读选区】"))
            loopM.send("你好"); assertTrue(mSink.d.await(8, TimeUnit.SECONDS))
            assertTrue(mSink.deltas > 0)
            assertTrue(bodies.last().contains("你好") && !bodies.last().contains("【阅读选区】"))
        }
    }

    @Test fun A13_wiringIsolationListenerLifecycleCancelAndHistory() {
        openStore(EMPTY); val s = svc()
        seed(s, "rDef", "sDef", "默认会话", "a", WS_DEFAULT, 10); seed(s, "rB", "sBook", "书会话", "b", "book:b1", 20)
        val gates = CopyOnWriteArrayList(listOf(CountDownLatch(1), CountDownLatch(1), CountDownLatch(1), CountDownLatch(1)))
        val started = CopyOnWriteArrayList(listOf(CountDownLatch(1), CountDownLatch(1), CountDownLatch(1), CountDownLatch(1)))
        ReaderTestServer { _, i, _, out ->
            out.write("HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\nConnection: close\r\n\r\n".toByteArray())
            out.write(sseText("部分").substringBefore("data: [DONE]").toByteArray()); out.flush()
            started[i % 4].countDown(); gates[i % 4].await(6, TimeUnit.SECONDS)
            out.write(sseText("完成").toByteArray()); out.flush()
        }.use { srv ->
            configure(srv.port); val w = AgentWiring(appCtx, ds, noopSink)
            val rD = CopyOnWriteArrayList<String>(); val rDone = CopyOnWriteArrayList<String>(); val rDeg = CopyOnWriteArrayList<String>()
            val l = object : ReaderAskListener {
                override fun onReaderDelta(json: String) { rD.add(json) }
                override fun onReaderDone(json: String) { rDone.add(json) }
                override fun onReaderDegraded(json: String) { rDeg.add(json) }
            }
            w.addReaderListener(l)
            val r1 = JSONObject(w.sendReader("阅读1", "ctx", "b1")).getString("runId")
            assertTrue(started[0].await(5, TimeUnit.SECONDS))
            val m1 = JSONObject(w.send("主聊天1")).getString("runId")
            assertTrue(started[1].await(5, TimeUnit.SECONDS))
            assertEquals(0, extDone.count { runIdOf(it) == r1 })
            w.cancelReader(r1); assertTrue(waitRunDone(rDone, r1))
            assertFalse(extDone.any { runIdOf(it) == m1 }) // 阅读取消不影响仍在跑的主聊天
            gates[1].countDown(); assertTrue(waitRunDone(extDone, m1))
            assertTrue(rD.any { runIdOf(it) == r1 }); assertTrue(rD.none { runIdOf(it) == m1 }); assertTrue(rDone.none { runIdOf(it) == m1 })
            assertTrue(extDelta.any { runIdOf(it) == m1 } && extDelta.none { runIdOf(it) == r1 }); assertEquals(0, extConfirm.size); assertTrue(rDeg.none { runIdOf(it) == m1 })
            w.removeReaderListener(l)
            val r2 = JSONObject(w.sendReader("阅读2", "ctx", "b1")).getString("runId")
            assertTrue(started[2].await(5, TimeUnit.SECONDS)); gates[2].countDown()
            waitUntil { !w.isReaderRunning() }
            assertEquals(0, rDone.count { runIdOf(it) == r2 }); assertEquals(0, rDeg.count { runIdOf(it) == r2 })
            val m2 = JSONObject(w.send("主聊天2")).getString("runId")
            assertTrue(started[3].await(5, TimeUnit.SECONDS)); w.cancel(m2); assertTrue(waitRunDone(extDone, m2))
            val bookSids = sessions(w.historySessions(20, 0, "book:b1")).second.map { it.getString("sessionId") }.toSet(); val defSids = sessions(w.historySessions(20, 0)).second.map { it.getString("sessionId") }.toSet()
            assertTrue(bookSids.contains("sBook") && "sDef" !in bookSids); assertTrue(defSids.contains("sDef") && bookSids.intersect(defSids).isEmpty())
            assertTrue(JSONObject(w.historyFor(sidOf(m1), 20)).has("messages"))
            assertFalse(w.historyWorkspaces().contains("book:b2"))
        }
    }
    private fun runIdOf(json: String): String = runCatching { JSONObject(json).optString("runId") }.getOrDefault("")
    private fun sidOf(runId: String): String = rawDb().use { db -> db.rawQuery("SELECT session_id FROM agent_run WHERE id=?", arrayOf(runId)).use { if (it.moveToFirst()) it.getString(0) else "" } }
    private fun waitRunDone(list: List<String>, runId: String): Boolean {
        val end = System.currentTimeMillis() + 6000
        while (System.currentTimeMillis() < end) {
            shadowOf(Looper.getMainLooper()).idle()
            if (list.any { runCatching { JSONObject(it).optString("runId") == runId }.getOrDefault(false) }) return true
            Thread.sleep(20)
        }
        return false
    }

    @Test fun A15_trueParallel429IsolationAndConfirmRouting() {
        openStore(EMPTY)
        val hold1 = CountDownLatch(1); val hold2 = CountDownLatch(1); val bothIn = CountDownLatch(2); val inflight = AtomicInteger(0)
        val maxInflight = AtomicInteger(0)
        ReaderTestServer { body, i, _, out ->
            val cur = inflight.incrementAndGet(); maxInflight.updateAndGet { maxOf(it, cur) }
            bothIn.countDown(); (if (i % 2 == 0) hold1 else hold2).await(5, TimeUnit.SECONDS)
            if (body.contains("触发限流")) { writeSseHttp(out, "{\"error\":{\"message\":\"rate\"}}", 429) }
            else writeSseHttp(out, sseText(if (body.contains("阅读")) "读答" else "主答"))
            inflight.decrementAndGet()
        }.use { srv ->
            configure(srv.port); val w = AgentWiring(appCtx, ds, noopSink)
            val rDelta = CopyOnWriteArrayList<String>(); val rDone = CopyOnWriteArrayList<String>()
            w.addReaderListener(object : ReaderAskListener {
                override fun onReaderDelta(json: String) { rDelta.add(json) }
                override fun onReaderDone(json: String) { rDone.add(json) }
                override fun onReaderDegraded(json: String) {}
            })
            val m1 = JSONObject(w.send("主聊天慢问题")).getString("runId")
            val r1raw = w.sendReader("阅读问题", "【阅读选区】", "b1"); assertFalse(r1raw.startsWith("ERROR"))
            val r1 = JSONObject(r1raw).getString("runId")
            assertTrue(bothIn.await(4, TimeUnit.SECONDS)); assertTrue(maxInflight.get() >= 2)
            assertTrue(w.send("同通道自忙").contains("E_BUSY")); assertTrue(w.sendReader("同通道自忙", "ctx", "b1").contains("E_BUSY"))
            hold1.countDown(); hold2.countDown()
            assertTrue(waitRunDone(extDone, m1)); assertTrue(waitRunDone(rDone, r1))
            val wsOf = { id: String -> rawDb().use { db -> db.rawQuery("SELECT workspace FROM agent_run WHERE id=?", arrayOf(id)).use { c -> if (c.moveToFirst()) c.getString(0) else "" } } }
            assertEquals(WS_DEFAULT, wsOf(m1)); assertEquals("book:b1", wsOf(r1))
            assertTrue(extDelta.none { runIdOf(it) == r1 }); assertTrue(rDelta.none { runIdOf(it) == m1 })
        }
        // 同 key 429 只打一次阅读请求，主聊天并发不受阻；再验证阅读工具确认卡直投 handler
        val readerCalls = AtomicInteger(0)
        val addJson = JSONObject().put("op", "add").put("day", "2026-12-16").put("kind", "expense").put("cat", "餐饮").put("amount_yuan", 12.5).toString()
        val ledgerCmd = "ledger propose \"" + addJson.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
        ReaderTestServer { body, i, _, out ->
            when {
                body.lastIndexOf("限流阅读") > body.lastIndexOf("卡工具") -> { readerCalls.incrementAndGet(); writeSseHttp(out, "{\"error\":{\"message\":\"too fast\"}}", 429) }
                body.contains("卡工具") && !body.contains("\"role\":\"tool\"") -> writeSseHttp(out, sseTool("c1", ledgerCmd))
                else -> writeSseHttp(out, sseText("主正常"))
            }
        }.use { srv2 ->
            configure(srv2.port)
            val cards = CopyOnWriteArrayList<String>()
            val mDone = CountDownLatch(1)
            val extMain = object : AgentSink {
                override fun delta(json: String) {}; override fun done(json: String) { mDone.countDown() }; override fun confirm(json: String) {}; override fun degraded(json: String) {}
            }
            val w3 = AgentWiring(appCtx, ds, extMain); w3.setReaderConfirmHandler { cards.add(it) }
            w3.send("普通主聊天")
            val rDone2 = CopyOnWriteArrayList<String>()
            w3.addReaderListener(object : ReaderAskListener {
                override fun onReaderDelta(json: String) {}
                override fun onReaderDone(json: String) { rDone2.add(json) }
                override fun onReaderDegraded(json: String) {}
            })
            w3.sendReader("限流阅读", "【阅读选区】\n限流阅读\n请回答", "b1")
            assertTrue(mDone.await(8, TimeUnit.SECONDS))
            waitUntil { rDone2.isNotEmpty() && !w3.isReaderRunning() }
            assertEquals(1, readerCalls.get())
            w3.sendReader("卡工具", "【阅读选区】\n卡工具\n请记账", "b1")
            waitUntil { cards.isNotEmpty() }
            val card = JSONObject(cards[0]); assertTrue(card.optString("runId").startsWith("rr")); assertTrue(card.has("cardId"))
            assertEquals(0, extConfirm.size)
            val helper = MainActivity::class.java.getDeclaredMethod("addMsgUnlessReader", Boolean::class.javaPrimitiveType, String::class.java)
            assertTrue(java.lang.reflect.Modifier.isPrivate(helper.modifiers))
            w3.cancelReader("")
        }
    }

    private fun mkBookDir(id: String, title: String) {
        val d = File(File(appCtx.filesDir, "books"), id); d.mkdirs()
        File(d, "book.json").writeText(JSONObject().put("id", id).put("title", title).put("chapters", JSONArray()).toString())
    }

    @Test fun A15b_mainHistoryFoldersPersistAndOwnership() {
        openStore(EMPTY)
        val s = svc()
        seed(s, "rd1", "sD1", "默认D1标题", "a", WS_DEFAULT, 10)
        mkBookDir("b12345678", "夜航西飞"); mkBookDir("b23456789", "第二本书")
        seed(s, "ra2", "sA1", "夜航A1问题", "a", "book:b12345678", 40)
        seed(s, "rb2", "sB1", "第二本B1问题", "a", "book:b23456789", 50)
        ReaderTestServer { _, _, _, out -> writeSseHttp(out, sseText("续聊答")) }.use { srv ->
            configure(srv.port)
            val w = AgentWiring(appCtx, ds, noopSink)
            val screen = AgentScreen(appCtx, w)
            all(screen).filterIsInstance<TextView>().first { it.contentDescription == "历史" }.performClick()
            waitUntil { all(screen).count { it.tag == "agent-history-folder-item" } == 3 }
            fun folders() = all(screen).filter { it.tag == "agent-history-folder-item" }.filterIsInstance<TextView>()
            assertEquals(setOf("默认工作区", "夜航西飞 工作区", "第二本书 工作区"), folders().map { it.text.toString() }.toSet())
            assertEquals(appCtx.color(T.color.accent), folders().first { it.text == "默认工作区" }.currentTextColor)
            assertTrue(all(screen).any { it is TextView && it.text == "默认D1标题" } && all(screen).none { it is TextView && it.text == "夜航A1问题" })
            folders().first { it.text == "夜航西飞 工作区" }.performClick()
            waitUntil { all(screen).any { it is TextView && it.text == "夜航A1问题" } }
            assertEquals("book:b12345678", w.prefs.text("agent.history.workspace", WS_DEFAULT))
            assertTrue(all(screen).none { it is TextView && it.text == "默认D1标题" })
            val screen2 = AgentScreen(appCtx, w)
            all(screen2).filterIsInstance<TextView>().first { it.contentDescription == "历史" }.performClick()
            waitUntil { all(screen2).count { it.tag == "agent-history-folder-item" } == 3 && all(screen2).any { it is TextView && it.text == "夜航A1问题" } }
            val sel = all(screen2).filter { it.tag == "agent-history-folder-item" }.filterIsInstance<TextView>().first { it.text == "夜航西飞 工作区" }
            assertEquals(appCtx.color(T.color.accent), sel.currentTextColor)
            all(screen2).first { it.contentDescription == "夜航A1问题" && it.isClickable }.performClick()
            assertEquals("book:b12345678", w.prefs.workspaceOf(SLOT_MAIN))
            assertEquals("sA1", w.prefs.currentSessionId(SLOT_MAIN))
            val rj = w.send("继续追问"); assertFalse(rj.startsWith("ERROR"))
            val mrid = JSONObject(rj).getString("runId")
            assertTrue(waitRunDone(extDone, mrid))
            rawDb().use { db -> db.rawQuery("SELECT workspace FROM agent_run WHERE id=?", arrayOf(mrid)).use { c -> assertTrue(c.moveToFirst()); assertEquals("book:b12345678", c.getString(0)) } }
            all(screen2).filterIsInstance<TextView>().first { it.contentDescription == "新对话" }.performClick()
            assertEquals(WS_DEFAULT, w.prefs.workspaceOf(SLOT_MAIN))
        }
    }
}
