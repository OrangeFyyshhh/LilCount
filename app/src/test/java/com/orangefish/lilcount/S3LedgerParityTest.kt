package com.orangefish.lilcount

import com.orangefish.lilcount.ui.Categories
import com.orangefish.lilcount.ui.DayDate
import com.orangefish.lilcount.ui.LedgerDates
import com.orangefish.lilcount.ui.LedgerKind
import com.orangefish.lilcount.ui.LedgerMode
import com.orangefish.lilcount.ui.LedgerRecord
import com.orangefish.lilcount.ui.LedgerUiState
import java.util.Calendar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Phase 2 账本 0.40 复刻：LedgerUiState 新增纯逻辑（spec §5 / §9）。 */
class S3LedgerParityTest {

    private fun ts(y: Int, m: Int, d: Int, h: Int = 12, min: Int = 0): Long =
        Calendar.getInstance().apply {
            clear(); set(y, m - 1, d, h, min, 0)
        }.timeInMillis

    private var nowRef: Long = ts(2026, 12, 17, 10, 0)
    private fun state() = LedgerUiState { nowRef }

    private fun rec(
        id: String, ts: Long, cents: Long,
        kind: LedgerKind = LedgerKind.EXPENSE, cat: String = "food", note: String = ""
    ) = LedgerRecord(id, ts, cents, kind, cat, note, true)

    /* ---------------- §5 weekCells / weekCap / weekOver / weekNote ---------------- */

    @Test
    fun weekCellsSpanCrossYearAndKeepSelectedAtIndex2() {
        nowRef = ts(2026, 12, 31, 10, 0)
        val s = state()
        s.loaded(listOf(
            rec("a", ts(2026, 12, 29), 100),
            rec("b", ts(2026, 12, 30), 200, LedgerKind.INCOME, "salary"),
            rec("c", ts(2026, 12, 31), 300, LedgerKind.SAVE, "invest"),
            rec("d", ts(2027, 1, 1), 400)
        ))
        val cells = s.weekCells()
        assertEquals(5, cells.size)
        assertEquals(DayDate(2026, 12, 29), cells[0].date)
        assertEquals(DayDate(2026, 12, 30), cells[1].date)
        assertEquals(DayDate(2026, 12, 31), cells[2].date)
        assertEquals(DayDate(2027, 1, 1), cells[3].date)
        assertEquals(DayDate(2027, 1, 2), cells[4].date)
        assertEquals(100L, cells[0].expenseCents)
        assertEquals(200L, cells[1].incomeCents)
        assertEquals(300L, cells[2].saveCents)
        assertEquals(400L, cells[3].expenseCents)       // 未来日数值仍计算，仅 UI 不画柱
        assertFalse(cells[0].isFuture)
        assertFalse(cells[2].isFuture)
        assertTrue(cells[3].isFuture)
        assertTrue(cells[4].isFuture)
    }

    @Test
    fun weekCellsCrossBackwardMonthWhenSelectingPastDay() {
        val s = state()
        s.selectDay(DayDate(2026, 12, 1))
        val cells = s.weekCells()
        assertEquals(DayDate(2026, 11, 29), cells[0].date)
        assertEquals(DayDate(2026, 11, 30), cells[1].date)
        assertEquals(DayDate(2026, 12, 1), cells[2].date)
        assertEquals(DayDate(2026, 12, 2), cells[3].date)
        assertEquals(DayDate(2026, 12, 3), cells[4].date)
        assertTrue(cells.none { it.isFuture })
        assertEquals(LedgerMode.DAY, s.mode)
    }

    @Test
    fun weekCapOutlierUsesRobustCapAndNiceCeil() {
        val s = state()
        s.loaded(listOf(
            rec("a", ts(2026, 12, 15), 4000),
            rec("b", ts(2026, 12, 16), 6000),
            rec("c", ts(2026, 12, 17), 100000),
            rec("d", ts(2026, 12, 18), 8000),
            rec("e", ts(2026, 12, 19), 10000)
        ))
        // xs=[4k,6k,8k,10k,100k]；max>second*2.5 → cap=max(10k*1.5, med(8k)*3)=24k → niceCeil=25k
        assertEquals(25000L, s.weekCap())
        assertTrue(s.weekOver())
        assertEquals("刻度上限 ¥250.00，尖角柱实际更高（最高 ¥1,000.00）", s.weekNote(100000L))
    }

