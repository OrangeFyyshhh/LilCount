package com.orangefish.lilcount

import android.content.Context
import com.orangefish.lilcount.agent.AgentPrefs
import com.orangefish.lilcount.agent.CachedModel
import java.io.*
import java.net.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*

class AgentPrefsV5Test : S2ServicesTestBase() {
    private fun sp() = appCtx.getSharedPreferences("agent", Context.MODE_PRIVATE)
    @Before fun clearAgent() { sp().edit().clear().commit() }
    @After fun clearAgentAfter() { sp().edit().clear().commit() }
    private fun legacyProfiles() {
        val arr = JSONArray().put(
            JSONObject().put("id", "chat").put("name", "Chat").put("proto", "chat")
                .put("baseUrl", "https://api.openai.com/v1").put("key", "sk-secret-key")
                .put("model", "def-model").put("ctxWindow", 128000)
        )
        sp().edit().putString("profiles", arr.toString()).putString("active", "chat").commit()
    }
    @Test fun legacyProfilesDefaultEffortAndSaveIndependently() {
        legacyProfiles()
        val ap = AgentPrefs(appCtx, ds)
        assertEquals("medium", ap.profiles().single().defaultEffort); assertEquals("medium", ap.defaultEffort())
        val p = ap.profiles().single()
        assertTrue(ap.saveProfile(p.copy(defaultEffort = "low"))); assertEquals("low", ap.profiles().single().defaultEffort)
        val b = ap.addProfile("B"); assertTrue(ap.saveProfile(b.copy(defaultEffort = "xhigh")))
        val byId = ap.profiles().associateBy { it.id }
        assertEquals("low", byId[p.id]!!.defaultEffort); assertEquals("xhigh", byId[b.id]!!.defaultEffort)
        assertTrue(ap.saveProfile(p.copy(defaultEffort = "bogus"))); assertEquals("low", ap.profiles().first { it.id == p.id }.defaultEffort)
        val re = AgentPrefs(appCtx, ds).profiles().associateBy { it.id }
        assertEquals("low", re[p.id]!!.defaultEffort); assertEquals("xhigh", re[b.id]!!.defaultEffort)
        assertFalse(byId[p.id]!!.toString().contains("sk-secret-key"))
    }
    @Test fun sessionOverridesFallbackRestartAndProfileReset() {
        legacyProfiles()
        val ap = AgentPrefs(appCtx, ds); val p = ap.profiles().single()
        ap.saveProfile(p.copy(model = "def-model", defaultEffort = "high"))
        val s0 = ap.commitDraft()
        assertNull(ap.sessionModel(s0.sessionId)); assertNull(ap.sessionEffort(s0.sessionId))
        assertEquals("def-model", ap.effectiveModel(s0.sessionId)); assertEquals("high", ap.effectiveEffort(s0.sessionId))
        ap.setSessionModel("ov-model"); ap.setSessionEffort("low")
        val re = AgentPrefs(appCtx, ds)
        assertEquals("ov-model", re.sessionModel(s0.sessionId)); assertEquals("low", re.sessionEffort(s0.sessionId))
        assertEquals("ov-model", re.effectiveModel(s0.sessionId)); assertEquals("low", re.effectiveEffort(s0.sessionId))
        assertEquals("def-model", re.effectiveModel()); assertEquals("high", re.effectiveEffort())
        re.openSession(s0.sessionId)
        assertEquals("low", re.setSessionEffort("bogus").effortOverride)
        re.setSessionModel("   "); assertNull(re.sessionModel()); assertEquals("def-model", re.effectiveModel())
        re.setSessionEffort(null); assertNull(re.sessionEffort()); assertEquals("high", re.effectiveEffort())
        val cur = re.profiles().single(); re.saveProfile(cur.copy(model = "def2", defaultEffort = "max"))
        assertNull(re.sessionModel()); assertEquals("def2", re.effectiveModel()); assertEquals("max", re.effectiveEffort())
        re.setSessionModel("ov2"); re.setSessionEffort("low"); re.saveProfile(cur.copy(model = "def3", defaultEffort = "high"))
        assertEquals("ov2", re.effectiveModel()); assertEquals("low", re.effectiveEffort())
        val cleared = re.clearSessionOverrides()
        assertNull(cleared.modelOverride); assertNull(cleared.effortOverride)
        assertEquals("def3", re.effectiveModel()); assertEquals("high", re.effectiveEffort())
        val ns = re.newSession()
        assertNotEquals(s0.sessionId, ns.sessionId); assertNull(ns.modelOverride); assertNull(ns.effortOverride)
        re.setSessionModel("ov3"); re.setSessionEffort("medium")
        re.enqueue("old-queue"); assertEquals(1, re.queue().size)
        val b = re.addProfile("B"); re.saveProfile(b.copy(model = "b-model", defaultEffort = "low")); assertTrue(re.setActive(b.id))
        assertTrue(re.queue().isEmpty())
        val switched = re.session()
        assertEquals(b.id, switched.profileId); assertNotEquals(ns.sessionId, switched.sessionId)
        assertNull(switched.modelOverride); assertNull(switched.effortOverride)
        assertEquals("b-model", re.effectiveModel()); assertEquals("low", re.effectiveEffort())
    }
    private fun serveModels(code: Int, body: String): ServerSocket {
        val ss = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        Thread {
            try {
                ss.accept().use { sock ->
                    val src = BufferedInputStream(sock.getInputStream()); val head = ByteArrayOutputStream()
                    while (true) {
                        val b = src.read(); if (b < 0) break; head.write(b)
                        if (head.size() >= 4 && head.toString("UTF-8").endsWith("\r\n\r\n")) break
                    }
                    var rem = Regex("(?i)content-length:\\s*(\\d+)").find(head.toString("UTF-8"))?.groupValues?.get(1)?.toIntOrNull() ?: 0
                    val buf = ByteArray(4096)
                    while (rem > 0) { val n = src.read(buf, 0, minOf(buf.size, rem)); if (n <= 0) break; rem -= n }
                    val bytes = body.toByteArray(Charsets.UTF_8); val out = sock.getOutputStream()
                    out.write(("HTTP/1.1 $code OK\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n").toByteArray(Charsets.US_ASCII))
                    out.write(bytes); out.flush()
                }
            } catch (_: Exception) {}
        }.apply { isDaemon = true }.start()
        return ss
    }
    @Test fun cachedModelsParseAndPullSuccessFailure() {
        legacyProfiles(); putPref("agent.allowLan", "true")
        val ap = AgentPrefs(appCtx, ds)
        assertTrue(ap.cachedModels().isEmpty())
        ap.putModelsCache("chat", "not json"); assertTrue(ap.cachedModels("chat").isEmpty())
        ap.putModelsCache("chat", """{"at":1,"models":[{"id":"a","ctx":10},{"id":"","ctx":1},{"id":"a","ctx":20},{"id":"b","ctx":0}],"truncated":false}""")
        assertEquals(listOf(CachedModel("a", 10), CachedModel("b", 0)), ap.cachedModels("chat"))
        assertEquals(listOf(CachedModel("a", 10), CachedModel("b", 0)), ap.cachedModels())
        ap.putModelsCache("other", """{"models":[{"id":"z","ctx":1}]}""")
        assertEquals(listOf("a", "b"), ap.cachedModels("chat").map { it.id })
        val p = ap.activeProfile()
        val okServer = serveModels(200, """{"data":[{"id":"m1","context_length":32000},{"id":"m2"}]}""")
        try {
            ap.saveProfile(p.copy(baseUrl = "http://127.0.0.1:${okServer.localPort}/v1"))
            val raw = ap.pullModels(); assertTrue(raw, JSONObject(raw).getBoolean("ok"))
            assertEquals(listOf(CachedModel("m1", 32000), CachedModel("m2", 0)), ap.cachedModels())
            assertFalse(ap.modelsCache("chat").contains("sk-secret-key"))
        } finally { okServer.close() }
        val before = ap.cachedModels()
        val badServer = serveModels(500, """{"error":{"message":"boom"}}""")
        try {
            ap.saveProfile(ap.activeProfile().copy(baseUrl = "http://127.0.0.1:${badServer.localPort}/v1"))
            val raw = ap.pullModels()
            assertFalse(JSONObject(raw).getBoolean("ok")); assertFalse(raw.contains("sk-secret-key")); assertEquals(before, ap.cachedModels())
        } finally { badServer.close() }
    }
}
