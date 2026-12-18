package com.orangefish.lilcount.agent

import org.json.JSONArray
import org.json.JSONObject

/**
 * OpenAI Responses API（spec-s2 §3 第二列）。
 *
 * - 路径 `/responses`，`Authorization: Bearer <key>`；系统提示走顶层 `instructions`。
 * - 输入是 `input` 数组：普通消息 `{role,content}`；回显工具调用用
 *   `{type:"function_call",call_id,name,arguments}` + `{type:"function_call_output",call_id,output}`。
 * - 文本增量 `response.output_text.delta` → `.delta`；工具名 `response.output_item.added`（`item.type="function_call"`）；
 *   参数 `response.function_call_arguments.delta` → `.delta`，按 `item_id` 归并到 `call_id`。
 * - 结束 `response.completed`；截断 `response.incomplete`；失败 `response.failed` / `error`。
 */
internal class ProviderResponses : Provider {

    override val id = "responses"
    override val path = "/responses"

    /** item_id → call_id（参数分片只带 item_id，工具名事件才给 call_id）。 */
    private val itemToCall = HashMap<String, String>()
    private val callToName = HashMap<String, String>()

    override fun reset() {
        itemToCall.clear()
        callToName.clear()
    }

    override fun headers(key: String): Map<String, String> {
        val h = HashMap<String, String>()
        if (key.isNotBlank()) h["Authorization"] = "Bearer $key"
        return Provider.streamHeaders(h)
    }

    override fun body(req: ChatRequest): String {
        val input = JSONArray()
        for (t in req.turns) {
            when {
                t.role == "tool" -> input.put(
                    JSONObject()
                        .put("type", "function_call_output")
                        .put("call_id", t.toolCallId ?: "")
                        .put("output", t.text)
                )
                t.toolCalls.isNotEmpty() -> {
                    if (t.text.isNotEmpty()) {
                        input.put(
                            JSONObject().put("role", "assistant")
                                .put("content", JSONArray().put(JSONObject().put("type", "output_text").put("text", t.text)))
                        )
                    }
                    for (c in t.toolCalls) {
                        input.put(
                            JSONObject()
                                .put("type", "function_call")
                                .put("call_id", c.id)
                                .put("name", c.name)
                                .put("arguments", c.args.ifEmpty { "{}" })
                        )
                    }
                }
                else -> input.put(
                    JSONObject().put("role", t.role).put("content", t.text)
                )
            }
        }
        val o = JSONObject()
            .put("model", req.model)
            .put("instructions", req.system)
            .put("input", input)
            .put("stream", true)
            .put("temperature", req.temperature)
            .put("max_output_tokens", req.maxTokens)
            .put(
                "tools", JSONArray().put(
                    JSONObject()
                        .put("type", "function")
                        .put("name", req.toolName)
                        .put("description", req.toolDesc)
                        .put("parameters", req.toolSchema)
                )
            )
        if (req.effort.isNotEmpty() && Reasoning.supported("responses", req.baseUrl, req.model)) {
            Reasoning.responsesEffort(req.effort)?.let {
                o.put("reasoning", JSONObject().put("effort", it))
            }
        }
        return o.toString()
    }

    override fun isTerminal(ev: SseReader.Event): Boolean {
        val t = ev.name ?: ""
        if (t == "response.completed" || t == "response.incomplete") return true
        val o = try { JSONObject(ev.data) } catch (_: Exception) { return false }
        val ty = o.optString("type", "")
        return ty == "response.completed" || ty == "response.incomplete"
    }

    override fun onEvent(ev: SseReader.Event): List<Delta> {
        val o = try { JSONObject(ev.data) } catch (_: Exception) { return emptyList() }
        val type = o.optString("type", ev.name ?: "")
        val out = ArrayList<Delta>(1)
        when (type) {
            "response.output_text.delta" -> {
                val d = o.optString("delta", "")
                if (d.isNotEmpty()) out.add(Delta.Text(d))
            }
            "response.output_item.added" -> {
                val item = o.optJSONObject("item") ?: return out
                if (item.optString("type") == "function_call") {
                    val callId = item.optString("call_id", "").ifEmpty { item.optString("id", "") }
                    val itemId = item.optString("id", "")
                    val name = item.optString("name", "")
                    if (callId.isNotEmpty()) {
                        if (itemId.isNotEmpty()) itemToCall[itemId] = callId
                        callToName[callId] = name
                        out.add(Delta.ToolStart(callId, name))
                        val args = item.optString("arguments", "")
                        if (args.isNotEmpty()) out.add(Delta.ToolArgs(callId, args))
                    }
                }
            }
            "response.function_call_arguments.delta" -> {
                val itemId = o.optString("item_id", "")
                val callId = itemToCall[itemId] ?: o.optString("call_id", "")
                val d = o.optString("delta", "")
                if (callId.isNotEmpty() && d.isNotEmpty()) out.add(Delta.ToolArgs(callId, d))
            }
            "response.output_item.done" -> {
                val item = o.optJSONObject("item") ?: return out
                if (item.optString("type") == "function_call") {
                    val callId = item.optString("call_id", "").ifEmpty { item.optString("id", "") }
                    val name = item.optString("name", "")
                    if (callId.isNotEmpty() && callToName[callId] != name) {
                        callToName[callId] = name
                        out.add(Delta.ToolStart(callId, name))
                    }
                }
            }
            "response.completed", "response.incomplete" -> {
                val r = o.optJSONObject("response")
                val u = r?.optJSONObject("usage")
                if (u != null) {
                    out.add(Delta.Usage(u.optInt("input_tokens", 0), u.optInt("output_tokens", 0)))
                }
                out.add(Delta.Stop(if (type == "response.incomplete") "incomplete" else "done"))
            }
            "response.failed", "error" -> {
                out.add(Delta.Stop("error"))
            }
        }
        return out
    }

    override fun errorText(body: String): String = Provider.jsonError(body)
}
