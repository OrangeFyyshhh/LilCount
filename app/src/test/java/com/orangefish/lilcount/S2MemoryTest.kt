package com.orangefish.lilcount

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 记忆（spec-s2 §8 / §16 第 12–14 条）：propose 不写库只给卡 id；只有 active 可 recall；
 * 衰减 30/30/30 + hit_count≥3 永不自动归档；档案四行派生。
 */
class S2MemoryTest : S2ServicesTestBase() {

    private fun card(json: String) = JSONObject(json).getString("card")

    /* 第 12 条：propose 不写库 → 点「记住」才落库，命中计数 +1 */
    @Test
    fun proposeWritesNothingUntilAccepted() {
        assertEquals(0, count("memory"))
        val r = svc.memoryPropose("我住在杭州", "run-1", 3)
        assertTrue("propose 必须返回卡 id: $r", r.contains("\"card\""))
        assertEquals("propose 不得写库", 0, count("memory"))
        assertEquals(1, svc.pendingCards())

        val ok = svc.confirmResolve(card(r), "accept")
        assertTrue(ok.contains("\"ok\":true"))
        assertEquals(1, count("memory"))
        rawDb().use { db ->
            db.rawQuery("SELECT text, state, source_run, source_turn FROM memory", null).use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("我住在杭州", c.getString(0))
                assertEquals("active", c.getString(1))
                assertEquals("run-1", c.getString(2))
                assertEquals(3, c.getInt(3))
            }
        }
        assertTrue(svc.memoryRecall(JSONObject(ok).getString("id")).contains("我住在杭州"))
        rawDb().use { db ->
            db.rawQuery("SELECT hit_count, last_hit FROM memory", null).use { c ->
                assertTrue(c.moveToFirst()); assertEquals(1, c.getInt(0)); assertTrue(!c.isNull(1))
            }
        }
    }

    /* 第 13 条：取消 → 行数不变；「先放着」→ pending，recall 一律 E_NOTFOUND */
    @Test
    fun cancelAndKeep() {
        val id = card(svc.memoryPropose("我的生日是 3 月", "run-2", 1))
        assertTrue(svc.confirmResolve(id, "cancel").contains("\"ok\":true"))
        assertEquals("cancel 不得写任何行", 0, count("memory"))
        assertEquals(0, svc.pendingCards())

        val r = svc.confirmResolve(card(svc.memoryPropose("我在攒首付", "run-3", 2)), "keep")
        assertTrue(r.contains("\"ok\":true"))
        assertEquals(1, svc.memoryCount("pending"))
        assertEquals(0, svc.memoryCount("active"))
        assertError("ERROR E_NOTFOUND", svc.memoryRecall(JSONObject(r).getString("id")))
    }

    /* 第 14 条：衰减 30/30/30 */
    @Test
    fun decayArchivesStaleAndKeepsFrequent() {
        val now = System.currentTimeMillis()
        val day = 24L * 60 * 60 * 1000
        val old = now - 31 * day
        rawDb().use { db ->
            fun put(id: String, state: String, created: Long, hits: Int) = db.execSQL(
                "INSERT INTO memory (id, text, state, source_run, source_turn, created_at, hit_count) VALUES (?,?,?,?,?,?,?)",
                arrayOf<Any?>(id, id, state, "r", 1, created, hits)
            )
            put("p-old", "pending", old, 0)        // ① pending 超 30 天 → archived
            put("a-cold", "active", old, 0)        // ② active 冷门满 30 天 → archived
            put("a-hot", "active", old, 3)         // ③ hit_count≥3 永不自动归档
            put("a-new", "active", now - 10 * day, 0)  // ④ 新记录不动
        }
        assertTrue("衰减应至少改 2 行", svc.memoryDecay(now) >= 2)
        rawDb().use { db ->
            fun state(id: String) = db.rawQuery("SELECT state FROM memory WHERE id=?", arrayOf(id))
                .use { if (it.moveToFirst()) it.getString(0) else "missing" }
            assertEquals("pending 超期必须归档", "archived", state("p-old"))
            assertEquals("active 冷门满 30 天必须归档", "archived", state("a-cold"))
            assertEquals("hit_count≥3 永不自动归档", "active", state("a-hot"))
            assertEquals("新记录不动", "active", state("a-new"))
        }
        assertError("ERROR E_NOTFOUND", svc.memoryRecall("a-cold"))

        /* 归档清理：archived_at 满 30 天且 hit_count<3 → 物理删除；高频留着 */
        rawDb().use { db ->
            db.execSQL("UPDATE memory SET archived_at=? WHERE id='p-old'", arrayOf<Any?>(old))
            db.execSQL("UPDATE memory SET archived_at=?, state='archived' WHERE id='a-hot'", arrayOf<Any?>(old))
        }
        svc.memoryDecay(now)
        rawDb().use { db ->
            fun exists(id: String) = db.rawQuery("SELECT 1 FROM memory WHERE id=?", arrayOf(id)).use { it.moveToFirst() }
            assertTrue("归档满 30 天且低频必须物理删除", !exists("p-old"))
            assertTrue("hit_count≥3 即使归档也不删", exists("a-hot"))
        }
    }

    /* 档案（§8.4）：四行派生、≤ 80 token；空称呼不注入 */
    @Test
    fun profileDerivesFromPrefsAndPortfolio() {
        rawDb().use { db ->
            db.execSQL("INSERT OR REPLACE INTO pref (key, value) VALUES ('agent.callName', '\"小鱼\"')")
            db.execSQL("INSERT OR REPLACE INTO pref (key, value) VALUES ('agent.currency', '\"$\"')")
            for ((code, name, ua) in listOf(
                Triple("000001", "华夏成长", 300L), Triple("110020", "易方达", 200L),
                Triple("161725", "招商白酒", 100L), Triple("519674", "银河创新", 50L)
            )) db.execSQL(
                "INSERT OR REPLACE INTO portfolio (code, name, raw, updated_at) VALUES (?,?,?,?)",
                arrayOf<Any?>(code, name, "{\"code\":\"$code\"}", ua)
            )
        }
        val text = JSONObject(svc.memoryProfile()).getString("text")
        assertTrue("称呼必须注入: $text", text.contains("称呼：小鱼"))
        assertTrue("货币必须注入: $text", text.contains("货币：$"))
        assertTrue("时区必须注入: $text", text.contains("时区："))
        assertTrue("常用账户取前 3: $text", text.contains("华夏成长") && text.contains("易方达"))
        assertTrue("第 4 个不该进档案: $text", !text.contains("银河创新"))
        var cjk = 0
        var other = 0
        for (c in text) if (c.code in 0x4E00..0x9FFF) cjk++ else other++
        val tokens = Math.ceil(cjk * 0.7 + other / 4.0).toInt()
        assertTrue("档案超 80 token（实际 $tokens）: $text", tokens <= 80)
    }

    @Test
    fun profileSkipsEmptyCallName() {
        assertTrue(!JSONObject(svc.memoryProfile()).getString("text").contains("称呼："))
    }
}
