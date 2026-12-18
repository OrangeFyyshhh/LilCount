package com.orangefish.lilcount.ui

import com.orangefish.lilcount.R

/** Nav §2.1–2.6 token 表；只放 token 名与值，不含任何实现逻辑。 */
data class FontToken(val sizeSp: Float, val weight: Int)
data class SpringToken(val x1: Float, val y1: Float, val x2: Float, val y2: Float)
data class SettleToken(val damping: Float, val stiffness: Float)
data class AmountLimit(val integerDigits: Int, val decimals: Int)

object T {
    object color {
        val bg = R.color.t_bg
        val surface = R.color.t_surface
        val surface2 = R.color.t_surface2
        val surface3 = R.color.t_surface3
        val line = R.color.t_line
        val line2 = R.color.t_line2
        val sep = R.color.t_sep
        val scrim = R.color.t_scrim
        val highlight = R.color.t_highlight
        val glow = R.color.t_glow
        val selectedWash get() = glow
        val scanline = R.color.t_scanline
        val ink = R.color.t_ink
        val ink2 = R.color.t_ink2
        val ink3 = R.color.t_ink3
        val accent = R.color.t_accent
        val accent2 = R.color.t_accent2
        val onAccent = R.color.t_on_accent
        val expense = R.color.t_expense
        val income = R.color.t_income
        val save = R.color.t_save
        val warn = R.color.t_warn
        val danger = R.color.t_danger
        val cat1 = R.color.t_cat1
        val cat2 = R.color.t_cat2
        val cat3 = R.color.t_cat3
        val cat4 = R.color.t_cat4
        val cat5 = R.color.t_cat5
        // 语义别名（nav §2.1，只映射不新增色值）
        val paper get() = surface
        val text get() = ink
        val bubble get() = surface2
        val cat get() = ink2
        val diff get() = accent
        val negative get() = danger
    }

    object font {
        const val family = "monospace"
        val display = FontToken(34f, 700)
        val amountLong = FontToken(28f, 700)
        val amountInput = FontToken(28f, 600)
        val num = FontToken(20f, 600)
        val title = FontToken(18f, 700)
        val read = FontToken(18f, 400)
        val body = FontToken(15f, 400)
        val caption = FontToken(13f, 400)
        val micro = FontToken(11f, 500)
        val tiny = FontToken(9f, 500)
        val button = FontToken(14f, 700)
        val mono get() = body
    }

    object track {
        const val section = 0.14f
        const val label = 0.06f
    }

    object deco {
        const val tag = ":: "
        const val comment = "// "
        const val chipL = "["
        const val chipR = "]"
        const val barFull = "▓"
        const val barEmpty = "░"
        const val branchV = "│"
        const val branchT = "├"
        const val branchL = "└"
        const val branchH = "─"
        const val branchMark = "▮"
        const val dot = "·"
        const val chevron = "›"
        const val prompt = ">"
        const val progressCells = 10
    }

    object space {
        const val xs = 4f
        const val s = 8f
        const val m = 12f
        const val l = 16f
        const val xl = 24f
        const val xxl = 32f
    }

    object radius {
        const val xs = 2f
        const val chip = 4f
        const val card = 6f
        const val sheet = 8f
        const val pill = 6f
    }

    object size {
        const val touch = 44f
        const val row = 56f
        const val icon = 22f
        const val bar = 10f
        const val sidebar = 300f
        const val edge = 20f
        const val contentMax = 640f
        const val meter = 3f
        const val listWindow = 2
        const val historyPage = 30
        const val msgMax = 6000
        const val msgCollapsedMax = 12
        const val snippetMax = 8
        const val toolResultMax = 24
        const val categoryBar = 8f
        const val scanline = 3f
    }

    object scale {
        const val bar = 1.18f
    }

    object limit {
        val amount = AmountLimit(integerDigits = 9, decimals = 2)
    }

    object pct {
        const val meterWarn = 0.70f
        const val meterDanger = 0.90f
    }

    object motion {
        const val fast = 140L
        const val base = 200L
        const val slow = 280L
        const val sheet = 240L
        const val drawer = 260L
        const val drag = 1f
        val spring = SpringToken(0.22f, 1f, 0.36f, 1f)
        val ease = SpringToken(0.32f, 0.72f, 0f, 1f)
        val settle = SettleToken(0.78f, 420f)
        const val counter = 180L
        const val listRemove = 180L
        const val thinking = 900L
        const val blink = 1000L
        const val breathe = 1600L
    }

    object gesture {
        const val slop = 8f
        const val fling = 900f
        const val scrollDetach = 12f
        const val fly = 46f
    }

    object time {
        const val frame = 16L
        const val slowFirstToken = 1200L
    }
}
