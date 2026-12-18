package com.orangefish.lilcount.ui

import java.math.BigDecimal
import java.util.Calendar
import java.util.Locale
import kotlin.math.roundToInt

enum class LedgerMode { DAY, MONTH }

enum class LedgerKind(val id: String) {
    EXPENSE("expense"), INCOME("income"), SAVE("save");
    companion object { fun parse(raw: String?): LedgerKind? = values().firstOrNull { it.id == raw } }
}

data class Category(val id: String, val name: String, val kind: LedgerKind, val icon: String, val slot: Int)

object Categories {
    val expense = listOf(
        Category("food", "餐饮", LedgerKind.EXPENSE, "food", 0),
        Category("ride", "交通", LedgerKind.EXPENSE, "ride", 1),
        Category("fun", "好玩", LedgerKind.EXPENSE, "fun", 2),
        Category("daily", "日用", LedgerKind.EXPENSE, "daily", 3),
        Category("home", "房租", LedgerKind.EXPENSE, "home", 4),
        Category("other", "其他", LedgerKind.EXPENSE, "other", 5)
    )
    val save = listOf(
        Category("emergency", "应急金", LedgerKind.SAVE, "shield", 3),
        Category("invest", "定投", LedgerKind.SAVE, "chart", 2),
        Category("othersave", "其他存钱", LedgerKind.SAVE, "wallet", 5)
    )
    val income = listOf(
        Category("salary", "工资", LedgerKind.INCOME, "wallet", 0),
        Category("parttime", "兼职", LedgerKind.INCOME, "chart", 1),
        Category("gift", "红包", LedgerKind.INCOME, "receipt", 4),
        Category("otherin", "其他收入", LedgerKind.INCOME, "other", 5)
    )
    val all: List<Category> = expense + save + income
    fun forKind(kind: LedgerKind): List<Category> = when (kind) {
        LedgerKind.EXPENSE -> expense
        LedgerKind.SAVE -> save
        LedgerKind.INCOME -> income
    }
    /** 0.40 catsOf(kind)[0]：支出 food / 存钱 emergency / 收入 salary。 */
    fun defaultCat(kind: LedgerKind): String = forKind(kind).first().id
    fun byId(id: String?): Category? = all.firstOrNull { it.id == id }
    fun nameOf(id: String?): String = byId(id)?.name ?: "其他"
    fun iconOf(id: String?): String = byId(id)?.icon ?: "other"
}

data class DayDate(val year: Int, val month: Int, val day: Int) : Comparable<DayDate> {
    override fun compareTo(other: DayDate): Int = when {
        year != other.year -> year.compareTo(other.year)
        month != other.month -> month.compareTo(other.month)
        else -> day.compareTo(other.day)
    }
}

object LedgerDates {
    private val WEEKDAYS = arrayOf("周日", "周一", "周二", "周三", "周四", "周五", "周六")

