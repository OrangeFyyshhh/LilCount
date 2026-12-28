package com.orangefish.lilcount.agent

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.orangefish.lilcount.DataStore
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** 一个模型配置（key 只在 SharedPreferences("agent")；toString 不含明文）。 */
data class AgentProfile(
    val id: String,
    val name: String,
    val proto: String,
    val baseUrl: String,
    val key: String,
    val model: String,
    val ctxWindow: Int,
    val defaultEffort: String = EffortLevel.DEFAULT.key
) {
    override fun toString(): String {
        val tail = if (key.isEmpty()) "" else if (key.length <= 4) "sk-****" else "sk-****" + key.takeLast(4)
        return "AgentProfile(id=$id, name=$name, proto=$proto, baseUrl=$baseUrl, hasKey=${key.isNotBlank()}, tail=$tail, model=$model, ctxWindow=$ctxWindow, defaultEffort=$defaultEffort)"
    }
}

data class CachedModel(val id: String, val ctx: Int)

/**
 * BYOK 与 `pref.agent.*` 读写（spec-s2 §13 / §14；Phase 1 多 profile）。
 *
 * - profile / key / baseUrl / 模型缓存只在 `getSharedPreferences("agent")`（不进账本导出）。
 * - 其它 `agent.*` 偏好落 `pref` 表，写入走 S1 既有 `prefs.set` 通道，不新开写路径。
 * - 旧键 `key.<id>` / `baseUrl.<id>` / `proto.<id>` 迁移后保留，不再作为读源。
 */
class AgentPrefs(private val ctx: Context, private val ds: DataStore?) {

    companion object {
        val IDS = listOf("chat", "responses", "anthropic")
        private val NAMES = mapOf(
            "chat" to "OpenAI Chat",
            "responses" to "OpenAI Responses",
            "anthropic" to "Anthropic"
        )
        private val PRESET = mapOf(
            "chat" to "https://api.openai.com/v1",
            "responses" to "https://api.openai.com/v1",
            "anthropic" to "https://api.anthropic.com/v1"
        )
        const val TIMEOUT_DEF = 60_000
        const val TIMEOUT_MIN = 10_000
        const val TIMEOUT_MAX = 300_000
        const val CTX_DEF = 128_000
        const val CTX_MIN = 2_000
        const val CTX_MAX = 2_000_000
        fun isId(id: String): Boolean = PRESET.containsKey(id)
        fun preset(id: String): String = PRESET[id] ?: PRESET["chat"]!!
        internal fun protoName(id: String): String = when (id) {
            "responses" -> "Responses"
            "anthropic" -> "Anthropic"
            else -> "Chat"
        }
    }

    private val sp get() = ctx.getSharedPreferences("agent", Context.MODE_PRIVATE)
    private val store = SessionStore(ds)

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

    private fun legacyProvider(): String {
        val id = text("agent.provider", "chat")
        return if (isId(id)) id else "chat"
    }

    /* ---------------- 多 profile 存储 / 迁移 ---------------- */

    private fun normUrl(proto: String, url: String): String {
        val v = url.trim().trimEnd('/')
        return if (v.isEmpty()) preset(proto) else v
    }

