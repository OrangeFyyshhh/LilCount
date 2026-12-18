package com.orangefish.lilcount.ui.pages
import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.orangefish.lilcount.DataStore
import com.orangefish.lilcount.R
import com.orangefish.lilcount.ui.AutoFitTextView
import com.orangefish.lilcount.ui.FontToken
import com.orangefish.lilcount.ui.StateView
import com.orangefish.lilcount.ui.T
import com.orangefish.lilcount.ui.Toast
import com.orangefish.lilcount.ui.applyFont
import com.orangefish.lilcount.ui.bottomPx
import com.orangefish.lilcount.ui.clamp
import com.orangefish.lilcount.ui.color
import com.orangefish.lilcount.ui.dp
import com.orangefish.lilcount.ui.hairline
import com.orangefish.lilcount.ui.rounded
import com.orangefish.lilcount.ui.topPx
import org.json.JSONArray
import org.json.JSONObject
/** 九个侧边栏入口（nav §1.1）。`inDrawer=false` 的是入口页内部的次级页。 */
enum class SidebarPageId(val key: String, val title: String, val group: String, val inDrawer: Boolean = true) {
    STATS("stats", "统计", "数据"),
    FUND("fund", "查询", "数据"),
    BOOKS("books", "书架", "数据"),
    SHARE("share", "分享卡", "数据"),
    PROPOSAL("proposal", "方案", "agent"),
    MEMORY("memory", "记忆", "agent"),
    LIBRARY("library", "知识库", "agent"),
    APPEARANCE("appearance", "外观", "系统"),
    SETTINGS("settings", "设置", "系统"),
    UPDATE("update", "更新", "系统", inDrawer = false);
    companion object {
        fun byKey(key: String): SidebarPageId? = values().firstOrNull { it.key == key }
        fun drawer(): List<SidebarPageId> = values().filter { it.inDrawer }
    }
}
/**
 * 入口页栈（nav §1.3 / §1.4 第 2 层）：侧边栏本身不进栈，只有从它推开的页面进栈。
 * 纯 Kotlin，便于 JVM 单测；View 侧只把结果挂到 BackDispatcher 的 LEVEL_PAGE。
 */
class SidebarNav {
    private val stack = ArrayList<SidebarPageId>()
    fun push(id: SidebarPageId): Boolean {
        if (stack.lastOrNull() == id) return false
        stack.add(id)
        return true
    }
    fun pop(): SidebarPageId? {
        if (stack.isEmpty()) return null
        return stack.removeAt(stack.size - 1)
    }
    fun current(): SidebarPageId? = stack.lastOrNull()
    fun size(): Int = stack.size
    fun isEmpty(): Boolean = stack.isEmpty()
    fun clear() = stack.clear()
    fun contains(id: SidebarPageId): Boolean = stack.contains(id)
    fun toList(): List<SidebarPageId> = stack.toList()
}
/**
 * 壳交给侧边栏的全部依赖（split §2：W3 不新增数据接口）。
 * 数据读写仍走既有 [DataStore]；页面不持有 Activity，也不直接碰 agent 运行时。
 */
class SidebarDeps @JvmOverloads constructor(
    val store: DataStore?,
    val versionName: String,
    val versionCode: Int,
    /** 书架「导入」→ 壳里的系统文件选择器。 */
    val onPickBook: () -> Unit = {},
    /** 书架列表 / 章节读取：BookStore 是包内可见，只能由壳转发。 */
    val listBooks: () -> String = { "[]" },
    val readChapter: (String, String, Int, Int) -> String = { _, _, _, _ -> "" },
    /** 知识库「重试 / 重建」→ 壳里的后台索引入队。 */
    val enqueueIndex: (String) -> Unit = {},
    /** 设置页「导入」→ 壳开系统文件选择器，读回文本后回给页面。 */
    val onPickData: ((String) -> Unit) -> Unit = { cb -> cb("") },
    /** 删书 → 壳里的 `agentBookDeleteCard`，确认卡经 [Sidebar.onAgentConfirm] 回来。 */
    val onRequestBookDelete: (String, String) -> Unit = { _, _ -> },
    /** 确认卡按钮 → `agent.confirm(cardId, button)`。 */
    val onConfirmAgent: (String, String) -> String = { _, _ -> "__ERR__" },
    /** 更新：壳持有 UpdateManager（其方法包内可见），页面只画状态。 */
    val updateCheck: () -> String = { "__ERR__noupdater" },
    val updateDownload: (String) -> String = { "__ERR__noupdater" },
    val updateState: () -> String = { "" },
    val updateCancel: () -> String = { "__ERR__noupdater" },
    val updateInstall: () -> String = { "__ERR__noupdater" },
    val updatePermission: () -> String = { "__ERR__noupdater" },
    /** 阅读器：书架详情 → 壳里的全屏 ReaderScreen（chapter < 0 = 接着上次读）。 */
    val onOpenReader: (String, Int) -> Unit = { _, _ -> },
    /** 分享卡：设置页「生成分享卡」→ 壳里的全屏 ShareCardScreen。 */
    val onOpenShare: () -> Unit = {},
    /** 更新页忽略 / 恢复提醒 → 壳写回 WebView localStorage（null = 清除）。 */
    val onUpdateIgnored: (String?) -> Unit = {},
    /** 方案页内联 diff：读 agent 待处理确认卡快照（默认读 CardRegistry 内存卡）。 */
    val pendingCards: () -> String = { com.orangefish.lilcount.agent.CardRegistry.pendingJson() },
    /** 记忆详情来源跳转：→ 壳里的 agent tab 定位到该轮（返回 false = 当前壳不支持）。 */
    val onOpenAgentTurn: (String, Int) -> Boolean = { _, _ -> false }
) {
    /** C1：清空成功后的壳收尾（切账本空态 + 清 agent / 确认卡 / 侧边栏内存态）；null 时页面内回退。 */
    var onDataCleared: (() -> Unit)? = null
}
/**
 * 入口页骨架（sidebar §1）：TopBar（返回 + 标题 + 可选动作）、可滚动 Content、StateHost 四态。
 * 页面自己只填内容；间距 / 圆角 / 字号全部取 [T]。
 */
