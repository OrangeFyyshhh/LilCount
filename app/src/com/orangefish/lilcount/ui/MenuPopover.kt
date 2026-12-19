package com.orangefish.lilcount.ui
import android.content.Context
import android.graphics.*
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.orangefish.lilcount.ui.pages.SidebarPageId
import kotlin.math.max
import kotlin.math.min
data class MenuItem(val id: SidebarPageId, val label: String, val glyph: String)
data class MenuGroup(val key: String, val title: String, val items: List<MenuItem>)
/** ascii-nav §2.4：固定 3 组 9 项，直接映射 SidebarPageId.drawer()（UPDATE 不在浮层内）。 */
object MenuModel {
    private val GL = mapOf(
        SidebarPageId.STATS to "▤", SidebarPageId.FUND to "◈", SidebarPageId.BOOKS to "▥",
        SidebarPageId.SHARE to "◇", SidebarPageId.PROPOSAL to "▣", SidebarPageId.MEMORY to "◍",
        SidebarPageId.LIBRARY to "▤", SidebarPageId.APPEARANCE to "◐", SidebarPageId.SETTINGS to "⚙")
    private val GT = mapOf("数据" to "数据", "agent" to "智能体", "系统" to "系统")
    fun groups(): List<MenuGroup> = SidebarPageId.drawer().groupBy { it.group }.map { (k, ids) ->
        MenuGroup(k, GT[k] ?: k, ids.map { MenuItem(it, it.title, GL[it] ?: "·") })
    }
}
enum class TabEvent { SHOW_LEDGER, SHOW_AGENT, OPEN_MENU, CLOSE_MENU }
/** ascii-nav §3.1 导航状态机（纯逻辑）。 */
class NavState {
    var pageTab: TabId = TabId.LEDGER
    var menuOpen: Boolean = false
    val selected: TabId get() = if (menuOpen) TabId.MENU else pageTab
    var lastMenuItem: SidebarPageId? = SidebarPageId.STATS
    fun onTab(tab: TabId): TabEvent = when (tab) {
        TabId.LEDGER -> { pageTab = TabId.LEDGER; menuOpen = false; TabEvent.SHOW_LEDGER }
        TabId.AGENT -> { pageTab = TabId.AGENT; menuOpen = false; TabEvent.SHOW_AGENT }
        TabId.MENU -> if (menuOpen) { menuOpen = false; TabEvent.CLOSE_MENU }
        else { menuOpen = true; TabEvent.OPEN_MENU }
    }
    fun closeMenu(): Boolean {
        if (!menuOpen) return false
        menuOpen = false
        return true
    }
    fun onPageOpened(id: SidebarPageId) { menuOpen = false; lastMenuItem = id }
    fun onPageStackEmpty() { menuOpen = true }
    fun onBackNoPage(): Boolean {
        if (menuOpen) return false
        if (pageTab == TabId.AGENT) { pageTab = TabId.LEDGER; return true }
        return false
    }
}
/** ascii-nav §2.2 / §3.3：菜单 tab 向上弹出的 BranchedMenu 浮层。 */
class MenuPopover(context: Context) : FrameLayout(context) {
    interface Listener {
        fun onOpen()
        fun onClose()
        fun onSelect(id: SidebarPageId)
    }
    var listener: Listener? = null
    var lastItem: SidebarPageId = SidebarPageId.STATS
    var anchorTop: Int = 0
    private class GroupViews(val group: MenuGroup, val head: LinearLayout, val arrow: TextView,
                             val name: TextView, val count: TextView, val kids: LinearLayout)
    private class KidViews(val item: MenuItem, val row: LinearLayout, val elbow: ElbowView,
                           val icon: TextView, val label: TextView)
    private val collapsed = HashSet<String>()
    private val groupViews = ArrayList<GroupViews>()
    private val kidViews = LinkedHashMap<SidebarPageId, KidViews>()
    private val rules = ArrayList<LeftRuleDrawable>()
    private lateinit var scrim: View
    private lateinit var panel: LinearLayout
    private lateinit var headRow: LinearLayout
    private lateinit var headTitle: TextView
    private lateinit var headHint: TextView
    private lateinit var headSep: View
    private lateinit var scroll: CappedScrollView
    private lateinit var groupsHost: FrameLayout
    private lateinit var marker: TextView
    private var opened = false
    private var safeTop = 0
    private var regBack: BackDispatcher.Registration? = null
    init {
        /* 用 INVISIBLE 而非 GONE：保持测量/布局，首次 open 时 width/height/anchor 已有效（否则首点 applyAnchor 提前返回导致面板不可见）。 */
        visibility = View.INVISIBLE
        setBackgroundColor(0)
        isClickable = false
        clipChildren = false
        scrim = View(context).apply {
            setBackgroundColor(context.color(T.color.scrim))
            contentDescription = "关闭菜单"
            alpha = 0f
            setOnClickListener { close() }
        }
        addView(scrim, LayoutParams(LayoutParams.MATCH_PARENT, 0, Gravity.TOP))
        panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val ph = context.dp(PANEL_PAD_H)
            setPadding(ph, context.dp(PANEL_PAD_TOP), ph, context.dp(PANEL_PAD_BOTTOM))
            isClickable = true
            clipChildren = false
        }
        addView(panel, LayoutParams(0, LayoutParams.WRAP_CONTENT, Gravity.END or Gravity.BOTTOM))
        headRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = context.dp(HEAD_MIN_DP)
        }
        headTitle = TextView(context).apply {
            text = "MENU"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            letterSpacing = 0.18f
            includeFontPadding = false
        }
        headHint = TextView(context).apply {
            text = "点外部关闭 · 选中项分支画亮"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f)
            maxLines = 1
            gravity = Gravity.END
            includeFontPadding = false
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        headRow.addView(headTitle, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        headRow.addView(headHint, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        panel.addView(headRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        headSep = View(context).apply { setBackgroundColor(context.color(T.color.sep)) }
        panel.addView(headSep, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, context.hairline()).apply {
            bottomMargin = context.dp(HEAD_GAP_DP)
        })
        scroll = CappedScrollView(context).apply {
            isFillViewport = false
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        groupsHost = FrameLayout(context)
        val branches = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        groupsHost.addView(branches, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        buildGroups(branches)
        marker = TextView(context).apply {
            text = T.deco.branchMark
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            includeFontPadding = false
            visibility = View.INVISIBLE
        }
        groupsHost.addView(marker, FrameLayout.LayoutParams(context.dp(MARKER_DP), context.dp(MARKER_DP)).apply {
            leftMargin = context.dp(KID_MARGIN_DP - 8f)
        })
        scroll.addView(groupsHost, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        panel.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        setOnApplyWindowInsetsListener { _, insets -> safeTop = insets.topPx(); applyAnchor(); insets }
        render()
    }
    private fun buildGroups(host: LinearLayout) {
        for (g in MenuModel.groups()) {
            val branch = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            val head = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                isClickable = true
                isFocusable = true
                setOnClickListener { toggleGroup(groupOf(g.key) ?: return@setOnClickListener) }
            }
            val arrow = TextView(context).apply { setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f); gravity = Gravity.CENTER; includeFontPadding = false }
            val name = TextView(context).apply { text = g.title; setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f); letterSpacing = 0.06f; includeFontPadding = false }
            val count = TextView(context).apply {
                text = g.items.size.toString().padStart(2, '0')
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f); gravity = Gravity.END; includeFontPadding = false
            }
            head.addView(arrow, LinearLayout.LayoutParams(context.dp(10f), LinearLayout.LayoutParams.WRAP_CONTENT))
            head.addView(name, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            head.addView(count, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            branch.addView(head, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, context.dp(BRANCH_HEAD_DP)))
            val kids = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(context.dp(KID_PAD_DP), 0, 0, 0)
                val rule = LeftRuleDrawable(context.hairline())
                rules.add(rule)
                background = rule
            }
            for (item in g.items) {
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(context.dp(8f), 0, context.dp(8f), 0)
                    isClickable = true
                    isFocusable = true
                    contentDescription = item.label
                    setOnClickListener { selectItem(item.id) }
                }
                val elbow = ElbowView(context)
                val icon = TextView(context).apply { text = item.glyph; gravity = Gravity.CENTER; setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f); includeFontPadding = false }
                val label = TextView(context).apply { text = item.label; setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f); includeFontPadding = false }
                row.addView(elbow, LinearLayout.LayoutParams(context.dp(11f), context.dp(11f)).apply { marginEnd = context.dp(2f) })
                row.addView(icon, LinearLayout.LayoutParams(context.dp(14f), LinearLayout.LayoutParams.WRAP_CONTENT))
                row.addView(label, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = context.dp(T.space.xs) })
                kidViews[item.id] = KidViews(item, row, elbow, icon, label)
                kids.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, context.dp(KID_ROW_DP)))
            }
            branch.addView(kids, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                marginStart = context.dp(KID_MARGIN_DP)
            })
            groupViews.add(GroupViews(g, head, arrow, name, count, kids))
            host.addView(branch, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
    }
    private fun groupOf(key: String): GroupViews? = groupViews.firstOrNull { it.group.key == key }
    private fun toggleGroup(g: GroupViews) {
        val key = g.group.key
        val nowCollapsed = !collapsed.contains(key)
        if (nowCollapsed) collapsed.add(key) else collapsed.remove(key)
        styleHead(g)
        groupsHost.post { positionMarker(animate = false) }
    }
    private fun selectItem(id: SidebarPageId) {
        if (!opened) return
        lastItem = id
        renderSelection(animateMarker = true)
        close()
        listener?.onSelect(id)
    }
    fun open() = open(lastItem)
    fun open(last: SidebarPageId) {
        lastItem = last
        if (opened) { render(); return }
        opened = true
        render()
        visibility = View.VISIBLE
        applyAnchor()
        if (width <= 0 || height <= 0) post { if (opened) { applyAnchor(); renderSelection(animateMarker = false) } }
        regBack?.cancel()
        regBack = BackDispatcher.register(BackDispatcher.LEVEL_OVERLAY) { if (opened) { close(); true } else false }
        scrim.animate().cancel()
        panel.animate().cancel()
        val dur = context.motionDuration(T.motion.drawer)
        scrim.alpha = 0f
        panel.alpha = 0f
        panel.translationY = context.dp(PANEL_SLIDE_DP).toFloat()
        if (dur <= 0L) {
            scrim.alpha = 1f; panel.alpha = 1f; panel.translationY = 0f
        } else {
            scrim.animate().alpha(1f).setDuration(dur).setInterpolator(context.spring()).start()
            panel.animate().translationY(0f).alpha(1f).setDuration(dur).setInterpolator(context.spring()).start()
        }
        renderSelection(animateMarker = false)
        groupsHost.post { positionMarker(animate = false); scrollSelectedIntoView() }
        listener?.onOpen()
    }
    fun close() {
        if (!opened) return
        opened = false
        regBack?.cancel(); regBack = null
        scrim.animate().cancel()
        panel.animate().cancel()
        val dur = context.motionDuration(T.motion.fast)
        if (dur <= 0L) {
            visibility = View.INVISIBLE; scrim.alpha = 0f; panel.alpha = 1f; panel.translationY = 0f
        } else {
            scrim.animate().alpha(0f).setDuration(dur).setInterpolator(context.spring()).start()
            panel.animate().translationY(context.dp(PANEL_SLIDE_DP).toFloat()).alpha(0f)
                .setDuration(dur).setInterpolator(context.spring()).withEndAction {
                    if (!opened) { visibility = View.INVISIBLE; panel.alpha = 1f; panel.translationY = 0f }
                }.start()
        }
        listener?.onClose()
    }
    fun isOpen(): Boolean = opened
    fun syncAnchor(tabBarTop: Int) { anchorTop = tabBarTop; applyAnchor() }
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        applyAnchor()
    }
    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        regBack?.cancel(); regBack = null
        scrim.animate().cancel(); panel.animate().cancel()
        opened = false
    }
    private fun applyAnchor() {
        val h = height; val w = width
        if (h <= 0 || w <= 0 || anchorTop <= 0) return
        val top = anchorTop.coerceIn(0, h)
        val slp = scrim.layoutParams as LayoutParams
        if (slp.height != top) { slp.height = top; scrim.layoutParams = slp }
        val gap = context.dp(PANEL_GAP_DP)
        val pw = min(context.dp(PANEL_MAX_W_DP), (w - gap * 2).coerceAtLeast(1))
        val bm = (h - top) + gap
        val plp = panel.layoutParams as LayoutParams
        if (plp.width != pw || plp.bottomMargin != bm || plp.rightMargin != gap) {
            plp.width = pw; plp.height = LayoutParams.WRAP_CONTENT
            plp.gravity = Gravity.END or Gravity.BOTTOM; plp.rightMargin = gap; plp.bottomMargin = bm
            panel.layoutParams = plp
        }
        val maxPanel = (top - gap * 2 - safeTop).coerceAtLeast(context.dp(120f))
        val headH = (if (headRow.height > 0) headRow.height else context.dp(HEAD_MIN_DP)) + context.hairline() + context.dp(HEAD_GAP_DP)
        scroll.maxHeight = (maxPanel - context.dp(PANEL_PAD_TOP) - context.dp(PANEL_PAD_BOTTOM) - headH).coerceAtLeast(context.dp(80f))
        scroll.requestLayout()
    }
    private fun render() {
        scrim.setBackgroundColor(context.color(T.color.scrim))
        panel.background = rounded(context.color(T.color.surface), context.dp(T.radius.card).toFloat(),
            false, context.hairline(), context.color(T.color.line))
        panel.elevation = context.dp(T.space.xs).toFloat()
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            val glow = context.color(T.color.glow)
            panel.outlineSpotShadowColor = glow
            panel.outlineAmbientShadowColor = glow
        }
        val mono = Typeface.create(T.font.family, Typeface.NORMAL)
        headTitle.setTextColor(context.color(T.color.accent)); headTitle.typeface = mono
        headHint.setTextColor(context.color(T.color.ink3)); headHint.typeface = mono
        headSep.setBackgroundColor(context.color(T.color.sep))
        for (g in groupViews) styleHead(g)
        for (r in rules) r.color = context.color(T.color.line2)
        marker.setTextColor(context.color(T.color.onAccent)); marker.typeface = Typeface.create(T.font.family, Typeface.BOLD)
        marker.setBackground(rounded(context.color(T.color.accent), context.dp(T.radius.xs).toFloat()))
        renderSelection(animateMarker = false)
    }
    private fun styleHead(g: GroupViews) {
        val closed = collapsed.contains(g.group.key)
        val mono = Typeface.create(T.font.family, Typeface.NORMAL)
        val desc = (if (closed) "展开" else "折叠") + g.group.title
        g.arrow.text = if (closed) "▸" else "▾"
        g.arrow.setTextColor(context.color(T.color.accent)); g.arrow.typeface = mono
        g.arrow.contentDescription = desc
        g.name.setTextColor(context.color(T.color.ink2)); g.name.typeface = mono
        g.count.setTextColor(context.color(T.color.ink3)); g.count.typeface = mono
        g.head.contentDescription = desc
        g.kids.visibility = if (closed) View.GONE else View.VISIBLE
    }
    private fun renderSelection(animateMarker: Boolean) {
        val mono = Typeface.create(T.font.family, Typeface.NORMAL)
        for ((id, kv) in kidViews) {
            val on = id == lastItem
            if (on) {
                val wash = context.color(T.color.selectedWash)
                val tail = Color.argb((Color.alpha(wash) * 0.15f).toInt(), Color.red(wash), Color.green(wash), Color.blue(wash))
                kv.row.background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(wash, tail)).apply {
                    cornerRadius = context.dp(T.radius.xs).toFloat()
                }
            } else kv.row.background = null
            kv.elbow.color = context.color(if (on) T.color.accent else T.color.line2)
            kv.icon.setTextColor(context.color(if (on) T.color.accent else T.color.ink3)); kv.icon.typeface = mono
            kv.label.setTextColor(context.color(if (on) T.color.ink else T.color.ink2)); kv.label.typeface = mono
        }
        positionMarker(animateMarker)
    }
    private fun positionMarker(animate: Boolean) {
        val kv = kidViews[lastItem]
        val group = groupViews.firstOrNull { g -> g.group.items.any { it.id == lastItem } }
        if (kv == null || group == null || group.kids.visibility != View.VISIBLE || kv.row.height <= 0) {
            marker.visibility = View.INVISIBLE
            return
        }
        marker.visibility = View.VISIBLE
        val mh = if (marker.height > 0) marker.height else context.dp(MARKER_DP)
        val target = topInGroups(kv.row) + kv.row.height / 2f - mh / 2f
        marker.animate().cancel()
        if (animate && !context.reducedMotion()) {
            marker.animate().translationY(target).setDuration(context.motionDuration(T.motion.base))
                .setInterpolator(context.spring()).start()
        } else marker.translationY = target
    }
    private fun topInGroups(v: View): Int {
        var y = 0
        var cur: View? = v
        while (cur != null && cur !== groupsHost) {
            y += cur.top
            cur = cur.parent as? View
        }
        return y
    }
    private fun scrollSelectedIntoView() {
        val kv = kidViews[lastItem] ?: return
        if (kv.row.height <= 0 || scroll.height <= 0) return
        val y = topInGroups(kv.row)
        val maxScroll = max(0, groupsHost.height - scroll.height)
        scroll.scrollTo(0, (y - (scroll.height - kv.row.height) / 2).coerceIn(0, maxScroll))
    }
    private class CappedScrollView(context: Context) : ScrollView(context) {
        var maxHeight: Int = Int.MAX_VALUE
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            if (maxHeight in 0 until Int.MAX_VALUE / 2) {
                super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(maxHeight, MeasureSpec.AT_MOST))
            } else super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }
    }
    private class ElbowView(context: Context) : View(context) {
        var color: Int = 0
            set(value) { if (field != value) { field = value; invalidate() } }
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }
        private val path = Path()
        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            if (color == 0 || width <= 0 || height <= 0) return
            val w = width.toFloat(); val h = height.toFloat()
            val sw = resources.displayMetrics.density
            paint.color = color; paint.strokeWidth = sw
            path.reset()
            path.moveTo(sw / 2f, 0f); path.lineTo(sw / 2f, h * 0.55f)
            path.quadTo(sw / 2f, h * 0.9f, w * 0.45f, h * 0.9f); path.lineTo(w, h * 0.9f)
            canvas.drawPath(path, paint)
        }
    }
    private class LeftRuleDrawable(private val lineWidth: Int) : Drawable() {
        var color: Int = 0
            set(value) { if (field != value) { field = value; invalidateSelf() } }
        private val paint = Paint().apply { style = Paint.Style.FILL }
        override fun draw(canvas: Canvas) {
            if (color == 0) return
            paint.color = color
            canvas.drawRect(0f, 0f, lineWidth.toFloat(), bounds.height().toFloat(), paint)
        }
        override fun setAlpha(alpha: Int) { paint.alpha = alpha }
        override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }
    private companion object {
        const val PANEL_MAX_W_DP = 322f
        const val PANEL_GAP_DP = 8f
        const val PANEL_PAD_H = 10f
        const val PANEL_PAD_TOP = 10f
        const val PANEL_PAD_BOTTOM = 8f
        const val PANEL_SLIDE_DP = 24f
        const val HEAD_MIN_DP = 30f
        const val HEAD_GAP_DP = 6f
        const val BRANCH_HEAD_DP = 36f
        const val KID_ROW_DP = 40f
        const val KID_MARGIN_DP = 14f
        const val KID_PAD_DP = 14f
        const val MARKER_DP = 16f
    }
}
