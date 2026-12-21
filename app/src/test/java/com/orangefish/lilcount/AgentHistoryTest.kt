package com.orangefish.lilcount

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.orangefish.lilcount.agent.AgentHttp
import com.orangefish.lilcount.agent.AgentLoop
import com.orangefish.lilcount.agent.AgentPrefs
import com.orangefish.lilcount.agent.AgentSink
import com.orangefish.lilcount.agent.AgentWiring
import com.orangefish.lilcount.agent.createForTest
import com.orangefish.lilcount.agent.sessionTitle
import com.orangefish.lilcount.ui.AgentScreen
import com.orangefish.lilcount.ui.AgentUiState
import com.orangefish.lilcount.ui.HistoryItem
import com.orangefish.lilcount.ui.historyTime
import com.orangefish.lilcount.ui.parseHistorySessions
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.util.Calendar
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

/** R1 agent-history（design/agent-history/spec.md §7 A1–A12 / §8.4）。 */
@RunWith(RobolectricTestRunner::class) @Config(sdk = [34]) @SQLiteMode(SQLiteMode.Mode.NATIVE)
class AgentHistoryTest : S2TestBase() {
    private fun sp() = appCtx.getSharedPreferences("agent", Context.MODE_PRIVATE)
    @Before fun setUp() { appCtx = RuntimeEnvironment.getApplication(); wipe(); sp().edit().clear().commit() }
    @After fun tearDown() { closeStore(); wipe(); sp().edit().clear().commit() }
    private fun cols(db: SQLiteDatabase, table: String): List<String> {
        val out = ArrayList<String>()
        db.rawQuery("PRAGMA table_info($table)", null).use { c -> while (c.moveToNext()) out.add(c.getString(1)) }
        return out
    }
    private fun prefCount(): Int = rawDb().use { db ->
        db.rawQuery("SELECT COUNT(*) FROM pref WHERE key LIKE 'agent.sess.%'", null).use { if (it.moveToFirst()) it.getInt(0) else -1 }
    }
    private fun contents(json: String): List<String> {
        val arr = JSONObject(json).getJSONArray("messages")
        return (0 until arr.length()).map { arr.getJSONObject(it).getString("content") }
    }
    private fun profiles(model: String, port: Int = 1): String =
        """[{"id":"chat","name":"Chat","proto":"chat","baseUrl":"http://127.0.0.1:$port/v1","key":"k","model":"$model","ctxWindow":128000,"defaultEffort":"high"}]"""
    private fun all(v: View): List<View> = ArrayList<View>().also { out ->
        fun walk(x: View) { out.add(x); if (x is ViewGroup) for (i in 0 until x.childCount) walk(x.getChildAt(i)) }
        walk(v)
    }
    private fun waitUntil(cond: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 5000
        while (!cond() && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue("等待条件超时", cond())
    }

    /* A7：v5 → v6 迁移、旧行归 legacy、消息不丢、幂等 */
    @Test fun migrationV5ToV6KeepsOldMessagesInLegacyAndIsIdempotent() {
        val file = File(appCtx.filesDir, "lilcount.db")
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.beginTransactionNonExclusive()
            try {
                Migration.migrateInTx(db, EMPTY); Migration.migrateV2InTx(db)
                Migration.migrateV3InTx(db); Migration.migrateV4InTx(db); Migration.migrateV5InTx(db)
                db.execSQL("INSERT INTO agent_run (id, started_at) VALUES ('r1', 100)")
                db.execSQL("INSERT INTO agent_msg (run_id, role, content, created_at) VALUES ('r1','user','旧消息',100)")
                db.execSQL("PRAGMA user_version=5")
                db.setTransactionSuccessful()
            } finally { db.endTransaction() }
        }
        openStore(EMPTY)
        val s = createForTest(appCtx, ds)
        rawDb().use { db ->
            assertEquals(6, userVersion(db))
            db.rawQuery("SELECT session_id FROM agent_run WHERE id='r1'", null).use { c ->
                assertTrue(c.moveToFirst()); assertEquals("legacy", c.getString(0))
            }
            db.rawQuery("SELECT content FROM agent_msg WHERE run_id='r1'", null).use { c ->
                assertTrue(c.moveToFirst()); assertEquals("旧消息", c.getString(0))
            }
        }
        val hist = JSONObject(s.historySessions(20, 0))
        assertEquals(1, hist.getInt("total"))
        val item = hist.getJSONArray("sessions").getJSONObject(0)
        assertEquals("legacy", item.getString("sessionId")); assertEquals("旧消息", item.getString("title"))
        val before = rawDb().use { db -> Triple(userVersion(db), cols(db, "agent_run"), count("agent_run") to count("agent_msg")) }
        ds.withDb { db ->
            db.beginTransactionNonExclusive()
            try { Migration.migrateV6InTx(db); Migration.migrateV6InTx(db); db.setTransactionSuccessful() }
            finally { db.endTransaction() }
        }
        val after = rawDb().use { db -> Triple(userVersion(db), cols(db, "agent_run"), count("agent_run") to count("agent_msg")) }
        assertEquals(before, after)
    }

