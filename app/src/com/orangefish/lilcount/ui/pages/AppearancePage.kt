package com.orangefish.lilcount.ui.pages
import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.view.Gravity
import android.widget.LinearLayout
import com.orangefish.lilcount.MainActivity
import com.orangefish.lilcount.ui.T
import com.orangefish.lilcount.ui.color
import com.orangefish.lilcount.ui.dp
import com.orangefish.lilcount.ui.rounded
import com.orangefish.lilcount.ui.schemeNightMode
import org.json.JSONObject
/** 外观页（sidebar §8）：只管主题，实时预览，不重启 Activity。 */
class AppearancePage(context: Context, deps: SidebarDeps) : SidebarPage(context, deps, "外观") {
    private var scheme = "auto"
    override fun load() {
        val snap = snapshot()
        if (snap == null) {
            showError("外观设置读不出来") { load() }
            return
        }
        scheme = pref(snap, "scheme", "auto")
        content.removeAllViews()
        showContent()
        content.addView(segmented(listOf("跟随系统", "浅色", "深色"),
            when (scheme) {
                "light" -> 1
                "dark" -> 2
                else -> 0
            }) { i ->
            scheme = when (i) {
                1 -> "light"
                2 -> "dark"
                else -> "auto"
            }
            // M5：先落盘再切主题；UiMode 变化由 MainActivity.onConfigurationChanged 触发 recreate，
            // 既有原生 View / 系统栏重建后取新 token，tab 与侧边栏页面栈经 onSaveInstanceState 保留。
            if (!writePrefs(JSONObject().put("scheme", scheme))) {
                toast("设置写不进去")
                return@segmented
            }
            c.getSharedPreferences("lilcount.ui", Context.MODE_PRIVATE).edit().putString("scheme", scheme).apply()
            val cfg = c.resources.configuration
            val curMode = cfg.uiMode and Configuration.UI_MODE_NIGHT_MASK
            val target = schemeNightMode(scheme, cfg.uiMode) and Configuration.UI_MODE_NIGHT_MASK
            applyScheme(scheme)
            if (Build.VERSION.SDK_INT < 31 || curMode == target) MainActivity.recreateForScheme()
            load()
        }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addCard {
            addView(tv("预览", T.font.micro, T.color.ink3))
            val preview = LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                setBackground(rounded(c.color(T.color.surface), c.dp(T.radius.card).toFloat()))
                val p = c.dp(T.space.l)
                setPadding(p, p, p, p)
            }
            preview.addView(tv("今天花了", T.font.caption, T.color.ink3))
            preview.addView(amount("¥128.00", T.font.num, T.color.ink))
            preview.addView(tv("主按钮", T.font.caption, T.color.onAccent).apply {
                gravity = Gravity.CENTER
                minimumHeight = c.dp(T.size.touch)
                setBackground(rounded(c.color(T.color.accent), c.dp(T.radius.pill).toFloat()))
            }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
                .apply { topMargin = c.dp(T.space.m) })
            addView(preview, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
                .apply { topMargin = c.dp(T.space.s) })
        }
        content.addView(tv("字体大小只在阅读器内生效", T.font.caption, T.color.ink3),
            LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
                .apply { topMargin = c.dp(T.space.m) })
    }
    private fun applyScheme(value: String) {
        if (Build.VERSION.SDK_INT < 31) return
        val manager = c.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager ?: return
        try {
            manager.setApplicationNightMode(when (value) {
                "light" -> UiModeManager.MODE_NIGHT_NO
                "dark" -> UiModeManager.MODE_NIGHT_YES
                else -> UiModeManager.MODE_NIGHT_AUTO
            })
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
