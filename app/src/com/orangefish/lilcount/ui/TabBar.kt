package com.orangefish.lilcount.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 底部弹层计数：弹层打开时收起 tab 栏（nav §1.3 层级：主界面 < 全屏页 < 侧边栏 / 弹层）。
 * 只计数并通知，不持有 View；显隐由 MainActivity 统一决定。
 */
object TabBarOverlay {
    private var sheets = 0
    private var listener: ((Boolean) -> Unit)? = null
    @JvmStatic fun isAnyOpen(): Boolean = sheets > 0

    @JvmStatic
    fun setListener(l: ((Boolean) -> Unit)?) {
        listener = l
        l?.invoke(sheets > 0)
    }

    @JvmStatic
    fun sheetShown() {
        sheets++
        listener?.invoke(true)
    }

    @JvmStatic
    fun sheetDismissed() {
        if (sheets > 0) sheets--
        if (sheets == 0) listener?.invoke(false)
    }

    /** 外壳销毁时清零，避免未收盘的弹层把计数带到下一次启动。 */
    @JvmStatic
    fun reset() {
        sheets = 0
    }
}

/** 底部三项（ascii-nav §1）：账本 / 智能体 / 菜单，顺序即左右顺序。 */
enum class TabId(val label: String, val glyph: String) {
    LEDGER("账本", "▦"),
    AGENT("智能体", "✦"),
    MENU("菜单", "≡")
}

/**
 * tab 状态机（纯逻辑，单测不开 Android）：默认账本；菜单开合由外壳接线。
 */
class TabState {
    var selected: TabId = TabId.LEDGER
        private set

    /** true = 真的换了 tab；false = 原地不动（重复点同一个）。 */
    fun select(tab: TabId): Boolean {
        if (selected == tab) return false
        selected = tab
        return true
    }

    /** 返回键：菜单开 → 关并回 pageTab；agent → 账本（true）；账本 → 交系统退出（false）。 */
    fun onBack(pageTab: TabId, menuOpen: Boolean): Boolean {
        if (menuOpen) { selected = pageTab; return true }
        if (pageTab != TabId.AGENT) { selected = TabId.LEDGER; return false }
        selected = TabId.LEDGER
        return true
    }
}

/**
 * 返回键后的 chrome 决策（B4）：agent 页仍可见就保持原 tab；
 * 否则必须同时回账本页与账本选中态——只改 TabState 会让账本页仍 GONE，整屏空白。
 */
object TabChrome {
    @JvmStatic
    fun afterBack(selected: TabId, agentVisible: Boolean): TabId =
        if (agentVisible) selected else TabId.LEDGER
}

/** ascii-nav §5.2 三 tab 量值（纯逻辑，单测可直接验证胶囊几何）。 */
object TabBarGeom {
    const val TABS = 3
    const val BAR_HEIGHT_DP = 62f
    const val BLOB_WIDTH_RATIO = 0.78f
    const val BLOB_HEIGHT_DP = 48f
    const val BLOB_TOP_DP = 7f
    const val BLOB_RADIUS_DP = 4f
    const val GLYPH_SP = 17f
    const val LABEL_SP = 10f
    const val LABEL_TRACKING_EM = 0.10f
    const val GAP_DP = 3f
    const val BOTTOM_PAD_DP = 3f

    fun cellWidth(totalWidth: Float): Float = totalWidth / TABS

    /** 胶囊宽 = 0.78 × 格宽。 */
    fun blobWidth(totalWidth: Float): Float = cellWidth(totalWidth) * BLOB_WIDTH_RATIO

    /** 胶囊左缘：水平居中于 index 格（`cx - w / 2`）。 */
    fun blobLeft(totalWidth: Float, index: Int): Float {
        val cell = cellWidth(totalWidth)
        val w = cell * BLOB_WIDTH_RATIO
        val i = index.coerceIn(0, TABS - 1)
        return cell * (i + 0.5f) - w / 2f
    }
}

/**
 * 底部三 tab（账本 / 智能体 / 菜单，各 1/3）：surface 底 + 顶部 hairline，
 * 等宽字符图标 + 标签，选中态为 0.78 格宽 accent 胶囊左右滑动。
 */
