package com.orangefish.lilcount

import android.content.Context
import android.content.res.Configuration
import com.orangefish.lilcount.agent.AgentModels
import com.orangefish.lilcount.agent.AgentPrefs
import com.orangefish.lilcount.agent.Cancel
import com.orangefish.lilcount.ui.DEFAULT_THEME
import com.orangefish.lilcount.ui.THEME_AMBER
import com.orangefish.lilcount.ui.THEME_BLUE
import com.orangefish.lilcount.ui.normalizeTheme
import com.orangefish.lilcount.ui.themeNightMode
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Collections
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Phase 1：Agent 模型配置（多 profile / 迁移 / 掩码 / 缓存 / 网络接口）+ 外观 scheme 纯函数。 */
class S4AgentConfigTest : S2ServicesTestBase() {

    private class Req(val method: String, val path: String, val headers: Map<String, String>, val body: String)

    private class Mock : AutoCloseable {
        val ss = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        val reqs = Collections.synchronizedList(ArrayList<Req>())
        @Volatile var responder: (Req) -> Pair<Int, String> = { 200 to "{}" }
        val url: String get() = "http://127.0.0.1:${ss.localPort}/v1"

        init {
            Thread {
                while (!ss.isClosed) {
                    val s = try { ss.accept() } catch (_: Exception) { break }
                    Thread {
                        s.use { sock ->
                            try {
                                val r = read(sock)
                                reqs.add(r)
                                val resp = responder(r)
                                write(sock, resp.first, resp.second)
                            } catch (_: Exception) {
                            }
                        }
                    }.apply { isDaemon = true }.start()
                }
            }.apply { isDaemon = true }.start()
        }

        private fun read(sock: Socket): Req {
            val inp = sock.getInputStream()
            val head = ByteArrayOutputStream()
            var state = 0
            while (true) {
                val b = inp.read()
                if (b < 0) break
                head.write(b)
                state = when {
                    (state == 0 || state == 2) && b == 13 -> state + 1
                    (state == 1 || state == 3) && b == 10 -> state + 1
                    else -> if (b == 13) 1 else 0
                }
                if (state == 4) break
            }
            val lines = head.toString("UTF-8").split("\r\n")
            val parts = lines.firstOrNull()?.split(" ") ?: emptyList()
            val headers = HashMap<String, String>()
            for (i in 1 until lines.size) {
                val idx = lines[i].indexOf(':')
                if (idx > 0) headers[lines[i].substring(0, idx).trim().lowercase()] = lines[i].substring(idx + 1).trim()
            }
            val len = headers["content-length"]?.toIntOrNull() ?: 0
            val buf = ByteArray(len)
            var off = 0
            while (off < len) {
                val n = inp.read(buf, off, len - off)
                if (n <= 0) break
                off += n
            }
            return Req(parts.getOrElse(0) { "" }, parts.getOrElse(1) { "" }, headers, String(buf, 0, off, Charsets.UTF_8))
        }

        private fun write(sock: Socket, code: Int, body: String) {
            val bytes = body.toByteArray(Charsets.UTF_8)
            val out = sock.getOutputStream()
            out.write(("HTTP/1.1 $code OK\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n").toByteArray(Charsets.US_ASCII))
            out.write(bytes)
            out.flush()
        }

        override fun close() {
            try { ss.close() } catch (_: Exception) {
            }
        }
    }

