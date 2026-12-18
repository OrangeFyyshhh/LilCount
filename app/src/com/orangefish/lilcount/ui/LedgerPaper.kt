package com.orangefish.lilcount.ui

import android.content.Context
import android.graphics.Typeface

/**
 * 过渡兼容层：只把 T.color 映射为 TabBar 仍在用的 Palette 字段，不存任何硬编码色值。
 * 新代码禁止引用 LedgerPaper（D2 落地后删除）。
 */
object LedgerPaper {
    data class Palette(
        val bg: Int, val elev2: Int, val elev3: Int,
        val label: Int, val label2: Int, val label3: Int,
        val sep: Int, val hairline: Int,
        val green: Int, val teal: Int, val pink: Int, val orange: Int, val purple: Int,
        val c1: Int, val c2: Int, val c3: Int, val c4: Int, val c5: Int,
        val scrim: Int
    )

    fun of(c: Context): Palette = Palette(
        bg = c.color(T.color.bg), elev2 = c.color(T.color.surface2), elev3 = c.color(T.color.surface3),
        label = c.color(T.color.ink), label2 = c.color(T.color.ink2), label3 = c.color(T.color.ink3),
        sep = c.color(T.color.sep), hairline = c.color(T.color.sep),
        green = c.color(T.color.income), teal = c.color(T.color.save), pink = c.color(T.color.danger),
        orange = c.color(T.color.warn), purple = c.color(T.color.accent2),
        c1 = c.color(T.color.cat1), c2 = c.color(T.color.cat2), c3 = c.color(T.color.cat3),
        c4 = c.color(T.color.cat4), c5 = c.color(T.color.cat5),
        scrim = c.color(T.color.scrim)
    )

    fun serif(bold: Boolean = false): Typeface =
        Typeface.create(T.font.family, if (bold) Typeface.BOLD else Typeface.NORMAL)

    fun catColor(p: Palette, name: String): Int =
        slotColor(p, Categories.all.firstOrNull { it.name == name }?.slot ?: 5)

    fun slotColor(p: Palette, slot: Int): Int = when (slot) {
        0 -> p.c1
        1 -> p.c2
        2 -> p.c3
        3 -> p.c4
        4 -> p.c5
        else -> p.label3
    }
}

/** 分类 slot → T.color 资源（0..4 → cat1..cat5，其余 ink3）；纯函数便于单测。 */
fun catSlotColorRes(slot: Int): Int = when (slot) {
    0 -> T.color.cat1
    1 -> T.color.cat2
    2 -> T.color.cat3
    3 -> T.color.cat4
    4 -> T.color.cat5
    else -> T.color.ink3
}
