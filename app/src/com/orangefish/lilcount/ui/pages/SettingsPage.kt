package com.orangefish.lilcount.ui.pages
import android.Manifest
import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import com.orangefish.lilcount.ColdStartUpdate
import com.orangefish.lilcount.DataStore
import com.orangefish.lilcount.agent.AgentModels
import com.orangefish.lilcount.agent.AgentPrefs
import com.orangefish.lilcount.agent.AgentProfile
import com.orangefish.lilcount.agent.Cancel
import com.orangefish.lilcount.agent.EffortLevel
import com.orangefish.lilcount.agent.ModelInfo
import com.orangefish.lilcount.ui.BottomSheet
import com.orangefish.lilcount.ui.LedgerScreen
import com.orangefish.lilcount.ui.SheetIsolatedScroll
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
        "agent_msg", "agent_run", "agent_badge", "agent_queue", "agent_session")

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
    private var pendingExport: (() -> Unit)? = null
    private var modelSheet: BottomSheet? = null
    private var modelGen = 0
    private var modelCancel: Cancel? = null
    private var modelOpBusy = false
    private var modelOpLabel = ""
    private var modelStatus = ""
    private var editId = ""
    private var editName = ""
    private var editProto = "chat"
    private var editBaseUrl = ""
    private var editKey = ""
    private var editClear = false
    private var editModel = ""
    private var editEffort = EffortLevel.DEFAULT.key
    private var editCtx = ""
    private var editTimeout = ""
    private var editMaxTokens = ""
    private var editProactive = true
    private var editConsent = false
    private var cachedModels: List<ModelInfo> = emptyList()
    private var cachedTruncated = false
    private var modelSearch = ""
    private var deleteArmId = ""
    private var modelRowsHost: LinearLayout? = null
    private var modelCountHint: android.widget.TextView? = null
    private val agentPrefs get() = AgentPrefs(c.applicationContext, deps.store)
    override fun load() {
        val snap = snapshot()
        if (snap == null) {
            showError("设置读不出来") { load() }
            return
        }
        val prefs = snap.optJSONObject("prefs") ?: JSONObject()
        content.removeAllViews()
        showContent()
        val ap = agentPrefs
        val act = ap.activeProfile()
        val summary = "${act.name} · ${if (act.model.isBlank()) "未配置" else act.model} · 思考 ${EffortLevel.labelOf(act.defaultEffort)}"
        sectionLabel("智能体", 0f)
        addCard {
            val row = keyValueRow("模型配置", summary)
            row.isClickable = true
            row.contentDescription = "智能体模型配置"
            row.setOnClickListener { openModelSheet() }
            addView(row)
            if (!ap.configured() || ap.keyInvalid()) {
                val bad = !ap.configured()
                addView(tv(if (bad) "未配置 · 去设置" else "key 失效 · 去设置", T.font.caption,
                    if (bad) T.color.ink3 else T.color.danger).apply {
                    minimumHeight = c.dp(T.size.touch)
                    gravity = Gravity.CENTER_VERTICAL
                    contentDescription = "智能体配置状态"
                    isClickable = true
                    setOnClickListener { openModelSheet() }
                })
            }
        }
        sectionLabel("反馈")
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
            row.getChildAt(1).tag = "settings-update-value"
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
            else -> {
                val h = ColdStartUpdate.readPrefObject(deps.store, ColdStartUpdate.PREF_HINT)
                val ig = ColdStartUpdate.readPrefObject(deps.store, ColdStartUpdate.PREF_IGNORED)
                val code = h?.optInt("code", 0) ?: 0
                if (h != null && code > deps.versionCode && h.optString("name").isNotBlank() && (ig == null || ig.optInt("code", 0) != code)) "有新版本 v" + h.optString("name") else "检查更新"
            }
        }
    } catch (_: Throwable) {
        "检查更新"
    }
    private fun savePref(key: String, value: Any): Boolean =
        writePrefs(JSONObject().put(key, value))
    /* ---------------- 导出 ---------------- */
    private fun needsStoragePermission(): Boolean =
        Build.VERSION.SDK_INT < 29 && c.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
    private fun ensureExportPermission(action: () -> Unit) {
        if (!needsStoragePermission()) { action(); return }
        pendingExport = action
        val act = ClearDataOps.activityOf(c)
        if (act == null) {
            pendingExport = null
            toast("没有存储权限，无法导出到下载目录")
            return
        }
        act.requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), REQ_EXPORT)
    }
    override fun onPermissionResult(requestCode: Int, grantResults: IntArray): Boolean {
        if (requestCode != REQ_EXPORT) return false
        val action = pendingExport
        pendingExport = null
        if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            action?.invoke()
        } else {
            ledgerExportStatus?.text = ""
            memoryExportStatus?.text = ""
            toast("没有存储权限，无法导出到下载目录")
        }
        return true
    }
    private fun exportLedger() { ensureExportPermission { startLedgerExport() } }
    private fun startLedgerExport() {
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
    private fun exportMemory() { ensureExportPermission { startMemoryExport() } }
    private fun startMemoryExport() {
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
    /* ---------------- 模型配置弹层 ---------------- */
    private fun loadDraft(ap: AgentPrefs, p: AgentProfile) {
        editId = p.id; editName = p.name; editProto = p.proto; editBaseUrl = p.baseUrl
        editKey = ""; editClear = false; editModel = p.model; editEffort = p.defaultEffort; editCtx = p.ctxWindow.toString()
        editTimeout = (ap.timeoutMs() / 1000).toString(); editMaxTokens = ap.maxTokens().toString()
        editProactive = ap.proactive(); editConsent = ap.consent()
        deleteArmId = ""; modelSearch = ""; cachedTruncated = false
        cachedModels = emptyList()
        try {
            val o = JSONObject(ap.modelsCache(p.id))
            val arr = o.optJSONArray("models")
            if (arr != null) {
                val list = ArrayList<ModelInfo>()
                for (i in 0 until arr.length()) {
                    val m = arr.optJSONObject(i) ?: continue
                    val id = m.optString("id", "")
                    if (id.isNotEmpty()) list.add(ModelInfo(id, m.optInt("ctx", 0)))
                }
                cachedModels = list
                cachedTruncated = o.optBoolean("truncated", false)
            }
        } catch (_: Throwable) {}
    }
    private fun openModelSheet() {
        modelSheet?.dismiss(immediate = true)
        val ap = agentPrefs
        loadDraft(ap, ap.activeProfile())
        modelGen++; cancelModelOpSilently(); modelStatus = ""
        val s = BottomSheet(this, "模型配置", buildModelContent()) { onModelSheetClosed() }
        modelSheet = s
        s.show()
    }
    private fun onModelSheetClosed() {
        modelGen++; cancelModelOpSilently()
        modelSheet = null
        load()
    }
    private fun refreshModelSheet() {
        val s = modelSheet ?: return
        modelRowsHost = null; modelCountHint = null
        s.setContent("模型配置", buildModelContent())
    }
    private fun cancelModelOpSilently() {
        modelCancel?.cancelled = true
        modelCancel = null
        modelOpBusy = false
    }
    private fun cancelModelOp() {
        cancelModelOpSilently(); modelGen++; modelStatus = ""
        refreshModelSheet()
    }
    private fun editField(label: String, hint: String, value: String, type: Int = InputType.TYPE_CLASS_TEXT, onChange: (String) -> Unit): EditText =
        EditText(c).apply {
            applyFont(T.font.body, T.color.ink)
            this.hint = hint
            setHintTextColor(c.color(T.color.ink3))
            setText(value)
            isSingleLine = true
            inputType = type
            contentDescription = label
            setBackground(rounded(c.color(T.color.surface2), c.dp(T.radius.chip).toFloat()))
            val p = c.dp(T.space.m)
            setPadding(p, c.dp(T.space.s), p, c.dp(T.space.s))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) { onChange(s?.toString() ?: "") }
            })
        }
    private fun draftBase(): String =
        editBaseUrl.trim().trimEnd('/').ifEmpty { AgentPrefs.preset(editProto) }
    private fun draftKey(ap: AgentPrefs): String {
        if (editKey.isNotBlank()) return editKey.trim()
        if (editClear) return ""
        return ap.profiles().firstOrNull { it.id == editId }?.key ?: ""
    }
    private fun ctxLabel(ctx: Int): String = if (ctx >= 1000) "${ctx / 1000}K" else "$ctx"

    private fun buildModelContent(): View {
        val ap = agentPrefs
        val list = ap.profiles()
        val activeId = ap.activeProfile().id
        val cur = list.firstOrNull { it.id == editId } ?: ap.activeProfile()
        val root = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        for (p in list) {
            val row = LinearLayout(c).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                minimumHeight = c.dp(T.size.touch)
                contentDescription = "选择配置 ${p.name}"
                isClickable = true
                setOnClickListener {
                    if (p.id != editId) {
                        cancelModelOpSilently(); modelGen++; modelStatus = ""
                        loadDraft(ap, p)
                        refreshModelSheet()
                    }
                }
            }
            row.addView(tv(p.name, T.font.body, T.color.ink), LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            row.addView(tv(AgentPrefs.protoName(p.proto), T.font.caption, T.color.ink3))
            if (p.id == activeId) row.addView(chip("当前", T.color.accent, T.color.onAccent),
                LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginStart = c.dp(T.space.s) })
            root.addView(row)
        }
        root.addView(tv("新增配置", T.font.body, T.color.accent).apply {
            minimumHeight = c.dp(T.size.touch); gravity = Gravity.CENTER_VERTICAL; isClickable = true
            contentDescription = "新增配置"
            setOnClickListener {
                cancelModelOpSilently(); modelGen++; modelStatus = ""
                loadDraft(ap, ap.addProfile())
                refreshModelSheet()
            }
        })
        root.addView(editField("配置名称", "名称", editName) { editName = it },
            LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = c.dp(T.space.s) })
        val protos = listOf("chat", "responses", "anthropic")
        root.addView(segmented(listOf("Chat", "Responses", "Anthropic"), protos.indexOf(editProto).coerceAtLeast(0)) { i ->
            val np = protos[i]
            if (np != editProto) {
                val oldPreset = AgentPrefs.preset(editProto)
                val curBase = editBaseUrl.trim().trimEnd('/')
                if (curBase.isEmpty() || curBase == oldPreset) editBaseUrl = AgentPrefs.preset(np)
                editProto = np
                refreshModelSheet()
            }
        }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = c.dp(T.space.s) })
        val baseRow = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        baseRow.addView(editField("baseUrl", AgentPrefs.preset(editProto), editBaseUrl) { editBaseUrl = it },
            LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        baseRow.addView(secondaryButton("恢复默认") { editBaseUrl = AgentPrefs.preset(editProto); refreshModelSheet() },
            LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginStart = c.dp(T.space.s) })
        root.addView(baseRow, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = c.dp(T.space.s) })
        val keyHint = when {
            editClear -> "已清除，保存后生效"
            cur.key.isNotBlank() -> ap.maskKey(cur.key) + "（留空不改）"
            else -> "key"
        }
        val keyRow = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        keyRow.addView(editField("key", keyHint, editKey,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD) { editKey = it },
            LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        keyRow.addView(secondaryButton("清除 key") { editClear = true; editKey = ""; refreshModelSheet() },
            LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginStart = c.dp(T.space.s) })
        root.addView(keyRow, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = c.dp(T.space.s) })
        root.addView(editField("默认模型", "新会话默认使用", editModel) { editModel = it },
            LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = c.dp(T.space.s) })
        root.addView(tv("默认思考强度", T.font.micro, T.color.ink3),
            LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = c.dp(T.space.s) })
        root.addView(
            segmented(
                EffortLevel.ORDER.map { it.label },
                EffortLevel.ORDER.indexOf(EffortLevel.parse(editEffort) ?: EffortLevel.DEFAULT)
            ) { i ->
                editEffort = EffortLevel.ORDER[i].key
                refreshModelSheet()
            },
            LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = c.dp(T.space.xs) }
        )
        val opRow = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL }
        opRow.addView(secondaryButton("拉取模型") { startFetch() },
            LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = c.dp(T.space.s) })
        opRow.addView(secondaryButton("测试模型") { startTest() }, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        root.addView(opRow, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = c.dp(T.space.s) })
        val statRow = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; minimumHeight = c.dp(T.space.xl) }
        if (modelOpBusy) {
            statRow.addView(tv(if (modelOpLabel == "fetch") "拉取中…" else "测试中…", T.font.caption, T.color.ink3),
                LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            statRow.addView(tv("取消", T.font.caption, T.color.accent).apply {
                setPadding(c.dp(T.space.m), c.dp(T.space.xs), c.dp(T.space.xs), c.dp(T.space.xs))
                isClickable = true; contentDescription = "取消模型操作"
                setOnClickListener { cancelModelOp() }
            })
        } else if (modelStatus.isNotEmpty()) {
            statRow.addView(tv(modelStatus, T.font.caption, T.color.ink3), LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }
        root.addView(statRow)
        root.addView(editField("搜索模型", "搜索模型", modelSearch) { modelSearch = it; updateModelResults() },
            LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = c.dp(T.space.xs) })
        val scroll = ModelListScrollView(c)
        val rows = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(rows, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(scroll, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, c.dp(240f)).apply { topMargin = c.dp(T.space.xs) })
        modelRowsHost = rows
        modelCountHint = tv("", T.font.micro, T.color.ink3)
        root.addView(modelCountHint, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        updateModelResults()
        root.addView(editField("ctxWindow", "ctxWindow", editCtx, InputType.TYPE_CLASS_NUMBER) { editCtx = it },
            LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = c.dp(T.space.s) })
        root.addView(tv("高级", T.font.micro, T.color.ink3), LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = c.dp(T.space.l) })
        root.addView(editField("超时（秒）", "超时（秒）10–300", editTimeout, InputType.TYPE_CLASS_NUMBER) { editTimeout = it },
            LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = c.dp(T.space.xs) })
        root.addView(editField("maxTokens", "maxTokens 64–32000", editMaxTokens, InputType.TYPE_CLASS_NUMBER) { editMaxTokens = it },
            LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = c.dp(T.space.xs) })
        root.addView(toggleRow("主动指正", "", editProactive) { editProactive = it }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        root.addView(toggleRow("数据外发告知", "回答与账本数据会发送给你配置的模型服务商", editConsent) { editConsent = it },
            LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        val actions = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, c.dp(T.space.l), 0, 0) }
        actions.addView(primaryButton("保存") { saveModelForm(true) },
            LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = c.dp(T.space.s) })
        actions.addView(secondaryButton("设为当前") { makeActive() },
            LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = c.dp(T.space.s) })
        val del = secondaryButton(if (deleteArmId == editId) "确认删除" else "删除", danger = true) { onDeleteClick() }
        if (list.size <= 1) { del.isEnabled = false; del.isClickable = false; del.alpha = 0.45f }
        actions.addView(del, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        root.addView(actions)
        return root
    }
    private fun updateModelResults() {
        val host = modelRowsHost ?: return
        host.removeAllViews()
        val q = modelSearch.trim().lowercase()
        val filtered = if (q.isEmpty()) cachedModels else cachedModels.filter { it.id.lowercase().contains(q) }
        for (m in filtered.take(100)) {
            val row = LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL; minimumHeight = c.dp(T.size.touch)
                gravity = Gravity.CENTER_VERTICAL; isClickable = true
                contentDescription = "模型 ${m.id}"
                setOnClickListener {
                    editModel = m.id
                    editCtx = AgentModels.ctxWindowForSelection(m.ctx, editCtx.toIntOrNull() ?: 128000).toString()
                    refreshModelSheet()
                }
            }
            val label = m.id + (if (m.ctx > 0) " · " + ctxLabel(m.ctx) else "")
            row.addView(tv(label, T.font.caption, T.color.ink2).apply {
                setPadding(c.dp(T.space.xs), c.dp(T.space.xs), c.dp(T.space.xs), c.dp(T.space.xs))
            })
            host.addView(row, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }
        modelCountHint?.text = if (filtered.size > 100) "共 ${filtered.size} 个，继续输入筛选" else ""
    }
    private fun startFetch() {
        val ap = agentPrefs
        if (ap.profiles().none { it.id == editId }) return
        cancelModelOpSilently()
        val cancel = Cancel()
        modelCancel = cancel; modelOpBusy = true; modelOpLabel = "fetch"; modelStatus = ""
        val gen = ++modelGen
        val id = editId; val proto = editProto; val base = draftBase(); val key = draftKey(ap); val allow = ap.allowLan()
        refreshModelSheet()
        Thread({
            val raw = AgentModels.fetchModels(proto, base, key, allow, cancel)
            main.post {
                if (gen != modelGen || modelSheet == null) return@post
                modelCancel = null; modelOpBusy = false
                try {
                    val o = JSONObject(raw)
                    if (o.optBoolean("ok", false)) {
                        val arr = o.optJSONArray("models") ?: JSONArray()
                        val models = ArrayList<ModelInfo>(); val cache = JSONArray()
                        for (i in 0 until arr.length()) {
                            val m = arr.optJSONObject(i) ?: continue
                            val mid = m.optString("id", "")
                            if (mid.isEmpty()) continue
                            val ctx = m.optInt("ctx", 0)
                            models.add(ModelInfo(mid, ctx)); cache.put(JSONObject().put("id", mid).put("ctx", ctx))
                        }
                        cachedModels = models; cachedTruncated = o.optBoolean("truncated", false)
                        ap.putModelsCache(id, JSONObject().put("at", System.currentTimeMillis())
                            .put("models", cache).put("truncated", cachedTruncated).toString())
                        modelStatus = "共 ${models.size} 个模型" + if (cachedTruncated) "（已截断）" else ""
                    } else {
                        modelStatus = "拉取失败 · " + AgentModels.kindLabel(o.optString("kind", ""), o.optInt("status", 0)) +
                            " · " + o.optString("message", "")
                    }
                } catch (_: Throwable) { modelStatus = "拉取失败 · 解析失败" }
                refreshModelSheet()
            }
        }, "lilcount-model-fetch").apply { isDaemon = true }.start()
    }
    private fun startTest() {
        val ap = agentPrefs
        if (ap.profiles().none { it.id == editId }) return
        cancelModelOpSilently()
        val cancel = Cancel()
        modelCancel = cancel; modelOpBusy = true; modelOpLabel = "test"; modelStatus = ""
        val gen = ++modelGen
        val proto = editProto; val base = draftBase(); val key = draftKey(ap); val model = editModel.trim(); val allow = ap.allowLan()
        refreshModelSheet()
        Thread({
            val raw = AgentModels.testModel(proto, base, key, model, allow, 20_000, cancel)
            main.post {
                if (gen != modelGen || modelSheet == null) return@post
                modelCancel = null; modelOpBusy = false
                try {
                    val o = JSONObject(raw)
                    if (o.optBoolean("ok", false)) {
                        modelStatus = "测试成功 · ${o.optInt("ms", 0)}ms · " + o.optString("text", "").take(60)
                        ap.flag("agent.keyInvalid", false)
                    } else {
                        val st = o.optInt("status", 0); val kind = o.optString("kind", "")
                        modelStatus = "测试失败 · " + AgentModels.kindLabel(kind, st) + " · " + o.optString("message", "").take(200)
                        if (st == 401 || st == 403 || kind == "auth" || kind == "forbidden") ap.flag("agent.keyInvalid", true)
                    }
                } catch (_: Throwable) { modelStatus = "测试失败 · 解析失败" }
                refreshModelSheet()
            }
        }, "lilcount-model-test").apply { isDaemon = true }.start()
    }
    private fun saveModelForm(close: Boolean): Boolean {
        val ap = agentPrefs
        val cur = ap.profiles().firstOrNull { it.id == editId } ?: return false
        val proto = if (AgentPrefs.isId(editProto)) editProto else cur.proto
        val base = editBaseUrl.trim().trimEnd('/').ifEmpty { AgentPrefs.preset(proto) }
        val timeoutMs = (editTimeout.toIntOrNull() ?: 60).coerceIn(10, 300) * 1000
        val maxTok = (editMaxTokens.toIntOrNull() ?: 2048).coerceIn(64, 32000)
        val ctx = (editCtx.toIntOrNull() ?: 128000).coerceIn(2000, 2000000)
        val keyIn = editKey.trim()
        val p = AgentProfile(editId, editName.trim().ifEmpty { cur.name }, proto, base, keyIn, editModel.trim(), ctx, editEffort)
        if (!ap.saveProfile(p)) { toast("保存失败"); return false }
        if (editClear) ap.clearProfileKey(editId)
        writePrefs(JSONObject().put("agent.timeoutMs", timeoutMs).put("agent.maxTokens", maxTok)
            .put("agent.proactive", editProactive).put("agent.consent", editConsent))
        if (ap.activeProfile().id == editId) ap.setActive(editId)
        if (editClear || keyIn.isNotEmpty()) ap.flag("agent.keyInvalid", false)
        if (close) { toast("已保存"); modelSheet?.dismiss() }
        return true
    }
    private fun makeActive() {
        if (!saveModelForm(false)) return
        val ap = agentPrefs
        if (!ap.setActive(editId)) { toast("切换失败"); return }
        editClear = false; editKey = ""
        toast("已切换")
        refreshModelSheet()
        load()
    }
    private fun onDeleteClick() {
        if (deleteArmId != editId) { deleteArmId = editId; refreshModelSheet(); return }
        val ap = agentPrefs
        if (!ap.deleteProfile(editId)) { toast("至少保留 1 个配置"); return }
        cancelModelOpSilently(); modelGen++; modelStatus = ""
        val rest = ap.profiles()
        if (rest.isNotEmpty()) loadDraft(ap, rest.first())
        refreshModelSheet()
        load()
    }
    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        modelGen++; cancelModelOpSilently()
    }
    override fun onBackFromSheet(): Boolean {
        val ms = modelSheet
        if (ms != null && ms.isOpen) { ms.dismiss(); return true }
        val s = sheet
        if (s != null && s.isOpen) {
            clearRunnable?.let { main.removeCallbacks(it) }
            clearRunnable = null
            s.dismiss()
            return true
        }
        return false
    }
    companion object { const val REQ_EXPORT = 4401 }
}

