package com.orangefish.lilcount.ui

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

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
 * S3 W5 · 底部两 tab（nav §1.1）：两项等分、无中间凸起；选中态是 0.39 的滑动胶囊（`Q8`）。
 *
 * 只画壳并维护 [TabState]；点按后由外壳决定页面显隐。侧边栏展开 / 全屏页打开时
 * 由外壳把本栏设为 GONE（`Sidebar.onOverlayChanged`），关闭后恢复。
 */
class TabBar @JvmOverloads constructor(
    context: Context,
    val state: TabState = TabState(),
    private val onSelect: (TabId) -> Unit = {}
) : FrameLayout(context) {

    private lateinit var pill: View
    private val labels = LinkedHashMap<TabId, TextView>()
    private var safeBottom = 0

    init {
        setBackgroundColor(context.color(T.color.surface))
        pill = View(context).apply {
            background = rounded(context.color(T.color.surface2), context.dp(T.radius.pill).toFloat())
        }
        addView(pill, LayoutParams(
            0, context.dp(T.size.row - T.space.s * 2), Gravity.START or Gravity.TOP
        ).apply { topMargin = context.dp(T.space.s) })
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        for (id in TabId.values()) {
            val label = TextView(context).apply {
                text = id.label
                gravity = Gravity.CENTER
                applyFont(T.font.caption)
                isClickable = true
                contentDescription = id.label
                setOnClickListener { choose(id) }
            }
            labels[id] = label
            row.addView(label, LinearLayout.LayoutParams(0, context.dp(T.size.row), 1f))
        }
        addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        setOnApplyWindowInsetsListener { _, insets ->
            val bottom = insets.bottomPx()
            if (bottom != safeBottom) {
                safeBottom = bottom
                setPadding(0, 0, 0, bottom)
            }
            insets
        }
        renderLabels()
    }

    /** 点 tab：状态机先走；没换就不回调（重复点不重建页面）。 */
    fun choose(id: TabId) {
        if (!state.select(id)) return
        positionPill(animate = true)
        onSelect(id)
    }

    /** 外壳同步（返回键 / 深链）：只动状态与胶囊，不回调页面。 */
    fun selectSilently(id: TabId) {
        if (!state.select(id)) return
        positionPill(animate = true)
    }

    /** tab 层的返回（B4）：agent 可见就保持；否则选中态回账本。
     *  返回 true 时调用方必须同时显示账本页（只改选中态会整屏空白）。 */
    fun handleBack(agentVisible: Boolean): Boolean {
        if (TabChrome.afterBack(state.selected, agentVisible) == TabId.AGENT) return false
        state.onBack()
        positionPill(animate = true)
        return true
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        positionPill(animate = oldw > 0)
    }

    /** 胶囊等宽两项：宽度 = 半屏减边距，位移 = 序号 × 半屏（滑动用 `T.motion.base`）。 */
    private fun positionPill(animate: Boolean) {
        if (width <= 0) return
        val half = width / 2
        val margin = context.dp(T.space.s)
        (pill.layoutParams as LayoutParams).let {
            it.width = (half - margin * 2).coerceAtLeast(0)
            it.leftMargin = margin
            pill.layoutParams = it
        }
        val target = state.selected.ordinal * half.toFloat()
        pill.animate().cancel()
        if (animate) {
            pill.animate().translationX(target)
                .setDuration(context.motionDuration(T.motion.base))
                .setInterpolator(context.spring()).start()
        } else {
            pill.translationX = target
        }
        renderLabels()
    }

    private fun renderLabels() {
        for ((id, label) in labels) {
            val on = id == state.selected
            label.setTextColor(context.color(if (on) T.color.ink else T.color.ink3))
            label.isSelected = on
        }
    }
}
