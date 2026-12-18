package com.orangefish.lilcount.ui

import android.content.res.Configuration

const val THEME_BLUE = "blue"
const val THEME_AMBER = "amber"
const val DEFAULT_THEME = THEME_BLUE

/** 旧值 light/dark/auto/空/未知一律归一化为 blue；只有 amber 保持 amber。 */
fun normalizeTheme(raw: String?): String = if (raw == THEME_AMBER) THEME_AMBER else THEME_BLUE

/** 两套主题固定 night 位：blue → NO，amber → YES；保留其它 uiMode 位。 */
fun themeNightMode(theme: String, baseUiMode: Int): Int {
    val cleared = baseUiMode and Configuration.UI_MODE_NIGHT_MASK.inv()
    return cleared or if (normalizeTheme(theme) == THEME_AMBER) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
}

/** 归一化并在值变化时写回一次；第二次调用 raw == theme 不再写（幂等）。 */
fun migrateTheme(raw: String?, write: (String) -> Unit): String {
    val theme = normalizeTheme(raw)
    if (raw != theme) write(theme)
    return theme
}

/** D2 迁移完 mirrorLegacyScheme 前的过渡兼容壳；新代码只用 themeNightMode。 */
@Deprecated("D2 移除 mirrorLegacyScheme 后删除", ReplaceWith("themeNightMode(theme, baseUiMode)"))
fun schemeNightMode(scheme: String, baseUiMode: Int): Int {
    val cleared = baseUiMode and Configuration.UI_MODE_NIGHT_MASK.inv()
    return when (scheme) {
        "light" -> cleared or Configuration.UI_MODE_NIGHT_NO
        "dark" -> cleared or Configuration.UI_MODE_NIGHT_YES
        else -> baseUiMode
    }
}
