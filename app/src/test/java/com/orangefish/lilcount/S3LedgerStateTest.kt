package com.orangefish.lilcount

import com.orangefish.lilcount.ui.BackDispatcher
import com.orangefish.lilcount.ui.DayDate
import com.orangefish.lilcount.ui.LedgerDates
import com.orangefish.lilcount.ui.LedgerKind
import com.orangefish.lilcount.ui.LedgerMode
import com.orangefish.lilcount.ui.LedgerRecord
import com.orangefish.lilcount.ui.LedgerUiState
import com.orangefish.lilcount.ui.Money
import java.util.Calendar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * S3 W1：账本页状态与口径（core §1.2 / §1.3 / §1.4 / §1.5 / §1.7 / §1.8），纯 JVM，不依赖 Android。
 * 口径基准是 0.40 `app.js` 的 renderLedgerBody（§1.3 表）与 defaultDayForView（§1.5）。
 */
class S3LedgerStateTest {

    private fun ts(y: Int, m: Int, d: Int, h: Int = 12, min: Int = 0): Long =
        Calendar.getInstance().apply {
            clear()
            set(y, m - 1, d, h, min, 0)
        }.timeInMillis

    /** 固定「现在」= 2026-12-17 10:00，避开真实时间；需要时可推进。 */
    private var nowRef: Long = ts(2026, 12, 17, 10, 0)

    private fun state() = LedgerUiState { nowRef }

    private fun rec(
        id: String,
        ts: Long,
        cents: Long,
        kind: LedgerKind = LedgerKind.EXPENSE,
        cat: String = "food",
        note: String = "",
        valid: Boolean = true
    ) = LedgerRecord(id, ts, cents, kind, cat, note, valid)

    /* ---------------- §1.3 Summary 口径 ---------------- */

    @Test
    fun summaryDayModeUsesMonthToDateForIncomeAndSaveAndHistoryForNet() {
        val s = state()
        val records = listOf(
            rec("a", ts(2026, 12, 17, 9, 0), 2000),                              // 今日支出 20
            rec("b", ts(2026, 12, 17, 8, 0), 1500),                              // 今日支出 15
            rec("c", ts(2026, 12, 5, 12, 0), 5000),                              // 本月早先支出 50
            rec("d", ts(2026, 12, 1, 12, 0), 30000, LedgerKind.INCOME),          // 本月收入 300
            rec("e", ts(2026, 12, 10, 12, 0), 8000, LedgerKind.SAVE),            // 本月存钱 80
            rec("f", ts(2026, 12, 18, 12, 0), 99900),                            // 明日支出（不应计入今日）
            rec("g", ts(2026, 11, 30, 12, 0), 10000, LedgerKind.INCOME)          // 上月收入（只进结余）
        )
        s.loaded(records)
        val sum = s.summary()
        assertEquals("今日支出", sum.label)
        assertEquals(3500L, sum.totalCents)        // 20 + 15
        assertEquals(30000L, sum.incomeCents)      // 12/1..12/18
        assertEquals(8000L, sum.saveCents)         // 12/1..12/18
        assertEquals(10000L + 30000L - 3500L - 5000L - 8000L, sum.netCents)  // 历史累计到 12/18 0 点
        assertEquals("¥35.00", sum.totalText)
        assertEquals("收入、存钱为当月累计；结余为历史累计", sum.hint)
        assertFalse(sum.netNegative)
    }

    @Test
    fun summaryMonthModeUsesWholeMonth() {
        val s = state()
        s.loaded(listOf(
            rec("a", ts(2026, 12, 17), 2000),
            rec("b", ts(2026, 12, 5), 5000),
            rec("c", ts(2026, 12, 1), 30000, LedgerKind.INCOME),
            rec("d", ts(2026, 12, 10), 8000, LedgerKind.SAVE),
            rec("e", ts(2026, 11, 20), 7000)
        ))
        assertTrue(s.clickMonthSegment())
        val sum = s.summary()
        assertEquals("本月支出", sum.label)
        assertEquals(7000L, sum.totalCents)
        assertEquals(30000L, sum.incomeCents)
        assertEquals(8000L, sum.saveCents)
        assertEquals(30000L - 7000L - 8000L - 7000L, sum.netCents)
        assertEquals("收入、存钱为当月累计；结余为历史累计", sum.hint)
    }

