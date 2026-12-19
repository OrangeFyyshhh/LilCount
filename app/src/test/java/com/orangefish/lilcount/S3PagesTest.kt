package com.orangefish.lilcount

import android.content.Context
import com.orangefish.lilcount.ui.pages.ClearDataOps
import com.orangefish.lilcount.ui.pages.FundLogic
import com.orangefish.lilcount.ui.pages.MemoryOps
import com.orangefish.lilcount.ui.pages.ProposalOps
import com.orangefish.lilcount.ui.pages.QueryEpoch
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** S3 修复 B：方案页（M2）/ 查询页（M3）/ 设置清空（M4）/ 记忆 minor（m7）。 */
class S3PagesTest : S2ServicesTestBase() {

    private fun body(pct: Int) = """{"targets":[{"cat":"股票","pct":$pct}],"trades":[],"dca":[]}"""

    /* M2 / 验收 #7：接受 agent diff → 版本 +1、历史新增一行、理由带书名与章节 */
    @Test
    fun proposalAcceptDiffBumpsVersionAndKeepsSource() {
        val card = svc.proposalPropose(
            """{"reason":"加仓股票","source":"《漫步华尔街》· 第 3 章","body":${body(60)}}""", "run-s3", 1)
        val cardId = JSONObject(card).getString("card")
        val pending = JSONObject(com.orangefish.lilcount.agent.CardRegistry.pendingJson())
        val arr = pending.getJSONArray("cards")
        assertEquals(1, arr.length())
        assertEquals("proposal", arr.getJSONObject(0).getString("kind"))
        assertTrue(arr.getJSONObject(0).getString("diff").contains("+ "))

        assertTrue(svc.confirmResolve(cardId, "accept").contains("\"ok\":true"))
        assertEquals(1, svc.proposalVersion())
        assertEquals(1, svc.proposalRevs())
        rawDb().use { db ->
            db.rawQuery("SELECT version, reason, source_ref FROM proposal_rev WHERE version=1", null).use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("加仓股票", c.getString(1))
                assertEquals("《漫步华尔街》· 第 3 章", c.getString(2))
            }
        }
    }

    /* M2 / 验收 #8：手改 reason=手动修改/无来源；回滚生成新版本，旧版本仍在历史；>=200 拒写 */
    @Test
    fun proposalManualEditRollbackAndVersionCap() {
        val v1 = body(40)
        val v2 = body(60)
        assertEquals("ok", ProposalOps.commit(ds, v1, "手动新建", null))
        assertEquals("ok", ProposalOps.commit(ds, v2, "手动修改", null))
        rawDb().use { db ->
            db.rawQuery("SELECT version, reason, source_ref FROM proposal_rev WHERE version=2", null).use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("手动修改", c.getString(1))
                assertTrue(c.isNull(2))
            }
        }
        assertEquals("ok", ProposalOps.commit(ds, v1, "恢复 v1", null))
        assertEquals(3, count("proposal_rev"))
        rawDb().use { db ->
            db.rawQuery("SELECT body FROM proposal WHERE id='main'", null).use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(v1, c.getString(0))
            }
            db.execSQL("UPDATE proposal SET version=200 WHERE id='main'")
        }
        assertEquals("too_many", ProposalOps.commit(ds, v2, "手动修改", null))
        rawDb().use { db ->
            db.rawQuery("SELECT version FROM proposal WHERE id='main'", null).use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(200, c.getInt(0))
            }
        }
    }

    @Test
    fun proposalSourceJumpNeedsBookAndChapter() {
        val books = """[{"id":"b12345678","title":"漫步华尔街","chapters":[{"title":"前言"},{"title":"第一章"}]}]"""
        assertEquals("b12345678" to 2, ProposalOps.parseBookJump("《漫步华尔街》· 第 3 章 · 观点摘要", books))
        assertEquals("b12345678" to 1, ProposalOps.parseBookJump("b12345678 第一章", books))
        assertNull(ProposalOps.parseBookJump("和助手的对话", books))
        assertEquals("《书名》· 第 3 章 · 观点", ProposalOps.formatReason("观点", "《书名》· 第 3 章"))
    }

    /* M3：6 位代码估值候选 / PE PB 盈利收益率口径（含 yeild 缺失回退 1/PE） */
    @Test
    fun fundIndexCandidatesAndMetricsMatch040() {
        assertEquals(listOf("SZ399006", "399006"), FundLogic.indexCandidates("399006"))
        assertEquals(listOf("SH000300", "000300"), FundLogic.indexCandidates("000300"))
        assertEquals(listOf("SZ980017", "SH980017", "CN980017", "980017"), FundLogic.indexCandidates("980017"))
        assertEquals(listOf("SH930903", "930903"), FundLogic.indexCandidates("930903"))
        assertTrue(FundLogic.indexCandidates("abc").isEmpty())

        val eva = JSONObject().put("pe", 12.5).put("pb", 1.25).put("yeild", 0.075)
            .put("eva_type", "low").put("ts", 1734300000000L)
        val m = FundLogic.metrics(eva)
        assertEquals("12.50", m.pe)
        assertEquals("1.25", m.pb)
        assertEquals("7.50%", m.yieldPct)
        assertEquals("低估", m.label)
        val fallback = FundLogic.metrics(JSONObject().put("pe", 20).put("pb", 2).put("eva_type", "high"))
        assertEquals("5.00%", fallback.yieldPct)
        assertEquals("高估", fallback.label)
        val empty = FundLogic.metrics(null)
        assertNull(empty.pe); assertNull(empty.pb); assertNull(empty.yieldPct)
        assertEquals("1.23 亿", FundLogic.formatYi("123000000"))
        assertNull(FundLogic.formatYi("--"))
    }

    @Test
    fun fundCacheRoundTripAndLegacyStorageMerge() {
        val detail = JSONObject().put("FCODE", "110020").put("SHORTNAME", "易方达")
        val eva = JSONObject().put("pe", 10).put("pb", 1)
        val decoded = FundLogic.decodeCache(FundLogic.encodeCache(detail, eva).toString())
        assertEquals("110020", decoded?.detail?.getString("FCODE"))
        assertEquals(10.0, decoded?.eva?.getDouble("pe") ?: 0.0, 0.0)
        val legacyOnly = FundLogic.decodeCache(JSONObject().put("FCODE", "000001").toString())
        assertEquals("000001", legacyOnly?.detail?.getString("FCODE"))

        val current = JSONArray().put(JSONObject().put("code", "110020").put("name", "新名字").put("at", 5000))
        val legacy = """[{"code":"110020","name":"旧名字","at":1000},{"code":"161725","name":"招商白酒","at":2000}]"""
        val merged = FundLogic.mergeLegacy(current, legacy, "\"000001\"", 9000)
        assertEquals(2, merged.log.length())
        assertEquals("110020", merged.log.getJSONObject(0).getString("code"))
        assertEquals("新名字", merged.log.getJSONObject(0).getString("name"))
        assertEquals("161725", merged.log.getJSONObject(1).getString("code"))
        assertEquals("000001", merged.recent)

        val fromRecent = FundLogic.mergeLegacy(JSONArray(), "", """["110020","000001"]""", 9000)
        assertEquals(2, fromRecent.log.length())
        assertEquals("110020", fromRecent.recent)
    }

    @Test
    fun fundQueryEpochDropsCancelledRequest() {
        val epoch = QueryEpoch()
        val g1 = epoch.begin()
        assertTrue(epoch.isCurrent(g1))
        epoch.cancel()
        assertFalse(epoch.isCurrent(g1))
        val g2 = epoch.begin()
        assertTrue(epoch.isCurrent(g2))
        assertFalse(epoch.isCurrent(g1))
    }

    /* M4：清空所有数据 = SQLite + SharedPreferences + 书籍文件 + 交互门槛 */
    @Test
    fun clearAllWipesDbPrefsAndBooks() {
        insertLedger("l1", System.currentTimeMillis(), 1200)
        rawDb().use { db ->
            db.execSQL("INSERT OR REPLACE INTO memory (id,text,state,source_run,source_turn,created_at,last_hit,hit_count,archived_at) " +
                "VALUES ('m1','记住','active','',0,1,0,0,NULL)")
            db.execSQL("INSERT OR REPLACE INTO pref (key,value) VALUES ('sound','true')")
            db.execSQL("INSERT INTO agent_queue (text, created_at) VALUES ('q', 1)")
            db.execSQL("INSERT OR REPLACE INTO agent_session (id, session_id, profile_id, model, effort, updated_at) " +
                "VALUES (1, 's1', 'p1', 'm1', 'high', 1)")
        }
        for (name in listOf("lilcount.fund", "lilcount.ui", "lilcount.data", "agent")) {
            appCtx.getSharedPreferences(name, Context.MODE_PRIVATE).edit().putString("k", "v").commit()
        }
        val bookDir = File(appCtx.filesDir, "books/b12345678").apply { mkdirs() }
        File(bookDir, "book.json").writeText("{}")
        assertTrue(ClearDataOps.clearLocal(appCtx, ds))
        assertEquals(0, count("ledger"))
        assertEquals(0, count("memory"))
        assertEquals(0, count("pref"))
        for (name in listOf("lilcount.fund", "lilcount.ui", "lilcount.data", "agent")) {
            assertTrue(appCtx.getSharedPreferences(name, Context.MODE_PRIVATE).all.isEmpty())
        }
        assertFalse(File(appCtx.filesDir, "books").exists())
        assertEquals(0, count("agent_queue"))
        assertEquals(0, count("agent_session"))
        assertTrue(ClearDataOps.TABLES.contains("book_fts"))
        assertTrue(ClearDataOps.TABLES.contains("book_progress"))
        assertTrue(ClearDataOps.TABLES.contains("agent_queue"))
        assertTrue(ClearDataOps.TABLES.contains("agent_session"))
    }

    @Test
    fun clearConfirmNeedsWordAndDelay() {
        assertFalse(ClearDataOps.canConfirm("清空", 1999, 2000))
        assertTrue(ClearDataOps.canConfirm("清空", 2000, 2000))
        assertFalse(ClearDataOps.canConfirm("", 5000, 2000))
        assertFalse(ClearDataOps.canConfirm("确定", 5000, 2000))
        assertTrue(ClearDataOps.canConfirm(" 清空 ", 2500, 2000))
    }

    /* m7 / Q：schema v4 起用 updated_at 快照检测并发修改 */
    @Test
    fun memoryConflictDetectsConcurrentEditWithoutSchemaChange() {
        assertFalse(MemoryOps.conflicts(1000L, 1000L))
        assertTrue(MemoryOps.conflicts(2000L, 1000L))
        assertTrue(MemoryOps.conflicts(0L, 1000L))
    }
}