    fun dateOf(ts: Long): DayDate {
        val c = Calendar.getInstance(); c.timeInMillis = ts
        return DayDate(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))
    }
    fun today(now: Long): DayDate = dateOf(now)

    fun startOfDay(date: DayDate): Long = Calendar.getInstance().apply {
        clear(); set(date.year, date.month - 1, date.day, 0, 0, 0)
    }.timeInMillis

    fun timeOf(date: DayDate, hour: Int, minute: Int, second: Int): Long = Calendar.getInstance().apply {
        clear(); set(date.year, date.month - 1, date.day, hour, minute, second)
    }.timeInMillis
    fun noonOf(date: DayDate): Long = timeOf(date, 12, 0, 0)

    fun nextDayStart(date: DayDate): Long = Calendar.getInstance().apply {
        clear(); set(date.year, date.month - 1, date.day, 0, 0, 0); add(Calendar.DAY_OF_MONTH, 1)
    }.timeInMillis

    fun startOfMonth(year: Int, month: Int): Long = Calendar.getInstance().apply {
        clear(); set(year, month - 1, 1, 0, 0, 0)
    }.timeInMillis

    fun nextMonth(year: Int, month: Int): Pair<Int, Int> = if (month >= 12) year + 1 to 1 else year to month + 1
    fun prevMonth(year: Int, month: Int): Pair<Int, Int> = if (month <= 1) year - 1 to 12 else year to month - 1

    fun addDays(date: DayDate, offset: Int): DayDate = Calendar.getInstance().apply {
        clear(); set(date.year, date.month - 1, date.day); add(Calendar.DAY_OF_MONTH, offset)
    }.let { DayDate(it.get(Calendar.YEAR), it.get(Calendar.MONTH) + 1, it.get(Calendar.DAY_OF_MONTH)) }

    fun daysInMonth(year: Int, month: Int): Int = Calendar.getInstance().apply {
        clear(); set(year, month - 1, 1)
    }.getActualMaximum(Calendar.DAY_OF_MONTH)

    fun weekdayIndex(date: DayDate): Int = Calendar.getInstance().apply {
        clear(); set(date.year, date.month - 1, date.day)
    }.get(Calendar.DAY_OF_WEEK) - Calendar.SUNDAY

    fun weekdayLabel(date: DayDate): String = WEEKDAYS[weekdayIndex(date)]

    fun defaultDayForView(year: Int, month: Int, now: Long): DayDate {
        val t = today(now)
        return if (year == t.year && month == t.month) t else DayDate(year, month, daysInMonth(year, month))
    }
    fun monthLabel(year: Int, month: Int): String = "${year}年${month}月"
    fun dayMonthLabel(date: DayDate): String = "${date.month}月${date.day}日"
}

data class LedgerRecord(
    val id: String, val ts: Long, val amountCents: Long, val kind: LedgerKind?,
    val cat: String, val note: String, val valid: Boolean = true
)

data class Summary(
    val totalCents: Long, val incomeCents: Long, val saveCents: Long, val netCents: Long,
    val label: String, val hint: String, val totalText: String, val incomeText: String,
    val saveText: String, val netText: String, val netNegative: Boolean
)

data class CategorySlice(val id: String, val name: String, val amountCents: Long, val pct: Int, val slot: Int)
data class DayBar(val date: DayDate, val expenseCents: Long, val incomeCents: Long, val saveCents: Long)
data class WeekCell(val date: DayDate, val expenseCents: Long, val incomeCents: Long, val saveCents: Long, val isFuture: Boolean)
data class DeltaText(val text: String, val boldPart: String? = null)
data class CatRow(val id: String, val name: String, val amountCents: Long, val pct: Int, val slot: Int)
data class DayGroup(val date: DayDate, val weekday: String, val expenseCents: Long, val records: List<LedgerRecord>)

data class EditorState(
    val recordId: String? = null,
    val kind: LedgerKind = LedgerKind.EXPENSE,
    val amountText: String = "",
    val amountTouched: Boolean = false,
    val cat: String? = null,
    val date: DayDate,
    val note: String = "",
    val originalTs: Long? = null,
    val submitting: Boolean = false,
    val catError: Boolean = false,
    val saveError: String? = null,
    val confirmingDelete: Boolean = false
)

data class ViewSnapshot(
    val mode: LedgerMode, val visibleYear: Int, val visibleMonth: Int,
    val selectedDate: DayDate, val pickerYear: Int, val followToday: Boolean
)

object Money {
    fun format(cents: Long): String {
        val neg = cents < 0
        val abs = if (cents == Long.MIN_VALUE) Long.MAX_VALUE else Math.abs(cents)
        val yuan = abs / 100
        val fen = (abs % 100).toInt()
        val digits = yuan.toString()
        val grouped = StringBuilder()
        for (i in digits.indices) {
            if (i > 0 && (digits.length - i) % 3 == 0) grouped.append(',')
            grouped.append(digits[i])
        }
        return (if (neg) "-" else "") + "¥" + grouped + "." + String.format(Locale.US, "%02d", fen)
    }

