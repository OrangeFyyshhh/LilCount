package com.orangefish.lilcount.ui.pages
import android.content.Context
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import com.orangefish.lilcount.ui.BottomSheet
import com.orangefish.lilcount.ui.T
import com.orangefish.lilcount.ui.applyFont
import com.orangefish.lilcount.ui.color
import com.orangefish.lilcount.ui.dp
import com.orangefish.lilcount.ui.hairline
import com.orangefish.lilcount.ui.rounded
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
/** 记忆页（sidebar §6）：在用 / 待处理 / 归档三态 + 详情编辑 + 物理删除二次确认。 */
class MemoryPage(context: Context, deps: SidebarDeps) : SidebarPage(context, deps, "记忆") {
    private val states = listOf("active", "pending", "archived")
    private val labels = listOf("在用", "待处理", "归档")
    private var tab = -1
    private var offset = 0
    private var sheet: BottomSheet? = null
    override fun load() {
        val counts = query("SELECT state, COUNT(*) FROM memory GROUP BY state")
        if (counts == null) {
            showError("记忆读不出来") { load() }
            return
        }
        val countMap = HashMap<String, Int>()
        for (row in counts.second) countMap[row[0]] = row[1].toIntOrNull() ?: 0
        if (tab < 0) tab = if ((countMap["pending"] ?: 0) > 0) 1 else 0
        val state = states[tab]
        val res = query("SELECT id, text, source_run, created_at, hit_count FROM memory WHERE state='$state' ORDER BY created_at DESC LIMIT 50 OFFSET $offset")
        if (res == null) {
            showError("记忆读不出来") { load() }
            return
        }
        content.removeAllViews()
        showContent()
        content.addView(segmented(labels.mapIndexed { i, l -> "$l (${countMap[states[i]] ?: 0})" }, tab) { i ->
            tab = i
            offset = 0
            load()
        }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
            .apply { bottomMargin = c.dp(T.space.m) })
        if (res.second.isEmpty()) {
            val (title, desc) = when (state) {
                "active" -> "还没有记住的事" to "和 agent 聊天时它会把值得记的提给你"
                "pending" -> "没有待处理的" to "agent 提议的记忆会先到这里"
                else -> "归档是空的" to "归档后 30 天内可取出"
            }
            content.addView(tv(title, T.font.body, T.color.ink), LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
                .apply { topMargin = c.dp(T.space.xl) })
            content.addView(tv(desc, T.font.caption, T.color.ink3))
            return
        }
        for (row in res.second) {
            val id = row[0]
            val text = row[1]
            val createdAt = row[3].toLongOrNull() ?: 0L
            val hits = row[4].toIntOrNull() ?: 0
            val item = LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                minimumHeight = c.dp(T.size.touch)
                setPadding(0, c.dp(T.space.m), 0, c.dp(T.space.m))
                isClickable = true
                contentDescription = text.take(20)
                setOnClickListener { openDetail(id, text, createdAt, hits) }
            }
            item.addView(tv(text, T.font.body, T.color.ink).apply {
                maxLines = 3
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
            item.addView(tv("来源 " + sourceLabel(row[2]) + " · " + timeLabel(createdAt) + " · 命中 $hits",
                T.font.caption, T.color.ink3), LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
                .apply { topMargin = c.dp(T.space.xs) })
            content.addView(item)
            content.addView(android.view.View(c).apply { setBackgroundColor(c.color(T.color.sep)) },
                LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, c.hairline()))
        }
        if (res.second.size >= 50) {
            content.addView(tv("加载更多", T.font.body, T.color.accent).apply {
                gravity = Gravity.CENTER
                minimumHeight = c.dp(T.size.touch)
                isClickable = true
                setOnClickListener {
                    offset += 50
                    load()
                }
            }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }
    }
    private fun openDetail(id: String, text: String, createdAt: Long, hits: Int) {
        val box = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
        }
        val editor = EditText(c).apply {
            applyFont(T.font.body, T.color.ink)
            setText(text)
            setSelection(text.length)
            minLines = 2
            maxLines = 6
            setBackground(rounded(c.color(T.color.surface2), c.dp(T.radius.chip).toFloat()))
            val p = c.dp(T.space.m)
            setPadding(p, c.dp(T.space.s), p, c.dp(T.space.s))
            contentDescription = "记忆正文"
        }
        box.addView(editor, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        box.addView(tv("创建于 " + timeLabel(createdAt) + " · 命中 $hits 次", T.font.caption, T.color.ink3),
            LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
                .apply { topMargin = c.dp(T.space.s) })
        val state = stateOf(id)
        val actions = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, c.dp(T.space.l), 0, 0)
        }
        when (state) {
            "pending" -> {
                actions.addView(secondaryButton("启用") { setState(id, "active"); dismissDetail() },
                    LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = c.dp(T.space.s) })
                actions.addView(secondaryButton("丢弃") { setState(id, "archived"); dismissDetail() },
                    LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            }
            "active" -> actions.addView(secondaryButton("归档") { setState(id, "archived"); dismissDetail() },
                LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            else -> actions.addView(secondaryButton("取出") { setState(id, "active"); dismissDetail() },
                LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        }
        box.addView(actions, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        val saveRow = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, c.dp(T.space.s), 0, 0)
        }
        saveRow.addView(secondaryButton("保存修改") {
            val next = editor.text.toString().trim()
            if (next.isEmpty()) {
                toast("正文不能为空")
            } else if (update("UPDATE memory SET text=? WHERE id=?", arrayOf<Any?>(next, id))) {
                toast("已保存")
                dismissDetail()
            } else {
                toast("没写进去，再试一次")
            }
        }, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = c.dp(T.space.s) })
        saveRow.addView(secondaryButton("删除", danger = true) { confirmDelete(id) },
            LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        box.addView(saveRow)
        sheet?.dismiss(immediate = true)
        sheet = BottomSheet(this, "记忆详情", box) { sheet = null; load() }
        sheet?.show()
    }
    private fun confirmDelete(id: String) {
        val box = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        box.addView(tv("删了就找不回来", T.font.body, T.color.ink2))
        val row = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, c.dp(T.space.l), 0, 0)
        }
        row.addView(secondaryButton("取消") { dismissDetail() },
            LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = c.dp(T.space.s) })
        row.addView(secondaryButton("删除", danger = true) {
            if (update("DELETE FROM memory WHERE id=?", arrayOf<Any?>(id))) {
                toast("已删除")
                dismissDetail()
            } else {
                toast("没删掉，再试一次")
            }
        }, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        box.addView(row)
        sheet?.setContent("删除这条记忆？", box)
    }
    private fun stateOf(id: String): String =
        query("SELECT state FROM memory WHERE id='${id.replace("'", "''")}'")?.second?.firstOrNull()?.firstOrNull() ?: ""
    private fun setState(id: String, state: String): Boolean {
        val archivedAt: Any? = if (state == "archived") System.currentTimeMillis() else null
        return update("UPDATE memory SET state=?, archived_at=? WHERE id=?", arrayOf<Any?>(state, archivedAt, id))
    }
    private fun update(sql: String, args: Array<Any?>): Boolean = try {
        deps.store?.withDb { db ->
            db.execSQL(sql, args)
            true
        } == true
    } catch (_: Throwable) {
        false
    }
    private fun dismissDetail() {
        sheet?.dismiss()
        sheet = null
        load()
    }
    private fun sourceLabel(run: String): String = if (run.isBlank()) "未知" else "对话 " + run.take(8)
    private fun timeLabel(ts: Long): String =
        if (ts <= 0L) "--" else SimpleDateFormat("M月d日 HH:mm", Locale.getDefault()).format(Date(ts))
    override fun onBackFromSheet(): Boolean {
        val s = sheet
        if (s != null && s.isOpen) {
            s.dismiss()
            return true
        }
        return false
    }
}
