package com.orangefish.lilcount.ui.pages
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.view.Gravity
import android.widget.LinearLayout
import com.orangefish.lilcount.ui.BottomSheet
import com.orangefish.lilcount.ui.T
import com.orangefish.lilcount.ui.color
import com.orangefish.lilcount.ui.dp
import com.orangefish.lilcount.ui.hairline
import com.orangefish.lilcount.ui.rounded
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
/** 方案页（sidebar §5）：当前版本三段 + 版本历史（回滚 = 新增一版，历史不删）。 */
class ProposalPage(context: Context, deps: SidebarDeps) : SidebarPage(context, deps, "方案") {
    private var sheet: BottomSheet? = null
    private var body: JSONObject? = null
    private var version = 0
    private var updatedAt = 0L
    override fun load() {
        val res = query("SELECT body, version, updated_at FROM proposal WHERE id='main'")
        if (res == null) {
            showError("方案数据打不开") { load() }
            return
        }
        val row = res.second.firstOrNull()
        if (row == null || row[0].isBlank()) {
            showEmpty("还没有方案", "agent 或你都可以先写一版", "手动新建") { createEmpty() }
            return
        }
        body = try {
            JSONObject(row[0])
        } catch (_: Throwable) {
            showError("方案数据坏了") { load() }
            return
        }
        version = row[1].toIntOrNull() ?: 0
        updatedAt = row[2].toLongOrNull() ?: 0L
        render()
    }
    private fun render() {
        val b = body ?: return
        content.removeAllViews()
        showContent()
        if (version >= 200) {
            content.addView(tv("版本太多，建议导出备份后再改", T.font.caption, T.color.warn).apply {
                setBackground(rounded(c.color(T.color.surface3), c.dp(T.radius.chip).toFloat()))
                val p = c.dp(T.space.m)
                setPadding(p, c.dp(T.space.s), p, c.dp(T.space.s))
            }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = c.dp(T.space.m) })
        }
        addCard {
            addView(tv("当前版本 v$version", T.font.title, T.color.ink))
            addView(tv(timeLabel(updatedAt), T.font.caption, T.color.ink3))
            val targets = b.optJSONArray("targets") ?: JSONArray()
            val trades = b.optJSONArray("trades") ?: JSONArray()
            val dca = b.optJSONArray("dca") ?: JSONArray()
            addView(tv("${targets.length()} 个目标 · ${trades.length()} 笔计划 · ${dca.length()} 条定投",
                T.font.caption, T.color.ink2), LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
                .apply { topMargin = c.dp(T.space.s) })
        }
        sectionBlock("目标资产比例", b.optJSONArray("targets")) { targets ->
            if (targets.length() == 0) {
                addView(tv("还没有配置", T.font.caption, T.color.ink3))
            } else {
                val total = max(1.0, (0 until targets.length()).sumOf { ratioOf(targets.opt(it)) })
                val stack = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL }
                val colors = intArrayOf(T.color.accent, T.color.expense, T.color.income, T.color.save, T.color.warn)
                for (i in 0 until targets.length()) {
                    val r = ratioOf(targets.opt(i))
                    val cell = android.view.View(c).apply {
                        setBackgroundColor(c.color(colors[i % colors.size]))
                        contentDescription = itemLabel(targets.opt(i))
                    }
                    stack.addView(cell, LinearLayout.LayoutParams(0, c.dp(T.size.categoryBar), (r / total).toFloat()))
                }
                addView(stack, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
                for (i in 0 until targets.length()) {
                    val row = LinearLayout(c).apply {
                        orientation = LinearLayout.HORIZONTAL
                        setPadding(0, c.dp(T.space.xs), 0, 0)
                    }
                    row.addView(android.view.View(c).apply { setBackgroundColor(c.color(colors[i % colors.size])) },
                        LinearLayout.LayoutParams(c.dp(T.space.s), c.dp(T.space.s)).apply {
                            marginEnd = c.dp(T.space.s)
                            topMargin = c.dp(T.space.xs)
                        })
                    row.addView(tv(itemLabel(targets.opt(i)), T.font.caption, T.color.ink2),
                        LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
                    addView(row)
                }
            }
        }
        sectionBlock("买卖计划", b.optJSONArray("trades")) { arr ->
            if (arr.length() == 0) addView(tv("还没有计划", T.font.caption, T.color.ink3))
            for (i in 0 until arr.length()) addView(rowOf(arr.opt(i)))
        }
        sectionBlock("定投规则", b.optJSONArray("dca")) { arr ->
            if (arr.length() == 0) addView(tv("还没有定投", T.font.caption, T.color.ink3))
            for (i in 0 until arr.length()) addView(rowOf(arr.opt(i)))
        }
        actionRow(
            secondaryButton("编辑") { toast("在 agent 里说一句就能改方案") },
            secondaryButton("版本历史") { openHistory() }
        )
    }
    private fun sectionBlock(title: String, arr: JSONArray?, block: LinearLayout.(JSONArray) -> Unit) {
        addCard {
            addView(tv(title, T.font.body, T.color.ink), LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = c.dp(T.space.s) })
            block(arr ?: JSONArray())
        }
    }
    private fun rowOf(value: Any?): LinearLayout =
        LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            minimumHeight = c.dp(T.size.touch)
            gravity = Gravity.CENTER_VERTICAL
            addView(tv(itemLabel(value), T.font.body, T.color.ink2),
                LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        }
    private fun itemLabel(value: Any?): String = when (value) {
        null -> ""
        is JSONObject -> {
            val parts = ArrayList<String>()
            val keys = value.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = value.opt(k)
                if (v is JSONArray || v is JSONObject) continue
                val s = v?.toString().orEmpty()
                if (s.isNotEmpty() && s != "null") parts.add(if (parts.size == 0) s else "$k $s")
            }
            parts.joinToString(" · ")
        }
        is String -> value
        else -> value.toString()
    }
    private fun ratioOf(value: Any?): Double = when (value) {
        is JSONObject -> {
            val r = value.opt("ratio") ?: value.opt("pct") ?: value.opt("percent") ?: value.opt("weight")
            (r as? Number)?.toDouble() ?: 1.0
        }
        is Number -> value.toDouble()
        else -> 1.0
    }
    private fun openHistory() {
        val res = query("SELECT version, body, reason, source_ref, created_at FROM proposal_rev ORDER BY version DESC LIMIT 50")
        if (res == null) {
            toast("版本历史读不出来")
            return
        }
        val box = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        if (res.second.isEmpty()) {
            box.addView(tv("还没有历史版本", T.font.body, T.color.ink3))
        }
        for (row in res.second) {
            val v = row[0].toIntOrNull() ?: 0
            val reason = row[2]
            val at = row[4].toLongOrNull() ?: 0L
            val item = LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, c.dp(T.space.s), 0, c.dp(T.space.s))
            }
            item.addView(tv("v$v · ${reason.ifBlank { "未注明" }}", T.font.body, T.color.ink))
            item.addView(tv(timeLabel(at) + (if (row[3].isNotBlank()) " · " + row[3] else ""),
                T.font.caption, T.color.ink3))
            item.addView(tv("恢复到此版本", T.font.caption, T.color.accent).apply {
                setPadding(0, c.dp(T.space.xs), 0, 0)
                setOnClickListener {
                    restore(v, row[1])
                    sheet?.dismiss()
                }
            })
            box.addView(item)
            box.addView(android.view.View(c).apply { setBackgroundColor(c.color(T.color.sep)) },
                LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, c.hairline()))
        }
        sheet?.dismiss(immediate = true)
        sheet = BottomSheet(this, "版本历史", box) { sheet = null }
        sheet?.show()
    }
    private fun restore(target: Int, rawBody: String) {
        val next = version + 1
        val now = System.currentTimeMillis()
        val done = try {
            deps.store?.withDb { db ->
                db.beginTransaction()
                try {
                    db.execSQL("INSERT OR REPLACE INTO proposal (id, body, version, updated_at) VALUES ('main', ?, ?, ?)",
                        arrayOf<Any?>(rawBody, next, now))
                    db.execSQL("INSERT OR REPLACE INTO proposal_rev (id, version, body, reason, source_ref, created_at) VALUES (?, ?, ?, ?, NULL, ?)",
                        arrayOf<Any?>("main-$next", next, rawBody, "恢复 v$target", now))
                    db.setTransactionSuccessful()
                    true
                } finally {
                    db.endTransaction()
                }
            }
        } catch (_: Throwable) {
            null
        }
        if (done == true) {
            toast("已恢复为 v$target（新版本 v$next）")
            load()
        } else {
            toast("没写进去，再试一次")
        }
    }
    private fun createEmpty() {
        val now = System.currentTimeMillis()
        val empty = JSONObject().put("targets", JSONArray()).put("trades", JSONArray()).put("dca", JSONArray())
        val ok = try {
            deps.store?.withDb { db ->
                db.execSQL("INSERT OR REPLACE INTO proposal (id, body, version, updated_at) VALUES ('main', ?, 1, ?)",
                    arrayOf<Any?>(empty.toString(), now))
                db.execSQL("INSERT OR REPLACE INTO proposal_rev (id, version, body, reason, source_ref, created_at) VALUES ('main-1', 1, ?, '手动新建', NULL, ?)",
                    arrayOf<Any?>(empty.toString(), now))
                true
            }
        } catch (_: Throwable) {
            null
        }
        if (ok == true) load() else toast("没写进去，再试一次")
    }
    private fun timeLabel(ts: Long): String {
        if (ts <= 0L) return "未更新"
        return SimpleDateFormat("yyyy/M/d HH:mm", Locale.getDefault()).format(Date(ts))
    }
    override fun onBackFromSheet(): Boolean {
        val s = sheet
        if (s != null && s.isOpen) {
            s.dismiss()
            return true
        }
        return false
    }
}