    fun inputText(cents: Long): String {
        val abs = Math.abs(cents)
        val yuan = abs / 100
        val fen = (abs % 100).toInt()
        return when {
            fen == 0 -> yuan.toString()
            fen % 10 == 0 -> "$yuan.${fen / 10}"
            else -> yuan.toString() + "." + String.format(Locale.US, "%02d", fen)
        }
    }

    fun parseCents(text: String): Long? {
        val s = text.trim()
        if (!s.matches(Regex("^\\d+(\\.\\d*)?$"))) return null
        val parts = s.split('.')
        val intPart = parts[0]
        val frac = if (parts.size > 1) parts[1] else ""
        if (intPart.length > 12 || frac.length > 6) return null
        val yuan = intPart.toLongOrNull() ?: return null
        val fen = (frac + "00").substring(0, 2).toLongOrNull() ?: return null
        return yuan * 100 + fen
    }
}

class LedgerUiState(private val clock: () -> Long = { System.currentTimeMillis() }) {
    var mode: LedgerMode = LedgerMode.DAY; private set
    var visibleYear: Int = 0; private set
    var visibleMonth: Int = 0; private set
    var selectedDate: DayDate; private set
    var pickerYear: Int = 0; private set
    var monthPickerOpen: Boolean = false; private set
    var editor: EditorState? = null; private set
    var records: List<LedgerRecord> = emptyList(); private set
    var loading: Boolean = false; private set
    var loadError: String? = null; private set
    var hasLoaded: Boolean = false; private set
    var highlightId: String? = null; private set
    private var followToday: Boolean = true

    init {
        val t = LedgerDates.today(clock())
        visibleYear = t.year; visibleMonth = t.month; selectedDate = t; pickerYear = t.year
    }

    fun nowDate(): DayDate = LedgerDates.today(clock())
    fun visibleIsCurrentMonth(): Boolean {
        val t = nowDate()
        return visibleYear == t.year && visibleMonth == t.month
    }
    fun beginLoad() { loading = true; loadError = null }
    fun loaded(list: List<LedgerRecord>) { records = list; loading = false; loadError = null; hasLoaded = true }
    fun loadFailed(message: String) { loading = false; loadError = message.ifBlank { "读取失败" } }
    fun clearError() { loadError = null }
    fun snapshotView(): ViewSnapshot = ViewSnapshot(mode, visibleYear, visibleMonth, selectedDate, pickerYear, followToday)
    fun restoreView(s: ViewSnapshot) {
        mode = s.mode; visibleYear = s.visibleYear; visibleMonth = s.visibleMonth
        selectedDate = s.selectedDate; pickerYear = s.pickerYear; followToday = s.followToday
    }

    /** 0.40 隐式行为：只有仍跟随今天时，回到前台把选中日与视图拉回今天。 */
    fun catchUpToToday(): Boolean {
        if (!followToday || mode != LedgerMode.DAY) return false
        val t = nowDate()
        if (selectedDate == t) return false
        visibleYear = t.year; visibleMonth = t.month; selectedDate = t
        return true
    }

    fun selectDay(d: DayDate): Boolean {
        if (d > nowDate()) return false
        selectedDate = d
        if (d.year != visibleYear || d.month != visibleMonth) { visibleYear = d.year; visibleMonth = d.month }
        followToday = d == nowDate(); mode = LedgerMode.DAY
        return true
    }

    /** 点「今日」分段 / 顶部「今日」：选中今天 + DAY + 轮播居中。 */
    fun clickToday(): Boolean {
        val t = nowDate()
        val changed = !(mode == LedgerMode.DAY && selectedDate == t &&
            visibleYear == t.year && visibleMonth == t.month && followToday)
        visibleYear = t.year; visibleMonth = t.month; selectedDate = t
        mode = LedgerMode.DAY; followToday = true
        return changed
    }

    fun clickMonthSegment(): Boolean {
        if (mode == LedgerMode.MONTH) return false
        mode = LedgerMode.MONTH
        return true
    }

    fun prevMonth(): Boolean {
        val (y, m) = LedgerDates.prevMonth(visibleYear, visibleMonth)
        visibleYear = y; visibleMonth = m; mode = LedgerMode.MONTH; followToday = false
        selectedDate = LedgerDates.defaultDayForView(y, m, clock())
        return true
    }

