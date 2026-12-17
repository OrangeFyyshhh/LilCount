package com.orangefish.lilcount.ui.pages
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import com.orangefish.lilcount.DataStore
import com.orangefish.lilcount.ui.BottomSheet
import com.orangefish.lilcount.ui.T
import com.orangefish.lilcount.ui.applyFont
import com.orangefish.lilcount.ui.color
import com.orangefish.lilcount.ui.dp
import com.orangefish.lilcount.ui.hairline
import com.orangefish.lilcount.ui.rounded
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max

/** 方案页纯逻辑（sidebar §5 / 验收 #7 #8）：手改提交、来源跳转解析、理由拼接。 */
internal object ProposalOps {
    const val MAX_VERSION = 200
    private val TITLES = mapOf("targets" to "目标资产比例", "trades" to "买卖计划", "dca" to "定投规则")

    /** 统一写路径：读当前版本（>=200 拒写），成功写 proposal + 只增的 proposal_rev。 */
    fun commit(store: DataStore?, bodyJson: String, reason: String, sourceRef: String?): String {
        val now = System.currentTimeMillis()
        return try {
            store?.withDb { db ->
                db.beginTransaction()
                try {
                    var cur = 0
                    db.rawQuery("SELECT version FROM proposal WHERE id='main'", null).use { c ->
                        if (c.moveToFirst()) cur = c.getInt(0)
                    }
                    val result = if (cur >= MAX_VERSION) {
                        "too_many"
                    } else {
                        val next = cur + 1
                        db.execSQL("INSERT OR REPLACE INTO proposal (id, body, version, updated_at) VALUES ('main', ?, ?, ?)",
                            arrayOf<Any?>(bodyJson, next, now))
                        db.execSQL("INSERT OR REPLACE INTO proposal_rev (id, version, body, reason, source_ref, created_at) VALUES (?, ?, ?, ?, ?, ?)",
                            arrayOf<Any?>("main-$next", next, bodyJson, reason, sourceRef, now))
                        "ok"
                    }
                    db.setTransactionSuccessful()
                    result
                } finally {
                    db.endTransaction()
                }
            } ?: "error"
        } catch (_: Throwable) {
            "error"
        }
    }

    fun formatReason(reason: String, source: String): String =
        listOf(source.trim(), reason.trim()).filter { it.isNotEmpty() }.joinToString(" · ")

    /** 来源文本 → (bookId, 0 起 chapterIndex)；支持《书名》/ 书名 / 书 id + 第 N 章。 */
    fun parseBookJump(sourceRef: String, booksJson: String): Pair<String, Int>? {
        if (sourceRef.isBlank()) return null
        val books = try { JSONArray(booksJson) } catch (_: Throwable) { return null }
        val quoted = Regex("《([^》]+)》").find(sourceRef)?.groupValues?.get(1)?.trim()
        var hitId: String? = null
        var hitTitle: String? = null
        for (i in 0 until books.length()) {
            val o = books.optJSONObject(i) ?: continue
            val id = o.optString("id", "")
            val title = o.optString("title", "")
            if (id.isEmpty()) continue
            val matches = (quoted != null && title == quoted) ||
                (quoted != null && sourceRef.contains(title)) ||
                (title.isNotBlank() && sourceRef.contains(title)) ||
                sourceRef.contains(id)
            if (matches) {
                hitId = id
                hitTitle = title
                break
            }
        }
        if (hitId == null) return null
        val chapterNo = Regex("第\\s*(\\d+)\\s*章").find(sourceRef)?.groupValues?.get(1)?.toIntOrNull()
        var chapterIdx = ((chapterNo ?: 1) - 1).coerceAtLeast(0)
        if (hitTitle != null && chapterNo == null) {
            for (i in 0 until books.length()) {
                val o = books.optJSONObject(i) ?: continue
                if (o.optString("id", "") != hitId) continue
                val chs = o.optJSONArray("chapters") ?: break
                for (j in 0 until chs.length()) if (sourceRef.contains(chs.optJSONObject(j)?.optString("title", "").orEmpty())) {
                    chapterIdx = j
                    break
                }
            }
        }
        return hitId to chapterIdx
    }

