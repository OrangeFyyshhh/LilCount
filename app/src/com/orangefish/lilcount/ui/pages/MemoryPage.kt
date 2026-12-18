package com.orangefish.lilcount.ui.pages
import android.content.Context
import android.os.Handler
import android.os.Looper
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal object MemoryOps {
    /** 所有写路径都刷新 updated_at：时间戳变化 = 打开详情后该行被写过（spec §3.1）。 */
    fun conflicts(currentUpdatedAt: Long, snapshotUpdatedAt: Long): Boolean =
        currentUpdatedAt != snapshotUpdatedAt

    /** 编辑正文并刷新 updated_at；异常吐掉返回 false（与 update() 一致）。 */
    fun saveText(store: DataStore?, id: String, text: String, now: Long): Boolean = try {
        store?.withDb { db ->
            db.execSQL("UPDATE memory SET text=?, updated_at=? WHERE id=?", arrayOf<Any?>(text, now, id))
            true
        } == true
    } catch (_: Throwable) {
        false
    }

    /** 状态切换并刷新 updated_at；归档时 archived_at 与 updated_at 同用 now，异常返回 false。 */
    fun setState(store: DataStore?, id: String, state: String, now: Long): Boolean = try {
        val archivedAt: Any? = if (state == "archived") now else null
        store?.withDb { db ->
            db.execSQL("UPDATE memory SET state=?, archived_at=?, updated_at=? WHERE id=?",
                arrayOf<Any?>(state, archivedAt, now, id))
            true
        } == true
    } catch (_: Throwable) {
        false
    }
}