    fun nextMonth(): Boolean {
        val t = nowDate()
        if (visibleYear == t.year && visibleMonth == t.month) return false
        val (y, m) = LedgerDates.nextMonth(visibleYear, visibleMonth)
        visibleYear = y; visibleMonth = m; followToday = false
        selectedDate = LedgerDates.defaultDayForView(y, m, clock())
        return true
    }

    fun openMonthPicker() { monthPickerOpen = true; pickerYear = visibleYear }
    fun closeMonthPicker() { monthPickerOpen = false }
    fun pickerPrevYear() { if (pickerYear > PICKER_MIN_YEAR) pickerYear -= 1 }
    fun pickerNextYear() { if (pickerYear < nowDate().year) pickerYear += 1 }
    fun isFutureMonth(year: Int, month: Int): Boolean {
        val t = nowDate()
        return year > t.year || (year == t.year && month > t.month)
    }

    /** 选中月：模式切 MONTH，选中日按 defaultDayForView（当月=今天，其他月=该月最后一天）。 */
    fun pickMonth(year: Int, month: Int): Boolean {
        if (month !in 1..12 || isFutureMonth(year, month)) return false
        visibleYear = year; visibleMonth = month; mode = LedgerMode.MONTH; followToday = false
        selectedDate = LedgerDates.defaultDayForView(year, month, clock())
        return true
    }

    /* ---------------- 派生：由 records + mode + selectedDate 唯一推导 ---------------- */

    private fun inViewDate(rec: LedgerRecord): Boolean {
        val d = LedgerDates.dateOf(rec.ts)
        return if (mode == LedgerMode.DAY) d == selectedDate
        else d.year == visibleYear && d.month == visibleMonth
    }
    private fun inVisibleMonth(rec: LedgerRecord): Boolean {
        val d = LedgerDates.dateOf(rec.ts)
        return d.year == visibleYear && d.month == visibleMonth
    }
    fun shownRecords(): List<LedgerRecord> = records.filter { inViewDate(it) }
        .sortedWith(compareByDescending<LedgerRecord> { LedgerDates.dateOf(it.ts) }.thenByDescending { it.ts })

    fun summary(): Summary {
        val t = nowDate()
        val dayMode = mode == LedgerMode.DAY
        val isToday = selectedDate == t
        val isCurrent = visibleYear == t.year && visibleMonth == t.month
        val valid = records.filter { it.valid && it.kind != null }
        val scopedExpense = valid.filter { inViewDate(it) && it.kind == LedgerKind.EXPENSE }
        val total = scopedExpense.sumOf { it.amountCents }
        val startTs: Long
        val endTs: Long
        val netEnd: Long
        if (dayMode) {
            startTs = LedgerDates.startOfMonth(selectedDate.year, selectedDate.month)
            endTs = LedgerDates.nextDayStart(selectedDate)
            netEnd = endTs
        } else {
            startTs = LedgerDates.startOfMonth(visibleYear, visibleMonth)
            val (ny, nm) = LedgerDates.nextMonth(visibleYear, visibleMonth)
            endTs = LedgerDates.startOfMonth(ny, nm)
            netEnd = endTs
        }
        val monthRecords = valid.filter { it.ts >= startTs && it.ts < endTs }
        val income = monthRecords.filter { it.kind == LedgerKind.INCOME }.sumOf { it.amountCents }
        val save = monthRecords.filter { it.kind == LedgerKind.SAVE }.sumOf { it.amountCents }
        val net = valid.filter { it.ts < netEnd }.sumOf {
            if (it.kind == LedgerKind.INCOME) it.amountCents else -it.amountCents
        }
        val label = if (dayMode) {
            if (isToday) "今日支出" else "${selectedDate.month}月${selectedDate.day}日支出"
        } else "本月支出"
        val hint = if (dayMode) {
            if (isToday) "收入、存钱为当月累计；结余为历史累计"
            else "收入、存钱为当月累计；结余算到 ${selectedDate.month}月${selectedDate.day}日为止"
        } else {
            if (isCurrent) "收入、存钱为当月累计；结余为历史累计"
            else "收入、存钱为当月累计；结余算到 ${visibleMonth} 月底为止"
        }
        return Summary(total, income, save, net, label, hint,
            Money.format(total), Money.format(income), Money.format(save), Money.format(net), net < 0)
    }

