package com.orangefish.lilcount.agent

import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder
import org.json.JSONArray
import org.json.JSONObject

/** 取消令牌：每次请求 / 翻页前检查。 */
class Cancel {
    @Volatile var cancelled: Boolean = false
}

data class ModelInfo(val id: String, val ctx: Int)

/**
 * 模型列表拉取 / 测试模型 / 测试 embedding（spec-agent-model-config §3）。
 * 所有结果都回 JSON 字符串；在后台线程调用。
 */
object AgentModels {
    private val http = AgentHttp("LilCount/1.0")

    fun urlAllowed(url: String, allowHttp: Boolean): Boolean {
        if (!url.lowercase().startsWith("http://")) return true
        if (!allowHttp) return false
        val host = try { URL(url).host ?: "" } catch (_: Exception) { return false }
        return AgentHttp.isLanHost(host)
    }

    private fun fail(kind: String, status: Int, message: String): String =
        JSONObject().put("ok", false).put("kind", kind).put("status", status)
            .put("message", message.take(400)).toString()

    private fun failFrom(e: Throwable): String = when {
        e is AgentHttp.NetFail && e.kind == "E_TIMEOUT" -> fail("timeout", 0, e.message?.ifBlank { "超时" } ?: "超时")
        e is SocketTimeoutException -> fail("timeout", 0, e.message ?: "超时")
        else -> fail("network", 0, e.message ?: e.javaClass.simpleName)
    }

    private fun kindOfCode(code: Int): String = when (code) {
        401 -> "auth"
        403 -> "forbidden"
        404 -> "not_found"
        429 -> "rate_limit"
        else -> "http"
    }

    fun kindLabel(kind: String, status: Int): String = when (kind) {
        "auth" -> "鉴权失败(401)"
        "forbidden" -> "无权限(403)"
        "not_found" -> "不存在(404)"
        "rate_limit" -> "限流(429)"
        "timeout" -> "超时"
        "network" -> "网络错误"
        "parse" -> "解析失败"
        "cancelled" -> "已取消"
        "http" -> "HTTP $status"
        else -> kind
    }

    private fun headers(proto: String, key: String): Map<String, String> {
        val h = LinkedHashMap<String, String>()
        h["Accept"] = "application/json"
        if (proto == "anthropic") {
            if (key.isNotBlank()) h["x-api-key"] = key
            h["anthropic-version"] = Provider.ANTHROPIC_VERSION
        } else if (key.isNotBlank()) {
            h["Authorization"] = "Bearer $key"
        }
        return h
    }

    private fun firstNonEmpty(o: JSONObject, vararg keys: String): String {
        for (k in keys) {
            val v = o.optString(k, "").trim()
            if (v.isNotEmpty() && v != "null") return v
        }
        return ""
    }

