package com.orangefish.lilcount

import com.orangefish.lilcount.agent.EffortLevel
import com.orangefish.lilcount.agent.Reasoning
import org.junit.Assert.*
import org.junit.Test

class ReasoningTest {
    @Test fun levelsParseFallbackAndLabels() {
        assertEquals(listOf("low", "medium", "high", "xhigh", "max"), EffortLevel.ORDER.map { it.key })
        assertEquals(listOf("低", "中", "高", "极高", "最大"), EffortLevel.ORDER.map { it.label })
        assertEquals(EffortLevel.MEDIUM, EffortLevel.DEFAULT)
        assertEquals(EffortLevel.HIGH, EffortLevel.parse(" HIGH ")); assertNull(EffortLevel.parse("turbo")); assertNull(EffortLevel.parse(null))
        assertEquals("medium", EffortLevel.keyOr("bogus")); assertEquals("low", EffortLevel.keyOr(null, "low")); assertEquals("中", EffortLevel.labelOf("bogus"))
    }
    @Test fun protocolMappingTable() {
        val expected = mapOf(
            "low" to Triple("low", "low", 1024), "medium" to Triple("medium", "medium", 4096),
            "high" to Triple("high", "high", 8192), "xhigh" to Triple("high", "high", 16384),
            "max" to Triple("high", "high", 32768)
        )
        for ((k, v) in expected) {
            assertEquals(v.first, Reasoning.chatEffort(k)); assertEquals(v.second, Reasoning.responsesEffort(k))
            assertEquals(v.third, Reasoning.anthropicBudget(k))
        }
        assertNull(Reasoning.chatEffort("bogus")); assertNull(Reasoning.responsesEffort("")); assertNull(Reasoning.anthropicBudget("x"))
        assertEquals(2048, Reasoning.anthropicMaxTokens("bogus", 2048)); assertEquals(2048, Reasoning.anthropicMaxTokens("low", 2048))
        assertEquals(33792, Reasoning.anthropicMaxTokens("max", 2048))
    }
    @Test fun supportedOfficialHostWhitelist() {
        assertTrue(Reasoning.supported("chat", "https://api.openai.com/v1", "m"))
        assertTrue(Reasoning.supported("responses", "https://x.openai.com/v1", "m"))
        assertTrue(Reasoning.supported("chat", "https://foo.openai.azure.com/v1", "m"))
        assertTrue(Reasoning.supported("anthropic", "https://api.anthropic.com/v1", "m"))
        assertTrue(Reasoning.supported("anthropic", "https://x.anthropic.com/v1", "m"))
        assertFalse(Reasoning.supported("chat", "https://api.deepseek.com/v1", "m"))
        assertFalse(Reasoning.supported("chat", "https://evilopenai.com/v1", "m"))
        assertFalse(Reasoning.supported("anthropic", "https://api.openai.com/v1", "m"))
        assertFalse(Reasoning.supported("chat", "not a url", "m"))
        assertFalse(Reasoning.supported("other", "https://api.openai.com/v1", "m"))
    }
}
