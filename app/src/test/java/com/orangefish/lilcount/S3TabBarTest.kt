package com.orangefish.lilcount
import com.orangefish.lilcount.ui.TabBarGeom
import com.orangefish.lilcount.ui.TabChrome
import com.orangefish.lilcount.ui.TabId
import com.orangefish.lilcount.ui.TabState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
/** S3 W5 → ascii-nav D2：底部三 tab 状态机与 3-tab 胶囊几何（纯逻辑不开 Android）。 */
class S3TabBarTest {
    @Test
    fun coldStartIsLedgerAndBackGoesToSystem() {
        val s = TabState()
        assertEquals(TabId.LEDGER, s.selected)
        assertFalse(s.onBack(TabId.LEDGER, menuOpen = false))
        assertEquals(TabId.LEDGER, s.selected)
    }
    @Test
    fun selectAgentThenBackReturnsToLedger() {
        val s = TabState()
        assertTrue(s.select(TabId.AGENT))
        assertEquals(TabId.AGENT, s.selected)
        assertTrue(s.onBack(TabId.AGENT, menuOpen = false))
        assertEquals(TabId.LEDGER, s.selected)
        assertFalse(s.onBack(TabId.LEDGER, menuOpen = false))
    }
    @Test
    fun switchingBackByTabKeepsLedgerState() {
        val s = TabState()
        s.select(TabId.AGENT)
        assertTrue(s.select(TabId.LEDGER))
        assertEquals(TabId.LEDGER, s.selected)
        assertFalse(s.onBack(TabId.LEDGER, menuOpen = false))
    }
    @Test
    fun repeatedTapOnSameTabChangesNothing() {
        val s = TabState()
        assertFalse(s.select(TabId.LEDGER))
        s.select(TabId.AGENT)
        assertFalse(s.select(TabId.AGENT))
        assertEquals(TabId.AGENT, s.selected)
        assertTrue(s.select(TabId.MENU))
        assertFalse(s.select(TabId.MENU))
    }
    @Test
    fun threeTabsInFixedOrder() {
        assertEquals(listOf(TabId.LEDGER, TabId.AGENT, TabId.MENU), TabId.values().toList())
        assertEquals("账本", TabId.LEDGER.label)
        assertEquals("智能体", TabId.AGENT.label)
        assertEquals("菜单", TabId.MENU.label)
        assertEquals("▦", TabId.LEDGER.glyph)
        assertEquals("✦", TabId.AGENT.glyph)
        assertEquals("≡", TabId.MENU.glyph)
        assertFalse(TabId.values().any { it.label == "agent" })
    }
    @Test
    fun menuOpenBackClosesMenuAndRestoresPageTab() {
        val s = TabState()
        s.select(TabId.MENU)
        assertTrue(s.onBack(TabId.AGENT, menuOpen = true))
        assertEquals(TabId.AGENT, s.selected)
        assertTrue(s.onBack(TabId.AGENT, menuOpen = false))
        assertEquals(TabId.LEDGER, s.selected)
    }
    @Test
    fun backAfterAgentHiddenMustTargetLedgerPage() {
        assertEquals(TabId.LEDGER, TabChrome.afterBack(TabId.AGENT, agentVisible = false))
        assertEquals(TabId.LEDGER, TabChrome.afterBack(TabId.LEDGER, agentVisible = false))
        assertEquals(TabId.AGENT, TabChrome.afterBack(TabId.AGENT, agentVisible = true))
        assertFalse(TabState().onBack(TabId.LEDGER, menuOpen = false))
        assertTrue(TabState().apply { select(TabId.AGENT) }.onBack(TabId.AGENT, menuOpen = false))
    }
    @Test
    fun blobGeometryStaysInsideCellAt360And390And411() {
        for (w in listOf(360f, 390f, 411f)) {
            val cell = w / 3f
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
    @Test
    fun tabBarGeometryConstantsMatchAsciiNavSpec() {
        assertEquals(3, TabBarGeom.TABS)
        assertEquals(62f, TabBarGeom.BAR_HEIGHT_DP, 1e-6f)
        assertEquals(0.78f, TabBarGeom.BLOB_WIDTH_RATIO, 1e-6f)
        assertEquals(48f, TabBarGeom.BLOB_HEIGHT_DP, 1e-6f)
        assertEquals(7f, TabBarGeom.BLOB_TOP_DP, 1e-6f)
        assertEquals(4f, TabBarGeom.BLOB_RADIUS_DP, 1e-6f)
        assertEquals(17f, TabBarGeom.GLYPH_SP, 1e-6f)
        assertEquals(10f, TabBarGeom.LABEL_SP, 1e-6f)
        assertEquals(0.10f, TabBarGeom.LABEL_TRACKING_EM, 1e-6f)
        assertEquals(3f, TabBarGeom.GAP_DP, 1e-6f)
        assertEquals(3f, TabBarGeom.BOTTOM_PAD_DP, 1e-6f)
    }
}
