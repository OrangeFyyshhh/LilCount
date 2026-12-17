package com.orangefish.lilcount.ui.pages
import android.Manifest
import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.EditText
import android.widget.LinearLayout
import com.orangefish.lilcount.DataStore
import com.orangefish.lilcount.ui.BottomSheet
import com.orangefish.lilcount.ui.LedgerScreen
import com.orangefish.lilcount.ui.T
import com.orangefish.lilcount.ui.UiFlags
import com.orangefish.lilcount.ui.applyFont
import com.orangefish.lilcount.ui.color
import com.orangefish.lilcount.ui.dp
import com.orangefish.lilcount.ui.hairline
import com.orangefish.lilcount.ui.rounded
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** 清空所有数据（sidebar §8 异常态）：SQLite + SharedPreferences + 书籍文件 + WebView localStorage 一起清。 */
internal object ClearDataOps {
    const val CONFIRM_WORD = "清空"
    const val DELAY_MS = 2000L
    val PREFS = listOf("lilcount.fund", "lilcount.ui", "lilcount.data", "lilcount.agent", "agent", "update")
    val TABLES = listOf("ledger", "portfolio", "pref", "memory", "proposal", "proposal_rev",
        "book_index", "book_chunk", "book_vec", "book_fts", "book_progress",
        "agent_msg", "agent_run", "agent_badge")

    fun canConfirm(input: String, elapsedMs: Long, delayMs: Long = DELAY_MS): Boolean =
        elapsedMs >= delayMs && input.trim() == CONFIRM_WORD

    fun deleteRecursive(f: File): Boolean {
        if (!f.exists()) return true
        if (f.isDirectory) f.listFiles()?.forEach { if (!deleteRecursive(it)) return false }
        return f.delete()
    }

    fun clearLocal(c: Context, store: DataStore?): Boolean {
        var ok = true
        val dbOk = try {
            store?.withDb { db ->
                db.beginTransaction()
                try {
                    for (table in TABLES) db.execSQL("DELETE FROM $table")
                    db.setTransactionSuccessful()
                    true
                } finally {
                    db.endTransaction()
                }
            } ?: false
        } catch (_: Throwable) {
            false
        }
        if (!dbOk) ok = false
        for (name in PREFS) {
            try {
                if (!c.applicationContext.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()) ok = false
            } catch (_: Throwable) {
                ok = false
            }
        }
        try {
            if (!deleteRecursive(File(c.filesDir, "books"))) ok = false
        } catch (_: Throwable) {
            ok = false
        }
        return ok
    }

    fun activityOf(ctx: Context?): Activity? = when (ctx) {
        is Activity -> ctx
        is ContextWrapper -> activityOf(ctx.baseContext)
        else -> null
    }

    fun findWebView(v: View?): WebView? {
        if (v is WebView) return v
        if (v is ViewGroup) for (i in 0 until v.childCount) findWebView(v.getChildAt(i))?.let { return it }
        return null
    }

    /** WebView localStorage 清空（含 lilcount.v1 镜像），并让旧页立刻重载为空。 */
    fun clearWebStorage(c: Context) {
        val web = findWebView(activityOf(c)?.window?.decorView)
        if (web != null) {
            try {
                web.evaluateJavascript("(function(){try{localStorage.clear()}catch(e){}})()") {
                    try { web.reload() } catch (_: Throwable) {}
                }
            } catch (_: Throwable) {
            }
        }
        try { android.webkit.WebStorage.getInstance().deleteAllData() } catch (_: Throwable) {
        }
    }

    fun reloadLedger(c: Context) {
        fun walk(v: View?) {
            if (v is LedgerScreen) {
                v.reload()
            } else if (v is ViewGroup) {
                for (i in 0 until v.childCount) walk(v.getChildAt(i))
            }
        }
        walk(activityOf(c)?.window?.decorView)
    }
}

