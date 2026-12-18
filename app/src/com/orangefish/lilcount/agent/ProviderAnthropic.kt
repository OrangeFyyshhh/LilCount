package com.orangefish.lilcount.agent

import org.json.JSONArray
import org.json.JSONObject

/**
 * Anthropic Messages（spec-s2 §3 第三列）。
 *
 * - 路径 `/messages`，`x-api-key` + `anthropic-version: 2023-06-01`。
 * - 系统提示是顶层 `system`；`max_tokens` **必填**（spec §3）。
 * - `messages` 必须 user/assistant 严格交替：发请求前合并相邻同角色消息，
 *   `tool_result` 归到紧邻的 user 消息（spec §3 末段）。
 * - 文本增量 `content_block_delta`（`delta.type="text_delta"`）；工具名 `content_block_start`
 *   （`content_block.type="tool_use"`）；参数 `input_json_delta` → `.partial_json`。
 * - 结束 `message_stop`；流内错误 `event: error`。
 * - `message_start.usage.output_tokens` 为 1，最终以 `message_delta.usage.output_tokens` 为准。
 */
internal class ProviderAnthropic : Provider {

    override val id = "anthropic"
    override val path = "/messages"

    /** 块 index → callId。 */
    private val blockCall = HashMap<Int, String>()
    private var inTok = 0

    override fun reset() {
        blockCall.clear()
        inTok = 0
    }

    override fun headers(key: String): Map<String, String> {
        val h = HashMap<String, String>()
        if (key.isNotBlank()) h["x-api-key"] = key
        h["anthropic-version"] = Provider.ANTHROPIC_VERSION
        return Provider.streamHeaders(h)
    }

    override fun body(req: ChatRequest): String {
        val msgs = merge(req.turns)
        val think = if (req.effort.isNotEmpty() && Reasoning.supported("anthropic", req.baseUrl, req.model)) {
            Reasoning.anthropicBudget(req.effort)
        } else null
        val o = JSONObject()
            .put("model", req.model)
            .put("system", req.system)
            .put("messages", msgs)
            .put("max_tokens", if (think != null) Reasoning.anthropicMaxTokens(req.effort, req.maxTokens) else req.maxTokens)
            .put("temperature", if (think != null) 1.0 else req.temperature)
            .put("stream", true)
            .put(
                "tools", JSONArray().put(
                    JSONObject()
                        .put("name", req.toolName)
                        .put("description", req.toolDesc)
                        .put("input_schema", req.toolSchema)
                )
            )
        if (think != null) {
            o.put("thinking", JSONObject().put("type", "enabled").put("budget_tokens", think))
        }
        return o.toString()
    }

    /** 严格交替：相邻同角色合并；`tool_result` 归到紧邻 user（spec §3）。 */
    private fun merge(turns: List<Turn>): JSONArray {
        /* 先转成 (role, blocks) 序列，再合并 */
        data class M(val role: String, val blocks: MutableList<JSONObject>)
        val seq = ArrayList<M>()
        for (t in turns) {
            when {
                t.role == "tool" -> {
                    val block = JSONObject()
                        .put("type", "tool_result")
                        .put("tool_use_id", t.toolCallId ?: "")
                        .put("content", t.text)
                    val last = seq.lastOrNull()
                    if (last != null && last.role == "user") last.blocks.add(block)
                    else seq.add(M("user", mutableListOf(block)))
                }
                t.toolCalls.isNotEmpty() -> {
                    val blocks = ArrayList<JSONObject>()
                    if (t.text.isNotEmpty()) blocks.add(JSONObject().put("type", "text").put("text", t.text))
                    for (c in t.toolCalls) {
                        blocks.add(
                            JSONObject()
                                .put("type", "tool_use")
                                .put("id", c.id)
                                .put("name", c.name)
                                .put("input", parseOrEmpty(c.args))
                        )
                    }
                    seq.add(M("assistant", blocks))
                }
                else -> seq.add(
                    M(t.role, mutableListOf(JSONObject().put("type", "text").put("text", t.text)))
                )
            }
        }
        val merged = ArrayList<M>()
        for (m in seq) {
            val last = merged.lastOrNull()
            if (last != null && last.role == m.role) last.blocks.addAll(m.blocks)
            else merged.add(m)
        }
        val arr = JSONArray()
        for (m in merged) {
            /* 单块纯文本退化成字符串（更省 token，也更像人写的） */
            val content: Any = if (m.blocks.size == 1 && m.blocks[0].optString("type") == "text") {
                m.blocks[0].optString("text", "")
            } else JSONArray(m.blocks)
            arr.put(JSONObject().put("role", m.role).put("content", content))
        }
        return arr
    }

    private fun parseOrEmpty(args: String): Any {
        val t = args.trim()
        if (t.isEmpty()) return JSONObject()
        return try { JSONObject(t) } catch (_: Exception) { JSONObject() }
    }

    override fun isTerminal(ev: SseReader.Event): Boolean {
        if ((ev.name ?: "") == "message_stop") return true
        return try { JSONObject(ev.data).optString("type") == "message_stop" } catch (_: Exception) { false }
    }

    override fun onEvent(ev: SseReader.Event): List<Delta> {
        val o = try { JSONObject(ev.data) } catch (_: Exception) { return emptyList() }
        val type = o.optString("type", ev.name ?: "")
        val out = ArrayList<Delta>(1)
        when (type) {
            "message_start" -> {
                val u = o.optJSONObject("message")?.optJSONObject("usage")
                if (u != null) {
                    inTok = u.optInt("input_tokens", 0)
                    out.add(Delta.Usage(inTok, 0))
                }
            }
            "content_block_start" -> {
                val idx = o.optInt("index", 0)
                val cb = o.optJSONObject("content_block") ?: return out
                if (cb.optString("type") == "tool_use") {
                    val cid = cb.optString("id", "")
                    val name = cb.optString("name", "")
                    if (cid.isNotEmpty()) {
                        blockCall[idx] = cid
                        out.add(Delta.ToolStart(cid, name))
                    }
                }
            }
            "content_block_delta" -> {
                val idx = o.optInt("index", 0)
                val d = o.optJSONObject("delta") ?: return out
                when (d.optString("type")) {
                    "text_delta" -> {
                        val s = d.optString("text", "")
                        if (s.isNotEmpty()) out.add(Delta.Text(s))
                    }
                    "input_json_delta" -> {
                        val cid = blockCall[idx]
                        val p = d.optString("partial_json", "")
                        if (cid != null && p.isNotEmpty()) out.add(Delta.ToolArgs(cid, p))
                    }
                }
            }
            "message_delta" -> {
                val u = o.optJSONObject("usage")
                if (u != null) out.add(Delta.Usage(inTok, u.optInt("output_tokens", 0)))
                val sr = o.optJSONObject("delta")?.optString("stop_reason", "").orEmpty()
                if (sr.isNotEmpty()) out.add(Delta.Stop(sr))
            }
            "message_stop" -> out.add(Delta.Stop("done"))
            "error" -> out.add(Delta.Stop("error"))
        }
        return out
    }

    override fun errorText(body: String): String = Provider.jsonError(body)
}
