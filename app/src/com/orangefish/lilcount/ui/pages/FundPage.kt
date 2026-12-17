package com.orangefish.lilcount.ui.pages
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Handler
import android.os.Looper
import android.text.InputFilter
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.webkit.WebView
import android.widget.EditText
import android.widget.LinearLayout
import com.orangefish.lilcount.ui.T
import com.orangefish.lilcount.ui.applyFont
import com.orangefish.lilcount.ui.color
import com.orangefish.lilcount.ui.dp
import com.orangefish.lilcount.ui.hairline
import com.orangefish.lilcount.ui.rounded
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 查询页纯逻辑：东财详情 + 蛋卷估值候选 / 指标口径（与 0.40 一致）、缓存解码、旧 localStorage 合并。 */
internal object FundLogic {
    data class Metrics(val pe: String?, val pb: String?, val yieldPct: String?, val label: String?, val date: String?)
    data class Cache(val detail: JSONObject, val eva: JSONObject?)
    data class Legacy(val log: JSONArray, val recent: String?)

    fun indexCandidates(idx: String): List<String> {
        val c = idx.trim()
        if (!Regex("^\\d{6}$").matches(c)) return emptyList()
        val out = ArrayList<String>()
        when {
            c.startsWith("399") -> out.add("SZ$c")
            c.startsWith("000") -> out.add("SH$c")
            c.startsWith("98") -> { out.add("SZ$c"); out.add("SH$c"); out.add("CN$c") }
            c.startsWith("93") || c.startsWith("95") || c.startsWith("92") -> out.add("SH$c")
        }
        out.add(c)
        return out
    }
    fun detailUrl(code: String) =
        "https://fundmobapi.eastmoney.com/FundMNewApi/FundMNDetailInformation?FCODE=$code" +
            "&deviceid=Wap&plat=Wap&product=EFund&version=2.0.0"
    fun evaUrl(candidate: String) = "https://danjuanfunds.com/djapi/index_eva/detail/$candidate"
    fun num(o: JSONObject?, key: String): Double? {
        if (o == null || !o.has(key) || o.isNull(key)) return null
        val v = try { o.optDouble(key, Double.NaN) } catch (_: Throwable) { Double.NaN }
        return if (v.isFinite()) v else null
    }
    fun metrics(eva: JSONObject?): Metrics {
        if (eva == null) return Metrics(null, null, null, null, null)
        val pe = num(eva, "pe")?.takeIf { it > 0 }
        val pb = num(eva, "pb")?.takeIf { it > 0 }
        val yRaw = num(eva, "yeild")?.takeIf { it != 0.0 }
        val yRate = yRaw ?: pe?.let { 1.0 / it }
        val label = when (eva.optString("eva_type", "")) {
            "low" -> "低估"
            "high" -> "高估"
            else -> "适中"
        }
        val ts = num(eva, "ts")?.toLong() ?: 0L
        val date = if (ts > 0L) SimpleDateFormat("M月d日", Locale.getDefault()).format(Date(ts)) else null
        return Metrics(
            pe?.let { String.format(Locale.US, "%.2f", it) },
            pb?.let { String.format(Locale.US, "%.2f", it) },
            yRate?.let { String.format(Locale.US, "%.2f%%", it * 100.0) },
            label,
            date
        )
    }
    fun formatYi(raw: Any?): String? {
        val n = when (raw) {
            is Number -> raw.toDouble()
            is String -> raw.toDoubleOrNull()
            else -> null
        } ?: return null
        if (!n.isFinite() || n <= 0) return null
        return String.format(Locale.US, "%.2f 亿", n / 1e8)
    }
    fun encodeCache(detail: JSONObject, eva: JSONObject?): JSONObject =
        JSONObject().put("detail", detail).put("eva", eva ?: JSONObject.NULL)
    fun decodeCache(raw: String?): Cache? {
        if (raw.isNullOrBlank()) return null
        return try {
            val root = JSONObject(raw)
            val detail = root.optJSONObject("detail") ?: root.takeIf { it.has("FCODE") } ?: return null
            val eva = root.optJSONObject("eva")
            Cache(detail, eva)
        } catch (_: Throwable) {
            null
        }
    }
    private fun parseArray(raw: String?): JSONArray? {
        if (raw.isNullOrBlank()) return null
        return try {
            val v = JSONTokener(raw).nextValue()
            if (v is JSONArray) v else null
        } catch (_: Throwable) {
            null
        }
    }
    private fun codeOf(raw: String?): String? {
        val s = raw?.trim().orEmpty()
        if (s.isEmpty()) return null
        return Regex("\\d{6}").find(s)?.value
    }
    private fun recentCodes(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            when (val v = JSONTokener(raw).nextValue()) {
                is JSONArray -> (0 until v.length()).mapNotNull { codeOf(v.opt(it)?.toString()) }
                is String -> listOfNotNull(codeOf(v))
                else -> listOfNotNull(codeOf(raw))
            }
        } catch (_: Throwable) {
            listOfNotNull(codeOf(raw))
        }
    }
    fun mergeLegacy(current: JSONArray, legacyLogRaw: String?, legacyRecentRaw: String?, now: Long): Legacy {
        val map = LinkedHashMap<String, JSONObject>()
        fun add(obj: JSONObject?) {
            val code = codeOf(obj?.optString("code"))
            if (obj == null || code == null) return
            val at = obj.optLong("at", 0L).coerceAtLeast(0L)
            val old = map[code]
            if (old == null || at > old.optLong("at", 0L)) {
                map[code] = JSONObject().put("code", code)
                    .put("name", obj.optString("name", "").ifBlank { code }).put("at", at)
            }
        }
        for (i in 0 until current.length()) add(current.optJSONObject(i))
        val legacyArr = parseArray(legacyLogRaw)
        val hasLegacyLog = legacyArr != null && legacyArr.length() > 0
        if (legacyArr != null) for (i in 0 until legacyArr.length()) add(legacyArr.optJSONObject(i))
        val recents = recentCodes(legacyRecentRaw)
        if (!hasLegacyLog && map.isEmpty()) {
            recents.forEachIndexed { i, code ->
                add(JSONObject().put("code", code).put("name", code).put("at", (now - i * 1000L).coerceAtLeast(0L)))
            }
        }
        val sorted = map.values.sortedWith(compareByDescending<JSONObject> { it.optLong("at", 0L) }).take(20)
        val out = JSONArray()
        for (o in sorted) out.put(o)
        return Legacy(out, recents.firstOrNull())
    }
}