    fun categorySlices(): List<CategorySlice> {
        val valid = records.filter { it.valid && it.kind == LedgerKind.EXPENSE && inViewDate(it) }
        val total = valid.sumOf { it.amountCents }
        if (total <= 0) return emptyList()
        val sums = LinkedHashMap<String, Long>()
        for (r in valid) {
            val cid = if (Categories.byId(r.cat)?.kind == LedgerKind.EXPENSE && r.cat != "other") r.cat else "other"
            sums[cid] = (sums[cid] ?: 0L) + r.amountCents
        }
        val nonOther = sums.filterKeys { it != "other" }.entries.sortedByDescending { it.value }
        val top = nonOther.take(5)
        var rest = sums["other"] ?: 0L
        if (nonOther.size > 5) rest += nonOther.drop(5).sumOf { it.value }
        val out = ArrayList<CategorySlice>()
        for (e in top) {
            val cat = Categories.byId(e.key)
            out.add(CategorySlice(e.key, cat?.name ?: "其他", e.value,
                (e.value * 100.0 / total).roundToInt(), cat?.slot ?: 5))
        }
        if (rest > 0) out.add(CategorySlice("other", "其他", rest,
            (rest * 100.0 / total).roundToInt(), 5))
        return out
    }

    fun monthBars(): List<DayBar> {
        val t = nowDate()
        val isCurrent = visibleYear == t.year && visibleMonth == t.month
        val lastDay = if (isCurrent) t.day else LedgerDates.daysInMonth(visibleYear, visibleMonth)
        val sums = HashMap<Int, LongArray>()
        for (r in records) {
            if (!r.valid || r.kind == null) continue
            val d = LedgerDates.dateOf(r.ts)
            if (d.year != visibleYear || d.month != visibleMonth) continue
            val arr = sums.getOrPut(d.day) { LongArray(3) }
            when (r.kind) {
                LedgerKind.EXPENSE -> arr[0] += r.amountCents
                LedgerKind.INCOME -> arr[1] += r.amountCents
                LedgerKind.SAVE -> arr[2] += r.amountCents
            }
        }
        val out = ArrayList<DayBar>(lastDay)
        for (day in 1..lastDay) {
            val arr = sums[day] ?: LongArray(3)
            out.add(DayBar(DayDate(visibleYear, visibleMonth, day), arr[0], arr[1], arr[2]))
        }
        return out
    }

    fun selectedBarIndex(): Int = monthBars().indexOfFirst { it.date == selectedDate }

    fun groups(): List<DayGroup> {
        val shown = shownRecords()
        val out = ArrayList<DayGroup>()
        var i = 0
        while (i < shown.size) {
            val d = LedgerDates.dateOf(shown[i].ts)
            val rows = ArrayList<LedgerRecord>()
            while (i < shown.size && LedgerDates.dateOf(shown[i].ts) == d) { rows.add(shown[i]); i++ }
            val exp = rows.filter { it.valid && it.kind == LedgerKind.EXPENSE }.sumOf { it.amountCents }
            out.add(DayGroup(d, LedgerDates.weekdayLabel(d), exp, rows))
        }
        return out
    }

    fun dayExpenseCents(date: DayDate): Long = records
        .filter { it.valid && it.kind == LedgerKind.EXPENSE && LedgerDates.dateOf(it.ts) == date }
        .sumOf { it.amountCents }

    /* ---------------- 0.40 账本页新增派生（§5） ---------------- */