    @Test
    fun weekCapNormalLinearAndSmallSets() {
        val s = state()
        s.loaded(listOf(
            rec("a", ts(2026, 12, 15), 1000),
            rec("b", ts(2026, 12, 16), 900),
            rec("c", ts(2026, 12, 17), 800),
            rec("d", ts(2026, 12, 18), 700),
            rec("e", ts(2026, 12, 19), 600)
        ))
        assertEquals(1000L, s.weekCap())                 // 最高 ≤ 第二高 × 2.5 → 线性
        assertFalse(s.weekOver())
        assertEquals("", s.weekNote(1000L))

        val one = state()
        one.loaded(listOf(rec("x", ts(2026, 12, 17), 500)))
        assertEquals(500L, one.weekCap())                // n < 3 → max
        assertFalse(one.weekOver())

        val empty = state()
        empty.loaded(emptyList())
        assertEquals(0L, empty.weekCap())
        assertFalse(empty.weekOver())
        assertEquals("", empty.weekNote(0L))
    }

    /* ---------------- §5 文案 / 区间 / 模式 ---------------- */

    @Test
    fun weekRangeAndHeroDateMatch040() {
        val s = state()
        assertEquals("12/15 — 12/19", s.weekRangeText())
        assertEquals("12月17日 · 周四", s.heroDateText())
        assertEquals("12月", s.monthPickText())

        nowRef = ts(2026, 12, 31, 10, 0)
        val cross = state()
        assertEquals("2026/12/29 — 2027/1/2", cross.weekRangeText())
        assertEquals("12月31日 · 周四", cross.heroDateText())
    }

    @Test
    fun monthPickTextShowsYearOnlyWhenNotCurrentYear() {
        nowRef = ts(2026, 1, 15, 10, 0)
        val s = state()
        assertEquals("1月", s.monthPickText())
        s.prevMonth()
        assertEquals("2025年12月", s.monthPickText())
    }

    @Test
    fun defaultDayForViewMatches040() {
        val now = ts(2026, 12, 17, 10, 0)
        assertEquals(DayDate(2026, 12, 17), LedgerDates.defaultDayForView(2026, 12, now))
        assertEquals(DayDate(2026, 11, 30), LedgerDates.defaultDayForView(2026, 11, now))
        assertEquals(DayDate(2026, 2, 28), LedgerDates.defaultDayForView(2026, 2, now))
    }

    /* ---------------- §5 segDelta 四种分支 ---------------- */

    @Test
    fun segDeltaDayModeAndMonthEmptyBranches() {
        val s = state()
        s.loaded(listOf(
            rec("a", ts(2026, 12, 17, 9), 500),
            rec("b", ts(2026, 12, 17, 8), 300),
            rec("c", ts(2026, 12, 17, 7), 1000, LedgerKind.INCOME, "salary")
        ))
        val today = s.segDelta()
        assertEquals("今日支出 · 2 笔", today.text)      // 只计支出笔数
        assertNull(today.boldPart)
        s.selectDay(DayDate(2026, 12, 10))
        assertEquals("12月10日支出 · 0 笔", s.segDelta().text)

        val empty = state()
        empty.loaded(emptyList())
        empty.clickMonthSegment()
        assertEquals("还没有记录，从第一笔开始", empty.segDelta().text)
        empty.prevMonth()
        assertEquals("这个月没有记录", empty.segDelta().text)
    }

    @Test
    fun segDeltaMonthCompareBranches() {
        val s = state()
        s.loaded(listOf(
            rec("p1", ts(2026, 11, 10), 20000),
            rec("c1", ts(2026, 12, 16), 10000),
            rec("c2", ts(2026, 12, 17), 20000)
        ))
        s.clickMonthSegment()
        val up = s.segDelta()
        assertEquals("2 笔 · 比上月多 50%", up.text)
        assertEquals("比上月多 50%", up.boldPart)

        val flat = state()
        flat.loaded(listOf(
            rec("p", ts(2026, 11, 10), 10000),
            rec("c", ts(2026, 12, 10), 10000)
        ))
        flat.clickMonthSegment()
        assertEquals("1 笔 · 和上月持平", flat.segDelta().text)
        assertEquals("和上月持平", flat.segDelta().boldPart)

        val down = state()
        down.loaded(listOf(
            rec("p", ts(2026, 11, 10), 10000),
            rec("c", ts(2026, 12, 10), 5000)
        ))
        down.clickMonthSegment()
        val d = down.segDelta()
        assertEquals("1 笔 · 比上月少 50%", d.text)
        assertEquals("比上月少 50%", d.boldPart)

        val noPrev = state()
        noPrev.loaded(listOf(rec("c", ts(2026, 12, 10), 5000)))
        noPrev.clickMonthSegment()
        val n = noPrev.segDelta()
        assertEquals("1 笔", n.text)
        assertNull(n.boldPart)
    }

