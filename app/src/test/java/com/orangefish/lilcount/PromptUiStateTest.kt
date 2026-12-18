package com.orangefish.lilcount

import com.orangefish.lilcount.agent.QueuedMessage
import com.orangefish.lilcount.agent.SessionState
import com.orangefish.lilcount.ui.AgentUiState
import com.orangefish.lilcount.ui.PromptSheet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PromptUiStateTest {
    private val session = SessionState("s1", "chat", null, null)

    @Test fun sheetOpenCloseAndSelectionClamp() {
        val s = AgentUiState()
        assertEquals(PromptSheet.NONE, s.prompt.sheet)
        s.prompt.openSheet(PromptSheet.MODEL)
        assertEquals(PromptSheet.MODEL, s.prompt.sheet)
        assertEquals(0, s.prompt.selectedIndex)
        s.prompt.modelZero = true
        // 重新打开模型弹层清掉上次 0 条标记
        s.prompt.openSheet(PromptSheet.MODEL)
        assertFalse(s.prompt.modelZero)

        s.prompt.select(5, 3)
        assertEquals(2, s.prompt.selectedIndex)
        s.prompt.select(-2, 3)
        assertEquals(0, s.prompt.selectedIndex)
        s.prompt.moveSelection(1, 3)
        assertEquals(1, s.prompt.selectedIndex)
        s.prompt.moveSelection(10, 3)
        assertEquals(2, s.prompt.selectedIndex) // 边界夹住，不循环
        s.prompt.select(3, 0)
        assertEquals(0, s.prompt.selectedIndex)

        s.prompt.openSheet(PromptSheet.AT)
        assertEquals(0, s.prompt.selectedIndex)
        s.prompt.closeSheet()
        assertEquals(PromptSheet.NONE, s.prompt.sheet)
        assertEquals(0, s.prompt.selectedIndex)
    }

    @Test fun pullingToggle() {
        val s = AgentUiState()
        assertFalse(s.prompt.pulling)
        s.prompt.changePulling(true)
        assertTrue(s.prompt.pulling)
        s.prompt.changePulling(false)
        assertFalse(s.prompt.pulling)
    }

    @Test fun applySessionWritesModelAndEffortLabels() {
        val s = AgentUiState()
        assertEquals("", s.sessionModel)
        assertEquals("", s.sessionEffort)
        s.applySession(session, "demo-model", "xhigh")
        assertEquals("demo-model", s.sessionModel)
        assertEquals("xhigh", s.sessionEffort)
        assertEquals("demo-model", s.prompt.modelLabel)
        assertEquals("极高", s.prompt.effortLabel)
        // 非法 effort → 回退到「中」
        s.applySession(session, "other-model", "bogus")
        assertEquals("other-model", s.sessionModel)
        assertEquals("bogus", s.sessionEffort)
        assertEquals("other-model", s.prompt.modelLabel)
        assertEquals("中", s.prompt.effortLabel)
        // max / low 档位标签
        s.applySession(session, "m", "max")
        assertEquals("最大", s.prompt.effortLabel)
        s.applySession(session, "m", "low")
        assertEquals("低", s.prompt.effortLabel)
    }

    @Test fun setQueueReplacesList() {
        val s = AgentUiState()
        assertTrue(s.queue.isEmpty())
        val first = listOf(QueuedMessage("q1", "第一条", 1L), QueuedMessage("q2", "第二条", 2L))
        s.setQueue(first)
        assertEquals(2, s.queue.size)
        assertEquals("q1", s.queue[0].id)
        val second = listOf(QueuedMessage("q3", "第三条", 3L))
        s.setQueue(second)
        assertEquals(1, s.queue.size)
        assertEquals("q3", s.queue[0].id)
        s.setQueue(emptyList())
        assertTrue(s.queue.isEmpty())
    }
}
