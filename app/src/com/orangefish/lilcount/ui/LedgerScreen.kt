package com.orangefish.lilcount.ui
import android.app.DatePickerDialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.Editable
import android.text.InputFilter
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.orangefish.lilcount.DataStore
import com.orangefish.lilcount.R
import org.json.JSONObject
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
class LedgerScreen(context: Context, private val store: DataStore) : FrameLayout(context) {
    private val state = LedgerUiState()
    private val main = Handler(Looper.getMainLooper())
    private val c: Context get() = context
    private lateinit var pageScroll: ScrollView
    private lateinit var pageBody: LinearLayout
    private lateinit var dataArea: LinearLayout
    private lateinit var fullState: StateView
    private lateinit var fab: LinearLayout
    private lateinit var errorBanner: LinearLayout
    private lateinit var errorText: TextView
    private lateinit var topBar: LinearLayout
    private lateinit var prevBtn: ImageView
    private lateinit var monthBtn: TextView
    private lateinit var nextBtn: ImageView
    private lateinit var todayBtn: TextView
    private lateinit var daySegText: TextView
    private lateinit var daySegLine: View
    private lateinit var monthSegText: TextView
    private lateinit var monthSegLine: View
    private lateinit var summaryLabel: TextView
    private lateinit var summaryTotal: AutoFitTextView
    private lateinit var incomeValue: AutoFitTextView
    private lateinit var saveValue: AutoFitTextView
    private lateinit var netValue: AutoFitTextView
    private lateinit var summaryHint: TextView
    private lateinit var carousel: BarCarouselView
    private lateinit var catBlock: LinearLayout
    private lateinit var catTitle: TextView
    private lateinit var catView: CategoryBarView
    private lateinit var listContainer: LinearLayout
    private val rowViews = HashMap<String, View>()
    private var activeSheet: BottomSheet? = null
    private var sheetKind = 0
    private var editorReg: BackDispatcher.Registration? = null
    private var confirmReg: BackDispatcher.Registration? = null
    private var pickerReg: BackDispatcher.Registration? = null
    private var editorRefresh: (() -> Unit)? = null
    private var highlightRunnable: Runnable? = null
    private var stateViewKey: String? = null
    private var loadGen = 0
    private var safeTop = 0
    private var safeBottom = 0
    private var lastTotalCents: Long? = null
    private var totalAnim: android.animation.ValueAnimator? = null
    private data class CellView(val label: TextView, val value: AutoFitTextView)
    private data class CatChip(val cat: Category, val root: LinearLayout, val icon: ImageView, val text: TextView)
    private data class SegmentView(val root: LinearLayout, val label: TextView, val line: View)
    init {
        setBackgroundColor(c.color(T.color.bg)); buildPage(); addView(pageScroll, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)); fullState = StateView(c); fullState.visibility = View.GONE; addView(fullState, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)); buildFab(); setOnApplyWindowInsetsListener { _, insets ->
            safeTop = insets.topPx(); safeBottom = insets.bottomPx(); applyMetrics(); insets
        }
        addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> applyMetrics() }
        post {
            if (store.isReady) reload() else {
                state.beginLoad(); renderPage()
            }
        }
    }
    fun reload() {
        if (!store.isReady) {
            state.beginLoad(); renderPage(); return
        }
        state.beginLoad(); renderPage(); val gen = ++loadGen; Thread({
            val res = runCatching { readRecords() }
            post {
                if (gen != loadGen) return@post
                if (res.isSuccess) {
                    state.loaded(res.getOrThrow()); renderPage()
                } else {
                    state.loadFailed("本地数据暂时打不开"); renderPage()
                }
            }
        }, "lilcount-ledger-load").apply { isDaemon = true }.start()
    }
    fun openNewEntry() {
        if (state.editor != null) return; state.openNewEditor(); showEditorSheet()
    }
    fun onResumeRefresh() {
        if (!store.isReady) return; state.catchUpToToday()
        reload()
    }
    private fun readRecords(): List<LedgerRecord> {
        if (!store.isReady) throw IllegalStateException("数据层未就绪"); val snap = JSONObject(store.snapshot())
        val arr = snap.optJSONArray("ledger") ?: return emptyList(); val out = ArrayList<LedgerRecord>(arr.length()); for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val idRaw = o.optString("id", ""); val id = if (idRaw.isEmpty()) "invalid-$i" else idRaw
            val ts = if (o.has("ts") && !o.isNull("ts")) o.optLong("ts", 0L) else 0L
            val amtRaw = o.opt("amount"); val hasAmt = amtRaw is Number && amtRaw.toDouble().isFinite() && amtRaw.toDouble() >= 0.0
            val cents = if (hasAmt) Math.round(amtRaw.toDouble() * 100.0) else 0L
            val kind = LedgerKind.parse(o.optString("kind", "")); val cat = o.optString("cat", ""); val note = o.optString("note", ""); val valid = idRaw.isNotEmpty() && hasAmt && kind != null && ts > 0L; out.add(LedgerRecord(id, ts, cents, kind, cat, note, valid))
        }
        return out
    }
    private fun writeOp(op: JSONObject): Boolean {
        if (!store.isReady) return false; return try {
            store.dataApply(op.toString()) == "ok"
        } catch (_: Throwable) {
            false
        }
    }
    private fun applyMetrics() {
        val width = width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
        val density = resources.displayMetrics.density; val widthDp = width / density; val base = if (widthDp <= 360f) T.space.m else T.space.l
        val maxW = T.size.contentMax; val side = max(c.dp(base).toFloat(), (width - c.dp(maxW)) / 2f).toInt(); pageBody.setPadding(side, safeTop + c.dp(T.space.s), side,
            safeBottom + c.dp(T.size.touch + T.space.xxl + T.space.l))
        (fab.layoutParams as? LayoutParams)?.let {
            it.bottomMargin = safeBottom + c.dp(T.space.l); it.rightMargin = max(c.dp(T.space.l), (width - c.dp(maxW)) / 2 + c.dp(T.space.l)); fab.layoutParams = it
        }
        fullState.setPadding(c.dp(T.space.l), safeTop + c.dp(T.space.l), c.dp(T.space.l),
            safeBottom + c.dp(T.space.xxl))
    }
    private fun buildPage() {
        pageScroll = ScrollView(c).apply {
            isFillViewport = false; overScrollMode = View.OVER_SCROLL_NEVER; isVerticalScrollBarEnabled = false
        }
        pageBody = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        pageScroll.addView(pageBody, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        errorBanner = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setBackground(rounded(c.color(T.color.surface3), c.dp(T.radius.chip).toFloat())); val p = c.dp(T.space.m); setPadding(p, c.dp(T.space.s), p, c.dp(T.space.s)); visibility = View.GONE
        }
        errorText = tv("", T.font.caption, T.color.danger).apply { maxLines = 2 }
        errorBanner.addView(errorText, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)); val retry = tv("重试", T.font.caption, T.color.accent).apply {
            setPadding(c.dp(T.space.m), c.dp(T.space.xs), c.dp(T.space.xs), c.dp(T.space.xs))
        }
        tap(retry, "重试") { reload() }
        errorBanner.addView(retry)
        pageBody.addView(errorBanner, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = c.dp(T.space.s)
        })
        topBar = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        }
        prevBtn = iconBtn(R.drawable.ic_left, "上个月") { changeMonth { state.prevMonth() } }
        monthBtn = tv(LedgerDates.monthLabel(state.visibleYear, state.visibleMonth), T.font.title, T.color.ink)
            .apply {
                setPadding(c.dp(T.space.s), c.dp(T.space.s), c.dp(T.space.s), c.dp(T.space.s))
            }
        tap(monthBtn, "选择月份") { openMonthPickerSheet() }
        nextBtn = iconBtn(R.drawable.ic_right, "下个月") { changeMonth { state.nextMonth() } }
        todayBtn = tv("今日", T.font.caption, T.color.accent).apply {
            setBackground(rounded(c.color(T.color.surface2), c.dp(T.radius.pill).toFloat())); val ph = c.dp(T.space.m); val pv = c.dp(T.space.s); setPadding(ph, pv, ph, pv)
        }
        tap(todayBtn, "回到今天") { if (state.clickToday()) renderPage() }
        topBar.addView(prevBtn, LinearLayout.LayoutParams(c.dp(T.size.touch), c.dp(T.size.touch))); topBar.addView(monthBtn, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, c.dp(T.size.touch)).apply { gravity = Gravity.CENTER_VERTICAL })
        topBar.addView(nextBtn, LinearLayout.LayoutParams(c.dp(T.size.touch), c.dp(T.size.touch))); topBar.addView(View(c), LinearLayout.LayoutParams(0, 1, 1f)); topBar.addView(todayBtn, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { gravity = Gravity.CENTER_VERTICAL })
        pageBody.addView(topBar, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        val segRow = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        }
        val daySeg = makeSegment("今日") { if (state.clickToday()) renderPage() }
        daySegText = daySeg.label; daySegLine = daySeg.line; val monthSeg = makeSegment("本月") { if (state.clickMonthSegment()) renderPage() }
        monthSegText = monthSeg.label; monthSegLine = monthSeg.line; segRow.addView(daySeg.root, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)); segRow.addView(monthSeg.root, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            leftMargin = c.dp(T.space.l)
        })
        pageBody.addView(segRow, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = c.dp(T.space.xs); bottomMargin = c.dp(T.space.m)
        })
        dataArea = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        pageBody.addView(dataArea, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        val summaryCard = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL; setBackground(rounded(c.color(T.color.surface), c.dp(T.radius.card).toFloat())); val p = c.dp(T.space.l); setPadding(p, p, p, p)
        }
        summaryLabel = tv("今日支出", T.font.caption, T.color.ink2); summaryCard.addView(summaryLabel); summaryTotal = AutoFitTextView(c, T.font.num.sizeSp).apply {
            applyFont(T.font.display, T.color.ink, true); setPadding(0, c.dp(T.space.xs), 0, 0)
        }
        summaryCard.addView(summaryTotal); val grid = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        val incomeCell = makeCell("收入"); val saveCell = makeCell("存钱"); val netCell = makeCell("结余"); incomeValue = incomeCell.value; saveValue = saveCell.value; netValue = netCell.value; grid.addView(incomeCell.label.parent as View, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)); grid.addView(verticalSep()); grid.addView(saveCell.label.parent as View, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)); grid.addView(verticalSep()); grid.addView(netCell.label.parent as View, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)); summaryCard.addView(grid, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = c.dp(T.space.l)
        })
        summaryHint = tv("", T.font.caption, T.color.ink3).apply {
            setLineSpacing(0f, 1.35f)
        }
        summaryCard.addView(summaryHint, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = c.dp(T.space.m)
        })
        dataArea.addView(summaryCard, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        carousel = BarCarouselView(c).apply {
            onSelectDate = { date ->
                if (state.selectDay(date)) renderPage()
            }
        }
        dataArea.addView(carousel, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, c.dp(T.size.row * 3)).apply {
            topMargin = c.dp(T.space.m)
        })
        catBlock = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        catTitle = tv("", T.font.micro, T.color.ink3); catBlock.addView(catTitle, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)); catView = CategoryBarView(c); catBlock.addView(catView, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = c.dp(T.space.xs)
        })
        dataArea.addView(catBlock, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = c.dp(T.space.m)
        })
        listContainer = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        dataArea.addView(listContainer, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = c.dp(T.space.s)
        })
    }
    private fun buildFab() {
        fab = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; setBackground(rounded(c.color(T.color.accent), c.dp(T.radius.pill).toFloat())); val ph = c.dp(T.space.l); val pv = c.dp(T.space.m); setPadding(ph, pv, ph, pv); minimumHeight = c.dp(T.size.touch)
        }
        tap(fab, "记一笔") { openNewEntry() }
        val ico = ImageView(c).apply {
            setImageResource(R.drawable.ic_plus); setColorFilter(c.color(T.color.onAccent)); contentDescription = null
        }
        fab.addView(ico, LinearLayout.LayoutParams(c.dp(T.size.icon), c.dp(T.size.icon))); val label = tv("记一笔", T.font.body, T.color.onAccent).apply { setPadding(c.dp(T.space.s), 0, 0, 0) }
        fab.addView(label); addView(fab, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.BOTTOM or Gravity.END; bottomMargin = c.dp(T.space.l); rightMargin = c.dp(T.space.l)
        })
    }
    private fun tv(text: String, font: FontToken, colorRes: Int, numeric: Boolean = false): TextView =
        TextView(c).apply {
            this.text = text; applyFont(font, colorRes, numeric); gravity = Gravity.START
        }
    private fun tap(view: View, label: String, action: () -> Unit) {
        view.isClickable = true; view.contentDescription = label; view.setOnClickListener { action() }
    }
    private fun iconBtn(res: Int, label: String, action: () -> Unit): ImageView =
        ImageView(c).apply {
            setImageResource(res); setColorFilter(c.color(T.color.ink2)); val p = c.dp(T.space.m); setPadding(p, p, p, p); setOnClickListener { action() }
            contentDescription = label; isClickable = true
        }
    private fun makeSegment(text: String, action: () -> Unit): SegmentView {
        val col = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding(c.dp(T.space.xs), 0, c.dp(T.space.xs), 0); setOnClickListener { action() }
            isClickable = true; contentDescription = text
        }
        val label = tv(text, T.font.body, T.color.ink3).apply {
            val pv = c.dp(T.space.s); setPadding(0, pv, 0, c.dp(T.space.xs))
        }
        val line = View(c).apply {
            setBackgroundColor(c.color(T.color.accent))
        }
        col.addView(label); col.addView(line, LinearLayout.LayoutParams(c.dp(T.size.touch), c.hairline())); return SegmentView(col, label, line)
    }
    private fun makeCell(label: String): CellView {
        val col = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL; setPadding(c.dp(T.space.s), 0, c.dp(T.space.s), 0)
        }
        val k = tv(label, T.font.caption, T.color.ink3); val v = AutoFitTextView(c, T.font.caption.sizeSp).apply {
            applyFont(T.font.num, T.color.ink, true)
        }
        col.addView(k); col.addView(v, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = c.dp(T.space.xs)
        })
        return CellView(k, v)
    }
    private fun verticalSep(): View =
        View(c).apply { setBackgroundColor(c.color(T.color.sep)) }.also {
            it.layoutParams = LinearLayout.LayoutParams(c.hairline(), c.dp(T.space.xxl)).apply {
                topMargin = c.dp(T.space.xs)
            }
        }
    private fun renderPage() {
        val fullLoading = state.loading && !state.hasLoaded; val fullError = !state.loading && state.loadError != null && !state.hasLoaded; if (fullLoading || fullError) {
            pageScroll.visibility = View.GONE; fab.visibility = View.GONE; fullState.visibility = View.VISIBLE; if (fullLoading) {
                if (stateViewKey != "loading") {
                    stateViewKey = "loading"; fullState.showLoading()
                }
            } else {
                val key = "error:" + (state.loadError ?: ""); if (stateViewKey != key) {
                    stateViewKey = key; fullState.showError(state.loadError ?: "读取失败") { reload() }
                }
            }
            return
        }
        stateViewKey = null; fullState.visibility = View.GONE; pageScroll.visibility = View.VISIBLE; fab.visibility = View.VISIBLE
        errorBanner.visibility = if (state.loadError != null) View.VISIBLE else View.GONE
        errorText.text = state.loadError ?: ""; dataArea.alpha = if (state.loadError != null) 0.5f else 1f
        val now = state.nowDate(); prevBtn.contentDescription = "上个月"; monthBtn.text = LedgerDates.monthLabel(state.visibleYear, state.visibleMonth); nextBtn.isEnabled = !state.visibleIsCurrentMonth(); nextBtn.alpha = if (nextBtn.isEnabled) 1f else 0.3f
        todayBtn.visibility = if (state.selectedDate != now) View.VISIBLE else View.GONE
        val dayOn = state.mode == LedgerMode.DAY; daySegText.setTextColor(c.color(if (dayOn) T.color.ink else T.color.ink3))
        daySegLine.visibility = if (dayOn) View.VISIBLE else View.INVISIBLE
        monthSegText.setTextColor(c.color(if (!dayOn) T.color.ink else T.color.ink3))
        monthSegLine.visibility = if (!dayOn) View.VISIBLE else View.INVISIBLE
        val s = state.summary(); summaryLabel.text = s.label
        /* core §1.3：切日 / 切月金额滚动 T.motion.counter（不逐位翻转）；移除动画时直接跳。 */
        val prevCents = lastTotalCents; totalAnim?.cancel(); totalAnim = null
        if (prevCents != null && prevCents != s.totalCents && !c.reducedMotion()) {
            val from = prevCents; val to = s.totalCents
            totalAnim = android.animation.ValueAnimator.ofInt(0, 1000).apply {
                duration = T.motion.counter
                addUpdateListener {
                    val t = (it.animatedValue as Int) / 1000f
                    summaryTotal.text = Money.format(from + ((to - from) * t).toLong())
                }
                addListener(object : android.animation.AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: android.animation.Animator) { summaryTotal.text = s.totalText }
                })
                start()
            }
        } else {
            summaryTotal.text = s.totalText
        }
        lastTotalCents = s.totalCents
        summaryTotal.applyFont(if (s.totalText.length > 10) T.font.amountLong else T.font.display, T.color.ink, true)
        incomeValue.text = s.incomeText; saveValue.text = s.saveText; netValue.text = s.netText
        incomeValue.applyFont(if (s.incomeText.length > 10) T.font.amountLong else T.font.num, T.color.ink, true)
        saveValue.applyFont(if (s.saveText.length > 10) T.font.amountLong else T.font.num, T.color.ink, true)
        netValue.applyFont(if (s.netText.length > 10) T.font.amountLong else T.font.num, if (s.netNegative) T.color.danger else T.color.ink, true)
        summaryHint.text = s.hint
        val bars = state.monthBars(); val idx = bars.indexOfFirst { it.date == state.selectedDate }.let { if (it < 0) 0 else it }
        carousel.setDays(bars, idx)
        val slices = state.categorySlices(); catBlock.visibility = if (slices.isEmpty()) View.GONE else View.VISIBLE
        if (slices.isNotEmpty()) {
            catTitle.text = when {
                state.mode == LedgerMode.MONTH -> "本月分类"; state.selectedDate == now -> "今日分类"
                else -> "${state.selectedDate.month}/${state.selectedDate.day} 分类"
            }
            catView.setSlices(slices)
        }
        renderList()
    }
    private fun renderList() {
        listContainer.removeAllViews(); rowViews.clear(); val shown = state.shownRecords(); if (shown.isEmpty()) {
            val empty = StateView(c); empty.showEmpty(state.emptyTitle(), "点右下角记一笔", "记一笔") { openNewEntry() }
            listContainer.addView(empty, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)); return
        }
        for (g in state.groups()) {
            val head = LinearLayout(c).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(c.dp(T.space.xs), c.dp(T.space.l), c.dp(T.space.xs), c.dp(T.space.s))
            }
            val left = tv("${g.date.month}月${g.date.day}日 ${g.weekday}", T.font.micro, T.color.ink3)
            val right = tv("支出 ${Money.format(g.expenseCents)}", T.font.micro, T.color.ink3, true)
            head.addView(left, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)); head.addView(right); listContainer.addView(head); for (rec in g.records) {
                val row = buildRecordRow(rec); rowViews[rec.id] = row; listContainer.addView(row, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)); val sep = View(c).apply { setBackgroundColor(c.color(T.color.sep)) }
                listContainer.addView(sep, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, c.hairline()))
            }
        }
    }
    private fun buildRecordRow(rec: LedgerRecord): View {
        val row = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; minimumHeight = c.dp(T.size.touch); val ph = c.dp(T.space.s); val pv = c.dp(T.space.s); setPadding(ph, pv, ph, pv); if (rec.id == state.highlightId) setBackground(rounded(c.color(T.color.highlight), c.dp(T.radius.chip).toFloat())); minimumHeight = c.dp(T.size.touch)
        }
        tap(row, if (rec.valid) "编辑 ${Categories.nameOf(rec.cat)} ${Money.format(rec.amountCents)}" else "数据异常") {
            state.openEditor(rec); showEditorSheet()
        }
        val ico = ImageView(c).apply {
            setImageResource(catIcon(if (rec.valid) Categories.iconOf(rec.cat) else "other"))
            setColorFilter(c.color(T.color.ink2)); contentDescription = null
        }
        row.addView(ico, LinearLayout.LayoutParams(c.dp(T.size.icon), c.dp(T.size.icon)).apply {
            marginEnd = c.dp(T.space.m)
        })
        val mid = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        if (rec.valid) {
            val kind = rec.kind ?: LedgerKind.EXPENSE; val tag = when (kind) { LedgerKind.SAVE -> " · 存入"; LedgerKind.INCOME -> " · 收入"; else -> "" }
            val name = tv(Categories.nameOf(rec.cat) + tag, T.font.body, T.color.ink).apply {
                maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
            }
            mid.addView(name); if (rec.note.isNotEmpty()) {
                val note = tv(rec.note, T.font.caption, T.color.ink3).apply {
                    maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
                }
                mid.addView(note, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                    topMargin = c.dp(T.space.xs)
                })
            }
        } else {
            mid.addView(tv("数据异常", T.font.body, T.color.danger))
        }
        row.addView(mid, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)); val amountText: String; val colorRes: Int; if (!rec.valid) {
            amountText = "--"; colorRes = T.color.ink3
        } else {
            val kind = rec.kind ?: LedgerKind.EXPENSE; amountText = when (kind) {
                LedgerKind.INCOME -> "+" + Money.format(rec.amountCents); LedgerKind.SAVE -> "→" + Money.format(rec.amountCents)
                else -> Money.format(rec.amountCents)
            }
            colorRes = when (kind) {
                LedgerKind.INCOME -> T.color.income; LedgerKind.SAVE -> T.color.save
                else -> T.color.expense
            }
        }
        val amount = AutoFitTextView(c, T.font.caption.sizeSp).apply {
            applyFont(T.font.body, colorRes, true); setPadding(c.dp(T.space.s), 0, 0, 0)
        }
        amount.text = amountText; row.addView(amount, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)); return row
    }
    private fun catIcon(key: String): Int = when (key) {
        "food" -> R.drawable.ic_cat_food
        "ride" -> R.drawable.ic_cat_ride
        "fun" -> R.drawable.ic_cat_fun
        "daily" -> R.drawable.ic_cat_daily
        "home" -> R.drawable.ic_cat_home
        "shield" -> R.drawable.ic_cat_shield
        "chart" -> R.drawable.ic_cat_chart
        "wallet" -> R.drawable.ic_cat_wallet
        "receipt" -> R.drawable.ic_cat_receipt
        else -> R.drawable.ic_cat_other
    }
    private fun scheduleHighlightClear() {
        highlightRunnable?.let { main.removeCallbacks(it) }
        val r = Runnable {
            if (state.highlightId != null) {
                state.clearHighlight(); renderPage()
            }
        }
        highlightRunnable = r; main.postDelayed(r, T.time.slowFirstToken)
    }
    private fun scrollToRecord(id: String) {
        val v = rowViews[id] ?: return; pageScroll.post { v.requestRectangleOnScreen(Rect(0, 0, v.width, v.height), true) }
    }
    private fun changeMonth(block: () -> Boolean) {
        val prev = state.snapshotView(); if (!block()) return; val res = runCatching { readRecords() }
        if (res.isSuccess) {
            state.loaded(res.getOrThrow()); renderPage()
        } else {
            state.restoreView(prev); state.loadFailed("本地数据暂时打不开"); renderPage()
        }
    }
    private fun openMonthPickerSheet() {
        if (activeSheet != null) activeSheet?.dismiss(immediate = true); state.openMonthPicker(); showPickerSheet()
    }
    private fun showPickerSheet() {
        lateinit var sheet: BottomSheet
        sheet = BottomSheet(this, "选择月份", buildMonthPickerView()) {
            if (activeSheet === sheet) activeSheet = null; pickerReg?.cancel(); pickerReg = null; if (sheetKind == KIND_MONTH) state.closeMonthPicker()
        }
        activeSheet = sheet; sheetKind = KIND_MONTH; pickerReg?.cancel(); pickerReg = BackDispatcher.register(BackDispatcher.LEVEL_OVERLAY) {
            if (activeSheet?.isClosing == true) return@register true
            closeMonthPickerSheet(); true
        }
        sheet.show()
    }
    private fun rebuildMonthPicker() {
        activeSheet?.setContent("选择月份", buildMonthPickerView())
    }
    private fun closeMonthPickerSheet() {
        state.closeMonthPicker(); activeSheet?.dismiss()
    }
    private fun buildMonthPickerView(): View {
        val root = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        if (state.loadError != null) {
            val err = tv(state.loadError ?: "", T.font.caption, T.color.danger).apply {
                setBackground(rounded(c.color(T.color.surface3), c.dp(T.radius.chip).toFloat())); val p = c.dp(T.space.m); setPadding(p, c.dp(T.space.s), p, c.dp(T.space.s))
            }
            root.addView(err, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = c.dp(T.space.m)
            })
        }
        val yearRow = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        }
        val prev = iconBtn(R.drawable.ic_left, "上一年") {
            state.pickerPrevYear(); rebuildMonthPicker()
        }
        val year = tv("${state.pickerYear} 年", T.font.body, T.color.ink).apply { gravity = Gravity.CENTER }
        val next = iconBtn(R.drawable.ic_right, "下一年") {
            state.pickerNextYear(); rebuildMonthPicker()
        }
        next.isEnabled = state.pickerYear < state.nowDate().year; next.alpha = if (next.isEnabled) 1f else 0.3f
        yearRow.addView(prev, LinearLayout.LayoutParams(c.dp(T.size.touch), c.dp(T.size.touch))); yearRow.addView(year, LinearLayout.LayoutParams(0, c.dp(T.size.touch), 1f)); yearRow.addView(next, LinearLayout.LayoutParams(c.dp(T.size.touch), c.dp(T.size.touch))); root.addView(yearRow, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        val grid = GridLayout(c).apply { columnCount = 3 }
        val now = state.nowDate(); for (m in 1..12) {
            val future = state.isFutureMonth(state.pickerYear, m); val selected = state.mode == LedgerMode.MONTH && state.visibleYear == state.pickerYear && state.visibleMonth == m; val todayMonth = state.pickerYear == now.year && m == now.month; val cell = FrameLayout(c); val label = tv("${m}月", T.font.body,
                if (selected) T.color.onAccent else if (future) T.color.ink3 else T.color.ink).apply {
                gravity = Gravity.CENTER; setBackground(rounded(
                    c.color(if (selected) T.color.accent else T.color.surface2),
                    c.dp(T.radius.chip).toFloat()
                )); if (!future) {
                    isClickable = true; contentDescription = "${state.pickerYear}年${m}月"
                    setOnClickListener { pickMonthFromSheet(state.pickerYear, m) }
                }
            }
            cell.addView(label, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)); if (todayMonth) {
                val dot = View(c).apply {
                    setBackground(rounded(c.color(if (selected) T.color.onAccent else T.color.accent), c.dp(T.radius.pill).toFloat()))
                }
                cell.addView(dot, FrameLayout.LayoutParams(c.dp(T.space.xs), c.dp(T.space.xs),
                    Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                    bottomMargin = c.dp(T.space.xs)
                })
            }
            val lp = GridLayout.LayoutParams().apply {
                width = 0; height = c.dp(T.size.touch); columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f); rowSpec = GridLayout.spec(GridLayout.UNDEFINED); setMargins(c.dp(T.space.xs), c.dp(T.space.xs), c.dp(T.space.xs), c.dp(T.space.xs))
            }
            grid.addView(cell, lp)
        }
        root.addView(grid, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = c.dp(T.space.s)
        })
        return root
    }
    private fun pickMonthFromSheet(year: Int, month: Int) {
        val prev = state.snapshotView(); if (!state.pickMonth(year, month)) return; val res = runCatching { readRecords() }
        if (res.isSuccess) {
            state.loaded(res.getOrThrow()); state.closeMonthPicker(); activeSheet?.dismiss(); renderPage()
        } else {
            state.restoreView(prev); state.loadFailed("本地数据暂时打不开，已保留原月份"); rebuildMonthPicker()
        }
    }
    private fun showEditorSheet() {
        if (activeSheet != null) activeSheet?.dismiss(immediate = true); val ed = state.editor ?: return; val title = if (ed.recordId == null) "记一笔" else "编辑账单"
        val built = buildEditorView(); lateinit var sheet: BottomSheet
        sheet = BottomSheet(this, title, built) {
            if (activeSheet === sheet) activeSheet = null; editorRefresh = null; if (sheetKind == KIND_EDITOR) {
                confirmReg?.cancel(); confirmReg = null; editorReg?.cancel(); editorReg = null; if (state.editor != null) state.closeEditor()
            }
        }
        activeSheet = sheet; sheetKind = KIND_EDITOR; confirmReg?.cancel(); confirmReg = null; editorReg?.cancel(); editorReg = BackDispatcher.register(BackDispatcher.LEVEL_OVERLAY) {
            if (activeSheet?.isClosing == true) return@register true
            closeEditorSheet(); true
        }
        sheet.show()
    }
    private fun rebuildEditorForm() {
        val ed = state.editor ?: return; activeSheet?.setContent(if (ed.recordId == null) "记一笔" else "编辑账单", buildEditorView())
    }
    private fun closeEditorSheet() {
        state.closeEditor(); activeSheet?.dismiss()
    }
    private fun buildEditorView(): View {
        val ed = state.editor ?: return LinearLayout(c); val root = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        val kindRow = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL }
        for (k in LedgerKind.values()) {
            val label = when (k) { LedgerKind.EXPENSE -> "支出"; LedgerKind.INCOME -> "收入"; LedgerKind.SAVE -> "存钱" }
            val on = ed.kind == k; val chip = tv(label, T.font.body, if (on) T.color.onAccent else T.color.ink2).apply {
                gravity = Gravity.CENTER; setBackground(rounded(c.color(if (on) T.color.accent else T.color.surface2), c.dp(T.radius.chip).toFloat()))
                val p = c.dp(T.space.s); setPadding(p, p, p, p)
            }
            tap(chip, label) {
                state.editKind(k); rebuildEditorForm()
            }
            kindRow.addView(chip, LinearLayout.LayoutParams(0, c.dp(T.size.touch), 1f).apply {
                setMargins(c.dp(T.space.xs), 0, c.dp(T.space.xs), 0)
            })
        }
        root.addView(kindRow, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        val amountRow = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(c.dp(T.space.s), c.dp(T.space.m), c.dp(T.space.s), c.dp(T.space.xs))
        }
        amountRow.addView(tv("¥", T.font.body, T.color.ink3)); val amountInput = EditText(c).apply {
            applyFont(T.font.amountInput, T.color.ink, true); hint = "0"; setHintTextColor(c.color(T.color.ink3)); background = null; inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
            isSingleLine = true; setPadding(c.dp(T.space.s), c.dp(T.space.xs), c.dp(T.space.xs), c.dp(T.space.xs)); contentDescription = "金额"; setText(ed.amountText); setSelection(text.length)
        }
        amountRow.addView(amountInput, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)); root.addView(amountRow); val errorLine = tv("", T.font.caption, T.color.danger).apply { visibility = View.GONE }
        root.addView(errorLine, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            leftMargin = c.dp(T.space.s); rightMargin = c.dp(T.space.s); bottomMargin = c.dp(T.space.xs)
        })
        val grid = GridLayout(c).apply { columnCount = 3 }
        val chips = ArrayList<CatChip>()
        var refreshCats: () -> Unit = {}
        for (cat in Categories.forKind(ed.kind)) {
            val on = ed.cat == cat.id; val chipRoot = LinearLayout(c).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; setBackground(rounded(c.color(if (on) T.color.accent else T.color.surface2), c.dp(T.radius.chip).toFloat()))
                val p = c.dp(T.space.xs); setPadding(p, p, p, p); minimumHeight = c.dp(T.size.touch); contentDescription = cat.name; isClickable = true; setOnClickListener {
                    state.editCat(cat.id); refreshCats()
                }
            }
            val ic = ImageView(c).apply {
                setImageResource(catIcon(cat.icon)); setColorFilter(c.color(if (on) T.color.onAccent else T.color.ink2))
                contentDescription = null
            }
            val name = tv(cat.name, T.font.caption, if (on) T.color.onAccent else T.color.ink).apply {
                setPadding(c.dp(T.space.xs), 0, 0, 0); maxLines = 1
            }
            chipRoot.addView(ic, LinearLayout.LayoutParams(c.dp(T.size.icon), c.dp(T.size.icon))); chipRoot.addView(name); val lp = GridLayout.LayoutParams().apply {
                width = 0; height = c.dp(T.size.touch); columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f); rowSpec = GridLayout.spec(GridLayout.UNDEFINED); setMargins(c.dp(T.space.xs), c.dp(T.space.xs), c.dp(T.space.xs), c.dp(T.space.xs))
            }
            grid.addView(chipRoot, lp); chips.add(CatChip(cat, chipRoot, ic, name))
        }
        refreshCats = {
            val cur = state.editor; val sel = cur?.cat; for (ch in chips) {
                val on = ch.cat.id == sel; ch.root.setBackground(rounded(c.color(if (on) T.color.accent else T.color.surface2), c.dp(T.radius.chip).toFloat()))
                ch.icon.setColorFilter(c.color(if (on) T.color.onAccent else T.color.ink2))
                ch.text.setTextColor(c.color(if (on) T.color.onAccent else T.color.ink))
            }
        }
        root.addView(grid, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = c.dp(T.space.xs)
        })
        val dateRow = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; minimumHeight = c.dp(T.size.touch); setBackground(rounded(c.color(T.color.surface2), c.dp(T.radius.chip).toFloat())); val p = c.dp(T.space.m); setPadding(p, 0, p, 0); isClickable = true; contentDescription = "日期"
        }
        val dateLabel = tv("日期", T.font.caption, T.color.ink3); val dateValue = tv("", T.font.body, T.color.ink); dateRow.addView(dateLabel, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)); dateRow.addView(dateValue); fun refreshDate() {
            val d = state.editor?.date ?: return; dateValue.text = "${d.year}年${d.month}月${d.day}日"
        }
        refreshDate(); dateRow.setOnClickListener {
            val cur = state.editor ?: return@setOnClickListener
            val dlg = DatePickerDialog(c, { _, y, m, d ->
                if (state.editDate(DayDate(y, m + 1, d))) {
                    refreshDate(); editorRefresh?.invoke()
                }
            }, cur.date.year, cur.date.month - 1, cur.date.day)
            dlg.datePicker.maxDate = System.currentTimeMillis(); dlg.show()
        }
        root.addView(dateRow, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = c.dp(T.space.m)
        })
        val noteInput = EditText(c).apply {
            applyFont(T.font.body, T.color.ink); hint = "备注（可不填）"; setHintTextColor(c.color(T.color.ink3)); setBackground(rounded(c.color(T.color.surface2), c.dp(T.radius.chip).toFloat())); filters = arrayOf<android.text.InputFilter>(InputFilter.LengthFilter(20)); isSingleLine = true; val p = c.dp(T.space.m); setPadding(p, c.dp(T.space.s), p, c.dp(T.space.s)); contentDescription = "备注"; setText(ed.note); setSelection(text.length)
        }
        root.addView(noteInput, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = c.dp(T.space.m)
        })
        val saveErrorBar = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setBackground(rounded(c.color(T.color.surface3), c.dp(T.radius.chip).toFloat())); val p = c.dp(T.space.m); setPadding(p, c.dp(T.space.s), p, c.dp(T.space.s)); visibility = View.GONE
        }
        val saveErrorText = tv("", T.font.caption, T.color.danger); saveErrorBar.addView(saveErrorText, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)); val retrySave = tv("重试", T.font.caption, T.color.accent).apply {
            setPadding(c.dp(T.space.m), c.dp(T.space.xs), c.dp(T.space.xs), c.dp(T.space.xs))
        }
        tap(retrySave, "重试保存") { performSave() }
        saveErrorBar.addView(retrySave)
        root.addView(saveErrorBar, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = c.dp(T.space.m)
        })
        val saveBtn = tv("", T.font.body, T.color.onAccent).apply {
            gravity = Gravity.CENTER; minimumHeight = c.dp(T.size.touch); contentDescription = "保存"
        }
        tap(saveBtn, "保存") { performSave() }
        root.addView(saveBtn, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = c.dp(T.space.m)
        })
        val deleteBtn = tv("删除", T.font.body, T.color.danger).apply {
            gravity = Gravity.CENTER; minimumHeight = c.dp(T.size.touch); setBackground(rounded(c.color(T.color.surface2), c.dp(T.radius.chip).toFloat())); contentDescription = "删除"
        }
        tap(deleteBtn, "删除") {
            state.requestDeleteConfirm(); showDeleteConfirm()
        }
        if (ed.recordId != null) {
            root.addView(deleteBtn, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = c.dp(T.space.s)
            })
        }
        fun refreshInline() {
            val cur = state.editor ?: return; val err = state.editErrorText(cur); errorLine.visibility = if (err != null) View.VISIBLE else View.GONE
            errorLine.text = err ?: ""; val canSave = state.canSave(cur) && !cur.submitting; saveBtn.isEnabled = canSave; saveBtn.isClickable = canSave; saveBtn.alpha = if (canSave) 1f else 0.4f
            saveBtn.setBackground(rounded(c.color(T.color.accent), c.dp(T.radius.pill).toFloat())); saveBtn.text = when (cur.kind) {
                LedgerKind.EXPENSE -> "保存支出"; LedgerKind.INCOME -> "记收入"; LedgerKind.SAVE -> "存入"
            }
            val se = cur.saveError; saveErrorBar.visibility = if (se != null) View.VISIBLE else View.GONE
            saveErrorText.text = se ?: ""; deleteBtn.isEnabled = !cur.submitting
        }
        editorRefresh = { refreshInline() }
        amountInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                state.editAmount(s?.toString() ?: ""); refreshInline()
            }
        })
        noteInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                state.editNote(s?.toString() ?: "")
            }
        })
        refreshInline(); return root
    }
    private fun showDeleteConfirm() {
        confirmReg?.cancel(); confirmReg = BackDispatcher.register(BackDispatcher.LEVEL_OVERLAY) {
            cancelDeleteConfirm(); true
        }
        activeSheet?.setContent("删除这笔记录？", buildDeleteConfirmView())
    }
    private fun buildDeleteConfirmView(): View {
        val ed = state.editor; val rec = state.records.firstOrNull { it.id == ed?.recordId }
        val root = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        val detail = if (rec != null && rec.valid) {
            "${LedgerDates.dayMonthLabel(LedgerDates.dateOf(rec.ts))} · ${Categories.nameOf(rec.cat)} · ${Money.format(rec.amountCents)}"
        } else "删除后无法恢复"
        root.addView(tv(detail, T.font.body, T.color.ink2), LinearLayout.LayoutParams(
            LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT
        )); val cancel = tv("取消", T.font.body, T.color.ink).apply {
            gravity = Gravity.CENTER; minimumHeight = c.dp(T.size.touch); setBackground(rounded(c.color(T.color.surface2), c.dp(T.radius.pill).toFloat()))
        }
        tap(cancel, "取消") { cancelDeleteConfirm() }
        root.addView(cancel, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = c.dp(T.space.l)
        })
        val del = tv("删除", T.font.body, T.color.onAccent).apply {
            gravity = Gravity.CENTER; minimumHeight = c.dp(T.size.touch); setBackground(rounded(c.color(T.color.danger), c.dp(T.radius.pill).toFloat()))
        }
        tap(del, "删除") { confirmDelete() }
        root.addView(del, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = c.dp(T.space.s)
        })
        return root
    }
    private fun cancelDeleteConfirm() {
        confirmReg?.cancel(); confirmReg = null; state.cancelDeleteConfirm(); rebuildEditorForm()
    }
    private fun performSave() {
        val ed = state.editor ?: return; val idNew = System.currentTimeMillis().toString() + "-" +
            Integer.toHexString((Math.random() * 0xFFFFFF).toInt()); val rec = state.prepareSave(idNew); if (rec == null) {
            editorRefresh?.invoke(); return
        }
        state.setSubmitting(true); editorRefresh?.invoke(); val op = JSONObject()
            .put("op", "ledger.upsert")
            .put("record", JSONObject()
                .put("id", rec.id)
                .put("ts", rec.ts)
                .put("amount", rec.amountCents / 100.0)
                .put("kind", rec.kind?.id ?: "expense")
                .put("cat", rec.cat)
                .put("note", rec.note)); val ok = writeOp(op); if (!ok) {
            state.saveFailed("保存失败"); editorRefresh?.invoke(); return
        }
        val wasNew = ed.recordId == null; val keepY = pageScroll.scrollY
        val monthChanged = state.saveSucceeded(rec)
        scheduleHighlightClear(); activeSheet?.dismiss(); renderPage()
        /* core §1.7：编辑保存不跳滚动位置；§1.8：新记录才滚到该行。 */
        if (wasNew || monthChanged) scrollToRecord(rec.id) else pageScroll.post { pageScroll.scrollTo(0, keepY) }
        val action = if (wasNew) (if (rec.kind == LedgerKind.SAVE) "已存入 " else "已记 ") else "已改好 "
        Toast.show(this, action + Money.format(rec.amountCents))
    }
    private fun confirmDelete() {
        val id = state.editor?.recordId ?: return; state.setSubmitting(true); val ok = writeOp(JSONObject().put("op", "ledger.delete").put("id", id))
        if (!ok) {
            state.deleteFailed("删除失败"); confirmReg?.cancel(); confirmReg = null; rebuildEditorForm(); return
        }
        confirmReg?.cancel(); confirmReg = null; state.deleteSucceeded(id); activeSheet?.dismiss(); renderPage(); Toast.show(this, "已删除")
    }
    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow(); highlightRunnable?.let { main.removeCallbacks(it) }; totalAnim?.cancel(); totalAnim = null
        editorReg?.cancel(); confirmReg?.cancel(); pickerReg?.cancel(); editorReg = null; confirmReg = null; pickerReg = null; activeSheet = null
    }
    companion object {
        private const val KIND_EDITOR = 1
        private const val KIND_MONTH = 2
    }
}
private class BarCarouselView(context: Context) : View(context) {
    var onSelectDate: (DayDate) -> Unit = {}
    private val c: Context get() = context
    private var bars: List<DayBar> = emptyList()
    private var committed = 0
    private var visual = 0
    private var pos = 0f
    private var dragging = false
    private var tracking = false
    private var lockedH = false
    private var lockedV = false
    private var settling = false
    private var settleTarget = 0
    private var settleNotify = false
    private var settleVel = 0f
    private var lastFrame = 0L
    private var downX = 0f
    private var downY = 0f
    private var startPos = 0f
    private var lastX = 0f
    private var lastTime = 0L
    private var lastMoveAt = 0L
    private var vx = 0f
    private var suppressUntil = 0L
    private var velocity: VelocityTracker? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val cellW: Float get() = c.dp(T.size.bar * CELL_FACTOR).toFloat()
    private val runner = object : Runnable {
        override fun run() = step()
    }
    private val zoom = T.scale.bar
    init {
        isClickable = true
    }
    fun setDays(newBars: List<DayBar>, selectedIndex: Int) {
        if (newBars.isEmpty()) {
            bars = emptyList(); invalidate(); return
        }
        val old = bars; val sameMonth = old.isNotEmpty() && old.size == newBars.size &&
            old.first().date.year == newBars.first().date.year &&
            old.first().date.month == newBars.first().date.month; bars = newBars; val target = selectedIndex.coerceIn(0, newBars.size - 1); if (!sameMonth) {
            stopSettle(); dragging = false; tracking = false; lockedH = false; lockedV = false; committed = target; visual = target; pos = target.toFloat(); contentDescription = desc(target); invalidate(); return
        }
        if (target != committed) {
            committed = target; if (!dragging && !settling && !c.reducedMotion()) {
                startSettle(target, notify = false)
            } else if (!dragging && !settling) {
                pos = target.toFloat(); visual = target
            }
        } else if (!dragging && !settling) {
            visual = target; pos = pos.coerceIn(0f, (bars.size - 1).toFloat()); if (abs(pos - target) < 0.001f) pos = target.toFloat()
        }
        contentDescription = desc(target); invalidate()
    }
    private fun desc(i: Int): String {
        val b = bars.getOrNull(i) ?: return "本月柱形图"; return "本月柱形图，${b.date.month}月${b.date.day}日支出${Money.format(b.expenseCents)}"
    }
    private fun stopSettle() {
        if (settling) {
            settling = false; removeCallbacks(runner)
        }
    }
    private fun startSettle(target: Int, notify: Boolean) {
        if (bars.isEmpty()) return; val t = target.coerceIn(0, bars.size - 1); stopSettle(); suppressUntil = SystemClock.uptimeMillis() + CLICK_GUARD_MS; if (c.reducedMotion() || abs(pos - t) < 0.002f) {
            pos = t.toFloat(); settling = false; visual = t; committed = t; contentDescription = desc(t); invalidate(); if (notify) onSelectDate(bars[t].date); return
        }
        settling = true; settleTarget = t; settleNotify = notify; settleVel = 0f; lastFrame = System.nanoTime(); postOnAnimation(runner)
    }
    private fun step() {
        if (!settling) return; val nowNs = System.nanoTime(); val dt = ((nowNs - lastFrame) / 1_000_000_000.0).toFloat().coerceIn(0f, 0.032f); lastFrame = nowNs; val k = T.motion.settle.stiffness; val damp = T.motion.settle.damping; val cCoef = (2f * damp * kotlin.math.sqrt(k)); var remaining = dt; var x = pos; var v = settleVel; while (remaining > 0f) {
            val sub = min(remaining, 1f / 120f); val a = -k * (x - settleTarget) - cCoef * v; v += a * sub; x += v * sub; remaining -= sub
        }
        pos = x; settleVel = v; invalidate(); if (abs(x - settleTarget) < 0.002f && abs(v) < 0.02f) {
            settling = false; pos = settleTarget.toFloat(); visual = settleTarget; committed = settleTarget; contentDescription = desc(settleTarget); invalidate(); if (settleNotify && settleTarget in bars.indices) onSelectDate(bars[settleTarget].date)
        } else {
            postOnAnimation(runner)
        }
    }
    private fun cancelDrag() {
        dragging = false; tracking = false; lockedH = false; lockedV = false; parent?.requestDisallowInterceptTouchEvent(false); velocity?.recycle(); velocity = null; startSettle(committed, notify = false)
    }
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (bars.isEmpty()) return false; val now = SystemClock.uptimeMillis(); when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (now < suppressUntil) return false; stopSettle(); tracking = true; dragging = false; lockedH = false; lockedV = false; downX = event.x; downY = event.y; startPos = pos; lastX = event.x; lastTime = now; lastMoveAt = now; vx = 0f; velocity?.recycle(); velocity = VelocityTracker.obtain().also { it.addMovement(event) }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!tracking && !dragging) return false; velocity?.addMovement(event); val dx = event.x - downX; val dy = event.y - downY; if (!lockedH && !lockedV) {
                    val slop = c.dp(T.gesture.slop).toFloat(); if (abs(dx) > slop || abs(dy) > slop) {
                        if (abs(dy) > abs(dx)) {
                            lockedV = true; tracking = false; dragging = false; parent?.requestDisallowInterceptTouchEvent(false); velocity?.recycle(); velocity = null; startSettle(committed, notify = false); return false
                        } else {
                            lockedH = true; dragging = true; parent?.requestDisallowInterceptTouchEvent(true)
                        }
                    } else return true
                }
                if (lockedV) return false; if (!lockedH) return true; val t = SystemClock.uptimeMillis(); val dt = max(8L, t - lastTime).toFloat(); vx = (event.x - lastX) / dt; lastX = event.x; lastTime = t; lastMoveAt = t; pos = clamp(startPos - dx / cellW * T.motion.drag, 0f, (bars.size - 1).toFloat()); invalidate(); return true
            }
            MotionEvent.ACTION_UP -> {
                if (lockedV) { tracking = false; return false }
                if (lockedH && dragging) {
                    suppressUntil = now + CLICK_GUARD_MS; val t = SystemClock.uptimeMillis(); val fast = abs(vx) > FLING_VX && t - lastMoveAt < FLING_FRESH_MS; var target = pos.roundToInt().coerceIn(0, bars.size - 1); if (fast) target = (target + if (vx < 0) 1 else -1).coerceIn(0, bars.size - 1)
                    dragging = false; tracking = false; lockedH = false; parent?.requestDisallowInterceptTouchEvent(false); velocity?.recycle(); velocity = null; startSettle(target, notify = true); return true
                }
                if (tracking) {
                    tracking = false; velocity?.recycle(); velocity = null
                    val target = (pos + (event.x - width / 2f) / cellW).roundToInt()
                        .coerceIn(0, bars.size - 1); if (target != committed || abs(pos - target) > 0.01f) {
                        startSettle(target, notify = true)
                    } else {
                        performClick()
                    }
                    return true
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                if (lockedH || dragging) cancelDrag() else {
                    tracking = false; lockedV = false; velocity?.recycle(); velocity = null
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }
    override fun performClick(): Boolean {
        super.performClick(); return true
    }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas); if (bars.isEmpty() || width == 0) return; val w = width.toFloat(); val h = height.toFloat()
        val baseline = h - c.dp(T.space.xxl * 2 + T.space.s); val topPad = c.dp(T.space.s).toFloat(); val maxVal = bars.maxOfOrNull { max(it.expenseCents, max(it.incomeCents, it.saveCents)) } ?: 0L
        val cellW = cellW; val barW = c.dp(T.size.bar).toFloat(); val gap = c.dp(T.space.xs).toFloat(); val maxH = ((baseline - topPad) / zoom).coerceAtLeast(1f); val dotR = max(1f, c.dp(T.size.meter) / 2f); val active = !dragging && !settling; for (i in bars.indices) {
            val cx = w / 2f + (i - pos) * cellW; if (cx < -cellW || cx > w + cellW) continue; val day = bars[i]
            val selected = active && i == visual; val sc = if (selected) zoom else 1f
            val bw = barW * sc; val g = gap * sc; val totalW = bw * 3 + g * 2; val x0 = cx - totalW / 2f; val vals = longArrayOf(day.expenseCents, day.incomeCents, day.saveCents); val colors = intArrayOf(
                c.color(T.color.expense), c.color(T.color.income), c.color(T.color.save)
            ); for (b in 0..2) {
                val v = vals[b]
                val bx = x0 + b * (bw + g); paint.color = colors[b]
                if (v <= 0 || maxVal <= 0) {
                    canvas.drawCircle(bx + bw / 2f, baseline - dotR, dotR, paint)
                } else {
                    val bh = max(c.dp(T.size.meter).toFloat(), (v.toFloat() / maxVal) * maxH * sc); val r = min(bw / 2f, c.dp(T.radius.chip).toFloat()); canvas.drawRoundRect(RectF(bx, baseline - bh, bx + bw, baseline), r, r, paint)
                }
            }
            textPaint.color = c.color(T.color.ink3); textPaint.textSize = c.sp(T.font.micro.sizeSp); textPaint.textAlign = Paint.Align.CENTER; textPaint.typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL); canvas.drawText(day.date.day.toString(), cx, baseline + c.dp(T.font.micro.sizeSp * 1.6f), textPaint); if (selected) {
                textPaint.color = c.color(T.color.ink); textPaint.textSize = c.sp(T.font.caption.sizeSp); val row1 = baseline + c.dp(T.font.micro.sizeSp * 1.6f) + c.dp(T.font.caption.sizeSp * 1.6f); canvas.drawText(LedgerDates.dayMonthLabel(day.date), cx, row1, textPaint); textPaint.color = c.color(T.color.expense); textPaint.typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL); canvas.drawText(Money.format(day.expenseCents), cx, row1 + c.dp(T.font.caption.sizeSp * 1.6f), textPaint)
            }
        }
    }
    companion object {
        private const val FLING_VX = 0.45f      // px/ms
        private const val FLING_FRESH_MS = 100L
        private const val CLICK_GUARD_MS = 60L
        private const val CELL_FACTOR = 4.6f
    }
}
private fun Context.sp(spValue: Float): Float =
    TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, spValue, resources.displayMetrics)