/** 可取消的请求代数（cancel 后旧线程结果一律丢弃）。 */
internal class QueryEpoch {
    private var current = 0
    @Synchronized fun begin(): Int = ++current
    @Synchronized fun cancel() { current++ }
    @Synchronized fun isCurrent(gen: Int): Boolean = gen == current
}

/**
 * 查询页（sidebar §3，A4 保留并收进侧边栏）：6 位基金代码 → 东财详情 + 蛋卷估值（PE / PB / 盈利收益率）。
 * 旧 `lilcount.fundLog/fundRecent` 从 WebView localStorage 只读迁移，旧键保留不删。
 */
class FundPage(context: Context, deps: SidebarDeps) : SidebarPage(context, deps, "查询") {
    private val main = Handler(Looper.getMainLooper())
    private val epoch = QueryEpoch()
    private val prefs get() = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private var busy = false
    private var hasResult = false
    private lateinit var input: EditText
    private lateinit var queryBtn: android.widget.TextView
    private lateinit var cancelBtn: android.widget.TextView
    private lateinit var hint: android.widget.TextView
    private lateinit var resultHost: LinearLayout
    private lateinit var logHost: LinearLayout
    @Volatile private var activeConn: HttpURLConnection? = null
    private var legacyAttempts = 0
    override fun load() {
        content.removeAllViews()
        showContent()
        val inputRow = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        input = EditText(c).apply {
            applyFont(T.font.amountInput, T.color.ink, numeric = true)
            hint = "6 位基金代码"
            setHintTextColor(c.color(T.color.ink3))
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            filters = arrayOf<InputFilter>(InputFilter.LengthFilter(6))
            isSingleLine = true
            background = rounded(c.color(T.color.surface2), c.dp(T.radius.chip).toFloat())
            val p = c.dp(T.space.m)
            setPadding(p, c.dp(T.space.s), p, c.dp(T.space.s))
            contentDescription = "基金代码"
            setText(prefs.getString(KEY_RECENT, "") ?: "")
            setSelection(text.length)
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                    query()
                    true
                } else false
            }
        }
        inputRow.addView(input, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        queryBtn = primaryButton("查询") { query() }
        inputRow.addView(queryBtn, LinearLayout.LayoutParams(c.dp(T.space.xxl * 2), LinearLayout.LayoutParams.WRAP_CONTENT)
            .apply { marginStart = c.dp(T.space.s) })
        cancelBtn = secondaryButton("取消") { cancelQuery() }.apply { visibility = View.GONE }
        inputRow.addView(cancelBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            .apply { marginStart = c.dp(T.space.s) })
        content.addView(inputRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        hint = tv("", T.font.caption, T.color.danger).apply {
            visibility = View.GONE
            setPadding(c.dp(T.space.s), c.dp(T.space.xs), 0, 0)
        }
        content.addView(hint)
        resultHost = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        content.addView(resultHost, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = c.dp(T.space.m) })
        logHost = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        content.addView(logHost, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = c.dp(T.space.l) })
        paintLog()
        val cache = FundLogic.decodeCache(prefs.getString(KEY_CACHE, null))
        if (cache != null) {
            paintResult(cache.detail, cache.eva, offline = true, at = prefs.getLong(KEY_CACHE_AT, 0L))
        } else {
            paintGuide()
        }
        if (!prefs.getBoolean(KEY_MIGRATED, false)) migrateLegacyLog()
    }
    private fun validCode(raw: String): String? {
        val code = raw.replace(Regex("\\D"), "")
        return if (code.length == 6) code else null
    }
    private fun setBusyUi(genBusy: Boolean) {
        busy = genBusy
        queryBtn.text = if (genBusy) "查询中…" else "查询"
        queryBtn.isEnabled = !genBusy
        queryBtn.alpha = if (genBusy) 0.5f else 1f
        cancelBtn.visibility = if (genBusy) View.VISIBLE else View.GONE
    }
    private fun query() {
        if (busy) return
        val code = validCode(input.text.toString())
        if (code == null) {
            hint.text = "输入 6 位基金代码"
            hint.visibility = View.VISIBLE
            return
        }
        hint.visibility = View.GONE
        prefs.edit().putString(KEY_RECENT, code).apply()
        val gen = epoch.begin()
        setBusyUi(true)
        if (hasResult) {
            resultHost.alpha = 0.35f
        } else {
            resultHost.removeAllViews()
            resultHost.addView(skeleton())
        }
        Thread({
            val detail = fetchDetail(code, gen)
            var eva: JSONObject? = null
            if (detail != null && epoch.isCurrent(gen)) {
                val idx = detail.optString("INDEXCODE", "")
                if (idx.isNotBlank() && idx != "--") eva = fetchEva(idx, gen)
            }
            main.post {
                if (!epoch.isCurrent(gen)) return@post
                setBusyUi(false)
                resultHost.alpha = 1f
                if (detail == null) {
                    val cached = FundLogic.decodeCache(prefs.getString(KEY_CACHE, null))
                    if (cached != null && prefs.getString(KEY_CACHE_CODE, "") == code) {
                        paintResult(cached.detail, cached.eva, offline = true, at = prefs.getLong(KEY_CACHE_AT, 0L))
                    } else {
                        showInlineError("查不到，检查网络后重试")
                    }
                } else {
                    val now = System.currentTimeMillis()
                    prefs.edit().putString(KEY_CACHE, FundLogic.encodeCache(detail, eva).toString())
                        .putString(KEY_CACHE_CODE, code)
                        .putLong(KEY_CACHE_AT, now).apply()
                    pushLog(code, detail.optString("SHORTNAME", code))
                    paintLog()
                    paintResult(detail, eva, offline = false, at = now)
                }
            }
        }, "lilcount-fund-query").apply { isDaemon = true }.start()
    }
    private fun cancelQuery() {
        if (!busy) return
        epoch.cancel()
        activeConn?.disconnect()
        setBusyUi(false)
        resultHost.alpha = 1f
        if (!hasResult) paintGuide()
    }
    private fun fetchDetail(code: String, gen: Int): JSONObject? {
        val raw = httpGet(FundLogic.detailUrl(code), gen) ?: return null
        return try {
            val d = JSONObject(raw).optJSONObject("Datas")
            if (d == null || d.optString("FCODE", "").isEmpty()) null else d
        } catch (_: Throwable) {
            null
        }
    }
    private fun fetchEva(idx: String, gen: Int): JSONObject? {
        for (cand in FundLogic.indexCandidates(idx)) {
            if (!epoch.isCurrent(gen)) return null
            val raw = httpGet(FundLogic.evaUrl(cand), gen) ?: continue
            try {
                val data = JSONObject(raw).optJSONObject("data")
                if (data != null && FundLogic.num(data, "pe") != null) return data
            } catch (_: Throwable) {
            }
        }
        return null
    }
    private fun httpGet(url: String, gen: Int): String? {
        if (!epoch.isCurrent(gen)) return null
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 8000
                setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13)")
                setRequestProperty("Referer", "https://fund.eastmoney.com/")
            }
            activeConn = conn
            if (!epoch.isCurrent(gen)) return null
            val code = conn.responseCode
            if (!epoch.isCurrent(gen)) return null
            val stream = if (code >= 400) conn.errorStream else conn.inputStream ?: return null
            val text = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            if (!epoch.isCurrent(gen)) return null
            if (text.isBlank()) null else text
        } catch (_: Throwable) {
            null
        } finally {
            if (activeConn === conn) activeConn = null
            conn?.disconnect()
        }
    }
    private fun activityOf(ctx: Context?): Activity? = when (ctx) {
        is Activity -> ctx
        is ContextWrapper -> activityOf(ctx.baseContext)
        else -> null
    }
    private fun findWebView(v: View?): WebView? {
        if (v is WebView) return v
        if (v is ViewGroup) for (i in 0 until v.childCount) findWebView(v.getChildAt(i))?.let { return it }
        return null
    }
    private fun migrateLegacyLog() {
        val root = activityOf(c)?.window?.decorView ?: return
        val web = findWebView(root) ?: return
        val url = try { web.url } catch (_: Throwable) { null }
        if (url == null || !url.startsWith("https://appassets.local")) {
            if (legacyAttempts++ < 20) {
                main.postDelayed({ if (isAttachedToWindow && !prefs.getBoolean(KEY_MIGRATED, false)) migrateLegacyLog() }, 500)
            }
            return
        }
        val js = "(function(){try{return JSON.stringify({log:localStorage.getItem('lilcount.fundLog')||" +
            "localStorage.getItem('strangeluv.fundLog')||'',recent:localStorage.getItem('lilcount.fundRecent')||" +
            "localStorage.getItem('strangeluv.fundRecent')||''})}catch(e){return ''}})()"
        try {
            web.evaluateJavascript(js) { value ->
                if (value == null || value == "null" || prefs.getBoolean(KEY_MIGRATED, false)) return@evaluateJavascript
                val decoded = try { JSONTokener(value).nextValue() as? String } catch (_: Throwable) { null } ?: return@evaluateJavascript
                val o = try { JSONObject(decoded) } catch (_: Throwable) { return@evaluateJavascript }
                val merged = FundLogic.mergeLegacy(loadLog(), o.optString("log", ""), o.optString("recent", ""),
                    System.currentTimeMillis())
                val ed = prefs.edit().putString(KEY_LOG, merged.log.toString()).putBoolean(KEY_MIGRATED, true)
                if (merged.recent != null && prefs.getString(KEY_RECENT, "").isNullOrEmpty()) {
                    ed.putString(KEY_RECENT, merged.recent)
                    if (::input.isInitialized && input.text.isEmpty()) input.setText(merged.recent)
                }
                ed.apply()
                if (::logHost.isInitialized) paintLog()
            }
        } catch (_: Throwable) {
        }
    }
    private fun paintGuide() {
        hasResult = false
        resultHost.alpha = 1f
        resultHost.removeAllViews()
        resultHost.addView(tv("输入 6 位基金代码", T.font.body, T.color.ink2).apply {
            gravity = Gravity.CENTER
            val p = c.dp(T.space.xl)
            setPadding(p, p, p, p)
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
    }
    private fun showInlineError(message: String) {
        hasResult = false
        resultHost.alpha = 1f
        resultHost.removeAllViews()
        resultHost.addView(tv(message, T.font.body, T.color.danger).apply {
            gravity = Gravity.CENTER
            val p = c.dp(T.space.l)
            setPadding(p, p, p, p)
        })
    }
    private fun paintResult(detail: JSONObject, eva: JSONObject?, offline: Boolean, at: Long) {
        hasResult = true
        resultHost.alpha = 1f
        resultHost.removeAllViews()
        val card = card()
        val name = detail.optString("SHORTNAME", detail.optString("FCODE", ""))
        val code = detail.optString("FCODE", "")
        card.addView(tv(name, T.font.title, T.color.ink))
        val type = detail.optString("FTYPE", "基金") + (detail.optString("RISKLEVEL", "").takeIf { it.isNotBlank() && it != "--" }?.let { " · R$it" } ?: "")
        card.addView(tv("$code · $type", T.font.caption, T.color.ink3))
        val nav = detail.optString("DWJZ", "")
        if (nav.isNotEmpty() && nav != "--") {
            card.addView(amount(nav, T.font.num, T.color.ink).apply {
                setPadding(0, c.dp(T.space.m), 0, 0)
            })
            card.addView(tv("单位净值 " + detail.optString("FSRQ", ""), T.font.caption, T.color.ink3))
        }
        val m = FundLogic.metrics(eva)
        if (eva != null) {
            m.pe?.let { card.addView(keyValueRow("PE", it)) }
            m.pb?.let { card.addView(keyValueRow("PB", it)) }
            m.yieldPct?.let { card.addView(keyValueRow("盈利收益率", it)) }
            val bits = listOfNotNull(m.label, m.date?.let { "数据 $it" }).joinToString(" · ")
            if (bits.isNotEmpty()) card.addView(tv("跟踪指数估值 · $bits", T.font.caption, T.color.ink3))
        } else {
            val idx = detail.optString("INDEXCODE", "")
            val msg = if (idx.isNotBlank() && idx != "--") "该指数暂无估值数据" else "主动型基金没有跟踪指数，PE / PB / 盈利收益率不适用"
            card.addView(tv(msg, T.font.caption, T.color.ink3), LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = c.dp(T.space.s) })
        }
        FundLogic.formatYi(detail.opt("ENDNAV"))?.let { size ->
            card.addView(keyValueRow("规模", size))
            val date = detail.optString("FEGMRQ", "")
            if (date.isNotBlank() && date != "--") card.addView(tv("截至 $date · 按季披露，不是实时", T.font.micro, T.color.ink3))
        }
        val idxName = detail.optString("INDEXNAME", "")
        if (idxName.isNotBlank() && idxName != "--") {
            val idxCode = detail.optString("INDEXCODE", "")
            card.addView(keyValueRow("跟踪指数", idxName + if (idxCode.isNotBlank() && idxCode != "--") " · $idxCode" else ""))
        }
        card.addView(tv(
            if (offline) "离线数据 · 更新于 " + timeLabel(at) else "数据来自东方财富，仅供参考",
            T.font.micro, T.color.ink3
        ), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = c.dp(T.space.m) })
        resultHost.addView(card)
    }
    private fun skeleton(): LinearLayout =
        LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setBackground(rounded(c.color(T.color.surface), c.dp(T.radius.card).toFloat()))
            val p = c.dp(T.space.l)
            setPadding(p, p, p, p)
            for (i in 0..2) {
                addView(View(c).apply {
                    setBackground(rounded(c.color(T.color.surface2), c.dp(T.space.xs).toFloat()))
                }, LinearLayout.LayoutParams(c.dp(T.space.xxl * (3 - i)), c.dp(T.space.m))
                    .apply { topMargin = c.dp(T.space.s) })
            }
        }
    private fun pushLog(code: String, name: String) {
        val arr = loadLog()
        val out = JSONArray()
        out.put(JSONObject().put("code", code).put("name", name).put("at", System.currentTimeMillis()))
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optString("code") == code) continue
            if (out.length() >= 20) break
            out.put(o)
        }
        prefs.edit().putString(KEY_LOG, out.toString()).apply()
    }
    private fun loadLog(): JSONArray = try {
        JSONArray(prefs.getString(KEY_LOG, "[]"))
    } catch (_: Throwable) {
        JSONArray()
    }
    private fun paintLog() {
        logHost.removeAllViews()
        val arr = loadLog()
        if (arr.length() == 0) return
        val head = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        head.addView(tv("查询记录", T.font.micro, T.color.ink3),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        head.addView(tv("清空", T.font.micro, T.color.accent).apply {
            setPadding(c.dp(T.space.s), c.dp(T.space.xs), c.dp(T.space.xs), c.dp(T.space.xs))
            setOnClickListener {
                prefs.edit().remove(KEY_LOG).apply()
                paintLog()
            }
        })
        logHost.addView(head)
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val code = o.optString("code", "")
            if (code.isEmpty()) continue
            val row = LinearLayout(c).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = c.dp(T.size.touch)
                isClickable = true
                contentDescription = "重查 $code"
                setOnClickListener {
                    input.setText(code)
                    input.setSelection(input.text.length)
                    query()
                }
            }
            row.addView(tv(o.optString("name", code), T.font.body, T.color.ink),
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(tv(code + " · " + timeLabel(o.optLong("at", 0L)),
                T.font.caption, T.color.ink3))
            logHost.addView(row)
            logHost.addView(View(c).apply { setBackgroundColor(c.color(T.color.sep)) },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, c.hairline()))
        }
    }
    private fun timeLabel(ts: Long): String {
        if (ts <= 0L) return "--"
        return SimpleDateFormat("M月d日 HH:mm", Locale.getDefault()).format(Date(ts))
    }
    companion object {
        private const val PREFS = "lilcount.fund"
        private const val KEY_LOG = "fundLog"
        private const val KEY_RECENT = "fundRecent"
        private const val KEY_CACHE = "fundCache"
        private const val KEY_CACHE_CODE = "fundCacheCode"
        private const val KEY_CACHE_AT = "fundCacheAt"
        private const val KEY_MIGRATED = "legacyMigrated"
    }
}
