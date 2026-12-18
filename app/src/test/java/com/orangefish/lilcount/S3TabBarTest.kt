package com.orangefish.lilcount

import com.orangefish.lilcount.ui.TabBarGeom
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

    /** 0.40 胶囊：宽 = 0.62 格宽，居中于选中格，360 / 390 宽两项下不越界。 */
    @Test
    fun blobGeometryStaysInsideCellAt360And390() {
        for (w in listOf(360f, 390f)) {
            val cell = w / 2f
            val blobW = TabBarGeom.blobWidth(w)
            assertEquals(cell * TabBarGeom.BLOB_WIDTH_RATIO, blobW, 1e-4f)
            for (i in 0 until TabBarGeom.TABS) {
                val left = TabBarGeom.blobLeft(w, i)
                val center = left + blobW / 2f
                assertTrue(left >= cell * i - 1e-4f)
                assertTrue(left + blobW <= cell * (i + 1) + 1e-4f)
                assertTrue(left >= 0f)
                assertTrue(left + blobW <= w + 1e-4f)
                assertEquals(cell * (i + 0.5f), center, 1e-4f)
            }
        }
    }

    /** 量值常量与 0.40 事实源一致（CSS .tabbar/.wheel/.wheel-blob/.tab + app.js place）。 */
    @Test
    fun tabBarGeometryConstantsMatch040() {
        assertEquals(2, TabBarGeom.TABS)
        assertEquals(62f, TabBarGeom.BAR_HEIGHT_DP, 1e-6f)
        assertEquals(0.62f, TabBarGeom.BLOB_WIDTH_RATIO, 1e-6f)
        assertEquals(38f, TabBarGeom.BLOB_HEIGHT_DP, 1e-6f)
        assertEquals(12f, TabBarGeom.BLOB_TOP_DP, 1e-6f)
        assertEquals(19f, TabBarGeom.BLOB_RADIUS_DP, 1e-6f)
        assertEquals(22f, TabBarGeom.ICON_DP, 1e-6f)
        assertEquals(11f, TabBarGeom.LABEL_SP, 1e-6f)
        assertEquals(0.08f, TabBarGeom.LABEL_TRACKING_EM, 1e-6f)
        assertEquals(3f, TabBarGeom.GAP_DP, 1e-6f)
        assertEquals(4f, TabBarGeom.BOTTOM_PAD_DP, 1e-6f)
        assertEquals(1.8f, TabBarGeom.STROKE_WIDTH, 1e-6f)
        assertEquals(24f, TabBarGeom.VIEWBOX, 1e-6f)
    }
}
