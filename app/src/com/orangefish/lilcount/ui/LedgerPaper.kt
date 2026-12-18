package com.orangefish.lilcount.ui

import android.content.Context
import android.graphics.Typeface

/**
 * 账本页私有纸面 token（0.40 素纸 / 墨夜）。只在账本页内部引用，不改公共 T.kt / tokens.xml。
 * 值对照 `app/assets/index.html` :root 与 html[data-scheme="dark"]。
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

    private val LIGHT = Palette(
        bg = 0xFFF7F4EE.toInt(), elev2 = 0xFFEFEBE3.toInt(), elev3 = 0xFFE6E1D6.toInt(),
        label = 0xFF1C1B18.toInt(), label2 = 0xFF5C574E.toInt(), label3 = 0xFF9A9488.toInt(),
        sep = 0x241C1B18, hairline = 0x141C1B18,
        green = 0xFF2F5D50.toInt(), teal = 0xFF3A5B7D.toInt(), pink = 0xFFA8492F.toInt(),
        orange = 0xFFA1741F.toInt(), purple = 0xFF6A4F70.toInt(),
        c1 = 0xFFA8492F.toInt(), c2 = 0xFF2F5D50.toInt(), c3 = 0xFF3A5B7D.toInt(),
        c4 = 0xFFA1741F.toInt(), c5 = 0xFF6A4F70.toInt(),
        scrim = 0x5C1C1B18
    )

    private val DARK = Palette(
        bg = 0xFF15140F.toInt(), elev2 = 0xFF1E1C16.toInt(), elev3 = 0xFF26231B.toInt(),
        label = 0xFFF2EDE1.toInt(), label2 = 0xFFBDB6A6.toInt(), label3 = 0xFF847D6F.toInt(),
        sep = 0x26F2EDE1, hairline = 0x14F2EDE1,
        green = 0xFF7FB59C.toInt(), teal = 0xFF7C9FC4.toInt(), pink = 0xFFC8714F.toInt(),
        orange = 0xFFC79A45.toInt(), purple = 0xFF9C82A6.toInt(),
        c1 = 0xFFC8714F.toInt(), c2 = 0xFF6FA890.toInt(), c3 = 0xFF7C9FC4.toInt(),
        c4 = 0xFFC39A45.toInt(), c5 = 0xFF9C82A6.toInt(),
        scrim = 0x5C1C1B18
    )

    fun of(c: Context): Palette = if (c.isNight()) DARK else LIGHT

    /** 0.40 `.num` / 标题数字：宋体（serif）。 */
    fun serif(bold: Boolean = false): Typeface =
        Typeface.create("serif", if (bold) Typeface.BOLD else Typeface.NORMAL)

    /** 0.40 `catColor(name)` 唯一映射：餐饮 c1 / 日用 c2 / 交通 c3 / 房租 c4 / 其他 c5，其余 label3。 */
    fun catColor(p: Palette, name: String): Int = when (name) {
        "餐饮" -> p.c1
        "日用" -> p.c2
        "交通" -> p.c3
        "房租" -> p.c4
        "其他" -> p.c5
        else -> p.label3
    }

    /** 兜底：按 Categories.slot 映射到 c1..c5（other / 超出落 label3）。 */
    fun slotColor(p: Palette, slot: Int): Int = when (slot) {
        0 -> p.c1
        1 -> p.c2
        2 -> p.c3
        3 -> p.c4
        4 -> p.c5
        else -> p.label3
    }
}