    /* A1 / A2：冷启动草稿不写库、不建空历史；newSession 仍不写 */
    @Test fun coldStartDraftDoesNotWriteSessionOrHistory() {
        openStore(EMPTY)
        val ap = AgentPrefs(appCtx, ds); val s = createForTest(appCtx, ds)
        val a = ap.session()
        assertTrue(a.sessionId.startsWith("s")); assertTrue(ap.isDraft())
        assertEquals(0, count("agent_session")); assertEquals(0, JSONObject(s.historySessions(20, 0)).getInt("total"))
        assertEquals(a.sessionId, ap.session().sessionId)
        val b = ap.newSession()
        assertTrue(b.sessionId.startsWith("s")); assertTrue(a.sessionId != b.sessionId); assertTrue(ap.isDraft())
        assertEquals(0, count("agent_session")); assertEquals(0, JSONObject(s.historySessions(20, 0)).getInt("total"))
        val none = AgentPrefs(appCtx, null)
        assertTrue(none.session().sessionId.startsWith("s"))
        assertEquals(0, JSONObject(createForTest(appCtx, null).historySessions(20, 0)).getInt("total"))
        assertTrue(contents(createForTest(appCtx, null).recentMessages(10, "x")).isEmpty())
    }

    /* R1-S4 C1：resetSession 回冷启动草稿；AgentScreen.resetAll 确实调用它 */
    @Test fun resetSessionAndScreenResetAllReturnToColdStartDraft() {
        openStore(EMPTY)
        sp().edit().putString("profiles", profiles("def-model")).putString("active", "chat").commit()
        val ap = AgentPrefs(appCtx, ds)
        val d = ap.session()
        ap.setSessionModel("old-m"); ap.setSessionEffort("low")
        ap.commitDraft()
        assertFalse(ap.isDraft()); assertEquals("old-m", ap.effectiveModel()); assertEquals("low", ap.effectiveEffort())
        ap.resetSession()
        val fresh = ap.session()
        assertTrue(ap.isDraft()); assertTrue(fresh.sessionId.startsWith("s")); assertTrue(fresh.sessionId != d.sessionId)
        assertNull(fresh.modelOverride); assertNull(fresh.effortOverride)
        assertEquals("def-model", ap.effectiveModel()); assertEquals("high", ap.effectiveEffort())
        val noop = object : AgentSink {
            override fun delta(json: String) {}; override fun done(json: String) {}
            override fun confirm(json: String) {}; override fun degraded(json: String) {}
        }
        val wiring = AgentWiring(appCtx, ds, noop)
        val screen = AgentScreen(appCtx, wiring)
        wiring.prefs.setSessionModel("old2")
        val old = wiring.prefs.commitDraft()
        assertFalse(wiring.prefs.isDraft())
        screen.resetAll()
        val after = wiring.prefs.session()
        assertTrue(wiring.prefs.isDraft()); assertTrue(after.sessionId != old.sessionId); assertNull(after.modelOverride)
    }

