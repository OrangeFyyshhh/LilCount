package com.orangefish.lilcount

import com.orangefish.lilcount.ui.NavState
import com.orangefish.lilcount.ui.TabEvent
import com.orangefish.lilcount.ui.TabId
import com.orangefish.lilcount.ui.pages.SidebarPageId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** ascii-nav D2 §3.1：三 tab + 菜单浮层导航状态机（纯逻辑）。 */
class NavStateTest {
    @Test
    fun coldStartIsLedgerMenuClosed() {
        val s = NavState()
        assertEquals(TabId.LEDGER, s.pageTab); assertFalse(s.menuOpen)
        assertEquals(TabId.LEDGER, s.selected); assertEquals(SidebarPageId.STATS, s.lastMenuItem)
    }
    @Test
    fun menuTabOpensOverlayWithoutChangingPageTab() {
        val s = NavState(); s.onTab(TabId.AGENT)
        assertEquals(TabEvent.OPEN_MENU, s.onTab(TabId.MENU))
        assertTrue(s.menuOpen); assertEquals(TabId.MENU, s.selected); assertEquals(TabId.AGENT, s.pageTab)
        assertEquals(TabEvent.CLOSE_MENU, s.onTab(TabId.MENU))
        assertFalse(s.menuOpen); assertEquals(TabId.AGENT, s.selected); assertEquals(TabId.AGENT, s.pageTab)
    }
    @Test
    fun closeMenuReturnsTrueOnlyWhenOpen() {
        val s = NavState()
        assertFalse(s.closeMenu()); s.onTab(TabId.MENU); assertTrue(s.closeMenu())
        assertFalse(s.menuOpen); assertEquals(TabId.LEDGER, s.selected); assertFalse(s.closeMenu())
    }
    @Test
    fun switchingPageTabWhileMenuOpenClosesMenu() {
        val s = NavState(); s.onTab(TabId.MENU)
        assertEquals(TabEvent.SHOW_AGENT, s.onTab(TabId.AGENT))
        assertFalse(s.menuOpen); assertEquals(TabId.AGENT, s.selected)
        s.onTab(TabId.MENU); assertEquals(TabEvent.SHOW_LEDGER, s.onTab(TabId.LEDGER))
        assertFalse(s.menuOpen); assertEquals(TabId.LEDGER, s.selected)
    }
    @Test
    fun pageOpenedRecordsLastItemAndClosesMenu() {
        val s = NavState(); s.onTab(TabId.MENU); s.onPageOpened(SidebarPageId.SETTINGS)
        assertFalse(s.menuOpen); assertEquals(SidebarPageId.SETTINGS, s.lastMenuItem)
        assertEquals(TabId.LEDGER, s.selected)
    }
    @Test
    fun pageStackEmptyReopensMenuKeepingPageTab() {
        val s = NavState(); s.onTab(TabId.AGENT); s.onTab(TabId.MENU); s.onPageOpened(SidebarPageId.SHARE)
        assertFalse(s.menuOpen); s.onPageStackEmpty()
        assertTrue(s.menuOpen); assertEquals(TabId.AGENT, s.pageTab)
        assertEquals(TabId.MENU, s.selected); assertEquals(SidebarPageId.SHARE, s.lastMenuItem)
    }
    @Test
    fun backNoPageRespectsMenuAndAgentTab() {
        val s = NavState(); s.onTab(TabId.AGENT); s.onTab(TabId.MENU)
        assertFalse(s.onBackNoPage()); assertTrue(s.menuOpen); assertEquals(TabId.AGENT, s.pageTab)
        s.closeMenu(); assertTrue(s.onBackNoPage()); assertEquals(TabId.LEDGER, s.pageTab)
        assertEquals(TabId.LEDGER, s.selected); assertFalse(s.onBackNoPage())
    }
}