    @Test
    fun summaryPastMonthHintCountsToMonthEndAndNetCanBeNegative() {
        val s = state()
        s.loaded(listOf(rec("a", ts(2026, 11, 3), 500)))
        s.prevMonth()
        val sum = s.summary()
        assertEquals("本月支出", sum.label)
        assertEquals(500L, sum.totalCents)
        assertEquals("收入、存钱为当月累计；结余算到 11 月底为止", sum.hint)
        assertTrue(sum.netNegative)
        assertEquals("-¥5.00", sum.netText)   // 0.40 money()：负号在 ¥ 前
    }

    /* ---------------- §1.4 柱形轮播数据 ---------------- */

    @Test
    fun monthBarsCoverOnlyDaysUpToTodayInCurrentMonth() {
        val s = state()
        s.loaded(listOf(
            rec("a", ts(2026, 12, 3), 1200),
            rec("b", ts(2026, 12, 3), 800, LedgerKind.INCOME),
            rec("c", ts(2026, 12, 3), 400, LedgerKind.SAVE),
            rec("d", ts(2026, 12, 20), 9900)
        ))
        val bars = s.monthBars()
        assertEquals(17, bars.size)                    // 当月只到今天为止
        assertEquals(DayDate(2026, 12, 1), bars.first().date)
        assertEquals(DayDate(2026, 12, 17), bars.last().date)
        val d3 = bars.first { it.date.day == 3 }
        assertEquals(1200L, d3.expenseCents)
        assertEquals(800L, d3.incomeCents)
        assertEquals(400L, d3.saveCents)
        assertEquals(16, s.selectedBarIndex())         // 选中日 = 今天 = 第 17 格
    }

    @Test
    fun monthBarsForPastMonthCoverWholeMonth() {
        val s = state()
        s.loaded(emptyList())
        s.prevMonth()                                  // 2026-11
        val bars = s.monthBars()
        assertEquals(30, bars.size)
        assertEquals(DayDate(2026, 11, 30), bars.last().date)
    }

    /* ---------------- §1.5 月份 / 模式隐式行为 ---------------- */

    @Test
    fun prevMonthForcesMonthModeAndSelectsLastDay() {
        val s = state()
        assertEquals(LedgerMode.DAY, s.mode)
        assertTrue(s.prevMonth())
        assertEquals(LedgerMode.MONTH, s.mode)
        assertEquals(DayDate(2026, 11, 30), s.selectedDate)   // defaultDayForView：非当月取最后一天
        assertEquals(11, s.visibleMonth)
    }

    @Test
    fun nextMonthIsDisabledOnCurrentMonthAndKeepsModeOtherwise() {
        val s = state()
        s.prevMonth()
        assertTrue(s.nextMonth())
        assertEquals(DayDate(2026, 12, 17), s.selectedDate)   // 回到当月 → 今天
        assertFalse(s.nextMonth())                             // 当月不能再往后
    }

    @Test
    fun pickMonthSwitchesToMonthModeAndFutureMonthsAreRejected() {
        val s = state()
        s.openMonthPicker()
        assertTrue(s.monthPickerOpen)
        assertEquals(2026, s.pickerYear)
        s.pickerNextYear()
        assertEquals(2026, s.pickerYear)                       // 不能翻到全未来年份
        assertFalse(s.pickMonth(2026, 12 + 1))
        assertFalse(s.isFutureMonth(2026, 12))
        assertTrue(s.isFutureMonth(2027, 1))
        assertTrue(s.pickMonth(2026, 10))
        assertEquals(LedgerMode.MONTH, s.mode)
        assertEquals(DayDate(2026, 10, 31), s.selectedDate)
        s.closeMonthPicker()
        assertFalse(s.monthPickerOpen)
    }

    @Test
    fun selectDayRejectsFutureAndFollowsTodayOnlyForToday() {
        val s = state()
        assertFalse(s.selectDay(DayDate(2026, 12, 18)))         // 未来日不可选
        assertTrue(s.selectDay(DayDate(2026, 12, 10)))
        assertEquals(LedgerMode.DAY, s.mode)
        assertFalse(s.catchUpToToday())                         // 挑过过去日期后不再自动跟随
        assertTrue(s.clickToday())
        assertEquals(DayDate(2026, 12, 17), s.selectedDate)
        assertEquals(LedgerMode.DAY, s.mode)
    }

    @Test
    fun catchUpToTodayOnlyWhenFollowingAndInDayMode() {
        val s = state()
        s.loaded(emptyList())
        s.clickMonthSegment()
        assertFalse(s.catchUpToToday())                           // 本月模式不跟随
        s.clickToday()
        assertFalse(s.catchUpToToday())                           // 已在今天
        nowRef = ts(2026, 12, 18, 9, 0)                            // 第二天回到前台
        assertTrue(s.catchUpToToday())
        assertEquals(DayDate(2026, 12, 18), s.selectedDate)
        assertFalse(s.catchUpToToday())
        nowRef = ts(2026, 12, 17, 10, 0)
    }

