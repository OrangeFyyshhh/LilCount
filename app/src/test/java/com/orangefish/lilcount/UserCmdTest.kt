package com.orangefish.lilcount

import com.orangefish.lilcount.agent.UserCmd
import org.junit.Assert.*
import org.junit.Test

class UserCmdTest {
    @Test fun parseThreeCommandsArgsAndUnknown() {
        val a = UserCmd.parse("  /查账 这个月餐饮花了多少 ")!!
        assertEquals(UserCmd.Kind.LEDGER, a.kind); assertEquals("这个月餐饮花了多少", a.args); assertEquals("/查账 这个月餐饮花了多少", a.raw)
        val b = UserCmd.parse("/搜书 复利 是什么")!!
        assertEquals(UserCmd.Kind.SEARCH, b.kind); assertEquals("复利 是什么", b.args)
        val c = UserCmd.parse("/记账 午餐 28 元")!!
        assertEquals(UserCmd.Kind.RECORD, c.kind); assertEquals("午餐 28 元", c.args)
        assertEquals("", UserCmd.parse("/查账")!!.args)
        for (bad in listOf("/未知 x", "普通文本 /查账 x", "//查账", "")) assertNull(UserCmd.parse(bad))
    }
    @Test fun validateEmptyArgs() {
        assertNull(UserCmd.validate("/查账")); assertNull(UserCmd.validate("/搜书 词")); assertNull(UserCmd.validate("/记账 午餐"))
        assertEquals("用法：/搜书 <关键词>", UserCmd.validate("/搜书   "))
        assertEquals("用法：/记账 <内容>", UserCmd.validate("/记账"))
        assertNull(UserCmd.validate("普通文本")); assertNull(UserCmd.validate("/未知"))
    }
    @Test fun expandKeySentencesAndDefaultQuestion() {
        val ledger = UserCmd.expand(UserCmd.parse("/查账")!!)
        assertTrue(ledger.contains("用户通过 /查账 发起查账请求。请用 run 的 sql 只读查询 ledger（可用 v_ledger / v_month / v_cat）后回答，不要修改数据。"))
        assertTrue(ledger.endsWith("问题：本月收支概览"))
        assertTrue(UserCmd.expand(UserCmd.parse("/查账 餐饮")!!).endsWith("问题：餐饮"))
        val search = UserCmd.expand(UserCmd.parse("/搜书 @三体 黑暗森林")!!)
        assertTrue(search.contains("用户通过 /搜书 发起知识库检索。请用 run 的 book search 检索（必要时 book read 读原文），回答时注明书名与章节。"))
        assertTrue(search.contains("问题：@三体 黑暗森林")); assertTrue(search.contains("只检索《三体》。"))
        val record = UserCmd.expand(UserCmd.parse("/记账 午餐 28 元")!!)
        assertTrue(record.contains("用户通过 /记账 记一笔账。请解析下面的描述并调用 run 的 ledger propose 生成确认卡；必须等用户点确认卡才能落库，不要用 sql 直接写。"))
        assertTrue(record.endsWith("描述：午餐 28 元"))
    }
    @Test fun itemsFixedOrderAndMatch() {
        val items = UserCmd.items()
        assertEquals(listOf("查账", "搜书", "记账"), items.map { it.cmd })
        assertEquals(listOf("/查账", "/搜书", "/记账"), items.map { it.label })
        assertEquals(listOf("查收支、分类、趋势", "在知识库书里检索并回答", "描述一笔账，生成确认卡"), items.map { it.hint })
        assertEquals(items, UserCmd.match("")); assertEquals(listOf("/查账"), UserCmd.match("查").map { it.label })
        assertEquals(listOf("/搜书"), UserCmd.match("书").map { it.label }); assertEquals(items, UserCmd.match("  "))
    }
}