    fun weekCells(): List<WeekCell> {
        val today = nowDate()
        val sums = HashMap<DayDate, LongArray>()
        for (r in records) {
            if (!r.valid) continue
            val d = LedgerDates.dateOf(r.ts)
            val arr = sums.getOrPut(d) { LongArray(3) }
            when (r.kind) {
                LedgerKind.SAVE -> arr[2] += r.amountCents
                LedgerKind.INCOME -> arr[1] += r.amountCents
                else -> arr[0] += r.amountCents
            }
        }
        val out = ArrayList<WeekCell>(5)
        for (offset in -2..2) {
            val d = LedgerDates.addDays(selectedDate, offset)
            val arr = sums[d] ?: LongArray(3)
            out.add(WeekCell(d, arr[0], arr[1], arr[2], d > today))
        }
        return out
    }

    fun weekCap(): Long {
        val vals = ArrayList<Long>(15)
        for (cell in weekCells()) {
            vals.add(cell.expenseCents); vals.add(cell.incomeCents); vals.add(cell.saveCents)
        }
        return robustCap(vals)
    }

    fun weekOver(): Boolean {
        val cap = weekCap()
        if (cap <= 0) return false
        return weekCells().any { it.expenseCents > cap || it.incomeCents > cap || it.saveCents > cap }
    }

    fun weekNote(maxCents: Long): String {
        if (!weekOver()) return ""
        return "刻度上限 " + Money.format(weekCap()) + "，尖角柱实际更高（最高 " + Money.format(maxCents) + "）"
    }

    fun weekRangeText(): String {
        val start = LedgerDates.addDays(selectedDate, -2)
        val end = LedgerDates.addDays(selectedDate, 2)
        val crossYear = start.year != end.year
        fun fmt(d: DayDate): String = (if (crossYear) "${d.year}/" else "") + "${d.month}/${d.day}"
        return fmt(start) + " — " + fmt(end)
    }

    fun heroDateText(): String =
        "${selectedDate.month}月${selectedDate.day}日 · ${LedgerDates.weekdayLabel(selectedDate)}"

    fun monthPickText(): String {
        val y = nowDate().year
        return (if (visibleYear != y) "${visibleYear}年" else "") + "${visibleMonth}月"
    }

    fun segDelta(): DeltaText {
        val today = nowDate()
        if (mode == LedgerMode.DAY) {
            val title = if (selectedDate == today) "今日支出" else "${selectedDate.month}月${selectedDate.day}日支出"
            val count = records.count { it.valid && it.kind == LedgerKind.EXPENSE && LedgerDates.dateOf(it.ts) == selectedDate }
            return DeltaText("$title · $count 笔", null)
        }
        val shown = shownRecords()
        if (shown.isEmpty()) {
            return DeltaText(if (visibleIsCurrentMonth()) "还没有记录，从第一笔开始" else "这个月没有记录", null)
        }
        val current = records.filter {
            it.valid && it.kind == LedgerKind.EXPENSE && inVisibleMonth(it)
        }
        val total = current.sumOf { it.amountCents }
        val (py, pm) = LedgerDates.prevMonth(visibleYear, visibleMonth)
        val prevTotal = records.filter {
            it.valid && it.kind == LedgerKind.EXPENSE && LedgerDates.dateOf(it.ts).let { d -> d.year == py && d.month == pm }
        }.sumOf { it.amountCents }
        if (prevTotal <= 0L) return DeltaText("${current.size} 笔", null)
        val pct = Math.round((total - prevTotal) * 100.0 / prevTotal).toInt()
        val word = if (pct == 0) "和上月持平" else if (pct > 0) "比上月多 ${kotlin.math.abs(pct)}%" else "比上月少 ${kotlin.math.abs(pct)}%"
        return DeltaText("${current.size} 笔 · $word", word)
    }