    /* ---------------- §1.6 分类占比 ---------------- */

    @Test
    fun categorySlicesKeepTopFivePlusOther() {
        val s = state()
        val cats = listOf("food", "ride", "fun", "daily", "home", "other")
        val list = ArrayList<LedgerRecord>()
        cats.forEachIndexed { i, cid ->
            list.add(rec("c$i", ts(2026, 12, 10, 12, i), (6 - i) * 100L, LedgerKind.EXPENSE, cid))
        }
        list.add(rec("inc", ts(2026, 12, 10), 5000, LedgerKind.INCOME, "salary"))
        s.loaded(list)
        s.clickMonthSegment()                                    // 分类范围与 Summary 一致（本月模式看整月）
        val slices = s.categorySlices()
        assertEquals(6, slices.size)                             // 前 5 + 其他
        assertEquals("餐饮", slices[0].name)
        assertEquals(600L, slices[0].amountCents)
        assertEquals("其他", slices.last().name)
        assertTrue(slices.all { it.pct >= 0 })
        // 收入不进分类条
        assertFalse(slices.any { it.name == "工资" })
    }

    @Test
    fun categorySlicesEmptyWhenNoExpenseInScope() {
        val s = state()
        s.loaded(listOf(rec("a", ts(2026, 12, 10), 5000, LedgerKind.INCOME, "salary")))
        assertTrue(s.categorySlices().isEmpty())
    }

    /* ---------------- §1.7 记录列表 ---------------- */

    @Test
    fun groupsAreDateDescendingAndTsDescendingWithinDay() {
        val s = state()
        s.loaded(listOf(
            rec("a", ts(2026, 12, 15, 9, 0), 100),
            rec("b", ts(2026, 12, 15, 20, 0), 200),
            rec("c", ts(2026, 12, 16, 8, 0), 300),
            rec("d", ts(2026, 12, 14, 8, 0), 400)
        ))
        s.clickMonthSegment()                                    // 跨日分组只在「本月」范围出现
        val groups = s.groups()
        assertEquals(listOf(16, 15, 14), groups.map { it.date.day })
        assertEquals(listOf("b", "a"), groups[1].records.map { it.id })
        assertEquals(300L, groups[0].expenseCents)
        assertEquals("周三", groups[0].weekday)   // 2026-12-16 是周三
    }

    @Test
    fun invalidRecordsStayVisibleButDoNotAffectAggregates() {
        val s = state()
        s.loaded(listOf(
            rec("a", ts(2026, 12, 17), 1000),
            rec("bad", ts(2026, 12, 17), 0, LedgerKind.EXPENSE, "food", "", valid = false)
        ))
        assertEquals(1000L, s.summary().totalCents)
        assertEquals(2, s.shownRecords().size)                   // 损坏行仍显示（标「数据异常」）
        assertEquals(1000L, s.dayExpenseCents(DayDate(2026, 12, 17)))
    }

    @Test
    fun emptyTitleDistinguishesNeverRecordedFromEmptyMonth() {
        val s = state()
        s.loaded(emptyList())
        assertEquals("还没有记账", s.emptyTitle())
        s.loaded(listOf(rec("a", ts(2026, 10, 3), 100)))
        assertEquals("这个月还没有记录", s.emptyTitle())
        s.prevMonth()
        s.prevMonth()                                            // 2026-10
        assertEquals("还没有记账", s.emptyTitle())
        assertTrue(s.shownRecords().isNotEmpty())
    }

    /* ---------------- §1.8 记一笔 / 编辑 / 删除 ---------------- */

    @Test
    fun newEntryDefaultsToSelectedDayAndValidatesAmountAndCat() {
        val s = state()
        s.loaded(emptyList())
        s.selectDay(DayDate(2026, 12, 10))
        s.openNewEditor()
        var ed = s.editor!!
        assertEquals(DayDate(2026, 12, 10), ed.date)             // 默认 = 选中日，不是今天
        assertNull(ed.cat)
        assertFalse(s.canSave(ed))
        s.editAmount("0")
        assertFalse(s.canSave(s.editor!!))
        s.editAmount("12.345")
        assertFalse(s.canSave(s.editor!!))                        // 超过两位小数
        s.editAmount("12.34")
        assertTrue(s.canSave(s.editor!!))
        assertNull(s.prepareSave("new-1"))                        // 未选分类 → 不落库
        assertTrue(s.editor!!.catError)
        s.editCat("ride")
        ed = s.editor!!
        assertFalse(ed.catError)
        val rec = s.prepareSave("new-1")
        assertNotNull(rec)
        assertEquals(1234L, rec!!.amountCents)
        assertEquals("ride", rec.cat)
        assertEquals(DayDate(2026, 12, 10), LedgerDates.dateOf(rec.ts))
    }