    /* ---------------- §5 categoryRows / catTitle / dayGroupLabel / hasAnyRecords ---------------- */

    @Test
    fun categoryRowsShowAllExpenseCategoriesDescendingWithPct() {
        val s = state()
        s.loaded(listOf(
            rec("f", ts(2026, 12, 10), 600, cat = "food"),
            rec("r", ts(2026, 12, 11), 300, cat = "ride"),
            rec("u", ts(2026, 12, 12), 200, cat = "fun"),
            rec("d", ts(2026, 12, 13), 100, cat = "daily"),
            rec("h", ts(2026, 12, 14), 50, cat = "home"),
            rec("o", ts(2026, 12, 15), 25, cat = "other"),
            rec("inc", ts(2026, 12, 16), 9999, LedgerKind.INCOME, "salary"),
            rec("sav", ts(2026, 12, 16), 888, LedgerKind.SAVE, "emergency"),
            rec("nov", ts(2026, 11, 20), 5000, cat = "food")
        ))
        s.clickMonthSegment()
        val rows = s.categoryRows()
        assertEquals(listOf("food", "ride", "fun", "daily", "home", "other"), rows.map { it.id })
        assertEquals(listOf(600L, 300L, 200L, 100L, 50L, 25L), rows.map { it.amountCents })
        // total=1275；pct = round(v/total*100)
        assertEquals(listOf(47, 24, 16, 8, 4, 2), rows.map { it.pct })
        assertEquals(listOf(0, 1, 2, 3, 4, 5), rows.map { it.slot })
        assertEquals("餐饮", rows[0].name)
        assertFalse(rows.any { it.id == "salary" || it.id == "emergency" })
    }

    @Test
    fun categoryRowsKeepStableOrderOnTieAndHideWhenNoExpense() {
        val s = state()
        s.loaded(listOf(
            rec("r", ts(2026, 12, 10), 500, cat = "ride"),
            rec("f", ts(2026, 12, 10), 500, cat = "food")
        ))
        s.clickMonthSegment()
        assertEquals(listOf("food", "ride"), s.categoryRows().map { it.id })

        val incomeOnly = state()
        incomeOnly.loaded(listOf(rec("i", ts(2026, 12, 10), 500, LedgerKind.INCOME, "salary")))
        assertTrue(incomeOnly.categoryRows().isEmpty())
    }

    @Test
    fun catTitleAndDayGroupLabelFollowScopeAndToday() {
        val s = state()
        s.loaded(emptyList())
        assertEquals("今日分类", s.catTitleText())
        s.selectDay(DayDate(2026, 12, 10))
        assertEquals("12/10 分类", s.catTitleText())
        s.clickMonthSegment()
        assertEquals("本月分类", s.catTitleText())
        assertEquals("今天", s.dayGroupLabel(DayDate(2026, 12, 17)))
        assertEquals("昨天", s.dayGroupLabel(DayDate(2026, 12, 16)))
        assertEquals("12月10日", s.dayGroupLabel(DayDate(2026, 12, 10)))
        assertFalse(s.hasAnyRecords())
        s.loaded(listOf(rec("a", ts(2026, 12, 17), 100)))
        assertTrue(s.hasAnyRecords())
    }

    /* ---------------- §5 编辑器默认 / 年范围 ---------------- */

    @Test
    fun newEditorDefaultsDateByModeAndKindFallsBackToFirstCat() {
        val s = state()
        s.loaded(emptyList())
        s.selectDay(DayDate(2026, 12, 10))
        s.openNewEditor()
        assertEquals(DayDate(2026, 12, 10), s.editor!!.date)    // DAY → 选中日
        s.editCat("food")
        s.editKind(LedgerKind.INCOME)
        assertEquals("salary", s.editor!!.cat)                   // 新 kind 第一项
        s.editKind(LedgerKind.SAVE)
        assertEquals("emergency", s.editor!!.cat)
        assertEquals("food", Categories.defaultCat(LedgerKind.EXPENSE))
        assertEquals("salary", Categories.defaultCat(LedgerKind.INCOME))
        assertEquals("emergency", Categories.defaultCat(LedgerKind.SAVE))

        s.closeEditor()
        s.clickMonthSegment()
        s.prevMonth()                                            // 2026-11，选中 11/30
        s.openNewEditor()
        assertEquals(DayDate(2026, 12, 17), s.editor!!.date)     // MONTH → 今天
    }

    @Test
    fun pickerYearClampsTo2015() {
        val s = state()
        s.openMonthPicker()
        repeat(30) { s.pickerPrevYear() }
        assertEquals(2015, s.pickerYear)
        s.pickerNextYear()
        assertEquals(2016, s.pickerYear)
    }
}
