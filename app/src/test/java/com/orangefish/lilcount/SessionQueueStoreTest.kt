package com.orangefish.lilcount

import android.content.Context
import com.orangefish.lilcount.agent.AgentPrefs
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

@RunWith(RobolectricTestRunner::class) @Config(sdk = [34]) @SQLiteMode(SQLiteMode.Mode.NATIVE)
class SessionQueueStoreTest : S2TestBase() {
    private fun sp() = appCtx.getSharedPreferences("agent", Context.MODE_PRIVATE)
    @Before fun setUp() { appCtx = RuntimeEnvironment.getApplication(); wipe(); sp().edit().clear().commit() }
    @After fun tearDown() { closeStore(); wipe(); sp().edit().clear().commit() }
    @Test fun sessionSingleRowNullOverridesRestartAndNewSession() {
        openStore(EMPTY)
        val ap = AgentPrefs(appCtx, ds)
        val s = ap.session()
        assertEquals(0, count("agent_session")); assertTrue(s.sessionId.startsWith("s"))
        assertNull(s.modelOverride); assertNull(s.effortOverride)
        assertNull(ap.sessionModel(s.sessionId)); assertNull(ap.sessionEffort(s.sessionId)); assertEquals(s.sessionId, ap.currentSessionId())
        val committed = ap.commitDraft()
        assertEquals(s.sessionId, committed.sessionId); assertEquals(1, count("agent_session"))
        rawDb().use { db -> db.rawQuery("SELECT session_id, model, effort FROM agent_session WHERE id=1", null).use { c ->
            assertTrue(c.moveToFirst()); assertEquals(s.sessionId, c.getString(0)); assertTrue(c.isNull(1)); assertTrue(c.isNull(2))
        } }
        ap.setSessionModel("m-ov"); ap.setSessionEffort("high")
        val re = AgentPrefs(appCtx, ds)
        assertEquals("m-ov", re.sessionModel(s.sessionId)); assertEquals("high", re.sessionEffort(s.sessionId)); assertEquals(1, count("agent_session"))
        val ns = re.newSession()
        assertNotEquals(s.sessionId, ns.sessionId); assertNull(ns.modelOverride); assertNull(ns.effortOverride)
        assertNull(re.sessionModel(ns.sessionId)); assertNull(re.sessionEffort(ns.sessionId)); assertEquals(1, count("agent_session")); assertTrue(re.queue().isEmpty())
    }
    @Test fun queueOrderRemoveRestartAndBlankIgnored() {
        openStore(EMPTY)
        val ap = AgentPrefs(appCtx, ds)
        val q1 = ap.enqueue("  first  "); val q2 = ap.enqueue("second"); val q3 = ap.enqueue("third")
        assertTrue(q1.id.startsWith("q")); assertTrue(q2.id.startsWith("q")); assertTrue(q3.id.startsWith("q"))
        assertEquals(listOf("first", "second", "third"), ap.queue().map { it.text }); assertEquals(q1.id, ap.queue().first().id)
        assertEquals("", ap.enqueue("   ").id); assertEquals(3, ap.queue().size)
        val restarted = AgentPrefs(appCtx, ds)
        assertEquals(listOf("first", "second", "third"), restarted.queue().map { it.text })
        assertTrue(restarted.removeQueued(q2.id)); assertFalse(restarted.removeQueued("q9999"))
        assertEquals(listOf("first", "third"), AgentPrefs(appCtx, ds).queue().map { it.text })
        assertTrue(restarted.clearQueue()); assertTrue(AgentPrefs(appCtx, ds).queue().isEmpty())
    }
    @Test fun nullDataStoreDoesNotCrash() {
        val ap = AgentPrefs(appCtx, null)
        val s = ap.session()
        assertTrue(s.sessionId.startsWith("s")); assertNull(ap.sessionModel(s.sessionId)); assertNull(ap.sessionEffort(s.sessionId))
        assertEquals("", ap.defaultModel()); assertEquals("medium", ap.defaultEffort())
        assertTrue(ap.queue().isEmpty()); assertEquals("", ap.enqueue("x").id); assertTrue(ap.queue().isEmpty())
        assertFalse(ap.removeQueued("q1")); assertFalse(ap.clearQueue()); assertEquals("m", ap.setSessionModel("m").modelOverride)
    }
}
