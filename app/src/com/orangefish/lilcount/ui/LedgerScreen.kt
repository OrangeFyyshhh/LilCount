package com.orangefish.lilcount.ui; import android.app.DatePickerDialog; import android.content.Context; import android.graphics.Canvas
import android.graphics.DashPathEffect; import android.graphics.Paint; import android.graphics.Path; import android.graphics.Typeface
import android.graphics.drawable.StateListDrawable; import android.os.Handler; import android.os.Looper; import android.text.Editable
import android.text.InputFilter; import android.text.Spannable; import android.text.SpannableStringBuilder; import android.text.TextUtils
import android.text.TextWatcher; import android.text.style.AbsoluteSizeSpan; import android.text.style.ForegroundColorSpan
import android.text.style.TypefaceSpan; import android.util.TypedValue; import android.view.Gravity; import android.view.MotionEvent
import android.view.View; import android.view.ViewGroup; import android.view.inputmethod.InputMethodManager; import android.widget.EditText
import android.widget.FrameLayout; import android.widget.GridLayout; import android.widget.HorizontalScrollView; import android.widget.ImageView
import android.widget.LinearLayout; import android.widget.ScrollView; import android.widget.TextView; import com.orangefish.lilcount.DataStore
import com.orangefish.lilcount.R; import org.json.JSONObject; import java.util.Calendar; import java.util.Locale; import java.util.Random
import kotlin.math.max; import kotlin.math.min; private fun mono(weight: Int): Typeface =
    if (android.os.Build.VERSION.SDK_INT >= 28) Typeface.create(Typeface.create(T.font.family, Typeface.NORMAL), weight, false)
    else Typeface.create(T.font.family, if (weight >= 600) Typeface.BOLD else Typeface.NORMAL)