/** 记忆页（sidebar §6）：在用 / 待处理 / 归档三态 + 详情编辑 + 物理删除二次确认。 */
class MemoryPage(context: Context, deps: SidebarDeps) : SidebarPage(context, deps, "记忆") {
    private val states = listOf("active", "pending", "archived")
    private val labels = listOf("在用", "待处理", "归档")
    private var tab = -1
    private var offset = 0
    private var sheet: BottomSheet? = null
    private val main = Handler(Looper.getMainLooper())
    private var loadGen = 0
    private var detailId = ""
    private var detailText = ""
    private var detailUpdatedAt = 0L
    override fun load() {
        val gen = ++loadGen
        val wantTab = tab
        val wantOffset = offset
        Thread({
            val counts = query("SELECT state, COUNT(*) FROM memory GROUP BY state")
            if (counts == null) {
                main.post { if (gen == loadGen) showError("记忆读不出来") { load() } }
                return@Thread
            }
            val countMap = HashMap<String, Int>()
            for (row in counts.second) countMap[row[0]] = row[1].toIntOrNull() ?: 0
            val chosen = if (wantTab < 0) (if ((countMap["pending"] ?: 0) > 0) 1 else 0) else wantTab
            val state = states[chosen]
            val res = query("SELECT id, text, source_run, source_turn, created_at, hit_count, state, updated_at " +
                "FROM memory WHERE state='$state' ORDER BY created_at DESC LIMIT 50 OFFSET $wantOffset")
            main.post {
                if (gen != loadGen) return@post
                if (res == null) {
                    showError("记忆读不出来") { load() }
                    return@post
                }
                tab = chosen
                render(countMap, state, res.second)
            }
        }, "lilcount-memory-load").apply { isDaemon = true }.start()
    }
    private fun render(countMap: HashMap<String, Int>, state: String, rows: List<List<String>>) {
        content.removeAllViews()
        showContent()
        content.addView(segmented(labels.mapIndexed { i, l -> "$l (${countMap[states[i]] ?: 0})" }, tab) { i ->
            tab = i
            offset = 0
            load()
        }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
            .apply { bottomMargin = c.dp(T.space.m) })
        if (rows.isEmpty()) {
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
        for (row in rows) {
            val id = row[0]
            val text = row[1]
            val run = row[2]
            val turn = row[3].toIntOrNull() ?: 0
            val createdAt = row[4].toLongOrNull() ?: 0L
            val hits = row[5].toIntOrNull() ?: 0
            val rowState = row[6].ifBlank { state }
            val updatedAt = row[7].toLongOrNull() ?: 0L
            val item = LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                minimumHeight = c.dp(T.size.touch)
                setPadding(0, c.dp(T.space.m), 0, c.dp(T.space.m))
                isClickable = true
                contentDescription = text.take(20)
                setOnClickListener { openDetail(id, text, run, turn, createdAt, hits, rowState, updatedAt) }
            }
            item.addView(tv(text, T.font.body, T.color.ink).apply {
                maxLines = 3
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
            item.addView(tv("来源 " + sourceLabel(run) + " · " + timeLabel(createdAt) + " · 命中 $hits",
                T.font.caption, T.color.ink3), LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
                .apply { topMargin = c.dp(T.space.xs) })
            if (rowState == "pending") {
                val actions = LinearLayout(c).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, c.dp(T.space.s), 0, 0)
                }
                actions.addView(secondaryButton("启用") {
                    setStateAsync(id, "active") { ok -> if (ok) toast("已启用") }
                }, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = c.dp(T.space.s) })
                actions.addView(secondaryButton("丢弃") {
                    setStateAsync(id, "archived") { ok -> if (ok) toast("已丢弃") }
                }, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
                item.addView(actions)
            }
            content.addView(item)
            content.addView(android.view.View(c).apply { setBackgroundColor(c.color(T.color.sep)) },
                LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, c.hairline()))
        }
        if (rows.size >= 50) {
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
    private fun openDetail(id: String, text: String, run: String, turn: Int, createdAt: Long, hits: Int, state: String, updatedAt: Long) {
        detailId = id
        detailText = text
        detailUpdatedAt = updatedAt
        val box = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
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
        if (run.isNotBlank()) {
            box.addView(tv("来源 " + sourceLabel(run) + " · 查看对话", T.font.caption, T.color.accent).apply {
                minimumHeight = c.dp(T.size.touch)
                gravity = Gravity.CENTER_VERTICAL
                contentDescription = "跳到 agent 对话"
                setOnClickListener {
                    if (!deps.onOpenAgentTurn(run, turn)) toast("在 agent 对话里看这条来源")
                }
            })
        } else {
            box.addView(tv("来源 未知", T.font.caption, T.color.ink3))
        }
        val actions = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, c.dp(T.space.l), 0, 0)
        }
        when (state) {
            "pending" -> {
                actions.addView(secondaryButton("启用") {
                    setStateAsync(id, "active") { ok -> if (ok) toast("已启用") }
                }, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = c.dp(T.space.s) })
                actions.addView(secondaryButton("丢弃") {
                    setStateAsync(id, "archived") { ok -> if (ok) toast("已丢弃") }
                }, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            }
            "active" -> actions.addView(secondaryButton("归档") {
                setStateAsync(id, "archived") { ok -> if (ok) toast("已归档，30 天内可取出") }
            }, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            else -> actions.addView(secondaryButton("取出") {
                setStateAsync(id, "active") { ok -> if (ok) toast("已取出") }
            }, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        }
        box.addView(actions, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        val saveRow = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, c.dp(T.space.s), 0, 0)
        }
        saveRow.addView(secondaryButton("保存修改") { saveDetail(id, editor.text.toString().trim()) },
            LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = c.dp(T.space.s) })
        saveRow.addView(secondaryButton("删除", danger = true) { confirmDelete(id) },
            LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        box.addView(saveRow)
        openSheet("记忆详情", box)
    }
    private fun saveDetail(id: String, next: String) {
        if (next.isEmpty()) {
            toast("正文不能为空")
            return
        }
        val snapshotUpdatedAt = detailUpdatedAt
        Thread({
            val cur = readRow(id)
            if (cur == null) {
                main.post { toast("这条已经不在了") }
                return@Thread
            }
            if (MemoryOps.conflicts(cur.third, snapshotUpdatedAt)) {
                main.post { showConflict(cur.first, next) }
                return@Thread
            }
            val now = System.currentTimeMillis()
            val ok = MemoryOps.saveText(deps.store, id, next, now)
            main.post {
                if (ok) {
                    detailText = next
                    detailUpdatedAt = now
                    toast("已保存")
                    dismissDetail()
                } else {
                    toast("没写进去，再试一次")
                }
            }
        }, "lilcount-memory-save").apply { isDaemon = true }.start()
    }
    private fun readRow(id: String): Triple<String, String, Long>? = try {
        deps.store?.withDb { db ->
            db.rawQuery("SELECT text, state, updated_at FROM memory WHERE id=?", arrayOf(id)).use { c ->
                if (c.moveToFirst()) Triple(c.getString(0), c.getString(1), c.getLong(2)) else null
            }
        }
    } catch (_: Throwable) {
        null
    }
    private fun showConflict(current: String, mine: String) {
        val box = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        box.addView(tv("这条刚被改过，已展示两版，不覆盖。", T.font.body, T.color.ink2))
        box.addView(tv("当前版本", T.font.caption, T.color.ink3), LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
            .apply { topMargin = c.dp(T.space.m) })
        box.addView(tv(current, T.font.body, T.color.ink).apply {
            setBackground(rounded(c.color(T.color.surface2), c.dp(T.radius.chip).toFloat()))
            val p = c.dp(T.space.m)
            setPadding(p, p, p, p)
        })
        box.addView(tv("你的修改", T.font.caption, T.color.ink3), LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
            .apply { topMargin = c.dp(T.space.m) })
        box.addView(tv(mine, T.font.body, T.color.ink).apply {
            setBackground(rounded(c.color(T.color.surface2), c.dp(T.radius.chip).toFloat()))
            val p = c.dp(T.space.m)
            setPadding(p, p, p, p)
        })
        box.addView(secondaryButton("关闭") { dismissDetail() },
            LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
                .apply { topMargin = c.dp(T.space.l) })
        sheet?.setContent("这条刚被改过", box)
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
            Thread({
                val ok = update("DELETE FROM memory WHERE id=?", arrayOf<Any?>(id))
                main.post {
                    if (ok) {
                        toast("已删除")
                        dismissDetail()
                    } else {
                        toast("没删掉，再试一次")
                    }
                }
            }, "lilcount-memory-delete").apply { isDaemon = true }.start()
        }, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        box.addView(row)
        sheet?.setContent("删除这条记忆？", box)
    }
    private fun setStateAsync(id: String, state: String, done: (Boolean) -> Unit) {
        Thread({
            val ok = MemoryOps.setState(deps.store, id, state, System.currentTimeMillis())
            main.post {
                done(ok)
                if (sheet?.isOpen == true) dismissDetail() else load()
            }
        }, "lilcount-memory-state").apply { isDaemon = true }.start()
    }
    private fun update(sql: String, args: Array<Any?>): Boolean = try {
        deps.store?.withDb { db ->
            db.execSQL(sql, args)
            true
        } == true
    } catch (_: Throwable) {
        false
    }
    private fun openSheet(title: String, box: LinearLayout) {
        sheet?.dismiss(immediate = true)
        sheet = BottomSheet(this, title, box) { sheet = null; load() }
        sheet?.show()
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