    /* R1-S4 测试缺口：已有 agent_session 旧指针 + 新 AgentPrefs 仍冷启动草稿 */
    @Test fun coldStartIgnoresPersistedSessionPointer() {
        openStore(EMPTY)
        rawDb().use { db ->
            db.execSQL("INSERT OR REPLACE INTO agent_session (id, session_id, profile_id, model, effort, updated_at) VALUES (1,'s_old','chat','old-m','high',1)")
        }
        val re = AgentPrefs(appCtx, ds)
        val s = re.session()
        assertTrue(re.isDraft()); assertTrue(s.sessionId.startsWith("s")); assertTrue(s.sessionId != "s_old")
        assertNull(s.modelOverride); assertNull(s.effortOverride)
    }

    /* nit：标题 30 字按 code point 截断，不切半个代理对 */
    @Test fun sessionTitleTruncatesByCodePoint() {
        val emoji = "😀"
        val exact = "a".repeat(28) + emoji + "b"
        assertEquals(exact, sessionTitle(exact))
        val over = "字".repeat(29) + emoji + "尾"
        assertEquals("字".repeat(29) + emoji + "…", sessionTitle(over))
        assertEquals(exact, sessionTitle("  " + exact + "\n"))
    }

    /* A3：草稿 override 只在内存，commitDraft 落库并写 override 键；历史标题 D5 */
    @Test fun commitDraftPersistsSessionOverridesAndTitle() {
        openStore(EMPTY)
        val ap = AgentPrefs(appCtx, ds); val s = createForTest(appCtx, ds)
        val d = ap.session()
        ap.setSessionModel("draft-m"); ap.setSessionEffort("high")
        assertEquals(0, count("agent_session")); assertEquals(0, prefCount())
        val c = ap.commitDraft()
        assertFalse(ap.isDraft()); assertEquals(d.sessionId, c.sessionId); assertEquals(1, count("agent_session"))
        assertEquals(2, prefCount())
        rawDb().use { db ->
            db.rawQuery("SELECT session_id FROM agent_session WHERE id=1", null).use { q ->
                assertTrue(q.moveToFirst()); assertEquals(d.sessionId, q.getString(0))
            }
        }
        s.sessionStart("r1", 100, d.sessionId)
        s.appendMessage("r1", "user", "  第一行\n第二行   末尾  ", null, 100)
        s.appendMessage("r1", "assistant", "答", null, 101)
        val item = JSONObject(s.historySessions(20, 0)).getJSONArray("sessions").getJSONObject(0)
        assertEquals(d.sessionId, item.getString("sessionId"))
        assertEquals("第一行 第二行 末尾", item.getString("title"))
        assertEquals(2, item.getInt("count"))
    }

    /* A6：只列有消息会话、排序、分页、total、截断 30 + …、空标题「新对话」 */
    @Test fun historySessionsSortsFiltersPaginatesAndTruncates() {
        openStore(EMPTY); val s = createForTest(appCtx, ds)
        s.sessionStart("r0", 1, "sd")
        s.sessionStart("rb", 1, "sb"); s.appendMessage("rb", "user", "B", null, 200)
        s.sessionStart("ra", 1, "sa"); s.appendMessage("ra", "user", "A", null, 200)
        s.sessionStart("rc", 1, "sc"); s.appendMessage("rc", "assistant", "only", null, 500)
        s.sessionStart("re", 1, "se"); s.appendMessage("re", "user", "  " + "字".repeat(35) + " \n end", null, 50)
        val all = JSONObject(s.historySessions(20, 0))
        assertEquals(4, all.getInt("total"))
        val arr = all.getJSONArray("sessions")
        assertEquals(listOf("sc", "sb", "sa", "se"), (0 until arr.length()).map { arr.getJSONObject(it).getString("sessionId") })
        assertEquals("新对话", arr.getJSONObject(0).getString("title"))
        assertEquals("字".repeat(30) + "…", arr.getJSONObject(3).getString("title"))
        val p1 = JSONObject(s.historySessions(2, 0))
        assertEquals(4, p1.getInt("total"))
        assertEquals(listOf("sc", "sb"), (0 until 2).map { p1.getJSONArray("sessions").getJSONObject(it).getString("sessionId") })
        val p2 = JSONObject(s.historySessions(2, 2))
        assertEquals(listOf("sa", "se"), (0 until 2).map { p2.getJSONArray("sessions").getJSONObject(it).getString("sessionId") })
        assertEquals(1, JSONObject(s.historySessions(0, 0)).getJSONArray("sessions").length())
    }

