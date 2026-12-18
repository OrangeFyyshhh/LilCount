package com.orangefish.lilcount.ui

import android.content.res.Configuration

/** 已存 scheme → 夜间模式位（light/dark 清掩码后置对应值；auto/其它原样）。 */
fun schemeNightMode(scheme: String, baseUiMode: Int): Int {
    val cleared = baseUiMode and Configuration.UI_MODE_NIGHT_MASK.inv()
    return when (scheme) {
        "light" -> cleared or Configuration.UI_MODE_NIGHT_NO
        "dark" -> cleared or Configuration.UI_MODE_NIGHT_YES
        else -> baseUiMode
    }
}
