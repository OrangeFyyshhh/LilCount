package com.orangefish.lilcount.ui.pages
import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.util.Log
import android.view.Gravity
import android.widget.LinearLayout
import com.orangefish.lilcount.MainActivity
import com.orangefish.lilcount.ui.DEFAULT_THEME
import com.orangefish.lilcount.ui.T
import com.orangefish.lilcount.ui.THEME_AMBER
import com.orangefish.lilcount.ui.THEME_BLUE
import com.orangefish.lilcount.ui.color
import com.orangefish.lilcount.ui.dp
import com.orangefish.lilcount.ui.hairline
import com.orangefish.lilcount.ui.migrateTheme
import com.orangefish.lilcount.ui.rounded
import com.orangefish.lilcount.ui.themeNightMode
import org.json.JSONObject
/** 外观页（sidebar §8）：电子蓝/黑 · 琥珀橘/黑 双主题，切换即时重建且重启保持。 */
class AppearancePage(context: Context, deps: SidebarDeps) : SidebarPage(context, deps, "外观") {
    private var theme = DEFAULT_THEME
    override fun load() {
        val snap = snapshot()
        if (snap == null) {
            showError("外观设置读不出来") { load() }
            return
        }
        val raw = pref(snap, "scheme", DEFAULT_THEME)
        val ui = c.getSharedPreferences("lilcount.ui", Context.MODE_PRIVATE)
        theme = migrateTheme(raw) { value ->
            val ok = writePrefs(JSONObject().put("scheme", value))
            try {
                ui.edit().putString("scheme", value).apply()
            } catch (t: Throwable) {
                Log.w("LilCount", "scheme write failed", t)
            }
            if (!ok) Log.w("LilCount", "appearance prefs write failed")
        }
        content.removeAllViews()
        showContent()
        content.addView(tv("${T.deco.comment}THEME", T.font.tiny, T.color.accent).apply {
            letterSpacing = T.track.section
        }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = c.dp(T.space.l); bottomMargin = c.dp(T.space.s)
        })
        content.addView(segmented(listOf("电子蓝 / 黑", "琥珀橘 / 黑"),
            if (theme == THEME_AMBER) 1 else 0) { i ->
            val next = if (i == 1) THEME_AMBER else THEME_BLUE
            // 先落盘再切主题；UiMode 变化由 MainActivity.onConfigurationChanged 触发 recreate。
            if (!writePrefs(JSONObject().put("scheme", next))) {
                toast("设置写不进去")
                return@segmented
            }
            c.getSharedPreferences("lilcount.ui", Context.MODE_PRIVATE).edit().putString("scheme", next).apply()
            theme = next
            val cfg = c.resources.configuration
            val curMode = cfg.uiMode and Configuration.UI_MODE_NIGHT_MASK
            val target = themeNightMode(next, cfg.uiMode) and Configuration.UI_MODE_NIGHT_MASK
            applyScheme(next)
            if (Build.VERSION.SDK_INT < 31 || curMode == target) MainActivity.recreateForScheme()
            load()
        }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addCard {
            addView(tv("${T.deco.tag}预览", T.font.tiny, T.color.accent).apply { letterSpacing = T.track.section })
            val preview = LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                setBackground(rounded(c.color(T.color.surface), c.dp(T.radius.card).toFloat(), false,
                    c.hairline(), c.color(T.color.sep)))
                val p = c.dp(T.space.l)
                setPadding(p, p, p, p)
            }
            preview.addView(tv("今天花了", T.font.caption, T.color.ink3))
            preview.addView(amount("¥128.00", T.font.num, T.color.ink))
            preview.addView(tv("主按钮", T.font.button, T.color.onAccent).apply {
                gravity = Gravity.CENTER
                minimumHeight = c.dp(T.size.touch)
                setBackground(rounded(c.color(T.color.accent), c.dp(T.radius.chip).toFloat()))
            }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
                .apply { topMargin = c.dp(T.space.m) })
            addView(preview, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
                .apply { topMargin = c.dp(T.space.s) })
        }
        content.addView(tv("主题立即生效，重启保持", T.font.caption, T.color.ink3),
            LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
                .apply { topMargin = c.dp(T.space.m) })
        content.addView(tv("字体大小只在阅读器内生效", T.font.caption, T.color.ink3),
            LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
                .apply { topMargin = c.dp(T.space.s) })
    }
    private fun applyScheme(value: String) {
        if (Build.VERSION.SDK_INT < 31) return
        val manager = c.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager ?: return
        try {
            manager.setApplicationNightMode(if (value == THEME_AMBER) UiModeManager.MODE_NIGHT_YES else UiModeManager.MODE_NIGHT_NO)
        } catch (_: Throwable) {
            toast("下次启动生效")
        }
    }
    private fun pref(snap: JSONObject, key: String, def: String): String {
        val prefs = snap.optJSONObject("prefs") ?: return def
        return when (val v = prefs.opt(key)) {
            is String -> v
            null, JSONObject.NULL -> def
            else -> v.toString()
        }
    }
}