    /* A5：recent 按会话过滤，无参仍全库 */
    @Test fun recentMessagesFiltersBySessionAndNoArgStaysGlobal() {
        openStore(EMPTY); val s = createForTest(appCtx, ds)
        s.sessionStart("r1", 1, "sa"); s.appendMessage("r1", "user", "A1", null, 10); s.appendMessage("r1", "assistant", "A2", null, 11)
        s.sessionStart("r2", 2, "sb"); s.appendMessage("r2", "user", "B1", null, 20)
        assertEquals(listOf("A1", "A2"), contents(s.recentMessages(10, "sa")))
        assertEquals(listOf("A1", "A2", "B1"), contents(s.recentMessages(10)))
    }

    private class Sink : AgentSink {
        @Volatile var latch = CountDownLatch(1)
        override fun delta(json: String) {}
        override fun confirm(json: String) {}
        override fun degraded(json: String) {}
        override fun done(json: String) { latch.countDown() }
    }
    private fun serveSse(): ServerSocket {
        val ss = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        val body = ("data: " + JSONObject().put("choices", JSONArray().put(JSONObject().put("delta", JSONObject().put("content", "好")))) + "\n\n" +
            "data: " + JSONObject().put("choices", JSONArray().put(JSONObject().put("delta", JSONObject()).put("finish_reason", "stop"))) + "\n\n" +
            "data: [DONE]\n\n").toByteArray(Charsets.UTF_8)
        Thread {
            try {
                while (!ss.isClosed) {
                    val sock = try { ss.accept() } catch (_: Exception) { break }
                    sock.use { s ->
                        val src = BufferedInputStream(s.getInputStream()); val head = ByteArrayOutputStream(); var m = 0
                        while (m < 4) {
                            val b = src.read(); if (b < 0) break; head.write(b)
                            m = when {
                                (m == 0 || m == 2) && b == 13 -> m + 1
                                (m == 1 || m == 3) && b == 10 -> m + 1
                                b == 13 -> 1
                                else -> 0
                            }
                        }
                        val h = head.toString("UTF-8")
                        var rem = Regex("(?i)content-length:\\s*(\\d+)").find(h)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                        val buf = ByteArray(4096)
                        while (rem > 0) { val n = src.read(buf, 0, minOf(buf.size, rem)); if (n <= 0) break; rem -= n }
                        val out = s.getOutputStream()
                        out.write(("HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n").toByteArray(Charsets.US_ASCII))
                        out.write(body); out.flush()
                    }
                }
            } catch (_: Exception) {}
        }.apply { isDaemon = true }.start()
        return ss
    }
    private fun sendAndWait(loop: AgentLoop, sink: Sink, text: String) {
        sink.latch = CountDownLatch(1)
        val raw = loop.send(text)
        assertFalse(raw, raw.startsWith("ERROR"))
        assertTrue("等待 done 超时", sink.latch.await(15, TimeUnit.SECONDS))
    }

