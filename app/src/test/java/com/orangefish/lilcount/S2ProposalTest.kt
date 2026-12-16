package com.orangefish.lilcount

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 方案（spec-s2 §9 / §16 第 15–16 条）：`proposal.id='main'`；每次接受写一条 `proposal_rev` 且
 * `version` +1；回滚 = 新增一版，历史不减；上限 200 版。
 */
class S2ProposalTest : S2ServicesTestBase() {

    private fun body(pct: Int) = """{"targets":[{"cat":"股票","pct":$pct}],"trades":[],"dca":[]}"""

    private fun propose(pct: Int, reason: String = "调整股债比") =
        svc.proposalPropose("""{"reason":"$reason","source":"对话","body":${body(pct)}}""", "run-p", 1)

    private fun accept(json: String) = svc.confirmResolve(JSONObject(json).getString("card"), "accept")

    /* 第 15 条：propose 不写库，接受才 +1 版，id 固定 main */
    @Test
    fun proposeThenAcceptWritesOneRev() {
        assertEquals(0, svc.proposalRevs())
        assertEquals(0, svc.proposalVersion())
        val r = propose(40)
        assertTrue("propose 必须返回卡 id: $r", r.contains("\"card\""))
        assertEquals("propose 不得写库", 0, svc.proposalRevs())

        assertTrue(accept(r).contains("\"ok\":true"))
        assertEquals(1, svc.proposalRevs())
        assertEquals(1, svc.proposalVersion())
        rawDb().use { db ->
            db.rawQuery("SELECT id, version FROM proposal", null).use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("proposal.id 固定 'main'", "main", c.getString(0))
                assertEquals(1, c.getInt(1))
            }
            db.rawQuery("SELECT version, reason FROM proposal_rev", null).use { c ->
                assertTrue(c.moveToFirst()); assertEquals(1, c.getInt(0)); assertEquals("调整股债比", c.getString(1))
            }
        }
    }

    /* 第 16 条：回滚 = 新增一版，历史不减 */
    @Test
    fun rollbackAddsVersionAndNeverShrinksHistory() {
        accept(propose(40, "第一版"))
        accept(propose(60, "第二版"))
        assertEquals(2, svc.proposalVersion())
        val show = JSONObject(svc.proposalShow())
        assertEquals(2, show.getInt("version"))
        assertEquals("show 只带最近 5 版摘要", 2, show.getJSONArray("revs").length())

        assertTrue(
            accept(svc.proposalPropose("""{"reason":"回滚到第 1 版","source":"用户","body":${body(40)}}""", "run-p", 2))
                .contains("\"ok\":true")
        )
        assertEquals("回滚也是新增一版", 3, svc.proposalVersion())
        assertEquals("历史条数只增不减", 3, svc.proposalRevs())
        rawDb().use { db ->
            db.rawQuery("SELECT body FROM proposal WHERE id='main'", null).use { c ->
                assertTrue(c.moveToFirst()); assertEquals(body(40), c.getString(0))
            }
        }
        val revs = JSONObject(svc.proposalShow()).getJSONArray("revs")
        assertEquals(3, revs.length())
        assertEquals("按版本倒序", 3, revs.getJSONObject(0).getInt("version"))
    }

    /* 上限 200 版：超出提示导出，不静默删历史 */
    @Test
    fun versionCapIsTwoHundred() {
        rawDb().use { db ->
            db.execSQL(
                "INSERT OR REPLACE INTO proposal (id, body, version, updated_at) VALUES ('main',?,?,?)",
                arrayOf<Any?>(body(40), 200, System.currentTimeMillis())
            )
        }
        val res = accept(propose(50, "想再改"))
        assertTrue("到顶必须拒绝: $res", res.startsWith("ERROR"))
        assertTrue("提示要说清导出: $res", res.contains("导出"))
        assertEquals("版本不变", 200, svc.proposalVersion())
    }

    /* body 形状固定：多余字段 E_SYNTAX；缺字段补空数组 */
    @Test
    fun bodyShapeIsFixed() {
        assertError(
            "ERROR E_SYNTAX",
            svc.proposalPropose(
                """{"reason":"x","source":"y","body":{"targets":[],"trades":[],"dca":[],"extra":1}}""", "run-p", 1
            )
        )
        val ok = svc.proposalPropose(
            """{"reason":"x","source":"y","body":{"targets":[{"cat":"股票","pct":40}],"trades":[]}}""", "run-p", 1
        )
        assertTrue("缺 dca 应补空数组: $ok", ok.contains("\"card\""))
        accept(ok)
        rawDb().use { db ->
            db.rawQuery("SELECT body FROM proposal WHERE id='main'", null).use { c ->
                assertTrue(c.moveToFirst())
                val b = JSONObject(c.getString(0))
                assertEquals(3, b.length())
                assertEquals(0, b.getJSONArray("dca").length())
            }
        }
    }

    /* 卡上有字段级 diff（逐行 + / −）；show 只读 */
    @Test
    fun cardShowsDiffAndShowIsReadOnly() {
        accept(propose(40))
        propose(60, "加仓")
        val cards = JSONObject(svc.pendingCardsJson()).getJSONArray("cards")
        assertEquals(1, cards.length())
        val diff = cards.getJSONObject(0).getString("diff")
        assertTrue("必须列出新增行: $diff", diff.contains("+ "))
        assertTrue("必须列出删除行: $diff", diff.contains("− "))
        assertTrue("diff 要带具体内容: $diff", diff.contains("60") && diff.contains("40"))

        svc.confirmResolve(cards.getJSONObject(0).getString("cardId"), "cancel")
        val before = svc.proposalRevs()
        svc.proposalShow()
        svc.proposalShow()
        assertEquals("show 不得改任何东西", before, svc.proposalRevs())
        assertEquals(1, svc.proposalVersion())
    }
}
