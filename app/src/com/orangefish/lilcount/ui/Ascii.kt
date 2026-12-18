package com.orangefish.lilcount.ui

import kotlin.math.roundToInt

fun asciiBar(fraction: Float, cells: Int = T.deco.progressCells): String {
    val n = cells.coerceAtLeast(0)
    if (n == 0) return ""
    val f = if (fraction.isNaN()) 0f else fraction.coerceIn(0f, 1f)
    val full = (f * n).roundToInt().coerceIn(0, n)
    return T.deco.barFull.repeat(full) + T.deco.barEmpty.repeat(n - full)
}