/**; * 原生账本页：ASCII 双主题视觉（spec-s3-ledger-parity 结构/状态/手势不变）。 */
class LedgerScreen(context: Context, private val store: DataStore) : FrameLayout(context) {
    private val state = LedgerUiState()
    private val main = Handler(Looper.getMainLooper())
    private val c: Context get() = context
    private fun tc(res: Int): Int = c.color(res)
    private val rnd = Random()
    private lateinit var pageScroll: ScrollView
    private lateinit var pageBody: LinearLayout
    private lateinit var fullState: StateView
    private lateinit var errorLine: TextView
    private lateinit var heroTop: LinearLayout
    private lateinit var daySeg: SegItem
    private lateinit var monthSeg: SegItem
    private lateinit var monthNav: LinearLayout
    private lateinit var mPrev: ImageView
    private lateinit var mPick: TextView
    private lateinit var mNext: ImageView
    private lateinit var heroDate: TextView
    private lateinit var backToday: TextView
    private lateinit var heroLabel: TextView
    private lateinit var heroBig: TextView
    private lateinit var deltaLine: TextView
    private lateinit var hsIncome: TextView
    private lateinit var hsSave: TextView
    private lateinit var hsNet: TextView
    private lateinit var netHint: TextView
    private lateinit var wkPrev: ImageView
    private lateinit var wkNext: ImageView
    private lateinit var wkRange: TextView
    private lateinit var chart: WeekChartView
    private lateinit var weekNote: TextView
    private lateinit var catTitle: TextView
    private lateinit var catBlock: LinearLayout
    private lateinit var listCount: TextView
    private lateinit var recentBox: LinearLayout
    private lateinit var ledgerHint: TextView
    private var activeSheet: LedgerSheet? = null
    private var sheetKind = 0
    private var overlayReg: BackDispatcher.Registration? = null
    private var editorRefresh: (() -> Unit)? = null
    private var amountInput: EditText? = null
    private var focusRunnable: Runnable? = null
    private var pendingDelete: LedgerRecord? = null
    private var confirmError: String? = null
    private var stateViewKey: String? = null
    private var loadGen = 0
    private var safeTop = 0
    private var safeBottom = 0
    private data class SegItem(val root: SegRoot, val label: TextView)
    private inner class SegRoot(ctx: Context) : LinearLayout(ctx) { var lineOn = false
            set(v) { field = v; invalidate() }
        private val linePaint = Paint()
        init { orientation = VERTICAL; isClickable = true }
        override fun dispatchDraw(canvas: Canvas) { super.dispatchDraw(canvas)
            if (!lineOn || width <= 0) return
            linePaint.color = c.color(T.color.accent); val r = c.dp(T.radius.xs).toFloat()
            canvas.drawRoundRect(0f, height - r, width.toFloat(), height.toFloat(), r, r, linePaint)
        }
    }
    private data class LoadData(val records: List<LedgerRecord>, val prefs: String?)
    init { setBackgroundColor(tc(T.color.bg))
        buildPage(); addView(pageScroll, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        fullState = StateView(c).apply { visibility = View.GONE }
        addView(fullState, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        setOnApplyWindowInsetsListener { _, insets -> safeTop = insets.topPx(); safeBottom = insets.bottomPx(); applyMetrics(); insets
        }
        addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> applyMetrics() }
        post { if (store.isReady) reload() else {
                state.beginLoad(); renderPage()
            }
        }
    }
    /* ---------------- 公开接缝（MainActivity / SettingsPage 只调这些） ---------------- */
    fun reload() { if (!store.isReady) {
            state.beginLoad(); renderPage(); return
        }
        state.beginLoad(); renderPage(); val gen = ++loadGen
        Thread({ val res = runCatching { readSnapshot() }
            post { if (gen != loadGen) return@post
                if (res.isSuccess) { val data = res.getOrThrow()
                    state.loaded(data.records); LedgerFx.updatePrefs(data.prefs); renderPage()
                } else { state.loadFailed("本地数据暂时打不开"); renderPage()
                }
            }
        }, "lilcount-ledger-load").apply { isDaemon = true }.start()
    }
    fun openNewEntry() { if (state.editor != null) return
        state.openNewEditor(); state.editCat(Categories.defaultCat(LedgerKind.EXPENSE)); showEditorSheet()
    }
    fun onResumeRefresh() { if (!store.isReady) return
        state.catchUpToToday(); reload()
    }
    private fun readSnapshot(): LoadData { if (!store.isReady) throw IllegalStateException("数据层未就绪")
        val snap = JSONObject(store.snapshot()); val prefs = snap.optJSONObject("prefs")?.toString()
        val arr = snap.optJSONArray("ledger") ?: return LoadData(emptyList(), prefs); val out = ArrayList<LedgerRecord>(arr.length())
        for (i in 0 until arr.length()) { val o = arr.optJSONObject(i) ?: continue
            val idRaw = o.optString("id", ""); val id = if (idRaw.isEmpty()) "invalid-$i" else idRaw
            val ts = if (o.has("ts") && !o.isNull("ts")) o.optLong("ts", 0L) else 0L; val amtRaw = o.opt("amount")
            val hasAmt = amtRaw is Number && amtRaw.toDouble().isFinite() && amtRaw.toDouble() >= 0.0
            val cents = if (hasAmt) Math.round(amtRaw.toDouble() * 100.0) else 0L; val kind = LedgerKind.parse(o.optString("kind", ""))
            val cat = o.optString("cat", ""); val note = o.optString("note", ""); val valid = idRaw.isNotEmpty() && hasAmt && kind != null && ts > 0L
            out.add(LedgerRecord(id, ts, cents, kind, cat, note, valid))
        }
        return LoadData(out, prefs)
    }
    private fun writeOp(op: JSONObject): Boolean { if (!store.isReady) return false
        return try { store.dataApply(op.toString()) == "ok"
        } catch (_: Throwable) { false
        }
    }
    /* ---------------- 页面骨架 ---------------- */
    private fun dp(v: Float): Int = c.dp(v)
    private fun spToPx(v: Float): Float = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, resources.displayMetrics)
    private fun applyMetrics() { val side = dp(20f)
        pageBody.setPadding(side, 0, side, safeBottom + dp(24f))
        heroTop.setPadding(0, safeTop + dp(T.space.s), 0, 0); heroTop.minimumHeight = safeTop + dp(T.space.s + T.size.touch)
        fullState.setPadding(dp(T.space.l), safeTop + dp(T.space.l), dp(T.space.l), safeBottom + dp(T.space.xxl))
    }
    private fun tv( text: CharSequence, sizeSp: Float, color: Int,
        medium: Boolean = false, bold: Boolean = false, spacingEm: Float? = null, tnum: Boolean = false, gravity: Int = Gravity.START
    ): TextView = TextView(c).apply { this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp); setTextColor(color)
        typeface = mono(if (bold) 700 else if (medium) 500 else 400)
        includeFontPadding = false
        if (spacingEm != null) letterSpacing = spacingEm
        if (tnum) fontFeatureSettings = "tnum"
        this.gravity = gravity
    }
    private fun line(color: Int, height: Int = c.hairline()): View = View(c).apply { setBackgroundColor(color); layoutParams = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, height) }
    private fun pressBg(normal: Int, pressed: Int, strokePx: Int = 0, strokeColor: Int = 0, radiusPx: Float = 0f): StateListDrawable =
        StateListDrawable().apply { addState(intArrayOf(android.R.attr.state_pressed), rounded(pressed, radiusPx, false, strokePx, strokeColor))
            addState(intArrayOf(), rounded(normal, radiusPx, false, strokePx, strokeColor))
        }
    private fun arrowIcon(res: Int, desc: String, wDp: Float, hDp: Float, padDp: Float): ImageView =
        ImageView(c).apply { setImageResource(res)
            scaleType = ImageView.ScaleType.FIT_CENTER; setColorFilter(tc(T.color.ink2)); setPadding(dp(padDp), dp(padDp), dp(padDp), dp(padDp))
            contentDescription = desc; isClickable = true; layoutParams = LinearLayout.LayoutParams(dp(wDp), dp(hDp))
        }
    private fun makeSegItem(text: String, sizeSp: Float): SegItem { val root = SegRoot(c).apply { contentDescription = text }
        val label = tv(text, sizeSp, tc(T.color.ink3)).apply { setPadding(0, 0, 0, dp(7f) + c.hairline()) }
        root.addView(label)
        return SegItem(root, label)
    }
    private fun styleSeg(item: SegItem, on: Boolean) { item.label.setTextColor(if (on) tc(T.color.accent) else tc(T.color.ink3))
        item.label.typeface = mono(if (on) 500 else 400)
        item.root.lineOn = on
    }
    private fun buildPage() { val bg = tc(T.color.bg)
        pageScroll = ScrollView(c).apply { isFillViewport = false
            overScrollMode = View.OVER_SCROLL_NEVER; isVerticalScrollBarEnabled = false; setBackgroundColor(bg)
        }
        pageBody = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; clipChildren = false }
        pageScroll.addView(pageBody, ViewGroup.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        errorLine = tv("", T.font.caption.sizeSp, tc(T.color.danger)).apply { visibility = View.GONE
            isClickable = true; contentDescription = "重试"
            setOnClickListener { reload() }
            setPadding(0, 0, 0, dp(8f))
        }
        pageBody.addView(errorLine, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        heroTop = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL; minimumHeight = c.dp(T.space.s + T.size.touch); setClipToPadding(false)
        }
        daySeg = makeSegItem("今日", T.font.caption.sizeSp); monthSeg = makeSegItem("本月", T.font.caption.sizeSp)
        daySeg.root.setOnClickListener { if (state.clickToday()) { hap(6); LedgerFx.key(); renderPage() }
        }
        monthSeg.root.setOnClickListener { if (state.clickMonthSegment()) { hap(6); LedgerFx.key(); renderPage() }
        }
        val segBox = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        segBox.addView(daySeg.root, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(18f) })
        segBox.addView(monthSeg.root, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        heroTop.addView(segBox, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        monthNav = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL or Gravity.END
        }
        mPrev = arrowIcon(R.drawable.ic_left, "上个月", 24f, 24f, 4f).apply { setOnClickListener {
            if (state.prevMonth()) { hap(6); LedgerFx.key(); renderPage() }
        } }
        mPick = tv("", T.font.body.sizeSp, tc(T.color.ink2), spacingEm = 0.04f, gravity = Gravity.CENTER).apply {
            minWidth = dp(52f); minimumWidth = dp(52f); setPadding(dp(2f), dp(4f), dp(2f), dp(4f)); isClickable = true; contentDescription = "选择月份"
            setOnClickListener { hap(6); LedgerFx.key(); showMonthSheet() }
        }
        mNext = arrowIcon(R.drawable.ic_right, "下个月", 24f, 24f, 4f).apply { setOnClickListener {
            if (state.nextMonth()) { hap(6); LedgerFx.key(); renderPage() }
        } }
        monthNav.addView(mPrev); monthNav.addView(mPick); monthNav.addView(mNext)
        heroTop.addView(monthNav, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        heroDate = tv("", T.font.micro.sizeSp, tc(T.color.ink3), spacingEm = T.track.label, gravity = Gravity.END).apply { maxLines = 1 }
        heroTop.addView(heroDate, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(10f) })
        backToday = tv("${T.deco.chipL} 回到今天 ${T.deco.chipR}", T.font.micro.sizeSp, tc(T.color.accent), gravity = Gravity.CENTER).apply { minimumHeight = dp(22f)
            setPadding(dp(8f), 0, dp(8f), 0); setBackground(rounded(0x00000000, c.dp(T.radius.chip).toFloat(), false, c.hairline(), tc(T.color.line))); isClickable = true; contentDescription = "回到今天"
            setOnClickListener { hap(8); LedgerFx.key(); state.clickToday(); renderPage() }
        }
        heroTop.addView(backToday, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, dp(22f)).apply { marginStart = dp(10f) })
        pageBody.addView(heroTop, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        val summaryPanel = panel()
        heroLabel = tv("", T.font.tiny.sizeSp, tc(T.color.accent), spacingEm = T.track.section).apply { maxLines = 1 }
        summaryPanel.addView(heroLabel, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        heroBig = tv("¥0.00", T.font.display.sizeSp, tc(T.color.accent), bold = true, tnum = true).apply { includeFontPadding = false
            letterSpacing = -0.02f; maxLines = 1; setPadding(0, 0, 0, 0); setShadowLayer(c.dp(T.space.s).toFloat(), 0f, 0f, tc(T.color.glow))
        }
        summaryPanel.addView(heroBig, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4f) })
        deltaLine = tv("", T.font.micro.sizeSp, tc(T.color.ink3), spacingEm = 0.04f).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        summaryPanel.addView(deltaLine, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8f) })
        val strip = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        strip.addView(line(tc(T.color.sep)), LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, c.hairline()))
        val stripRow = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL }
        val incomeCell = makeStripCell("收入", 0); val saveCell = makeStripCell("存钱", 1); val netCell = makeStripCell("结余", 2)
        hsIncome = incomeCell.second; hsSave = saveCell.second; hsNet = netCell.second
        stripRow.addView(incomeCell.first, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        stripRow.addView(saveCell.first, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        stripRow.addView(netCell.first, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)); strip.addView(stripRow)
        strip.addView(line(tc(T.color.sep)), LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, c.hairline()))
        summaryPanel.addView(strip, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12f) })
        netHint = tv("", T.font.tiny.sizeSp, tc(T.color.ink3)).apply { setLineSpacing(0f, 1.5f) }
        summaryPanel.addView(netHint, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(5f) })
        pageBody.addView(summaryPanel, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6f) })
        val wkNav = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        wkPrev = arrowIcon(R.drawable.ic_left, "往前 5 天", 24f, 22f, 4f).apply { setOnClickListener {
                val target = LedgerDates.addDays(state.selectedDate, -5); hap(5); LedgerFx.key()
                if (state.selectDay(target)) renderPage()
            }
        }
        wkRange = tv("", T.font.micro.sizeSp, tc(T.color.ink3), spacingEm = T.track.label, tnum = true, gravity = Gravity.CENTER)
        wkNext = arrowIcon(R.drawable.ic_right, "往后 5 天", 24f, 22f, 4f).apply { setOnClickListener {
                val today = state.nowDate(); var target = LedgerDates.addDays(state.selectedDate, 5)
                if (target > today) target = today
                if (target == state.selectedDate) return@setOnClickListener
                hap(5); LedgerFx.key()
                if (state.selectDay(target)) renderPage()
            }
        }
        wkNav.addView(wkPrev); wkNav.addView(wkRange, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)); wkNav.addView(wkNext)
        val weekPanel = panel()
        weekPanel.addView(wkNav, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        chart = WeekChartView(c).apply { onSelectDate = { date ->
                hap(5); LedgerFx.key()
                if (state.selectDay(date)) renderPage()
            }
        }
        weekPanel.addView(chart, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(104f)).apply { topMargin = dp(4f) })
        pageBody.addView(weekPanel, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12f) })
        weekNote = tv("", T.font.micro.sizeSp, tc(T.color.ink3)).apply { visibility = View.GONE }
        pageBody.addView(weekNote, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(5f) })
        val legend = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL }
        addLegendItem(legend, tc(T.color.expense), "支出"); addLegendItem(legend, tc(T.color.income), "收入"); addLegendItem(legend, tc(T.color.save), "存钱")
        pageBody.addView(legend, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6f) })
        val actionWrap = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        actionWrap.addView(line(tc(T.color.sep)), LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, c.hairline()))
        val actionRow = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(10f), 0, dp(10f)); setBackground(pressBg(0x00000000, tc(T.color.surface3))); isClickable = true
            contentDescription = "记一笔"
            setOnClickListener { openNewEntry() }
        }
        val plus = ImageView(c).apply { setImageResource(R.drawable.ic_plus)
            scaleType = ImageView.ScaleType.FIT_CENTER; setColorFilter(tc(T.color.ink)); contentDescription = null
        }
        actionRow.addView(plus, LinearLayout.LayoutParams(dp(16f), dp(16f)).apply { marginEnd = dp(10f) })
        actionRow.addView(tv("记一笔", T.font.body.sizeSp, tc(T.color.ink))); actionRow.addView(View(c), LinearLayout.LayoutParams(0, 1, 1f))
        actionRow.addView(tv(T.deco.chevron, T.font.body.sizeSp, tc(T.color.ink3), gravity = Gravity.CENTER))
        actionWrap.addView(actionRow, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        actionWrap.addView(line(tc(T.color.sep)), LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, c.hairline()))
        pageBody.addView(actionWrap, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12f) })
        catTitle = tv("", T.font.tiny.sizeSp, tc(T.color.accent), spacingEm = T.track.section)
        pageBody.addView(catTitle, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(12f); bottomMargin = dp(4f)
        })
        catBlock = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        pageBody.addView(catBlock, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        val listhead = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        listhead.addView(tv("${T.deco.comment}最近", T.font.micro.sizeSp, tc(T.color.ink3)), LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        listCount = tv("", T.font.micro.sizeSp, tc(T.color.ink3), gravity = Gravity.END); listhead.addView(listCount)
        pageBody.addView(listhead, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(16f); bottomMargin = dp(4f)
        })
        recentBox = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        pageBody.addView(recentBox, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        ledgerHint = tv("数据只在本机，不会上传。", T.font.micro.sizeSp, tc(T.color.ink3), spacingEm = 0.02f).apply { setLineSpacing(0f, 1.6f); visibility = View.GONE
        }
        pageBody.addView(ledgerHint, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10f) })
    }
    private fun panel(): LinearLayout = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL; clipChildren = false
        background = rounded(tc(T.color.surface), dp(T.radius.card).toFloat(), false, c.hairline(), tc(T.color.sep))
        val pad = dp(T.space.m); setPadding(pad, pad, pad, pad)
    }
    private fun makeStripCell(label: String, index: Int): Pair<LinearLayout, TextView> {
        val cell = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        if (index > 0) { val sep = View(c).apply { setBackgroundColor(tc(T.color.sep)) }
            cell.addView(sep, LinearLayout.LayoutParams(c.hairline(), dp(46f)))
        }
        val col = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL
            setPadding(if (index > 0) dp(14f) else 0, dp(7f), 0, dp(6f))
        }
        col.addView(tv(label, T.font.tiny.sizeSp, tc(T.color.ink3), spacingEm = T.track.label)); val value = tv("¥0.00", T.font.num.sizeSp, tc(T.color.ink), bold = true, tnum = true)
        col.addView(value, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4f) })
        cell.addView(col, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        return cell to value
    }
    private fun addLegendItem(row: LinearLayout, color: Int, text: String) { val item = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val bar = View(c).apply { setBackgroundColor(color) }
        item.addView(bar, LinearLayout.LayoutParams(dp(16f), c.hairline()).apply { marginEnd = dp(6f) })
        item.addView(tv(text, T.font.micro.sizeSp, tc(T.color.ink3)))
        row.addView(item, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(16f) })
    }
    private fun catIcon(key: String): Int = when (key) { "food" -> R.drawable.ic_cat_food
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
    private fun hap(level: Int) = LedgerFx.haptic(this, level)
    /* ---------------- 渲染（0.40 renderLedger / renderWeek / renderLedgerBody） ---------------- */
    private fun renderPage() { val fullLoading = state.loading && !state.hasLoaded
        val fullError = !state.loading && state.loadError != null && !state.hasLoaded
        if (fullLoading || fullError) { pageScroll.visibility = View.GONE
            fullState.visibility = View.VISIBLE
            if (fullLoading) { if (stateViewKey != "loading") {
                    stateViewKey = "loading"; fullState.showLoading()
                }
            } else { val key = "error:" + (state.loadError ?: "")
                if (stateViewKey != key) { stateViewKey = key
                    fullState.showError(state.loadError ?: "读取失败") { reload() }
                }
            }
            return
        }
        stateViewKey = null; fullState.visibility = View.GONE; pageScroll.visibility = View.VISIBLE; renderHero(); renderWeek(); renderCat()
        renderRecent()
    }
    private fun renderHero() { val now = state.nowDate()
        val dayOn = state.mode == LedgerMode.DAY; errorLine.visibility = if (state.loadError != null) View.VISIBLE else View.GONE
        errorLine.text = state.loadError ?: ""; styleSeg(daySeg, dayOn); styleSeg(monthSeg, !dayOn)
        monthNav.visibility = if (dayOn) View.GONE else View.VISIBLE; heroDate.visibility = if (dayOn) View.VISIBLE else View.GONE
        if (dayOn) { heroDate.text = state.heroDateText()
            heroDate.gravity = if (state.selectedDate != now) Gravity.CENTER else Gravity.END; heroDate.requestLayout()
        }
        mPick.text = state.monthPickText(); mNext.isEnabled = !state.visibleIsCurrentMonth(); mNext.alpha = if (mNext.isEnabled) 1f else 0.25f
        backToday.visibility = if (dayOn && state.selectedDate != now) View.VISIBLE else View.GONE; val s = state.summary(); heroLabel.text = T.deco.tag + s.label; renderHeroAmount(s.totalCents)
        renderDelta(state.segDelta()); applyStripValue(hsIncome, s.incomeText, tc(T.color.income)); applyStripValue(hsSave, s.saveText, tc(T.color.save))
        applyStripValue(hsNet, s.netText, if (s.netNegative) tc(T.color.danger) else tc(T.color.ink)); netHint.text = s.hint; wkRange.text = state.weekRangeText()
        wkNext.isEnabled = state.selectedDate != now; wkNext.alpha = if (wkNext.isEnabled) 1f else 0.25f; renderRecentHint()
    }
    private fun renderHeroAmount(totalCents: Long) { val money = Money.format(totalCents)
        val long = Math.abs(totalCents) >= 100_000_000L; val baseSp = if (long) T.font.amountLong.sizeSp else T.font.display.sizeSp; val decSp = baseSp * 0.63f
        heroBig.setTextSize(TypedValue.COMPLEX_UNIT_SP, baseSp); val sb = SpannableStringBuilder(money); val yi = money.indexOf('¥')
        if (yi >= 0) { sb.setSpan(AbsoluteSizeSpan(spToPx(T.font.body.sizeSp).toInt()), yi, yi + 1, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            sb.setSpan(ForegroundColorSpan(tc(T.color.ink3)), yi, yi + 1, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            sb.setSpan(TypefaceSpan(T.font.family), yi, yi + 1, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        val dot = money.indexOf('.')
        if (dot >= 0) { sb.setSpan(AbsoluteSizeSpan(spToPx(decSp).toInt()), dot, money.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            sb.setSpan(ForegroundColorSpan(tc(T.color.ink2)), dot, money.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        heroBig.text = sb
    }
    private fun renderDelta(d: DeltaText) { val sb = SpannableStringBuilder(d.text)
        val bold = d.boldPart
        if (!bold.isNullOrEmpty()) { val idx = d.text.lastIndexOf(bold)
            if (idx >= 0) { sb.setSpan(ForegroundColorSpan(tc(T.color.ink2)), idx, idx + bold.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                sb.setSpan(TypefaceSpan(T.font.family), idx, idx + bold.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        deltaLine.text = sb
    }
    private fun applyStripValue(view: TextView, text: String, color: Int) { view.text = text
        view.setTextColor(color); val long = text.length > 10; view.setTextSize(TypedValue.COMPLEX_UNIT_SP, if (long) T.font.micro.sizeSp else T.font.num.sizeSp)
        view.letterSpacing = if (long) -0.03f else -0.01f
    }
    private fun renderWeek() { val cells = state.weekCells()
        val cap = state.weekCap(); chart.setData(cells, cap, state.nowDate())
        val maxCents = cells.maxOfOrNull { maxOf(it.expenseCents, it.incomeCents, it.saveCents) } ?: 0L
        val note = if (state.weekOver()) state.weekNote(maxCents) else ""; weekNote.text = note
        weekNote.visibility = if (note.isEmpty()) View.GONE else View.VISIBLE
    }
    private fun renderCat() { catBlock.removeAllViews()
        val rows = state.categoryRows()
        if (rows.isEmpty()) { catTitle.visibility = View.GONE
            catBlock.visibility = View.GONE
            return
        }
        catTitle.visibility = View.VISIBLE; catBlock.visibility = View.VISIBLE; catTitle.text = T.deco.tag + state.catTitleText()
        val mix = MixBarView(c).apply { setData(rows) }
        catBlock.addView(mix, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(5f)).apply {
            topMargin = dp(2f); bottomMargin = dp(8f)
        })
        val maxV = rows.first().amountCents
        for (row in rows) { val color = tc(catSlotColorRes(row.slot))
            val lineRow = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(5f), 0, dp(5f))
            }
            val nm = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            val dot = View(c).apply { setBackgroundColor(color) }
            nm.addView(dot, LinearLayout.LayoutParams(dp(6f), dp(6f)).apply { marginEnd = dp(6f) })
            val nameTv = tv(row.name, T.font.caption.sizeSp, tc(T.color.ink2)).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            }
            nm.addView(nameTv, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            lineRow.addView(nm, LinearLayout.LayoutParams(dp(54f), LayoutParams.WRAP_CONTENT))
            val barTv = TextView(c).apply { applyFont(T.font.micro); maxLines = 1
                text = asciiProgress(if (maxV > 0) row.amountCents.toFloat() / maxV else 0f, color)
            }
            lineRow.addView(barTv, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(12f); marginEnd = dp(12f) })
            val amtTv = tv(Money.format(row.amountCents), T.font.body.sizeSp, tc(T.color.ink), tnum = true, gravity = Gravity.END).apply {
                maxLines = 1; minimumWidth = dp(62f)
            }
            lineRow.addView(amtTv, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
            val pc = tv("${row.pct}%", T.font.micro.sizeSp, tc(T.color.ink3), tnum = true, gravity = Gravity.END)
            lineRow.addView(pc, LinearLayout.LayoutParams(dp(32f), LayoutParams.WRAP_CONTENT).apply { marginStart = dp(12f) })
            catBlock.addView(lineRow, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            catBlock.addView(line(tc(T.color.sep)), LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, c.hairline()))
        }
    }
    private fun asciiProgress(frac: Float, color: Int): CharSequence {
        val bar = asciiBar(frac)
        val full = bar.indexOf(T.deco.barEmpty).let { if (it < 0) bar.length else it }
        val sb = SpannableStringBuilder(bar)
        sb.setSpan(ForegroundColorSpan(color), 0, full, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        sb.setSpan(ForegroundColorSpan(tc(T.color.surface3)), full, bar.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        return sb
    }
    private fun catChip(name: String): TextView =
        tv("${T.deco.chipL}$name${T.deco.chipR}", T.font.tiny.sizeSp, tc(T.color.accent)).apply {
            setPadding(dp(T.space.xs), dp(2f), dp(T.space.xs), dp(2f))
            setBackground(rounded(0x00000000, c.dp(T.radius.chip).toFloat(), false, c.hairline(), tc(T.color.line2)))
        }
    private fun renderRecentHint() { ledgerHint.visibility = if (state.hasAnyRecords()) View.GONE else View.VISIBLE
    }
    private fun renderRecent() { val shown = state.shownRecords()
        listCount.text = (if (state.mode == LedgerMode.DAY) "今日 " else "本月 ") + shown.size + " 笔"; recentBox.removeAllViews()
        if (shown.isEmpty()) { val empty = tv("还没有记录", T.font.caption.sizeSp, tc(T.color.ink3), spacingEm = 0.02f).apply { setPadding(0, dp(10f), 0, dp(10f)) }
            recentBox.addView(empty, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            return
        }
        val sliced = shown.take(40); var i = 0
        while (i < sliced.size) { val date = LedgerDates.dateOf(sliced[i].ts)
            val header = tv(state.dayGroupLabel(date), T.font.micro.sizeSp, tc(T.color.ink3), spacingEm = T.track.label)
            recentBox.addView(header, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(16f); bottomMargin = dp(8f); leftMargin = dp(6f); rightMargin = dp(6f)
            })
            recentBox.addView(line(tc(T.color.sep)), LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, c.hairline()))
            var first = true
            while (i < sliced.size && LedgerDates.dateOf(sliced[i].ts) == date) { val rec = sliced[i]
                if (!first) recentBox.addView(line(tc(T.color.sep)), LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, c.hairline()))
                recentBox.addView(buildRecordRow(rec), LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)); first = false; i++
            }
        }
    }
    private fun buildRecordRow(rec: LedgerRecord): View { val row = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(11f), 0, dp(11f))
            setBackground(pressBg(0x00000000, tc(T.color.surface3))); isClickable = true; contentDescription = if (rec.valid) "打开记录详情" else "数据异常"
            setOnClickListener { hap(6)
                if (rec.valid) showDetailSheetContent(rec) else { state.openEditor(rec); normalizeEditorCat(); showEditorSheet()
                }
            }
        }
        val cal = Calendar.getInstance().apply { timeInMillis = rec.ts }
        val timeTv = tv( String.format(Locale.US, "%02d:%02d", cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE)),
            T.font.micro.sizeSp, tc(T.color.ink3), tnum = true
        )
        row.addView(timeTv, LinearLayout.LayoutParams(dp(38f), LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(12f) })
        val what = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        if (!rec.valid) { what.addView(tv("数据异常", T.font.body.sizeSp, tc(T.color.danger)).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
        } else { val kind = rec.kind ?: LedgerKind.EXPENSE
            val catName = Categories.nameOf(rec.cat)
            val kindTag = when (kind) { LedgerKind.SAVE -> "${T.deco.dot} 存入"; LedgerKind.INCOME -> "${T.deco.dot} 收入"; else -> ""
            }
            if (rec.note.isNotEmpty()) { val noteTv = tv(rec.note, T.font.body.sizeSp, tc(T.color.ink)).apply {
                    maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                }
                what.addView(noteTv, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
                val small = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
                small.addView(catChip(catName))
                if (kindTag.isNotEmpty()) small.addView(tv(kindTag, T.font.micro.sizeSp, tc(T.color.ink3)).apply { maxLines = 1 }, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginStart = dp(T.space.xs) })
                what.addView(small, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(3f) })
            } else { val nameRow = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
                nameRow.addView(catChip(catName))
                if (kindTag.isNotEmpty()) nameRow.addView(tv(kindTag, T.font.micro.sizeSp, tc(T.color.ink3)).apply { maxLines = 1 }, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginStart = dp(T.space.xs) })
                what.addView(nameRow, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            }
        }
        row.addView(what, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)); val valueText: String; val valueColor: Int
        if (!rec.valid) { valueText = "--"; valueColor = tc(T.color.ink3)
        } else { val kind = rec.kind ?: LedgerKind.EXPENSE
            valueText = (if (kind == LedgerKind.SAVE || kind == LedgerKind.INCOME) "+" else "") + Money.format(rec.amountCents)
            valueColor = when (kind) { LedgerKind.SAVE -> tc(T.color.save); LedgerKind.INCOME -> tc(T.color.income); else -> tc(T.color.expense)
            }
        }
        val valTv = tv(valueText, T.font.body.sizeSp, valueColor, tnum = true, gravity = Gravity.END).apply { maxLines = 1 }
        row.addView(valTv, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginStart = dp(12f) })
        return row
    }
    /* ---------------- 弹层（LedgerSheet，预算 0.40 sheet 视觉） ---------------- */
    private fun ensureSheet(): LedgerSheet { activeSheet?.let { return it }
        val sh = LedgerSheet(this, onClosed = { onSheetClosed() })
        activeSheet = sh
        if (overlayReg == null || overlayReg?.active != true) { overlayReg = BackDispatcher.register(BackDispatcher.LEVEL_OVERLAY) {
                val s = activeSheet
                if (s == null || !s.isOpen) return@register false
                if (s.isClosing) return@register true
                when (sheetKind) { KIND_CONFIRM -> {
                        val rec = pendingDelete
                        if (rec != null) showConfirmCancel(rec) else s.dismiss()
                    }
                    else -> s.dismiss()
                }
                true
            }
        }
        return sh
    }
    private fun showContent(kind: Int, title: String, sub: String, view: View) { sheetKind = kind
        val sh = ensureSheet(); sh.setContent(title, sub, view); sh.show()
    }
    private fun onSheetClosed() { activeSheet = null
        overlayReg?.cancel(); overlayReg = null; editorRefresh = null; amountInput = null
        focusRunnable?.let { main.removeCallbacks(it) }; focusRunnable = null
        when (sheetKind) { KIND_EDITOR -> state.closeEditor()
            KIND_MONTH -> state.closeMonthPicker()
        }
        pendingDelete = null; confirmError = null; sheetKind = 0
    }
    private fun closeSheet() { activeSheet?.dismiss()
    }
    private fun normalizeEditorCat() { val ed = state.editor ?: return
        if (ed.cat == null || Categories.forKind(ed.kind).none { it.id == ed.cat }) { state.editCat(Categories.defaultCat(ed.kind))
        }
    }
    private fun editorTitle(ed: EditorState): String = if (ed.recordId == null) "记一笔" else "编辑账单"
    private fun editorSub(ed: EditorState): String = if (ed.recordId == null) "支出还是存钱，选一个" else "改完直接保存"
    private fun showEditorSheet() { val ed = state.editor ?: return
        LedgerFx.haptic(this, 8); val view = buildEditorView(); showContent(KIND_EDITOR, editorTitle(ed), editorSub(ed), view)
        focusRunnable?.let { main.removeCallbacks(it) }
        val r = Runnable { val input = amountInput ?: return@Runnable
            if (activeSheet == null || sheetKind != KIND_EDITOR) return@Runnable
            input.requestFocus(); input.setSelection(0, input.text.length)
            try { val imm = c.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                imm?.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
            } catch (_: Throwable) { }
        }
        focusRunnable = r; main.postDelayed(r, 380L)
    }
    private fun rebuildEditorContent() { val ed = state.editor ?: return
        activeSheet?.setContent(editorTitle(ed), editorSub(ed), buildEditorView())
    }
    private fun buildEditorView(): View { val ed = state.editor ?: return LinearLayout(c)
        val root = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        // 支出 / 收入 / 存钱（seg tight）
        val kindWrap = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        val kindRow = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL }
        for (k in LedgerKind.values()) { val label = when (k) { LedgerKind.EXPENSE -> "支出"; LedgerKind.INCOME -> "收入"; LedgerKind.SAVE -> "存钱" }
            val item = makeSegItem(label, T.font.caption.sizeSp); styleSeg(item, ed.kind == k)
            item.root.setOnClickListener { hap(6); LedgerFx.key()
                state.editKind(k); rebuildEditorContent()
            }
            kindRow.addView(item.root, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                if (k != LedgerKind.EXPENSE) marginStart = dp(20f)
            })
        }
        kindWrap.addView(kindRow, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        kindWrap.addView(line(tc(T.color.sep)), LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, c.hairline()))
        root.addView(kindWrap, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(14f) })
        // 金额显示行
        val amountRow = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER; setPadding(0, dp(16f), 0, dp(10f))
        }
        val cur = tv("¥", T.font.body.sizeSp, tc(T.color.ink3)).apply { setPadding(0, dp(8f), dp(4f), 0) }
        amountRow.addView(cur)
        val input = EditText(c).apply { background = null
            setTextSize(TypedValue.COMPLEX_UNIT_SP, T.font.amountInput.sizeSp); typeface = mono(T.font.amountInput.weight); setTextColor(tc(T.color.ink)); setHintTextColor(tc(T.color.ink3))
            hint = "0"; inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL; isSingleLine = true
            includeFontPadding = false; gravity = Gravity.CENTER; letterSpacing = -0.02f; fontFeatureSettings = "tnum"; minimumWidth = dp(90f)
            setPadding(0, dp(4f), 0, 0); contentDescription = "金额"; setText(ed.amountText); setSelection(text.length)
        }
        amountInput = input; amountRow.addView(input, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        root.addView(amountRow, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)); var sanitizing = false
        input.addTextChangedListener(object : TextWatcher { override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) { if (sanitizing) return
                val raw = s?.toString() ?: ""; val clean = sanitizeAmount(raw)
                if (clean != raw) { sanitizing = true
                    input.setText(clean); input.setSelection(clean.length); sanitizing = false
                }
                state.editAmount(clean); editorRefresh?.invoke()
            }
        })
        // 分类 chips（横向滚动）
        val catsScroll = HorizontalScrollView(c).apply { isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val catsRow = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(4f), 0, dp(14f))
        }
        val chips = ArrayList<ChipView>()
        val chipRadius = dp(T.radius.chip).toFloat()
        fun refreshChips() { val sel = state.editor?.cat
            for (chip in chips) { val on = chip.cat.id == sel
                chip.root.background = pressBg( if (on) tc(T.color.accent) else 0x00000000, if (on) tc(T.color.accent) else tc(T.color.surface3),
                    c.hairline(), if (on) tc(T.color.accent) else tc(T.color.line2), chipRadius
                )
                chip.icon.setColorFilter(if (on) tc(T.color.onAccent) else tc(T.color.ink2)); chip.text.setTextColor(if (on) tc(T.color.onAccent) else tc(T.color.ink2))
            }
        }
        for ((idx, cat) in Categories.forKind(ed.kind).withIndex()) { val on = ed.cat == cat.id
            val chipRoot = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL; setPadding(dp(12f), dp(8f), dp(12f), dp(8f))
                setBackground(pressBg( if (on) tc(T.color.accent) else 0x00000000, if (on) tc(T.color.accent) else tc(T.color.surface3),
                    c.hairline(), if (on) tc(T.color.accent) else tc(T.color.line2), chipRadius
                ))
                isClickable = true; contentDescription = cat.name
                setOnClickListener { hap(6); LedgerFx.key()
                    state.editCat(cat.id); refreshChips()
                }
            }
            val icon = ImageView(c).apply { setImageResource(catIcon(cat.icon))
                scaleType = ImageView.ScaleType.FIT_CENTER; setColorFilter(if (on) tc(T.color.onAccent) else tc(T.color.ink2)); contentDescription = null
            }
            chipRoot.addView(icon, LinearLayout.LayoutParams(dp(15f), dp(15f)).apply { marginEnd = dp(6f) })
            val text = tv("${T.deco.chipL}${cat.name}${T.deco.chipR}", T.font.caption.sizeSp, if (on) tc(T.color.onAccent) else tc(T.color.ink2)).apply { maxLines = 1 }
            chipRoot.addView(text)
            val lp = LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                marginEnd = if (idx < Categories.forKind(ed.kind).lastIndex) dp(8f) else 0
            }
            catsRow.addView(chipRoot, lp); chips.add(ChipView(cat, chipRoot, icon, text))
        }
        catsScroll.addView(catsRow, ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(catsScroll, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)); // 备注
        val noteInput = EditText(c).apply { setTextSize(TypedValue.COMPLEX_UNIT_SP, T.font.body.sizeSp)
            typeface = mono(T.font.body.weight); setTextColor(tc(T.color.ink)); setHintTextColor(tc(T.color.ink3)); hint = "备注（可不填）"
            background = rounded(tc(T.color.surface2), chipRadius, false, c.hairline(), tc(T.color.sep))
            filters = arrayOf<InputFilter>(InputFilter.LengthFilter(20)); isSingleLine = true; includeFontPadding = false; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12f), 0, dp(12f), 0); contentDescription = "备注"; setText(ed.note); setSelection(text.length)
        }
        noteInput.addTextChangedListener(object : TextWatcher { override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) { state.editNote(s?.toString() ?: "") }
        })
        root.addView(noteInput, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(42f)).apply { topMargin = dp(10f) })
        // 日期
        val dateField = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        dateField.addView(tv("日期", T.font.tiny.sizeSp, tc(T.color.ink3), spacingEm = T.track.label), LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6f) })
        val dateValue = tv("", T.font.body.sizeSp, tc(T.color.ink), gravity = Gravity.CENTER_VERTICAL).apply { background = rounded(tc(T.color.surface2), chipRadius, false, c.hairline(), tc(T.color.sep))
            setPadding(dp(12f), 0, dp(12f), 0); isClickable = true; contentDescription = "日期"
        }
        fun fmtDate(d: DayDate): String = String.format(Locale.US, "%04d-%02d-%02d", d.year, d.month, d.day)
        dateValue.text = fmtDate(ed.date)
        dateValue.setOnClickListener { val curEd = state.editor ?: return@setOnClickListener
            val dlg = DatePickerDialog(c, { _, y, m, d -> if (state.editDate(DayDate(y, m + 1, d))) {
                    val cur = state.editor ?: return@DatePickerDialog; dateValue.text = fmtDate(cur.date); editorRefresh?.invoke()
                }
            }, curEd.date.year, curEd.date.month - 1, curEd.date.day)
            dlg.datePicker.maxDate = System.currentTimeMillis(); dlg.show()
        }
        dateField.addView(dateValue, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(42f)))
        root.addView(dateField, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10f) })
        // 错误行 + 保存
        val error = tv("", T.font.caption.sizeSp, tc(T.color.danger)).apply { visibility = View.GONE }
        root.addView(error, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10f) })
        val saveBtn = makeButton("保存支出", BTN_PRIMARY)
        saveBtn.setOnClickListener { performSave() }
        root.addView(saveBtn, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(48f)).apply { topMargin = dp(12f) })
        fun refreshInline() { val cur = state.editor ?: return
            val err = cur.saveError; error.visibility = if (err != null) View.VISIBLE else View.GONE; error.text = err ?: ""
            val canSave = state.canSave(cur) && cur.cat != null && !cur.submitting; saveBtn.isEnabled = canSave; saveBtn.isClickable = canSave
            saveBtn.alpha = if (canSave) 1f else 0.4f
            saveBtn.text = when (cur.kind) { LedgerKind.EXPENSE -> "保存支出"; LedgerKind.INCOME -> "记收入"; LedgerKind.SAVE -> "存入"
            }
            refreshChips()
        }
        editorRefresh = { refreshInline() }
        refreshInline()
        return root
    }
    private data class ChipView(val cat: Category, val root: LinearLayout, val icon: ImageView, val text: TextView)
    private fun sanitizeAmount(raw: String): String { val sb = StringBuilder()
        var dotSeen = false; var frac = 0; var digits = 0
        for (ch in raw) { if (ch.isDigit()) {
                if (digits >= 8) continue
                if (dotSeen) { if (frac >= 2) continue
                    frac++
                }
                sb.append(ch); digits++
            } else if (ch == '.' && !dotSeen && digits < 8) { if (digits == 0) { sb.append('0'); digits++ }
                sb.append('.'); dotSeen = true
            }
        }
        return sb.toString()
    }
    private fun showMonthSheet() { state.openMonthPicker()
        showContent(KIND_MONTH, "", "", buildMonthView())
    }
    private fun rebuildMonth() { activeSheet?.setContent("", "", buildMonthView())
    }
    private fun buildMonthView(): View { val root = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        val now = state.nowDate()
        val yearRow = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val prev = arrowIcon(R.drawable.ic_left, "上一年", 30f, 26f, 5f).apply { setOnClickListener { hap(6); LedgerFx.key(); state.pickerPrevYear(); rebuildMonth() }
        }
        val year = tv("${state.pickerYear} 年", T.font.body.sizeSp, tc(T.color.ink2), spacingEm = 0.04f, gravity = Gravity.CENTER)
        val next = arrowIcon(R.drawable.ic_right, "下一年", 30f, 26f, 5f).apply { setOnClickListener {
                if (state.pickerYear < now.year) { hap(6); LedgerFx.key(); state.pickerNextYear(); rebuildMonth() }
            }
        }
        next.isEnabled = state.pickerYear < now.year; next.alpha = if (next.isEnabled) 1f else 0.25f; yearRow.addView(prev)
        yearRow.addView(year, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)); yearRow.addView(next)
        root.addView(yearRow, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10f) })
        val grid = GridLayout(c).apply { columnCount = 4 }
        for (m in 1..12) { val future = state.isFutureMonth(state.pickerYear, m)
            val selected = state.mode == LedgerMode.MONTH && state.visibleYear == state.pickerYear && state.visibleMonth == m
            val cell = tv( "${m}月", T.font.body.sizeSp, if (selected) tc(T.color.onAccent) else tc(T.color.ink),
                medium = selected, gravity = Gravity.CENTER
            ).apply { setBackground(pressBg(if (selected) tc(T.color.accent) else tc(T.color.surface2), if (selected) tc(T.color.accent) else tc(T.color.surface3), 0, 0, dp(T.radius.chip).toFloat()))
                if (future) { alpha = 0.25f
                    isEnabled = false
                } else { contentDescription = "${state.pickerYear}年${m}月"
                    isClickable = true
                    setOnClickListener { hap(6); LedgerFx.key()
                        if (state.pickMonth(state.pickerYear, m)) { activeSheet?.dismiss()
                            renderPage()
                        }
                    }
                }
            }
            val lp = GridLayout.LayoutParams().apply { width = 0
                height = dp(44f); columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f); rowSpec = GridLayout.spec(GridLayout.UNDEFINED)
                setMargins(dp(4f), dp(4f), dp(4f), dp(4f))
            }
            grid.addView(cell, lp)
        }
        root.addView(grid, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(4f); bottomMargin = dp(4f)
        })
        val close = makeButton("关闭", BTN_SECONDARY)
        close.setOnClickListener { activeSheet?.dismiss() }
        root.addView(close, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(48f)).apply { topMargin = dp(16f) })
        return root
    }
    private fun showDetailSheetContent(rec: LedgerRecord) { pendingDelete = null
        confirmError = null
        val sign = when (rec.kind) { LedgerKind.SAVE -> "存入 · "; LedgerKind.INCOME -> "收入 · "; else -> ""
        }
        val catName = Categories.nameOf(rec.cat); val dayLabel = state.dayGroupLabel(LedgerDates.dateOf(rec.ts))
        val sub = sign + catName + (if (rec.note.isNotEmpty()) " · " + rec.note else "") + " · " + dayLabel
        val root = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        val edit = makeButton("编辑", BTN_PRIMARY)
        edit.setOnClickListener { state.openEditor(rec)
            normalizeEditorCat(); showEditorSheet()
        }
        root.addView(edit, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(48f)))
        val del = makeButton("删除", BTN_GHOST).apply { setTextColor(tc(T.color.danger)) }
        del.setOnClickListener { pendingDelete = rec
            confirmError = null; showConfirmContent(rec)
        }
        root.addView(del, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(48f)).apply { topMargin = dp(10f) })
        val close = makeButton("关闭", BTN_SECONDARY)
        close.setOnClickListener { activeSheet?.dismiss() }
        root.addView(close, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(48f)).apply { topMargin = dp(10f) })
        showContent(KIND_DETAIL, Money.format(rec.amountCents), sub, root)
    }
    private fun showConfirmContent(rec: LedgerRecord) { val kind = rec.kind ?: LedgerKind.EXPENSE
        val sign = if (kind == LedgerKind.SAVE || kind == LedgerKind.INCOME) "+ " else "− "; val d = LedgerDates.dateOf(rec.ts)
        val line1 = "$sign${d.year}-${d.month}-${d.day} · ${Categories.nameOf(rec.cat)} · ${Money.format(rec.amountCents)}"
        val sub = line1 + "\n删了就找不回来"
        val root = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        val err = confirmError
        if (err != null) { root.addView(tv(err, T.font.caption.sizeSp, tc(T.color.danger)), LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10f) })
        }
        val delete = makeButton("删除", BTN_DANGER)
        delete.setOnClickListener { confirmDelete(rec) }
        root.addView(delete, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(48f))); val cancel = makeButton("取消", BTN_SECONDARY)
        cancel.setOnClickListener { showConfirmCancel(rec) }
        root.addView(cancel, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(48f)).apply { topMargin = dp(10f) })
        showContent(KIND_CONFIRM, "删掉这笔？", sub, root)
    }
    private fun showConfirmCancel(rec: LedgerRecord) { pendingDelete = null
        confirmError = null; showDetailSheetContent(rec)
    }
    private fun confirmDelete(rec: LedgerRecord) { val ok = writeOp(JSONObject().put("op", "ledger.delete").put("id", rec.id))
        if (!ok) { confirmError = "删除失败"
            showConfirmContent(rec)
            return
        }
        state.deleteSucceeded(rec.id); pendingDelete = null; confirmError = null; activeSheet?.dismiss(); renderPage(); Toast.show(this, "已删除")
        LedgerFx.thud(); LedgerFx.haptic(this, 14)
    }
    private fun performSave() { val ed = state.editor ?: return
        if (ed.submitting) return
        val rec = state.prepareSave(newRecordId()) ?: run { editorRefresh?.invoke(); return
        }
        state.setSubmitting(true); editorRefresh?.invoke(); val op = JSONObject()
            .put("op", "ledger.upsert")
            .put("record", JSONObject()
                .put("id", rec.id)
                .put("ts", rec.ts)
                .put("amount", rec.amountCents / 100.0)
                .put("kind", rec.kind?.id ?: "expense")
                .put("cat", rec.cat)
                .put("note", rec.note))
        if (!writeOp(op)) { state.saveFailed("保存失败")
            editorRefresh?.invoke()
            return
        }
        val wasNew = ed.recordId == null; state.saveSucceeded(rec); activeSheet?.dismiss(); renderPage()
        val action = when { !wasNew -> "已改好 "
            rec.kind == LedgerKind.SAVE -> "已存入 "
            else -> "已记 "
        }
        Toast.show(this, action + Money.format(rec.amountCents)); LedgerFx.coin(); LedgerFx.haptic(this, 12)
    }
    private fun newRecordId(): String { val n = rnd.nextLong() ushr 1
        return System.currentTimeMillis().toString() + "-" + java.lang.Long.toString(n % 60466176L, 36).padStart(5, '0')
    }
    private fun makeButton(text: String, style: Int): TextView { val (normal, pressed, stroke, strokeColor, textColor) = when (style) {
            BTN_PRIMARY -> BtnStyle(tc(T.color.accent), tc(T.color.accent), 0, 0, tc(T.color.onAccent))
            BTN_DANGER -> BtnStyle(tc(T.color.danger), tc(T.color.danger), 0, 0, tc(T.color.bg))
            BTN_GHOST -> BtnStyle(0x00000000, tc(T.color.surface3), c.hairline(), tc(T.color.sep), tc(T.color.ink))
            else -> BtnStyle(tc(T.color.surface2), tc(T.color.surface3), c.hairline(), tc(T.color.sep), tc(T.color.ink))
        }
        return TextView(c).apply { this.text = text
            setTextSize(TypedValue.COMPLEX_UNIT_SP, T.font.button.sizeSp); typeface = mono(T.font.button.weight); setTextColor(textColor)
            gravity = Gravity.CENTER; includeFontPadding = false; setBackground(pressBg(normal, pressed, stroke, strokeColor, dp(T.radius.chip).toFloat())); contentDescription = text
            isClickable = true; minimumHeight = dp(48f)
        }
    }
    private data class BtnStyle(val normal: Int, val pressed: Int, val stroke: Int, val strokeColor: Int, val textColor: Int)
    override fun onDetachedFromWindow() { super.onDetachedFromWindow()
        focusRunnable?.let { main.removeCallbacks(it) }; focusRunnable = null
        overlayReg?.cancel(); overlayReg = null; activeSheet?.dismiss(immediate = true); activeSheet = null; LedgerFx.release()
    }
    companion object { private const val KIND_EDITOR = 1
        private const val KIND_DETAIL = 2
        private const val KIND_MONTH = 3
        private const val KIND_CONFIRM = 4
        private const val BTN_PRIMARY = 0
        private const val BTN_SECONDARY = 1
        private const val BTN_GHOST = 2
        private const val BTN_DANGER = 3
    }
}
/** 底部弹层（表面 + 顶边 + 上圆角，最大高 92% 可滚）。 */
private class LedgerSheet( private val host: FrameLayout,
    private val onClosed: () -> Unit
) { private val ctx: Context = host.context
    private val backdrop = View(ctx)
    private val panel = SheetPanel(ctx)
    private val column = LinearLayout(ctx)
    private val titleView: TextView
    private val subView: TextView
    private val holder = LinearLayout(ctx)
    private var closedFired = false
    private var closing = false
    private var shown = false
    var isOpen: Boolean = false
        private set
    val isClosing: Boolean get() = closing
    init { backdrop.setBackgroundColor(ctx.color(T.color.scrim))
        backdrop.alpha = 0f; backdrop.contentDescription = "关闭弹层"
        backdrop.setOnClickListener { dismiss() }
        column.orientation = LinearLayout.VERTICAL
        val grabber = View(ctx).apply { background = rounded(ctx.color(T.color.line), ctx.dp(T.radius.xs).toFloat()) }
        column.addView(grabber, LinearLayout.LayoutParams(host.context.dp(34f), host.context.dp(3f)).apply {
            gravity = Gravity.CENTER_HORIZONTAL; topMargin = host.context.dp(8f); bottomMargin = host.context.dp(12f)
        })
        titleView = TextView(ctx).apply { setTextSize(TypedValue.COMPLEX_UNIT_SP, T.font.title.sizeSp)
            typeface = mono(T.font.title.weight); setTextColor(ctx.color(T.color.ink)); includeFontPadding = false; letterSpacing = 0.01f
        }
        column.addView(titleView, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = host.context.dp(2f); bottomMargin = host.context.dp(2f)
        })
        subView = TextView(ctx).apply { setTextSize(TypedValue.COMPLEX_UNIT_SP, T.font.micro.sizeSp)
            typeface = mono(T.font.micro.weight); setTextColor(ctx.color(T.color.ink3)); includeFontPadding = false; letterSpacing = 0.04f; setLineSpacing(0f, 1.4f)
        }
        column.addView(subView, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = host.context.dp(14f)
        })
        holder.orientation = LinearLayout.VERTICAL
        column.addView(holder, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        panel.addView(column, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
    }
    fun setContent(title: String, sub: String, content: View) { titleView.text = title
        titleView.visibility = if (title.isBlank()) View.GONE else View.VISIBLE; titleView.contentDescription = title; subView.text = sub
        subView.visibility = if (sub.isBlank()) View.GONE else View.VISIBLE; holder.removeAllViews(); (content.parent as? ViewGroup)?.removeView(content)
        holder.addView(content, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        val sb = host.insetBottom(); column.setPadding(ctx.dp(20f), ctx.dp(6f), ctx.dp(20f), ctx.dp(20f) + sb); panel.requestLayout()
    }
    fun show() { if (shown) return
        shown = true; isOpen = true; closing = false; closedFired = false; backdrop.alpha = 0f
        panel.translationY = ctx.resources.displayMetrics.heightPixels.toFloat()
        host.addView(backdrop, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        host.addView(panel, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        TabBarOverlay.sheetShown(); val dur = ctx.motionDuration(T.motion.sheet); val interp = android.view.animation.PathInterpolator(T.motion.ease.x1, T.motion.ease.y1, T.motion.ease.x2, T.motion.ease.y2)
        panel.post { if (closing || !shown) return@post
            val h = max(panel.height.toFloat(), 1f); panel.translationY = h; panel.animate().translationY(0f).setDuration(dur).setInterpolator(interp).start()
            backdrop.animate().alpha(1f).setDuration(dur).setInterpolator(interp).start()
        }
    }
    fun dismiss(immediate: Boolean = false) { if (!shown) return
        if (closing && !immediate) return
        closing = true; isOpen = false; panel.animate().cancel(); backdrop.animate().cancel()
        if (immediate || ctx.reducedMotion()) { finishClose(); return
        }
        val dur = ctx.motionDuration(T.motion.sheet); val interp = android.view.animation.PathInterpolator(T.motion.ease.x1, T.motion.ease.y1, T.motion.ease.x2, T.motion.ease.y2)
        val h = max(panel.height.toFloat(), 1f); panel.animate().translationY(h).setDuration(dur).setInterpolator(interp).start()
        backdrop.animate().alpha(0f).setDuration(dur).setInterpolator(interp)
            .withEndAction { finishClose() }.start()
    }
    private fun finishClose() { if (!shown) return
        shown = false; isOpen = false; panel.animate().cancel(); backdrop.animate().cancel(); (backdrop.parent as? ViewGroup)?.removeView(backdrop)
        (panel.parent as? ViewGroup)?.removeView(panel); TabBarOverlay.sheetDismissed()
        if (!closedFired) { closedFired = true
            onClosed()
        }
    }
    private inner class SheetPanel(context: Context) : ScrollView(context) { private val linePaint = Paint().apply { isAntiAlias = true }
        init { isFillViewport = false
            overScrollMode = View.OVER_SCROLL_NEVER; isVerticalScrollBarEnabled = false
            background = rounded(context.color(T.color.surface), context.dp(T.radius.sheet).toFloat(), topOnly = true)
        }
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) { val maxH = (resources.displayMetrics.heightPixels * 0.92f).toInt()
            super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(maxH, MeasureSpec.AT_MOST))
        }
        override fun dispatchDraw(canvas: Canvas) { super.dispatchDraw(canvas)
            linePaint.color = context.color(T.color.line); canvas.drawRect(0f, 0f, width.toFloat(), context.hairline().toFloat(), linePaint)
        }
    }
}
/** 0.40 五日固定柱窗（chart height 104dp，底 31dp 虚线，3 柱/日，尖角离群）。 */
private class WeekChartView(context: Context) : View(context) {
    private var cells: List<WeekCell> = emptyList()
    private var cap = 0L
    private var today = LedgerDates.today(System.currentTimeMillis())
    var onSelectDate: (DayDate) -> Unit = {}
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    init { isClickable = true }
    private fun d(v: Float): Float = v * resources.displayMetrics.density
    private fun sp(v: Float): Float = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, resources.displayMetrics)
    fun setData(list: List<WeekCell>, capCents: Long, todayDate: DayDate) { cells = list; cap = capCents; today = todayDate
        val first = list.firstOrNull()
        contentDescription = if (first == null) "五日柱形图" else "五日柱形图，${first.date.month}月${first.date.day}日起"
        invalidate()
    }
    override fun onTouchEvent(event: MotionEvent): Boolean { if (cells.size < 5 || width <= 0) return false
        when (event.actionMasked) { MotionEvent.ACTION_DOWN -> return true
            MotionEvent.ACTION_UP -> { val idx = (event.x / (width / 5f)).toInt().coerceIn(0, 4)
                val cell = cells.getOrNull(idx)
                if (cell != null && !cell.isFuture) { performClick()
                    onSelectDate(cell.date)
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }
    override fun performClick(): Boolean { super.performClick(); return true
    }
    override fun onDraw(canvas: Canvas) { if (width <= 0 || height <= 0) return
        val w = width.toFloat(); val h = height.toFloat(); val colW = w / 5f; val baseY = h - d(31f); paint.style = Paint.Style.STROKE
        paint.strokeWidth = context.hairline().toFloat(); paint.color = context.color(T.color.sep); paint.pathEffect = DashPathEffect(floatArrayOf(d(3f), d(3f)), 0f)
        canvas.drawLine(0f, baseY, w, baseY, paint); paint.pathEffect = null; paint.style = Paint.Style.FILL
        for (i in 0 until 5) { val cell = cells.getOrNull(i) ?: continue
            val cx = colW * (i + 0.5f); val center = i == 2; val isToday = cell.date == today
            if (!cell.isFuture) { val expW = if (isToday) d(6f) else d(5f)
                val incW = d(5f); val savW = d(5f); val gap = d(6f); val totalW = expW + incW + savW + gap * 2; var x = cx - totalW / 2f
                drawBar(canvas, x, baseY, expW, cell.expenseCents, if (isToday) context.color(T.color.accent) else context.color(T.color.expense), 255, true); x += expW + gap
                drawBar(canvas, x, baseY, incW, cell.incomeCents, context.color(T.color.income), 140, false); x += incW + gap
                drawBar(canvas, x, baseY, savW, cell.saveCents, context.color(T.color.save), 255, false)
                if (center) { val txt: String
                    val col: Int
                    when { cell.expenseCents > 0 -> { txt = "-" + Money.format(cell.expenseCents); col = context.color(T.color.ink2) }
                        cell.incomeCents > 0 && cell.incomeCents >= cell.saveCents -> { txt = "+" + Money.format(cell.incomeCents); col = context.color(T.color.income) }
                        cell.saveCents > 0 -> { txt = "+" + Money.format(cell.saveCents); col = context.color(T.color.save) }
                        else -> { txt = "—"; col = context.color(T.color.ink2) }
                    }
                    textPaint.reset(); textPaint.isAntiAlias = true; textPaint.textSize = sp(T.font.caption.sizeSp); textPaint.color = col; textPaint.typeface = mono(T.font.caption.weight)
                    textPaint.textAlign = Paint.Align.CENTER; textPaint.fontFeatureSettings = "tnum"; canvas.drawText(txt, cx, d(12f), textPaint)
                }
            }
            val wd = WEEKDAY_CHARS[LedgerDates.weekdayIndex(cell.date)]; val xText = if (isToday) "今天" else wd.toString(); textPaint.reset()
            textPaint.isAntiAlias = true; textPaint.textSize = sp(T.font.micro.sizeSp); textPaint.color = if (center) context.color(T.color.ink) else context.color(T.color.ink3)
            textPaint.typeface = mono(if (center) 500 else 400); textPaint.textAlign = Paint.Align.CENTER
            canvas.drawText(xText, cx, h - d(16f), textPaint); textPaint.reset(); textPaint.isAntiAlias = true; textPaint.textSize = sp(T.font.tiny.sizeSp)
            textPaint.color = context.color(T.color.ink3); textPaint.typeface = mono(T.font.tiny.weight); textPaint.textAlign = Paint.Align.CENTER; textPaint.fontFeatureSettings = "tnum"
            canvas.drawText("${cell.date.month}/${cell.date.day}", cx, h - d(2f), textPaint)
        }
    }
    private fun drawBar( canvas: Canvas, x: Float, baseY: Float, bw: Float, v: Long,
        color: Int, alpha: Int, isExpense: Boolean
    ) { val zero = v <= 0L || cap <= 0L
        val barColor = if (zero) context.color(T.color.ink3) else color; val barAlpha = if (zero) 128 else alpha
        val maxH = d(54f); val bh = if (zero) d(2f) else maxOf(d(2f), Math.round(min(1.0, v.toDouble() / cap) * maxH).toFloat())
        paint.style = Paint.Style.FILL; paint.color = barColor; paint.alpha = barAlpha; canvas.drawRect(x, baseY - bh, x + bw, baseY, paint)
        if (!zero && cap > 0 && v > cap) { val cx = x + bw / 2f
            val top = baseY - bh
            val path = Path().apply { moveTo(cx - d(3f), top)
                lineTo(cx + d(3f), top); lineTo(cx, top - d(4f)); close()
            }
            canvas.drawPath(path, paint)
        }
        paint.alpha = 255
    }
    companion object { private val WEEKDAY_CHARS = charArrayOf('日', '一', '二', '三', '四', '五', '六')
    }
}
/** 分类构成条（5dp 高，段间 2dp 页面底缝，低圆角）。 */
private class MixBarView(context: Context) : View(context) {
    private var rows: List<CatRow> = emptyList()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    fun setData(list: List<CatRow>) { rows = list; invalidate() }
    override fun onDraw(canvas: Canvas) { if (rows.isEmpty() || width <= 0) return
        val total = rows.sumOf { it.amountCents }.coerceAtLeast(1L)
        val w = width.toFloat(); val gap = context.dp(T.radius.xs).toFloat(); val r = context.dp(T.radius.xs).toFloat(); var x = 0f
        for ((i, row) in rows.withIndex()) { val sw = w * row.amountCents.toFloat() / total
            val end = if (i == rows.lastIndex) x + sw else maxOf(x, x + sw - gap); paint.color = context.color(catSlotColorRes(row.slot))
            canvas.drawRoundRect(x, 0f, end, height.toFloat(), r, r, paint); x += sw
        }
    }
}