    @Before
    fun resetAgentSp() {
        appCtx.getSharedPreferences("agent", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @After
    fun clearAgentSp() {
        appCtx.getSharedPreferences("agent", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun sp() = appCtx.getSharedPreferences("agent", Context.MODE_PRIVATE)

    @Test
    fun migrationKeepsLegacyValuesAndIsIdempotent() {
        sp().edit()
            .putString("key.chat", "sk-chat-1111")
            .putString("key.responses", "sk-resp-2222")
            .putString("key.anthropic", "sk-ant-3333")
            .putString("baseUrl.responses", "https://resp.example/v1/")
            .putString("baseUrl.anthropic", "http://192.168.1.50:11434/v1/")
            .putString("proto.chat", "chat").commit()
        putPref("agent.provider", "\"responses\"")
        putPref("agent.model", "\"resp-m\"")
        putPref("agent.ctxWindow", "64000")
        val ap = AgentPrefs(appCtx, ds)
        val ps = ap.profiles()
        assertEquals(3, ps.size)
        val by = ps.associateBy { it.proto }
        assertEquals("responses", ap.provider())
        assertEquals("OpenAI Chat", by["chat"]!!.name)
        assertEquals("sk-chat-1111", by["chat"]!!.key)
        assertEquals(AgentPrefs.preset("chat"), by["chat"]!!.baseUrl)
        assertEquals("sk-resp-2222", by["responses"]!!.key)
        assertEquals("https://resp.example/v1", by["responses"]!!.baseUrl)
        assertEquals("resp-m", by["responses"]!!.model)
        assertEquals(64000, by["responses"]!!.ctxWindow)
        assertEquals("", by["chat"]!!.model)
        assertEquals(128000, by["chat"]!!.ctxWindow)
        assertEquals("sk-ant-3333", by["anthropic"]!!.key)
        assertEquals("http://192.168.1.50:11434/v1", by["anthropic"]!!.baseUrl)
        assertEquals("sk-chat-1111", sp().getString("key.chat", ""))
        assertEquals("responses", sp().getString("active", ""))
        ap.saveProfile(by["chat"]!!.copy(model = "m-chat"))
        val again = ap.profiles().associateBy { it.proto }
        assertEquals("m-chat", again["chat"]!!.model)
        assertEquals("resp-m", again["responses"]!!.model)
    }

    @Test
    fun multiProfileCrudSwitchAndDelete() {
        val ap = AgentPrefs(appCtx, ds)
        val base = ap.profiles()
        val p = ap.addProfile("备用")
        assertTrue(p.id.startsWith("p_"))
        assertEquals(10, p.id.length)
        assertEquals("备用", p.name)
        assertEquals("chat", p.proto)
        assertEquals(AgentPrefs.preset("chat"), p.baseUrl)
        assertEquals(128000, p.ctxWindow)
        ap.saveProfile(
            p.copy(proto = "anthropic", key = "sk-ant-test-9876", model = "claude-x",
                baseUrl = "https://api.anthropic.com/v1/", ctxWindow = 200000)
        )
        val saved = ap.profiles().first { it.id == p.id }
        assertEquals("sk-ant-test-9876", saved.key)
        assertEquals("claude-x", saved.model)
        assertEquals(200000, saved.ctxWindow)
        assertEquals("https://api.anthropic.com/v1", saved.baseUrl)
        ap.saveProfile(saved.copy(name = "改", key = ""))
        assertEquals("sk-ant-test-9876", ap.profiles().first { it.id == p.id }.key)
        ap.renameProfile(p.id, "新名")
        assertEquals("新名", ap.profiles().first { it.id == p.id }.name)
        assertTrue(ap.setActive(p.id))
        assertEquals("anthropic", ap.provider())
        assertEquals("claude-x", ap.model())
        assertEquals(200000, ap.ctxWindow())
        assertTrue(ap.configured())
        assertEquals("anthropic", ap.text("agent.provider", ""))
        assertEquals("claude-x", ap.text("agent.model", ""))
        ap.putModelsCache(p.id, "{\"at\":1,\"models\":[],\"truncated\":false}")
        assertTrue(ap.modelsCache(p.id).contains("\"at\":1"))
        assertTrue(ap.deleteProfile(p.id))
        assertEquals("", ap.modelsCache(p.id))
        assertEquals(base.first().id, ap.profiles().first().id)
        assertEquals("chat", ap.provider())
        var list = ap.profiles()
        while (list.size > 1) {
            assertTrue(ap.deleteProfile(list.last().id))
            list = ap.profiles()
        }
        assertFalse(ap.deleteProfile(ap.profiles().first().id))
        assertEquals(1, ap.profiles().size)
    }

    @Test
    fun settingsJsonCompatibilityAndMask() {
        val ap = AgentPrefs(appCtx, ds)
        val p = ap.activeProfile()
        ap.saveProfile(p.copy(key = "sk-super-secret-3456", model = "gpt-test", ctxWindow = 64000))
        ap.setActive(p.id)
        val raw = ap.settingsJson()
        val o = JSONObject(raw)
        assertEquals("chat", o.getString("active"))
        assertEquals("gpt-test", o.getString("model"))
        assertTrue(o.getBoolean("configured"))
        assertEquals(64000, o.getInt("ctxWindow"))
        val provs = o.getJSONArray("providers")
        assertEquals(3, provs.length())
        assertEquals("chat", provs.getJSONObject(0).getString("id"))
        assertTrue(provs.getJSONObject(0).getBoolean("hasKey"))
        assertEquals("3456", provs.getJSONObject(0).getString("tail"))
        assertFalse(raw.contains("sk-super-secret-3456"))
        val profs = o.getJSONArray("profiles")
        assertEquals(3, profs.length())
        val pj = profs.getJSONObject(0)
        assertTrue(pj.getBoolean("hasKey"))
        assertEquals("3456", pj.getString("tail"))
        assertFalse(pj.has("key"))
        assertEquals(p.id, o.getString("activeProfileId"))
        assertEquals("", ap.maskKey(""))
        assertEquals("sk-****", ap.maskKey("1234"))
        assertEquals("sk-****5678", ap.maskKey("sk-12345678"))
        assertFalse(p.copy(key = "sk-secret-abcdef").toString().contains("sk-secret-abcdef"))
        assertTrue(p.copy(key = "sk-secret-abcdef").toString().contains("cdef"))
    }

    @Test
    fun saveSettingsJsonMapsThreeProtocolSlots() {
        val ap = AgentPrefs(appCtx, ds)
        val r1 = JSONObject(ap.saveSettingsJson(
            """{"provider":"chat","key":"sk-chat-key-1111","baseUrl":"https://api.openai.com/v1/","model":"gpt-4o","ctxWindow":32000,"timeoutMs":30000,"maxTokens":1024,"vector":true,"proactive":false,"consent":true,"allowLan":false,"callName":"小账"}"""
        ))
        assertTrue(r1.getBoolean("ok"))
        assertTrue(r1.has("mirror"))
        assertEquals("chat", ap.provider())
        assertTrue(ap.configured())
        assertEquals(32000, ap.ctxWindow())
        assertEquals(30000, ap.timeoutMs())
        assertEquals(1024, ap.maxTokens())
        val chat = ap.activeProfile()
        assertEquals("sk-chat-key-1111", chat.key)
        assertEquals("gpt-4o", chat.model)
        assertEquals("https://api.openai.com/v1", chat.baseUrl)
        assertEquals("true", ap.text("agent.vector", "false"))
        assertEquals("false", ap.text("agent.proactive", "true"))
        assertEquals("小账", ap.text("agent.callName", ""))

        ap.saveSettingsJson("""{"provider":"responses","key":"sk-resp-key-2222","baseUrl":"","model":"r-model","ctxWindow":48000}""")
        assertEquals("responses", ap.provider())
        assertEquals("r-model", ap.model())
        assertEquals(48000, ap.ctxWindow())
        val resp = ap.activeProfile()
        assertEquals(AgentPrefs.preset("responses"), resp.baseUrl)
        assertEquals("sk-resp-key-2222", resp.key)

        ap.saveSettingsJson("""{"provider":"anthropic","key":"sk-key-ant-3333","model":"claude","ctxWindow":200000}""")
        assertEquals("anthropic", ap.provider())
        assertEquals("claude", ap.model())
        assertEquals(200000, ap.ctxWindow())
        val ant = ap.activeProfile()
        assertEquals(AgentPrefs.preset("anthropic"), ant.baseUrl)
        assertEquals("sk-key-ant-3333", ant.key)
        assertEquals(3, ap.profiles().size)

        val s = ap.settingsJson()
        for (secret in listOf("sk-chat-key-1111", "sk-resp-key-2222", "sk-key-ant-3333")) {
            assertFalse(s.contains(secret))
        }
        val o = JSONObject(s)
        val pr = o.getJSONArray("providers")
        assertTrue(pr.getJSONObject(0).getBoolean("hasKey"))
        assertEquals("1111", pr.getJSONObject(0).getString("tail"))
        assertTrue(pr.getJSONObject(1).getBoolean("hasKey"))
        assertEquals("2222", pr.getJSONObject(1).getString("tail"))
        assertTrue(pr.getJSONObject(2).getBoolean("hasKey"))
        assertEquals("3333", pr.getJSONObject(2).getString("tail"))
        assertEquals("anthropic", o.getString("active"))
        assertEquals("claude", o.getString("model"))
        assertTrue(o.getBoolean("configured"))

        ap.saveSettingsJson("""{"provider":"anthropic","clearKey":true}""")
        assertEquals("", ap.activeProfile().key)
        assertFalse(ap.configured())
        assertTrue(ap.saveSettingsJson("""{"provider":"nope"}""").startsWith("ERROR E_SYNTAX"))
    }

    @Test
    fun parseModelsAndCtxWindowSelection() {
        val a = AgentModels.parseModels(
            """{"data":[{"id":"m1","context_length":128000},{"id":"m2","context_window":64000},{"id":"m3","max_context_length":32000},{"id":"m4","max_input_tokens":16000},{"id":"m5","input_token_limit":8000},{"id":"m6","top_provider":{"context_length":4000}},{"id":"m1","context_length":1}]}"""
        )!!
        assertEquals(listOf("m1", "m2", "m3", "m4", "m5", "m6"), a.map { it.id })
        assertEquals(listOf(128000, 64000, 32000, 16000, 8000, 4000), a.map { it.ctx })
        val b = AgentModels.parseModels("""{"models":[{"model":"x"},{"name":"y"}]}""")!!
        assertEquals(listOf("x" to 0, "y" to 0), b.map { it.id to it.ctx })
        assertNull(AgentModels.parseModels("""{"foo":1}"""))
        assertNull(AgentModels.parseModels("not json"))
        assertEquals(7, AgentModels.ctxWindowForSelection(0, 7))
        assertEquals(2000, AgentModels.ctxWindowForSelection(500, 128000))
        assertEquals(128000, AgentModels.ctxWindowForSelection(128000, 64000))
        assertEquals(2000000, AgentModels.ctxWindowForSelection(3000000, 128000))
    }

    @Test
    fun mockFetchModelsShapesAndAnthropicPagination() {
        Mock().use { m ->
            m.responder = { r ->
                when {
                    r.path.startsWith("/v1/models") && r.headers["x-api-key"] == "ant-key" && r.path.contains("after_id=c2") ->
                        200 to """{"data":[{"id":"c2","context_length":1000},{"id":"c3","context_window":2000}],"has_more":false}"""
                    r.path.startsWith("/v1/models") && r.headers["x-api-key"] == "ant-key" ->
                        200 to """{"data":[{"id":"c1","max_input_tokens":4000},{"id":"c2","context_length":1000}],"has_more":true,"last_id":"c2"}"""
                    else -> 200 to """{"data":[{"id":"gpt-4o","context_length":128000}]}"""
                }
            }
            val chat = JSONObject(AgentModels.fetchModels("chat", m.url, "sk-chat-key", true))
            assertTrue(chat.getBoolean("ok"))
            assertEquals(1, chat.getJSONArray("models").length())
            assertEquals("gpt-4o", chat.getJSONArray("models").getJSONObject(0).getString("id"))
            assertEquals(128000, chat.getJSONArray("models").getJSONObject(0).getInt("ctx"))
            assertFalse(chat.getBoolean("truncated"))
            val r0 = m.reqs[0]
            assertEquals("GET", r0.method)
            assertEquals("/v1/models", r0.path)
            assertEquals("Bearer sk-chat-key", r0.headers["authorization"])
            assertNull(r0.headers["x-api-key"])

            val resp = JSONObject(AgentModels.fetchModels("responses", m.url, "sk-resp-key", true))
            assertTrue(resp.getBoolean("ok"))
            assertEquals("Bearer sk-resp-key", m.reqs[1].headers["authorization"])

            val ant = JSONObject(AgentModels.fetchModels("anthropic", m.url, "ant-key", true))
            assertTrue(ant.getBoolean("ok"))
            val arr = ant.getJSONArray("models")
            assertEquals(listOf("c1", "c2", "c3"), (0 until arr.length()).map { arr.getJSONObject(it).getString("id") })
            assertEquals(4000, arr.getJSONObject(0).getInt("ctx"))
            assertFalse(ant.getBoolean("truncated"))
            val a0 = m.reqs[2]
            val a1 = m.reqs[3]
            assertEquals("/v1/models?limit=1000", a0.path)
            assertEquals("/v1/models?limit=1000&after_id=c2", a1.path)
            assertEquals("ant-key", a0.headers["x-api-key"])
            assertEquals("2023-06-01", a0.headers["anthropic-version"])

            val before = m.reqs.size
            val denied = JSONObject(AgentModels.fetchModels("chat", m.url, "k", false))
            assertFalse(denied.getBoolean("ok"))
            assertEquals("network", denied.getString("kind"))
            assertEquals(before, m.reqs.size)
        }
    }

    @Test
    fun mockTestModelAndEmbeddingShapes() {
        Mock().use { m ->
            m.responder = { r ->
                when (r.path) {
                    "/v1/chat/completions" -> 200 to """{"choices":[{"message":{"content":[{"type":"text","text":"po"},{"type":"text","text":"ng"}]}}]}"""
                    "/v1/responses" -> 200 to """{"output":[{"content":[{"type":"output_text","text":"po"}]},{"content":[{"text":"ng"}]}]}"""
                    "/v1/messages" -> 200 to """{"content":[{"type":"text","text":"po"},{"type":"text","text":"ng"}]}"""
                    "/v1/embeddings" -> 200 to """{"data":[{"embedding":[0.1,0.2,0.3,0.4]}]}"""
                    else -> 404 to """{"error":{"message":"nope"}}"""
                }
            }
            val chat = JSONObject(AgentModels.testModel("chat", m.url, "sk-1", "m-chat", true))
            assertTrue(chat.getBoolean("ok"))
            assertEquals("pong", chat.getString("text"))
            assertTrue(chat.has("ms"))
            val cr = m.reqs[0]
            assertEquals("POST", cr.method)
            assertEquals("/v1/chat/completions", cr.path)
            assertEquals("Bearer sk-1", cr.headers["authorization"])
            val cb = JSONObject(cr.body)
            assertEquals("m-chat", cb.getString("model"))
            assertEquals(8, cb.getInt("max_tokens"))
            assertFalse(cb.getBoolean("stream"))
            assertFalse(cb.has("tools"))
            assertEquals("ping", cb.getJSONArray("messages").getJSONObject(0).getString("content"))

            val resp = JSONObject(AgentModels.testModel("responses", m.url, "sk-2", "m-resp", true))
            assertTrue(resp.getBoolean("ok"))
            assertEquals("pong", resp.getString("text"))
            val rr = m.reqs[1]
            assertEquals("/v1/responses", rr.path)
            val rb = JSONObject(rr.body)
            assertEquals("m-resp", rb.getString("model"))
            assertEquals("ping", rb.getString("input"))
            assertEquals(16, rb.getInt("max_output_tokens"))
            assertFalse(rb.getBoolean("stream"))
            assertFalse(rb.has("tools"))

            val ant = JSONObject(AgentModels.testModel("anthropic", m.url, "ant-key", "m-ant", true))
            assertTrue(ant.getBoolean("ok"))
            assertEquals("pong", ant.getString("text"))
            val ar = m.reqs[2]
            assertEquals("/v1/messages", ar.path)
            assertEquals("ant-key", ar.headers["x-api-key"])
            assertEquals("2023-06-01", ar.headers["anthropic-version"])
            val ab = JSONObject(ar.body)
            assertEquals("m-ant", ab.getString("model"))
            assertEquals(8, ab.getInt("max_tokens"))
            assertFalse(ab.has("stream"))
            assertFalse(ab.has("tools"))

            val emb = JSONObject(AgentModels.testEmbedding(m.url, "sk-emb", "text-emb", true))
            assertTrue(emb.getBoolean("ok"))
            assertEquals(4, emb.getInt("dim"))
            val er = m.reqs[3]
            assertEquals("/v1/embeddings", er.path)
            assertEquals("Bearer sk-emb", er.headers["authorization"])
            val eb = JSONObject(er.body)
            assertEquals("text-emb", eb.getString("model"))
            assertEquals("ping", eb.getJSONArray("input").getString(0))

            val before = m.reqs.size
            val empty = JSONObject(AgentModels.testModel("chat", m.url, "sk-1", "", true))
            assertFalse(empty.getBoolean("ok"))
            assertEquals(0, empty.getInt("status"))
            assertEquals("先填模型名", empty.getString("message"))
            assertEquals(before, m.reqs.size)
            assertEquals("network", JSONObject(AgentModels.testModel("chat", m.url, "k", "m", false)).getString("kind"))
            assertEquals("network", JSONObject(AgentModels.testEmbedding(m.url, "k", "m", false)).getString("kind"))
            assertEquals(before, m.reqs.size)
        }
    }

    @Test
    fun httpFailureClassificationCancelAndTimeout() {
        Mock().use { m ->
            for ((code, kind) in listOf(401 to "auth", 403 to "forbidden", 404 to "not_found", 429 to "rate_limit", 500 to "http")) {
                m.responder = { _ -> code to """{"error":{"message":"provider says $code"}}""" }
                val o = JSONObject(AgentModels.fetchModels("chat", m.url, "bad", true))
                assertFalse(o.getBoolean("ok"))
                assertEquals(kind, o.getString("kind"))
                assertEquals(code, o.getInt("status"))
                assertTrue(o.getString("message").contains("provider says $code"))
            }
            m.responder = { _ -> 502 to "upstream bad" }
            val e = JSONObject(AgentModels.fetchModels("chat", m.url, "bad", true))
            assertEquals("http", e.getString("kind"))
            assertEquals("upstream bad", e.getString("message"))

            m.responder = { _ -> 200 to "not json" }
            assertEquals("parse", JSONObject(AgentModels.fetchModels("chat", m.url, "bad", true)).getString("kind"))

            m.responder = { _ -> 401 to """{"error":{"message":"bad key"}}""" }
            val tm = JSONObject(AgentModels.testModel("chat", m.url, "bad", "m", true))
            assertEquals("auth", tm.getString("kind"))
            assertEquals(401, tm.getInt("status"))
            val c = Cancel().apply { cancelled = true }
            assertEquals("cancelled", JSONObject(AgentModels.fetchModels("chat", m.url, "bad", true, c)).getString("kind"))
        }
        Mock().use { m ->
            m.responder = { _ -> Thread.sleep(1500); 200 to "{}" }
            val t0 = System.currentTimeMillis()
            val o = JSONObject(AgentModels.testModel("chat", m.url, "k", "m", true, 300))
            assertFalse(o.getBoolean("ok"))
            assertEquals("timeout", o.getString("kind"))
            assertTrue(System.currentTimeMillis() - t0 < 1400)
        }
    }

    @Test
    fun testModelWritesNoTables() {
        Mock().use { m ->
            m.responder = { _ -> 200 to """{"choices":[{"message":{"content":"pong"}}]}""" }
            val beforeMsg = count("agent_msg")
            val beforeRun = count("agent_run")
            assertTrue(JSONObject(AgentModels.testModel("chat", m.url, "k", "m", true)).getBoolean("ok"))
            assertEquals(beforeMsg, count("agent_msg"))
            assertEquals(beforeRun, count("agent_run"))
        }
    }

    @Test
    fun themeNormalizeAndNightMode() {
        assertEquals(THEME_BLUE, DEFAULT_THEME)
        for (raw in listOf("light", "dark", "auto", "", null, "other")) assertEquals(THEME_BLUE, normalizeTheme(raw))
        assertEquals(THEME_BLUE, normalizeTheme("blue"))
        assertEquals(THEME_AMBER, normalizeTheme("amber"))
        val base = Configuration.UI_MODE_NIGHT_YES or 0x100
        assertEquals(Configuration.UI_MODE_NIGHT_NO or 0x100, themeNightMode("light", base) and (Configuration.UI_MODE_NIGHT_MASK or 0x100))
        assertEquals(Configuration.UI_MODE_NIGHT_NO or 0x100, themeNightMode("blue", base))
        assertEquals(Configuration.UI_MODE_NIGHT_NO or 0x100, themeNightMode("dark", base))
        assertEquals(Configuration.UI_MODE_NIGHT_YES or 0x100, themeNightMode("amber", Configuration.UI_MODE_NIGHT_NO or 0x100))
    }
}
