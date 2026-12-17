package com.orangefish.lilcount.ui

import android.content.Context
import android.content.SharedPreferences

/** 一页一开关，本地持久化，默认全关；开 = 原生页，关 = 旧 WebView。 */
object UiFlags {
    private const val PREFS = "lilcount.ui"

    private fun prefs(ctx: Context): SharedPreferences =
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @JvmStatic
    fun ledger(ctx: Context): Boolean = prefs(ctx).getBoolean("flag.ledger", false)
    @JvmStatic
    fun agent(ctx: Context): Boolean = prefs(ctx).getBoolean("flag.agent", false)
    @JvmStatic
    fun sidebar(ctx: Context): Boolean = prefs(ctx).getBoolean("flag.sidebar", false)
    @JvmStatic
    fun reader(ctx: Context): Boolean = prefs(ctx).getBoolean("flag.reader", false)
    @JvmStatic
    fun share(ctx: Context): Boolean = prefs(ctx).getBoolean("flag.share", false)

    /** 供本地验证 / 后续设置页写开关使用（不改默认值）。 */
    @JvmStatic
    fun set(ctx: Context, name: String, enabled: Boolean) {
        if (name != "flag.ledger" && name != "flag.agent" && name != "flag.sidebar" &&
            name != "flag.reader" && name != "flag.share") return
        prefs(ctx).edit().putBoolean(name, enabled).apply()
    }
}
