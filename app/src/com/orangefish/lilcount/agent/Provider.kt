package com.orangefish.lilcount.agent

import org.json.JSONArray
import org.json.JSONObject

/**
 * 三协议归一到同一内部模型（spec-s2 §3）：上层（[AgentLoop]）只认 [Delta] / [Turn]。
 */
internal sealed interface Delta {
    data class Text(val s: String) : Delta
    data class ToolStart(val callId: String, val name: String) : Delta
    /** 参数分片，按 [callId] 追加（spec §3「分片追加」）。 */
    data class ToolArgs(val callId: String, val json: String) : Delta
    data class Usage(val input: Int, val output: Int) : Delta
    data class Stop(val reason: String) : Delta
}

/** 一次工具调用（id + 名字 + 完整 JSON 参数串）。 */
internal data class ToolCall(val id: String, val name: String, val args: String)

/**
 * 一条上下文消息。三协议各自把它翻成自己的形状：
 * - assistant 带 [toolCalls]：Chat 用 `tool_calls`，Responses 用 `function_call` 项，Anthropic 用 `tool_use` 块。
 * - [role] == "tool"：Chat 用 `role:"tool"`，Responses 用 `function_call_output`，Anthropic 归到紧邻 user 的 `tool_result`。
 */
internal data class Turn(
    val role: String,
    val text: String = "",
    val toolCalls: List<ToolCall> = emptyList(),
    val toolCallId: String? = null,
    val toolName: String? = null
)

/** 一次请求（三协议共用）。 */
internal data class ChatRequest(
    val model: String,
    val system: String,
    val turns: List<Turn>,
    val maxTokens: Int,
    val temperature: Double = 0.3,
    val toolName: String = "run",
    val toolDesc: String = "",
    val toolSchema: JSONObject = JSONObject("""{"type":"object","properties":{"cmd":{"type":"string"}},"required":["cmd"]}"""),
    val effort: String = "",
    val baseUrl: String = ""
)

/**
 * 协议适配（spec §3 一张表）。实现类只做两件事：
 * ① 造请求（路径 + 鉴权头 + body）；② 把 SSE 事件翻成 [Delta]。
 */
internal interface Provider {
    val id: String

    /** 固定路径后缀（spec §3「请求路径」）。 */
    val path: String

    fun headers(key: String): Map<String, String>

    fun body(req: ChatRequest): String

    /** 协议结束标记（`[DONE]` / `message_stop` / `response.completed`）。 */
    fun isTerminal(ev: SseReader.Event): Boolean

    /** 一条事件 → 0..n 个 [Delta]；内部可累积分片状态。 */
    fun onEvent(ev: SseReader.Event): List<Delta>

    /** 每次新请求前重置分片累积。 */
    fun reset()

    /** 非流式 / 错误体里的原文（spec §11「4xx 其他：错误体原文给用户」）。 */
    fun errorText(body: String): String

    companion object {
        fun of(id: String): Provider = when (id) {
            "responses" -> ProviderResponses()
            "anthropic" -> ProviderAnthropic()
            else -> ProviderChat()
        }

        const val ANTHROPIC_VERSION = "2023-06-01"

        /** 统一 `Accept: text/event-stream`（spec §3 末条）。 */
        fun streamHeaders(extra: Map<String, String>): Map<String, String> {
            val m = HashMap(extra)
            m["Accept"] = "text/event-stream"
            return m
        }

        /** 把 `{"error":{"message":…}}` 拆成一行原文；拆不出就回整段（截 400 字）。 */
        fun jsonError(body: String): String {
            val trimmed = body.trim()
            if (trimmed.isEmpty()) return "（空响应体）"
            try {
                val o = JSONObject(trimmed)
                val e = o.optJSONObject("error") ?: o.optJSONObject("response")?.optJSONObject("error")
                val msg = e?.optString("message").orEmpty()
                val type = e?.optString("type").orEmpty()
                val code = e?.opt("code")?.toString().orEmpty()
                val parts = listOf(msg, type, code).filter { it.isNotEmpty() && it != "null" }
                if (parts.isNotEmpty()) return parts.joinToString(" · ")
            } catch (_: Exception) {
                /* 非 JSON：原样给 */
            }
            return if (trimmed.length > 400) trimmed.substring(0, 400) else trimmed
        }

        /** `content` 既可能是字符串也可能是分块数组（Responses 的 input 项）。 */
        fun textOf(v: Any?): String = when (v) {
            null -> ""
            is String -> v
            is JSONArray -> (0 until v.length()).joinToString("") { i ->
                val o = v.optJSONObject(i) ?: return@joinToString ""
                o.optString("text").ifEmpty { o.optString("content") }
            }
            is JSONObject -> v.optString("text")
            else -> v.toString()
        }
    }
}