class TabBar @JvmOverloads constructor(
    context: Context,
    val state: TabState = TabState(),
    private val onSelect: (TabId) -> Unit = {}
) : FrameLayout(context) {

    private lateinit var blob: View
    private val labels = LinkedHashMap<TabId, TextView>()
    private val glyphs = LinkedHashMap<TabId, TextView>()
    private val cells = LinkedHashMap<TabId, View>()
    private var safeBottom = 0
    private var laidOutWidth = 0

    init {
        setBackgroundColor(context.color(T.color.surface))
        blob = View(context)
        applyBlob()
        addView(blob, LayoutParams(0, context.dp(TabBarGeom.BLOB_HEIGHT_DP), Gravity.START or Gravity.TOP).apply {
            topMargin = context.dp(TabBarGeom.BLOB_TOP_DP)
        })

        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        for (id in TabId.values()) {
            val glyph = TextView(context).apply {
                text = id.glyph
                gravity = Gravity.CENTER
                applyFont(FontToken(TabBarGeom.GLYPH_SP, 400), null)
                includeFontPadding = false
            }
            glyphs[id] = glyph
            val label = TextView(context).apply {
                text = id.label
                gravity = Gravity.CENTER
                applyFont(FontToken(TabBarGeom.LABEL_SP, 400), null)
                includeFontPadding = false
                letterSpacing = TabBarGeom.LABEL_TRACKING_EM
                maxLines = 1
                isSingleLine = true
            }
            labels[id] = label
            val cell = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL or Gravity.CENTER_VERTICAL
                setPadding(0, 0, 0, context.dp(TabBarGeom.BOTTOM_PAD_DP))
                isClickable = true
                isFocusable = true
                contentDescription = id.label
                setOnClickListener { choose(id) }
            }
            cell.addView(glyph, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ))
            cell.addView(label, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = context.dp(TabBarGeom.GAP_DP) })
            cells[id] = cell
            row.addView(cell, LinearLayout.LayoutParams(
                0, context.dp(TabBarGeom.BAR_HEIGHT_DP), 1f
            ))
        }
        addView(row, LayoutParams(
            LayoutParams.MATCH_PARENT, context.dp(TabBarGeom.BAR_HEIGHT_DP), Gravity.START or Gravity.TOP
        ))
        /* B1：blob 的 elevation 会把它抬到 row 之上盖住选中项；让 row 的 Z 高于 blob。 */
        row.translationZ = context.dp(T.space.xs).toFloat() + 2f
        val divider = View(context).apply {
            setBackgroundColor(context.color(T.color.line))
            isClickable = false
            isFocusable = false
        }
        addView(divider, LayoutParams(
            LayoutParams.MATCH_PARENT, context.hairline(), Gravity.START or Gravity.TOP
        ))

        setOnApplyWindowInsetsListener { _, insets ->
            val bottom = insets.bottomPx()
            if (bottom != safeBottom) {
                safeBottom = bottom
                setPadding(0, 0, 0, bottom)
            }
            insets
        }
        render()
    }

    /** 点 tab：状态机先走；没换就不回调（重复点不重建页面），真切换时给触感 + 按键音。 */
    fun choose(id: TabId) {
        if (id == TabId.MENU) {
            if (state.selected != TabId.MENU) {
                if (!state.select(id)) return
                positionBlob(animate = true)
            }
            LedgerFx.haptic(this, 6)
            LedgerFx.key()
            onSelect(id)
            return
        }
        if (!state.select(id)) return
        positionBlob(animate = true)
        LedgerFx.haptic(this, 6)
        LedgerFx.key()
        onSelect(id)
    }

    /** 外壳同步（返回键 / 深链）：只动状态与胶囊，不回调页面、不发声不震动。 */
    fun selectSilently(id: TabId) {
        if (!state.select(id)) return
        positionBlob(animate = true)
    }

    /** tab 层返回（ascii-nav §3.1）：浮层开先关；agent → 账本（消费）；账本 → false。 */
    fun handleBack(pageTab: TabId, menuOpen: Boolean): Boolean {
        val consumed = state.onBack(pageTab, menuOpen)
        positionBlob(animate = true)
        if (consumed) LedgerFx.haptic(this, 6)
        return consumed
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || w == laidOutWidth) return
        laidOutWidth = w
        /* 布局过程中改子 View 的 lp.width 不会向上触达 ViewRoot（父级 isLayoutRequested 为真），
           推迟到布局结束再设宽落位；否则 0 宽的胶囊要等第一次点按后才出现。 */
        post { if (laidOutWidth == w) positionBlob(animate = false) }
    }

    private fun applyBlob() {
        blob.background = rounded(context.color(T.color.accent), context.dp(T.radius.chip).toFloat())
        blob.elevation = context.dp(T.space.xs).toFloat()
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            val glow = context.color(T.color.glow)
            blob.outlineSpotShadowColor = glow
            blob.outlineAmbientShadowColor = glow
        }
    }

    /** 胶囊宽 = 0.78 × 格宽，水平中心对齐选中格中心；切换用 200ms spring 滑动。 */
    private fun positionBlob(animate: Boolean) {
        render()
        if (width <= 0) return
        val barW = width.toFloat()
        val blobW = TabBarGeom.blobWidth(barW)
        val blobWpx = blobW.roundToInt().coerceAtLeast(0)
        val lp = blob.layoutParams as LayoutParams
        if (lp.width != blobWpx) {
            lp.width = blobWpx
            blob.layoutParams = lp
        }
        val target = TabBarGeom.blobLeft(barW, state.selected.ordinal) +
            (blobW - blobWpx) / 2f
        blob.animate().cancel()
        val duration = context.motionDuration(T.motion.base)
        if (animate && duration > 0L) {
            blob.animate().translationX(target)
                .setDuration(duration)
                .setInterpolator(context.spring()).start()
        } else {
            blob.translationX = target
        }
    }

    private fun render() {
        applyBlob()
        for (id in TabId.values()) {
            val on = id == state.selected
            val c = context.color(if (on) T.color.onAccent else T.color.ink3)
            labels[id]?.setTextColor(c)
            glyphs[id]?.setTextColor(c)
            cells[id]?.isSelected = on
        }
    }
}
