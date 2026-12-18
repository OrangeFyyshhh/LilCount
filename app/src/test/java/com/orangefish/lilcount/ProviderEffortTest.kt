package com.orangefish.lilcount

import com.orangefish.lilcount.agent.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class) @Config(sdk = [34])
class ProviderEffortTest {
    private fun req(effort: String = "", baseUrl: String = "", maxTokens: Int = 2048) = ChatRequest(
        "m1", "SYS", listOf(Turn("user", "你好")), maxTokens, 0.3, "run", "D", ToolRunner.SCHEMA, effort, baseUrl
    )
    @Test fun chatAndResponsesFiveLevels() {
        val chat = mapOf("low" to "low", "medium" to "medium", "high" to "high", "xhigh" to "high", "max" to "high")
        for ((k, expected) in chat) {
            assertEquals(expected, JSONObject(ProviderChat().body(req(k, "https://api.openai.com/v1"))).getString("reasoning_effort"))
            assertEquals(expected, JSONObject(ProviderResponses().body(req(k, "https://api.openai.com/v1"))).getJSONObject("reasoning").getString("effort"))
        }
    }
    @Test fun anthropicFiveLevelsBudgetMaxTokensTemperature() {
        val budgets = mapOf("low" to 1024, "medium" to 4096, "high" to 8192, "xhigh" to 16384, "max" to 32768)
        for ((k, b) in budgets) {
            val o = JSONObject(ProviderAnthropic().body(req(k, "https://api.anthropic.com/v1")))
            val th = o.getJSONObject("thinking")
            assertEquals("enabled", th.getString("type")); assertEquals(b, th.getInt("budget_tokens"))
            assertTrue(o.getInt("max_tokens") > b); assertEquals(b + 1024, o.getInt("max_tokens"))
            assertEquals(1.0, o.getDouble("temperature"), 0.0)
        }
        assertEquals(40000, JSONObject(ProviderAnthropic().body(req("max", "https://api.anthropic.com/v1", 40000))).getInt("max_tokens"))
    }
    @Test fun unsupportedVendorOmitsAllEffortFields() {
        val url = "https://api.deepseek.com/v1"
        assertFalse(JSONObject(ProviderChat().body(req("high", url))).has("reasoning_effort"))
        assertFalse(JSONObject(ProviderResponses().body(req("high", url))).has("reasoning"))
        val a = JSONObject(ProviderAnthropic().body(req("high", url)))
        assertFalse(a.has("thinking")); assertEquals(2048, a.getInt("max_tokens")); assertEquals(0.3, a.getDouble("temperature"), 0.0)
    }
    @Test fun emptyEffortKeepsLegacyRequestBody() {
        val base = req()
        for (p in listOf(ProviderChat(), ProviderResponses(), ProviderAnthropic())) {
            assertEquals(p.body(base), p.body(req("", "https://api.openai.com/v1")))
        }
        assertEquals(ProviderChat().body(base), ProviderChat().body(req("", "https://api.anthropic.com/v1")))
    }
    @Test fun anthropicThinkingAndSignatureDeltasProduceNoText() {
        val p = ProviderAnthropic(); p.reset()
        assertTrue(p.onEvent(SseReader.Event(null, """{"type":"content_block_start","index":0,"content_block":{"type":"thinking"}}""")).isEmpty())
        assertTrue(p.onEvent(SseReader.Event(null, """{"type":"content_block_delta","index":0,"delta":{"type":"thinking_delta","thinking":"想"}}""")).isEmpty())
        assertTrue(p.onEvent(SseReader.Event(null, """{"type":"content_block_delta","index":0,"delta":{"type":"signature_delta","signature":"x"}}""")).isEmpty())
        val txt = p.onEvent(SseReader.Event(null, """{"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"好"}}"""))
        assertEquals(listOf("好"), txt.filterIsInstance<Delta.Text>().map { it.s })
    }
}
