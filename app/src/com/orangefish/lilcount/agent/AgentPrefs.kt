package com.orangefish.lilcount.agent

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.orangefish.lilcount.DataStore
import org.json.JSONArray
import org.json.JSONObject

/**
 * BYOK 与 `pref.agent.*` 读写（spec-s2 §13 / §14）。
 *
 * - key / baseUrl / proto 只在 `getSharedPreferences("agent")`（spec §14.1：`pref` 表会进账本导出）。
 * - 其它 `agent.*` 偏好落 `pref` 表，写入走 S1 既有 `prefs.set` 通道（[DataStore.dataApply]），不新开写路径。
 * - 读一律经 [prefText] / [prefBool] / [prefInt]（W2 提供，同包 internal），不复制一份。
 */
class AgentPrefs(private val ctx: Context, private val ds: DataStore?) {

    companion object {
        /** 三个协议（spec §3）：id 就是协议名，`proto.<id>` 再存一份便于以后挂厂商别名。 */
        val IDS = listOf("chat", "responses", "anthropic")
        private val PRESET = mapOf(
            "chat" to "https://api.openai.com/v1",
            "responses" to "https://api.openai.com/v1",
            "anthropic" to "https://api.anthropic.com/v1"
        )
        const val TIMEOUT_DEF = 60_000
        const val TIMEOUT_MIN = 10_000
        const val TIMEOUT_MAX = 300_000
        fun isId(id: String): Boolean = PRESET.containsKey(id)
        fun preset(id: String): String = PRESET[id] ?: PRESET["chat"]!!
    }

    private val sp get() = ctx.getSharedPreferences("agent", Context.MODE_PRIVATE)

    private fun <T> db(block: (SQLiteDatabase) -> T): T? = ds?.withDb(block)

    /* ---------------- 会话偏好（pref 表） ---------------- */

    fun text(key: String, def: String): String = db { prefText(it, key, def) } ?: def
    fun bool(key: String, def: Boolean): Boolean = db { prefBool(it, key, def) } ?: def
    fun num(key: String, def: Int): Int = db { prefInt(it, key, def) } ?: def

    /** 写偏好：走 S1 的 `prefs.set`（同一把锁、同一条写连接），返回 `ok`/`queued`/`error`。 */
    fun put(values: JSONObject): String {
        if (values.length() == 0) return "ok"
        val op = JSONObject().put("op", "prefs.set").put("prefs", values)
        return ds?.dataApply(op.toString()) ?: "error"
    }

    fun provider(): String {
        val id = text("agent.provider", "chat")
        return if (isId(id)) id else "chat"
    }

    fun model(): String = text("agent.model", "")

    /** spec §13：用户可设 10–300s，越界夹到区间。 */
    fun timeoutMs(): Int = num("agent.timeoutMs", TIMEOUT_DEF).coerceIn(TIMEOUT_MIN, TIMEOUT_MAX)

    fun maxTokens(): Int = num("agent.maxTokens", 2048).coerceIn(64, 32_000)

    fun ctxWindow(): Int = num("agent.ctxWindow", 128_000).coerceIn(2_000, 2_000_000)

    fun vector(): Boolean = bool("agent.vector", false)

    fun proactive(): Boolean = bool("agent.proactive", true)

    fun consent(): Boolean = bool("agent.consent", false)

    fun allowLan(): Boolean = bool("agent.allowLan", false)

    fun keyInvalid(): Boolean = bool("agent.keyInvalid", false)

    fun callName(): String = text("agent.callName", "")

    fun currency(): String = text("agent.currency", "¥")

    fun embedUrl(): String = text("agent.embedUrl", "")

    fun embedModel(): String = text("agent.embedModel", "")

    fun embedBatch(): Int = num("agent.embedBatch", 32).coerceIn(1, 128)

    /* ---------------- BYOK（SharedPreferences，不进导出） ---------------- */

    fun key(id: String): String = sp.getString("key.$id", "") ?: ""

    fun baseUrl(id: String): String {
        val v = sp.getString("baseUrl.$id", "") ?: ""
        return if (v.isBlank()) preset(id) else v
    }

    fun proto(id: String): String {
        val v = sp.getString("baseUrl.$id", "") ?: ""
        if (v.isBlank()) sp.edit().putString("baseUrl.$id", preset(id)).apply()
        return id
    }

    /** 当前协议是否允许发请求：开启局域网 HTTP 时只放行 RFC1918 / 127.0.0.1 / localhost（spec §3）。 */
    fun urlAllowed(url: String): Boolean {
        if (!url.lowercase().startsWith("http://")) return true
        if (!allowLan()) return false
        val host = try { java.net.URL(url).host ?: "" } catch (_: Exception) { return false }
        return AgentHttp.isLanHost(host)
    }