    /* A4：send 校验通过才 commitDraft；run 记 session_id；再次 send 追加同一会话 */
    @Test fun agentLoopSendCommitsDraftAndAppendsToSameSession() {
        openStore(EMPTY)
        val s = createForTest(appCtx, ds); val ap = AgentPrefs(appCtx, ds)
        ap.session()
        val bad = AgentLoop(ap, s, AgentHttp("test"), Sink())
        assertTrue(bad.send("发不出去").startsWith("ERROR"))
        assertEquals(0, count("agent_session")); assertTrue(ap.isDraft())
        val ss = serveSse()
        try {
            sp().edit().putString("profiles", profiles("m", ss.localPort)).putString("active", "chat").commit()
            putPref("agent.allowLan", "true")
            val sink = Sink(); val loop = AgentLoop(ap, s, AgentHttp("test"), sink)
            sendAndWait(loop, sink, "第一句话")
            val sid = ap.currentSessionId()
            assertFalse(ap.isDraft()); assertEquals(1, count("agent_session"))
            rawDb().use { db ->
                db.rawQuery("SELECT session_id FROM agent_run ORDER BY started_at ASC, id ASC", null).use { c ->
                    assertTrue(c.moveToFirst()); assertEquals(sid, c.getString(0))
                }
            }
            val h1 = JSONObject(s.historySessions(20, 0))
            assertEquals(1, h1.getInt("total"))
            assertEquals(sid, h1.getJSONArray("sessions").getJSONObject(0).getString("sessionId"))
            assertEquals("第一句话", h1.getJSONArray("sessions").getJSONObject(0).getString("title"))
            sendAndWait(loop, sink, "第二句话")
            assertEquals(1, count("agent_session"))
            rawDb().use { db ->
                db.rawQuery("SELECT COUNT(*) FROM agent_run WHERE session_id=?", arrayOf(sid)).use { c ->
                    assertTrue(c.moveToFirst()); assertEquals(2, c.getInt(0))
                }
            }
            val h2 = JSONObject(s.historySessions(20, 0))
            assertEquals(1, h2.getInt("total"))
            assertEquals(sid, h2.getJSONArray("sessions").getJSONObject(0).getString("sessionId"))
            assertEquals(4, h2.getJSONArray("sessions").getJSONObject(0).getInt("count"))
            val oldId = "s_history_old"
            ap.openSession(oldId)
            sendAndWait(loop, sink, "旧会话续聊")
            rawDb().use { db ->
                db.rawQuery("SELECT COUNT(*) FROM agent_run WHERE session_id=?", arrayOf(oldId)).use { c ->
                    assertTrue(c.moveToFirst()); assertEquals(1, c.getInt(0))
                }
            }
        } finally { ss.close() }
    }

    /* A8：openSession 恢复指针与 override；草稿改设置不落库，active 才落库 */
    @Test fun openSessionRestoresPointerAndOverridesAndDraftChangesStayInMemory() {
        openStore(EMPTY)
        sp().edit().putString("profiles", profiles("def-model")).putString("active", "chat").commit()
        val ap = AgentPrefs(appCtx, ds)
        val d1 = ap.session(); ap.setSessionModel("dm"); ap.setSessionEffort("high")
        assertEquals(0, count("agent_session")); assertEquals(0, prefCount())
        val s1 = ap.commitDraft()
        assertEquals(2, prefCount())
        val d2 = ap.newSession(); assertTrue(ap.isDraft())
        ap.setSessionModel("draft2"); assertEquals(1, count("agent_session")); assertEquals(2, prefCount())
        val s2 = ap.commitDraft(); assertEquals("draft2", ap.sessionModel(s2.sessionId))
        ap.newSession()
        val o1 = ap.openSession(s1.sessionId)
        assertEquals(s1.sessionId, o1.sessionId); assertFalse(ap.isDraft())
        rawDb().use { db ->
            db.rawQuery("SELECT session_id FROM agent_session WHERE id=1", null).use { c ->
                assertTrue(c.moveToFirst()); assertEquals(s1.sessionId, c.getString(0))
            }
        }
        assertEquals("dm", ap.sessionModel()); assertEquals("high", ap.sessionEffort())
        ap.openSession(s2.sessionId)
        assertEquals("draft2", ap.sessionModel()); assertNull(ap.sessionEffort())
        ap.openSession("unknown")
        assertNull(ap.sessionModel()); assertNull(ap.sessionEffort())
        assertEquals("def-model", ap.effectiveModel()); assertEquals("high", ap.effectiveEffort())
        assertEquals(s1.sessionId, d1.sessionId); assertTrue(d2.sessionId != s1.sessionId)
    }

