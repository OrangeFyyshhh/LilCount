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
import com.orangefish.lilcount.ColdStartUpdate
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
 * ascii-nav D2：只留全屏页宿主（pageHost）+ SidebarNav 页面栈 + 确认卡队列（抽屉与 ≡ 已删除）。
 * 层级（低→高）：主界面 < 菜单浮层 < 全屏页 < 底部弹层 < 确认卡 < Toast。
 * 只由 `flag.sidebar` 挂载（MainActivity），关掉即回五 tab 旧导航。
 */
class Sidebar(context: Context, private val deps: SidebarDeps) : FrameLayout(context) {
    private val nav = SidebarNav()
    private lateinit var pageHost: FrameLayout
    /** 全屏页可见变化时通知外壳，用于显隐底部 tab 栏。 */
    var onOverlayChanged: ((Boolean) -> Unit)? = null
    /** popPage 后页面栈清空时回调（外壳据此回 pageTab 并重开菜单浮层）。 */
    var onStackEmptied: (() -> Unit)? = null
    private var regOverlay: BackDispatcher.Registration? = null
    private var regPage: BackDispatcher.Registration? = null
    private val confirmQueue = ArrayDeque<ConfirmCardData>()
    private var confirmSheet: ConfirmCard? = null
    private var currentConfirm: ConfirmCardData? = null
    init {
        setBackgroundColor(0x00000000)
        pageHost = FrameLayout(context).apply { visibility = View.GONE }
        addView(pageHost, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        post { registerBack() }
    }
    private fun notifyOverlay() {
        onOverlayChanged?.invoke(pageHost.childCount > 0 && pageHost.visibility == View.VISIBLE)
    }
    fun isPageOpen(): Boolean = pageHost.visibility == View.VISIBLE
    fun openUpdateFromColdStart(raw: String): Boolean {
        val o = ColdStartUpdate.parse(raw) ?: return false
        val code = o.optInt("versionCode", 0)
        if (code <= deps.versionCode) return false
        val ig = ColdStartUpdate.readPrefObject(deps.store, ColdStartUpdate.PREF_IGNORED)
        if (ig != null && ig.optInt("code", 0) == code) return false
        val top = pageHost.getChildAt(pageHost.childCount - 1) as? UpdatePage
        if (top != null) {
            if (!top.seedAvailable(raw)) return false
        } else {
            openPage(SidebarPageId.UPDATE)
            val page = pageHost.getChildAt(pageHost.childCount - 1) as? UpdatePage
            if (page == null || !page.seedAvailable(raw)) { popPage(); return false }
        }
        ColdStartUpdate.writePref(deps.store, ColdStartUpdate.PREF_PROMPT, JSONObject().put("code", code).put("at", System.currentTimeMillis()))
        return true
    }
    fun onTopPageResume() { (pageHost.getChildAt(pageHost.childCount - 1) as? UpdatePage)?.let { if (it.isAttachedToWindow) it.onPageResume() } }
    fun isOverlayBusy(): Boolean = confirmSheet?.isOpen == true
    /* ---------------- 页面栈（nav §1.4 第 2 层） ---------------- */
    fun openPage(id: SidebarPageId) {
        val page = createPage(context, deps, id)
        page.onBack = { popPage() }
        page.onOpenPage = { next -> openPage(next) }
        nav.push(id)
        pageHost.addView(page, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        pageHost.visibility = View.VISIBLE
        notifyOverlay()
        page.attach()
    }
    /** 返回第 2 层：pop 一层；栈清空时隐藏页面并回调 onStackEmptied。 */
    fun popPage(): Boolean {
        if (nav.isEmpty()) return false
        nav.pop()
        if (pageHost.childCount > 0) pageHost.removeViewAt(pageHost.childCount - 1)
        if (nav.isEmpty()) {
            pageHost.visibility = View.GONE
            notifyOverlay()
            onStackEmptied?.invoke()
        } else {
            (pageHost.getChildAt(pageHost.childCount - 1) as? SidebarPage)?.reload()
            notifyOverlay()
        }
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
        pageHost.visibility = View.VISIBLE
        notifyOverlay()
        (pageHost.getChildAt(pageHost.childCount - 1) as? SidebarPage)?.attach()
    }
    /** C1：清空所有数据后清空页面栈与内存确认卡，避免旧页面残留旧数据。 */
    fun closeAllPages() {
        nav.clear()
        pageHost.removeAllViews()
        pageHost.visibility = View.GONE
        confirmQueue.clear()
        confirmSheet?.dismiss()
        confirmSheet = null
        currentConfirm = null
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
            if (pageHost.visibility != View.VISIBLE) return@register false
            val top = if (pageHost.childCount > 0)
                pageHost.getChildAt(pageHost.childCount - 1) as? SidebarPage else null
            when {
                confirmSheet?.isOpen == true -> confirmSheet?.onBack() ?: true
                top?.onBackFromSheet() == true -> true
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
    /* ---------------- 手势（已删除：无左缘抽屉） ---------------- */
    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        regOverlay?.cancel()
        regOverlay = null
        regPage?.cancel()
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
