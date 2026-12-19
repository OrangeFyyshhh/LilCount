package com.orangefish.lilcount.ui
import android.content.Context
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.orangefish.lilcount.agent.EffortLevel
import kotlin.math.abs
import kotlin.math.roundToInt
/** spec §5.2 的 10/12/26sp 在 T.font 表无同名项，按字面 sp 补齐；字族仍取 T.font.family。 */
internal fun TextView.setMonoStyle(sizeSp: Float, weight: Int, colorRes: Int) {
    setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
    typeface = if (android.os.Build.VERSION.SDK_INT >= 28) Typeface.create(Typeface.create(T.font.family, Typeface.NORMAL), weight, false)
    else Typeface.create(T.font.family, if (weight >= 600) Typeface.BOLD else Typeface.NORMAL)
    includeFontPadding = false
    setTextColor(context.color(colorRes))
}
internal fun LinearLayout.addV(v: View, w: Int = LinearLayout.LayoutParams.MATCH_PARENT, h: Int = LinearLayout.LayoutParams.WRAP_CONTENT, ms: Int = 0, mt: Int = 0) {
    addView(v, LinearLayout.LayoutParams(w, h).apply { marginStart = ms; topMargin = mt })
}
internal fun Context.tv(s: String, size: Float, weight: Int, colorRes: Int) =
    TextView(this).apply { text = s; setMonoStyle(size, weight, colorRes) }
