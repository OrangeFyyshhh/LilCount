package com.orangefish.lilcount

import com.orangefish.lilcount.agent.BookCatalog
import com.orangefish.lilcount.agent.EffortLevel
import com.orangefish.lilcount.agent.UserCmd
import com.orangefish.lilcount.ui.SendMode
import com.orangefish.lilcount.ui.Trigger
import com.orangefish.lilcount.ui.TriggerKind
import com.orangefish.lilcount.ui.applyPick
import com.orangefish.lilcount.ui.detectTrigger
import com.orangefish.lilcount.ui.editIntoInput
import com.orangefish.lilcount.ui.effortEn
import com.orangefish.lilcount.ui.effortLabel
import com.orangefish.lilcount.ui.filterBooks
import com.orangefish.lilcount.ui.filterCommands
import com.orangefish.lilcount.ui.queueTag
import com.orangefish.lilcount.ui.sendMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PromptLogicTest {
    private val books = listOf(
        BookCatalog.Ref("b00000001", "金钱心理学", 12),
        BookCatalog.Ref("b00000002", "The Psychology of Money", 8),
        BookCatalog.Ref("b00000003", "小狗钱钱", 24)
    )

    @Test fun sendModeFourStatesAndUnconfigured() {
        assertEquals(SendMode.DISABLED, sendMode(false, true, "  "))
        assertEquals(SendMode.DISABLED, sendMode(false, false, "你好"))
        assertEquals(SendMode.SEND, sendMode(false, true, "你好"))
        assertEquals(SendMode.STOP, sendMode(true, true, "   "))
        assertEquals(SendMode.QUEUE, sendMode(true, true, "再来一条"))
        assertEquals(SendMode.STOP, sendMode(true, false, ""))
    }

    @Test fun detectTriggerAtAndSlash() {
        val at = detectTrigger("看看 @金", 5)
        assertNotNull(at)
        assertEquals(TriggerKind.AT, at!!.kind)
        assertEquals("金", at.query)
        assertEquals(3, at.start)
        assertEquals(5, at.end)
        val slash = detectTrigger("/查", 2)
        assertNotNull(slash)
        assertEquals(TriggerKind.SLASH, slash!!.kind)
        assertEquals("查", slash.query)
        assertEquals(0, slash.start)
        assertEquals(2, slash.end)
        val afterSpace = detectTrigger("请 /搜 复利", 4)
        assertNotNull(afterSpace)
        assertEquals(TriggerKind.SLASH, afterSpace!!.kind)
        assertEquals("搜", afterSpace.query)
        assertEquals(2, afterSpace.start)
        assertEquals(4, afterSpace.end)
        // 行中非空白分隔 token 的 / 不触发
        assertNull(detectTrigger("a/b", 3))
        // 删除触发字符 / 光标离开 token 后关闭
        assertNull(detectTrigger("看看 ", 3))
        assertNull(detectTrigger("@金 ", 3))
        assertNull(detectTrigger("", 0))
    }

    @Test fun applyPickReplacesTokenWithTrailingSpaceAndCursor() {
        val trig = detectTrigger("@金", 2)!!
        val (text, cursor) = applyPick("@金 记账", 2, trig, "@金钱心理学")
        assertEquals("@金钱心理学 记账", text)
        assertEquals(7, cursor)
        // replacement 已带空格时不重复添加
        val second = applyPick("/查", 2, Trigger(TriggerKind.SLASH, "查", 0, 2), "/查账 ")
        assertEquals("/查账 ", second.first)
        assertEquals(4, second.second)
        // 替换中间 token 保留前后文
        val mid = applyPick("请 @狗 说明", 4, Trigger(TriggerKind.AT, "狗", 2, 4), "@小狗钱钱")
        assertEquals("请 @小狗钱钱 说明", mid.first)
        assertEquals(8, mid.second)
    }

    @Test fun filterBooksIgnoreCaseAndEmptyQuery() {
        assertEquals(3, filterBooks(books, "").size)
        assertEquals(3, filterBooks(books, "  ").size)
        assertEquals(listOf("金钱心理学"), filterBooks(books, "金钱").map { it.title })
        assertEquals(listOf("The Psychology of Money"), filterBooks(books, "PSYCHOLOGY").map { it.title })
        assertEquals(0, filterBooks(books, "不存在").size)
    }

    @Test fun filterCommandsThreeAndNoMatch() {
        val cmds = UserCmd.items()
        assertEquals(3, cmds.size)
        assertEquals(3, filterCommands(cmds, "").size)
        assertEquals(listOf("/查账"), filterCommands(cmds, "查").map { it.label })
        assertEquals(listOf("/搜书"), filterCommands(cmds, "搜").map { it.label })
        assertEquals(listOf("/记账"), filterCommands(cmds, "记").map { it.label })
        assertEquals(0, filterCommands(cmds, "xyz").size)
    }

    @Test fun editIntoInputEmptyAndNonEmpty() {
        assertEquals("新消息", editIntoInput("", "新消息"))
        assertEquals("草稿\n待发", editIntoInput("草稿", "待发"))
        assertEquals("第一行\n第二行\n第三条", editIntoInput("第一行\n第二行", "第三条"))
    }

    @Test fun queueTagPadsAndRenumbers() {
        assertEquals("排队 01", queueTag(0))
        assertEquals("排队 02", queueTag(1))
        assertEquals("排队 09", queueTag(8))
        assertEquals("排队 10", queueTag(9))
        assertEquals("排队 11", queueTag(10))
    }

    @Test fun effortLabelsAndEnForFiveLevels() {
        val expected = listOf(
            EffortLevel.LOW to ("低" to "LOW"),
            EffortLevel.MEDIUM to ("中" to "MED"),
            EffortLevel.HIGH to ("高" to "HIGH"),
            EffortLevel.XHIGH to ("极高" to "XHIGH"),
            EffortLevel.MAX to ("最大" to "MAX")
        )
        for ((lvl, pair) in expected) {
            assertEquals(pair.first, effortLabel(lvl))
            assertEquals(pair.second, effortEn(lvl))
            assertEquals(lvl.label, effortLabel(lvl))
        }
        assertEquals("中", effortLabel(null))
    }
}
