package com.orangefish.lilcount.ui.pages
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import com.orangefish.lilcount.agent.AgentModels
import com.orangefish.lilcount.agent.AgentPrefs
import com.orangefish.lilcount.ui.BottomSheet
import com.orangefish.lilcount.ui.T
import com.orangefish.lilcount.ui.applyFont
import com.orangefish.lilcount.ui.color
import com.orangefish.lilcount.ui.dp
import com.orangefish.lilcount.ui.hairline
import com.orangefish.lilcount.ui.rounded
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
/** 知识库（sidebar §7）：索引体积 / 向量开关 / 端点配置 / 每本书索引状态。 */
class LibraryPage(context: Context, deps: SidebarDeps) : SidebarPage(context, deps, "知识库") {
    private val main = Handler(Looper.getMainLooper())
    private var sheet: BottomSheet? = null
    private var embedTestGen = 0
    override fun load() {
        val snap = snapshot()
        if (snap == null) {
            showError("知识库读不出来") { load() }
            return
        }
        val prefs = snap.optJSONObject("prefs") ?: JSONObject()
        val vectorOn = boolPref(prefs, "agent.vector", true)
        val embedUrl = strPref(prefs, "agent.embedUrl", "")
        val embedModel = strPref(prefs, "agent.embedModel", "")
        val endpointReady = embedUrl.isNotBlank() && embedModel.isNotBlank()
        val vecActive = vectorOn && endpointReady
        val chunkBytes = longSql("SELECT COALESCE(SUM(LENGTH(text)),0) FROM book_chunk") ?: 0L
        val vecBytes = longSql("SELECT COALESCE(SUM(LENGTH(q)),0) FROM book_vec") ?: 0L
        val chunks = longSql("SELECT COUNT(*) FROM book_chunk") ?: 0L
        val vecs = longSql("SELECT COUNT(*) FROM book_vec") ?: 0L
        val needRebuild = longSql(
            "SELECT COUNT(*) FROM book_index WHERE state='done' AND NOT EXISTS (" +
                "SELECT 1 FROM book_vec v JOIN book_chunk c ON c.id=v.chunk_id WHERE c.book_id=book_index.book_id)"
        ) ?: 0L
        val usedBytes = chunkBytes + vecBytes
        val indexRows = query("SELECT book_id, state, pct, err, updated_at FROM book_index ORDER BY updated_at DESC")
        if (indexRows == null) {
            showError("知识库读不出来") { load() }
            return
        }
        val titles = bookTitles()
        content.removeAllViews()
        showContent()
        val usedMb = usedBytes / (1024.0 * 1024.0)
        val ratio = (usedMb / SIZE_LIMIT_MB).toFloat()
        addCard {
            val head = LinearLayout(c).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            head.addView(tv("索引体积", T.font.body, T.color.ink), LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            head.addView(tv(String.format(Locale.US, "%.1f MB / %d MB", usedMb, SIZE_LIMIT_MB.toInt()),
                T.font.caption, if (ratio >= 1f) T.color.danger else if (ratio > 0.8f) T.color.warn else T.color.ink3))
            addView(head)
            if (indexRows.second.isNotEmpty() || chunks > 0) {
                addView(bar(ratio, when {
                    ratio >= 1f -> T.color.danger
                    ratio > 0.8f -> T.color.warn
                    else -> T.color.accent
                }), LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, c.dp(T.space.s))
                    .apply { topMargin = c.dp(T.space.s) })
                addView(tv("$chunks 块 · $vecs 条向量", T.font.caption, T.color.ink3),
                    LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
                        .apply { topMargin = c.dp(T.space.xs) })
            }
            addView(tv(
                when {
                    ratio >= 1f -> "索引已满，关掉向量或删几本书"
                    vectorOn && !endpointReady -> "向量已开，未配 embedding 端点，当前仅关键词检索"
                    vectorOn -> "向量检索已开，导入后自动建索引"
                    else -> "当前只用关键词检索"
                }, T.font.caption, if (ratio >= 1f) T.color.danger else T.color.ink3
            ), LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
                .apply { topMargin = c.dp(T.space.xs) })
            if (vecActive && needRebuild > 0) {
                addView(tv("配置端点后，已有书点「重建索引」生成向量", T.font.caption, T.color.ink3),
                    LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
                        .apply { topMargin = c.dp(T.space.xs) })
            }
        }
        addCard {
            addView(toggleRow("向量检索", when {
                !vectorOn -> "关闭时只用关键词"
                !endpointReady -> "未配端点，当前仅关键词"
                else -> "用 embedding 找相似内容"
            }, vectorOn) { on ->
                if (writePrefs(JSONObject().put("agent.vector", on))) {
                    toast(when {
                        !on -> "已关闭，仅关键词"
                        !endpointReady -> "已开启；未配端点时仅关键词"
                        else -> "已开启"
                    })
                    load()
                } else {
                    toast("设置写不进去")
                    load()
                }
            }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            addView(android.view.View(c).apply { setBackgroundColor(c.color(T.color.sep)) },
                LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, c.hairline()))
            val endpoint = keyValueRow("embedding 端点",
                if (embedUrl.isBlank()) "未配置" else hostOf(embedUrl) + " · 已配置",
                if (embedUrl.isBlank()) T.color.ink3 else T.color.accent)
            endpoint.isClickable = true
            endpoint.contentDescription = "配置 embedding 端点"
            endpoint.setOnClickListener { openEndpointConfig(embedUrl, embedModel) }
            addView(endpoint)
            if (!vectorOn) endpoint.alpha = 0.5f
        }
        if (indexRows.second.isEmpty()) {
            showEmpty("还没有可索引的书", "去书架导入一本，索引会在后台自己建", "去书架") {
                open(SidebarPageId.BOOKS)
            }
            return
        }
        val known = HashMap<String, String>()
        for (row in indexRows.second) known[row[0]] = titles[row[0]] ?: row[0]
        val byId = LinkedHashMap<String, MutableList<List<String>>>()
        for (row in indexRows.second) byId.getOrPut(row[0]) { ArrayList() }.add(row)
        for ((id, rows) in byId) {
            val state = rows.firstOrNull()?.getOrNull(1) ?: "pending"
            val pct = rows.firstOrNull()?.getOrNull(2)?.toIntOrNull() ?: 0
            val err = rows.firstOrNull()?.getOrNull(3).orEmpty()
            val updated = rows.firstOrNull()?.getOrNull(4)?.toLongOrNull() ?: 0L
            val blocks = longSql("SELECT COUNT(*) FROM book_chunk WHERE book_id='${id.replace("'", "''")}'") ?: 0L
            val bytes = longSql("SELECT COALESCE(SUM(LENGTH(text)),0) FROM book_chunk WHERE book_id='${id.replace("'", "''")}'") ?: 0L
            val vecCount = longSql("SELECT COUNT(*) FROM book_vec WHERE chunk_id IN (SELECT id FROM book_chunk WHERE book_id='${id.replace("'", "''")}')") ?: 0L
            addCard {
                val head = LinearLayout(c).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                head.addView(tv(known[id] ?: id, T.font.body, T.color.ink),
                    LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
                val capsule = when {
                    state == "failed" -> "失败"
                    state == "running" -> "建索引 $pct%"
                    state != "done" -> "排队中"
                    !vecActive -> "仅关键词"
                    blocks > 0 && vecCount >= blocks -> "已就绪"
                    vecCount > 0 -> "部分向量"
                    else -> "仅关键词"
                }
                head.addView(chip(capsule, when (capsule) {
                    "已就绪" -> T.color.accent
                    "失败" -> T.color.surface3
                    else -> T.color.surface2
                }, when (capsule) {
                    "已就绪" -> T.color.onAccent
                    "失败" -> T.color.danger
                    else -> T.color.ink2
                }))
                addView(head)
                addView(tv("$blocks 块 · ${String.format(Locale.US, "%.1f", bytes / 1048576.0)} MB · " + timeLabel(updated),
                    T.font.caption, T.color.ink3), LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
                    .apply { topMargin = c.dp(T.space.xs) })
                if (err.isNotBlank()) addView(tv(err, T.font.caption, T.color.danger))
                val action = when {
                    state == "failed" -> "重试"
                    state == "done" -> "重建索引"
                    else -> null
                }
                if (action != null) {
                    addView(tv(action, T.font.caption, T.color.accent).apply {
                        setPadding(0, c.dp(T.space.s), 0, 0)
                        contentDescription = action
                        setOnClickListener {
                            deps.enqueueIndex(id)
                            toast("已排队")
                            load()
                        }
                    })
                }
            }
        }
    }
    private fun bookTitles(): HashMap<String, String> {
        val map = HashMap<String, String>()
        try {
            val arr = JSONArray(deps.listBooks())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                map[o.optString("id", "")] = o.optString("title", "")
            }
        } catch (_: Throwable) {
        }
        return map
    }
    private fun openEndpointConfig(url: String, model: String) {
        val gen = ++embedTestGen
        val box = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        val urlInput = EditText(c).apply {
            applyFont(T.font.body, T.color.ink)
            hint = "https://…/v1"
            setHintTextColor(c.color(T.color.ink3))
            setText(url)
            setBackground(rounded(c.color(T.color.surface2), c.dp(T.radius.chip).toFloat()))
            val p = c.dp(T.space.m)
            setPadding(p, c.dp(T.space.s), p, c.dp(T.space.s))
            contentDescription = "embedding 端点"
        }
        val modelInput = EditText(c).apply {
            applyFont(T.font.body, T.color.ink)
            hint = "embedding 模型名"
            setHintTextColor(c.color(T.color.ink3))
            setText(model)
            setBackground(rounded(c.color(T.color.surface2), c.dp(T.radius.chip).toFloat()))
            val p = c.dp(T.space.m)
            setPadding(p, c.dp(T.space.s), p, c.dp(T.space.s))
            contentDescription = "embedding 模型"
        }
        box.addView(urlInput, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        box.addView(modelInput, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
            .apply { topMargin = c.dp(T.space.s) })
        val status = tv("", T.font.caption, T.color.ink3).apply { contentDescription = "测试 embedding 状态" }
        val actions = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL }
        actions.addView(secondaryButton("保存") {
            val nextUrl = urlInput.text.toString().trim()
            val nextModel = modelInput.text.toString().trim()
            if (writePrefs(JSONObject().put("agent.embedUrl", nextUrl).put("agent.embedModel", nextModel))) {
                toast(if (nextUrl != url || nextModel != model) "已保存，已有书需重建索引" else "已保存")
                embedTestGen++
                sheet?.dismiss()
            } else {
                toast("没写进去，再试一次")
            }
        }, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = c.dp(T.space.s) })
        actions.addView(secondaryButton("测试 embedding") {
            val urlNow = urlInput.text.toString().trim()
            val modelNow = modelInput.text.toString().trim()
            status.text = "测试中…"
            val ap = AgentPrefs(c.applicationContext, deps.store)
            val key = ap.key(ap.provider())
            val allow = ap.allowLan()
            Thread({
                val raw = AgentModels.testEmbedding(urlNow, key, modelNow, allow, 15_000)
                main.post {
                    if (gen != embedTestGen) return@post
                    try {
                        val o = JSONObject(raw)
                        status.text = if (o.optBoolean("ok", false)) {
                            "成功 · ${o.optInt("ms", 0)}ms · 维度 ${o.optInt("dim", 0)}"
                        } else {
                            "失败 · " + AgentModels.kindLabel(o.optString("kind", ""), o.optInt("status", 0)) +
                                " · " + o.optString("message", "").take(200)
                        }
                    } catch (_: Throwable) {
                        status.text = "失败 · 解析失败"
                    }
                }
            }, "lilcount-embed-test").apply { isDaemon = true }.start()
        }, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        box.addView(actions, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
            .apply { topMargin = c.dp(T.space.m) })
        box.addView(status, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
            .apply { topMargin = c.dp(T.space.s) })
        sheet?.dismiss(immediate = true)
        sheet = BottomSheet(this, "embedding 端点", box) { sheet = null; embedTestGen++; load() }
        sheet?.show()
    }
    private fun hostOf(url: String): String = try {
        URI(url).host ?: url
    } catch (_: Throwable) {
        url
    }
    private fun boolPref(prefs: JSONObject, key: String, def: Boolean): Boolean = when (val v = prefs.opt(key)) {
        is Boolean -> v
        is String -> v == "true"
        is Number -> v.toInt() != 0
        else -> def
    }
    private fun strPref(prefs: JSONObject, key: String, def: String): String = when (val v = prefs.opt(key)) {
        is String -> v
        null, JSONObject.NULL -> def
        else -> v.toString()
    }
    private fun longSql(sql: String): Long? {
        val res = query(sql) ?: return null
        return res.second.firstOrNull()?.firstOrNull()?.toLongOrNull() ?: 0L
    }
    private fun timeLabel(ts: Long): String =
        if (ts <= 0L) "--" else SimpleDateFormat("M/d HH:mm", Locale.getDefault()).format(Date(ts))
    override fun onBackFromSheet(): Boolean {
        val s = sheet
        if (s != null && s.isOpen) {
            embedTestGen++
            s.dismiss()
            return true
        }
        return false
    }
    companion object {
        /** C5：向量 + FTS 总量上限（行为阈值，不是视觉 token）。 */
        private const val SIZE_LIMIT_MB = 150.0
    }
}
