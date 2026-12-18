package com.orangefish.lilcount.agent

import org.json.JSONArray
import org.json.JSONObject

/**
 * OpenAI Chat Completions（spec-s2 §3 第一列）。
 *
 * - 路径 `/chat/completions`，`Authorization: Bearer <key>`。
 * - 系统提示是 `messages[0].role="system"`。
 * - 文本增量 `choices[0].delta.content`；工具名 `delta.tool_calls[i].function.name`，
 *   参数 `delta.tool_calls[i].function.arguments` 分片；`id` 可能晚到，先按 `index` 记临时键再替换。
 * - 结束标记 `data: [DONE]`；用量在末块 `usage`。
 */
internal class ProviderChat : Provider {

    override val id = "chat"
    override val path = "/chat/completions"

    /** index → callId（`id` 晚到前用 `#index` 暂存，拿到真 id 前不发出临时调用）。 */
    private val byIndex = HashMap<Int, String>()
    private val nameOf = HashMap<String, String>()
    /** index → 参数缓冲；`id` 到位时整体迁到真 id 并一次补发完整 ToolArgs。 */
    private val argBuf = HashMap<Int, StringBuilder>()
    private val emitted = HashSet<Int>()
    private var usage: JSONObject? = null

    override fun reset() {
        byIndex.clear()
        nameOf.clear()
        argBuf.clear()
        emitted.clear()
        usage = null
    }

    /** 整个流都没等到真 id 时，在 finish_reason 处把缓冲的调用按临时键交出去。 */
    private fun flushPending(out: MutableList<Delta>) {
        for ((idx, cid) in byIndex) {
            if (emitted.contains(idx)) continue
            emitted.add(idx)
            val nm = nameOf[cid] ?: ""
            if (nm.isNotEmpty()) out.add(Delta.ToolStart(cid, nm))
            val b = argBuf[idx]?.toString() ?: ""
            if (b.isNotEmpty()) out.add(Delta.ToolArgs(cid, b))
        }
    }

    override fun headers(key: String): Map<String, String> {
        val h = HashMap<String, String>()
        if (key.isNotBlank()) h["Authorization"] = "Bearer $key"
        return Provider.streamHeaders(h)
    }

    override fun body(req: ChatRequest): String {
        val msgs = JSONArray()
        if (req.system.isNotEmpty()) msgs.put(JSONObject().put("role", "system").put("content", req.system))
        for (t in req.turns) {
            when {
                t.role == "tool" -> msgs.put(
                    JSONObject()
                        .put("role", "tool")
                        .put("tool_call_id", t.toolCallId ?: "")
                        .put("content", t.text)
                )
                t.toolCalls.isNotEmpty() -> {
                    val calls = JSONArray()
                    for (c in t.toolCalls) {
                        calls.put(
                            JSONObject()
                                .put("id", c.id)
                                .put("type", "function")
                                .put(
                                    "function", JSONObject()
                                        .put("name", c.name)
                                        .put("arguments", c.args.ifEmpty { "{}" })
                                )
                        )
                    }
                    msgs.put(
                        JSONObject()
                            .put("role", "assistant")
                            .put("content", t.text.ifEmpty { JSONObject.NULL })
                            .put("tool_calls", calls)
                    )
                }
                else -> msgs.put(JSONObject().put("role", t.role).put("content", t.text))
            }
        }
        val o = JSONObject()
            .put("model", req.model)
            .put("messages", msgs)
            .put("stream", true)
            .put("stream_options", JSONObject().put("include_usage", true))
            .put("temperature", req.temperature)
            .put("max_tokens", req.maxTokens)
            .put("tools", JSONArray().put(toolDef(req)))
        if (req.effort.isNotEmpty() && Reasoning.supported("chat", req.baseUrl, req.model)) {
            Reasoning.chatEffort(req.effort)?.let { o.put("reasoning_effort", it) }
        }
        return o.toString()
    }

    private fun toolDef(req: ChatRequest): JSONObject = JSONObject()
        .put("type", "function")
        .put(
            "function", JSONObject()
                .put("name", req.toolName)
                .put("description", req.toolDesc)
                .put("parameters", req.toolSchema)
        )

    override fun isTerminal(ev: SseReader.Event): Boolean = ev.data.trim() == "[DONE]"

    override fun onEvent(ev: SseReader.Event): List<Delta> {
        if (ev.data.trim() == "[DONE]") return listOf(Delta.Stop("done"))
        val o = try { JSONObject(ev.data) } catch (_: Exception) { return emptyList() }
        val out = ArrayList<Delta>(2)
        o.optJSONObject("usage")?.let {
            val i = it.optInt("prompt_tokens", 0)
            val g = it.optInt("completion_tokens", 0)
            if (i > 0 || g > 0) out.add(Delta.Usage(i, g))
            usage = it
        }
        val ch = o.optJSONArray("choices") ?: return out
        for (k in 0 until ch.length()) {
            val c = ch.optJSONObject(k) ?: continue
            val d = c.optJSONObject("delta")
            if (d != null) {
                val txt = d.opt("content")
                if (txt is String && txt.isNotEmpty()) out.add(Delta.Text(txt))
                val tc = d.optJSONArray("tool_calls")
                if (tc != null) {
                    for (j in 0 until tc.length()) {
                        val item = tc.optJSONObject(j) ?: continue
                        val idx = item.optInt("index", j)
                        val rawId = item.optString("id", "")
                        val cur = byIndex[idx]
                        if (rawId.isNotEmpty()) {
                            if (cur != null && cur != rawId) {
                                /* id 晚到：名字迁到真 id；参数缓冲在下面按完整缓冲一并补发 */
                                nameOf[cur]?.let { nameOf[rawId] = it; nameOf.remove(cur) }
                            }
                            byIndex[idx] = rawId
                        }
                        val cid = byIndex[idx] ?: "#$idx".also { byIndex[idx] = it }
                        val fn = item.optJSONObject("function")
                        val nm = fn?.optString("name", "").orEmpty()
                        if (nm.isNotEmpty()) nameOf[cid] = nm
                        val args = fn?.opt("arguments")
                        val chunk = if (args is String) args else ""
                        val buf = argBuf.getOrPut(idx) { StringBuilder() }
                        if (chunk.isNotEmpty()) buf.append(chunk)
                        if (cid.startsWith("#")) {
                            /* id 未到：先按 index 暂存，不向 AgentLoop 发出临时调用 */
                        } else if (emitted.add(idx)) {
                            out.add(Delta.ToolStart(cid, nameOf[cid] ?: ""))
                            if (buf.isNotEmpty()) out.add(Delta.ToolArgs(cid, buf.toString()))
                        } else if (chunk.isNotEmpty()) {
                            out.add(Delta.ToolArgs(cid, chunk))
                        }
                    }
                }
            }
            val fr = c.optString("finish_reason", "")
            if (fr.isNotEmpty() && fr != "null") {
                flushPending(out)
                out.add(Delta.Stop(fr))
            }
        }
        return out
    }

    override fun errorText(body: String): String = Provider.jsonError(body)
}
