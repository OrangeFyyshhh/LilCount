package com.orangefish.lilcount.ui
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.orangefish.lilcount.R
import com.orangefish.lilcount.ui.pages.SidebarDeps
import com.orangefish.lilcount.ui.pages.SidebarNav
import com.orangefish.lilcount.ui.pages.SidebarPage
import com.orangefish.lilcount.ui.pages.SidebarPageId
import com.orangefish.lilcount.ui.pages.AppearancePage
import com.orangefish.lilcount.ui.pages.BookshelfPage
import com.orangefish.lilcount.ui.pages.FundPage
import com.orangefish.lilcount.ui.pages.LibraryPage
import com.orangefish.lilcount.ui.pages.MemoryPage
import com.orangefish.lilcount.ui.pages.ProposalPage
import com.orangefish.lilcount.ui.pages.SettingsPage
import com.orangefish.lilcount.ui.pages.SharePage
import com.orangefish.lilcount.ui.pages.StatsPage
import com.orangefish.lilcount.ui.pages.UpdatePage
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
/**
 * nav §1.2 方案 A 左抽屉 + nav §1.3 侧边栏 + nav §1.4 第 2 层入口页。
 *
 * 层级（低→高）：主界面 < 全屏页 < 侧边栏 / 弹层 < 确认卡 < Toast。
 * 只由 `flag.sidebar` 挂载（MainActivity），关掉即回五 tab 旧导航。
 */