private class CategoryBarView(context: Context) : View(context) {
    private var slices: List<CategorySlice> = emptyList()
    private val c: Context get() = context
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val palette = intArrayOf(
        T.color.expense, T.color.save, T.color.accent, T.color.income, T.color.warn, T.color.ink3
    ); private val lineH = c.dp(T.font.micro.sizeSp * 1.5f)
    private val rowH = c.dp(T.space.l + T.space.xs)
    private val barH = c.dp(T.size.categoryBar)
    fun setSlices(list: List<CategorySlice>) {
        slices = list; contentDescription = if (list.isEmpty()) "" else list.joinToString("，") { "${it.name} ${it.pct}%" }
        requestLayout(); invalidate()
    }
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec); val rows = max(1, legendRows(w).coerceAtMost(2)); val desired = barH + c.dp(T.space.s) + rows * rowH; setMeasuredDimension(w, resolveSize(desired, heightMeasureSpec))
    }
    private fun itemWidth(s: CategorySlice): Float {
        textPaint.textSize = c.sp(T.font.micro.sizeSp); return c.dp(T.space.xs) + c.dp(T.space.xs) + textPaint.measureText(s.name + " " + s.pct + "%") + c.dp(T.space.m)
    }
    private fun legendRows(w: Int): Int {
        if (slices.isEmpty()) return 0; var rows = 1; var x = 0f; for (s in slices) {
            val iw = itemWidth(s); if (x > 0f && x + iw > w) {
                rows++; x = 0f
            }
            x += iw
        }
        return rows
    }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas); if (slices.isEmpty()) return; val total = slices.sumOf { it.amountCents }
        if (total <= 0) return; val w = width.toFloat(); val r = barH / 2f; val path = Path().apply { addRoundRect(RectF(0f, 0f, w, barH.toFloat()), r, r, Path.Direction.CW) }
        canvas.save(); canvas.clipPath(path); var x = 0f; for (s in slices) {
            val sw = w * (s.amountCents.toFloat() / total); paint.color = c.color(palette[s.slot.coerceIn(0, palette.size - 1)]); canvas.drawRect(x, 0f, x + sw + 0.5f, barH.toFloat(), paint); x += sw
        }
        canvas.restore()
        val y0 = barH.toFloat() + c.dp(T.space.s); textPaint.textSize = c.sp(T.font.micro.sizeSp); textPaint.typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL); var row = 0; var cursor = 0f; for (s in slices) {
            val iw = itemWidth(s); if (cursor > 0f && cursor + iw > w) {
                row = min(row + 1, 1); cursor = 0f
            }
            val baseline = y0 + row * rowH + c.dp(T.font.micro.sizeSp * 1.25f); paint.color = c.color(palette[s.slot.coerceIn(0, palette.size - 1)]); val cy = baseline - c.dp(T.font.micro.sizeSp * 0.35f); canvas.drawCircle(cursor + c.dp(T.space.xs) / 2f, cy, c.dp(T.space.xs) / 2f, paint); textPaint.color = c.color(T.color.ink2); canvas.drawText(s.name + " " + s.pct + "%", cursor + c.dp(T.space.xs) + c.dp(T.space.xs), baseline, textPaint); cursor += iw
        }
    }
}
