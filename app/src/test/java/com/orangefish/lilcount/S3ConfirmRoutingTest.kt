package com.orangefish.lilcount

import com.orangefish.lilcount.ui.ConfirmPresenter
import com.orangefish.lilcount.ui.ConfirmRouting
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** S3 修复 M6：确认卡呈现者路由（纯逻辑，不开 Android）。 */
class S3ConfirmRoutingTest {

    @Test
    fun presenterFollowsVisibility() {
        val r = ConfirmRouting()
        assertEquals(ConfirmPresenter.AGENT, r.presenterFor(agentVisible = true, sidebarVisible = true))
        assertEquals(ConfirmPresenter.AGENT, r.presenterFor(agentVisible = true, sidebarVisible = false))
        assertEquals(ConfirmPresenter.SIDEBAR, r.presenterFor(agentVisible = false, sidebarVisible = true))
        assertEquals(ConfirmPresenter.GLOBAL, r.presenterFor(agentVisible = false, sidebarVisible = false))
    }

    @Test
    fun sameCardIdHasExactlyOnePresenter() {
        val r = ConfirmRouting()
        assertEquals(ConfirmPresenter.AGENT, r.register("c1", agentVisible = true, sidebarVisible = true))
        assertNull(r.register("c1", agentVisible = false, sidebarVisible = true))
        assertNull(r.register("c1", agentVisible = false, sidebarVisible = false))
        assertEquals(1, r.size())
    }

    @Test
    fun independentCardsAndReset() {
        val r = ConfirmRouting()
        assertEquals(ConfirmPresenter.SIDEBAR, r.register("c2", agentVisible = false, sidebarVisible = true))
        assertEquals(ConfirmPresenter.GLOBAL, r.register("c3", agentVisible = false, sidebarVisible = false))
        assertNull(r.register("c2", agentVisible = true, sidebarVisible = true))
        r.clear()
        assertEquals(0, r.size())
        assertEquals(ConfirmPresenter.AGENT, r.register("c1", agentVisible = true, sidebarVisible = true))
        assertNull(r.register("", agentVisible = true, sidebarVisible = true))
    }
}
