package com.orangefish.lilcount

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import com.orangefish.lilcount.ui.DEFAULT_THEME
import com.orangefish.lilcount.ui.THEME_INK
import com.orangefish.lilcount.ui.THEME_PAPER
import com.orangefish.lilcount.ui.normalizeTheme
import com.orangefish.lilcount.ui.themeNightMode
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** 黑白单色双主题（spec §5.1 / §5.4 / §7）：灰阶、token 值、归一化、night 位与对比度。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BwThemeTest {

    private val ink = mapOf(
        R.color.t_bg to 0xFF050505.toInt(), R.color.t_surface to 0xFF0C0C0C.toInt(),
        R.color.t_surface2 to 0xFF141414.toInt(), R.color.t_surface3 to 0xFF1E1E1E.toInt(),
        R.color.t_line to 0x57FFFFFF, R.color.t_line2 to 0x26FFFFFF, R.color.t_sep to 0x29FFFFFF,
        R.color.t_scrim to 0x8C000000.toInt(), R.color.t_highlight to 0x2EFFFFFF, R.color.t_glow to 0x38FFFFFF,
        R.color.t_scanline to 0x06FFFFFF, R.color.t_ink to 0xFFF2F2F2.toInt(), R.color.t_ink2 to 0xFFB6B6B6.toInt(),
        R.color.t_ink3 to 0xFF808080.toInt(), R.color.t_accent to 0xFFFFFFFF.toInt(), R.color.t_accent2 to 0xFFD6D6D6.toInt(),
        R.color.t_on_accent to 0xFF050505.toInt(), R.color.t_expense to 0xFFEDEDED.toInt(), R.color.t_income to 0xFFA6A6A6.toInt(),
        R.color.t_save to 0xFF7E7E7E.toInt(), R.color.t_warn to 0xFFCFCFCF.toInt(), R.color.t_danger to 0xFFFFFFFF.toInt(),
        R.color.t_cat1 to 0xFFF2F2F2.toInt(), R.color.t_cat2 to 0xFFC2C2C2.toInt(), R.color.t_cat3 to 0xFF949494.toInt(),
        R.color.t_cat4 to 0xFF6A6A6A.toInt(), R.color.t_cat5 to 0xFF454545.toInt()
    )

    private val paper = mapOf(
        R.color.t_bg to 0xFFF5F5F5.toInt(), R.color.t_surface to 0xFFFFFFFF.toInt(),
        R.color.t_surface2 to 0xFFECECEC.toInt(), R.color.t_surface3 to 0xFFE0E0E0.toInt(),
        R.color.t_line to 0x57000000, R.color.t_line2 to 0x26000000, R.color.t_sep to 0x29000000,
        R.color.t_scrim to 0x52141414, R.color.t_highlight to 0x1A000000, R.color.t_glow to 0x29000000,
        R.color.t_scanline to 0x06000000, R.color.t_ink to 0xFF0A0A0A.toInt(), R.color.t_ink2 to 0xFF4A4A4A.toInt(),
        R.color.t_ink3 to 0xFF6A6A6A.toInt(), R.color.t_accent to 0xFF0A0A0A.toInt(), R.color.t_accent2 to 0xFF333333.toInt(),
        R.color.t_on_accent to 0xFFFFFFFF.toInt(), R.color.t_expense to 0xFF111111.toInt(), R.color.t_income to 0xFF4A4A4A.toInt(),
        R.color.t_save to 0xFF666666.toInt(), R.color.t_warn to 0xFF5E5E5E.toInt(), R.color.t_danger to 0xFF000000.toInt(),
        R.color.t_cat1 to 0xFF111111.toInt(), R.color.t_cat2 to 0xFF4A4A4A.toInt(), R.color.t_cat3 to 0xFF757575.toInt(),
        R.color.t_cat4 to 0xFF9C9C9C.toInt(), R.color.t_cat5 to 0xFFC4C4C4.toInt()
    )

    private fun assertTheme(ctx: Context, expected: Map<Int, Int>) {
        assertEquals(27, expected.size)
        for ((res, value) in expected) {
            val c = ctx.getColor(res)
            assertTrue("非灰阶: $res #${Integer.toHexString(c)}", Color.red(c) == Color.green(c) && Color.green(c) == Color.blue(c))
            assertEquals("token 值不符: $res", value, c)
        }
    }

    private fun lum(c: Int): Double {
        fun ch(v: Int): Double {
            val s = v / 255.0
            return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * ch(Color.red(c)) + 0.7152 * ch(Color.green(c)) + 0.0722 * ch(Color.blue(c))
    }

    private fun ratio(a: Int, b: Int): Double = (max(lum(a), lum(b)) + 0.05) / (min(lum(a), lum(b)) + 0.05)

    private fun assertContrast(ctx: Context) {
        val bg = ctx.getColor(R.color.t_bg)
        val surfaces = listOf(bg, ctx.getColor(R.color.t_surface), ctx.getColor(R.color.t_surface2))
        assertTrue(ratio(ctx.getColor(R.color.t_on_accent), ctx.getColor(R.color.t_accent)) >= 7.0)
        for (res in listOf(R.color.t_ink3, R.color.t_save, R.color.t_warn, R.color.t_income, R.color.t_expense, R.color.t_accent)) {
            val fg = ctx.getColor(res)
            for (bgc in surfaces) assertTrue("对比度不足: $res", ratio(fg, bgc) >= 4.5)
        }
    }

    @Test
    fun inkTokensAndContrast() {
        val ctx = RuntimeEnvironment.getApplication()
        assertTheme(ctx, ink)
        assertContrast(ctx)
    }

    @Test
    @Config(sdk = [34], qualifiers = "night")
    fun paperTokensAndContrast() {
        val ctx = RuntimeEnvironment.getApplication()
        assertTheme(ctx, paper)
        assertContrast(ctx)
    }

    @Test
    fun normalizeAndNightMode() {
        assertEquals(THEME_INK, DEFAULT_THEME)
        assertEquals(THEME_PAPER, normalizeTheme("paper"))
        for (raw in listOf("ink", "blue", "amber", "light", "dark", "auto", "", null, "x")) assertEquals(THEME_INK, normalizeTheme(raw))
        val extra = 0x100
        val base = Configuration.UI_MODE_NIGHT_YES or extra
        assertEquals(Configuration.UI_MODE_NIGHT_YES or extra, themeNightMode("paper", base) and (Configuration.UI_MODE_NIGHT_MASK or extra))
        assertEquals(Configuration.UI_MODE_NIGHT_NO or extra, themeNightMode("ink", base))
        assertEquals(Configuration.UI_MODE_NIGHT_YES or extra, themeNightMode("paper", Configuration.UI_MODE_NIGHT_NO or extra))
        assertEquals(Configuration.UI_MODE_NIGHT_NO or extra, themeNightMode("blue", base))
    }
}
