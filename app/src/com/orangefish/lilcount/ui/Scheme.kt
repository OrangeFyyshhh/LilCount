package com.orangefish.lilcount.ui

import android.content.res.Configuration

const val THEME_INK = "ink"
const val THEME_PAPER = "paper"
const val DEFAULT_THEME = THEME_INK

/** 旧值 blue/amber/light/dark/auto/空/未知一律归一化为 ink；只有 paper 保持 paper。 */
fun normalizeTheme(raw: String?): String = if (raw == THEME_PAPER) THEME_PAPER else THEME_INK

/** 两套主题固定 night 位：ink → NO，paper → YES；保留其它 uiMode 位。 */
fun themeNightMode(theme: String, baseUiMode: Int): Int {
    val cleared = baseUiMode and Configuration.UI_MODE_NIGHT_MASK.inv()
    return cleared or if (normalizeTheme(theme) == THEME_PAPER) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
}

/** 归一化并在值变化时写回一次；第二次调用 raw == theme 不再写（幂等）。 */
fun migrateTheme(raw: String?, write: (String) -> Unit): String {
    val theme = normalizeTheme(raw)
    if (raw != theme) write(theme)
    return theme
}