/** 设置页（sidebar §8）：反馈 / 数据导入导出 / 更新入口 / 危险区。 */
class SettingsPage(context: Context, deps: SidebarDeps) : SidebarPage(context, deps, "设置") {
    private data class CellView(val root: LinearLayout, val status: android.widget.TextView)
    private var sheet: BottomSheet? = null
    private val main = Handler(Looper.getMainLooper())
    private var clearRunnable: Runnable? = null
    private var ledgerExportStatus: android.widget.TextView? = null
    private var memoryExportStatus: android.widget.TextView? = null
    override fun load() {
        val snap = snapshot()
        if (snap == null) {
            showError("设置读不出来") { load() }
            return
        }
        val prefs = snap.optJSONObject("prefs") ?: JSONObject()
        content.removeAllViews()
        showContent()
        sectionLabel("反馈", 0f)
        addCard {
            addView(toggleRow("声音", "按键、记账的提示音", bool(prefs, "sound", true)) { on ->
                savePref("sound", on)
                toast(if (on) "声音已开" else "已静音")
            }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            addView(View(c).apply { setBackgroundColor(c.color(T.color.sep)) },
                LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, c.hairline()))
            addView(toggleRow("震动", "按键的触感反馈", bool(prefs, "haptic", true)) { on ->
                savePref("haptic", on)
                if (on) toast("震动已开")
            }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }
        sectionLabel("数据")
        addCard {
            val r1 = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL }
            val exLedger = dataCell("导出账本", "账本 JSON") { exportLedger() }
            ledgerExportStatus = exLedger.status
            r1.addView(exLedger.root,
                LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = c.dp(T.space.s) })
            val exMem = dataCell("导出记忆", "记忆 JSON") { exportMemory() }
            memoryExportStatus = exMem.status
            r1.addView(exMem.root, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            addView(r1)
            val r2 = LinearLayout(c).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, c.dp(T.space.s), 0, 0)
            }
            r2.addView(dataCell("导入账本", "覆盖或合并") { pickImport(false) }.root,
                LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = c.dp(T.space.s) })
            r2.addView(dataCell("导入记忆", "覆盖或合并") { pickImport(true) }.root,
                LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            addView(r2)
        }
        sectionLabel("更新")
        addCard {
            val row = keyValueRow("更新", updateSummary())
            row.isClickable = true
            row.contentDescription = "打开更新"
            row.setOnClickListener { open(SidebarPageId.UPDATE) }
            addView(row)
        }
        /* 分享卡入口（sidebar §11「入口在设置 / 我的」）：flag.share 关时保持旧 canvas 分享页。 */
        if (UiFlags.share(c)) {
            sectionLabel("分享")
            addCard {
                val row = keyValueRow("生成分享卡", "本月收支 · 存相册")
                row.isClickable = true
                row.contentDescription = "生成分享卡"
                row.setOnClickListener { deps.onOpenShare() }
                addView(row)
            }
        }
        sectionLabel("危险区")
        addCard {
            addView(tv("清空所有数据", T.font.body, T.color.danger).apply {
                minimumHeight = c.dp(T.size.touch)
                gravity = Gravity.CENTER_VERTICAL
                contentDescription = "清空所有数据"
                setOnClickListener { confirmClear() }
            })
            addView(tv("包含账本、记忆、方案与书籍索引，不可恢复", T.font.caption, T.color.ink3))
        }
        content.addView(tv("v${deps.versionName} (${deps.versionCode})", T.font.micro, T.color.ink3),
            LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
                .apply { topMargin = c.dp(T.space.xl); gravity = Gravity.CENTER_HORIZONTAL })
    }
    private fun dataCell(title: String, sub: String, action: () -> Unit): CellView {
        val status = tv("", T.font.micro, T.color.ink3).apply {
            gravity = Gravity.CENTER
            contentDescription = "$title 状态"
        }
        val root = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = c.dp(T.size.touch)
            setPadding(c.dp(T.space.m), c.dp(T.space.s), c.dp(T.space.s), c.dp(T.space.s))
            setBackground(rounded(c.color(T.color.surface2), c.dp(T.radius.chip).toFloat()))
            isClickable = true
            contentDescription = title
            setOnClickListener { action() }
        }
        val col = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        col.addView(tv(title, T.font.body, T.color.ink))
        col.addView(tv(sub, T.font.caption, T.color.ink3))
        root.addView(col, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        root.addView(status, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
            .apply { marginStart = c.dp(T.space.xs) })
        return CellView(root, status)
    }
    private fun updateSummary(): String = try {
        val o = JSONObject(deps.updateState())
        when (o.optString("state", "idle")) {
            "downloading" -> "下载中"
            "verifying" -> "校验中"
            "ready" -> "待安装"
            "failed" -> "上次失败"
            else -> "检查更新"
        }
    } catch (_: Throwable) {
        "检查更新"
    }
    private fun savePref(key: String, value: Any): Boolean =
        writePrefs(JSONObject().put(key, value))
    /* ---------------- 导出 ---------------- */
    private fun exportLedger() {
        val status = ledgerExportStatus
        status?.text = "导出中…"
        val name = "lilcount-ledger-" + fileStamp() + ".json"
        Thread({
            val raw = try { deps.store?.snapshot() } catch (_: Throwable) { null }
            val ok = raw != null && saveFile(name, raw)
            main.post {
                status?.text = ""
                if (raw == null) toast("账本读不出来") else if (ok) toast("已导出") else toast("没写成，检查存储权限")
            }
        }, "lilcount-export-ledger").apply { isDaemon = true }.start()
    }
    private fun exportMemory() {
        val status = memoryExportStatus
        status?.text = "导出中…"
        val name = "lilcount-memory-" + fileStamp() + ".json"
        Thread({
            val res = query("SELECT id, text, state, source_run, source_turn, created_at, last_hit, hit_count, archived_at FROM memory ORDER BY created_at DESC")
            val ok = if (res == null || res.second.isEmpty()) false else {
                val arr = JSONArray()
                for (row in res.second) {
                    arr.put(JSONObject()
                        .put("id", row[0])
                        .put("text", row[1])
                        .put("state", row[2])
                        .put("source_run", row[3])
                        .put("source_turn", row[4].toIntOrNull() ?: 0)
                        .put("created_at", row[5].toLongOrNull() ?: 0L)
                        .put("last_hit", row[6].toLongOrNull() ?: 0L)
                        .put("hit_count", row[7].toIntOrNull() ?: 0)
                        .put("archived_at", row[8].toLongOrNull() ?: 0L))
                }
                saveFile(name, JSONObject().put("memory", arr).toString())
            }
            main.post {
                status?.text = ""
                when {
                    res == null -> toast("记忆读不出来")
                    res.second.isEmpty() -> toast("没有可导出的记忆")
                    ok -> toast("已导出")
                    else -> toast("没写成，检查存储权限")
                }
            }
        }, "lilcount-export-memory").apply { isDaemon = true }.start()
    }
    private fun saveFile(name: String, text: String): Boolean {
        return try {
            if (Build.VERSION.SDK_INT < 29) {
                if (c.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) return false
                val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "LilCount")
                if (!dir.isDirectory && !dir.mkdirs()) return false
                File(dir, name).writeText(text, Charsets.UTF_8)
                return true
            }
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, "application/json")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/LilCount")
            }
            val uri = c.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return false
            c.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray(Charsets.UTF_8)) } != null
        } catch (_: Throwable) {
            false
        }
    }
    private fun fileStamp(): String = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
    /* ---------------- 导入 ---------------- */
    private fun pickImport(memory: Boolean) {
        deps.onPickData { raw ->
            if (raw.isBlank()) return@onPickData
            val parsed = try {
                JSONObject(raw)
            } catch (_: Throwable) {
                toast("不是 JSON 文件")
                return@onPickData
            }
            val ledger = parsed.optJSONArray("ledger")
            val mem = parsed.optJSONArray("memory")
            val prefs = parsed.optJSONObject("prefs")
            if ((ledger == null || ledger.length() == 0) && (mem == null || mem.length() == 0) && prefs == null) {
                toast("文件里没有可导入的数据")
                return@onPickData
            }
            showImportConfirm(parsed, memory)
        }
    }
    private fun showImportConfirm(doc: JSONObject, memoryOnly: Boolean) {
        val ledger = doc.optJSONArray("ledger") ?: JSONArray()
        val mem = doc.optJSONArray("memory") ?: JSONArray()
        val prefs = doc.optJSONObject("prefs") ?: JSONObject()
        val box = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        val summary = if (memoryOnly) "记忆 ${mem.length()} 条"
        else "账本 ${ledger.length()} 条 / 偏好 ${prefs.length()} 项" + if (mem.length() > 0) " / 记忆 ${mem.length()} 条" else ""
        box.addView(tv(summary, T.font.body, T.color.ink2))
        box.addView(tv("覆盖会先清空对应数据；合并按 id 去重保留最新。", T.font.caption, T.color.ink3))
        val row = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, c.dp(T.space.l), 0, 0)
        }
        row.addView(secondaryButton("取消") { sheet?.dismiss() },
            LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = c.dp(T.space.s) })
        row.addView(secondaryButton("合并") { applyImport(doc, memoryOnly, replace = false) },
            LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = c.dp(T.space.s) })
        row.addView(secondaryButton("覆盖", danger = true) { applyImport(doc, memoryOnly, replace = true) },
            LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        box.addView(row)
        openSheet("导入数据", box)
    }
    private fun applyImport(doc: JSONObject, memoryOnly: Boolean, replace: Boolean) {
        val ledger = doc.optJSONArray("ledger") ?: JSONArray()
        val mem = doc.optJSONArray("memory") ?: JSONArray()
        val prefs = doc.optJSONObject("prefs") ?: JSONObject()
        val ok = try {
            deps.store?.withDb { db ->
                db.beginTransaction()
                try {
                    if (replace) {
                        if (!memoryOnly) {
                            db.execSQL("DELETE FROM ledger")
                            db.execSQL("DELETE FROM pref")
                        }
                        if (mem.length() > 0) db.execSQL("DELETE FROM memory")
                    }
                    if (!memoryOnly) {
                        for (i in 0 until ledger.length()) {
                            val o = ledger.optJSONObject(i) ?: continue
                            val id = o.optString("id", "")
                            if (id.isEmpty()) continue
                            val ts = o.optLong("ts", 0L)
                            if (ts <= 0L) continue
                            val cents = Math.round(o.optDouble("amount", 0.0) * 100.0)
                            if (cents < 0) continue
                            val (day, month) = dayMonth(ts)
                            db.execSQL("INSERT OR REPLACE INTO ledger (id, ts, day, month, amount_cents, kind, cat, note) VALUES (?,?,?,?,?,?,?,?)",
                                arrayOf<Any?>(id, ts, day, month, cents, o.optString("kind", "expense"), o.optString("cat", ""), o.optString("note", "")))
                        }
                        val keys = prefs.keys()
                        while (keys.hasNext()) {
                            val k = keys.next()
                            val v = prefs.opt(k)
                            val stored = if (v is String) JSONObject.quote(v) else v?.toString() ?: "null"
                            db.execSQL("INSERT OR REPLACE INTO pref (key, value) VALUES (?,?)", arrayOf<Any?>(k, stored))
                        }
                    }
                    for (i in 0 until mem.length()) {
                        val o = mem.optJSONObject(i) ?: continue
                        val id = o.optString("id", "")
                        if (id.isEmpty()) continue
                        db.execSQL("INSERT OR REPLACE INTO memory (id, text, state, source_run, source_turn, created_at, last_hit, hit_count, archived_at) VALUES (?,?,?,?,?,?,?,?,?)",
                            arrayOf<Any?>(id, o.optString("text", ""), o.optString("state", "pending"),
                                o.optString("source_run", ""), o.optInt("source_turn", 0), o.optLong("created_at", 0L),
                                o.optLong("last_hit", 0L), o.optInt("hit_count", 0), o.optLong("archived_at", 0L)))
                    }
                    db.setTransactionSuccessful()
                    true
                } finally {
                    db.endTransaction()
                }
            }
        } catch (_: Throwable) {
            null
        }
        sheet?.dismiss()
        if (ok == true) {
            toast("已导入")
            load()
        } else {
            toast("导入失败，数据未写入")
        }
    }
    private fun dayMonth(ts: Long): Pair<String, String> {
        val cal = Calendar.getInstance()
        cal.timeInMillis = ts
        val day = String.format(Locale.US, "%04d-%02d-%02d", cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH))
        val month = day.substring(0, 7)
        return day to month
    }
    private fun openSheet(title: String, box: LinearLayout, onClosed: () -> Unit = {}) {
        sheet?.dismiss(immediate = true)
        sheet = BottomSheet(this, title, box) {
            sheet = null
            onClosed()
        }
        sheet?.show()
    }
    /* ---------------- 危险区 ---------------- */
    private fun confirmClear() {
        val box = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        box.addView(tv("账本、记忆、方案、书籍与偏好都会被清空，无法恢复。", T.font.body, T.color.ink2))
        val row = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, c.dp(T.space.l), 0, 0)
        }
        row.addView(secondaryButton("取消") { sheet?.dismiss() },
            LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = c.dp(T.space.s) })
        row.addView(secondaryButton("继续") {
            sheet?.dismiss(immediate = true)
            showClearInput()
        }, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        box.addView(row)
        openSheet("清空所有数据？", box)
    }
    private fun showClearInput() {
        val box = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        box.addView(tv("再次确认：输入「${ClearDataOps.CONFIRM_WORD}」后，「清空」按钮才会生效。", T.font.body, T.color.ink2))
        val input = EditText(c).apply {
            applyFont(T.font.body, T.color.ink)
            hint = ClearDataOps.CONFIRM_WORD
            setHintTextColor(c.color(T.color.ink3))
            isSingleLine = true
            contentDescription = "清空确认输入"
            setBackground(rounded(c.color(T.color.surface2), c.dp(T.radius.chip).toFloat()))
            val p = c.dp(T.space.m)
            setPadding(p, c.dp(T.space.s), p, c.dp(T.space.s))
        }
        box.addView(input, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
            .apply { topMargin = c.dp(T.space.m) })
        var delayElapsed = false
        val confirm = secondaryButton("清空", danger = true) {
            if (ClearDataOps.canConfirm(input.text.toString(), if (delayElapsed) ClearDataOps.DELAY_MS else 0L)) {
                dismissClearSheet()
                clearAll()
            }
        }
        fun refresh() {
            val on = delayElapsed && ClearDataOps.canConfirm(input.text.toString(), ClearDataOps.DELAY_MS)
            confirm.isEnabled = on
            confirm.isClickable = on
            confirm.alpha = if (on) 1f else 0.45f
        }
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) { refresh() }
        })
        val row = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, c.dp(T.space.l), 0, 0)
        }
        row.addView(secondaryButton("取消") { dismissClearSheet() },
            LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = c.dp(T.space.s) })
        row.addView(confirm, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        box.addView(row)
        refresh()
        val runnable = Runnable { delayElapsed = true; refresh() }
        clearRunnable = runnable
        main.postDelayed(runnable, ClearDataOps.DELAY_MS)
        openSheet("再次确认", box) {
            main.removeCallbacks(runnable)
            clearRunnable = null
        }
    }
    private fun dismissClearSheet() {
        clearRunnable?.let { main.removeCallbacks(it) }
        clearRunnable = null
        sheet?.dismiss()
    }
    private fun clearAll() {
        Thread({
            val ok = ClearDataOps.clearLocal(c, deps.store)
            main.post {
                ClearDataOps.clearWebStorage(c)
                if (ok) {
                    toast("已清空")
                    val cb = deps.onDataCleared
                    if (cb != null) cb()
                    else {
                        ClearDataOps.reloadLedger(c)
                        if (onBack != null) onBack?.invoke() else load()
                    }
                } else {
                    toast("清空失败")
                }
            }
        }, "lilcount-clear-all").apply { isDaemon = true }.start()
    }
    private fun bool(prefs: JSONObject, key: String, def: Boolean): Boolean = when (val v = prefs.opt(key)) {
        is Boolean -> v
        is String -> v == "true"
        is Number -> v.toInt() != 0
        else -> def
    }
    override fun onBackFromSheet(): Boolean {
        val s = sheet
        if (s != null && s.isOpen) {
            clearRunnable?.let { main.removeCallbacks(it) }
            clearRunnable = null
            s.dismiss()
            return true
        }
        return false
    }
}