    @Test
    fun saveSucceededInsertsAndJumpsSelectedDay() {
        val s = state()
        s.loaded(emptyList())
        s.openNewEditor()
        s.editAmount("20")
        s.editCat("food")
        s.editDate(DayDate(2026, 11, 3))
        val rec = s.prepareSave("new-2")!!
        val monthChanged = s.saveSucceeded(rec)
        assertTrue(monthChanged)
        assertNull(s.editor)
        assertEquals(1, s.records.size)
        assertEquals(DayDate(2026, 11, 3), s.selectedDate)
        assertEquals(11, s.visibleMonth)
        assertEquals("new-2", s.highlightId)
    }

    @Test
    fun editKeepsOriginalTimeOfDay() {
        val s = state()
        val original = ts(2026, 12, 10, 21, 30)
        s.loaded(listOf(rec("x", original, 500)))
        s.openEditor(s.records.first())
        assertEquals("5", s.editor!!.amountText)
        s.editAmount("7.5")
        s.editDate(DayDate(2026, 12, 11))
        val rec = s.prepareSave("unused")!!
        assertEquals("x", rec.id)
        val c = Calendar.getInstance().apply { timeInMillis = rec.ts }
        assertEquals(21, c.get(Calendar.HOUR_OF_DAY))
        assertEquals(30, c.get(Calendar.MINUTE))
        assertEquals(DayDate(2026, 12, 11), LedgerDates.dateOf(rec.ts))
    }

    @Test
    fun futureDateCannotBePickedAndDeleteNeedsConfirmState() {
        val s = state()
        s.loaded(listOf(rec("x", ts(2026, 12, 10), 500)))
        s.openEditor(s.records.first())
        assertFalse(s.editDate(DayDate(2026, 12, 18)))
        s.requestDeleteConfirm()
        assertTrue(s.editor!!.confirmingDelete)
        s.cancelDeleteConfirm()
        assertFalse(s.editor!!.confirmingDelete)
        s.deleteSucceeded("x")
        assertTrue(s.records.isEmpty())
        assertNull(s.editor)
    }

    /* ---------------- 金额格式（0.40 money() 口径） ---------------- */

    @Test
    fun moneyFormatMatchesLegacyFormatting() {
        assertEquals("¥0.00", Money.format(0))
        assertEquals("¥1.05", Money.format(105))
        assertEquals("¥1,234,567.89", Money.format(123456789))
        assertEquals("¥-5.00", Money.format(-500).replace("-¥", "¥-"))
        assertEquals("-¥5.00", Money.format(-500))
        assertEquals("12.34", Money.inputText(1234))
        assertEquals("12.3", Money.inputText(1230))
        assertEquals("12", Money.inputText(1200))
        assertEquals(1234L, Money.parseCents("12.34"))
        assertNull(Money.parseCents("1.2.3"))
    }

    /* ---------------- nav §1.4 返回栈 ---------------- */

    @Test
    fun backDispatcherRunsLowestLevelFirstThenMostRecent() {
        BackDispatcher.reset()
        val order = ArrayList<String>()
        BackDispatcher.register(BackDispatcher.LEVEL_TAB) { order.add("tab"); false }
        val overlay = BackDispatcher.register(BackDispatcher.LEVEL_OVERLAY) { order.add("overlay"); true }
        BackDispatcher.register(BackDispatcher.LEVEL_PAGE) { order.add("page"); false }
        assertTrue(BackDispatcher.dispatch())
        assertEquals(listOf("overlay"), order)

        overlay.cancel()                                          // 关闭弹层就注销自己
        val second = BackDispatcher.register(BackDispatcher.LEVEL_OVERLAY) { order.add("overlay2"); false }
        order.clear()
        assertFalse(BackDispatcher.dispatch())
        assertEquals(listOf("overlay2", "page", "tab"), order)
        second.cancel()
        order.clear()
        assertFalse(BackDispatcher.dispatch())
        assertEquals(listOf("page", "tab"), order)
        BackDispatcher.reset()
    }
}
