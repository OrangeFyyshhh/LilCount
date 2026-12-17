package com.orangefish.lilcount.ui.pages
import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.orangefish.lilcount.ui.Money
import com.orangefish.lilcount.ui.T
import com.orangefish.lilcount.ui.applyFont
import com.orangefish.lilcount.ui.color
import com.orangefish.lilcount.ui.dp
import com.orangefish.lilcount.ui.hairline
import com.orangefish.lilcount.ui.rounded
import com.orangefish.lilcount.ui.sp
import org.json.JSONObject
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
/** 统计页的输入记录（只读快照，金额为分）。 */
data class StatRecord(val ts: Long, val cents: Long, val kind: String, val cat: String)
data class DayPoint(val dayStart: Long, val expenseCents: Long, val incomeCents: Long)
data class StatsResult(
    val points: List<DayPoint>,
    val expenseTotal: Long,
    val incomeTotal: Long,
    val count: Int,
    val maxSingle: Long,
    val streak: Int,
    val activeDays: Int,
    val categories: List<Pair<String, Long>>
) {
    val avgExpense: Long get() = if (activeDays <= 0) 0 else expenseTotal / activeDays
}
/** 纯 Kotlin 聚合（sidebar §2），便于 JVM 单测；不含 Android 依赖。 */
object StatsMath {
    fun dayStart(ts: Long): Long {
        val cal = Calendar.getInstance()
        cal.timeInMillis = ts
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }
    fun compute(records: List<StatRecord>, rangeDays: Int, now: Long): StatsResult {
        val days = rangeDays.coerceIn(1, 365)
        val today = dayStart(now)
        val cal = Calendar.getInstance()
        val starts = ArrayList<Long>(days)
        for (i in 0 until days) {
            cal.timeInMillis = today
            cal.add(Calendar.DAY_OF_YEAR, -(days - 1 - i))
            starts.add(cal.timeInMillis)
        }
        val exp = HashMap<Long, Long>()
        val inc = HashMap<Long, Long>()
        val cats = HashMap<String, Long>()
        var count = 0
        var maxSingle = 0L
        for (r in records) {
            val d = dayStart(r.ts)
            if (!starts.contains(d)) continue
            when (r.kind) {
                "income" -> inc[d] = (inc[d] ?: 0L) + r.cents
                "expense" -> {
                    exp[d] = (exp[d] ?: 0L) + r.cents
                    count++
                    if (r.cents > maxSingle) maxSingle = r.cents
                    cats[r.cat] = (cats[r.cat] ?: 0L) + r.cents
                }
                else -> { /* 存钱不进统计（sidebar §2 口径） */ }
            }
        }
        val points = starts.map { DayPoint(it, exp[it] ?: 0L, inc[it] ?: 0L) }
        var streak = 0
        var cursor = today
        while (true) {
            if ((exp[cursor] ?: 0L) > 0L) {
                streak++
                cal.timeInMillis = cursor
                cal.add(Calendar.DAY_OF_YEAR, -1)
                cursor = cal.timeInMillis
            } else break
        }
        val expenseTotal = points.sumOf { it.expenseCents }
        val incomeTotal = points.sumOf { it.incomeCents }
        val active = points.count { it.expenseCents > 0L }
        val sortedCats = cats.entries.sortedByDescending { it.value }.map { it.key to it.value }
        return StatsResult(points, expenseTotal, incomeTotal, count, maxSingle, streak, active, sortedCats)
    }
    fun shortMoney(cents: Long): String {
        val yuan = cents / 100.0
        return when {
            abs(yuan) >= 10000 -> String.format(Locale.US, "%.1f万", yuan / 10000)
            abs(yuan) >= 1000 -> String.format(Locale.US, "%.0f", yuan)
            else -> String.format(Locale.US, "%.0f", yuan)
        }
    }
}
/** 统计页：区间切换 + 主卡 + 收支双轴折线 + 指标行 + 分类占比（sidebar §2）。 */
class StatsPage(context: Context, deps: SidebarDeps) : SidebarPage(context, deps, "统计") {
    private var rangeDays = 30
    private lateinit var chart: DualLineChart
    override fun load() {
        val snap = snapshot()
        if (snap == null) {
            showError("本地数据暂时打不开") { load() }
            return
        }
        rangeDays = readRange(snap)
        val records = parseLedger(snap)
        if (records.isEmpty()) {
            showEmpty("还没有记账", "记一笔之后这里才有统计", "去记一笔") { onBack?.invoke() }
            return
        }
        val result = StatsMath.compute(records, rangeDays, System.currentTimeMillis())
        content.removeAllViews()
        showContent()
        content.addView(segmented(listOf("近 7 天", "近 30 天"), if (rangeDays == 7) 0 else 1) { i ->
            rangeDays = if (i == 0) 7 else 30
            writePrefs(JSONObject().put("statsRange", rangeDays))
            load()
        }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addCard {
            addView(tv("日均支出", T.font.caption, T.color.ink2))
            addView(amount(Money.format(result.avgExpense), T.font.display, T.color.ink))
            addView(tv(
                "日均支出 · 共 ${Money.format(result.expenseTotal)}",
                T.font.caption, T.color.ink3
            ), LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
                .apply { topMargin = c.dp(T.space.xs) })
            addView(tv(rangeLabel(result.points) + " · 支出", T.font.caption, T.color.ink3))
        }
        addCard {
            val head = LinearLayout(c).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            head.addView(tv("收支趋势", T.font.body, T.color.ink),
                LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            head.addView(legend("支出", T.color.expense))
            head.addView(legend("收入", T.color.income))
            addView(head, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            chart = DualLineChart(c).apply {
                setPoints(result.points, rangeDays)
            }
            addView(chart, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, c.dp(T.size.row * 3))
                .apply { topMargin = c.dp(T.space.m) })
        }
        addCard {
            val row = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL }
            row.addView(metric("笔数", result.count.toString()), LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            row.addView(metric("单笔最高", Money.format(result.maxSingle)), LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            row.addView(metric("连续记账", "${result.streak} 天"), LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            addView(row, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }
        if (result.categories.isNotEmpty()) {
            addCard {
                addView(tv("花在哪", T.font.body, T.color.ink))
                val maxCat = max(1L, result.categories.first().second)
                for ((cat, cents) in result.categories.take(8)) {
                    val line = LinearLayout(c).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(0, c.dp(T.space.s), 0, 0)
                    }
                    val label = LinearLayout(c).apply {
                        orientation = LinearLayout.HORIZONTAL
                    }
                    label.addView(tv(catLabel(cat), T.font.caption, T.color.ink2),
                        LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
                    label.addView(tv(Money.format(cents), T.font.caption, T.color.ink, numeric = true))
                    line.addView(label)
                    line.addView(bar(cents.toFloat() / maxCat, T.color.accent),
                        LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, c.dp(T.space.s))
                            .apply { topMargin = c.dp(T.space.xs) })
                    addView(line, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
                }
            }
        }
    }
    private fun readRange(snap: JSONObject): Int {
        val prefs = snap.optJSONObject("prefs") ?: return 30
        val v = prefs.opt("statsRange")
        val n = when (v) {
            is Number -> v.toInt()
            is String -> v.toIntOrNull() ?: 30
            else -> 30
        }
        return if (n == 7) 7 else 30
    }
    private fun parseLedger(snap: JSONObject): List<StatRecord> {
        val arr = snap.optJSONArray("ledger") ?: return emptyList()
        val out = ArrayList<StatRecord>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val ts = o.optLong("ts", 0L)
            val cents = (o.optDouble("amount", 0.0) * 100).roundToInt().toLong()
            if (ts <= 0L || cents < 0) continue
            out.add(StatRecord(ts, cents, o.optString("kind", "expense"), o.optString("cat", "")))
        }
        return out
    }
    private fun rangeLabel(points: List<DayPoint>): String {
        if (points.isEmpty()) return ""
        val cal = Calendar.getInstance()
        fun md(ts: Long): String {
            cal.timeInMillis = ts
            return "${cal.get(Calendar.MONTH) + 1}/${cal.get(Calendar.DAY_OF_MONTH)}"
        }
        return md(points.first().dayStart) + " — " + md(points.last().dayStart)
    }
    private fun metric(label: String, value: String): LinearLayout =
        LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            addView(tv(label, T.font.caption, T.color.ink3))
            addView(amount(value, T.font.num, T.color.ink).apply {
                setPadding(0, c.dp(T.space.xs), 0, 0)
            })
        }
    private fun legend(label: String, colorRes: Int): LinearLayout =
        LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(c.dp(T.space.s), 0, 0, 0)
            addView(View(c).apply { setBackground(rounded(c.color(colorRes), c.dp(T.space.xs).toFloat())) },
                LinearLayout.LayoutParams(c.dp(T.space.s), c.dp(T.space.s))
                    .apply { marginEnd = c.dp(T.space.xs) })
            addView(tv(label, T.font.micro, T.color.ink3))
        }
    private fun catLabel(key: String): String = when (key) {
        "food" -> "餐饮"
        "ride" -> "交通"
        "fun" -> "娱乐"
        "daily" -> "日用"
        "home" -> "居住"
        "shield" -> "保险"
        "chart" -> "投资"
        "wallet" -> "工资"
        "receipt" -> "其他"
        else -> if (key.isBlank()) "未分类" else key
    }
}
/** 收支双轴折线（sidebar §2）：左轴支出、右轴收入，各自归一，互不换算。 */
private class DualLineChart(context: Context) : View(context) {
    private var points: List<DayPoint> = emptyList()
    private var rangeDays = 30
    private var active = -1
    private var pinned = -1
    private var downX = 0f
    private var moved = false
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = context.dp(2f).toFloat(); strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val dashPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = context.dp(2f).toFloat() }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = context.hairline().toFloat() }
    private val areaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = context.sp(T.font.micro)
        color = context.color(T.color.ink3)
    }
    private val bubblePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.color(T.color.surface2) }
    init {
        isClickable = true
        contentDescription = "收支趋势图"
    }
    fun setPoints(list: List<DayPoint>, range: Int) {
        points = list
        rangeDays = range
        active = -1
        pinned = -1
        invalidate()
    }
    private fun padL(): Float = context.dp(T.space.xxl + T.space.s).toFloat()
    private fun padR(): Float = context.dp(T.space.xxl + T.space.s).toFloat()
    private fun padT(): Float = context.dp(T.space.l).toFloat()
    private fun padB(): Float = context.dp(T.space.xl).toFloat()
    private fun plotW(): Float = max(1f, width - padL() - padR())
    private fun plotH(): Float = max(1f, height - padT() - padB())
    private fun xOf(i: Int): Float {
        val n = points.size
        if (n <= 1) return padL() + plotW() / 2f
        return padL() + plotW() * i / (n - 1)
    }
    private fun yOf(value: Long, maxValue: Long, top: Float, h: Float): Float {
        if (maxValue <= 0L) return top + h
        return top + h * (1f - value.toFloat() / maxValue)
    }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (points.isEmpty() || width == 0) return
        val maxExp = max(1L, points.maxOf { it.expenseCents })
        val maxInc = max(1L, points.maxOf { it.incomeCents })
        val top = padT()
        val h = plotH()
        val left = padL()
        val right = width - padR()
        gridPaint.color = context.color(T.color.sep)
        gridPaint.pathEffect = DashPathEffect(floatArrayOf(context.dp(T.space.xs).toFloat(), context.dp(T.space.xs).toFloat()), 0f)
        for (g in 0..2) {
            val y = top + h * g / 2f
            canvas.drawLine(left, y, right, y, gridPaint)
            val expV = maxExp * (2 - g) / 2
            val incV = maxInc * (2 - g) / 2
            val fm = textPaint.fontMetrics
            val baseline = y - (fm.ascent + fm.descent) / 2f
            canvas.drawText(StatsMath.shortMoney(expV) + "¥", context.dp(T.space.xs).toFloat(), baseline, textPaint)
            val incText = StatsMath.shortMoney(incV) + "¥"
            canvas.drawText(incText, right + context.dp(T.space.xs) - textPaint.measureText(incText), baseline, textPaint)
        }
        val expPath = Path()
        val incPath = Path()
        val area = Path()
        for (i in points.indices) {
            val x = xOf(i)
            val ye = yOf(points[i].expenseCents, maxExp, top, h)
            val yi = yOf(points[i].incomeCents, maxInc, top, h)
            if (i == 0) {
                expPath.moveTo(x, ye)
                incPath.moveTo(x, yi)
                area.moveTo(x, top + h)
                area.lineTo(x, ye)
            } else {
                expPath.lineTo(x, ye)
                incPath.lineTo(x, yi)
                area.lineTo(x, ye)
            }
        }
        area.lineTo(xOf(points.size - 1), top + h)
        area.close()
        areaPaint.color = context.color(T.color.expense)
        areaPaint.alpha = 38
        canvas.drawPath(area, areaPaint)
        linePaint.color = context.color(T.color.expense)
        linePaint.pathEffect = null
        canvas.drawPath(expPath, linePaint)
        dashPaint.color = context.color(T.color.income)
        dashPaint.pathEffect = DashPathEffect(floatArrayOf(context.dp(T.space.s).toFloat(), context.dp(T.space.s).toFloat()), 0f)
        canvas.drawPath(incPath, dashPaint)
        if (rangeDays == 7) {
            for (i in points.indices) {
                val x = xOf(i)
                linePaint.color = context.color(T.color.expense)
                canvas.drawCircle(x, yOf(points[i].expenseCents, maxExp, top, h), context.dp(T.space.xs) / 2f, linePaint.apply { style = Paint.Style.FILL })
                dashPaint.color = context.color(T.color.income)
                canvas.drawCircle(x, yOf(points[i].incomeCents, maxInc, top, h), context.dp(T.space.xs) / 2f, dashPaint.apply { style = Paint.Style.FILL })
                linePaint.style = Paint.Style.STROKE
                dashPaint.style = Paint.Style.STROKE
            }
        }
        val idx = active
        if (idx in points.indices) {
            val x = xOf(idx)
            gridPaint.color = context.color(T.color.ink3)
            gridPaint.pathEffect = null
            canvas.drawLine(x, top, x, top + h, gridPaint)
            val ye = yOf(points[idx].expenseCents, maxExp, top, h)
            val yi = yOf(points[idx].incomeCents, maxInc, top, h)
            linePaint.color = context.color(T.color.expense)
            linePaint.style = Paint.Style.FILL
            canvas.drawCircle(x, ye, context.dp(T.space.xs) * 1.2f, linePaint)
            dashPaint.color = context.color(T.color.income)
            dashPaint.style = Paint.Style.FILL
            canvas.drawCircle(x, yi, context.dp(T.space.xs) * 1.2f, dashPaint)
            linePaint.style = Paint.Style.STROKE
            dashPaint.style = Paint.Style.STROKE
            val cal = Calendar.getInstance()
            cal.timeInMillis = points[idx].dayStart
            val date = "${cal.get(Calendar.MONTH) + 1}/${cal.get(Calendar.DAY_OF_MONTH)}"
            val l1 = date + "  支出 " + Money.format(points[idx].expenseCents)
            val l2 = "收入 " + Money.format(points[idx].incomeCents)
            val w = max(textPaint.measureText(l1), textPaint.measureText(l2)) + context.dp(T.space.m) * 2
            val bh = context.dp(T.space.xl + T.space.m).toFloat()
            val bx = (x - w / 2).coerceIn(left, right - w)
            val by = top
            canvas.drawRoundRect(bx, by, bx + w, by + bh, context.dp(T.radius.chip).toFloat(), context.dp(T.radius.chip).toFloat(), bubblePaint)
            textPaint.color = context.color(T.color.ink)
            canvas.drawText(l1, bx + context.dp(T.space.s), by + context.dp(T.space.m), textPaint)
            textPaint.color = context.color(T.color.ink2)
            canvas.drawText(l2, bx + context.dp(T.space.s), by + context.dp(T.space.m) + context.sp(T.font.caption), textPaint)
            textPaint.color = context.color(T.color.ink3)
        }
    }
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (points.isEmpty()) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                moved = false
                updateActive(event.x)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (abs(event.x - downX) > context.dp(T.gesture.slop)) moved = true
                updateActive(event.x)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!moved) {
                    pinned = if (pinned == active) -1 else active
                } else {
                    active = pinned
                }
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }
    private fun updateActive(x: Float) {
        if (points.size <= 1) {
            active = if (points.isNotEmpty()) 0 else -1
            invalidate()
            return
        }
        val t = ((x - padL()) / plotW()).coerceIn(0f, 1f)
        val idx = (t * (points.size - 1)).roundToInt()
        if (idx != active) {
            active = idx
            invalidate()
        }
    }
}