class Sidebar(context: Context, private val deps: SidebarDeps) : FrameLayout(context) {
    private val nav = SidebarNav()
    private lateinit var pageHost: FrameLayout
    private lateinit var menuBtn: TextView
    private lateinit var scrim: View
    private lateinit var drawer: LinearLayout
    private lateinit var drawerBody: LinearLayout
    private lateinit var versionFooter: TextView
    private val itemRows = LinkedHashMap<SidebarPageId, LinearLayout>()
    private var currentItem: SidebarPageId? = null
    private var open = false
    private var pushing = false
    /** 全屏覆盖（抽屉展开 / 入口页）变化时通知外壳，用于显隐底部 tab 栏；不改开合逻辑。 */
    var onOverlayChanged: ((Boolean) -> Unit)? = null
    private var drawerWidth = 0
    private var safeTop = 0
    private var safeBottom = 0
    private var downX = 0f
    private var downY = 0f
    private var tracking = false
    private var dragging = false
    private var velocity: VelocityTracker? = null
    private var regOverlay: BackDispatcher.Registration? = null
    private var regPage: BackDispatcher.Registration? = null
    private val confirmQueue = ArrayDeque<ConfirmCardData>()
    private var confirmSheet: ConfirmCard? = null
    private var currentConfirm: ConfirmCardData? = null
    init {
        setBackgroundColor(0x00000000)
        pageHost = FrameLayout(context).apply { visibility = View.GONE }
        addView(pageHost, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        menuBtn = TextView(context).apply {
            text = "≡"
            applyFont(T.font.title, T.color.ink)
            gravity = Gravity.CENTER
            contentDescription = "打开侧边栏"
            setBackground(rounded(context.color(T.color.surface), context.dp(T.radius.chip).toFloat()))
            isClickable = true
            elevation = context.dp(T.space.xs).toFloat()
            setOnClickListener { openDrawer() }
        }
        addView(menuBtn, LayoutParams(context.dp(T.size.touch), context.dp(T.size.touch),
            Gravity.TOP or Gravity.START).apply {
            topMargin = context.dp(T.space.s)
            leftMargin = context.dp(T.space.l)
        })
        scrim = View(context).apply {
            setBackgroundColor(context.color(T.color.scrim))
            alpha = 0f
            visibility = View.GONE
            contentDescription = "关闭侧边栏"
            setOnClickListener { closeDrawer() }
        }
        addView(scrim, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        drawer = buildDrawer()
        addView(drawer, LayoutParams(context.dp(T.size.sidebar), LayoutParams.MATCH_PARENT).apply {
            gravity = Gravity.START
        })
        drawer.visibility = View.GONE
        setOnApplyWindowInsetsListener { _, insets ->
            safeTop = insets.topPx()
            safeBottom = insets.bottomPx()
            applyInsets()
            insets
        }
        addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> applyInsets() }
        post { registerBack() }
    }
    /* ---------------- 侧边栏本体 ---------------- */
    private fun buildDrawer(): LinearLayout {
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(context.color(T.color.surface))
        }
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val p = context.dp(T.space.l)
            setPadding(p, 0, p, p)
        }
        header.addView(TextView(context).apply {
            text = "LilCount"
            applyFont(T.font.title, T.color.ink)
        })
        header.addView(TextView(context).apply {
            text = "本地 · 私有"
            applyFont(T.font.caption, T.color.ink3)
            setPadding(0, context.dp(T.space.xs), 0, 0)
        })
        column.addView(header, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        val scroll = ScrollView(context).apply {
            overScrollMode = View.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = false
        }
        drawerBody = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(drawerBody, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        column.addView(scroll, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        versionFooter = TextView(context).apply {
            text = "v${deps.versionName} (${deps.versionCode})"
            applyFont(T.font.micro, T.color.ink3)
            val p = context.dp(T.space.l)
            setPadding(p, context.dp(T.space.m), p, context.dp(T.space.l))
        }
        column.addView(versionFooter, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        val groups = SidebarPageId.drawer().groupBy { it.group }
        for ((group, ids) in groups) {
            drawerBody.addView(TextView(context).apply {
                text = group
                applyFont(T.font.micro, T.color.ink3)
                val p = context.dp(T.space.l)
                setPadding(p, context.dp(T.space.l), p, context.dp(T.space.s))
            })
            for (id in ids) {
                val row = buildItem(id)
                itemRows[id] = row
                drawerBody.addView(row, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, context.dp(T.size.row)))
            }
        }
        return column
    }
    private fun buildItem(id: SidebarPageId): LinearLayout {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val p = context.dp(T.space.l)
            setPadding(p, 0, p, 0)
            isClickable = true
            contentDescription = id.title
            setOnClickListener { openPage(id) }
        }
        val icon = ImageView(context).apply {
            setImageResource(iconOf(id))
            setColorFilter(context.color(T.color.ink2))
            contentDescription = null
        }
        row.addView(icon, LinearLayout.LayoutParams(context.dp(T.size.icon), context.dp(T.size.icon))
            .apply { marginEnd = context.dp(T.space.m) })
        row.addView(TextView(context).apply {
            text = id.title
            applyFont(T.font.body, T.color.ink)
        }, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        return row
    }
    private fun iconOf(id: SidebarPageId): Int = when (id) {
        SidebarPageId.STATS -> R.drawable.ic_cat_chart
        SidebarPageId.FUND -> R.drawable.ic_cat_wallet
        SidebarPageId.BOOKS -> R.drawable.ic_cat_home
        SidebarPageId.SHARE -> R.drawable.ic_cat_fun
        SidebarPageId.PROPOSAL -> R.drawable.ic_cat_receipt
        SidebarPageId.MEMORY -> R.drawable.ic_cat_shield
        SidebarPageId.LIBRARY -> R.drawable.ic_cat_daily
        SidebarPageId.APPEARANCE -> R.drawable.ic_cat_other
        SidebarPageId.SETTINGS -> R.drawable.ic_cat_ride
        SidebarPageId.UPDATE -> R.drawable.ic_right
    }
    private fun applyInsets() {
        (menuBtn.layoutParams as? LayoutParams)?.let {
            it.topMargin = safeTop + context.dp(T.space.s)
            it.leftMargin = context.dp(T.space.l)
            menuBtn.layoutParams = it
        }
        drawer.setPadding(0, safeTop, 0, 0)
        versionFooter.setPadding(context.dp(T.space.l), context.dp(T.space.m),
            context.dp(T.space.l), safeBottom + context.dp(T.space.l))
    }
    private fun refreshHighlight() {
        for ((id, row) in itemRows) {
            val on = id == currentItem
            row.setBackgroundColor(if (on) context.color(T.color.surface2) else 0x00000000)
            val marker = row.getChildAt(0)
            if (on) {
                if (marker !is View || marker.contentDescription != "meter") {
                    val meter = View(context).apply {
                        contentDescription = "meter"
                        setBackgroundColor(context.color(T.color.accent))
                    }
                    row.addView(meter, 0, LinearLayout.LayoutParams(context.dp(T.size.meter), LayoutParams.MATCH_PARENT))
                }
            } else {
                val first = row.getChildAt(0)
                if (first is View && first.contentDescription == "meter") row.removeViewAt(0)
            }
        }
    }
    /* ---------------- 开合 ---------------- */
    private fun contentSiblings(block: (View) -> Unit) {
        val parent = parent as? ViewGroup ?: return
        for (i in 0 until parent.childCount) {
            val v = parent.getChildAt(i)
            if (v !== this) block(v)
        }
    }
    fun openDrawer() {
        if (open || nav.size() > 0) return
        open = true
        notifyOverlay()
        drawer.visibility = View.VISIBLE
        scrim.visibility = View.VISIBLE
        drawer.translationX = -drawerWidth.toFloat()
        val duration = context.motionDuration(T.motion.drawer)
        drawer.animate().translationX(0f).setDuration(duration).setInterpolator(context.spring()).start()
        scrim.animate().alpha(1f).setDuration(duration).setInterpolator(context.spring()).start()
        contentSiblings { v ->
            v.animate().translationX(-width * 0.06f).scaleX(0.94f).scaleY(0.94f)
                .setDuration(duration).setInterpolator(context.spring()).start()
        }
    }
    fun closeDrawer(after: (() -> Unit)? = null) {
        if (!open) {
            after?.invoke()
            return
        }
        open = false
        notifyOverlay()
        val duration = context.motionDuration(T.motion.drawer)
        drawer.animate().translationX(-drawerWidth.toFloat()).setDuration(duration)
            .setInterpolator(context.spring()).withEndAction {
                if (!open) drawer.visibility = View.GONE
            }.start()
        scrim.animate().alpha(0f).setDuration(duration).setInterpolator(context.spring())
            .withEndAction {
                if (!open) scrim.visibility = View.GONE
                after?.invoke()
            }.start()
        contentSiblings { v ->
            v.animate().translationX(0f).scaleX(1f).scaleY(1f)
                .setDuration(duration).setInterpolator(context.spring()).start()
        }
    }
    fun isDrawerOpen(): Boolean = open
    private fun notifyOverlay() {
        onOverlayChanged?.invoke(open || nav.size() > 0)
    }
    /* ---------------- 页面栈（nav §1.4 第 2 层） ---------------- */
    fun openPage(id: SidebarPageId) {
        if (pushing) return
        val push = {
            pushing = false
            val page = createPage(context, deps, id)
            page.onBack = { popPage() }
            page.onOpenPage = { next -> openPage(next) }
            nav.push(id)
            currentItem = id
            pageHost.addView(page, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            pageHost.visibility = View.VISIBLE
            menuBtn.visibility = View.GONE
            refreshHighlight()
            notifyOverlay()
            page.attach()
        }
        if (open) {
            pushing = true
            closeDrawer(push)
        } else {
            push()
        }
    }
    /** 返回第 2 层：pop 回来源页 / 来源 tab；栈空时只隐藏页面，主界面原样保留。 */
    fun popPage(): Boolean {
        if (nav.isEmpty()) return false
        nav.pop()
        if (pageHost.childCount > 0) pageHost.removeViewAt(pageHost.childCount - 1)
        currentItem = nav.current()
        if (nav.isEmpty()) {
            pageHost.visibility = View.GONE
            menuBtn.visibility = View.VISIBLE
        } else {
            (pageHost.getChildAt(pageHost.childCount - 1) as? SidebarPage)?.reload()
        }
        notifyOverlay()
        refreshHighlight()
        return true
    }
    /** M5：主题重载（recreate）前保存当前页面栈 key 列表。 */
    fun currentStack(): List<String> = nav.toList().map { it.key }
    /** M5：重建后恢复页面栈（只 attach 顶层，下层保留视图等 pop 时 reload 并补 TopBar）。 */
    fun restoreStack(keys: List<String>) {
        val ids = keys.mapNotNull { SidebarPageId.byKey(it) }
        if (ids.isEmpty()) return
        nav.clear()
        pageHost.removeAllViews()
        for (id in ids) {
            val page = createPage(context, deps, id)
            page.onBack = { popPage() }
            page.onOpenPage = { next -> openPage(next) }
            nav.push(id)
            pageHost.addView(page, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        }
        currentItem = nav.current()
        pageHost.visibility = View.VISIBLE
        menuBtn.visibility = View.GONE
        refreshHighlight()
        notifyOverlay()
        (pageHost.getChildAt(pageHost.childCount - 1) as? SidebarPage)?.attach()
    }
    /** C1：清空所有数据后关闭抽屉 / 清空页面栈与内存确认卡，避免旧页面残留旧数据。 */
    fun closeAllPages() {
        if (open) closeDrawer()
        nav.clear()
        pageHost.removeAllViews()
        pageHost.visibility = View.GONE
        menuBtn.visibility = View.VISIBLE
        currentItem = null
        confirmQueue.clear()
        confirmSheet?.dismiss()
        confirmSheet = null
        currentConfirm = null
        refreshHighlight()
        notifyOverlay()
    }
    /** 运行时权限回执转发给栈顶页面（从后往前第一个消费的）。 */
    fun onPermissionResult(requestCode: Int, grantResults: IntArray): Boolean {
        for (i in pageHost.childCount - 1 downTo 0) {
            val p = pageHost.getChildAt(i) as? SidebarPage ?: continue
            if (p.onPermissionResult(requestCode, grantResults)) return true
        }
        return false
    }
    /** 导入 / 数据变化后刷新当前页（不重开抽屉）。 */
    fun onContentChanged() {
        val current = pageHost.getChildAt(pageHost.childCount - 1) as? SidebarPage ?: return
        current.reload()
    }
    /** 深链冷启动：Intent 带 `page=<key>` 时挂载后直接开该页，不丢页。 */
    fun openFromIntent(intent: Intent?) {
        val key = intent?.getStringExtra("page") ?: return
        val id = SidebarPageId.byKey(key) ?: return
        post { openPage(id) }
    }
    /* ---------------- 返回栈注册 ---------------- */
    private fun registerBack() {
        regOverlay = BackDispatcher.register(BackDispatcher.LEVEL_OVERLAY) {
            when {
                confirmSheet?.isOpen == true -> {
                    confirmSheet?.onBack() ?: true
                }
                pageHost.childCount > 0 && (pageHost.getChildAt(pageHost.childCount - 1) as? SidebarPage)?.onBackFromSheet() == true -> true
                open -> {
                    closeDrawer()
                    true
                }
                else -> false
            }
        }
        regPage = BackDispatcher.register(BackDispatcher.LEVEL_PAGE) { popPage() }
    }
    /* ---------------- 确认卡（删书 / 方案 / 记忆共用） ---------------- */
    fun onAgentConfirm(json: String) {
        val data = parseConfirm(json) ?: return
        if (currentConfirm?.cardId == data.cardId) return
        if (confirmQueue.any { it.cardId == data.cardId }) return
        val total = (if (currentConfirm == null) 0 else 1) + confirmQueue.size
        if (total >= 3) {
            Toast.show(this, "最多 3 张待确认卡")
            return
        }
        confirmQueue.addLast(data)
        if (currentConfirm == null) showNextConfirm()
    }
    private fun showNextConfirm() {
        val next = confirmQueue.removeFirstOrNull() ?: return
        currentConfirm = next
        if (confirmSheet == null) {
            confirmSheet = ConfirmCard(
                host = this,
                onResolve = { card, button -> resolveConfirm(card, button) },
                onClosed = {
                    confirmSheet = null
                    currentConfirm = null
                    onContentChanged()
                    postDelayed({ if (currentConfirm == null) showNextConfirm() }, T.motion.base)
                }
            )
        }
        confirmSheet?.show(next, confirmQueue.size)
    }
    private fun resolveConfirm(card: ConfirmCardData, button: String) {
        confirmSheet?.setSubmitting()
        val result = try { deps.onConfirmAgent(card.cardId, button) } catch (e: Throwable) { "__ERR__" + e.message }
        if (result.startsWith("ERROR") || result.startsWith("__ERR__")) {
            confirmSheet?.setFailed(result.substringAfter(':', "没处理成功，再试一次").trim())
        } else {
            confirmSheet?.setDone()
        }
    }
    private fun parseConfirm(json: String): ConfirmCardData? = try {
        val o = JSONObject(json)
        val cardId = o.optString("cardId", "")
        if (cardId.isEmpty()) null else {
            val buttons = ArrayList<ConfirmButton>()
            val arr = o.optJSONArray("buttons") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val b = arr.optJSONObject(i) ?: continue
                buttons.add(ConfirmButton(
                    b.optString("id", ""),
                    b.optString("label", b.optString("id", "")),
                    b.optString("style", "") == "primary"
                ))
            }
            ConfirmCardData(
                cardId,
                o.optString("kind", ""),
                o.optString("title", "确认一下"),
                o.optString("diff", ""),
                o.optString("reason", ""),
                o.optString("source", ""),
                buttons,
                o.optString("runId", "")
            )
        }
    } catch (_: Throwable) {
        null
    }
    /* ---------------- 手势（nav §1.5：左缘 edge 内横滑） ---------------- */
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        drawerWidth = min((w * 0.84f).toInt(), context.dp(T.size.sidebar))
        (drawer.layoutParams as? LayoutParams)?.let {
            it.width = drawerWidth
            drawer.layoutParams = it
        }
        if (!open) drawer.translationX = -drawerWidth.toFloat()
    }
    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (open || nav.size() > 0) return false
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x
                downY = ev.y
                tracking = ev.x <= context.dp(T.size.edge)
                dragging = false
                return false
            }
            MotionEvent.ACTION_MOVE -> {
                if (!tracking) return false
                val dx = ev.x - downX
                val dy = ev.y - downY
                if (!dragging && dx > context.dp(T.gesture.slop) && abs(dx) > abs(dy)) {
                    dragging = true
                    startDrag()
                    return true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> tracking = false
        }
        return false
    }
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (open || nav.size() > 0) return false
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (ev.x > context.dp(T.size.edge)) return false
                downX = ev.x
                downY = ev.y
                tracking = true
                dragging = false
                velocity?.recycle()
                velocity = VelocityTracker.obtain().also { it.addMovement(ev) }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!tracking) return false
                velocity?.addMovement(ev)
                val dx = ev.x - downX
                val dy = ev.y - downY
                if (!dragging && dx > context.dp(T.gesture.slop) && abs(dx) > abs(dy)) {
                    dragging = true
                    startDrag()
                }
                if (dragging) {
                    drawer.translationX = (-drawerWidth + max(0f, dx)).coerceIn(-drawerWidth.toFloat(), 0f)
                    scrim.alpha = ((drawer.translationX + drawerWidth) / drawerWidth).coerceIn(0f, 1f)
                    return true
                }
                if (abs(dy) > context.dp(T.gesture.scrollDetach) && abs(dy) > abs(dx)) {
                    tracking = false
                    velocity?.recycle()
                    velocity = null
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                velocity?.addMovement(ev)
                velocity?.computeCurrentVelocity(1000)
                val vx = velocity?.xVelocity ?: 0f
                velocity?.recycle()
                velocity = null
                val shouldOpen = dragging && (drawer.translationX > -drawerWidth * 0.6f || vx > context.dp(T.gesture.fling))
                tracking = false
                dragging = false
                if (shouldOpen) {
                    open = true
                    notifyOverlay()
                    drawer.visibility = View.VISIBLE
                    scrim.visibility = View.VISIBLE
                    drawer.animate().translationX(0f).setDuration(context.motionDuration(T.motion.drawer))
                        .setInterpolator(context.spring()).start()
                    scrim.animate().alpha(1f).setDuration(context.motionDuration(T.motion.drawer))
                        .setInterpolator(context.spring()).start()
                } else {
                    drawer.animate().translationX(-drawerWidth.toFloat())
                        .setDuration(context.motionDuration(T.motion.drawer))
                        .setInterpolator(context.spring()).withEndAction { if (!open) drawer.visibility = View.GONE }.start()
                    scrim.animate().alpha(0f).setDuration(context.motionDuration(T.motion.drawer))
                        .setInterpolator(context.spring()).withEndAction { if (!open) scrim.visibility = View.GONE }.start()
                }
                return true
            }
        }
        return true
    }
    private fun startDrag() {
        drawer.visibility = View.VISIBLE
        scrim.visibility = View.VISIBLE
        scrim.alpha = 0f
    }
    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        regOverlay?.cancel()
        regPage?.cancel()
        regOverlay = null
        regPage = null
        confirmSheet?.dismiss()
        confirmSheet = null
        nav.clear()
    }
    private fun createPage(ctx: Context, deps: SidebarDeps, id: SidebarPageId): SidebarPage = when (id) {
        SidebarPageId.STATS -> StatsPage(ctx, deps)
        SidebarPageId.FUND -> FundPage(ctx, deps)
        SidebarPageId.BOOKS -> BookshelfPage(ctx, deps)
        SidebarPageId.SHARE -> SharePage(ctx, deps)
        SidebarPageId.PROPOSAL -> ProposalPage(ctx, deps)
        SidebarPageId.MEMORY -> MemoryPage(ctx, deps)
        SidebarPageId.LIBRARY -> LibraryPage(ctx, deps)
        SidebarPageId.APPEARANCE -> AppearancePage(ctx, deps)
        SidebarPageId.SETTINGS -> SettingsPage(ctx, deps)
        SidebarPageId.UPDATE -> UpdatePage(ctx, deps)
    }
}