private fun chipBg(c: Context, strokeRes: Int, pressedRes: Int, radiusDp: Float): StateListDrawable {
    val off = rounded(Color.TRANSPARENT, c.dp(radiusDp).toFloat(), strokePx = c.hairline(), strokeColor = c.color(strokeRes))
    val on = rounded(c.color(pressedRes), c.dp(radiusDp).toFloat(), strokePx = c.hairline(), strokeColor = c.color(strokeRes))
    return StateListDrawable().apply { addState(intArrayOf(android.R.attr.state_pressed), on); addState(intArrayOf(), off) }
}
private fun rowBg(c: Context, selected: Boolean, radiusDp: Float): GradientDrawable {
    val r = c.dp(radiusDp).toFloat()
    return if (selected) GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(c.color(T.color.selectedWash), Color.TRANSPARENT)).apply {
        cornerRadius = r; setStroke(c.hairline(), c.color(T.color.line))
    } else rounded(Color.TRANSPARENT, r, strokePx = c.hairline(), strokeColor = c.color(T.color.line2))
}
private class CapScrollView(context: Context, private val maxH: Int) : ScrollView(context) {
    init { isFillViewport = false; overScrollMode = OVER_SCROLL_NEVER; isVerticalScrollBarEnabled = false }
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(maxH, MeasureSpec.AT_MOST))
}
private class GradientTextView(context: Context) : TextView(context) {
    var gradientMax = false
        set(v) { field = v; refreshShader() }
    fun refreshShader() {
        val w = width.toFloat()
        paint.shader = if (gradientMax && w > 0f) LinearGradient(0f, 0f, w, 0f,
            context.color(T.color.accent), context.color(T.color.accent2), Shader.TileMode.CLAMP) else null
        invalidate()
    }
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) { super.onSizeChanged(w, h, oldw, oldh); refreshShader() }
}
/** 强度轨道：分段填充 + 刻度 + 可点/可拖吸附五档（spec §3.5 / §5.2）。 */
private class EffortRail(context: Context) : View(context) {
    var onChange: ((EffortLevel) -> Unit)? = null
    private var level: EffortLevel = EffortLevel.MEDIUM
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    fun setLevel(l: EffortLevel) { if (l != level) { level = l; invalidate() } }
    private fun geom(): Triple<Float, Float, Float> {
        val d = resources.displayMetrics.density
        return Triple(2f * d + 7f * d, width - 9f * d, height * 0.45f)
    }
    private fun submitIndex(i: Int) {
        val l = EffortLevel.ORDER[i.coerceIn(0, 4)]
        if (l != level) { level = l; invalidate(); onChange?.invoke(l) }
    }
    private fun touch(x: Float) {
        val (l, r, _) = geom()
        if (r > l) submitIndex(((x - l) / (r - l) * 4f).coerceIn(0f, 4f).roundToInt())
    }
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> parent?.requestDisallowInterceptTouchEvent(true)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { touch(event.x); return true }
        }
        touch(event.x); return true
    }
    override fun onDraw(canvas: android.graphics.Canvas) {
        val d = resources.displayMetrics.density
        val (left, right, cy) = geom()
        val w = right - left; val th = 6f * d
        paint.shader = null; paint.style = Paint.Style.FILL
        paint.color = context.color(T.color.surface3)
        canvas.drawRoundRect(left, cy - th / 2, right, cy + th / 2, 2f * d, 2f * d, paint)
        val filled = w * level.ordinal / 4f
        paint.color = context.color(T.color.accent) // 实 5dp / 空 3dp 分段
        var x = left
        while (x < left + filled) {
            canvas.drawRoundRect(x, cy - th / 2, minOf(x + 5f * d, left + filled), cy + th / 2, 2f * d, 2f * d, paint)
            x += 8f * d
        }
        val ink3 = context.color(T.color.ink3)
        paint.color = Color.argb(128, Color.red(ink3), Color.green(ink3), Color.blue(ink3))
        paint.strokeWidth = d
        for (i in 0..4) { val tx = left + w * i / 4f; canvas.drawLine(tx, cy - 4.5f * d, tx, cy + 4.5f * d, paint) }
        val tx = left + w * level.ordinal / 4f
        paint.color = context.color(T.color.accent)
        paint.setShadowLayer(4f * d, 0f, 0f, context.color(T.color.glow))
        canvas.drawRoundRect(tx - 7f * d, cy - 11f * d, tx + 7f * d, cy + 11f * d, 2f * d, 2f * d, paint)
        paint.clearShadowLayer()
    }
}
/** D5 PromptBar：圆角卡片 + 多行输入 + 工具条 + 发送/停止键 + 模型/强度弹层 + @/ / 快捷弹层。 */
class PromptBarView(context: Context) : LinearLayout(context) {
    interface Listener {
        fun onInputChanged(text: String); fun onSend(text: String); fun onStop()
        fun onModelClick(); fun onEffortClick(); fun onPickModel(model: String?)
        fun onPickEffort(effortKey: String?); fun onPullModels(); fun onAtClick(); fun onSlashClick()
        fun onQuickPick(kind: QuickKind)
    }
    var listener: Listener? = null
    private val c: Context get() = context
    val input = EditText(context)
    private val quickPop = buildPopShell()
    private val atPop = buildPopShell()
    private val slashPop = buildPopShell()
    private lateinit var toolModel: TextView; private lateinit var toolEffort: TextView
    private val sendButton = FrameLayout(context); private val sendCore = FrameLayout(context)
    private val arrowIcon = TextView(context); private val stopIcon = TextView(context)
    private var boundState: PromptUiState? = null
    private var books: List<BookRef> = emptyList(); private var commands: List<CmdRef> = emptyList(); private var models: List<ModelOption> = emptyList()
    private var activePop: PromptSheet = PromptSheet.NONE; private var activeTrigger: Trigger? = null
    private var lastPopQuery: String? = null; private var lastPopKey: String? = null
    private var lastModelKey: String? = null; private var lastSendMode: SendMode? = null; private var suppressWatcher = false
    private var sheetHost: FrameLayout? = null; private var sheetOverlay: FrameLayout? = null
    private var sheetBackdrop: View? = null; private var sheetPanel: LinearLayout? = null
    private var sheetTitle: TextView? = null; private var sheetSub: TextView? = null; private var sheetBody: LinearLayout? = null
    private var currentSheet: PromptSheet = PromptSheet.NONE; private var sheetContentType: PromptSheet = PromptSheet.NONE; private var sheetOpen = false
    private var modelScroll: ScrollView? = null; private var modelListBox: LinearLayout? = null; private var modelEmpty: TextView? = null
    private var pullBtn: TextView? = null; private var modelNote: TextView? = null
    private var effBig: GradientTextView? = null; private var effEn: TextView? = null; private var effRail: EffortRail? = null
    private val effLabels = ArrayList<TextView>(); private var effDraft: EffortLevel = EffortLevel.MEDIUM
    private val backReg = BackDispatcher.register(BackDispatcher.LEVEL_OVERLAY) { if (!isShown) false else closeTop() }
    init {
        orientation = VERTICAL
        addView(quickPop, popLp()); addView(atPop, popLp()); addView(slashPop, popLp())
        val card = LinearLayout(c).apply {
            orientation = VERTICAL
            setPadding(c.dp(8f), c.dp(9f), c.dp(8f), c.dp(7f)) // spec §5.2 内边距 9/8/7
            background = rounded(c.color(T.color.surface), c.dp(8f).toFloat(), // 卡片圆角 8
                strokePx = c.hairline(), strokeColor = c.color(T.color.line))
            elevation = c.dp(T.space.xs).toFloat()
        }
        val inputRow = LinearLayout(c).apply { orientation = HORIZONTAL; gravity = Gravity.TOP }
        inputRow.addV(TextView(c).apply { text = T.deco.prompt; setMonoStyle(13f, 500, T.color.accent); setPadding(0, 0, c.dp(6f), 0) }, LayoutParams.WRAP_CONTENT)
        input.apply {
            background = null; setPadding(0, 0, 0, 0); setMonoStyle(13f, 400, T.color.ink); setLineSpacing(0f, 1.55f)
            hint = "问账本、问书里的说法"; setHintTextColor(c.color(T.color.ink3))
            minLines = 1; maxLines = 5; isSingleLine = false; gravity = Gravity.TOP or Gravity.START
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or
                android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
            isVerticalScrollBarEnabled = true; imeOptions = EditorInfo.IME_ACTION_SEND; contentDescription = "输入消息"
            setOnKeyListener { _, code, ev -> onInputKey(code, ev) }
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEND || actionId == EditorInfo.IME_ACTION_DONE) {
                    if (activePop == PromptSheet.AT || activePop == PromptSheet.SLASH) pickCurrentPop() else performSendClick(); true
                } else false
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) { if (!suppressWatcher) handleTextChanged(s?.toString() ?: "", selectionStart.coerceAtLeast(0)) }
            })
        }
        inputRow.addView(input, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        card.addV(inputRow)
        val toolRow = LinearLayout(c).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, c.dp(5f), 0, 0) }
        fun lp(w: Int, weight: Float = 0f, ms: Int = 0): LayoutParams = LayoutParams(w, LayoutParams.WRAP_CONTENT).apply { this.weight = weight; marginStart = ms }
        toolRow.addView(toolChip("＋", false) { toggleQuick() }, lp(LayoutParams.WRAP_CONTENT))
        val modelWrap = LinearLayout(c).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        toolModel = toolChip("选择模型", true) { listener?.onModelClick() }.apply {
            maxWidth = c.dp(118f); maxLines = 1; ellipsize = TextUtils.TruncateAt.END; setTextColor(c.color(T.color.ink3))
        }
        modelWrap.addView(toolModel, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        toolRow.addView(modelWrap, lp(0, 1f, c.dp(5f)))
        toolEffort = toolChip("高 ⌄", true) { listener?.onEffortClick() }
        toolRow.addView(toolEffort, lp(LayoutParams.WRAP_CONTENT, 0f, c.dp(5f)))
        toolRow.addView(toolChip("@", false) { onSymbolClick(TriggerKind.AT) }, lp(LayoutParams.WRAP_CONTENT, 0f, c.dp(5f)))
        toolRow.addView(toolChip("/", false) { onSymbolClick(TriggerKind.SLASH) }, lp(LayoutParams.WRAP_CONTENT, 0f, c.dp(5f)))
        toolRow.addView(toolChip("MIC", false) { showComingSoon() }.apply {
            contentDescription = "语音输入"; setPadding(c.dp(3f), c.dp(4f), c.dp(3f), c.dp(4f)); setTextSize(9f); gravity = Gravity.CENTER
        }, lp(LayoutParams.WRAP_CONTENT, 0f, c.dp(5f)))
        toolRow.addView(toolChip("ATT", false) { showComingSoon() }.apply {
            contentDescription = "附件"; setPadding(c.dp(3f), c.dp(4f), c.dp(3f), c.dp(4f)); setTextSize(9f); gravity = Gravity.CENTER
        }, lp(LayoutParams.WRAP_CONTENT, 0f, c.dp(5f)))
        sendButton.apply {
            isClickable = true; contentDescription = "发送"
            background = pressable(c, Color.TRANSPARENT, c.color(T.color.highlight), c.dp(22f).toFloat())
            setOnClickListener { performSendClick() }
            setOnTouchListener { _, ev ->
                if (!c.reducedMotion()) when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> sendCore.animate().scaleX(0.94f).scaleY(0.94f).setDuration(c.motionDuration(160L)).start()
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> sendCore.animate().scaleX(1f).scaleY(1f)
                        .setDuration(c.motionDuration(200L)).setInterpolator(c.spring()).start()
                }
                false
            }
        }
        sendCore.layoutParams = FrameLayout.LayoutParams(c.dp(32f), c.dp(32f), Gravity.CENTER)
        arrowIcon.apply { text = "↑"; contentDescription = "发送"; setMonoStyle(15f, 700, T.color.onAccent); gravity = Gravity.CENTER }
        stopIcon.apply { text = "■"; contentDescription = "停止"; setMonoStyle(13f, 700, T.color.accent); gravity = Gravity.CENTER; alpha = 0f }
        sendCore.addView(arrowIcon, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        sendCore.addView(stopIcon, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        sendButton.addView(sendCore)
        toolRow.addView(sendButton, LayoutParams(c.dp(44f), c.dp(44f)).apply { marginStart = c.dp(3f) })
        card.addV(toolRow)
        addV(card)
        applySendMode(SendMode.DISABLED)
    }
    private fun popLp(): LayoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
        marginStart = c.dp(T.space.m); marginEnd = c.dp(T.space.m); bottomMargin = c.dp(6f) // spec §5.2 左右 12 距卡片 6
    }
    private fun buildPopShell(): LinearLayout = LinearLayout(c).apply {
        orientation = VERTICAL; setPadding(c.dp(T.space.s), c.dp(T.space.s), c.dp(T.space.s), c.dp(T.space.s))
        background = rounded(c.color(T.color.surface), c.dp(T.radius.card).toFloat(), strokePx = c.hairline(), strokeColor = c.color(T.color.line))
        visibility = GONE
    }
    private fun toolChip(text0: String, accent: Boolean, onClick: () -> Unit): TextView = TextView(c).apply {
        text = text0; maxLines = 1; gravity = Gravity.CENTER
        setMonoStyle(11f, 500, if (accent) T.color.accent else T.color.ink2)
        setPadding(c.dp(6f), c.dp(4f), c.dp(6f), c.dp(4f))
        background = chipBg(c, if (accent) T.color.line else T.color.line2, T.color.highlight, 3f)
        isClickable = true; contentDescription = text0; setOnClickListener { onClick() }
    }
    fun attachHost(host: FrameLayout) { sheetHost = host }
    fun isSheetOpen(): Boolean = sheetOpen
    fun sheetHeightPx(): Int = sheetPanel?.height ?: 0
    fun focusInput() {
        input.requestFocus(); input.setSelection(input.text.length)
        (context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)?.showSoftInput(input, 0)
    }
    fun text(): String = input.text?.toString() ?: ""
    fun setInput(text: String, cursorAtEnd: Boolean = true) {
        suppressWatcher = true; input.setText(text); if (cursorAtEnd) input.setSelection(input.text.length); suppressWatcher = false
        boundState?.input = text
        applySendMode(sendMode(boundState?.busy ?: false, boundState?.configured ?: true, text))
    }
    fun closeSheet() {
        closePopOnly()
        if (currentSheet == PromptSheet.MODEL || currentSheet == PromptSheet.EFFORT) { boundState?.sheet = PromptSheet.NONE; closeSheetOverlay(true) }
        else boundState?.sheet = PromptSheet.NONE
    }
    fun render(s: PromptUiState, books: List<BookRef>, commands: List<CmdRef>, models: List<ModelOption>) {
        boundState = s; this.books = books; this.commands = commands; this.models = models
        toolModel.text = s.modelLabel.ifEmpty { "选择模型" }
        toolModel.setTextColor(c.color(if (s.modelLabel.isEmpty()) T.color.ink3 else T.color.accent))
        toolEffort.text = "${s.effortLabel.ifEmpty { "中" }} ⌄"
        if (text() != s.input) { suppressWatcher = true; input.setText(s.input); input.setSelection(s.input.length); suppressWatcher = false }
        applySendMode(sendMode(s.busy, s.configured, text()))
        val wantPop = if (s.sheet == PromptSheet.AT || s.sheet == PromptSheet.SLASH || s.sheet == PromptSheet.QUICK) s.sheet else PromptSheet.NONE
        if (wantPop == PromptSheet.NONE) {
            if (activePop != PromptSheet.NONE) { activePop = PromptSheet.NONE; activeTrigger = null; hidePops() }
        } else {
            if (currentSheet == PromptSheet.MODEL || currentSheet == PromptSheet.EFFORT) closeSheetOverlay(false)
            if (activePop != wantPop) { activePop = wantPop; activeTrigger = detectTrigger(text(), cursor()); lastPopQuery = activeTrigger?.query; lastPopKey = null }
            renderActivePop()
        }
        val wantSheet = if (s.sheet == PromptSheet.MODEL || s.sheet == PromptSheet.EFFORT) s.sheet else PromptSheet.NONE
        if (wantSheet == PromptSheet.NONE) { if (currentSheet != PromptSheet.NONE) closeSheetOverlay(true) }
        else {
            if (activePop != PromptSheet.NONE) { activePop = PromptSheet.NONE; activeTrigger = null; hidePops() }
            if (currentSheet != wantSheet) { if (currentSheet != PromptSheet.NONE) closeSheetOverlay(false); openSheetOverlay(wantSheet, s) }
            renderSheetContent(wantSheet, s)
        }
    }
    /* 发送键四态（spec §3.1） */
    private fun applySendMode(mode: SendMode) {
        if (lastSendMode == mode) return
        lastSendMode = mode
        val showStop = mode == SendMode.STOP
        val bg = when (mode) { SendMode.DISABLED -> T.color.surface2; SendMode.STOP -> T.color.surface3; else -> T.color.accent }
        val stroke = when (mode) { SendMode.DISABLED -> T.color.line2; SendMode.STOP -> T.color.accent; else -> 0 }
        sendCore.background = rounded(c.color(bg), c.dp(5f).toFloat(), // spec §5.2 发送键圆角 5
            strokePx = if (stroke != 0) c.hairline() else 0, strokeColor = if (stroke != 0) c.color(stroke) else 0)
        sendCore.elevation = if (mode == SendMode.SEND || mode == SendMode.QUEUE) c.dp(4f).toFloat() else 0f
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            sendCore.outlineSpotShadowColor = c.color(T.color.accent)
            sendCore.outlineAmbientShadowColor = c.color(T.color.glow)
        }
        arrowIcon.setTextColor(c.color(if (mode == SendMode.DISABLED) T.color.ink3 else T.color.onAccent))
        arrowIcon.isEnabled = mode != SendMode.DISABLED
        val dur = c.motionDuration(160L)
        arrowIcon.animate().alpha(if (showStop) 0f else 1f).setDuration(dur).start()
        stopIcon.animate().alpha(if (showStop) 1f else 0f).setDuration(dur).start()
        sendButton.isClickable = mode != SendMode.DISABLED; sendButton.isEnabled = mode != SendMode.DISABLED
        sendButton.contentDescription = if (showStop) "停止" else "发送"
    }
    private fun performSendClick() {
        val s = boundState
        when (sendMode(s?.busy ?: false, s?.configured ?: true, text())) {
            SendMode.STOP -> listener?.onStop()
            SendMode.SEND, SendMode.QUEUE -> { val t = text().trim(); if (t.isNotEmpty()) listener?.onSend(t) }
            SendMode.DISABLED -> {}
        }
    }
    private fun topContainer(): ViewGroup =
        (rootView?.findViewById<View>(android.R.id.content) as? ViewGroup) ?: this
    private fun showComingSoon() {
        val msg = "即将支持"
        if (sheetOpen) Toast.show(topContainer(), msg, sheetHeightPx() + c.dp(12f))
        else Toast.show(sheetHost ?: (rootView as? ViewGroup) ?: this, msg)
    }
    /* 输入 / 触发词（spec §3.6） */
    private fun cursor(): Int = input.selectionStart.let { if (it < 0) input.text?.length ?: 0 else it }
    private fun handleTextChanged(t: String, cur: Int) {
        boundState?.input = t
        val trig = detectTrigger(t, cur)
        if (trig != null) {
            val next = if (trig.kind == TriggerKind.AT) PromptSheet.AT else PromptSheet.SLASH
            val queryChanged = activePop != next || lastPopQuery != trig.query
            activeTrigger = trig; activePop = next; lastPopQuery = trig.query; boundState?.sheet = next
            if (queryChanged) { boundState?.selectedIndex = 0; lastPopKey = null }
            renderActivePop()
        } else if (activePop == PromptSheet.AT || activePop == PromptSheet.SLASH || activePop == PromptSheet.QUICK) closePopOnly()
        applySendMode(sendMode(boundState?.busy ?: false, boundState?.configured ?: true, t))
        listener?.onInputChanged(t)
    }
    private fun onSymbolClick(kind: TriggerKind) {
        val trig = detectTrigger(text(), cursor())
        if (trig == null || trig.kind != kind) insertTriggerChar(if (kind == TriggerKind.AT) '@' else '/')
        input.requestFocus()
        if (kind == TriggerKind.AT) listener?.onAtClick() else listener?.onSlashClick()
    }
    private fun insertTriggerChar(ch: Char) {
        val t = text(); val cur = cursor()
        val needSpace = cur > 0 && !t[cur - 1].isWhitespace()
        val ins = (if (needSpace) " " else "") + ch
        suppressWatcher = true; input.text.insert(cur, ins); input.setSelection(cur + ins.length); suppressWatcher = false
        handleTextChanged(text(), cur + ins.length)
    }
    private fun onInputKey(code: Int, ev: KeyEvent): Boolean {
        if (ev.action != KeyEvent.ACTION_DOWN) return false
        val popOpen = activePop == PromptSheet.AT || activePop == PromptSheet.SLASH
        return when (code) {
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER ->
                if (ev.isShiftPressed) false else { if (popOpen) pickCurrentPop() else performSendClick(); true }
            KeyEvent.KEYCODE_DPAD_UP -> if (popOpen) { movePopSelected(-1); true } else false
            KeyEvent.KEYCODE_DPAD_DOWN -> if (popOpen) { movePopSelected(1); true } else false
            KeyEvent.KEYCODE_ESCAPE -> closeTop()
            else -> false
        }
    }
    private fun closeTop(): Boolean {
        if (activePop != PromptSheet.NONE) { closePopOnly(); return true }
        if (currentSheet == PromptSheet.MODEL || currentSheet == PromptSheet.EFFORT) { closeSheet(); return true }
        return false
    }
    /* 补全 / 快捷弹层 */
    private fun toggleQuick() {
        if (activePop == PromptSheet.QUICK) closePopOnly()
        else {
            if (currentSheet == PromptSheet.MODEL || currentSheet == PromptSheet.EFFORT) closeSheetOverlay(false)
            activePop = PromptSheet.QUICK; activeTrigger = null; lastPopQuery = null; lastPopKey = null
            boundState?.sheet = PromptSheet.QUICK; boundState?.selectedIndex = 0
            hidePops(); quickPop.visibility = VISIBLE; renderActivePop()
        }
        input.requestFocus()
    }
    private fun closePopOnly() {
        activePop = PromptSheet.NONE; activeTrigger = null; lastPopQuery = null; lastPopKey = null
        hidePops(); boundState?.sheet = PromptSheet.NONE; boundState?.selectedIndex = 0
    }
    private fun hidePops() { quickPop.visibility = GONE; atPop.visibility = GONE; slashPop.visibility = GONE }
    private fun activePopContainer(): LinearLayout? = when (activePop) {
        PromptSheet.QUICK -> quickPop; PromptSheet.AT -> atPop; PromptSheet.SLASH -> slashPop; else -> null
    }
    private fun renderActivePop() {
        val box = activePopContainer() ?: return
        hidePops(); box.visibility = VISIBLE
        val s = boundState; val sel = s?.selectedIndex ?: 0
        val trig = if (activePop == PromptSheet.QUICK) null else (detectTrigger(text(), cursor()) ?: activeTrigger)
        val query = trig?.query ?: ""
        if (activePop != PromptSheet.QUICK) activeTrigger = trig
        val at = filterBooks(books, query); val sl = filterCommands(commands, query)
        val count = when (activePop) { PromptSheet.AT -> at.size; PromptSheet.SLASH -> sl.size; else -> 3 }
        val clamped = if (count <= 0) 0 else sel.coerceIn(0, count - 1)
        if (clamped != sel) s?.selectedIndex = clamped
        val key = "$activePop|$query|$clamped|${books.size}|${books.hashCode()}|${commands.size}|${commands.hashCode()}"
        if (key == lastPopKey) return
        lastPopKey = key; box.removeAllViews()
        if (activePop == PromptSheet.QUICK) {
            fun quickRow(name: String, meta: String, onClick: () -> Unit) {
                val row = LinearLayout(c).apply {
                    orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    setPadding(c.dp(8f), c.dp(9f), c.dp(8f), c.dp(9f)); background = rowBg(c, false, 4f)
                    isClickable = true; contentDescription = name; setOnClickListener { onClick() }
                }
                row.addV(c.tv(name, 12f, 400, T.color.ink), 0, LayoutParams.WRAP_CONTENT, 0, 0)
                (row.getChildAt(0).layoutParams as LayoutParams).weight = 1f
                row.addV(c.tv(meta, 10f, 400, T.color.ink3), LayoutParams.WRAP_CONTENT)
                box.addV(row, mt = if (box.childCount == 0) 0 else c.dp(5f))
            }
            quickRow("引用书目", "@") { closePopOnly(); insertTriggerChar('@'); listener?.onQuickPick(QuickKind.AT) }
            quickRow("命令", "/") { closePopOnly(); insertTriggerChar('/'); listener?.onQuickPick(QuickKind.SLASH) }
            quickRow("附件", "即将支持") { closePopOnly(); listener?.onQuickPick(QuickKind.ATTACH) }
            return
        }
        val head = LinearLayout(c).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addV(c.tv(if (activePop == PromptSheet.AT) "// 引用书目" else "// 命令", 11f, 700, T.color.accent).apply { letterSpacing = T.track.section },
            0, LayoutParams.WRAP_CONTENT, 0, 0)
        (head.getChildAt(0).layoutParams as LayoutParams).weight = 1f
        head.addV(c.tv(if (activePop == PromptSheet.AT) "知识库 · ${books.size} 本" else "选中后补参数", 10f, 400, T.color.ink3).apply { gravity = Gravity.END },
            LayoutParams.WRAP_CONTENT)
        box.addV(head, mt = 0); (head.layoutParams as LayoutParams).bottomMargin = c.dp(5f)
        val emptyText = when {
            activePop == PromptSheet.AT && books.isEmpty() -> "知识库还没有导入书"
            activePop == PromptSheet.AT && at.isEmpty() -> "没有匹配的书"
            activePop == PromptSheet.SLASH && sl.isEmpty() -> "没有匹配的命令"
            else -> ""
        }
        if (emptyText.isNotEmpty()) {
            box.addV(c.tv(emptyText, 12f, 400, T.color.ink3).apply { setPadding(c.dp(4f), c.dp(10f), c.dp(4f), c.dp(10f)) })
        } else {
            val scroll = CapScrollView(c, c.dp(224f)); val rows = LinearLayout(c).apply { orientation = VERTICAL }
            var selectedRow: View? = null
            val n = if (activePop == PromptSheet.AT) at.size else sl.size
            for (i in 0 until n) {
                val selected = i == clamped
                val row = LinearLayout(c).apply {
                    orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    setPadding(c.dp(8f), c.dp(9f), c.dp(8f), c.dp(9f)); background = rowBg(c, selected, 4f)
                    isClickable = true; contentDescription = "选项 ${i + 1}"
                    setOnClickListener { boundState?.selectedIndex = i; renderActivePop(); pickCurrentPop() }
                }
                if (selected) selectedRow = row
                row.addV(c.tv(String.format(java.util.Locale.US, "%02d", i + 1), 10f, 400, T.color.ink3), c.dp(18f))
                val nm: String; val meta: String
                if (activePop == PromptSheet.AT) { nm = "《${at[i].title}》"; meta = "${at[i].chapters} 章" }
                else {
                    nm = sl[i].label
                    meta = when (sl[i].cmd) { "查账" -> "按条件查本账本"; "搜书" -> "在知识库里检索"; "记账" -> "确认卡记一笔"; else -> sl[i].hint }
                }
                row.addV(c.tv(nm, 12f, 400, if (selected) T.color.accent else T.color.ink).apply {
                    maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                }, 0, LayoutParams.WRAP_CONTENT, 0, 0)
                (row.getChildAt(row.childCount - 1).layoutParams as LayoutParams).apply { weight = 1f; marginEnd = c.dp(6f) }
                row.addV(c.tv(meta, 10f, 400, T.color.ink3), LayoutParams.WRAP_CONTENT)
                rows.addV(row, mt = if (i == 0) 0 else c.dp(5f))
            }
            scroll.addView(rows, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            box.addV(scroll)
            scroll.post {
                val r = selectedRow ?: return@post
                if (r.top < scroll.scrollY) scroll.scrollTo(0, r.top)
                else if (r.bottom > scroll.scrollY + scroll.height) scroll.scrollTo(0, r.bottom - scroll.height)
            }
        }
        val foot = LinearLayout(c).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, c.dp(6f), 0, 0) }
        fun kbd(t: String): TextView = c.tv(t, 9f, 500, T.color.ink3).apply {
            setPadding(c.dp(4f), c.dp(1f), c.dp(4f), c.dp(1f)); background = chipBg(c, T.color.line2, T.color.highlight, 2f)
        }
        foot.addV(kbd("↑↓"), LayoutParams.WRAP_CONTENT)
        foot.addV(c.tv("选择", 9f, 400, T.color.ink3), LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, c.dp(4f)).also {
            (foot.getChildAt(foot.childCount - 1).layoutParams as LayoutParams).marginEnd = c.dp(8f)
        }
        foot.addV(kbd("Enter"), LayoutParams.WRAP_CONTENT)
        foot.addV(c.tv(if (activePop == PromptSheet.AT) "插入" else "填入", 9f, 400, T.color.ink3), LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, c.dp(4f)).also {
            (foot.getChildAt(foot.childCount - 1).layoutParams as LayoutParams).marginEnd = c.dp(8f)
        }
        foot.addV(kbd("Esc"), LayoutParams.WRAP_CONTENT)
        foot.addV(c.tv("关闭", 9f, 400, T.color.ink3), LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, c.dp(4f))
        box.addV(foot)
    }
    private fun movePopSelected(delta: Int) {
        val s = boundState ?: return
        val query = (detectTrigger(text(), cursor()) ?: activeTrigger)?.query ?: ""
        val count = when (activePop) {
            PromptSheet.AT -> filterBooks(books, query).size
            PromptSheet.SLASH -> filterCommands(commands, query).size
            else -> 0
        }
        s.moveSelection(delta, count); lastPopKey = null; renderActivePop()
    }
    private fun pickCurrentPop() {
        val sheet = activePop
        if (sheet != PromptSheet.AT && sheet != PromptSheet.SLASH) return
        val trig = detectTrigger(text(), cursor()) ?: activeTrigger
        val query = trig?.query ?: ""
        val list = if (sheet == PromptSheet.AT) filterBooks(books, query) else filterCommands(commands, query)
        if (list.isEmpty()) { closePopOnly(); return } // 无匹配时 Enter 不发送、只关弹层
        val idx = (boundState?.selectedIndex ?: 0).coerceIn(0, list.size - 1)
        val rep = if (sheet == PromptSheet.AT) "@${(list[idx] as BookRef).title}" else (list[idx] as CmdRef).label
        val t = text(); val cur = cursor()
        val (nt, nc) = if (trig != null) applyPick(t, cur, trig, rep) else {
            val ins = if (rep.endsWith(" ")) rep else "$rep "
            (t.substring(0, cur) + ins + t.substring(cur)) to (cur + ins.length)
        }
        suppressWatcher = true; input.setText(nt); input.setSelection(nc); suppressWatcher = false
        closePopOnly(); boundState?.input = nt
        applySendMode(sendMode(boundState?.busy ?: false, boundState?.configured ?: true, nt))
        listener?.onInputChanged(nt); input.requestFocus()
    }
    /* 模型 / 强度底部弹层 */
    private fun ensureSheetOverlay() {
        if (sheetOverlay != null) return
        val host = sheetHost ?: return
        val overlay = FrameLayout(c).apply { visibility = View.GONE }
        val backdrop = View(c).apply {
            setBackgroundColor(c.color(T.color.scrim)); alpha = 0f; contentDescription = "关闭弹层"
            setOnClickListener { dismissSheetFromView() }
        }
        overlay.addView(backdrop, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        val panel = LinearLayout(c).apply {
            orientation = VERTICAL // spec §5.2：仅上圆角 10、surface 底、顶 1dp line、内边距 10/12/14
            background = rounded(c.color(T.color.surface), c.dp(10f).toFloat(), topOnly = true,
                strokePx = c.hairline(), strokeColor = c.color(T.color.line))
            setPadding(c.dp(T.space.m), c.dp(10f), c.dp(T.space.m), c.dp(14f) + host.insetBottom())
        }
        val dragArea = LinearLayout(c).apply { orientation = VERTICAL }
        dragArea.addV(View(c).apply { background = rounded(c.color(T.color.sep), c.dp(T.radius.xs).toFloat()) },
            c.dp(34f), c.dp(3f)).also { (dragArea.getChildAt(0).layoutParams as LayoutParams).gravity = Gravity.CENTER_HORIZONTAL }
        val head = LinearLayout(c).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, c.dp(T.space.s), 0, c.dp(T.space.s)) }
        val title = c.tv("", 13f, 700, T.color.ink)
        val sub = c.tv("", 10f, 400, T.color.ink3).apply { gravity = Gravity.END; maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        head.addV(title, LayoutParams.WRAP_CONTENT)
        head.addV(sub, 0, LayoutParams.WRAP_CONTENT, c.dp(T.space.s)); (head.getChildAt(1).layoutParams as LayoutParams).weight = 1f
        dragArea.addV(head); panel.addV(dragArea)
        val body = LinearLayout(c).apply { orientation = VERTICAL }
        panel.addV(body)
        overlay.addView(panel, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        attachDrag(dragArea, panel, backdrop)
        sheetOverlay = overlay; sheetBackdrop = backdrop; sheetPanel = panel; sheetTitle = title; sheetSub = sub; sheetBody = body
    }
    private fun attachDrag(zone: View, panel: LinearLayout, backdrop: View) {
        var downY = 0f; var downX = 0f; var dragging = false
        zone.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downY = ev.rawY; downX = ev.rawX; dragging = false }
                MotionEvent.ACTION_MOVE -> {
                    val dy = ev.rawY - downY; val dx = ev.rawX - downX
                    if (!dragging && dy > c.dp(T.gesture.slop) && abs(dy) > abs(dx)) dragging = true
                    if (dragging) {
                        panel.translationY = maxOf(0f, dy)
                        backdrop.alpha = 1f - minOf(1f, maxOf(0f, dy) / panel.height.coerceAtLeast(1) * 0.75f)
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (dragging) {
                    val dy = maxOf(0f, ev.rawY - downY); val h = panel.height.coerceAtLeast(1).toFloat()
                    dragging = false
                    if (dy > h * 0.30f) dismissSheetFromView() else {
                        val dur = c.motionDuration(T.motion.sheet)
                        panel.animate().translationY(0f).setDuration(dur).setInterpolator(c.spring()).start()
                        backdrop.animate().alpha(1f).setDuration(dur).setInterpolator(c.spring()).start()
                    }
                }
            }
            true
        }
    }
    private fun bottomInsetOf(v: View): Int =
        if (android.os.Build.VERSION.SDK_INT >= 30)
            v.rootWindowInsets?.getInsets(android.view.WindowInsets.Type.systemBars())?.bottom ?: 0
        else @Suppress("DEPRECATION") (v.rootWindowInsets?.systemWindowInsetBottom ?: 0)
    /** R2-M3：弹层挂到 root（content 的直接子 View）中确认卡层之前，保证确认卡永远在弹层之上。 */
    private fun sheetContainer(host: FrameLayout): ViewGroup {
        val content = host.rootView?.findViewById<View>(android.R.id.content) as? ViewGroup ?: return host
        var v: View = host
        while (v.parent is ViewGroup && v.parent !== content) v = v.parent as ViewGroup
        return v as? ViewGroup ?: host
    }
    private fun openSheetOverlay(sheet: PromptSheet, s: PromptUiState) {
        val host = sheetHost ?: return
        ensureSheetOverlay()
        val ov = sheetOverlay ?: return; val panel = sheetPanel ?: return; val backdrop = sheetBackdrop ?: return
        currentSheet = sheet
        buildSheetContent(sheet, s); renderSheetContent(sheet, s)
        val container = sheetContainer(host)
        if (ov.parent !== container) {
            (ov.parent as? ViewGroup)?.removeView(ov)
            val confirm = container.findViewWithTag<View>("confirmCenterLayer")
            val at = if (confirm != null && confirm.parent === container) container.indexOfChild(confirm) else container.childCount
            container.addView(ov, at, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        }
        val bottomInset = bottomInsetOf(container)
        panel.setPadding(panel.paddingLeft, panel.paddingTop, panel.paddingRight, c.dp(14f) + bottomInset)
        ov.visibility = View.VISIBLE
        val wasOpen = sheetOpen
        sheetOpen = true
        if (!wasOpen) TabBarOverlay.sheetShown()
        input.clearFocus()
        (context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)?.hideSoftInputFromWindow(input.windowToken, 0)
        panel.animate().cancel(); backdrop.animate().cancel()
        val dur = c.motionDuration(T.motion.sheet)
        if (dur == 0L) { backdrop.alpha = 1f; panel.translationY = 0f }
        else {
            backdrop.alpha = 0f; panel.translationY = container.height.coerceAtLeast(1).toFloat() * 0.4f
            panel.post {
                if (currentSheet != sheet) return@post
                panel.translationY = panel.height.coerceAtLeast(1).toFloat()
                panel.animate().translationY(0f).setDuration(dur).setInterpolator(c.spring()).start()
                backdrop.animate().alpha(1f).setDuration(dur).setInterpolator(c.spring()).start()
            }
        }
    }
    private fun closeSheetOverlay(animate: Boolean) {
        if (currentSheet == PromptSheet.NONE && !sheetOpen) return
        val wasOpen = sheetOpen
        currentSheet = PromptSheet.NONE; sheetOpen = false
        if (wasOpen) TabBarOverlay.sheetDismissed()
        val ov = sheetOverlay ?: return; val panel = sheetPanel ?: return; val backdrop = sheetBackdrop ?: return
        panel.animate().cancel(); backdrop.animate().cancel()
        val dur = if (animate) c.motionDuration(T.motion.sheet) else 0L
        if (dur == 0L) { panel.translationY = 0f; backdrop.alpha = 0f; ov.visibility = View.GONE }
        else {
            panel.animate().translationY(panel.height.coerceAtLeast(1).toFloat()).setDuration(dur).setInterpolator(c.spring()).start()
            backdrop.animate().alpha(0f).setDuration(dur).setInterpolator(c.spring())
                .withEndAction { if (currentSheet == PromptSheet.NONE) ov.visibility = View.GONE }.start()
        }
    }
    private fun dismissSheetFromView() { boundState?.sheet = PromptSheet.NONE; closeSheetOverlay(true) }
    private fun buildSheetContent(sheet: PromptSheet, s: PromptUiState) {
        val body = sheetBody ?: return
        if (sheetContentType == sheet) return
        sheetContentType = sheet; body.removeAllViews()
        modelScroll = null; modelListBox = null; modelEmpty = null; pullBtn = null; modelNote = null
        effBig = null; effEn = null; effRail = null; effLabels.clear(); lastModelKey = null
        if (sheet == PromptSheet.MODEL) {
            val scroll = CapScrollView(c, (resources.displayMetrics.heightPixels * 0.5f).toInt())
            val listBox = LinearLayout(c).apply { orientation = VERTICAL }
            scroll.addView(listBox, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            body.addV(scroll)
            val empty = c.tv("", 12f, 400, T.color.ink3).apply {
                setLineSpacing(0f, 1.5f); setPadding(c.dp(4f), c.dp(12f), c.dp(4f), c.dp(12f))
            }
            body.addV(empty)
            val foot = LinearLayout(c).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, c.dp(T.space.s), 0, 0) }
            val btn = c.tv("拉取模型", 11f, 500, T.color.accent).apply {
                setPadding(c.dp(12f), c.dp(7f), c.dp(12f), c.dp(7f))
                background = chipBg(c, T.color.line, T.color.highlight, 3f)
                isClickable = true; contentDescription = "拉取模型"
                setOnClickListener { if (boundState?.pulling != true) listener?.onPullModels() }
            }
            val note = c.tv("", 10f, 400, T.color.ink3).apply { gravity = Gravity.END; maxLines = 2 }
            foot.addV(btn, LayoutParams.WRAP_CONTENT)
            foot.addV(note, 0, LayoutParams.WRAP_CONTENT, c.dp(T.space.s)); (foot.getChildAt(1).layoutParams as LayoutParams).weight = 1f
            body.addV(foot)
            modelScroll = scroll; modelListBox = listBox; modelEmpty = empty; pullBtn = btn; modelNote = note
        } else if (sheet == PromptSheet.EFFORT) {
            val valRow = LinearLayout(c).apply {
                orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, c.dp(T.space.xs), 0, c.dp(T.space.xs))
            }
            val big = GradientTextView(c).apply {
                setMonoStyle(26f, 700, T.color.accent)
                setShadowLayer(c.dp(T.space.s).toFloat(), 0f, 0f, c.color(T.color.glow))
            }
            val en = c.tv("", 10f, 400, T.color.ink3).apply { letterSpacing = T.track.section }
            valRow.addV(big, LayoutParams.WRAP_CONTENT)
            valRow.addV(en, LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, c.dp(T.space.s))
            body.addV(valRow)
            val rail = EffortRail(c).apply { onChange = { lvl -> if (lvl != effDraft) { effDraft = lvl; boundState?.effortDraft = lvl; listener?.onPickEffort(lvl.key) } } }
            body.addV(rail, mt = c.dp(T.space.s)).also { (rail.layoutParams as LayoutParams).height = c.dp(36f) }
            val labels = LinearLayout(c).apply { orientation = HORIZONTAL }
            for (lvl in EffortLevel.ORDER) {
                val tv = c.tv(lvl.label, 10f, 500, T.color.ink3).apply {
                    gravity = Gravity.CENTER; isClickable = true; contentDescription = lvl.label; setPadding(0, c.dp(4f), 0, c.dp(4f))
                    setOnClickListener { if (lvl != effDraft) { effDraft = lvl; boundState?.effortDraft = lvl; listener?.onPickEffort(lvl.key) } }
                }
                labels.addView(tv, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)); effLabels.add(tv)
            }
            body.addV(labels, mt = c.dp(2f))
            body.addV(View(c).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.LINE; setStroke(c.hairline(), c.color(T.color.sep), c.dp(4f).toFloat(), c.dp(3f).toFloat())
                }
            }, h = c.hairline(), mt = c.dp(6f))
            body.addV(c.tv("默认档位在「设置 · 模型配置」里按配置各存一份。\n这里改的是本会话，重开 app 回到同一会话仍保持。",
                10f, 400, T.color.ink3).apply { setLineSpacing(0f, 1.5f); setPadding(0, c.dp(6f), 0, 0) })
            effBig = big; effEn = en; effRail = rail
        }
    }
    private fun renderSheetContent(sheet: PromptSheet, s: PromptUiState) {
        sheetTitle?.text = if (sheet == PromptSheet.MODEL) "选择模型" else "思考强度"
        sheetSub?.text = if (sheet == PromptSheet.MODEL) {
            if (s.configName.isBlank()) "当前配置" else "当前配置 · ${s.configName}"
        } else "按当前配置自动适配协议"
        if (sheet == PromptSheet.MODEL) {
            val empty = models.isEmpty()
            modelScroll?.visibility = if (empty) View.GONE else View.VISIBLE
            modelEmpty?.visibility = if (empty) View.VISIBLE else View.GONE
            if (empty) {
                modelEmpty?.text = if (s.modelZero) "这个配置没有返回可用模型" else "这个配置还没有缓存模型。\n先点下方按钮从配置拉取模型列表。"
                modelNote?.text = "拉取完成前不改动当前会话"
            } else {
                modelNote?.text = buildString {
                    append("仅当前会话生效")
                    if (s.defaultModel.isNotBlank()) append("\n新会话默认：").append(s.defaultModel)
                }
                val key = models.joinToString("|") { "${it.id}:${it.ctx}" } + "#" + s.modelLabel
                if (key != lastModelKey) {
                    lastModelKey = key
                    val box = modelListBox ?: return
                    box.removeAllViews()
                    for ((i, m) in models.withIndex()) {
                        val selected = m.id == s.modelLabel
                        val row = LinearLayout(c).apply {
                            orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                            setPadding(c.dp(8f), c.dp(9f), c.dp(8f), c.dp(9f)); background = rowBg(c, selected, 4f)
                            isClickable = true; contentDescription = m.id; setOnClickListener { listener?.onPickModel(m.id) }
                        }
                        row.addV(c.tv(if (selected) "●" else "○", 10f, 400, if (selected) T.color.accent else T.color.ink3), c.dp(16f))
                        row.addV(c.tv(m.id, 12f, 400, if (selected) T.color.accent else T.color.ink).apply {
                            maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                        }, 0, LayoutParams.WRAP_CONTENT, 0, 0)
                        (row.getChildAt(row.childCount - 1).layoutParams as LayoutParams).apply { weight = 1f; marginEnd = c.dp(6f) }
                        if (m.ctx > 0) row.addV(c.tv(if (m.ctx >= 1000) "${m.ctx / 1000}K" else m.ctx.toString(), 10f, 400, T.color.ink3), LayoutParams.WRAP_CONTENT)
                        box.addV(row, mt = if (i == 0) 0 else c.dp(6f))
                    }
                }
            }
            val pulling = s.pulling
            pullBtn?.apply {
                text = if (pulling) "拉取中…" else "拉取模型"; isEnabled = !pulling
                alpha = if (pulling) 0.4f else 1f; isClickable = !pulling
            }
        } else if (sheet == PromptSheet.EFFORT) {
            val lvl = s.effortDraft ?: EffortLevel.parse(s.effortLabel) ?: EffortLevel.MEDIUM
            effDraft = lvl
            effBig?.apply { text = effortLabel(lvl); gradientMax = lvl == EffortLevel.MAX; setTextColor(c.color(T.color.accent)); refreshShader() }
            effEn?.text = "[ ${effortEn(lvl)} ]"
            effRail?.setLevel(lvl)
            for ((i, tv) in effLabels.withIndex()) tv.setTextColor(c.color(if (i <= lvl.ordinal) T.color.accent else T.color.ink3))
        }
    }
    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        backReg.cancel()
        /* R2-B1：不要在此同步对父容器 removeView（Activity recreate 时 content 正在遍历 detach 子 View，
           会触发 ViewGroup.dispatchDetachedFromWindow NPE）；旧 overlay 随旧 content 销毁，这里只清引用。 */
        if (sheetOpen) { sheetOpen = false; currentSheet = PromptSheet.NONE; TabBarOverlay.sheetDismissed() }
        sheetOverlay?.visibility = View.GONE
        sheetContentType = PromptSheet.NONE
        sheetOverlay = null; sheetBackdrop = null; sheetPanel = null; sheetTitle = null; sheetSub = null; sheetBody = null
        modelScroll = null; modelListBox = null; modelEmpty = null; pullBtn = null; modelNote = null
        effBig = null; effEn = null; effRail = null; effLabels.clear(); lastModelKey = null
    }
}
