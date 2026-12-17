package com.orangefish.lilcount

import com.orangefish.lilcount.ui.TabChrome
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

    /** B4 回归：agent 已被 hideToLedger() 隐藏后，返回不能只把选中态挪回账本（账本页仍 GONE → 整屏空白）。 */
    @Test
    fun backAfterAgentHiddenMustTargetLedgerPage() {
        assertEquals(TabId.LEDGER, TabChrome.afterBack(TabId.AGENT, agentVisible = false))
        assertEquals(TabId.LEDGER, TabChrome.afterBack(TabId.LEDGER, agentVisible = false))
        // agent 仍在（弹层 / 流式取消消费了返回）时保持 agent，不误切
        assertEquals(TabId.AGENT, TabChrome.afterBack(TabId.AGENT, agentVisible = true))
        assertFalse(TabState().onBack())                        // 账本 tab：交系统退出
        assertTrue(TabState().apply { select(TabId.AGENT) }.onBack())  // agent tab：回账本
    }
}
