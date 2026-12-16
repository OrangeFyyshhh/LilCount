package com.orangefish.lilcount

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 确认卡 + 主动指正（spec-s2 §10 / §12 / §16 第 21–22 条）：
 * 上限 3 张 / 第 4 个 E_TOOMANY；cancel 不写行；accept 同事务写 ledger + 回带镜像 + 跑一次指正。
 */
class S2CardTest : S2ServicesTestBase() {

    private fun card(json: String) = JSONObject(json).getString("card")

    private fun addOp(day: String = "2026-12-16", yuan: Double = 28.5, cat: String = "餐饮") =
        """{"op":"add","day":"$day","kind":"expense","cat":"$cat","amount_yuan":$yuan,"note":"午饭"}"""

    private fun firstCard() =
        JSONObject(svc.pendingCardsJson()).getJSONArray("cards").getJSONObject(0)

    /* 第 21 条：ledger propose 不写库 → 接受才写，且带回 lilcount.v1 镜像 */
    @Test
    fun ledgerAcceptWritesRowAndReturnsMirror() {
        val r = svc.ledgerPropose(addOp(), "run-c", 1)
        assertTrue("propose 必须返回卡 id: $r", r.contains("\"card\""))
        assertEquals("propose 不得写库", 0, count("ledger"))
        val c = firstCard()
        assertEquals("ledger", c.getString("kind"))
        assertTrue("diff 要带金额: " + c.getString("diff"), c.getString("diff").contains("28.50"))
        var label = ""
        for (i in 0 until c.getJSONArray("buttons").length()) {
            val b = c.getJSONArray("buttons").getJSONObject(i)
            if (b.getString("id") == "accept") label = b.getString("label")
        }
        assertEquals("账本卡主按钮是「记下」", "记下", label)

        val ok = svc.confirmResolve(card(r), "accept")
        assertTrue(ok.contains("\"ok\":true"))
        assertEquals("接受后多 1 行", 1, count("ledger"))
        rawDb().use { db ->
            db.rawQuery("SELECT amount_cents, kind, cat, day FROM ledger", null).use { c2 ->
                assertTrue(c2.moveToFirst())
                assertEquals("元 → 分", 2850L, c2.getLong(0))
                assertEquals("expense", c2.getString(1))
                assertEquals("餐饮", c2.getString(2))
                assertEquals("2026-12-16", c2.getString(3))
            }
        }
        val mLedger = JSONObject(JSONObject(ok).getString("mirror")).getJSONArray("ledger")
        assertEquals("镜像必须同步", 1, mLedger.length())
        assertEquals(28.5, mLedger.getJSONObject(0).getDouble("amount"), 1e-9)
        assertEquals(0, svc.pendingCards())
    }

    /* 第 22 条：取消 → 行数不变 */
    @Test
    fun ledgerCancelWritesNothing() {
        assertTrue(svc.confirmResolve(card(svc.ledgerPropose(addOp(), "run-c", 1)), "cancel").contains("\"ok\":true"))
        assertEquals("取消不得写任何行", 0, count("ledger"))
        assertEquals(0, svc.pendingCards())
    }

    /* 上限 3 张，第 4 个 E_TOOMANY；处理掉一张后又能登记 */
    @Test
    fun fourthCardIsTooMany() {
        for (i in 1..3) assertTrue(svc.ledgerPropose(addOp(yuan = 10.0 + i), "run-c", i).contains("\"card\""))
        assertEquals(3, svc.pendingCards())
        assertError("ERROR E_TOOMANY", svc.ledgerPropose(addOp(yuan = 99.0), "run-c", 4))
        assertEquals("上限不被突破", 3, svc.pendingCards())
        svc.confirmResolve(firstCard().getString("cardId"), "cancel")
        assertTrue(svc.ledgerPropose(addOp(yuan = 99.0), "run-c", 5).contains("\"card\""))
    }

    /* 删除卡：副行固定「删了就找不回来」；取消不写，接受才删 */
    @Test
    fun deleteCardHasIrreversibleWarning() {
        insertLedger("old-1", 1735689600000L, 1234L)
        val r = svc.ledgerPropose("""{"op":"delete","id":"old-1"}""", "run-c", 1)
        assertTrue(r.contains("\"card\""))
        val c = firstCard()
        assertTrue("必须写明不可恢复: " + c.getString("diff"), c.getString("diff").contains("删了就找不回来"))
        svc.confirmResolve(c.getString("cardId"), "cancel")
        assertEquals("取消后行数不变", 1, count("ledger"))
        svc.confirmResolve(card(svc.ledgerPropose("""{"op":"delete","id":"old-1"}""", "run-c", 2)), "accept")
        assertEquals(0, count("ledger"))
    }

