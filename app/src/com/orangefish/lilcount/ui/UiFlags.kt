package com.orangefish.lilcount.ui

import android.content.Context
import android.content.SharedPreferences

/** 一页一开关，本地持久化，默认全开；开 = 原生页，关 = 旧 WebView。
 *  0.41.0 发布修正：原生页为默认界面（此前默认全关导致发版仍是旧 WebView）。 */
object UiFlags {
    private const val PREFS = "lilcount.ui"

    private fun prefs(ctx: Context): SharedPreferences =
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @JvmStatic
    fun ledger(ctx: Context): Boolean = prefs(ctx).getBoolean("flag.ledger", true)
    @JvmStatic
    fun agent(ctx: Context): Boolean = prefs(ctx).getBoolean("flag.agent", true)
    @JvmStatic
    fun sidebar(ctx: Context): Boolean = prefs(ctx).getBoolean("flag.sidebar", true)
    @JvmStatic
    fun reader(ctx: Context): Boolean = prefs(ctx).getBoolean("flag.reader", true)
    @JvmStatic
    fun share(ctx: Context): Boolean = prefs(ctx).getBoolean("flag.share", true)

    /** 供本地验证 / 后续设置页写开关使用（不改默认值）。 */
    @JvmStatic
    fun set(ctx: Context, name: String, enabled: Boolean) {
        if (name != "flag.ledger" && name != "flag.agent" && name != "flag.sidebar" &&
            name != "flag.reader" && name != "flag.share") return
        prefs(ctx).edit().putBoolean(name, enabled).apply()
    }
}
