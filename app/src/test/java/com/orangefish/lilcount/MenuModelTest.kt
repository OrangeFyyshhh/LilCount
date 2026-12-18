package com.orangefish.lilcount

import com.orangefish.lilcount.ui.MenuModel
import com.orangefish.lilcount.ui.pages.SidebarPageId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** ascii-nav D2 §2.4：浮层固定 3 组 9 项，直接映射 SidebarPageId.drawer()。 */
class MenuModelTest {
    @Test
    fun exactlyThreeGroupsAndNineItemsMatchingDrawer() {
        val groups = MenuModel.groups()
        assertEquals(3, groups.size); assertEquals(9, groups.sumOf { it.items.size })
        assertEquals(SidebarPageId.drawer().toList(), groups.flatMap { g -> g.items.map { it.id } })
        assertTrue(groups.none { g -> g.items.any { it.id == SidebarPageId.UPDATE } })
    }
    @Test
    fun groupTitlesCountsAndOrder() {
        val groups = MenuModel.groups()
        assertEquals(listOf("数据", "agent", "系统"), groups.map { it.key })
        assertEquals(listOf("数据", "智能体", "系统"), groups.map { it.title })
        assertEquals(listOf("04", "03", "02"), groups.map { it.items.size.toString().padStart(2, '0') })
    }
    @Test
    fun labelsAreExistingTitlesVerbatim() {
        val items = MenuModel.groups().flatMap { it.items }
        assertEquals(listOf("统计", "查询", "书架", "分享卡", "方案", "记忆", "知识库", "外观", "设置"),
            items.map { it.label })
        for (it in items) assertEquals(it.id.title, it.label)
        for (bad in listOf("基金", "分享", "提案")) assertFalse(items.any { it.label == bad })
    }
    @Test
    fun noDuplicateIdsAndEveryItemHasSingleGlyph() {
        val items = MenuModel.groups().flatMap { it.items }
        assertEquals(items.size, items.map { it.id }.toSet().size)
        assertTrue(items.all { it.glyph.isNotEmpty() })
        assertEquals(SidebarPageId.STATS, SidebarPageId.drawer().first())
        assertEquals("统计", SidebarPageId.STATS.title)
        assertEquals("方案", SidebarPageId.PROPOSAL.title)
        assertEquals("分享卡", SidebarPageId.SHARE.title)
    }
    @Test
    fun updateStaysOutOfMenuButStillExistsInEnum() {
        assertFalse(SidebarPageId.UPDATE.inDrawer); assertEquals("更新", SidebarPageId.UPDATE.title)
        assertTrue(SidebarPageId.drawer().none { it == SidebarPageId.UPDATE })
    }
}