    private fun parseProfiles(raw: String?): ArrayList<AgentProfile>? {
        if (raw.isNullOrBlank()) return null
        return try {
            val arr = JSONArray(raw)
            val out = ArrayList<AgentProfile>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id", "")
                val proto = o.optString("proto", "")
                if (id.isEmpty() || !isId(proto)) continue
                out.add(
                    AgentProfile(
                        id, o.optString("name", id), proto,
                        normUrl(proto, o.optString("baseUrl", "")),
                        o.optString("key", ""), o.optString("model", ""),
                        o.optInt("ctxWindow", CTX_DEF).coerceIn(CTX_MIN, CTX_MAX),
                        EffortLevel.keyOr(o.optString("defaultEffort", EffortLevel.DEFAULT.key))
                    )
                )
            }
            if (out.isEmpty()) null else out
        } catch (_: Exception) {
            null
        }
    }

    /** 惰性、一次、幂等：profiles 缺失或损坏时从旧键重建 3 个基础 profile（旧值全保留）。 */
    fun ensureMigrated() {
        val sp = sp
        if (parseProfiles(sp.getString("profiles", null)) != null) return
        val oldProto = legacyProvider()
        val oldModel = text("agent.model", "").trim()
        val oldCtx = num("agent.ctxWindow", CTX_DEF).coerceIn(CTX_MIN, CTX_MAX)
        val arr = JSONArray()
        for (id in IDS) {
            arr.put(
                JSONObject()
                    .put("id", id)
                    .put("name", NAMES[id] ?: id)
                    .put("proto", id)
                    .put("baseUrl", normUrl(id, sp.getString("baseUrl.$id", "") ?: ""))
                    .put("key", sp.getString("key.$id", "") ?: "")
                    .put("model", if (id == oldProto) oldModel else "")
                    .put("ctxWindow", if (id == oldProto) oldCtx else CTX_DEF)
                    .put("defaultEffort", EffortLevel.DEFAULT.key)
            )
        }
        sp.edit().putString("profiles", arr.toString()).putString("active", oldProto).apply()
    }

    private fun readProfiles(): ArrayList<AgentProfile> {
        ensureMigrated()
        return parseProfiles(sp.getString("profiles", null)) ?: ArrayList()
    }

    private fun writeProfiles(list: List<AgentProfile>, activeId: String? = null) {
        val arr = JSONArray()
        for (p in list) {
            arr.put(
                JSONObject()
                    .put("id", p.id).put("name", p.name).put("proto", p.proto)
                    .put("baseUrl", normUrl(p.proto, p.baseUrl)).put("key", p.key)
                    .put("model", p.model).put("ctxWindow", p.ctxWindow.coerceIn(CTX_MIN, CTX_MAX))
                    .put("defaultEffort", EffortLevel.keyOr(p.defaultEffort))
            )
        }
        val e = sp.edit().putString("profiles", arr.toString())
        if (activeId != null) e.putString("active", activeId)
        e.apply()
    }

    private fun newId(existing: Collection<AgentProfile>): String {
        val ids = existing.map { it.id }.toSet()
        var id: String
        do { id = "p_" + UUID.randomUUID().toString().replace("-", "").take(8) } while (id in ids)
        return id
    }

    private fun findForProto(list: List<AgentProfile>, proto: String): AgentProfile? {
        val active = sp.getString("active", "") ?: ""
        val matches = list.filter { it.proto == proto }
        return matches.firstOrNull { it.id == active } ?: matches.firstOrNull()
    }

    private fun syncPrefs(p: AgentProfile) {
        if (ds != null) put(
            JSONObject()
                .put("agent.provider", p.proto)
                .put("agent.model", p.model)
                .put("agent.ctxWindow", p.ctxWindow)
        )
    }

    fun profiles(): List<AgentProfile> = readProfiles()

    fun activeProfile(): AgentProfile {
        val list = readProfiles()
        val active = sp.getString("active", "") ?: ""
        return list.firstOrNull { it.id == active }
            ?: list.firstOrNull()
            ?: AgentProfile("chat", NAMES["chat"]!!, "chat", preset("chat"), "", "", CTX_DEF)
    }

    fun setActive(id: String): Boolean {
        val list = readProfiles()
        val p = list.firstOrNull { it.id == id } ?: return false
        val prev = activeProfile().id
        sp.edit().putString("active", id).apply()
        syncPrefs(p)
        /* r2-m3：切换生效配置时旧配置下未发出的队列不带过去。 */
        if (prev != id) clearQueue()
        return true
    }

    fun addProfile(name: String? = null, proto: String = "chat"): AgentProfile {
        val list = readProfiles()
        val pr = if (isId(proto)) proto else "chat"
        var n = 1
        while (list.any { it.name == "新配置 $n" }) n++
        val nm = name?.trim()?.takeIf { it.isNotEmpty() } ?: "新配置 $n"
        val p = AgentProfile(newId(list), nm, pr, preset(pr), "", "", CTX_DEF)
        list.add(p)
        writeProfiles(list)
        return p
    }

    /** 按 id 更新；key 空白字符串 = 保留原 key（清除用 [clearProfileKey]）。 */
    fun saveProfile(p: AgentProfile): Boolean {
        val list = readProfiles()
        val i = list.indexOfFirst { it.id == p.id }
        if (i < 0) return false
        val old = list[i]
        val proto = if (isId(p.proto)) p.proto else old.proto
        val key = if (p.key.isBlank()) old.key else p.key.trim()
        val effort = EffortLevel.parse(p.defaultEffort)?.key ?: EffortLevel.keyOr(old.defaultEffort)
        list[i] = AgentProfile(
            p.id, p.name.trim().ifEmpty { old.name }, proto,
            normUrl(proto, p.baseUrl), key, p.model.trim(),
            p.ctxWindow.coerceIn(CTX_MIN, CTX_MAX), effort
        )
        writeProfiles(list)
        return true
    }

    fun clearProfileKey(id: String) {
        val list = readProfiles()
        val i = list.indexOfFirst { it.id == id }
        if (i < 0) return
        list[i] = list[i].copy(key = "")
        writeProfiles(list)
    }

    fun deleteProfile(id: String): Boolean {
        val list = readProfiles()
        if (list.size <= 1) return false
        if (!list.removeAll { it.id == id }) return false
        val active = sp.getString("active", "") ?: ""
        val next = if (active == id) list.first() else null
        writeProfiles(list, next?.id)
        sp.edit().remove("models.$id").apply()
        if (next != null) syncPrefs(next)
        return true
    }

    fun renameProfile(id: String, name: String) {
        val list = readProfiles()
        val i = list.indexOfFirst { it.id == id }
        if (i < 0) return
        val nm = name.trim()
        if (nm.isEmpty()) return
        list[i] = list[i].copy(name = nm)
        writeProfiles(list)
    }

    fun maskKey(key: String): String = when {
        key.isEmpty() -> ""
        key.length <= 4 -> "sk-****"
        else -> "sk-****" + key.takeLast(4)
    }

    fun modelsCache(profileId: String): String = sp.getString("models.$profileId", "") ?: ""

    fun putModelsCache(profileId: String, json: String) {
        sp.edit().putString("models.$profileId", json).apply()
    }

    /* ---------------- 会话 / 缓存 / 排队 / 书目（ascii-core D3 + agent-history D2/D3/D7） ---------------- */
    private class Cur(val state: SessionState, val draft: Boolean)
    private class Slot(var cur: Cur?, var workspace: String)
    private val lock = Any()
    private val slots = HashMap<String, Slot>()
    private fun normSlot(slot: String): String = if (slot == SLOT_READER) SLOT_READER else SLOT_MAIN
    private fun newSessionId(): String = "s" + UUID.randomUUID().toString().replace("-", "")
    private fun fresh(profileId: String) = SessionState(newSessionId(), profileId, null, null)
    private fun normSession(s: SessionState): SessionState {
        val model = s.modelOverride?.trim()?.takeIf { it.isNotEmpty() }
        val effort = s.effortOverride?.let { EffortLevel.parse(it)?.key }
        return if (model == s.modelOverride && effort == s.effortOverride) s else s.copy(modelOverride = model, effortOverride = effort)
    }
    private fun textOrNull(key: String): String? = text(key, "").takeIf { it.isNotBlank() }
    private fun modelKey(id: String) = "agent.sess.model.$id"
    private fun effortKey(id: String) = "agent.sess.effort.$id"
    private fun putOverrides(s: SessionState) {
        put(JSONObject().put(modelKey(s.sessionId), s.modelOverride ?: "").put(effortKey(s.sessionId), s.effortOverride ?: ""))
    }
    fun session(slot: String = SLOT_MAIN): SessionState = synchronized(lock) {
        val key = normSlot(slot); val active = activeProfile()
        val sl = slots[key]; val c = sl?.cur
        if (c != null && c.state.profileId == active.id) {
            val n = normSession(c.state)
            if (n != c.state) sl?.cur = Cur(n, c.draft)
            return n
        }
        val f = fresh(active.id)
        if (sl == null) slots[key] = Slot(Cur(f, true), WS_DEFAULT) else sl.cur = Cur(f, true)
        f
    }
    fun currentSessionId(slot: String = SLOT_MAIN): String = session(slot).sessionId
    fun isDraft(slot: String = SLOT_MAIN): Boolean = synchronized(lock) { slots[normSlot(slot)]?.cur?.draft != false }
    fun workspaceOf(slot: String = SLOT_MAIN): String = synchronized(lock) { slots[normSlot(slot)]?.workspace ?: WS_DEFAULT }
    fun setWorkspace(workspace: String, slot: String = SLOT_READER): SessionState {
        val ws = normWorkspace(workspace); val key = normSlot(slot)
        return synchronized(lock) {
            if (slots[key]?.workspace == ws) return@synchronized session(key)
            slots[key] = Slot(null, ws)
            session(key)
        }
    }
    fun newSession(slot: String = SLOT_MAIN): SessionState = synchronized(lock) {
        val key = normSlot(slot)
        val f = fresh(activeProfile().id)
        slots[key] = Slot(Cur(f, true), slots[key]?.workspace ?: WS_DEFAULT)
        f
    }
    fun commitDraft(slot: String = SLOT_MAIN): SessionState = synchronized(lock) {
        val key = normSlot(slot); val sl = slots[key]; val c = sl?.cur
        val ws = sl?.workspace ?: WS_DEFAULT; val active = activeProfile()
        val draft = c == null || c.state.profileId != active.id || c.draft
        val s = if (c != null && c.state.profileId == active.id) normSession(c.state) else fresh(active.id)
        if (draft) {
            if (ws == WS_DEFAULT) store.putSession(s)
            putOverrides(s)
            if (sl == null) slots[key] = Slot(Cur(s, false), ws) else sl.cur = Cur(s, false)
        } else if (c != null && s != c.state) sl?.cur = Cur(s, false)
        s
    }
    fun openSession(sessionId: String, slot: String = SLOT_MAIN): SessionState = synchronized(lock) {
        val key = normSlot(slot)
        val foundWs = store.workspaceOfSession(sessionId)
        val ws = foundWs ?: (slots[key]?.workspace ?: WS_DEFAULT)
        val m = textOrNull(modelKey(sessionId))
        val e = textOrNull(effortKey(sessionId))?.let { EffortLevel.parse(it)?.key }
        val s = normSession(SessionState(sessionId, activeProfile().id, m, e))
        if (ws == WS_DEFAULT) store.putSession(s)
        slots[key] = Slot(Cur(s, false), ws)
        s
    }
    fun resetSession(slot: String? = null) {
        synchronized(lock) { if (slot == null) slots.clear() else slots.remove(normSlot(slot)) }
    }
    fun sessionModel(sessionId: String = currentSessionId()): String? =
        if (sessionId == currentSessionId()) session().modelOverride else textOrNull(modelKey(sessionId))?.trim()?.takeIf { it.isNotEmpty() }
    fun sessionEffort(sessionId: String = currentSessionId()): String? =
        if (sessionId == currentSessionId()) session().effortOverride else textOrNull(effortKey(sessionId))?.let { EffortLevel.parse(it)?.key }
    fun effectiveModel(sessionId: String = currentSessionId()): String = sessionModel(sessionId)?.takeIf { it.isNotBlank() } ?: defaultModel()
    fun effectiveEffort(sessionId: String = currentSessionId()): String = sessionEffort(sessionId)?.takeIf { EffortLevel.parse(it) != null } ?: defaultEffort()
    fun defaultModel(): String = activeProfile().model
    fun defaultEffort(): String = EffortLevel.keyOr(activeProfile().defaultEffort)
    private fun saveCurrent(next: SessionState): SessionState = synchronized(lock) {
        val sl = slots[SLOT_MAIN]; val draft = sl?.cur?.draft ?: true
        if (!draft) {
            if (sl?.workspace == WS_DEFAULT) store.putSession(next)
            putOverrides(next)
        }
        if (sl == null) slots[SLOT_MAIN] = Slot(Cur(next, draft), WS_DEFAULT) else sl.cur = Cur(next, draft)
        next
    }
    fun setSessionModel(model: String?): SessionState = synchronized(lock) {
        val next = normSession(session().copy(modelOverride = model?.trim()?.takeIf { it.isNotEmpty() }))
        saveCurrent(next)
    }
    fun setSessionEffort(effort: String?): SessionState = synchronized(lock) {
        val base = session()
        if (effort != null && EffortLevel.parse(effort) == null) return base
        saveCurrent(base.copy(effortOverride = effort?.let { EffortLevel.parse(it)?.key }))
    }
    fun clearSessionOverrides(): SessionState = synchronized(lock) {
        saveCurrent(session().copy(modelOverride = null, effortOverride = null))
    }
    fun cachedModels(profileId: String = activeProfile().id): List<CachedModel> {
        val raw = modelsCache(profileId); if (raw.isBlank()) return emptyList()
        return try {
            val arr = JSONObject(raw).optJSONArray("models") ?: return emptyList()
            val seen = HashSet<String>(); val out = ArrayList<CachedModel>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id", "").trim()
                if (id.isEmpty() || !seen.add(id)) continue
                out.add(CachedModel(id, o.optInt("ctx", 0)))
            }
            out
        } catch (_: Exception) { emptyList() }
    }
    fun pullModels(profileId: String = activeProfile().id, cancel: Cancel? = null): String {
        val p = profiles().firstOrNull { it.id == profileId } ?: activeProfile()
        val raw = AgentModels.fetchModels(p.proto, p.baseUrl, p.key, allowLan(), cancel)
        try {
            val o = JSONObject(raw)
            if (o.optBoolean("ok", false)) {
                val src = o.optJSONArray("models") ?: JSONArray(); val cache = JSONArray()
                for (i in 0 until src.length()) {
                    val m = src.optJSONObject(i) ?: continue
                    val id = m.optString("id", "")
                    if (id.isNotEmpty()) cache.put(JSONObject().put("id", id).put("ctx", m.optInt("ctx", 0)))
                }
                putModelsCache(p.id, JSONObject().put("at", System.currentTimeMillis())
                    .put("models", cache).put("truncated", o.optBoolean("truncated", false)).toString())
            }
        } catch (_: Exception) { /* 失败原样返回，旧缓存不动 */ }
        return raw
    }
    fun bookRefs(): List<BookCatalog.Ref> = BookCatalog.list(ctx)
    fun citationSnippets(bookIds: List<String>, query: String, limit: Int = 4): List<BookCatalog.Citation> =
        BookCatalog.snippets(ctx, ds, bookIds, query, limit)
    fun queue(): List<QueuedMessage> = store.queueList()
    fun enqueue(text: String): QueuedMessage {
        val t = text.trim(); val now = System.currentTimeMillis()
        return if (t.isEmpty()) QueuedMessage("", t, now) else store.queueAdd(t, now)
    }
    fun removeQueued(id: String): Boolean = store.queueRemove(id)
    fun clearQueue(): Boolean = store.queueClear()

    /* ---------------- 全局偏好 ---------------- */

    fun provider(): String = activeProfile().proto

    fun model(): String = activeProfile().model

    /** spec §13：用户可设 10–300s，越界夹到区间。 */
    fun timeoutMs(): Int = num("agent.timeoutMs", TIMEOUT_DEF).coerceIn(TIMEOUT_MIN, TIMEOUT_MAX)

    fun maxTokens(): Int = num("agent.maxTokens", 2048).coerceIn(64, 32_000)

    fun ctxWindow(): Int = activeProfile().ctxWindow

    fun vector(): Boolean = bool("agent.vector", true)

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

    fun key(id: String): String = findForProto(readProfiles(), id)?.key ?: ""

    fun baseUrl(id: String): String {
        val p = findForProto(readProfiles(), id)
        return normUrl(id, p?.baseUrl ?: "")
    }

    fun proto(id: String): String {
        val v = sp.getString("baseUrl.$id", "") ?: ""
        if (v.isBlank()) sp.edit().putString("baseUrl.$id", preset(id)).apply()
        return id
    }

    /** 当前协议是否允许发请求：开启局域网 HTTP 时只放行 RFC1918 / 127.0.0.1 / localhost。 */
    fun urlAllowed(url: String): Boolean {
        if (!url.lowercase().startsWith("http://")) return true
        if (!allowLan()) return false
        val host = try { java.net.URL(url).host ?: "" } catch (_: Exception) { return false }
        return AgentHttp.isLanHost(host)
    }

    fun keyTail(id: String): String {
        val k = key(id)
        return if (k.length <= 4) "" else k.substring(k.length - 4)
    }

    fun hasKey(id: String): Boolean = key(id).isNotBlank()

    fun configured(): Boolean = activeProfile().let { it.key.isNotBlank() && it.model.isNotBlank() }

    fun saveProvider(id: String, key: String?, baseUrl: String?, clear: Boolean) {
        if (!isId(id)) return
        val list = readProfiles()
        var idx = findForProto(list, id)?.let { p -> list.indexOfFirst { it.id == p.id } } ?: -1
        val old: AgentProfile
        if (idx < 0) {
            var n = 1
            while (list.any { it.name == "新配置 $n" }) n++
            old = AgentProfile(newId(list), "新配置 $n", id, preset(id), "", "", CTX_DEF)
            list.add(old)
            idx = list.size - 1
        } else old = list[idx]
        val newKey = when {
            clear -> ""
            !key.isNullOrBlank() -> key.trim()
            else -> old.key
        }
        val newBase = if (baseUrl != null) normUrl(id, baseUrl) else normUrl(id, old.baseUrl)
        list[idx] = old.copy(proto = id, baseUrl = newBase, key = newKey)
        writeProfiles(list)
        val e = sp.edit()
        if (clear) e.remove("key.$id")
        else if (key != null && key.isNotBlank()) e.putString("key.$id", key.trim())
        if (baseUrl != null) {
            val b = baseUrl.trim().trimEnd('/')
            if (b.isEmpty()) e.remove("baseUrl.$id") else e.putString("baseUrl.$id", b)
        }
        e.putString("proto.$id", id).apply()
        if (sp.getString("active", "") == old.id) syncPrefs(list[idx])
    }

    /* ---------------- 设置面（桥：agentSettings） ---------------- */

    fun settingsJson(): String {
        val list = readProfiles()
        val act = activeProfile()
        val providers = JSONArray()
        for (id in IDS) {
            providers.put(
                JSONObject()
                    .put("id", id)
                    .put("baseUrl", baseUrl(id))
                    .put("hasKey", hasKey(id))
                    .put("tail", keyTail(id))
            )
        }
        val profs = JSONArray()
        for (p in list) {
            profs.put(
                JSONObject()
                    .put("id", p.id).put("name", p.name).put("proto", p.proto)
                    .put("baseUrl", normUrl(p.proto, p.baseUrl))
                    .put("hasKey", p.key.isNotBlank())
                    .put("tail", if (p.key.length <= 4) "" else p.key.takeLast(4))
                    .put("model", p.model).put("ctxWindow", p.ctxWindow)
            )
        }
        return JSONObject()
            .put("providers", providers)
            .put("active", act.proto)
            .put("model", act.model)
            .put("configured", act.key.isNotBlank() && act.model.isNotBlank())
            .put("timeoutMs", timeoutMs())
            .put("maxTokens", maxTokens())
            .put("ctxWindow", act.ctxWindow)
            .put("vector", vector())
            .put("embedUrl", embedUrl())
            .put("embedModel", embedModel())
            .put("proactive", proactive())
            .put("consent", consent())
            .put("allowLan", allowLan())
            .put("keyInvalid", keyInvalid())
            .put("callName", callName())
            .put("profiles", profs)
            .put("activeProfileId", act.id)
            .toString()
    }

    /**
     * 桥：`agentSettingsSave(json)`。语义兼容旧 WebView：`provider` 指定 proto，
     * 找该 proto 的 profile（优先 active）并设为 active；key 留空不改，clearKey=true 才清。
     */
    fun saveSettingsJson(json: String): String {
        val o = try { JSONObject(json) } catch (_: Exception) {
            return agentError("E_SYNTAX", "设置不是合法 JSON")
        }
        val pid = o.optString("provider", provider()).ifEmpty { provider() }
        if (!isId(pid)) return agentError("E_SYNTAX", "未知协议 $pid")
        val list = readProfiles()
        var idx = findForProto(list, pid)?.let { p -> list.indexOfFirst { it.id == p.id } } ?: -1
        if (idx < 0) {
            var n = 1
            while (list.any { it.name == "新配置 $n" }) n++
            list.add(AgentProfile(newId(list), "新配置 $n", pid, preset(pid), "", "", CTX_DEF))
            idx = list.size - 1
        }
        val old = list[idx]
        val clear = o.optBoolean("clearKey", false)
        val newKey = if (clear) "" else o.optString("key", "").trim().ifEmpty { old.key }
        val newBase = if (o.has("baseUrl")) normUrl(pid, o.optString("baseUrl", "")) else normUrl(pid, old.baseUrl)
        val newModel = if (o.has("model")) o.optString("model", "").trim() else old.model
        val newCtx = if (o.has("ctxWindow")) o.optInt("ctxWindow", CTX_DEF).coerceIn(CTX_MIN, CTX_MAX) else old.ctxWindow
        val updated = old.copy(proto = pid, baseUrl = newBase, key = newKey, model = newModel, ctxWindow = newCtx)
        list[idx] = updated
        writeProfiles(list, updated.id)
        val e = sp.edit()
        if (clear) e.remove("key.$pid") else if (o.has("key") && newKey.isNotBlank()) e.putString("key.$pid", newKey)
        if (o.has("baseUrl")) {
            val b = o.optString("baseUrl", "").trim().trimEnd('/')
            if (b.isEmpty()) e.remove("baseUrl.$pid") else e.putString("baseUrl.$pid", b)
        }
        e.putString("proto.$pid", pid).apply()
        val p = JSONObject()
            .put("agent.provider", updated.proto)
            .put("agent.model", updated.model)
            .put("agent.ctxWindow", updated.ctxWindow)
        if (o.has("timeoutMs")) p.put("agent.timeoutMs", o.optInt("timeoutMs", TIMEOUT_DEF).coerceIn(TIMEOUT_MIN, TIMEOUT_MAX))
        if (o.has("maxTokens")) p.put("agent.maxTokens", o.optInt("maxTokens", 2048).coerceIn(64, 32_000))
        if (o.has("vector")) p.put("agent.vector", o.optBoolean("vector", true))
        if (o.has("proactive")) p.put("agent.proactive", o.optBoolean("proactive", true))
        if (o.has("consent")) p.put("agent.consent", o.optBoolean("consent", false))
        if (o.has("allowLan")) p.put("agent.allowLan", o.optBoolean("allowLan", false))
        if (o.has("callName")) p.put("agent.callName", o.optString("callName", "").trim())
        if (o.has("embedUrl")) p.put("agent.embedUrl", o.optString("embedUrl", "").trim())
        if (o.has("embedModel")) p.put("agent.embedModel", o.optString("embedModel", "").trim())
        if (o.has("embedBatch")) p.put("agent.embedBatch", o.optInt("embedBatch", 32).coerceIn(1, 128))
        if (clear || (o.has("key") && o.optString("key", "").isNotBlank())) p.put("agent.keyInvalid", false)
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