internal data class ModelScrollThumb(val top: Float, val height: Float)
internal fun modelListThumb(
    viewportPx: Int, contentPx: Int, scrollPx: Int, trackPx: Float, minThumbPx: Float
): ModelScrollThumb? {
    if (viewportPx <= 0 || contentPx <= viewportPx || trackPx <= 0f) return null
    val range = contentPx - viewportPx
    val y = scrollPx.coerceIn(0, range)
    val h = (trackPx * viewportPx / contentPx).coerceIn(minOf(minThumbPx, trackPx), trackPx)
    val top = (trackPx - h) * y / range
    return ModelScrollThumb(top, h)
}
internal class ModelListScrollView(context: Context) : ScrollView(context), SheetIsolatedScroll {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        overScrollMode = View.OVER_SCROLL_NEVER
        isVerticalScrollBarEnabled = false
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) parent?.requestDisallowInterceptTouchEvent(true)
        return super.dispatchTouchEvent(ev)
    }

    override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
        super.onScrollChanged(l, t, oldl, oldt)
        invalidate()
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        canvas.save()
        canvas.translate(scrollX.toFloat(), scrollY.toFloat())
        drawScrollbar(canvas)
        canvas.restore()
    }

    internal fun drawScrollbar(canvas: Canvas) {
        val content = getChildAt(0) ?: return
        val viewport = height - paddingTop - paddingBottom
        val inset = context.dp(T.space.xs)
        val barW = context.dp(T.size.meter)
        val trackTop = paddingTop + inset
        val trackPx = viewport - 2 * inset
        val thumb = modelListThumb(viewport, content.height, scrollY, trackPx.toFloat(), context.dp(T.space.xl).toFloat()) ?: return
        val left = (width - paddingRight - inset - barW).toFloat()
        val r = barW / 2f
        paint.color = context.color(T.color.sep)
        canvas.drawRoundRect(left, trackTop.toFloat(), left + barW, (trackTop + trackPx).toFloat(), r, r, paint)
        paint.color = context.color(T.color.ink2)
        canvas.drawRoundRect(left, trackTop + thumb.top, left + barW, trackTop + thumb.top + thumb.height, r, r, paint)
    }
}
