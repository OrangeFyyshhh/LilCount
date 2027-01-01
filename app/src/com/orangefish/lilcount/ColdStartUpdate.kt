package com.orangefish.lilcount
import org.json.JSONObject

object ColdStartUpdate {
    const val PREF_PROMPT = "updatePrompt"
    const val PREF_HINT = "updateHint"
    const val PREF_IGNORED = "updateIgnored"
    const val INTERVAL_MS: Long = 24L * 60 * 60 * 1000
    const val HINT_TTL_MS: Long = 7L * 24 * 60 * 60 * 1000
    private val lock = Any()
    private var started = false
    @JvmStatic fun tryAcquireProcess(): Boolean = synchronized(lock) { if (started) false else { started = true; true } }
    @JvmStatic fun resetForTest() { synchronized(lock) { started = false } }
    @JvmStatic fun parse(raw: String?): JSONObject? = try {
        if (raw == null || raw.startsWith("__ERR__")) null else {
            val o = JSONObject(raw)
            val vc = o.opt("versionCode") as? Number
            val d = vc?.toDouble() ?: Double.NaN
            val oss = o.optJSONObject("oss")?.optString("url", "")?.trim().orEmpty()
            val git = o.optJSONObject("github")?.optString("url", "")?.trim().orEmpty()
            val url = if (oss.isNotEmpty()) oss else git
            if (vc == null || !d.isFinite() || d != Math.floor(d) || d < 1.0 || d > Int.MAX_VALUE ||
                o.optString("versionName", "").isBlank() || !o.optString("sha256", "").matches(Regex("[0-9a-fA-F]{64}")) || url.isEmpty()) null
            else o.put("url", url)
        }
    } catch (_: Throwable) { null }
    @JvmStatic fun shouldPrompt(raw: String?, installedCode: Int, ignoredCode: Int, lastPromptCode: Int, lastPromptAt: Long, now: Long): Boolean {
        val o = parse(raw) ?: return false
        val code = o.getInt("versionCode")
        if (code <= installedCode) return false
        if (ignoredCode > 0 && ignoredCode == code) return false
        return !(lastPromptCode == code && now - lastPromptAt < INTERVAL_MS)
    }
    @JvmStatic fun isBusy(overlayOrSheet: Boolean, menuOrConfirm: Boolean, pageOrReaderOpen: Boolean, editFocus: Boolean, imeOpen: Boolean, forceDegraded: Boolean): Boolean =
        overlayOrSheet || menuOrConfirm || pageOrReaderOpen || editFocus || imeOpen || forceDegraded
    @JvmStatic fun readPrefObject(store: DataStore?, key: String): JSONObject? {
        if (store == null) return null
        return try {
            val rawSql = store.sqlQuery("SELECT value FROM pref WHERE key='" + key + "'")
            if (rawSql.startsWith("ERROR")) JSONObject(store.snapshot()).optJSONObject("prefs")?.opt(key) as? JSONObject else {
                val rows = JSONObject(rawSql).optJSONArray("rows")
                val txt = if (rows == null || rows.length() == 0) null else rows.optJSONArray(0)?.optString(0)
                if (txt.isNullOrEmpty() || txt == "null") null else try { JSONObject(txt) } catch (_: Throwable) { null }
            }
        } catch (_: Throwable) { null }
    }
    @JvmStatic fun writePref(store: DataStore?, key: String, value: Any?): Boolean = try {
        store?.dataApply(JSONObject().put("op", "prefs.set").put("prefs", JSONObject().put(key, value)).toString()) in setOf("ok", "queued")
    } catch (_: Throwable) { false }
    @JvmStatic fun readHint(store: DataStore?, installedCode: Int, now: Long): JSONObject? {
        val h = readPrefObject(store, PREF_HINT) ?: return null
        val at = h.optLong("at", 0L)
        if (at <= 0L || now - at >= HINT_TTL_MS) return null
        val code = h.optInt("code", 0)
        if (code <= installedCode || h.optString("name").isBlank()) return null
        val ig = readPrefObject(store, PREF_IGNORED)
        return if (ig != null && ig.optInt("code", 0) == code) null else h
    }
    @JvmStatic fun migrateLegacyIgnored(store: DataStore?, legacyJson: String?): Boolean {
        if (store == null || !store.isReady || legacyJson.isNullOrBlank()) return false
        return try {
            val r = store.sqlQuery("SELECT value FROM pref WHERE key='" + PREF_IGNORED + "'")
            val exists = if (!r.startsWith("ERROR")) (JSONObject(r).optJSONArray("rows")?.length() ?: 0) > 0
                         else JSONObject(store.snapshot()).optJSONObject("prefs")?.has(PREF_IGNORED) == true
            if (exists) return true
            val o = JSONObject(legacyJson)
            val code = o.optInt("code", 0)
            if (code <= 0) false else writePref(store, PREF_IGNORED, JSONObject().put("code", code).put("name", o.optString("name", "")))
        } catch (_: Throwable) { false }
    }
    @JvmStatic fun decide(raw: String?, installedCode: Int, store: DataStore?, busy: Boolean, now: Long, openPage: (String) -> Boolean): Boolean {
        val p = readPrefObject(store, PREF_PROMPT)
        val ig = readPrefObject(store, PREF_IGNORED)
        if (!shouldPrompt(raw, installedCode, ig?.optInt("code", 0) ?: 0, p?.optInt("code", 0) ?: 0, p?.optLong("at", 0L) ?: 0L, now)) return false
        if (!busy && raw != null && openPage(raw)) return true
        val o = parse(raw) ?: return false
        return writePref(store, PREF_HINT, JSONObject().put("code", o.optInt("versionCode", 0))
            .put("name", o.optString("versionName", "")).put("json", raw).put("at", now))
    }
}
