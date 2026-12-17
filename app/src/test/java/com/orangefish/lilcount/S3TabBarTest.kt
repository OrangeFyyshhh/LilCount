package com.orangefish.lilcount

import com.orangefish.lilcount.ui.TabId
import com.orangefish.lilcount.ui.TabState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** S3 W5：底部两 tab 的状态机（默认账本 / 切 agent / 切回 / 返回），纯逻辑不开 Android。 */
class S3TabBarTest {

    @Test
    fun coldStartIsLedgerAndBackGoesToSystem() {
        val s = TabState()
        assertEquals(TabId.LEDGER, s.selected)
        assertFalse(s.onBack())              // 账本 tab：第 5 层，交系统退出
        assertEquals(TabId.LEDGER, s.selected)
    }

    @Test
    fun selectAgentThenBackReturnsToLedger() {
        val s = TabState()
        assertTrue(s.select(TabId.AGENT))
        assertEquals(TabId.AGENT, s.selected)
        assertTrue(s.onBack())               // agent tab：第 4 层，回账本
        assertEquals(TabId.LEDGER, s.selected)
        assertFalse(s.onBack())              // 已在账本：再按交系统
    }

    @Test
    fun switchingBackByTabKeepsLedgerState() {
        val s = TabState()
        s.select(TabId.AGENT)
        assertTrue(s.select(TabId.LEDGER))    // 点「账本」tab 切回
        assertEquals(TabId.LEDGER, s.selected)
        assertFalse(s.onBack())
    }

    @Test
    fun repeatedTapOnSameTabChangesNothing() {
        val s = TabState()
        assertFalse(s.select(TabId.LEDGER))  // 默认就是账本，重复点不重建页面
        s.select(TabId.AGENT)
        assertFalse(s.select(TabId.AGENT))
        assertEquals(TabId.AGENT, s.selected)
    }

    @Test
    fun twoTabsInFixedOrder() {
        assertEquals(listOf(TabId.LEDGER, TabId.AGENT), TabId.values().toList())
        assertEquals("账本", TabId.LEDGER.label)
        assertEquals("agent", TabId.AGENT.label)
    }
}
