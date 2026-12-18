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

/** 底部两项（nav §1.1）：账本 / agent，顺序即左右顺序。 */
enum class TabId(val label: String) {
    LEDGER("账本"),
    AGENT("agent")
}

/**
 * tab 状态机（纯逻辑，单测不开 Android）：默认账本；切 agent；切回账本；
 * 返回键 agent → 账本（已消费），账本 → 交系统退出（nav §1.4 第 4 / 5 层）。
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

    /** 返回键：true = 已消费（agent → 账本）；false = 落到第 5 层，交系统退出。 */
    fun onBack(): Boolean {
        if (selected != TabId.AGENT) return false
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

/**
 * 0.40 底部导航量值（事实源 `app/assets/index.html` .tabbar/.wheel/.wheel-blob/.tab，
 * `app/assets/app.js` place()）。纯逻辑，单测可直接验证胶囊几何。
 */
object TabBarGeom {
    const val TABS = 2
    const val BAR_HEIGHT_DP = 62f
    const val BLOB_WIDTH_RATIO = 0.62f
    const val BLOB_HEIGHT_DP = 38f
    const val BLOB_TOP_DP = 12f
    const val BLOB_RADIUS_DP = 19f
    const val ICON_DP = 22f
    const val LABEL_SP = 11f
    const val LABEL_TRACKING_EM = 0.08f
    const val GAP_DP = 3f
    const val BOTTOM_PAD_DP = 4f
    const val STROKE_WIDTH = 1.8f
    const val VIEWBOX = 24f

    fun cellWidth(totalWidth: Float): Float = totalWidth / TABS

    /** 0.40 `w = cell * 0.62`。 */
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
 * 底部两 tab：只保留账本 / agent 两项（各 50%），视觉复刻 0.40 旧版底部导航。
 * 纸色底 + 顶部 hairline，22dp 线稿图标 + 11sp 标签，选中态为 38dp 墨色胶囊左右滑动。
 * 只画壳并维护 [TabState]；点按后由外壳决定页面显隐（弹层 / 侧边栏显隐由外壳管）。
 */
class TabBar @JvmOverloads constructor(
    context: Context,
    val state: TabState = TabState(),
    private val onSelect: (TabId) -> Unit = {}
) : FrameLayout(context) {

    private lateinit var blob: View
    private val labels = LinkedHashMap<TabId, TextView>()
    private val icons = LinkedHashMap<TabId, TabIconView>()
    private val cells = LinkedHashMap<TabId, View>()
    private var safeBottom = 0
    private var laidOutWidth = 0

    init {
        val p = LedgerPaper.of(context)
        setBackgroundColor(p.bg)
        blob = View(context).apply {
            background = rounded(p.label, context.dp(TabBarGeom.BLOB_RADIUS_DP).toFloat())
        }
        addView(blob, LayoutParams(0, context.dp(TabBarGeom.BLOB_HEIGHT_DP), Gravity.START or Gravity.TOP).apply {
            topMargin = context.dp(TabBarGeom.BLOB_TOP_DP)
        })

        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        for (id in TabId.values()) {
            val icon = TabIconView(context, id)
            icons[id] = icon
            val label = TextView(context).apply {
                text = id.label
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, TabBarGeom.LABEL_SP)
                typeface = Typeface.create("sans-serif", Typeface.NORMAL)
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
            cell.addView(icon, LinearLayout.LayoutParams(
                context.dp(TabBarGeom.ICON_DP), context.dp(TabBarGeom.ICON_DP)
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
        val divider = View(context).apply {
            setBackgroundColor(p.sep)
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

    /** tab 层的返回（B4）：agent 可见就保持；否则选中态回账本。
     *  返回 true 时调用方必须同时显示账本页（只改选中态会整屏空白）。 */
    fun handleBack(agentVisible: Boolean): Boolean {
        if (TabChrome.afterBack(state.selected, agentVisible) == TabId.AGENT) return false
        val changed = state.onBack()
        positionBlob(animate = true)
        if (changed) LedgerFx.haptic(this, 6)
        return true
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || w == laidOutWidth) return
        laidOutWidth = w
        /* 布局过程中改子 View 的 lp.width 不会向上触达 ViewRoot（父级 isLayoutRequested 为真），
           推迟到布局结束再设宽落位；否则 0 宽的胶囊要等第一次点按后才出现。 */
        post { if (laidOutWidth == w) positionBlob(animate = false) }
    }

    /** 胶囊宽 = 0.62 × 格宽，水平中心对齐选中格中心；切换用 200ms spring 滑动。 */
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
        val p = LedgerPaper.of(context)
        for (id in TabId.values()) {
            val on = id == state.selected
            labels[id]?.setTextColor(if (on) p.bg else p.label3)
            icons[id]?.tint = if (on) p.bg else p.label3
            cells[id]?.isSelected = on
        }
    }

    /** 0.40 原 SVG 路径（viewBox 24、stroke 1.8、round cap/join、不填充）。 */
    private class TabIconView(context: Context, private val tab: TabId) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val paths: List<Path> = when (tab) {
            TabId.LEDGER -> ledgerPaths()
            TabId.AGENT -> agentPaths()
        }

        var tint: Int = 0
            set(value) {
                if (field != value) {
                    field = value
                    invalidate()
                }
            }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val side = min(width, height).toFloat()
            if (side <= 0f) return
            val scale = side / TabBarGeom.VIEWBOX
            /* canvas.scale 会一起放大描边，这里写 viewBox 单位（1.8），实际线宽 = 1.8 × 22/24 dp。 */
            paint.strokeWidth = TabBarGeom.STROKE_WIDTH
            paint.color = tint
            canvas.save()
            canvas.translate((width - side) / 2f, (height - side) / 2f)
            canvas.scale(scale, scale)
            for (path in paths) canvas.drawPath(path, paint)
            canvas.restore()
        }

        private companion object {
            fun ledgerPaths(): List<Path> {
                val body = Path().apply {
                    moveTo(5f, 4.5f)
                    lineTo(18f, 4.5f)
                    quadTo(19.5f, 4.5f, 19.5f, 6f)
                    lineTo(19.5f, 19.5f)
                    lineTo(17f, 18f)
                    lineTo(14.5f, 19.5f)
                    lineTo(12f, 18f)
                    lineTo(9.5f, 19.5f)
                    lineTo(7f, 18f)
                    lineTo(4.5f, 19.5f)
                    lineTo(4.5f, 6f)
                    quadTo(4.5f, 4.5f, 5f, 4.5f)
                    close()
                }
                val lines = Path().apply {
                    moveTo(8.5f, 9f)
                    lineTo(15.5f, 9f)
                    moveTo(8.5f, 12.5f)
                    lineTo(12.5f, 12.5f)
                }
                return listOf(body, lines)
            }

            fun agentPaths(): List<Path> {
                val bubble = Path().apply {
                    moveTo(4.5f, 6.5f)
                    lineTo(19.5f, 6.5f)
                    lineTo(19.5f, 16f)
                    lineTo(11f, 16f)
                    lineTo(7f, 20f)
                    lineTo(7f, 16f)
                    lineTo(4.5f, 16f)
                    close()
                }
                val lines = Path().apply {
                    moveTo(8.5f, 10f)
                    lineTo(15.5f, 10f)
                    moveTo(8.5f, 12.8f)
                    lineTo(12.5f, 12.8f)
                }
                return listOf(bubble, lines)
            }
        }
    }
}
