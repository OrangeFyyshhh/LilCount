package com.orangefish.lilcount
import org.json.JSONObject

object ColdStartUpdate {
    const val PREF_PROMPT = "updatePrompt"
    const val PREF_HINT = "updateHint"
    const val PREF_IGNORED = "updateIgnored"
    const val INTERVAL_MS: Long = 24L * 60 * 60 * 1000
    private val lock = Any()
    private var started = false
    @JvmStatic fun tryAcquireProcess(): Boolean = synchronized(lock) { if (started) false else { started = true; true } }
    @JvmStatic fun resetForTest() { synchronized(lock) { started = false } }
    /** 严格校验通过返回已补 "url" 字段的 JSONObject；任何字段不合格或异常返回 null。 */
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
}
