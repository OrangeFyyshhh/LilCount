package com.orangefish.lilcount

import com.orangefish.lilcount.ui.pages.DayPoint
import com.orangefish.lilcount.ui.pages.ShareMath
import com.orangefish.lilcount.ui.pages.SidebarNav
import com.orangefish.lilcount.ui.pages.SidebarPageId
import com.orangefish.lilcount.ui.pages.StatRecord
import com.orangefish.lilcount.ui.pages.StatsMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

/** S3 W3：入口页栈 + 统计 / 分享卡聚合（纯逻辑，不开 Android）。 */
class S3SidebarTest {

    private fun at(now: Long, minusDays: Int): Long {
        val cal = Calendar.getInstance()
        cal.timeInMillis = now
        cal.add(Calendar.DAY_OF_YEAR, -minusDays)
        cal.set(Calendar.HOUR_OF_DAY, 12)
        return cal.timeInMillis
    }

    @Test
    fun navPushPopKeepsOrderAndRejectsDuplicateTop() {
        val nav = SidebarNav()
        assertTrue(nav.isEmpty())
        assertTrue(nav.push(SidebarPageId.STATS))
        assertFalse(nav.push(SidebarPageId.STATS))
        assertTrue(nav.push(SidebarPageId.SETTINGS))
        assertTrue(nav.push(SidebarPageId.UPDATE))
        assertEquals(3, nav.size())
        assertEquals(SidebarPageId.UPDATE, nav.current())
        assertEquals(listOf(SidebarPageId.STATS, SidebarPageId.SETTINGS, SidebarPageId.UPDATE), nav.toList())
        assertEquals(SidebarPageId.UPDATE, nav.pop())
        assertEquals(SidebarPageId.SETTINGS, nav.current())
        assertEquals(SidebarPageId.SETTINGS, nav.pop())
        assertEquals(SidebarPageId.STATS, nav.pop())
        assertNull(nav.pop())
        assertTrue(nav.isEmpty())
    }

    @Test
    fun settingsToUpdateStackPopsOneLayerAtATime() {
        val nav = SidebarNav()
        nav.push(SidebarPageId.SETTINGS)
        nav.push(SidebarPageId.UPDATE)
        assertFalse(nav.isEmpty())
        assertEquals(SidebarPageId.UPDATE, nav.pop())
        assertEquals(SidebarPageId.SETTINGS, nav.current())
        assertFalse(nav.isEmpty())
        assertEquals(SidebarPageId.SETTINGS, nav.pop())
        assertTrue(nav.isEmpty())
        assertNull(nav.current())
    }

    @Test
    fun navClearResetsStack() {
        val nav = SidebarNav()
        nav.push(SidebarPageId.BOOKS)
        nav.push(SidebarPageId.SHARE)
        nav.clear()
        assertTrue(nav.isEmpty())
        assertNull(nav.current())
    }

    @Test
    fun drawerHasNineEntriesPlusUpdateSubPage() {
        val drawer = SidebarPageId.drawer()
        assertEquals(9, drawer.size)
        assertEquals(9, drawer.map { it.title }.toSet().size)
        assertTrue(SidebarPageId.UPDATE.inDrawer.not())
        assertEquals("设置", SidebarPageId.SETTINGS.title)
    }

    @Test
    fun statsAggregateExpenseIncomeAndExcludeSave() {
        val now = System.currentTimeMillis()
        val records = listOf(
            StatRecord(at(now, 0), 1200, "expense", "food"),
            StatRecord(at(now, 0), 800, "expense", "food"),
            StatRecord(at(now, 1), 500, "expense", "ride"),
            StatRecord(at(now, 2), 9000, "income", "wallet"),
            StatRecord(at(now, 3), 7000, "save", "chart"),
            StatRecord(at(now, 40), 100000, "expense", "home")
        )
        val r = StatsMath.compute(records, 7, now)
        assertEquals(7, r.points.size)
        assertEquals(2500, r.expenseTotal)
        assertEquals(9000, r.incomeTotal)
        assertEquals(3, r.count)          // 存钱不算笔数，区间外不算
        assertEquals(1200, r.maxSingle)   // 区间外 100000 不算
        assertEquals(2, r.activeDays)
        assertEquals(1250, r.avgExpense)  // 2500 / 2 个有支出的日子
        assertEquals(2, r.streak)         // 今天 + 昨天
        assertEquals(listOf("food" to 2000L, "ride" to 500L), r.categories)
        for (p: DayPoint in r.points) {
            assertTrue(p.expenseCents >= 0)
            assertTrue(p.incomeCents >= 0)
        }
    }

    @Test
    fun statsEmptyRangeHasNoNanOrInfinity() {
        val now = System.currentTimeMillis()
        val r = StatsMath.compute(emptyList(), 30, now)
        assertEquals(0, r.expenseTotal)
        assertEquals(0, r.activeDays)
        assertEquals(0, r.avgExpense)
        assertEquals(0, r.streak)
        assertEquals(30, r.points.size)
        assertTrue(r.avgExpense.toString() != "NaN")
    }

    @Test
    fun shareCardOnlyCountsCurrentMonth() {
        val cal = Calendar.getInstance()
        val year = cal.get(Calendar.YEAR)
        val month = cal.get(Calendar.MONTH) + 1
        cal.set(Calendar.DAY_OF_MONTH, 10)
        cal.set(Calendar.HOUR_OF_DAY, 12)
        val inside = cal.timeInMillis
        cal.add(Calendar.MONTH, -1)
        val outside = cal.timeInMillis
        val records = listOf(
            StatRecord(inside, 1000, "expense", "food"),
            StatRecord(inside, 2000, "expense", "ride"),
            StatRecord(inside, 500, "income", "wallet"),
            StatRecord(inside, 300, "save", "chart"),
            StatRecord(outside, 9999, "expense", "home")
        )
        val s = ShareMath.summary(records, year, month)
        assertEquals(3000, s.expenseCents)
        assertEquals(500, s.incomeCents)
        assertEquals(300, s.saveCents)
        assertEquals(3500, s.mainCents)
        assertEquals(listOf("ride" to 2000L, "food" to 1000L), s.categories)
    }
}
