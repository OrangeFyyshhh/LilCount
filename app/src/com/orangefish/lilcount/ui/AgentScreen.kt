package com.orangefish.lilcount.ui
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView
import com.orangefish.lilcount.R
import com.orangefish.lilcount.agent.AgentModels
import com.orangefish.lilcount.agent.AgentWiring
import com.orangefish.lilcount.agent.BookCatalog
import com.orangefish.lilcount.agent.CachedModel
import com.orangefish.lilcount.agent.Cancel
import com.orangefish.lilcount.agent.EffortLevel
import com.orangefish.lilcount.agent.QueuedMessage
import com.orangefish.lilcount.agent.QueueAction
import com.orangefish.lilcount.agent.SLOT_MAIN
import com.orangefish.lilcount.agent.WS_DEFAULT
import com.orangefish.lilcount.agent.normWorkspace
import com.orangefish.lilcount.agent.QueueEngine
import com.orangefish.lilcount.agent.UserCmd
import org.json.JSONObject
import kotlin.math.max
import kotlin.math.min
/**
 * S3 W2 · agent 对话页（core §2）：TopBar / MeterStrip / MessageList / DegradeBar / Composer / ConfirmSheet。
 * 唯一状态源是 [AgentUiState]；数据面只经既有 [AgentWiring] 桥，不新增接口。
 */