    /* 改一笔：diff 两行（−旧 / +新） */
    @Test
    fun updateCardShowsBeforeAndAfter() {
        insertLedger("u-1", 1735689600000L, 1000L)
        val r = svc.ledgerPropose(
            """{"op":"update","id":"u-1","patch":{"amount_yuan":25.5,"cat":"日用"}}""", "run-c", 1
        )
        val diff = firstCard().getString("diff")
        assertTrue("diff 必须含旧行: $diff", diff.contains("− "))
        assertTrue("diff 必须含新行: $diff", diff.contains("+ "))
        assertTrue(diff.contains("10.00") && diff.contains("25.50"))
        svc.confirmResolve(card(r), "accept")
        rawDb().use { db ->
            db.rawQuery("SELECT amount_cents, cat FROM ledger WHERE id='u-1'", null).use { c ->
                assertTrue(c.moveToFirst()); assertEquals(2550L, c.getLong(0)); assertEquals("日用", c.getString(1))
            }
        }
    }

    /* 校验：坏日期 / 负数 / 超大金额 / 不存在的 id / 未知 op / 非 JSON */
    @Test
    fun ledgerProposeValidatesInput() {
        assertError("ERROR E_SYNTAX", svc.ledgerPropose(addOp(day = "2026-02-30"), "r", 1))
        assertError("ERROR E_SYNTAX", svc.ledgerPropose(addOp(day = "2026/12/16"), "r", 1))
        assertError("ERROR E_SYNTAX", svc.ledgerPropose(addOp(yuan = -1.0), "r", 1))
        assertError("ERROR E_SYNTAX", svc.ledgerPropose(addOp(yuan = 1e12), "r", 1))
        assertError("ERROR E_SYNTAX", svc.ledgerPropose("""{"op":"frobnicate"}""", "r", 1))
        assertError("ERROR E_SYNTAX", svc.ledgerPropose("not json", "r", 1))
        assertError("ERROR E_NOTFOUND", svc.ledgerPropose("""{"op":"delete","id":"nope"}""", "r", 1))
        assertError("ERROR E_NOTFOUND", svc.ledgerPropose("""{"op":"update","id":"nope","patch":{"note":"x"}}""", "r", 1))
        assertEquals("校验失败不得登记卡", 0, svc.pendingCards())
        assertEquals(0, count("ledger"))
    }

    /* 第 10 条：主动指正命中写角标（支出暴涨 + 单笔过大 + 单分类占比 > 60%） */
    @Test
    fun proactiveWritesBadgeOnSpendSpike() {
        val now = System.currentTimeMillis()
        insertLedger("big", now - 3600_000L, 50_000L)
        val c = java.util.Calendar.getInstance()
        for (i in 1..3) {
            c.timeInMillis = now
            c.set(java.util.Calendar.DAY_OF_MONTH, 1)
            c.add(java.util.Calendar.MONTH, -i)
            insertLedger("p$i", c.timeInMillis - 86_400_000L, 5_000L)
        }
        assertEquals(0, svc.unreadBadges())
        val text = svc.proactiveAfterWrite()
        assertTrue("命中必须返回角标文本", text != null)
        assertTrue("文本要带金额: $text", text!!.contains("¥"))
        assertEquals("命中写一条角标", 1, svc.unreadBadges())
        rawDb().use { db ->
            db.rawQuery("SELECT kind, text, read FROM agent_badge", null).use { c2 ->
                assertTrue(c2.moveToFirst())
                assertTrue(
                    "kind 必须是四条规则之一，实际: " + c2.getString(0),
                    setOf("spend_up", "big_one", "save_down", "cat_dominant").contains(c2.getString(0))
                )
                assertEquals(0, c2.getInt(2))
                assertTrue(c2.getString(1).isNotEmpty())
            }
            db.rawQuery("SELECT COUNT(*) FROM ledger", null).use { c2 ->
                assertTrue("指正只写角标，不改账本", c2.moveToFirst() && c2.getInt(0) == 4)
            }
        }
    }

    /* 指正关掉即清空；平稳账本不写角标 */
    @Test
    fun proactiveToggleAndSilence() {
        insertLedger("s1", System.currentTimeMillis() - 3600_000L, 500L, "food")
        insertLedger("s2", System.currentTimeMillis() - 7200_000L, 500L, "daily")
        assertEquals("两笔各半、无基线 → 四条规则全不命中", null, svc.proactiveAfterWrite())
        assertEquals(0, svc.unreadBadges())

        insertLedger("x", System.currentTimeMillis() - 3600_000L, 99_000L)
        svc.proactiveAfterWrite()
        assertEquals(1, svc.unreadBadges())
        putPref("agent.proactive", "false")
        assertEquals("关掉后不再命中", null, svc.proactiveAfterWrite())
        assertEquals("关掉即清空角标", 0, svc.unreadBadges())
    }

    /* 书籍删除卡（spec §10 第四类触发点） */
    @Test
    fun bookDeleteCardRequiresConfirm() {
        val r = svc.bookDeleteCard("b0123456789abcdef", "测试之书")
        assertTrue(r.contains("\"card\""))
        val c = firstCard()
        assertEquals("book_delete", c.getString("kind"))
        assertTrue(c.getString("title").contains("测试之书"))
        val ok = svc.confirmResolve(c.getString("cardId"), "accept")
        assertEquals("b0123456789abcdef", JSONObject(ok).getString("book"))
        assertEquals(0, svc.pendingCards())
        assertError("ERROR E_NOTFOUND", svc.confirmResolve("c-nope", "accept"))
    }
}