    /** 0.40 renderCatBars：当期支出按分类汇总，全部显示（不合并 other），金额降序稳定（同额按 CATS 顺序）。 */
    fun categoryRows(): List<CatRow> {
        val scoped = records.filter { it.valid && it.kind == LedgerKind.EXPENSE && inViewDate(it) }
        val total = scoped.sumOf { it.amountCents }
        if (total <= 0L) return emptyList()
        val sums = HashMap<String, Long>()
        for (r in scoped) {
            val id = if (Categories.byId(r.cat)?.kind == LedgerKind.EXPENSE) r.cat else "other"
            sums[id] = (sums[id] ?: 0L) + r.amountCents
        }
        val order = Categories.expense.withIndex().associate { it.value.id to it.index }
        return Categories.expense.mapNotNull { cat ->
            val v = sums[cat.id] ?: return@mapNotNull null
            if (v <= 0L) null else CatRow(cat.id, cat.name, v, Math.round(v * 100.0 / total).toInt(), cat.slot)
        }.sortedWith(compareByDescending<CatRow> { it.amountCents }.thenBy { order[it.id] ?: Int.MAX_VALUE })
    }

    fun catTitleText(): String = if (mode == LedgerMode.DAY) {
        if (selectedDate == nowDate()) "今日分类" else "${selectedDate.month}/${selectedDate.day} 分类"
    } else "本月分类"

    fun dayGroupLabel(d: DayDate): String {
        val today = nowDate()
        val yesterday = LedgerDates.addDays(today, -1)
        return when (d) {
            today -> "今天"
            yesterday -> "昨天"
            else -> "${d.month}月${d.day}日"
        }
    }

    fun hasAnyRecords(): Boolean = records.isNotEmpty()

    private fun robustCap(vals: List<Long>): Long {
        val xs = vals.filter { it > 0L }.sorted()
        val n = xs.size
        if (n == 0) return 0L
        val max = xs[n - 1]
        if (n < 3) return max
        val second = xs[n - 2]
        if (max <= second * 2.5) return max
        val med = xs[n / 2]
        val cap = maxOf(second * 1.5, med * 3.0)
        if (cap >= max) return max
        return niceCeil(cap)
    }

    private fun niceCeil(v: Double): Long {
        if (!(v > 0.0)) return 0L
        val mag = Math.pow(10.0, Math.floor(Math.log10(v)))
        val n = v / mag
        val steps = doubleArrayOf(1.0, 1.2, 1.5, 2.0, 2.5, 3.0, 4.0, 5.0, 6.0, 8.0, 10.0)
        for (s in steps) if (n <= s + 1e-9) return Math.round(s * mag)
        return Math.round(10.0 * mag)
    }

    /** core §1.7：只有两种文案——当月无记录但其他月有 → 「这个月还没有记录」，其余 → 「还没有记账」。 */
    fun emptyTitle(): String {
        val monthHas = records.any { inVisibleMonth(it) }
        return if (!monthHas && records.isNotEmpty()) "这个月还没有记录" else "还没有记账"
    }

    /* ---------------- 记一笔 / 编辑 / 删除 ---------------- */

    fun amountError(ed: EditorState): String? {
        val s = ed.amountText.trim()
        if (s.isEmpty()) return "请输入金额"
        if (!s.matches(Regex("^\\d+(\\.\\d*)?$"))) return "金额格式不正确"
        val parts = s.split('.')
        val frac = if (parts.size > 1) parts[1] else ""
        if (frac.length > T.limit.amount.decimals) return "最多 ${T.limit.amount.decimals} 位小数"
        val max = BigDecimal("${"9".repeat(T.limit.amount.integerDigits)}." + "9".repeat(T.limit.amount.decimals))
        val value = try { BigDecimal(s) } catch (_: Exception) { return "金额格式不正确" }
        if (value > max) return "金额超出上限"
        if (value.signum() <= 0) return "金额要大于 0"
        return null
    }

    fun canSave(ed: EditorState): Boolean = amountError(ed) == null

    /** 0.40 打开新记录：DAY = 选中日；MONTH = 今天（不是选中日）。分类默认值由调用方按 defaultCat 填（保持旧测试语义）。 */
    fun openNewEditor() {
        editor = EditorState(date = if (mode == LedgerMode.DAY) selectedDate else nowDate())
    }