    /* A9：historyTime 四分支 + 跨年昨天 + 时钟偏差；parseHistorySessions 容错 */
    @Test fun historyTimeBranchesAndParseHistorySessionsTolerance() {
        fun at(y: Int, m: Int, d: Int, h: Int, mi: Int): Long =
            Calendar.getInstance().apply { set(y, m - 1, d, h, mi, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
        val now = at(2026, 12, 22, 15, 30)
        assertEquals("09:05", historyTime(at(2026, 12, 22, 9, 5), now))
        assertEquals("昨天 23:59", historyTime(at(2026, 12, 21, 23, 59), now))
        assertEquals("03-05", historyTime(at(2026, 3, 5, 8, 0), now))
        assertEquals("2025-12-31", historyTime(at(2025, 12, 31, 23, 0), now))
        assertEquals("昨天 09:00", historyTime(at(2025, 12, 31, 9, 0), at(2026, 1, 1, 10, 0)))
        assertEquals("2027-01-02", historyTime(at(2027, 1, 2, 0, 0), now))
        val list = parseHistorySessions(
            """{"sessions":[{"sessionId":"s1","title":"t","updatedAt":5,"count":2},{"sessionId":"","title":"x"}],"total":2}"""
        )
        assertEquals(1, list.size); assertEquals(HistoryItem("s1", "t", 5L, 2), list[0])
        assertTrue(parseHistorySessions("not json").isEmpty())
        assertTrue(parseHistorySessions("{}").isEmpty())
        assertEquals("新对话", parseHistorySessions("""{"sessions":[{"sessionId":"s2"}]}""")[0].title)
    }

    /* A10：resetForHistory busy 拒绝；非 busy 清状态后可重新 loadHistory */
    @Test fun resetForHistoryClearsStateUnlessBusy() {
        val busy = AgentUiState { 1000L }
        busy.beginSend("hi", "r1")
        assertFalse(busy.resetForHistory()); assertEquals(1, busy.messages.size); assertEquals("r1", busy.runId)
        val s = AgentUiState { 1000L }
        assertEquals(1, s.loadHistory("""{"messages":[{"role":"user","content":"old","created_at":1}]}""", false))
        s.beginSend("new", "r2")
        s.onDelta("""{"runId":"r2","kind":"text","text":"答"}""")
        s.onDone("""{"runId":"r2","ok":true,"stop":"done","usage":{"in":1,"out":1,"ctx":2},"tools":[],"pending":0}""")
        s.onDegraded("""{"runId":"r2","reason":"offline","error":"断网"}""")
        s.setError("e")
        assertTrue(s.resetForHistory())
        assertTrue(s.messages.isEmpty()); assertFalse(s.historyLoaded()); assertTrue(s.historyEmpty)
        assertNull(s.meter); assertNull(s.degraded); assertNull(s.error); assertNull(s.streaming); assertNull(s.runId)
        assertEquals(1, s.loadHistory("""{"messages":[{"role":"user","content":"again","created_at":2}]}""", false))
        assertEquals("again", s.messages[0].text)
    }

    /* A11 / A12：AgentScreen 与 wiring 共享同一 prefs；顶栏「历史」按钮打开弹层空态 */
    @Test fun agentScreenSharesPrefsAndOpensHistorySheet() {
        openStore(EMPTY)
        val noop = object : AgentSink {
            override fun delta(json: String) {}; override fun done(json: String) {}
            override fun confirm(json: String) {}; override fun degraded(json: String) {}
        }
        val wiring = AgentWiring(appCtx, ds, noop)
        val screen = AgentScreen(appCtx, wiring)
        val f = AgentScreen::class.java.getDeclaredField("prefs\$delegate"); f.isAccessible = true
        val lazy = f.get(screen) as Lazy<*>; assertSame(wiring.prefs, lazy.value)
        val btn = all(screen).filterIsInstance<TextView>().firstOrNull { it.contentDescription == "历史" }
        assertNotNull(btn)
        btn!!.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        waitUntil { all(screen).filterIsInstance<TextView>().any { it.text == "还没有历史对话" } }
        assertTrue(all(screen).filterIsInstance<TextView>().any { it.text == "历史" })
    }
}