    fun sectionTitle(key: String): String = TITLES[key] ?: key
    fun template(key: String): String = when (key) {
        "targets" -> """{"cat":"","pct":0}"""
        "trades" -> """{"code":"","side":"buy","amount_yuan":0,"note":""}"""
        else -> """{"code":"","amount_yuan":0,"day":1}"""
    }
}

/** 方案页（sidebar §5）：当前版本三段 + 内联 diff 接受 + 手改 + 版本历史（回滚 = 新增一版，历史不删）。 */
class ProposalPage(context: Context, deps: SidebarDeps) : SidebarPage(context, deps, "方案") {
    private var sheet: BottomSheet? = null
    private var body: JSONObject? = null
    private var rawBody = ""
    private var version = 0
    private var updatedAt = 0L
    private var pending: JSONObject? = null
    private var editMode = false
    private val editFields = LinkedHashMap<String, MutableList<EditText>>()
    private val sectionHosts = HashMap<String, LinearLayout>()
    override fun load() {
        val res = query("SELECT body, version, updated_at FROM proposal WHERE id='main'")
        if (res == null) {
            showError("方案数据打不开") { load() }
            return
        }
        val row = res.second.firstOrNull()
        pending = pendingProposal()
        if (row == null || row[0].isBlank()) {
            editMode = false
            body = null
            version = 0
            updatedAt = 0L
            if (pending != null) renderEmptyWithPending()
            else showEmpty("还没有方案", "agent 或你都可以先写一版", "手动新建") { createEmpty() }
            return
        }
        rawBody = row[0]
        body = try {
            JSONObject(rawBody)
        } catch (_: Throwable) {
            showError("方案数据坏了") { load() }
            addExportRawAction()
            return
        }
        version = row[1].toIntOrNull() ?: 0
        updatedAt = row[2].toLongOrNull() ?: 0L
        render()
    }
    /** C3：没有现行方案时也先渲染 agent pending 的内联 diff，再显示空态。 */
    private fun renderEmptyWithPending() {
        content.removeAllViews()
        showContent()
        pending?.let { addPendingCard(it) }
        addCard {
            addView(tv("还没有方案", T.font.title, T.color.ink))
            addView(tv("agent 或你都可以先写一版", T.font.caption, T.color.ink3),
                LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
                    .apply { topMargin = c.dp(T.space.xs) })
            addView(primaryButton("手动新建") { createEmpty() },
                LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
                    .apply { topMargin = c.dp(T.space.l) })
        }
    }
    private fun addExportRawAction() {
        val btn = secondaryButton("导出原始 JSON") {
            try {
                val cm = c.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("proposal", rawBody))
                toast("原始 JSON 已复制")
            } catch (_: Throwable) {
                toast("复制失败")
            }
        }
        stateHost.addView(btn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = c.dp(T.space.s) })
    }
    private fun pendingProposal(): JSONObject? = try {
        val root = JSONObject(deps.pendingCards())
        val arr = root.optJSONArray("cards") ?: JSONArray()
        var found: JSONObject? = null
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optString("kind") == "proposal") { found = o; break }
        }
        found
    } catch (_: Throwable) {
        null
    }
    private fun render() {
        val b = body ?: return
        content.removeAllViews()
        showContent()
        pending?.let { addPendingCard(it) }
        if (version >= ProposalOps.MAX_VERSION) {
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
        if (editMode) {
            renderEditor(b)
            return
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
            secondaryButton("编辑") { startEdit() },
            secondaryButton("版本历史") { openHistory() }
        )
    }
    private fun addPendingCard(card: JSONObject) {
        val box = card()
        box.addView(tv("agent 提了一版改动", T.font.body, T.color.accent))
        val diffBox = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setBackground(rounded(c.color(T.color.surface2), c.dp(T.radius.chip).toFloat()))
            val p = c.dp(T.space.m)
            setPadding(p, c.dp(T.space.s), p, c.dp(T.space.s))
        }
        val lines = card.optString("diff").split('\n')
        for (i in 0 until minOf(lines.size, 40)) {
            val line = lines[i]
            val color = when (line.firstOrNull()) {
                '+', '＋' -> T.color.income
                '-', '−' -> T.color.danger
                '~' -> T.color.accent
                else -> T.color.ink2
            }
            diffBox.addView(tv(line, T.font.caption, color).apply {
                typeface = Typeface.MONOSPACE
                maxLines = 2
            })
        }
        box.addView(diffBox, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
            .apply { topMargin = c.dp(T.space.m) })
        val reason = ProposalOps.formatReason(card.optString("reason"), card.optString("source"))
        if (reason.isNotEmpty()) {
            box.addView(tv("理由：$reason", T.font.caption, T.color.ink2),
                LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
                    .apply { topMargin = c.dp(T.space.s) })
        }
        val row = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, c.dp(T.space.l), 0, 0)
        }
        row.addView(secondaryButton("取消") { resolvePending(card, "cancel") },
            LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = c.dp(T.space.s) })
        row.addView(primaryButton("接受") { resolvePending(card, "accept") },
            LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        box.addView(row)
        content.addView(box, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
            .apply { bottomMargin = c.dp(T.space.m) })
    }
    private fun resolvePending(card: JSONObject, button: String) {
        if (button == "accept" && version >= ProposalOps.MAX_VERSION) {
            toast("版本太多，建议导出备份")
            return
        }
        val cardId = card.optString("cardId", "")
        val result = try {
            deps.onConfirmAgent(cardId, button)
        } catch (_: Throwable) {
            "__ERR__"
        }
        if (result.startsWith("ERROR") || result.startsWith("__ERR__")) {
            toast(if (button == "accept") "没写进去，再试一次" else "没取消掉，再试一次")
        } else {
            toast(if (button == "accept") "方案已更新" else "已取消")
            load()
        }
    }
    private fun startEdit() {
        editMode = true
        render()
    }
    private fun renderEditor(b: JSONObject) {
        editFields.clear()
        sectionHosts.clear()
        for (key in listOf("targets", "trades", "dca")) {
            val arr = b.optJSONArray(key) ?: JSONArray()
            val fields = ArrayList<EditText>()
            editFields[key] = fields
            addCard {
                addView(tv(ProposalOps.sectionTitle(key), T.font.body, T.color.ink),
                    LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
                        .apply { bottomMargin = c.dp(T.space.s) })
                val host = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
                sectionHosts[key] = host
                for (i in 0 until arr.length()) addEditRow(host, fields, arr.opt(i)?.toString() ?: "{}")
                addView(host, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
                addView(secondaryButton("添加一行") {
                    addEditRow(host, fields, ProposalOps.template(key))
                }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
                    .apply { topMargin = c.dp(T.space.s) })
            }
        }
        actionRow(
            secondaryButton("取消") { editMode = false; render() },
            primaryButton("保存") { saveEdit() }
        )
    }
    private fun addEditRow(host: LinearLayout, fields: MutableList<EditText>, text: String) {
        val et = EditText(c).apply {
            applyFont(T.font.caption, T.color.ink)
            setText(text)
            setSelection(text.length)
            setBackground(rounded(c.color(T.color.surface2), c.dp(T.radius.chip).toFloat()))
            val p = c.dp(T.space.s)
            setPadding(p, p, p, p)
            contentDescription = "方案行"
        }
        val row = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, c.dp(T.space.xs), 0, c.dp(T.space.xs))
        }
        row.addView(et, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        val del = tv("删", T.font.caption, T.color.danger).apply {
            gravity = Gravity.CENTER
            minimumWidth = c.dp(T.size.touch)
            minimumHeight = c.dp(T.size.touch)
            contentDescription = "删除这一行"
            setOnClickListener {
                fields.remove(et)
                host.removeView(row)
            }
        }
        row.addView(del, LinearLayout.LayoutParams(c.dp(T.size.touch), c.dp(T.size.touch)))
        fields.add(et)
        host.addView(row, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }
    private fun saveEdit() {
        if (version >= ProposalOps.MAX_VERSION) {
            toast("版本太多，建议导出备份")
            return
        }
        val out = JSONObject()
        for (key in listOf("targets", "trades", "dca")) {
            val arr = JSONArray()
            for (et in editFields[key].orEmpty()) {
                val s = et.text.toString().trim()
                if (s.isEmpty()) continue
                val v = try {
                    JSONTokener(s).nextValue()
                } catch (_: Throwable) {
                    toast("${ProposalOps.sectionTitle(key)}有一行不是合法 JSON")
                    return
                }
                arr.put(v)
            }
            out.put(key, arr)
        }
        when (ProposalOps.commit(deps.store, out.toString(), "手动修改", null)) {
            "ok" -> {
                editMode = false
                toast("已保存新版本")
                load()
            }
            "too_many" -> toast("版本太多，建议导出备份")
            else -> toast("没写进去，再试一次")
        }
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
        val booksJson = try { deps.listBooks() } catch (_: Throwable) { "[]" }
        val box = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        if (res.second.isEmpty()) {
            box.addView(tv("还没有历史版本", T.font.body, T.color.ink3))
        }
        for (row in res.second) {
            val v = row[0].toIntOrNull() ?: 0
            val reason = row[2]
            val sourceRef = row[3]
            val at = row[4].toLongOrNull() ?: 0L
            val item = LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, c.dp(T.space.s), 0, c.dp(T.space.s))
            }
            item.addView(tv("v$v · ${reason.ifBlank { "未注明" }}", T.font.body, T.color.ink))
            item.addView(tv(timeLabel(at), T.font.caption, T.color.ink3))
            if (sourceRef.isNotBlank()) {
                val jump = ProposalOps.parseBookJump(sourceRef, booksJson)
                if (jump != null) {
                    item.addView(tv("来源 $sourceRef · 查看章节", T.font.caption, T.color.accent).apply {
                        minimumHeight = c.dp(T.size.touch)
                        gravity = Gravity.CENTER_VERTICAL
                        contentDescription = "跳转来源 $sourceRef"
                        setOnClickListener {
                            sheet?.dismiss()
                            deps.onOpenReader(jump.first, jump.second)
                        }
                    })
                } else {
                    item.addView(tv("来源 $sourceRef", T.font.caption, T.color.ink3))
                }
            }
            val rowLine = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            rowLine.addView(android.view.View(c), LinearLayout.LayoutParams(0, 1, 1f))
            rowLine.addView(secondaryButton("恢复到此版本") {
                restore(v, row[1])
                sheet?.dismiss()
            }, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
            item.addView(rowLine)
            box.addView(item)
            box.addView(android.view.View(c).apply { setBackgroundColor(c.color(T.color.sep)) },
                LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, c.hairline()))
        }
        sheet?.dismiss(immediate = true)
        sheet = BottomSheet(this, "版本历史", box) { sheet = null }
        sheet?.show()
    }
    private fun restore(target: Int, targetBody: String) {
        when (ProposalOps.commit(deps.store, targetBody, "恢复 v$target", null)) {
            "ok" -> {
                toast("已恢复为 v$target")
                editMode = false
                load()
            }
            "too_many" -> toast("版本太多，建议导出备份")
            else -> toast("没写进去，再试一次")
        }
    }
    private fun createEmpty() {
        val empty = JSONObject().put("targets", JSONArray()).put("trades", JSONArray()).put("dca", JSONArray())
        when (ProposalOps.commit(deps.store, empty.toString(), "手动新建", null)) {
            "ok" -> load()
            "too_many" -> toast("版本太多，建议导出备份")
            else -> toast("没写进去，再试一次")
        }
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