class AgentScreen @JvmOverloads constructor(
    context: Context,
    private val wiring: AgentWiring,
    private val bookDeleter: BookDeleter? = null,
    /** M1：「去设置」由壳接到侧边栏设置页；返回 false 表示 sidebar 未挂载，调用方退回 toast。 */
    private val onOpenSettings: (() -> Boolean)? = null
) : FrameLayout(context) {
    /** 书删除动作由壳提供（BookStore.delete 是包内可见，ui 子包不直调）。 */
    fun interface BookDeleter {
        fun delete(bookId: String): Boolean
    }
    private var state: AgentUiState = takeRetained()
    private val prefs by lazy { wiring.prefs }
    private val queueEngine = QueueEngine()
    private val main = Handler(Looper.getMainLooper())
    private val c: Context get() = context
    private lateinit var topBar: LinearLayout
    private lateinit var statusDot: View
    private lateinit var historyBtn: TextView
    private lateinit var newChatBtn: TextView
    private lateinit var meter: RoundMeter
    private lateinit var listArea: FrameLayout
    private lateinit var listView: ListView
    private lateinit var emptyHost: FrameLayout
    private lateinit var degradeBar: DegradeBar
    private lateinit var consentRow: LinearLayout
    private lateinit var composer: LinearLayout
    private lateinit var hint: TextView
    private lateinit var promptBar: PromptBarView
    private lateinit var queueCards: QueueCardsView
    private lateinit var backToBottom: TextView
    private var promptBooksCache: List<BookCatalog.Ref> = emptyList()
    private var promptModelsCache: List<CachedModel> = emptyList()
    private var promptConfigName: String = ""
    private var promptDefaultModel: String = ""
    private var promptDataLoaded = false
    private var promptDataKey = ""
    private val adapter = MsgAdapter()
    private var followBottom = true
    private var historyPage = 1
    private var loadingHistory = false
    private var historyGen = 0
    private var settingsGen = 0
    private var ignoredRunId: String? = null
    private var activeConfirm: ConfirmCard? = null
    private var meterSheet: BottomSheet? = null
    private var linkSheet: BottomSheet? = null
    private var historySheet: BottomSheet? = null
    private var historyHost: LinearLayout? = null
    private var historyItems: List<HistoryItem> = emptyList()
    private var historyTotal = 0
    private var historyOffset = 0
    private var historyLoading = false
    private var historyWorkspace: String = WS_DEFAULT
    private var historyWorkspaces: List<String> = listOf(WS_DEFAULT)
    private var regOverlay: BackDispatcher.Registration? = null
    private var regStream: BackDispatcher.Registration? = null
    private var regTab: BackDispatcher.Registration? = null
    private var safeTop = 0
    private var safeBottom = 0
    private var alive = true
    private var tickerScheduled = false
    private val expandedMessages = HashSet<Long>()
    private val expandedRuns = HashSet<Long>()
    private val collapsedRuns = HashSet<Long>()
    private val expandedSteps = HashSet<Long>()
    private var rows: List<AgentRow> = emptyList()
    private var builtGen = -1
    private val historyPageSize = T.size.historyPage
    private val ticker = object : Runnable {
        override fun run() {
            tickerScheduled = false
            val before = state.messages.size
            val changed = state.flushPendingToLive()
            if (state.messages.size != before) {
                refreshRows()
                if (followBottom) scrollToBottom()
            } else if (changed) {
                updateLiveBubble()
            }
            refreshThoughtElapsed()
            renderMeter()
            if (state.streaming != null) ensureTicker()
        }
    }
    init {
        setBackgroundColor(c.color(T.color.bg))
        build()
        setOnApplyWindowInsetsListener { _, insets ->
            safeTop = insets.topPx()
            safeBottom = insets.bottomPx()
            applyInsets()
            insets
        }
        post {
            registerBack()
            loadSettings()
            if (!state.historyLoaded()) loadHistory(1, older = false)
            if (state.streaming != null) ensureTicker()
        }
    }
    /** 点输入区/可点击控件以外的空白区域时收起键盘；点输入框、发送、建议 chip 等不收。 */
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN && ::promptBar.isInitialized && promptBar.input.hasFocus()) {
            val x = ev.rawX.toInt()
            val y = ev.rawY.toInt()
            val cr = Rect()
            val inComposer = ::composer.isInitialized && composer.getGlobalVisibleRect(cr) && cr.contains(x, y)
            if (!inComposer && !tapHitsClickable(this, x, y)) {
                promptBar.input.clearFocus()
                val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                imm?.hideSoftInputFromWindow(promptBar.input.windowToken, 0)
            }
        }
        return super.dispatchTouchEvent(ev)
    }
    private fun tapHitsClickable(v: View, x: Int, y: Int): Boolean {
        if (v.visibility != View.VISIBLE) return false
        val r = Rect()
        if (!v.getGlobalVisibleRect(r) || !r.contains(x, y)) return false
        if (v is ViewGroup) {
            for (i in v.childCount - 1 downTo 0) {
                if (tapHitsClickable(v.getChildAt(i), x, y)) return true
            }
            if (v is AbsListView || v is ScrollView) return false
        }
        return v.isClickable
    }
    /**
     * C2：主题重建前保留可见状态（消息 / 流式 / 仪表 / 降级 / 错误），新页构造时接回。
     * 已知限制：静态 retained 依赖旧 onDestroy 先于新 onCreate 且重建必会创建新实例（取消重建时驻留到进程结束）；
     * 旧 onDestroy 清 active 到新 onCreate 置 active 的窄窗口内，AgentSinkProxy 的流式帧会被丢弃。
     */
    fun retainForRecreate() {
        historyGen++
        settingsGen++
        loadingHistory = false
        historyLoading = false
        stopTicker()
        retained = state
    }
    /** C1：清空所有数据后重置原生对话页内存态并重新加载空历史 / 设置。 */
    fun resetAll() {
        historyGen++
        settingsGen++
        loadingHistory = false
        historyLoading = false
        historySheet?.dismiss(immediate = true)
        historySheet = null
        historyHost = null
        historyItems = emptyList()
        val rid = state.runId
        ignoredRunId = if (state.busy) rid else null
        if (state.busy && !rid.isNullOrEmpty()) runCatching { wiring.cancel(rid) }
        stopTicker()
        activeConfirm?.dismiss()
        activeConfirm = null
        meterSheet?.dismiss(immediate = true)
        meterSheet = null
        state.resetAll()
        prefs.resetSession()
        expandedMessages.clear()
        expandedRuns.clear()
        collapsedRuns.clear()
        expandedSteps.clear()
        followBottom = true
        historyPage = 1
        promptBar.setInput("")
        promptBar.closeSheet()
        backToBottom.visibility = View.GONE
        adapter.notifyDataSetChanged()
        renderAll()
        loadSettings()
        loadHistory(1, older = false)
    }
    private fun runIdOf(json: String): String = try {
        JSONObject(json).optString("runId", "")
    } catch (_: Exception) {
        ""
    }
    /* ---------------- 对外：MainActivity 只做挂载与回推转发 ---------------- */
    fun onAgentDelta(json: String) = onMain {
        if (ignoredRunId != null && runIdOf(json) == ignoredRunId) return@onMain
        val before = state.messages.size
        state.onDelta(json)
        if (state.messages.size != before) onStructureChanged()
        if (state.streaming != null) ensureTicker()
        renderComposer()
    }
    fun onAgentDone(json: String) = onMain {
        if (ignoredRunId != null && runIdOf(json) == ignoredRunId) {
            ignoredRunId = null
            return@onMain
        }
        state.onDone(json)
        adapter.notifyDataSetChanged()
        stopTicker()
        renderAll()
        val o = try { JSONObject(json) } catch (_: Exception) { null }
        val stop = o?.optString("stop", "") ?: ""
        when (stop) {
            "cancelled" -> toast("已停止")
            "timeout" -> toast("这次没等到回答")
            "limit" -> toast("这一轮工具调用太多了")
            "truncated" -> toast("回答被截断了")
        }
        val items = prefs.queue()
        state.setQueue(items)
        when (val a = queueEngine.onRunEnded(stop, items)) {
            is QueueAction.Send -> {
                val next = if (a.dequeueId != null) items.firstOrNull { it.id == a.dequeueId }
                else items.firstOrNull()
                if (next != null) dispatchQueueSend(next)
            }
            else -> {}
        }
    }
    fun onAgentConfirm(json: String) = onMain {
        if (ignoredRunId != null && runIdOf(json) == ignoredRunId) return@onMain
        val err = state.enqueueConfirm(json)
        if (err == "E_TOOMANY") {
            toast("最多 3 张待确认卡")
            return@onMain
        }
        if (activeConfirm == null) showNextConfirm()
    }
    fun onAgentDegraded(json: String) = onMain {
        if (ignoredRunId != null && runIdOf(json) == ignoredRunId) return@onMain
        state.onDegraded(json)
        renderDegrade()
        renderComposer()
    }
    fun isShowing(): Boolean = visibility == VISIBLE
    fun hideToLedger() {
        visibility = GONE
    }
    /**
     * 每次切到 agent tab 都进 tab 语义（记忆衰减 + 补推确认卡，spec §8.3 / M7）。
     * M7 选项二：确认卡由壳的全局承载「到达即推」，不再依赖 tab 可见性；这里仍补推本地队列兜底。
     */
    fun onShown() {
        Thread { runCatching { wiring.onTabOpen() } }.apply { isDaemon = true }.start()
        loadSettings()
        if (activeConfirm == null) showNextConfirm()
    }
    /** M6：确认卡由壳的全局承载处理，处理完把结果提示写回对话流。 */
    fun addSystemMessage(text: String) {
        if (text.isBlank()) return
        onMain {
            state.addSystem(text)
            adapter.notifyDataSetChanged()
            renderEmpty()
        }
    }
    /** 顶栏左缘：固定 T.space.l（≡ 已删除，不再为侧边栏让位）。 */
    private fun topLead(): Int = c.dp(T.space.l)
    /* ---------------- 结构 ---------------- */
    private fun build() {
        val root = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        addView(root, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        topBar = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(topLead(), c.dp(T.space.s), c.dp(T.space.l), c.dp(T.space.s))
            minimumHeight = c.dp(T.size.touch)
        }
        statusDot = View(c).apply {
            setBackground(rounded(c.color(T.color.ink3), c.dp(T.space.s).toFloat()))
        }
        val title = TextView(c).apply {
            text = "LilCount"
            applyFont(T.font.title, T.color.ink)
            letterSpacing = T.track.label
        }
        newChatBtn = TextView(c).apply {
            text = "+ 新对话"
            applyFont(T.font.caption, T.color.accent)
            gravity = Gravity.CENTER
            val ph = c.dp(T.space.m)
            val pv = c.dp(T.space.s)
            setPadding(ph, pv, ph, pv)
            setBackground(rounded(c.color(T.color.surface2), c.dp(T.radius.pill).toFloat()))
            isClickable = true
            contentDescription = "新对话"
            setOnClickListener { newConversation() }
        }
        historyBtn = TextView(c).apply {
            text = "历史"
            applyFont(T.font.caption, T.color.ink2)
            gravity = Gravity.CENTER
            val ph = c.dp(T.space.m)
            val pv = c.dp(T.space.s)
            setPadding(ph, pv, ph, pv)
            setBackground(rounded(c.color(T.color.surface2), c.dp(T.radius.pill).toFloat()))
            isClickable = true
            contentDescription = "历史"
            setOnClickListener { openHistorySheet() }
        }
        topBar.addView(title)
        topBar.addView(statusDot, LinearLayout.LayoutParams(c.dp(T.space.s), c.dp(T.space.s)).apply {
            marginStart = c.dp(T.space.s)
        })
        topBar.addView(View(c), LinearLayout.LayoutParams(0, 1, 1f))
        topBar.addView(historyBtn, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            marginEnd = c.dp(T.space.s)
        })
        topBar.addView(newChatBtn, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        root.addView(topBar, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        meter = RoundMeter(c).apply {
            val p = c.dp(T.space.l)
            setPadding(p, 0, p, 0)
            setOnClickListener { openMeterSheet() }
        }
        root.addView(meter, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        listArea = FrameLayout(c)
        listView = ListView(c).apply {
            adapter = this@AgentScreen.adapter
            divider = null
            setSelector(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            clipToPadding = false
            val p = c.dp(T.space.l)
            setPadding(p, c.dp(T.space.s), p, c.dp(T.space.s))
        }
        listView.setOnScrollListener(object : AbsListView.OnScrollListener {
            override fun onScrollStateChanged(view: AbsListView, scrollState: Int) {}
            override fun onScroll(view: AbsListView, firstVisibleItem: Int, visibleItemCount: Int, totalItemCount: Int) {
                val atBottom = totalItemCount == 0 || firstVisibleItem + visibleItemCount >= totalItemCount
                if (atBottom) followBottom = true
                else if (totalItemCount > visibleItemCount) followBottom = false
                if (::backToBottom.isInitialized) {
                    backToBottom.visibility =
                        if (!followBottom && state.messages.isNotEmpty()) View.VISIBLE else View.GONE
                }
                if (firstVisibleItem <= 1 && !loadingHistory && state.historyCount() >= historyPage * historyPageSize) {
                    loadHistory(historyPage + 1, older = true)
                }
            }
        })
        listArea.addView(listView, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        emptyHost = FrameLayout(c)
        listArea.addView(emptyHost, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        root.addView(listArea, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        degradeBar = DegradeBar(c)
        root.addView(degradeBar, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            leftMargin = c.dp(T.space.l)
            rightMargin = c.dp(T.space.l)
            bottomMargin = c.dp(T.space.s)
        })
        consentRow = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val p = c.dp(T.space.l)
            setPadding(p, c.dp(T.space.xs), p, c.dp(T.space.xs))
            visibility = View.GONE
        }
        consentRow.addView(
            TextView(c).apply {
                applyFont(T.font.micro, T.color.ink3)
                text = "回答会发送给你配置的模型"
                maxLines = 2
            },
            LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
        )
        consentRow.addView(
            TextView(c).apply {
                applyFont(T.font.micro, T.color.accent)
                text = "知道了"
                contentDescription = "知道了"
                setPadding(c.dp(T.space.m), c.dp(T.space.xs), c.dp(T.space.xs), c.dp(T.space.xs))
                isClickable = true
                setOnClickListener {
                    Thread { runCatching { wiring.consent() } }.apply { isDaemon = true }.start()
                    state.consentGiven()
                    consentRow.visibility = View.GONE
                }
            }
        )
        root.addView(consentRow, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        composer = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            // D5 spec §6：左右内边距 12（卡片 / 队列 / 弹层不超出屏幕）
            val p = c.dp(T.space.m)
            setPadding(p, c.dp(T.space.s), p, c.dp(T.space.s))
        }
        hint = TextView(c).apply {
            applyFont(T.font.micro, T.color.ink3)
            visibility = View.GONE
            setPadding(c.dp(T.space.xs), 0, c.dp(T.space.xs), c.dp(T.space.xs))
        }
        composer.addView(hint, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        queueCards = QueueCardsView(c)
        queueCards.listener = object : QueueCardsView.Listener {
            override fun onEdit(id: String) {
                val t = promptQueueEdit(id)
                if (t != null) { promptBar.setInput(editIntoInput(promptBar.text(), t)); promptBar.focusInput() }
                renderComposer()
            }
            override fun onWithdraw(id: String) { promptQueueWithdraw(id); renderComposer() }
            override fun onInterruptSend(id: String) { promptQueueInterrupt(id); renderComposer() }
        }
        composer.addView(queueCards, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = c.dp(6f) // spec §5.2 排队区距卡片 6
        })
        promptBar = PromptBarView(c)
        promptBar.attachHost(this)
        promptBar.listener = object : PromptBarView.Listener {
            override fun onInputChanged(text: String) { state.prompt.input = text }
            override fun onSend(text: String) { promptSubmit(text); renderComposer() }
            override fun onStop() { stopGeneration(); renderComposer() }
            override fun onModelClick() { state.prompt.openSheet(PromptSheet.MODEL); refreshPromptData(); renderComposer() }
            override fun onEffortClick() {
                state.prompt.effortDraft = EffortLevel.parse(state.sessionEffort) ?: EffortLevel.parse(prefs.effectiveEffort()) ?: EffortLevel.MEDIUM
                state.prompt.sheet = PromptSheet.EFFORT; renderComposer()
            }
            override fun onPickModel(model: String?) {
                state.prompt.sheet = PromptSheet.NONE
                if (model != null && model == state.sessionModel) renderComposer() else promptSetModel(model)
            }
            override fun onPickEffort(effortKey: String?) { state.prompt.effortDraft = EffortLevel.parse(effortKey); promptSetEffort(effortKey) }
            override fun onPullModels() { if (!state.prompt.pulling) startPullModels() }
            override fun onAtClick() { state.prompt.sheet = PromptSheet.AT; state.prompt.selectedIndex = 0; refreshPromptData(); renderComposer() }
            override fun onSlashClick() { state.prompt.sheet = PromptSheet.SLASH; state.prompt.selectedIndex = 0; renderComposer() }
            override fun onQuickPick(kind: QuickKind) {
                when (kind) {
                    QuickKind.AT -> { state.prompt.sheet = PromptSheet.AT; state.prompt.selectedIndex = 0; refreshPromptData() }
                    QuickKind.SLASH -> { state.prompt.sheet = PromptSheet.SLASH; state.prompt.selectedIndex = 0 }
                    QuickKind.ATTACH -> { state.prompt.sheet = PromptSheet.NONE; toast("即将支持") }
                }
                renderComposer()
            }
        }
        composer.addView(promptBar, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        root.addView(composer, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        backToBottom = TextView(c).apply {
            text = "回到底部"
            applyFont(T.font.caption, T.color.onAccent)
            gravity = Gravity.CENTER
            val ph = c.dp(T.space.m)
            val pv = c.dp(T.space.s)
            setPadding(ph, pv, ph, pv)
            setBackground(rounded(c.color(T.color.accent), c.dp(T.radius.pill).toFloat()))
            visibility = View.GONE
            isClickable = true
            contentDescription = "回到底部"
            setOnClickListener {
                followBottom = true
                backToBottom.visibility = View.GONE
                scrollToBottom()
            }
        }
        addView(backToBottom, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.END or Gravity.BOTTOM
            rightMargin = c.dp(T.space.l)
            bottomMargin = c.dp(T.size.touch + T.space.xxl)
        })
        renderAll()
    }
    private fun applyInsets() {
        topBar.setPadding(
            topLead(), safeTop + c.dp(T.space.s),
            c.dp(T.space.l), c.dp(T.space.s)
        )
        composer.setPadding(
            c.dp(T.space.m), c.dp(T.space.s),
            c.dp(T.space.m), safeBottom + c.dp(T.space.s)
        )
        emptyHost.setPadding(
            c.dp(T.space.l), c.dp(T.space.l),
            c.dp(T.space.l), c.dp(T.space.l)
        )
    }
    /* ---------------- 返回栈（nav §1.4 第 1 / 3 / 4 级） ---------------- */
    private fun registerBack() {
        regOverlay = BackDispatcher.register(BackDispatcher.LEVEL_OVERLAY) {
            if (visibility != View.VISIBLE) return@register false
            val cc = activeConfirm
            when {
                cc != null && cc.isOpen -> cc.onBack()
                historySheet?.isOpen == true -> {
                    closeHistorySheet()
                    true
                }
                meterSheet?.isOpen == true -> {
                    meterSheet?.dismiss()
                    true
                }
                linkSheet?.isOpen == true -> {
                    linkSheet?.dismiss(); linkSheet = null
                    true
                }
                else -> false
            }
        }
        regStream = BackDispatcher.register(BackDispatcher.LEVEL_STREAM) {
            if (visibility != View.VISIBLE) return@register false
            if (state.busy && state.streaming != null && !state.stopRequested) {
                stopGeneration()
                true
            } else false
        }
        regTab = BackDispatcher.register(BackDispatcher.LEVEL_TAB) {
            if (visibility == View.VISIBLE) {
                hideToLedger()
                true
            } else false
        }
    }
    /* ---------------- 设置 ---------------- */
    /** W4：从侧边栏设置 / 导入书返回后只刷新配置与库状态（不重建历史、不动输入与滚动）。 */
    fun refreshStatus() { loadSettings() }
    private fun loadSettings() {
        val gen = ++settingsGen
        Thread {
            val raw = runCatching { wiring.settings() }.getOrNull()
            val index = runCatching { wiring.indexStatus() }.getOrNull()
            val sess = runCatching {
                val s = prefs.session()
                Triple(s, prefs.effectiveModel(s.sessionId), prefs.effectiveEffort(s.sessionId))
            }.getOrNull()
            val queue = runCatching { prefs.queue() }.getOrElse { emptyList() }
            main.post {
                if (gen != settingsGen) return@post
                applySettingsJson(raw, index)
                if (sess != null) state.applySession(sess.first, sess.second, sess.third)
                state.setQueue(queue)
                renderStatus()
            }
        }.apply { isDaemon = true }.start()
    }
    private fun applySettingsJson(raw: String?, indexJson: String?) {
        val o = try { if (raw.isNullOrBlank()) null else JSONObject(raw) } catch (_: Exception) { null }
        o ?: return
        val books = try {
            JSONObject(indexJson ?: "{}").optJSONArray("books")
        } catch (_: Exception) {
            null
        }
        val libraryEmpty = books == null || books.length() == 0
        state.applySettings(
            configured = o.optBoolean("configured", false),
            keyInvalid = o.optBoolean("keyInvalid", false),
            ctxWindow = o.optInt("ctxWindow", 128_000),
            libraryEmpty = libraryEmpty,
            consent = o.optBoolean("consent", false),
            model = o.optString("model", "")
        )
    }
    /** M1：设置页在侧边栏；壳回调返回 false（sidebar 未挂载）时退回 toast。 */
    private fun openSettings() {
        if (onOpenSettings?.invoke() == true) return
        toast("设置页在侧边栏里（S3-W3）")
    }
    private fun loadHistory(page: Int, older: Boolean) {
        if (loadingHistory || state.busy) return
        loadingHistory = true
        val gen = historyGen
        Thread {
            val limit = page * historyPageSize
            val raw = runCatching { wiring.history(limit) }.getOrNull()
            main.post {
                if (gen != historyGen) return@post
                loadingHistory = false
                val first = listView.firstVisiblePosition
                val top = listView.getChildAt(0)?.top ?: 0
                val added = state.loadHistory(raw ?: "{}", older)
                adapter.notifyDataSetChanged()
                if (older && added > 0) listView.setSelectionFromTop(first + added, top)
                else if (!older) scrollToBottom()
                historyPage = max(historyPage, page)
                renderEmpty()
            }
        }.apply { isDaemon = true }.start()
    }
    /* ---------------- 发送 / 停止 ---------------- */
    private fun composerText(): String = promptBar.text()
    private fun clearComposer() {
        promptBar.setInput("")
        promptBar.closeSheet()
    }
    private fun sendCurrent() { submitText(composerText().trim(), stopOnEmpty = false) }
    fun promptSubmit(text: String) { submitText(text.trim(), stopOnEmpty = true) }
    private fun submitText(text: String, stopOnEmpty: Boolean) {
        if (text.isEmpty()) {
            if (stopOnEmpty && state.busy) stopGeneration()
            return
        }
        if (state.busy) {
            if (queueEngine.onSendRequested(text, true) is QueueAction.Enqueue) {
                prefs.enqueue(text)
                clearComposer()
                state.setQueue(prefs.queue())
                toast("已加入队列")
            }
            return
        }
        if (!state.configured) {
            toast("先在设置里填模型 key")
            openSettings()
            return
        }
        if (state.keyState == AgentKeyState.INVALID) {
            toast("key 失效了，先去设置换一个")
            openSettings()
            return
        }
        val bad = UserCmd.validate(text)
        if (bad != null) {
            toast(bad)
            return
        }
        val raw = wiring.send(text)
        if (raw.startsWith("ERROR")) {
            if (raw.contains("E_BUSY")) {
                toast("上一轮还没结束")
            } else if (raw.contains("E_SYNTAX")) {
                toast("先在设置里配好模型")
                openSettings()
            } else {
                toast(firstLine(raw))
            }
            queueEngine.onSendRejected()
            return
        }
        val runId = try { JSONObject(raw).optString("runId", "") } catch (_: Exception) { "" }
        if (runId.isEmpty()) {
            toast("发不出去，再试一次")
            queueEngine.onSendRejected()
            return
        }
        state.beginSend(text, runId)
        clearComposer()
        followBottom = true
        adapter.notifyDataSetChanged()
        renderAll()
        scrollToBottom()
        ensureTicker()
    }
    private fun stopGeneration() {
        if (queueEngine.onStopRequested(state.busy) != QueueAction.Cancel) return
        val rid = state.runId ?: ""
        state.requestStop()
        wiring.cancel(rid)
        renderComposer()
        toast("正在停止…")
    }
    private fun dispatchQueueSend(item: QueuedMessage) {
        if (!state.configured) {
            toast("先在设置里填模型 key")
            queueEngine.onSendRejected()
            return
        }
        if (state.keyState == AgentKeyState.INVALID) {
            toast("key 失效了，先去设置换一个")
            queueEngine.onSendRejected()
            return
        }
        val raw = wiring.send(item.text)
        if (raw.startsWith("ERROR")) {
            queueEngine.onSendRejected()
            if (raw.contains("E_BUSY")) toast("上一轮还没结束")
            else if (raw.contains("E_SYNTAX")) toast("先在设置里配好模型")
            else toast(firstLine(raw))
            state.setQueue(prefs.queue())
            return
        }
        val runId = try { JSONObject(raw).optString("runId", "") } catch (_: Exception) { "" }
        if (runId.isEmpty()) {
            queueEngine.onSendRejected()
            toast("发不出去，再试一次")
            return
        }
        prefs.removeQueued(item.id)
        state.beginSend(item.text, runId)
        state.setQueue(prefs.queue())
        followBottom = true
        adapter.notifyDataSetChanged()
        renderAll()
        scrollToBottom()
        ensureTicker()
    }
    private fun refreshSessionState() {
        val s = prefs.session()
        state.applySession(s, prefs.effectiveModel(s.sessionId), prefs.effectiveEffort(s.sessionId))
        renderComposer()
    }
    fun promptSetModel(model: String?) {
        prefs.setSessionModel(model)
        refreshSessionState()
    }
    fun promptSetEffort(effort: String?) {
        prefs.setSessionEffort(effort)
        refreshSessionState()
    }
    fun promptQueueEdit(id: String): String? {
        val item = prefs.queue().firstOrNull { it.id == id } ?: return null
        prefs.removeQueued(id)
        state.setQueue(prefs.queue())
        return item.text
    }
    fun promptQueueWithdraw(id: String) {
        prefs.removeQueued(id)
        state.setQueue(prefs.queue())
    }
    fun promptQueueInterrupt(id: String) {
        val item = prefs.queue().firstOrNull { it.id == id } ?: return
        when (val a = queueEngine.onInterruptRequested(item, state.busy)) {
            is QueueAction.Send -> dispatchQueueSend(item)
            QueueAction.Cancel -> {
                state.requestStop()
                wiring.cancel(state.runId ?: "")
                renderComposer()
                toast("正在停止…")
            }
            else -> {}
        }
    }
    fun promptPullModels(cancel: Cancel?, onDone: (String) -> Unit) {
        val pid = prefs.activeProfile().id
        Thread {
            val raw = runCatching { prefs.pullModels(pid, cancel) }.getOrElse {
                JSONObject().put("ok", false).put("kind", "network")
                    .put("message", it.message ?: "拉取失败").toString()
            }
            main.post { onDone(raw) }
        }.apply { isDaemon = true }.start()
    }
    fun promptBooks(): List<BookCatalog.Ref> = prefs.bookRefs()
    fun promptCommands(): List<UserCmd.Item> = UserCmd.items()
    private fun ensureTicker() {
        if (tickerScheduled) return
        tickerScheduled = true
        main.postDelayed(ticker, T.time.frame)
    }
    private fun stopTicker() {
        tickerScheduled = false
        main.removeCallbacks(ticker)
    }
    /* ---------------- 渲染 ---------------- */
    private fun renderStatus() {
        renderTop()
        renderMeter()
        renderDegrade()
        renderComposer()
        renderEmpty()
    }
    private fun renderAll() {
        renderStatus()
        refreshRows()
    }
    private fun renderTop() {
        val color = when {
            state.streaming != null -> T.color.accent
            state.degraded != null || state.keyState == AgentKeyState.INVALID -> T.color.warn
            else -> T.color.ink3
        }
        statusDot.setBackground(rounded(c.color(color), c.dp(T.space.s).toFloat()))
        statusDot.contentDescription = when {
            state.streaming != null -> "生成中"
            state.degraded != null -> "降级"
            else -> "就绪"
        }
        newChatBtn.isEnabled = !state.busy
        newChatBtn.alpha = if (state.busy) 0.4f else 1f
    }
    private fun renderMeter() {
        val s = state.streaming
        val elapsed = if (s != null) max(0L, state.now() - s.startedAt) else 0L
        meter.render(
            meter = state.meter,
            streaming = s != null,
            degraded = state.degraded != null,
            elapsedMs = elapsed,
            receivedChars = s?.chars ?: 0,
            keyInvalid = state.keyState == AgentKeyState.INVALID
        )
    }
    private fun renderDegrade() {
        degradeBar.render(
            state.degraded,
            onRetry = {
                state.retryDegraded()
                renderDegrade()
                if (promptBar.text().isEmpty() && state.lastUserInput.isNotEmpty()) {
                    promptBar.setInput(state.lastUserInput)
                }
                if (promptBar.text().isNotEmpty()) sendCurrent()
            },
            onSettings = { openSettings() },
            onDismiss = {
                state.dismissDegraded()
                renderDegrade()
            }
        )
    }
    private fun renderComposer() {
        val key = "${state.model}|${state.ctxWindow}|${state.libraryEmpty}|${state.configured}"
        if (!promptDataLoaded || key != promptDataKey || state.prompt.sheet != PromptSheet.NONE) { refreshPromptData(); promptDataKey = key }
        state.prompt.busy = state.busy; state.prompt.configured = state.configured
        if (state.prompt.input != promptBar.text()) state.prompt.input = promptBar.text()
        promptBar.render(state.prompt, promptBooksCache, promptCommands(), promptModelsCache)
        queueCards.render(state.queue, state.busy)
        val h = when {
            !state.configured -> "先在设置里填模型 key"
            state.busy -> "正在回答 · 可点停止"
            state.keyState == AgentKeyState.INVALID -> "key 失效了，先去设置换一个"
            state.libraryEmpty -> "还没有导入书，问答只用账本数据"
            else -> ""
        }
        hint.text = h; hint.visibility = if (h.isEmpty()) View.GONE else View.VISIBLE
        consentRow.visibility = if (state.consentNeeded) View.VISIBLE else View.GONE
    }
    private fun refreshPromptData() {
        promptBooksCache = runCatching { promptBooks() }.getOrElse { emptyList() }
        val p = runCatching { prefs.activeProfile() }.getOrNull()
        promptConfigName = p?.name ?: ""; promptDefaultModel = p?.model ?: ""
        promptModelsCache = if (p != null) runCatching { prefs.cachedModels(p.id) }.getOrElse { emptyList() } else emptyList()
        state.prompt.configName = promptConfigName; state.prompt.defaultModel = promptDefaultModel; promptDataLoaded = true
    }
    private fun startPullModels() {
        state.prompt.pulling = true; state.prompt.modelZero = false; renderComposer()
        promptPullModels(null) { json ->
            state.prompt.pulling = false
            val o = try { JSONObject(json) } catch (_: Exception) { null }
            if (o != null && o.optBoolean("ok", false)) {
                refreshPromptData()
                val n = o.optJSONArray("models")?.length() ?: promptModelsCache.size
                state.prompt.modelZero = n == 0; toast("已拉取 $n 个模型")
            } else {
                val kind = o?.optString("kind", "") ?: "network"; val status = o?.optInt("status", 0) ?: 0
                toast(AgentModels.kindLabel(kind, status) + (o?.optString("message", "") ?: ""))
            }
            renderComposer()
        }
    }
    private fun renderEmpty() {
        emptyHost.removeAllViews()
        if (state.messages.isNotEmpty() || state.streaming != null) {
            emptyHost.visibility = View.GONE
            return
        }
        emptyHost.visibility = View.VISIBLE
        val box = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(c.dp(T.space.l), c.dp(T.space.l), c.dp(T.space.l), c.dp(T.space.l))
        }
        if (!state.historyLoaded()) {
            box.addView(
                TextView(c).apply {
                    applyFont(T.font.caption, T.color.ink3)
                    text = "正在整理对话…"
                    gravity = Gravity.CENTER
                }
            )
        } else if (state.keyState == AgentKeyState.MISSING) {
            box.addView(
                TextView(c).apply {
                    applyFont(T.font.title, T.color.ink)
                    text = "先接上你的模型"
                    gravity = Gravity.CENTER
                }
            )
            box.addView(
                TextView(c).apply {
                    applyFont(T.font.caption, T.color.ink3)
                    text = "在设置里填 key 和模型名，就能问账本和书。"
                    gravity = Gravity.CENTER
                    setLineSpacing(0f, 1.4f)
                },
                LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                    topMargin = c.dp(T.space.s)
                }
            )
            val examples = LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                visibility = View.GONE
            }
            for (line in listOf(
                "这个月我花了多少？",
                "我在哪本书里读到过「复利」？",
                "帮我记一笔 28 元的午餐。"
            )) {
                examples.addView(
                    TextView(c).apply {
                        applyFont(T.font.caption, T.color.ink2)
                        text = "· $line"
                        setPadding(c.dp(T.space.s), c.dp(T.space.xs), c.dp(T.space.s), c.dp(T.space.xs))
                    }
                )
            }
            val primary = pillButton("去设置", primary = true) { openSettings() }
            box.addView(primary, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = c.dp(T.space.l)
            })
            val secondary = pillButton("先看看能做什么", primary = false) {
                examples.visibility = if (examples.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            }
            box.addView(secondary, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = c.dp(T.space.s)
            })
            box.addView(examples, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = c.dp(T.space.s)
            })
        } else {
            box.addView(
                TextView(c).apply {
                    applyFont(T.font.title, T.color.ink)
                    text = "你好，我是智能体"
                    gravity = Gravity.CENTER
                }
            )
            box.addView(
                TextView(c).apply {
                    applyFont(T.font.caption, T.color.ink3)
                    text = "问账本、问书里的说法都行。"
                    gravity = Gravity.CENTER
                },
                LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                    topMargin = c.dp(T.space.xs)
                }
            )
            if (state.model.isNotBlank()) {
                box.addView(
                    TextView(c).apply {
                        applyFont(T.font.caption, T.color.ink3)
                        text = "当前模型：${state.model}"
                        gravity = Gravity.CENTER
                    },
                    LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                        topMargin = c.dp(T.space.xs)
                    }
                )
            }
            for (chip in listOf(
                "这个月花了多少？",
                "帮我看看最近的存钱比例",
                "我在书里读到过「复利」吗？"
            )) {
                box.addView(
                    TextView(c).apply {
                        applyFont(T.font.caption, T.color.ink2)
                        text = chip
                        gravity = Gravity.CENTER
                        val ph = c.dp(T.space.m)
                        val pv = c.dp(T.space.s)
                        setPadding(ph, pv, ph, pv)
                        setBackground(rounded(c.color(T.color.surface2), c.dp(T.radius.pill).toFloat()))
                        isClickable = true
                        contentDescription = chip
                        setOnClickListener {
                            promptBar.setInput(chip)
                            promptBar.focusInput()
                        }
                    },
                    LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                        topMargin = c.dp(T.space.s)
                    }
                )
            }
        }
        emptyHost.addView(box, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
    }
    private fun pillButton(label: String, primary: Boolean, action: () -> Unit): TextView =
        TextView(c).apply {
            text = label
            applyFont(T.font.body, if (primary) T.color.onAccent else T.color.ink2)
            gravity = Gravity.CENTER
            val ph = c.dp(T.space.l)
            val pv = c.dp(T.space.m)
            setPadding(ph, pv, ph, pv)
            setBackground(
                rounded(
                    c.color(if (primary) T.color.accent else T.color.surface2),
                    c.dp(T.radius.pill).toFloat()
                )
            )
            isClickable = true
            contentDescription = label
            setOnClickListener { action() }
        }
    /* ---------------- 确认卡 ---------------- */
    private fun showNextConfirm() {
        if (!alive || visibility != View.VISIBLE) return
        val card = state.currentConfirm ?: return
        val cc = ConfirmCard(
            this,
            onResolve = { c, button -> resolveConfirm(c, button) },
            onClosed = {
                activeConfirm = null
                if (alive) {
                    main.postDelayed({
                        if (alive) {
                            state.confirmDone()
                            state.advanceConfirm()
                            showNextConfirm()
                        }
                    }, 200)
                }
            }
        )
        activeConfirm = cc
        cc.show(card, state.remainingConfirms())
    }
    private fun resolveConfirm(card: ConfirmCardData, button: String) {
        val cc = activeConfirm ?: return
        cc.setSubmitting()
        Thread {
            val raw = runCatching { wiring.confirm(card.cardId, button) }.getOrNull()
            main.post {
                if (raw == null || raw.startsWith("ERROR")) {
                    cc.setFailed(firstLine(raw ?: "处理失败，再试一次"))
                    toast("处理失败，再试一次")
                    return@post
                }
                val o = try { JSONObject(raw) } catch (_: Exception) { null }
                when {
                    button == "cancel" -> {
                        val msg = when (card.kind) {
                            "ledger" -> "未记账"
                            "memory" -> "没记住"
                            "proposal" -> "方案未改动"
                            "book_delete" -> "没删"
                            else -> ""
                        }
                        if (msg.isNotEmpty()) state.addSystem(msg)
                        toast("已取消")
                    }
                    o?.optString("kind") == "ledger" -> {
                        state.addSystem("已记下")
                        toast("已记下")
                    }
                    o?.optString("kind") == "memory" -> {
                        val msg = if (button == "keep") "已放入待处理 · 去记忆页查看" else "记住了"
                        state.addSystem(msg)
                        toast(if (button == "keep") "先放着" else "记住了")
                    }
                    o?.optString("kind") == "proposal" -> {
                        state.addSystem("方案已更新到 v" + o.optInt("version", 0) + " · 查看")
                        toast("方案已更新")
                    }
                    o?.optString("kind") == "book_delete" -> {
                        val book = o.optString("book", "")
                        if (book.isNotEmpty()) {
                            val ok = bookDeleter?.delete(book) ?: false
                            when {
                                ok -> {
                                    wiring.dropBookIndex(book)
                                    state.addSystem("已删除这本书")
                                    toast("已删除")
                                }
                                bookDeleter == null -> {
                                    state.addSystem("请在书架里删除这本书")
                                    toast("请在书架里删除")
                                }
                                else -> toast("删不掉，再试一次")
                            }
                        }
                    }
                    else -> toast("完成")
                }
                cc.setDone()
                adapter.notifyDataSetChanged()
            }
        }.apply { isDaemon = true }.start()
    }
    /* ---------------- 仪表详情 ---------------- */
    private fun openMeterSheet() {
        val m = state.meter ?: return
        if (activeConfirm?.isOpen == true) return
        val content = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            fun line(k: String, v: String) {
                addView(
                    LinearLayout(c).apply {
                        orientation = LinearLayout.HORIZONTAL
                        setPadding(0, c.dp(T.space.xs), 0, c.dp(T.space.xs))
                        addView(TextView(c).apply { applyFont(T.font.caption, T.color.ink3); text = k },
                            LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
                        addView(TextView(c).apply { applyFont(T.font.caption, T.color.ink); text = v })
                    },
                    LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
                )
            }
            line("上下文", state.kilo(m.ctx) + " / " + state.kilo(m.ctxWindow))
            line("输入 token", m.inTok.toString())
            line("输出 token", m.outTok.toString())
            line("耗时", String.format(java.util.Locale.US, "%.1fs", m.ms / 1000.0))
            line("工具调用", if (m.tools.isEmpty()) "无" else m.tools.joinToString("、"))
            line("压缩", if (m.compacted) "是" else "否")
            line("停止原因", m.stop)
        }
        val sheet = BottomSheet(this, "这一轮", content) { meterSheet = null }
        meterSheet = sheet
        sheet.show()
    }
    /* ---------------- 外链确认弹层（agent-markdown §3.3 / §4） ---------------- */
    private fun showLinkSheet(url: String) {
        linkSheet?.dismiss(immediate = true)
        linkSheet = null
        val content = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        content.addView(TextView(c).apply {
            applyFont(T.font.caption, T.color.ink2)
            text = Uri.parse(url).host.orEmpty().ifBlank { url }
        })
        content.addView(TextView(c).apply {
            applyFont(T.font.caption, T.color.accent)
            text = url
            setTextIsSelectable(true)
        }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = c.dp(T.space.xs)
        })
        val btnRow = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL }
        fun sheetBtn(label: String, action: () -> Unit) = TextView(c).apply {
            applyFont(T.font.button, T.color.accent)
            text = label
            gravity = Gravity.CENTER
            minimumHeight = c.dp(T.size.touch)
            setPadding(c.dp(T.space.m), c.dp(T.space.xs), c.dp(T.space.m), c.dp(T.space.xs))
            setBackground(rounded(c.color(T.color.surface2), c.dp(T.radius.chip).toFloat()))
            contentDescription = label
            isClickable = true
            setOnClickListener { action() }
        }
        var created: BottomSheet? = null
        btnRow.addView(sheetBtn("取消") { created?.dismiss(); linkSheet = null })
        btnRow.addView(sheetBtn("打开链接") {
            val ok = runCatching { c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }.isSuccess
            if (!ok) toast("无法打开链接")
            created?.dismiss(); linkSheet = null
        }, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            marginStart = c.dp(T.space.s)
        })
        content.addView(btnRow, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = c.dp(T.space.m)
        })
        val sheet = BottomSheet(this, "打开外部链接", content) { if (linkSheet === created) linkSheet = null }
        created = sheet
        linkSheet = sheet
        sheet.show()
    }
    /* ---------------- 历史会话（agent-history §3.2） ---------------- */
    private fun openHistorySheet() {
        if (activeConfirm?.isOpen == true) return
        historyItems = emptyList()
        historyWorkspace = normWorkspace(prefs.text("agent.history.workspace", WS_DEFAULT))
        historyTotal = 0
        historyOffset = 0
        historyLoading = false
        val host = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        historyHost = host
        var sheet: BottomSheet? = null
        val created = BottomSheet(this, "历史", host) {
            if (historySheet === sheet) {
                historySheet = null
                historyHost = null
                historyLoading = false
                historyGen++
            }
        }
        sheet = created
        historySheet = created
        created.show()
        renderHistoryList()
        loadHistorySessions(reset = true)
    }
    private fun closeHistorySheet() {
        val sheet = historySheet
        historySheet = null
        historyHost = null
        historyLoading = false
        sheet?.dismiss()
        historyGen++
    }
    private fun loadHistorySessions(reset: Boolean) {
        if (historyLoading) return
        historyLoading = true
        val gen = historyGen
        val offset = if (reset) 0 else historyOffset
        renderHistoryList()
        Thread {
            val raw = runCatching { wiring.historySessions(HISTORY_PAGE, offset, normWorkspace(historyWorkspace)) }.getOrNull()
            val wsJson = runCatching { wiring.historyWorkspaces() }.getOrNull()
            main.post {
                if (gen != historyGen || historySheet?.isOpen != true) return@post
                historyLoading = false
                val arr = runCatching { JSONObject(wsJson ?: "{}").optJSONArray("workspaces") }.getOrNull()
                val wsl = if (arr == null) listOf(WS_DEFAULT) else (0 until arr.length()).map { normWorkspace(arr.optString(it)) }.distinct()
                historyWorkspaces = if (wsl.contains(WS_DEFAULT)) wsl else listOf(WS_DEFAULT) + wsl
                if (historyWorkspace != WS_DEFAULT && historyWorkspace !in historyWorkspaces) {
                    historyWorkspace = WS_DEFAULT; historyItems = emptyList(); historyTotal = 0; historyOffset = 0
                    loadHistorySessions(reset = true)
                    return@post
                }
                val o = try { if (raw.isNullOrBlank()) null else JSONObject(raw) } catch (_: Exception) { null }
                val parsed = if (raw != null) parseHistorySessions(raw) else emptyList()
                val rawTotal = o?.optInt("total", parsed.size) ?: parsed.size
                if (reset) {
                    historyItems = parsed
                    historyTotal = maxOf(rawTotal, parsed.size)
                } else {
                    val seen = historyItems.map { it.sessionId }.toSet()
                    historyItems = historyItems + parsed.filter { it.sessionId !in seen }
                    if (rawTotal >= historyItems.size) historyTotal = rawTotal
                }
                historyOffset = historyItems.size
                renderHistoryList()
            }
        }.apply { isDaemon = true }.start()
    }
    private fun renderHistoryList() {
        val host = historyHost ?: return
        host.removeAllViews()
        val base = listOf(WS_DEFAULT) + historyWorkspaces.filter { it != WS_DEFAULT }
        val wsList = if (historyWorkspace in base) base else base + historyWorkspace
        val bar = android.widget.HorizontalScrollView(c).apply { tag = "agent-history-folder-bar"; isHorizontalScrollBarEnabled = false }
        val row = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL }
        for (ws in wsList) {
            val on = ws == historyWorkspace
            val tv = TextView(c).apply {
                tag = "agent-history-folder-item"; text = historyWsTitle(ws); contentDescription = text
                applyFont(T.font.caption, null); setTextColor(c.color(if (on) T.color.accent else T.color.ink2))
                minimumHeight = c.dp(T.size.touch)
                gravity = Gravity.CENTER
                setPadding(c.dp(T.space.m), c.dp(T.space.xs), c.dp(T.space.m), c.dp(T.space.xs))
                background = if (on) rounded(c.color(T.color.surface2), c.dp(T.radius.pill).toFloat(), strokePx = c.hairline(), strokeColor = c.color(T.color.line)) else null
                isClickable = true
                setOnClickListener {
                    historyWorkspace = ws; prefs.put(JSONObject().put("agent.history.workspace", ws))
                    historyItems = emptyList(); historyTotal = 0; historyOffset = 0
                    loadHistorySessions(reset = true)
                }
            }
            row.addView(tv, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginEnd = c.dp(T.space.s) })
        }
        bar.addView(row, FrameLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        host.addView(bar, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = c.dp(T.space.s) })
        val now = System.currentTimeMillis()
        for (item in historyItems) {
            val row = LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = c.dp(T.size.touch)
                setPadding(c.dp(T.space.xs), c.dp(T.space.s), c.dp(T.space.xs), c.dp(T.space.s))
                isClickable = true
                contentDescription = item.title
                setOnClickListener { openHistorySession(item.sessionId) }
            }
            row.addView(TextView(c).apply {
                text = item.title
                applyFont(T.font.body, T.color.ink)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            row.addView(TextView(c).apply {
                text = historyTime(item.updatedAt, now)
                applyFont(T.font.micro, T.color.ink3)
                setPadding(0, c.dp(T.space.xs), 0, 0)
            }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            host.addView(row, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }
        if (historyLoading) {
            host.addView(TextView(c).apply {
                text = "正在加载…"
                applyFont(T.font.caption, T.color.ink3)
                gravity = Gravity.CENTER
                minimumHeight = c.dp(T.size.touch)
            }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        } else if (historyItems.isEmpty()) {
            host.addView(TextView(c).apply {
                text = "还没有历史对话"
                applyFont(T.font.caption, T.color.ink3)
                gravity = Gravity.CENTER
                setPadding(c.dp(T.space.xl), c.dp(T.space.xl), c.dp(T.space.xl), c.dp(T.space.xl))
            }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        } else if (historyItems.size < historyTotal) {
            host.addView(TextView(c).apply {
                text = "加载更多"
                applyFont(T.font.caption, T.color.accent)
                gravity = Gravity.CENTER
                minimumHeight = c.dp(T.size.touch)
                isClickable = true
                contentDescription = "加载更多"
                setOnClickListener { loadHistorySessions(reset = false) }
            }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }
    }
    private fun historyWsTitle(ws: String): String = if (ws == WS_DEFAULT) "默认工作区" else {
        val id = ws.removePrefix("book:")
        prefs.bookRefs().firstOrNull { it.id == id }?.title?.let { "$it 工作区" } ?: "已删书籍 工作区"
    }
    private fun openHistorySession(sessionId: String) {
        if (state.busy) {
            toast("先停止这一轮")
            return
        }
        closeHistorySheet()
        historyPage = 1
        loadingHistory = false
        val s = prefs.openSession(sessionId, SLOT_MAIN)
        state.applySession(s, prefs.effectiveModel(s.sessionId), prefs.effectiveEffort(s.sessionId))
        state.resetForHistory()
        expandedRuns.clear()
        collapsedRuns.clear()
        expandedSteps.clear()
        followBottom = true
        renderAll()
        loadHistory(1, older = false)
        scrollToBottom()
    }
    /* ---------------- 新对话 ---------------- */
    private fun newConversation() {
        if (state.busy) {
            toast("先停止这一轮")
            return
        }
        prefs.setWorkspace(WS_DEFAULT, SLOT_MAIN)
        val s = prefs.newSession()
        prefs.clearQueue()
        state.applySession(s, prefs.effectiveModel(s.sessionId), prefs.effectiveEffort(s.sessionId))
        state.setQueue(emptyList())
        if (!state.newConversation()) return
        expandedRuns.clear()
        collapsedRuns.clear()
        expandedSteps.clear()
        followBottom = true
        historyPage = 1
        historyGen++
        loadingHistory = false
        renderAll()
        clearComposer()
        scrollToBottom()
    }
    /* ---------------- 列表 ---------------- */
    private fun scrollToBottom() {
        if (adapter.count == 0) return
        listView.post { listView.setSelection(adapter.count - 1) }
    }
    private fun onStructureChanged() {
        refreshRows()
        renderEmpty()
        if (followBottom) scrollToBottom()
    }
    private fun ensureRows() {
        if (state.rowsGen != builtGen) { rows = state.rows(); builtGen = state.rowsGen }
    }
    private fun refreshRows() { ensureRows(); adapter.notifyDataSetChanged() }
    private fun refreshThoughtElapsed() {
        val s = state.streaming ?: return
        val idx = rows.indexOfLast { it is AgentRow.Run }
        if (idx < 0) return
        val child = listView.getChildAt(idx - listView.firstVisiblePosition) ?: return
        val tl = child.findViewWithTag<ThoughtLineView>(TAG_THOUGHT) ?: return
        tl.setElapsed(max(0L, state.now() - s.startedAt))
    }
    /** 流式正文按节流与顶层块复用重渲 Markdown（agent-markdown §3.2）。 */
    private fun updateLiveBubble() {
        val msg = state.messages.lastOrNull { it.role == AgentRole.ASSISTANT && it.streaming } ?: return
        ensureRows()
        val idx = rows.indexOfLast { it is AgentRow.Run }
        if (idx < 0) return
        val child = listView.getChildAt(idx - listView.firstVisiblePosition) ?: return
        val bodyBox = child.findViewWithTag<LinearLayout>(TAG_LIVE) ?: return
        AgentMarkdown.bindLive(c, bodyBox, msg.text, finalFrame = false, nowMs = android.os.SystemClock.uptimeMillis(), onLinkClick = ::showLinkSheet)
        if (followBottom) scrollToBottom()
    }
    private inner class MsgAdapter : BaseAdapter() {
        override fun getCount(): Int { ensureRows(); return rows.size }
        override fun getItem(position: Int): Any { ensureRows(); return rows[position] }
        override fun getItemId(position: Int): Long { ensureRows(); return rows[position].key }
        override fun hasStableIds(): Boolean = true
        override fun getViewTypeCount(): Int = 2
        override fun getItemViewType(position: Int): Int { ensureRows(); return if (rows[position] is AgentRow.System) 1 else 0 }
        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            ensureRows()
            val root = (convertView as? LinearLayout) ?: LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = AbsListView.LayoutParams(
                    LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT
                )
            }
            root.removeAllViews()
            root.background = null
            root.gravity = Gravity.START
            val p = c.dp(T.space.s)
            root.setPadding(0, p, 0, p)
            bind(root, rows[position])
            return root
        }
    }
    private fun bind(root: LinearLayout, row: AgentRow) {
        when (row) {
            is AgentRow.System -> {
                root.gravity = Gravity.CENTER_HORIZONTAL
                addSystemRow(root, row.msg)
            }
            is AgentRow.Run -> bindRun(root, row)
        }
    }
    private fun bindRun(root: LinearLayout, row: AgentRow.Run) {
        root.gravity = Gravity.START
        val anchor = row.anchor
        root.addView(
            TextView(c).apply {
                applyFont(T.font.body, T.color.ink)
                text = anchor.text
                setBackground(rounded(c.color(T.color.surface2), c.dp(T.radius.card).toFloat()))
                val p = c.dp(T.space.m)
                setPadding(p, c.dp(T.space.s), p, c.dp(T.space.s))
                maxWidth = (resources.displayMetrics.widthPixels * 0.82f).toInt()
                setTextIsSelectable(true)
            },
            LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.END
            }
        )
        val line = state.thoughtLineFor(row)
        val running = line.running
        if (!running) collapsedRuns.remove(anchor.id)
        val expanded = if (running) !collapsedRuns.contains(anchor.id) else expandedRuns.contains(anchor.id)
        val tl = ThoughtLineView(c).apply { tag = TAG_THOUGHT }
        tl.bind(
            line, expanded, expandedSteps,
            onToggle = {
                if (running) {
                    if (!collapsedRuns.remove(anchor.id)) collapsedRuns.add(anchor.id)
                } else {
                    if (!expandedRuns.remove(anchor.id)) expandedRuns.add(anchor.id)
                }
                refreshRows()
            },
            onStepToggle = { key ->
                if (!expandedSteps.remove(key)) expandedSteps.add(key)
                refreshRows()
            }
        )
        root.addView(tl, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        finalAnswerOf(row.items)?.let { addAssistant(root, it) }
        for (m in row.items) {
            if (m.role == AgentRole.SYSTEM) addSystemRow(root, m)
        }
    }
    private fun addAssistant(root: LinearLayout, m: AgentMessage) {
        root.gravity = Gravity.START
        val lineCount = m.text.count { it == '\n' } + 1
        val expanded = expandedMessages.contains(m.id)
        val collapse = !m.streaming && !expanded &&
            (lineCount > T.size.msgCollapsedMax || m.text.length > T.size.msgMax)
        val bodyBox = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.START
            tag = if (collapse) TAG_COLLAPSED else TAG_LIVE
        }
        if (collapse) {
            bodyBox.addView(
                TextView(c).apply {
                    applyFont(T.font.body, T.color.ink)
                    setLineSpacing(0f, 1.35f)
                    maxLines = T.size.msgCollapsedMax
                    ellipsize = TextUtils.TruncateAt.END
                    setTextIsSelectable(true)
                    text = AgentMarkdown.renderCollapsedText(m.text)
                }
            )
        } else {
            AgentMarkdown.bind(c, bodyBox, m.text, streaming = m.streaming, onLinkClick = ::showLinkSheet)
        }
        root.addView(bodyBox, LinearLayout.LayoutParams(
            LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT
        ))
        if (!m.streaming && (collapse || expanded) &&
            (lineCount > T.size.msgCollapsedMax || m.text.length > T.size.msgMax)
        ) {
            val approx = if (m.text.length >= 1000)
                String.format(java.util.Locale.US, "%.1fk", m.text.length / 1000.0)
            else m.text.length.toString()
            root.addView(
                TextView(c).apply {
                    applyFont(T.font.micro, T.color.accent)
                    text = if (collapse) "展开全文（约 $approx 字）" else "收起"
                    contentDescription = text
                    setPadding(0, c.dp(T.space.xs), 0, 0)
                    isClickable = true
                    setOnClickListener {
                        if (collapse) expandedMessages.add(m.id) else expandedMessages.remove(m.id)
                        adapter.notifyDataSetChanged()
                    }
                }
            )
        }
        if (m.stopped) {
            val row = LinearLayout(c).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            row.addView(
                TextView(c).apply {
                    applyFont(T.font.micro, T.color.ink3)
                    text = "已停止"
                }
            )
            row.addView(
                TextView(c).apply {
                    applyFont(T.font.micro, T.color.accent)
                    text = "继续"
                    contentDescription = "继续生成"
                    setPadding(c.dp(T.space.m), c.dp(T.space.xs), c.dp(T.space.xs), c.dp(T.space.xs))
                    isClickable = true
                    setOnClickListener {
                        promptBar.setInput("继续上面的回答")
                        followBottom = true
                        sendCurrent()
                    }
                }
            )
            root.addView(row)
        }
        if (m.unfinished) {
            root.addView(
                TextView(c).apply {
                    applyFont(T.font.micro, T.color.warn)
                    text = "未完成"
                }
            )
        }
        if (m.unsaved) {
            root.addView(
                TextView(c).apply {
                    applyFont(T.font.micro, T.color.danger)
                    text = "未保存 · 重试"
                }
            )
        }
    }
    private fun addSystemRow(root: LinearLayout, m: AgentMessage) {
        val row = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        row.addView(
            TextView(c).apply {
                applyFont(T.font.micro, if (m.copyable) T.color.danger else T.color.ink3)
                text = m.text
                setLineSpacing(0f, 1.3f)
            },
            LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
        )
        if (m.copyable) {
            row.addView(
                TextView(c).apply {
                    applyFont(T.font.micro, T.color.accent)
                    text = "复制"
                    contentDescription = "复制错误信息"
                    setPadding(c.dp(T.space.m), 0, 0, 0)
                    isClickable = true
                    setOnClickListener {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                        cm.setPrimaryClip(android.content.ClipData.newPlainText("error", m.text))
                        toast("已复制")
                    }
                }
            )
        }
        row.setPadding(c.dp(T.space.l), c.dp(T.space.xs), c.dp(T.space.l), c.dp(T.space.xs))
        root.addView(row, LinearLayout.LayoutParams(
            LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT
        ))
    }
    /* ---------------- 线程 / 小工具 ---------------- */
    private fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block)
    }
    private fun toast(text: String) {
        if (::promptBar.isInitialized && promptBar.isSheetOpen()) {
            val content = rootView?.findViewById<View>(android.R.id.content) as? ViewGroup
            if (content != null) {
                Toast.show(content, text, promptBar.sheetHeightPx() + c.dp(12f))
                return
            }
        }
        Toast.show(this, text)
    }
    private fun firstLine(s: String): String {
        val i = s.indexOf('\n')
        val t = if (i < 0) s else s.substring(0, i)
        return if (t.length > 120) t.substring(0, 120) else t
    }
    companion object {
        private const val TAG_LIVE = "agent_live_body"
        private const val TAG_COLLAPSED = "agent_body_collapsed"
        private const val TAG_THOUGHT = "agent_thought_line"
        private const val HISTORY_PAGE = 20
        @Volatile private var retained: AgentUiState? = null
        private fun takeRetained(): AgentUiState {
            val s = retained
            retained = null
            return s ?: AgentUiState()
        }
    }
    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        alive = false
        main.removeCallbacks(ticker)
        regOverlay?.cancel(); regStream?.cancel(); regTab?.cancel()
        regOverlay = null; regStream = null; regTab = null
        activeConfirm?.dismiss()
        activeConfirm = null
        meterSheet?.dismiss(immediate = true)
        meterSheet = null
        linkSheet?.dismiss(immediate = true)
        linkSheet = null
        historySheet?.dismiss(immediate = true)
        historySheet = null
        historyHost = null
        historyGen++
    }
}
