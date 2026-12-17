package com.orangefish.lilcount

import com.orangefish.lilcount.agent.ChatRequest
import com.orangefish.lilcount.agent.Delta
import com.orangefish.lilcount.agent.Provider
import com.orangefish.lilcount.agent.ProviderAnthropic
import com.orangefish.lilcount.agent.ProviderChat
import com.orangefish.lilcount.agent.ProviderResponses
import com.orangefish.lilcount.agent.SseReader
import com.orangefish.lilcount.agent.ToolCall
import com.orangefish.lilcount.agent.ToolRunner
import com.orangefish.lilcount.agent.Turn
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** spec-s2-runtime.md §3：三协议请求形状 / 事件归一 / 路径拼接。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class S2ProviderTest {

    private fun req(turns: List<Turn> = listOf(Turn("user", "你好"))) = ChatRequest(
        model = "m1",
        system = "SYS",
        turns = turns,
        maxTokens = 2048,
        toolName = "run",
        toolDesc = "DESC",
        toolSchema = ToolRunner.SCHEMA
    )

    private fun ev(data: String, name: String? = null) = SseReader.Event(name, data)

    /* ---------------- 请求形状 ---------------- */

    @Test
    fun `chat 请求带 messages 系统消息与 max_tokens`() {
        val b = JSONObject(ProviderChat().body(req()))
        assertEquals("m1", b.getString("model"))
        assertTrue(b.getBoolean("stream"))
        assertEquals(2048, b.getInt("max_tokens"))
        assertEquals("system", b.getJSONArray("messages").getJSONObject(0).getString("role"))
        assertEquals("SYS", b.getJSONArray("messages").getJSONObject(0).getString("content"))
        assertEquals("function", b.getJSONArray("tools").getJSONObject(0).getString("type"))
        assertEquals(
            "run",
            b.getJSONArray("tools").getJSONObject(0).getJSONObject("function").getString("name")
        )
    }

    @Test
    fun `responses 请求用 instructions 与扁平 tools`() {
        val b = JSONObject(ProviderResponses().body(req()))
        assertEquals("SYS", b.getString("instructions"))
        assertTrue(b.has("input"))
        assertFalse(b.has("messages"))
        assertEquals(2048, b.getInt("max_output_tokens"))
        val t = b.getJSONArray("tools").getJSONObject(0)
        assertEquals("function", t.getString("type"))
        assertEquals("run", t.getString("name"))
        assertTrue(t.has("parameters"))
    }

    @Test
    fun `anthropic 请求必带 max_tokens 与顶层 system`() {
        val b = JSONObject(ProviderAnthropic().body(req()))
        assertEquals("SYS", b.getString("system"))
        assertEquals(2048, b.getInt("max_tokens"))
        assertEquals("run", b.getJSONArray("tools").getJSONObject(0).getString("name"))
        assertTrue(b.getJSONArray("tools").getJSONObject(0).has("input_schema"))
    }

    @Test
    fun `anthropic 合并相邻同角色消息`() {
        val b = JSONObject(
            ProviderAnthropic().body(
                req(listOf(Turn("user", "a"), Turn("user", "b"), Turn("assistant", "c")))
            )
        )
        val msgs = b.getJSONArray("messages")
        assertEquals(2, msgs.length())
        assertEquals("user", msgs.getJSONObject(0).getString("role"))
        assertEquals("assistant", msgs.getJSONObject(1).getString("role"))
    }

    @Test
    fun `anthropic 把 tool_result 归到紧邻 user 消息`() {
        val turns = listOf(
            Turn("user", "问"),
            Turn("assistant", "", listOf(ToolCall("c1", "run", "{\"cmd\":\"sql \\\"select 1\\\"\"}"))),
            Turn("tool", "{\"rows\":[]}", toolCallId = "c1", toolName = "run")
        )
        val msgs = JSONObject(ProviderAnthropic().body(req(turns))).getJSONArray("messages")
        assertEquals(3, msgs.length())
        val last = msgs.getJSONObject(2)
        assertEquals("user", last.getString("role"))
        val blocks = last.getJSONArray("content")
        assertEquals("tool_result", blocks.getJSONObject(0).getString("type"))
        assertEquals("c1", blocks.getJSONObject(0).getString("tool_use_id"))
    }

    @Test
    fun `chat 回传工具结果用 role tool`() {
        val turns = listOf(
            Turn("assistant", "", listOf(ToolCall("c1", "run", "{}"))),
            Turn("tool", "{\"n\":0}", toolCallId = "c1", toolName = "run")
        )
        val msgs = JSONObject(ProviderChat().body(req(turns))).getJSONArray("messages")
        val tool = msgs.getJSONObject(msgs.length() - 1)
        assertEquals("tool", tool.getString("role"))
        assertEquals("c1", tool.getString("tool_call_id"))
    }

    @Test
    fun `responses 回传工具结果用 function_call_output`() {
        val turns = listOf(
            Turn("assistant", "", listOf(ToolCall("c1", "run", "{}"))),
            Turn("tool", "{\"n\":0}", toolCallId = "c1", toolName = "run")
        )
        val input = JSONObject(ProviderResponses().body(req(turns))).getJSONArray("input")
        val types = (0 until input.length()).map { input.getJSONObject(it).optString("type") }
        assertTrue(types.contains("function_call"))
        assertTrue(types.contains("function_call_output"))
    }

    /* ---------------- 鉴权头与路径 ---------------- */

    @Test
    fun `三协议鉴权头与路径按 spec 表`() {
        assertEquals("/chat/completions", ProviderChat().path)
        assertEquals("/responses", ProviderResponses().path)
        assertEquals("/messages", ProviderAnthropic().path)
        assertEquals("Bearer k", ProviderChat().headers("k")["Authorization"])
        assertEquals("Bearer k", ProviderResponses().headers("k")["Authorization"])
        assertEquals("k", ProviderAnthropic().headers("k")["x-api-key"])
        assertEquals("2023-06-01", ProviderAnthropic().headers("k")["anthropic-version"])
        assertEquals("text/event-stream", ProviderChat().headers("k")["Accept"])
    }

    @Test
    fun `路径拼接不重复后缀且去掉尾斜杠`() {
        assertEquals(
            "https://api.openai.com/v1/chat/completions",
            com.orangefish.lilcount.agent.AgentHttp.joinPath("https://api.openai.com/v1/", "/chat/completions")
        )
        assertEquals(
            "https://x/v1/chat/completions",
            com.orangefish.lilcount.agent.AgentHttp.joinPath("https://x/v1/chat/completions", "/chat/completions")
        )
    }

    @Test
    fun `局域网明文只认 RFC1918 与本机`() {
        val f = com.orangefish.lilcount.agent.AgentHttp
        assertTrue(f.isLanHost("127.0.0.1"))
        assertTrue(f.isLanHost("localhost"))
        assertTrue(f.isLanHost("192.168.1.10"))
        assertTrue(f.isLanHost("10.1.2.3"))
        assertTrue(f.isLanHost("172.20.0.1"))
        assertFalse(f.isLanHost("172.32.0.1"))
        assertFalse(f.isLanHost("8.8.8.8"))
        assertFalse(f.isLanHost("example.com"))
    }

    /* ---------------- 事件归一 ---------------- */

    @Test
    fun `chat 文本增量与结束标记`() {
        val p = ProviderChat()
        p.reset()
        val d = p.onEvent(ev("""{"choices":[{"delta":{"content":"你"}}]}"""))
        assertEquals(1, d.size)
        assertEquals("你", (d[0] as Delta.Text).s)
        assertTrue(p.isTerminal(ev("[DONE]")))
        val stop = p.onEvent(ev("""{"choices":[{"delta":{},"finish_reason":"stop"}]}"""))
        assertTrue(stop.any { it is Delta.Stop && it.reason == "stop" })
    }

    @Test
    fun `chat 工具名与参数分片按 index 累积并替换晚到的 id`() {
        val p = ProviderChat()
        p.reset()
        val all = ArrayList<Delta>()
        all.addAll(p.onEvent(ev("""{"choices":[{"delta":{"tool_calls":[{"index":0,"function":{"name":"run","arguments":"{\"cmd\":"}}]}}]}""")))
        all.addAll(p.onEvent(ev("""{"choices":[{"delta":{"tool_calls":[{"index":0,"id":"call_1","function":{"arguments":"\"x\"}"}}]}}]}""")))
        val ids = all.filter { it is Delta.ToolStart || it is Delta.ToolArgs }.map {
            when (it) {
                is Delta.ToolStart -> it.callId
                is Delta.ToolArgs -> it.callId
                else -> ""
            }
        }.toSet()
        assertEquals("一次调用只能有一个 callId", setOf("call_1"), ids)
        val args = all.filterIsInstance<Delta.ToolArgs>().filter { it.callId == "call_1" }
            .joinToString("") { it.json }
        assertEquals("前半段参数不能丢", "{\"cmd\":\"x\"}", args)
        assertEquals("x", JSONObject(args).getString("cmd"))
    }

    @Test
    fun `chat 用量取末块 usage`() {
        val p = ProviderChat()
        p.reset()
        val d = p.onEvent(ev("""{"choices":[],"usage":{"prompt_tokens":31,"completion_tokens":412}}"""))
        assertEquals(1, d.size)
        val u = d[0] as Delta.Usage
        assertEquals(31, u.input)
        assertEquals(412, u.output)
    }

    @Test
    fun `responses 文本增量与结束`() {
        val p = ProviderResponses()
        p.reset()
        val d = p.onEvent(ev("""{"type":"response.output_text.delta","delta":"好"}"""))
        assertEquals("好", (d[0] as Delta.Text).s)
        assertTrue(p.isTerminal(ev("""{"type":"response.completed"}""")))
        val done = p.onEvent(
            ev("""{"type":"response.completed","response":{"usage":{"input_tokens":10,"output_tokens":20}}}""")
        )
        assertTrue(done.any { it is Delta.Usage && it.input == 10 && it.output == 20 })
        assertTrue(done.any { it is Delta.Stop })
    }

    @Test
    fun `responses 工具参数按 item_id 归并到 call_id`() {
        val p = ProviderResponses()
        p.reset()
        p.onEvent(
            ev("""{"type":"response.output_item.added","item":{"type":"function_call","id":"it_1","call_id":"call_9","name":"run","arguments":""}}""")
        )
        val d = p.onEvent(
            ev("""{"type":"response.function_call_arguments.delta","item_id":"it_1","delta":"{\"cmd\":\"sql\"}"}""")
        )
        assertTrue(d.any { it is Delta.ToolArgs && it.callId == "call_9" })
    }

    @Test
    fun `responses incomplete 判终结并标 Stop`() {
        val p = ProviderResponses()
        p.reset()
        assertTrue(p.isTerminal(ev("""{"type":"response.incomplete"}""")))
        val d = p.onEvent(ev("""{"type":"response.incomplete"}"""))
        assertTrue(d.any { it is Delta.Stop && it.reason == "incomplete" })
    }

    @Test
    fun `anthropic 文本增量与工具调用`() {
        val p = ProviderAnthropic()
        p.reset()
        val start = p.onEvent(
            ev("""{"type":"content_block_start","index":1,"content_block":{"type":"tool_use","id":"tu_1","name":"run"}}""")
        )
        assertTrue(start.any { it is Delta.ToolStart && it.callId == "tu_1" && it.name == "run" })
        val args = p.onEvent(
            ev("""{"type":"content_block_delta","index":1,"delta":{"type":"input_json_delta","partial_json":"{\"cmd\":"}}""")
        )
        assertTrue(args.any { it is Delta.ToolArgs && it.callId == "tu_1" })
        val txt = p.onEvent(
            ev("""{"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"嗯"}}""")
        )
        assertEquals("嗯", (txt[0] as Delta.Text).s)
    }

    @Test
    fun `anthropic 用量以 message_delta 为准`() {
        val p = ProviderAnthropic()
        p.reset()
        p.onEvent(ev("""{"type":"message_start","message":{"usage":{"input_tokens":120,"output_tokens":1}}}"""))
        val d = p.onEvent(
            ev("""{"type":"message_delta","usage":{"output_tokens":88},"delta":{"stop_reason":"end_turn"}}""")
        )
        val u = d.filterIsInstance<Delta.Usage>().first()
        assertEquals(120, u.input)
        assertEquals(88, u.output)
        assertTrue(d.any { it is Delta.Stop && it.reason == "end_turn" })
    }

    @Test
    fun `anthropic message_stop 是终结标记`() {
        val p = ProviderAnthropic()
        p.reset()
        assertTrue(p.isTerminal(ev("""{"type":"message_stop"}""", "message_stop")))
        assertTrue(p.isTerminal(ev("""{}""", "message_stop")))
    }

    @Test
    fun `错误体拆成一行原文`() {
        assertEquals(
            "bad key · invalid_request_error · 401",
            Provider.jsonError("""{"error":{"message":"bad key","type":"invalid_request_error","code":401}}""")
        )
        assertEquals(
            "overloaded · overloaded_error",
            ProviderAnthropic().errorText("""{"type":"error","error":{"type":"overloaded_error","message":"overloaded"}}""")
        )
        assertEquals("not json", Provider.jsonError("not json"))
        assertNotNull(Provider.of("anthropic"))
        assertTrue(Provider.of("anthropic") is ProviderAnthropic)
    }
}