    /** 只露后 4 位（spec §14.1）：`sk-****abcd`；空 key 返回空串。 */
    fun keyTail(id: String): String {
        val k = key(id)
        return if (k.length <= 4) "" else k.substring(k.length - 4)
    }

    fun hasKey(id: String): Boolean = key(id).isNotBlank()

    /** 当前协议配齐了（key + 模型名）才允许发；spec §15「未配 key 输入框禁用」。 */
    fun configured(): Boolean = hasKey(provider()) && model().isNotBlank()

    fun saveProvider(id: String, key: String?, baseUrl: String?, clear: Boolean) {
        if (!isId(id)) return
        val e = sp.edit()
        if (clear) e.remove("key.$id")
        else if (key != null && key.isNotBlank()) e.putString("key.$id", key.trim())
        if (baseUrl != null) {
            val b = baseUrl.trim()
            if (b.isEmpty()) e.remove("baseUrl.$id") else e.putString("baseUrl.$id", b)
        }
        e.putString("proto.$id", id)
        e.apply()
    }

    /* ---------------- 设置面（桥：agentSettings） ---------------- */

    fun settingsJson(): String {
        val arr = JSONArray()
        for (id in IDS) {
            arr.put(
                JSONObject()
                    .put("id", id)
                    .put("baseUrl", baseUrl(id))
                    .put("hasKey", hasKey(id))
                    .put("tail", keyTail(id))
            )
        }
        return JSONObject()
            .put("providers", arr)
            .put("active", provider())
            .put("model", model())
            .put("configured", configured())
            .put("timeoutMs", timeoutMs())
            .put("maxTokens", maxTokens())
            .put("ctxWindow", ctxWindow())
            .put("vector", vector())
            .put("embedUrl", embedUrl())
            .put("embedModel", embedModel())
            .put("proactive", proactive())
            .put("consent", consent())
            .put("allowLan", allowLan())
            .put("keyInvalid", keyInvalid())
            .put("callName", callName())
            .toString()
    }

    /**
     * 桥：`agentSettingsSave(json)`。字段全部可选；`key` 留空 = 不改，`clearKey=true` 才删。
     * 返回 `{"ok":true,"mirror":"<lilcount.v1 原文>"}`（镜像同步与 S1 §3.3 一致）。
     */
    fun saveSettingsJson(json: String): String {
        val o = try { JSONObject(json) } catch (_: Exception) {
            return agentError("E_SYNTAX", "设置不是合法 JSON")
        }
        val pid = o.optString("provider", provider()).ifEmpty { provider() }
        if (!isId(pid)) return agentError("E_SYNTAX", "未知协议 $pid")
        saveProvider(
            pid,
            o.optString("key", "").ifEmpty { null },
            if (o.has("baseUrl")) o.optString("baseUrl", "") else null,
            o.optBoolean("clearKey", false)
        )
        val p = JSONObject()
        if (o.has("provider")) p.put("agent.provider", pid)
        if (o.has("model")) p.put("agent.model", o.optString("model", "").trim())
        if (o.has("timeoutMs")) p.put("agent.timeoutMs", o.optInt("timeoutMs", TIMEOUT_DEF).coerceIn(TIMEOUT_MIN, TIMEOUT_MAX))
        if (o.has("ctxWindow")) p.put("agent.ctxWindow", o.optInt("ctxWindow", 128_000).coerceIn(2_000, 2_000_000))
        if (o.has("maxTokens")) p.put("agent.maxTokens", o.optInt("maxTokens", 2048).coerceIn(64, 32_000))
        if (o.has("vector")) p.put("agent.vector", o.optBoolean("vector", false))
        if (o.has("proactive")) p.put("agent.proactive", o.optBoolean("proactive", true))
        if (o.has("consent")) p.put("agent.consent", o.optBoolean("consent", false))
        if (o.has("allowLan")) p.put("agent.allowLan", o.optBoolean("allowLan", false))
        if (o.has("callName")) p.put("agent.callName", o.optString("callName", "").trim())
        if (o.has("embedUrl")) p.put("agent.embedUrl", o.optString("embedUrl", "").trim())
        if (o.has("embedModel")) p.put("agent.embedModel", o.optString("embedModel", "").trim())
        if (o.has("embedBatch")) p.put("agent.embedBatch", o.optInt("embedBatch", 32).coerceIn(1, 128))
        /* 换 key / 换协议即清掉失效标记（spec §13：只有 401/403 才置位） */
        if (o.optBoolean("clearKey", false) || o.has("key")) p.put("agent.keyInvalid", false)
        val r = put(p)
        if (r == "error") return agentError("E_DENY", "设置写不进去（数据层未就绪）")
        val mirror = ds?.snapshot() ?: "{}"
        return JSONObject().put("ok", true).put("mirror", mirror).toString()
    }

    /** 记一条运行时状态（401/403、429）；不参与设置面展示。 */
    fun flag(key: String, value: Any) {
        put(JSONObject().put(key, value))
    }
}