abstract class SidebarPage(
    context: Context,
    protected val deps: SidebarDeps,
    protected val pageTitle: String
) : FrameLayout(context) {
    protected val c: Context get() = context
    protected lateinit var topBar: LinearLayout
    protected lateinit var contentScroll: ScrollView
    protected lateinit var content: LinearLayout
    protected lateinit var stateHost: StateView
    private var safeTop = 0
    private var safeBottom = 0
    private var firstLoad = true
    private var stateKey = ""
    var onBack: (() -> Unit)? = null
    var onOpenPage: ((SidebarPageId) -> Unit)? = null
    /** 页面自己开的底部弹层先关（nav §1.4 第 1 层），由 Sidebar 的返回层转发。 */
    open fun onBackFromSheet(): Boolean = false
    /** 导出权限等页面级运行时权限回执；返回 true 表示已消费。 */
    open fun onPermissionResult(requestCode: Int, grantResults: IntArray): Boolean = false
    init {
        setBackgroundColor(c.color(T.color.bg))
        val column = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        addView(column, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        topBar = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = c.dp(T.size.touch)
        }
        column.addView(topBar, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        val body = FrameLayout(c)
        column.addView(body, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        contentScroll = ScrollView(c).apply {
            isFillViewport = false
            overScrollMode = View.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = false
        }
        content = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        contentScroll.addView(content, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        body.addView(contentScroll, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        stateHost = StateView(c).apply { visibility = View.GONE }
        body.addView(stateHost, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        setOnApplyWindowInsetsListener { _, insets ->
            safeTop = insets.topPx()
            safeBottom = insets.bottomPx()
            applyMetrics()
            insets
        }
        addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> applyMetrics() }
    }
    private fun applyMetrics() {
        val width = width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
        val density = resources.displayMetrics.density
        val side = if (width / density <= 360f) T.space.m else T.space.l
        val horizontal = c.dp(side)
        val maxContent = c.dp(T.size.contentMax)
        val extra = ((width - maxContent) / 2).coerceAtLeast(0)
        topBar.setPadding(horizontal + extra, safeTop + c.dp(T.space.s), horizontal + extra, c.dp(T.space.s))
        content.setPadding(horizontal + extra, c.dp(T.space.m), horizontal + extra,
            safeBottom + c.dp(T.space.xxl))
        stateHost.setPadding(horizontal, safeTop + c.dp(T.space.l), horizontal, safeBottom + c.dp(T.space.xxl))
    }
    /** 第一次进入时加载；再次进入（从次级页返回）刷新一次（sidebar §1 通用规则）。 */
    fun attach() {
        if (firstLoad) {
            firstLoad = false
            buildTopBar()
            load()
        } else {
            reload()
        }
    }
    fun reload() {
        if (firstLoad) {
            /* C2：重建后的下层页面首次返回（popPage → reload）也要补完整 TopBar，不能只有内容。 */
            firstLoad = false
            buildTopBar()
            load()
            return
        }
        if (isAttachedToWindow) load()
    }
    protected abstract fun load()
    private fun buildTopBar() {
        val back = ImageView(c).apply {
            setImageResource(R.drawable.ic_left)
            setColorFilter(c.color(T.color.ink2))
            val p = c.dp(T.space.m)
            setPadding(p, p, p, p)
            contentDescription = "返回"
            isClickable = true
            setOnClickListener { onBack?.invoke() }
        }
        topBar.addView(back, LinearLayout.LayoutParams(c.dp(T.size.touch), c.dp(T.size.touch)))
        val title = tv(pageTitle, T.font.title, T.color.ink)
        topBar.addView(title, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        topBarAction()?.let { topBar.addView(it) }
    }
    protected open fun topBarAction(): View? = null
    /* ---------------- 四态 ---------------- */
    protected fun showContent() {
        stateKey = "content"
        stateHost.visibility = View.GONE
        contentScroll.visibility = View.VISIBLE
    }
    protected fun showLoading() {
        if (stateKey == "loading") return
        stateKey = "loading"
        contentScroll.visibility = View.GONE
        stateHost.visibility = View.VISIBLE
        stateHost.showLoading()
    }
    protected fun showEmpty(title: String, desc: String, action: String? = null, onAction: (() -> Unit)? = null) {
        stateKey = "empty:$title"
        contentScroll.visibility = View.GONE
        stateHost.visibility = View.VISIBLE
        stateHost.showEmpty(title, desc, action, onAction)
    }
    protected fun showError(reason: String, retry: () -> Unit) {
        stateKey = "error:$reason"
        contentScroll.visibility = View.GONE
        stateHost.visibility = View.VISIBLE
        stateHost.showError(reason, retry)
    }
    /* ---------------- 通用控件 ---------------- */
    protected fun tv(text: String, font: FontToken, colorRes: Int, numeric: Boolean = false): TextView =
        TextView(c).apply {
            this.text = text
            applyFont(font, colorRes, numeric)
        }
    protected fun amount(text: String, font: FontToken, colorRes: Int): AutoFitTextView =
        AutoFitTextView(c, T.font.caption.sizeSp).apply {
            this.text = text
            applyFont(font, colorRes, true)
        }
    protected fun card(padding: Float = T.space.l): LinearLayout =
        LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setBackground(rounded(c.color(T.color.surface), c.dp(T.radius.card).toFloat()))
            val p = c.dp(padding)
            setPadding(p, p, p, p)
        }
    protected fun addCard(block: LinearLayout.() -> Unit): LinearLayout {
        val v = card()
        v.block()
        content.addView(v, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
            .apply { bottomMargin = c.dp(T.space.m) })
        return v
    }
    protected fun sectionLabel(text: String, top: Float = T.space.l) {
        content.addView(tv(text, T.font.micro, T.color.ink3),
            LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
                .apply { topMargin = c.dp(top); bottomMargin = c.dp(T.space.s) })
    }
    protected fun divider(margin: Float = 0f) {
        content.addView(View(c).apply { setBackgroundColor(c.color(T.color.sep)) },
            LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, c.hairline())
                .apply { topMargin = c.dp(margin); bottomMargin = c.dp(margin) })
    }
    protected fun primaryButton(label: String, action: () -> Any?): TextView =
        tv(label, T.font.body, T.color.onAccent).apply {
            gravity = Gravity.CENTER
            minimumHeight = c.dp(T.size.touch)
            setBackground(rounded(c.color(T.color.accent), c.dp(T.radius.pill).toFloat()))
            isClickable = true
            contentDescription = label
            setOnClickListener { action() }
        }
    protected fun secondaryButton(label: String, danger: Boolean = false, action: () -> Any?): TextView =
        tv(label, T.font.body, if (danger) T.color.danger else T.color.ink).apply {
            gravity = Gravity.CENTER
            minimumHeight = c.dp(T.size.touch)
            setBackground(rounded(c.color(T.color.surface2), c.dp(T.radius.pill).toFloat()))
            isClickable = true
            contentDescription = label
            setOnClickListener { action() }
        }
    protected fun actionRow(vararg buttons: View) {
        val row = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL }
        for (b in buttons) {
            row.addView(b, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginEnd = c.dp(T.space.s) })
        }
        content.addView(row, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
            .apply { topMargin = c.dp(T.space.s); bottomMargin = c.dp(T.space.m) })
    }
    protected fun keyValueRow(key: String, value: String, valueColor: Int = T.color.ink): LinearLayout =
        LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = c.dp(T.size.touch)
            addView(tv(key, T.font.body, T.color.ink2), LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            addView(tv(value, T.font.body, valueColor), LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        }
    protected fun toggleRow(title: String, sub: String, checked: Boolean, onChange: (Boolean) -> Unit): LinearLayout {
        var on = checked
        val row = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = c.dp(T.size.touch)
            setPadding(0, c.dp(T.space.s), 0, c.dp(T.space.s))
        }
        val col = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        col.addView(tv(title, T.font.body, T.color.ink))
        if (sub.isNotEmpty()) col.addView(tv(sub, T.font.caption, T.color.ink3))
        row.addView(col, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        val switch = tv(if (on) "开" else "关", T.font.caption, if (on) T.color.onAccent else T.color.ink2).apply {
            gravity = Gravity.CENTER
            val ph = c.dp(T.space.m)
            val pv = c.dp(T.space.xs)
            setPadding(ph, pv, ph, pv)
            minimumWidth = c.dp(T.space.xxl + T.space.xl)
            setBackground(rounded(c.color(if (on) T.color.accent else T.color.surface3), c.dp(T.radius.pill).toFloat()))
            contentDescription = title
            isClickable = true
        }
        switch.setOnClickListener {
            on = !on
            switch.text = if (on) "开" else "关"
            switch.setTextColor(c.color(if (on) T.color.onAccent else T.color.ink2))
            switch.setBackground(rounded(c.color(if (on) T.color.accent else T.color.surface3), c.dp(T.radius.pill).toFloat()))
            onChange(on)
        }
        row.addView(switch, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        return row
    }
    protected fun segmented(labels: List<String>, selected: Int, onSelect: (Int) -> Unit): LinearLayout {
        val row = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackground(rounded(c.color(T.color.surface2), c.dp(T.radius.chip).toFloat()))
            val p = c.dp(T.space.xs)
            setPadding(p, p, p, p)
        }
        for (i in labels.indices) {
            val on = i == selected
            val cell = tv(labels[i], T.font.caption, if (on) T.color.onAccent else T.color.ink2).apply {
                gravity = Gravity.CENTER
                minimumHeight = c.dp(T.size.touch - T.space.s)
                setBackground(rounded(c.color(if (on) T.color.accent else T.color.surface2), c.dp(T.radius.chip).toFloat()))
                isClickable = true
                contentDescription = labels[i]
                setOnClickListener { onSelect(i) }
            }
            row.addView(cell, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        }
        return row
    }
    protected fun chip(text: String, colorRes: Int = T.color.surface2, textColor: Int = T.color.ink2): TextView =
        tv(text, T.font.micro, textColor).apply {
            val ph = c.dp(T.space.s)
            val pv = c.dp(T.space.xs)
            setPadding(ph, pv, ph, pv)
            setBackground(rounded(c.color(colorRes), c.dp(T.radius.pill).toFloat()))
        }
    protected fun bar(value: Float, colorRes: Int, height: Float = T.space.s): View {
        val track = FrameLayout(c).apply {
            setBackground(rounded(c.color(T.color.surface2), c.dp(height / 2).toFloat()))
        }
        val fill = View(c).apply {
            setBackground(rounded(c.color(colorRes), c.dp(height / 2).toFloat()))
            layoutParams = LayoutParams(0, c.dp(height))
        }
        track.addView(fill)
        track.post {
            val w = (track.width * clamp(value, 0f, 1f)).toInt()
            fill.layoutParams = FrameLayout.LayoutParams(w, c.dp(height))
        }
        return track
    }
    /* ---------------- 数据 ---------------- */
    protected fun snapshot(): JSONObject? = try {
        deps.store?.snapshot()?.let { JSONObject(it) }
    } catch (_: Throwable) {
        null
    }
    protected fun sql(query: String): String =
        deps.store?.sqlQuery(query) ?: "ERROR E_DENY: 数据层未就绪"
    /** 只读查询的轻量解码：成功返回列名 + 行，失败返回 null。 */
    protected fun query(sql: String): Pair<List<String>, List<List<String>>>? {
        val raw = sql(sql)
        if (raw.startsWith("ERROR")) return null
        return try {
            val o = JSONObject(raw)
            val colsArr = o.optJSONArray("columns") ?: JSONArray()
            val rowsArr = o.optJSONArray("rows") ?: JSONArray()
            val cols = ArrayList<String>(colsArr.length())
            for (i in 0 until colsArr.length()) cols.add(colsArr.optString(i, ""))
            val rows = ArrayList<List<String>>(rowsArr.length())
            for (i in 0 until rowsArr.length()) {
                val r = rowsArr.optJSONArray(i) ?: continue
                val cells = ArrayList<String>(r.length())
                for (j in 0 until r.length()) cells.add(if (r.isNull(j)) "" else r.optString(j, ""))
                rows.add(cells)
            }
            cols to rows
        } catch (_: Throwable) {
            null
        }
    }
    protected fun writePrefs(values: JSONObject): Boolean = try {
        deps.store?.dataApply(JSONObject().put("op", "prefs.set").put("prefs", values).toString()) == "ok"
    } catch (_: Throwable) {
        false
    }
    protected fun toast(message: String) = Toast.show(this, message)
    protected fun open(id: SidebarPageId) = onOpenPage?.invoke(id)
}