    fun openEditor(rec: LedgerRecord) {
        editor = EditorState(
            recordId = rec.id, kind = rec.kind ?: LedgerKind.EXPENSE,
            amountText = if (rec.valid) Money.inputText(rec.amountCents) else "",
            cat = if (rec.valid) rec.cat else null, date = LedgerDates.dateOf(rec.ts),
            note = rec.note, originalTs = rec.ts
        )
    }

    fun closeEditor() { editor = null }
    private fun edit(block: (EditorState) -> EditorState) { val cur = editor ?: return; editor = block(cur) }

    fun editKind(kind: LedgerKind) = edit { ed ->
        val validCat = ed.cat?.takeIf { cid -> Categories.forKind(kind).any { it.id == cid } }
        ed.copy(kind = kind, cat = validCat ?: Categories.defaultCat(kind), catError = false, saveError = null)
    }
    fun editAmount(text: String) = edit { it.copy(amountText = text, amountTouched = true, saveError = null) }
    fun editCat(id: String) = edit { ed ->
        if (Categories.forKind(ed.kind).any { it.id == id }) ed.copy(cat = id, catError = false, saveError = null) else ed
    }
    fun editDate(d: DayDate): Boolean {
        if (d > nowDate()) return false
        edit { it.copy(date = d, saveError = null) }
        return true
    }
    fun editNote(text: String) = edit { it.copy(note = text) }
    fun requestDeleteConfirm() = edit { it.copy(confirmingDelete = true, saveError = null) }
    fun cancelDeleteConfirm() = edit { it.copy(confirmingDelete = false) }

    /** 校验并返回待写库记录；不修改列表，失败时把错误写回 editor。 */
    fun prepareSave(idForNew: String): LedgerRecord? {
        val ed = editor ?: return null
        if (amountError(ed) != null) { editor = ed.copy(amountTouched = true); return null }
        if (ed.cat == null || Categories.forKind(ed.kind).none { it.id == ed.cat }) {
            editor = ed.copy(amountTouched = true, catError = true); return null
        }
        if (ed.date > nowDate()) { editor = ed.copy(amountTouched = true, saveError = "不能记未来日期"); return null }
        val cents = Money.parseCents(ed.amountText) ?: return null
        val ts = if (ed.recordId != null && ed.originalTs != null) {
            val c = Calendar.getInstance().apply { timeInMillis = ed.originalTs }
            LedgerDates.timeOf(ed.date, c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE), 0)
        } else LedgerDates.noonOf(ed.date)
        return LedgerRecord(ed.recordId ?: idForNew, ts, cents, ed.kind, ed.cat!!, ed.note.trim(), true)
    }

    fun setSubmitting(on: Boolean) = edit { it.copy(submitting = on) }
    fun saveFailed(message: String) = edit { it.copy(submitting = false, saveError = message.ifBlank { "保存失败" }) }

    fun saveSucceeded(rec: LedgerRecord): Boolean {
        val existed = records.any { it.id == rec.id }
        records = if (existed) records.map { if (it.id == rec.id) rec else it } else records + rec
        editor = null; highlightId = rec.id
        val d = LedgerDates.dateOf(rec.ts)
        val monthChanged = d.year != visibleYear || d.month != visibleMonth
        selectedDate = d; visibleYear = d.year; visibleMonth = d.month; followToday = d == nowDate()
        return monthChanged
    }

    fun deleteFailed(message: String) = edit {
        it.copy(confirmingDelete = false, submitting = false, saveError = message.ifBlank { "删除失败" })
    }
    fun deleteSucceeded(id: String) {
        records = records.filter { it.id != id }
        if (highlightId == id) highlightId = null
        editor = null
    }
    fun clearHighlight() { highlightId = null }

    fun editErrorText(ed: EditorState): String? {
        if (ed.saveError != null) return ed.saveError
        if (ed.catError) return "请选择分类"
        val amt = amountError(ed)
        if (amt != null && (ed.amountTouched || ed.amountText.isNotEmpty())) return amt
        return null
    }

    companion object {
        const val PICKER_MIN_YEAR = 2015
    }
}
