package com.orangefish.lilcount.ui.pages
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.text.InputFilter
import android.view.Gravity
import android.view.inputmethod.EditorInfo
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
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
/**
 * 查询页（sidebar §3，A4 保留并收进侧边栏）：6 位基金代码 → 东财结果卡 + 最近查询记录。
 * 网络结果只缓存在本机 SharedPreferences（`fundLog` / `fundRecent` 与 0.40 同名），不碰 agent 数据面。
 */
class FundPage(context: Context, deps: SidebarDeps) : SidebarPage(context, deps, "查询") {
    private val main = Handler(Looper.getMainLooper())
    private val prefs get() = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private var busy = false
    private lateinit var input: EditText
    private lateinit var queryBtn: android.widget.TextView
    private lateinit var hint: android.widget.TextView
    private lateinit var resultHost: LinearLayout
    private lateinit var logHost: LinearLayout
    override fun load() {
        content.removeAllViews()
        showContent()
        val inputRow = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        input = EditText(c).apply {
            applyFont(com.orangefish.lilcount.ui.T.font.amountInput, com.orangefish.lilcount.ui.T.color.ink, numeric = true)
            hint = "6 位基金代码"
            setHintTextColor(c.color(com.orangefish.lilcount.ui.T.color.ink3))
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            filters = arrayOf<InputFilter>(InputFilter.LengthFilter(6))
            isSingleLine = true
            background = rounded(c.color(com.orangefish.lilcount.ui.T.color.surface2), c.dp(com.orangefish.lilcount.ui.T.radius.chip).toFloat())
            val p = c.dp(com.orangefish.lilcount.ui.T.space.m)
            setPadding(p, c.dp(com.orangefish.lilcount.ui.T.space.s), p, c.dp(com.orangefish.lilcount.ui.T.space.s))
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
        inputRow.addView(queryBtn, LinearLayout.LayoutParams(c.dp(com.orangefish.lilcount.ui.T.space.xxl * 2), LinearLayout.LayoutParams.WRAP_CONTENT)
            .apply { marginStart = c.dp(com.orangefish.lilcount.ui.T.space.s) })
        content.addView(inputRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        hint = tv("", com.orangefish.lilcount.ui.T.font.caption, com.orangefish.lilcount.ui.T.color.danger).apply {
            visibility = android.view.View.GONE
            setPadding(c.dp(com.orangefish.lilcount.ui.T.space.s), c.dp(com.orangefish.lilcount.ui.T.space.xs), 0, 0)
        }
        content.addView(hint)
        resultHost = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        content.addView(resultHost, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = c.dp(com.orangefish.lilcount.ui.T.space.m) })
        logHost = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        content.addView(logHost, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = c.dp(com.orangefish.lilcount.ui.T.space.l) })
        paintLog()
        val cached = prefs.getString(KEY_CACHE, null)
        if (cached != null) {
            try {
                paintResult(JSONObject(cached), offline = true, at = prefs.getLong(KEY_CACHE_AT, 0L))
            } catch (_: Throwable) {
                paintGuide()
            }
        } else {
            paintGuide()
        }
    }
    private fun validCode(raw: String): String? {
        val code = raw.replace(Regex("\\D"), "")
        return if (code.length == 6) code else null
    }
    private fun query() {
        if (busy) return
        val code = validCode(input.text.toString())
        if (code == null) {
            hint.text = "输入 6 位基金代码"
            hint.visibility = android.view.View.VISIBLE
            return
        }
        hint.visibility = android.view.View.GONE
        prefs.edit().putString(KEY_RECENT, code).apply()
        busy = true
        queryBtn.text = "查询中…"
        queryBtn.isEnabled = false
        queryBtn.alpha = 0.5f
        resultHost.removeAllViews()
        resultHost.addView(skeleton())
        Thread({
            val detail = fetchDetail(code)
            main.post {
                busy = false
                queryBtn.text = "查询"
                queryBtn.isEnabled = true
                queryBtn.alpha = 1f
                resultHost.removeAllViews()
                if (detail == null) {
                    val cached = prefs.getString(KEY_CACHE, null)
                    if (cached != null && prefs.getString(KEY_CACHE_CODE, "") == code) {
                        try {
                            paintResult(JSONObject(cached), offline = true, at = prefs.getLong(KEY_CACHE_AT, 0L))
                            return@post
                        } catch (_: Throwable) {
                        }
                    }
                    showInlineError("查不到，检查网络后重试")
                } else {
                    prefs.edit().putString(KEY_CACHE, detail.toString())
                        .putString(KEY_CACHE_CODE, code)
                        .putLong(KEY_CACHE_AT, System.currentTimeMillis()).apply()
                    pushLog(code, detail.optString("SHORTNAME", code))
                    paintLog()
                    paintResult(detail, offline = false, at = System.currentTimeMillis())
                }
            }
        }, "lilcount-fund-query").apply { isDaemon = true }.start()
    }
    private fun fetchDetail(code: String): JSONObject? {
        val url = "https://fundmobapi.eastmoney.com/FundMNewApi/FundMNDetailInformation?FCODE=$code" +
            "&deviceid=Wap&plat=Wap&product=EFund&version=2.0.0"
        val raw = httpGet(url) ?: return null
        return try {
            JSONObject(raw).optJSONObject("Datas")
        } catch (_: Throwable) {
            null
        }
    }
    private fun httpGet(url: String): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 8000
                setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13)")
                setRequestProperty("Referer", "https://fund.eastmoney.com/")
            }
            val stream = if (conn.responseCode >= 400) conn.errorStream else conn.inputStream ?: return null
            val text = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            if (text.isBlank()) null else text
        } catch (_: Throwable) {
            null
        } finally {
            conn?.disconnect()
        }
    }
    private fun paintGuide() {
        resultHost.removeAllViews()
        resultHost.addView(tv("输入 6 位基金代码", com.orangefish.lilcount.ui.T.font.body, com.orangefish.lilcount.ui.T.color.ink2).apply {
            gravity = Gravity.CENTER
            val p = c.dp(com.orangefish.lilcount.ui.T.space.xl)
            setPadding(p, p, p, p)
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
    }
    private fun showInlineError(message: String) {
        resultHost.removeAllViews()
        resultHost.addView(tv(message, com.orangefish.lilcount.ui.T.font.body, com.orangefish.lilcount.ui.T.color.danger).apply {
            gravity = Gravity.CENTER
            val p = c.dp(com.orangefish.lilcount.ui.T.space.l)
            setPadding(p, p, p, p)
        })
    }
    private fun paintResult(detail: JSONObject, offline: Boolean, at: Long) {
        resultHost.removeAllViews()
        val card = card()
        val name = detail.optString("SHORTNAME", detail.optString("FCODE", ""))
        val code = detail.optString("FCODE", "")
        card.addView(tv(name, com.orangefish.lilcount.ui.T.font.title, com.orangefish.lilcount.ui.T.color.ink))
        card.addView(tv(code + " · " + detail.optString("FTYPE", "基金"),
            com.orangefish.lilcount.ui.T.font.caption, com.orangefish.lilcount.ui.T.color.ink3))
        val nav = detail.optString("DWJZ", "")
        if (nav.isNotEmpty() && nav != "--") {
            card.addView(amount(nav, com.orangefish.lilcount.ui.T.font.num, com.orangefish.lilcount.ui.T.color.ink).apply {
                setPadding(0, c.dp(com.orangefish.lilcount.ui.T.space.m), 0, 0)
            })
            card.addView(tv("单位净值 " + detail.optString("FSRQ", ""),
                com.orangefish.lilcount.ui.T.font.caption, com.orangefish.lilcount.ui.T.color.ink3))
        }
        val size = detail.optString("ENDNAV", "")
        if (size.isNotEmpty() && size != "--") {
            card.addView(keyValueRow("规模", size))
        }
        val idx = detail.optString("INDEXCODE", "")
        if (idx.isNotEmpty() && idx != "--") card.addView(keyValueRow("跟踪指数", idx))
        card.addView(tv(
            if (offline) "离线数据 · 更新于 " + timeLabel(at) else "数据来自东方财富，仅供参考",
            com.orangefish.lilcount.ui.T.font.micro, com.orangefish.lilcount.ui.T.color.ink3
        ), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = c.dp(com.orangefish.lilcount.ui.T.space.m) })
        resultHost.addView(card)
    }
    private fun skeleton(): LinearLayout =
        LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setBackground(rounded(c.color(com.orangefish.lilcount.ui.T.color.surface), c.dp(com.orangefish.lilcount.ui.T.radius.card).toFloat()))
            val p = c.dp(com.orangefish.lilcount.ui.T.space.l)
            setPadding(p, p, p, p)
            for (i in 0..2) {
                addView(android.view.View(c).apply {
                    setBackground(rounded(c.color(com.orangefish.lilcount.ui.T.color.surface2), c.dp(com.orangefish.lilcount.ui.T.space.xs).toFloat()))
                }, LinearLayout.LayoutParams(c.dp(com.orangefish.lilcount.ui.T.space.xxl * (3 - i)), c.dp(com.orangefish.lilcount.ui.T.space.m))
                    .apply { topMargin = c.dp(com.orangefish.lilcount.ui.T.space.s) })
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
        head.addView(tv("查询记录", com.orangefish.lilcount.ui.T.font.micro, com.orangefish.lilcount.ui.T.color.ink3),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        head.addView(tv("清空", com.orangefish.lilcount.ui.T.font.micro, com.orangefish.lilcount.ui.T.color.accent).apply {
            setPadding(c.dp(com.orangefish.lilcount.ui.T.space.s), c.dp(com.orangefish.lilcount.ui.T.space.xs),
                c.dp(com.orangefish.lilcount.ui.T.space.xs), c.dp(com.orangefish.lilcount.ui.T.space.xs))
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
                minimumHeight = c.dp(com.orangefish.lilcount.ui.T.size.touch)
                isClickable = true
                contentDescription = "重查 " + code
                setOnClickListener {
                    input.setText(code)
                    input.setSelection(input.text.length)
                    query()
                }
            }
            row.addView(tv(o.optString("name", code), com.orangefish.lilcount.ui.T.font.body, com.orangefish.lilcount.ui.T.color.ink),
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(tv(code + " · " + timeLabel(o.optLong("at", 0L)),
                com.orangefish.lilcount.ui.T.font.caption, com.orangefish.lilcount.ui.T.color.ink3))
            logHost.addView(row)
            logHost.addView(android.view.View(c).apply { setBackgroundColor(c.color(com.orangefish.lilcount.ui.T.color.sep)) },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, c.hairline()))
        }
    }
    private fun timeLabel(ts: Long): String {
        if (ts <= 0L) return "--"
        val fmt = SimpleDateFormat("M月d日 HH:mm", Locale.getDefault())
        return fmt.format(Date(ts))
    }
    companion object {
        private const val PREFS = "lilcount.fund"
        private const val KEY_LOG = "fundLog"
        private const val KEY_RECENT = "fundRecent"
        private const val KEY_CACHE = "fundCache"
        private const val KEY_CACHE_CODE = "fundCacheCode"
        private const val KEY_CACHE_AT = "fundCacheAt"
    }
}
