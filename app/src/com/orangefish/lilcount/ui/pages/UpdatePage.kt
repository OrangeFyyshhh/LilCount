package com.orangefish.lilcount.ui.pages
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.widget.LinearLayout
import com.orangefish.lilcount.ColdStartUpdate
import com.orangefish.lilcount.ui.T
import com.orangefish.lilcount.ui.color
import com.orangefish.lilcount.ui.dp
import com.orangefish.lilcount.ui.rounded
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
/** 更新页（sidebar §9）：只换呈现，状态机语义沿用 UpdateManager。 */
class UpdatePage(context: Context, deps: SidebarDeps) : SidebarPage(context, deps, "更新") {
    private val main = Handler(Looper.getMainLooper())
    private var info: JSONObject? = null
    private var phase = "idle"
    private var error = ""
    private var checkedAt = 0L
    private var done = 0L
    private var total = 0L
    private var ignoredHit = false
    private var checkGen = 0
    private var polling: Runnable? = null
    override fun load() {
        render()
        syncNativeState()
        if (phase == "ready" && !canInstallNow()) { phase = "need_permission"; render() }
        if (phase != "downloading" && phase != "verifying" && phase != "ready") {
            val h = ColdStartUpdate.readPrefObject(deps.store, ColdStartUpdate.PREF_HINT)
            if (h != null) { seedAvailable(h.optString("json", "")); writePrefs(JSONObject().put("updateHint", JSONObject.NULL)) }
        }
    }
    fun seedAvailable(raw: String): Boolean {
        if (phase == "downloading" || phase == "verifying" || phase == "ready") return false
        val o = ColdStartUpdate.parse(raw) ?: return false
        val code = o.optInt("versionCode", 0)
        if (code <= deps.versionCode) return false
        val ig = snapshot()?.optJSONObject("prefs")?.optJSONObject("updateIgnored")
        if (ig != null && ig.optInt("code", 0) == code && code > 0) return false
        info = o; error = ""; ignoredHit = false; phase = "available"; render()
        return true
    }
    fun onPageResume() {
        if (!isAttachedToWindow) return
        applyInstallPermission(canInstallNow(), try { deps.updateState() } catch (_: Throwable) { "" })
    }
    private fun canInstallNow(): Boolean = try { android.os.Build.VERSION.SDK_INT < 26 || context.packageManager.canRequestPackageInstalls() } catch (_: Throwable) { false }
    fun applyInstallPermission(canInstall: Boolean, nativeStateRaw: String) {
        val st = try { JSONObject(nativeStateRaw).optString("state", "idle") } catch (_: Throwable) { "idle" }
        if (st == "downloading" || st == "verifying") { syncNativeState(); return }
        if (st != "ready") return
        val target = if (canInstall) "ready" else "need_permission"
        if (phase != target) { phase = target; error = ""; render() }
    }
    private fun render() {
        content.removeAllViews()
        showContent()
        addCard {
            addView(tv("当前版本", T.font.caption, T.color.ink3))
            addView(tv("v${deps.versionName} (${deps.versionCode})", T.font.title, T.color.ink))
        }
        val inf = info
        if (inf != null && (phase == "available" || phase == "downloading" || phase == "verifying" || phase == "ready" || phase == "need_permission")) {
            addCard {
                addView(tv("有新版本 v" + inf.optString("versionName", ""), T.font.body, T.color.ink))
                val notes = inf.optJSONArray("notes")
                if (notes != null && notes.length() > 0) {
                    for (i in 0 until notes.length()) {
                        addView(tv("· " + notes.optString(i, ""), T.font.caption, T.color.ink2))
                    }
                } else {
                    addView(tv(inf.optString("notes", "这次更新没有写说明"), T.font.caption, T.color.ink2))
                }
                addView(tv(
                    "包大小 " + sizeLabel(inf.optLong("size", 0L)) +
                        " · SHA " + inf.optString("sha256", "").take(8),
                    T.font.micro, T.color.ink3
                ), LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
                    .apply { topMargin = c.dp(T.space.s) })
                if (phase == "available") {
                    addView(tv(if (ignoredHit) "恢复提醒" else "忽略这个版本", T.font.caption, T.color.ink3).apply {
                        setPadding(0, c.dp(T.space.m), 0, 0)
                        contentDescription = if (ignoredHit) "恢复提醒" else "忽略这个版本"
                        setOnClickListener {
                            if (ignoredHit) {
                                if (writePrefs(JSONObject().put("updateIgnored", JSONObject.NULL))) {
                                    deps.onUpdateIgnored(null)
                                    toast("已恢复提醒")
                                    ignoredHit = false
                                    render()
                                } else toast("写不进去")
                            } else {
                                val rec = JSONObject().put("code", inf.optInt("versionCode", 0))
                                    .put("name", inf.optString("versionName", ""))
                                if (writePrefs(JSONObject().put("updateIgnored", rec))) {
                                    deps.onUpdateIgnored(rec.toString())
                                    toast("已忽略")
                                    phase = "latest"
                                    render()
                                } else {
                                    toast("写不进去")
                                }
                            }
                        }
                    })
                }
            }
        }
        if (phase == "downloading" || phase == "verifying") {
            addCard {
                val pct = if (total > 0) (done * 100 / total).toInt() else 0
                addView(tv(if (phase == "verifying") "正在校验" else "下载中 $pct%", T.font.body, T.color.ink))
                addView(bar(if (total > 0) done.toFloat() / total else 0f, T.color.accent),
                    LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, c.dp(T.space.s))
                        .apply { topMargin = c.dp(T.space.s) })
                addView(tv(sizeLabel(done) + " / " + sizeLabel(total), T.font.caption, T.color.ink3))
            }
        }
        if (error.isNotBlank() && phase == "failed") {
            content.addView(tv(error, T.font.caption, T.color.danger).apply {
                setBackground(rounded(c.color(T.color.surface3), c.dp(T.radius.chip).toFloat()))
                val p = c.dp(T.space.m)
                setPadding(p, c.dp(T.space.s), p, c.dp(T.space.s))
            }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = c.dp(T.space.m) })
        }
        if (phase == "latest") {
            content.addView(tv("已是最新版本" + if (checkedAt > 0) " · " + timeLabel(checkedAt) else "",
                T.font.caption, T.color.ink3), LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = c.dp(T.space.m) })
        }
        val label = when (phase) {
            "checking" -> "取消"
            "available" -> "下载"
            "downloading" -> "取消下载"
            "verifying" -> "正在校验"
            "ready" -> "安装"
            "need_permission" -> "去设置"
            "failed" -> "重试"
            else -> "检查更新"
        }
        val enabled = phase != "verifying"
        val btn = primaryButton(label) { onClickMain() }
        btn.isEnabled = enabled
        btn.alpha = if (enabled) 1f else 0.5f
        content.addView(btn, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }
    private fun onClickMain() {
        when (phase) {
            "checking" -> {
                checkGen++
                phase = "idle"
                render()
            }
            "available" -> download()
            "downloading" -> {
                deps.updateCancel()
                stopPoll()
                phase = "available"
                render()
            }
            "ready" -> install()
            "need_permission" -> {
                val r = deps.updatePermission()
                if (r.startsWith("__ERR__")) {
                    error = "打不开设置"
                    phase = "failed"
                    render()
                }
            }
            else -> check()
        }
    }
    private fun check() {
        phase = "checking"
        error = ""
        val gen = ++checkGen
        render()
        Thread({
            val raw = deps.updateCheck()
            main.post {
                if (gen != checkGen) return@post
                checkedAt = System.currentTimeMillis()
                if (raw.startsWith("__ERR__")) {
                    error = "连不上更新服务器"
                    phase = "failed"
                    render()
                    return@post
                }
                val o = try {
                    JSONObject(raw)
                } catch (_: Throwable) {
                    null
                }
                val code = o?.optInt("versionCode", 0) ?: 0
                val name = o?.optString("versionName", "") ?: ""
                val oss = o?.optJSONObject("oss")?.optString("url", "") ?: ""
                val git = o?.optJSONObject("github")?.optString("url", "") ?: ""
                val sha = o?.optString("sha256", "") ?: ""
                if (o == null || code <= 0 || name.isBlank() || (oss.isBlank() && git.isBlank()) || !sha.matches(Regex("[0-9a-fA-F]{64}"))) {
                    error = "更新信息不完整"
                    phase = "failed"
                    render()
                    return@post
                }
                o.put("url", if (oss.isNotBlank()) oss else git)
                info = o
                val ig = snapshot()?.optJSONObject("prefs")?.optJSONObject("updateIgnored")
                ignoredHit = ig != null && ig.optInt("code", 0) == code && code > deps.versionCode
                phase = if (code > deps.versionCode) "available" else "latest"
                render()
            }
        }, "lilcount-update-check").apply { isDaemon = true }.start()
    }
    private fun download() {
        val inf = info ?: return
        val payload = JSONObject()
            .put("url", inf.optString("url", ""))
            .put("sha256", inf.optString("sha256", ""))
            .put("name", "LilCount-" + inf.optString("versionName", "update") + ".apk")
            .put("size", inf.optLong("size", 0L))
            .put("versionCode", inf.optInt("versionCode", 0))
            .put("versionName", inf.optString("versionName", ""))
        val r = deps.updateDownload(payload.toString())
        if (r.startsWith("__ERR__")) {
            error = "下载没开始：" + r.removePrefix("__ERR__")
            phase = "failed"
            render()
            return
        }
        phase = "downloading"
        startPoll()
        render()
    }
    private fun install() {
        val r = deps.updateInstall()
        when {
            r == "need_permission" -> {
                phase = "need_permission"
                render()
            }
            r.startsWith("__ERR__") -> {
                error = "安装器打不开"
                phase = "failed"
                render()
            }
            else -> toast("已交给系统安装器")
        }
    }
    private fun syncNativeState() {
        val raw = deps.updateState()
        if (raw.isBlank()) return
        val o = try {
            JSONObject(raw)
        } catch (_: Throwable) {
            return
        }
        val st = o.optString("state", "idle")
        if (st == "downloading" || st == "verifying") {
            phase = st
            done = o.optLong("done", 0L)
            total = o.optLong("total", 0L)
            startPoll()
            render()
        } else if (st == "ready") {
            phase = "ready"
            render()
        }
    }
    private fun startPoll() {
        stopPoll()
        val r = object : Runnable {
            override fun run() {
                val o = try {
                    JSONObject(deps.updateState())
                } catch (_: Throwable) {
                    null
                }
                if (o == null) return
                done = o.optLong("done", done)
                total = o.optLong("total", total)
                when (o.optString("state", "")) {
                    "downloading" -> {
                        phase = "downloading"
                        render()
                        main.postDelayed(this, 500)
                    }
                    "verifying" -> {
                        phase = "verifying"
                        render()
                        main.postDelayed(this, 500)
                    }
                    "ready" -> {
                        phase = "ready"
                        render()
                    }
                    "failed" -> {
                        error = o.optString("err", "下载失败")
                        phase = "failed"
                        render()
                    }
                    else -> main.postDelayed(this, 500)
                }
            }
        }
        polling = r
        main.postDelayed(r, 500)
    }
    private fun stopPoll() {
        polling?.let { main.removeCallbacks(it) }
        polling = null
    }
    private fun sizeLabel(bytes: Long): String = when {
        bytes >= 1048576 -> String.format(Locale.US, "%.1f MB", bytes / 1048576.0)
        bytes >= 1024 -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
        else -> "$bytes B"
    }
    private fun timeLabel(ts: Long): String =
        SimpleDateFormat("M月d日 HH:mm", Locale.getDefault()).format(Date(ts))
    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        checkGen++
        stopPoll()
    }
}