    /** 解析模型列表；不合法返回 null。保留顺序并去重。 */
    internal fun parseModels(body: String): List<ModelInfo>? {
        val root: Any? = try {
            val t = body.trim()
            if (t.startsWith("[")) JSONArray(t) else JSONObject(t)
        } catch (_: Exception) {
            return null
        }
        val arr: JSONArray = when (root) {
            is JSONArray -> root
            is JSONObject -> root.optJSONArray("data") ?: root.optJSONArray("models") ?: return null
            else -> return null
        }
        val out = ArrayList<ModelInfo>(arr.length())
        val seen = HashSet<String>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = firstNonEmpty(o, "id", "model", "name")
            if (id.isEmpty() || !seen.add(id)) continue
            var ctx = 0
            for (k in listOf("context_length", "context_window", "max_context_length", "max_input_tokens", "input_token_limit")) {
                val v = o.optInt(k, 0)
                if (v > 0) { ctx = v; break }
            }
            if (ctx == 0) ctx = o.optJSONObject("top_provider")?.optInt("context_length", 0) ?: 0
            out.add(ModelInfo(id, ctx))
        }
        return out
    }

    fun fetchModels(
        proto: String,
        baseUrl: String,
        key: String,
        allowHttp: Boolean = false,
        cancel: Cancel? = null,
        maxPages: Int = 5,
        cap: Int = 1000
    ): String {
        if (cancel?.cancelled == true) return fail("cancelled", 0, "已取消")
        val url = AgentHttp.joinPath(baseUrl, "/models")
        if (!urlAllowed(url, allowHttp)) return fail("network", 0, "不允许的地址：仅支持 https，局域网 http 需开启 allowLan")
        val out = ArrayList<ModelInfo>()
        val seen = HashSet<String>()
        var truncated = false
        var page = 0
        var after: String? = null
        val anthropic = proto == "anthropic"
        while (true) {
            if (cancel?.cancelled == true) return fail("cancelled", 0, "已取消")
            val target = if (anthropic) {
                val sep = if (url.contains("?")) "&" else "?"
                url + sep + "limit=1000" + (after?.let { "&after_id=" + URLEncoder.encode(it, "UTF-8") } ?: "")
            } else url
            val o = try {
                http.open(target, "GET", headers(proto, key), null, AgentHttp.CONNECT_MS, 20_000)
            } catch (e: Throwable) {
                return failFrom(e)
            }
            try {
                val body = try { o.text(4 * 1024 * 1024) } catch (e: Throwable) { return failFrom(e) }
                if (o.code !in 200..299) return fail(kindOfCode(o.code), o.code, Provider.jsonError(body))
                val parsed = parseModels(body) ?: return fail("parse", o.code, Provider.jsonError(body))
                for (m in parsed) if (seen.add(m.id)) {
                    out.add(m)
                    if (out.size >= cap) { truncated = true; break }
                }
                if (!anthropic) break
                if (out.size >= cap) { truncated = true; break }
                val jo = try { JSONObject(body) } catch (_: Exception) { return fail("parse", o.code, Provider.jsonError(body)) }
                val more = jo.optBoolean("has_more", false)
                val last = jo.optString("last_id", "")
                if (!more || last.isEmpty()) break
                page++
                if (page >= maxPages) { truncated = true; break }
                after = last
            } finally {
                o.close()
            }
        }
        val arr = JSONArray()
        for (m in out) arr.put(JSONObject().put("id", m.id).put("ctx", m.ctx))
        return JSONObject().put("ok", true).put("models", arr).put("truncated", truncated).toString()
    }

    fun testModel(
        proto: String,
        baseUrl: String,
        key: String,
        model: String,
        allowHttp: Boolean = false,
        timeoutMs: Int = 20_000,
        cancel: Cancel? = null
    ): String {
        if (cancel?.cancelled == true) return fail("cancelled", 0, "已取消")
        if (model.isBlank()) return fail("http", 0, "先填模型名")
        val path = when (proto) {
            "responses" -> "/responses"
            "anthropic" -> "/messages"
            else -> "/chat/completions"
        }
        val url = AgentHttp.joinPath(baseUrl, path)
        if (!urlAllowed(url, allowHttp)) return fail("network", 0, "不允许的地址：仅支持 https，局域网 http 需开启 allowLan")
        val msgs = JSONArray().put(JSONObject().put("role", "user").put("content", "ping"))
        val body = when (proto) {
            "responses" -> JSONObject().put("model", model).put("input", "ping")
                .put("max_output_tokens", 16).put("stream", false)
            "anthropic" -> JSONObject().put("model", model).put("max_tokens", 8).put("messages", msgs)
            else -> JSONObject().put("model", model).put("messages", msgs)
                .put("max_tokens", 8).put("stream", false)
        }.toString()
        val started = System.currentTimeMillis()
        val o = try {
            http.open(url, "POST", headers(proto, key), body, AgentHttp.CONNECT_MS, timeoutMs)
        } catch (e: Throwable) {
            return failFrom(e)
        }
        try {
            val raw = try { o.text(2 * 1024 * 1024) } catch (e: Throwable) { return failFrom(e) }
            if (o.code !in 200..299) return fail(kindOfCode(o.code), o.code, Provider.jsonError(raw))
            val jo = try { JSONObject(raw) } catch (_: Exception) { return fail("parse", o.code, Provider.jsonError(raw)) }
            val text = when (proto) {
                "responses" -> {
                    val ot = jo.optString("output_text", "")
                    if (ot.isNotEmpty()) ot else {
                        val sb = StringBuilder()
                        val out = jo.optJSONArray("output")
                        if (out != null) for (i in 0 until out.length()) {
                            val content = out.optJSONObject(i)?.optJSONArray("content") ?: continue
                            for (j in 0 until content.length()) {
                                val t = content.optJSONObject(j)?.optString("text", "") ?: ""
                                if (t.isNotEmpty()) sb.append(t)
                            }
                        }
                        sb.toString()
                    }
                }
                "anthropic" -> {
                    val sb = StringBuilder()
                    val arr = jo.optJSONArray("content")
                    if (arr != null) for (i in 0 until arr.length()) {
                        val t = arr.optJSONObject(i)?.optString("text", "") ?: ""
                        if (t.isNotEmpty()) sb.append(t)
                    }
                    sb.toString()
                }
                else -> {
                    val ch = jo.optJSONArray("choices")
                    val first = if (ch != null && ch.length() > 0) ch.optJSONObject(0) else null
                    val content = Provider.textOf(first?.optJSONObject("message")?.opt("content")).trim()
                    if (content.isNotEmpty()) content else first?.optString("text", "") ?: ""
                }
            }
            val ms = (System.currentTimeMillis() - started).toInt()
            return JSONObject().put("ok", true).put("ms", ms).put("text", text.take(120)).toString()
        } finally {
            o.close()
        }
    }

    fun testEmbedding(
        url: String,
        key: String,
        model: String,
        allowHttp: Boolean = false,
        timeoutMs: Int = 15_000,
        cancel: Cancel? = null
    ): String {
        if (cancel?.cancelled == true) return fail("cancelled", 0, "已取消")
        val target = AgentHttp.joinPath(url, "/embeddings")
        if (!urlAllowed(target, allowHttp)) return fail("network", 0, "不允许的地址：仅支持 https，局域网 http 需开启 allowLan")
        val body = JSONObject().put("model", model).put("input", JSONArray().put("ping")).toString()
        val started = System.currentTimeMillis()
        val o = try {
            http.open(target, "POST", headers("chat", key), body, AgentHttp.CONNECT_MS, timeoutMs)
        } catch (e: Throwable) {
            return failFrom(e)
        }
        try {
            val raw = try { o.text(4 * 1024 * 1024) } catch (e: Throwable) { return failFrom(e) }
            if (o.code !in 200..299) return fail(kindOfCode(o.code), o.code, Provider.jsonError(raw))
            val jo = try { JSONObject(raw) } catch (_: Exception) { return fail("parse", o.code, Provider.jsonError(raw)) }
            val emb = jo.optJSONArray("data")?.optJSONObject(0)?.optJSONArray("embedding")
                ?: return fail("parse", o.code, Provider.jsonError(raw))
            val ms = (System.currentTimeMillis() - started).toInt()
            return JSONObject().put("ok", true).put("ms", ms).put("dim", emb.length()).toString()
        } finally {
            o.close()
        }
    }

    fun ctxWindowForSelection(modelCtx: Int, current: Int): Int =
        if (modelCtx > 0) modelCtx.coerceIn(2000, 2_000_000) else current
}
