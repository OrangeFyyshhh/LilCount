package com.orangefish.lilcount

import android.database.sqlite.SQLiteDatabase
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * 评审 review-s1-independent-20261216 §6 B2 / G-2：原型键 id 不得让导入丢记录。
 *
 * 本测试只看**原生侧**（`import.apply` 逐条 `INSERT OR REPLACE`）。原生侧本来正确，
 * 所以它在修复前的 `app.js` 上也是绿的——它的作用是「钉住既有语义」，与仓库外
 * `jsdomtest/s1import.js` 的 JS 侧断言合起来证明「内存条数 == 库条数」（G-2）。
 * 不断言行序：`INSERT OR REPLACE` 会把重复 id 挪到末尾，与 JS 的「保留首次位置」不同。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class S1ImportProtoIdTest {

    companion object {
        /** 5 个会命中 Object.prototype 的 id（评审 B2 验收第 1 条的原样输入）。 */
        val PROTO_IDS = listOf("constructor", "toString", "hasOwnProperty", "valueOf", "__proto__")

        fun rec(id: String, ts: Long, amount: Double, note: String = ""): JSONObject =
            JSONObject().put("id", id).put("ts", ts).put("amount", amount)
                .put("kind", "expense").put("cat", "food").put("note", note)
    }

    private lateinit var ctx: android.content.Context

    @Before
    fun setUp() {
        ctx = RuntimeEnvironment.getApplication()
    }

    /** 空库（空迁移），返回已就绪的 DataStore。 */
    private fun emptyStore(): DataStore {
        val latch = CountDownLatch(1)
        val ds = DataStore(ctx) { latch.countDown() }
        ds.dataBootstrap("")
        assertTrue("迁移未完成", latch.await(20, TimeUnit.SECONDS))
        return ds
    }

    private fun applyImport(ds: DataStore, ledger: JSONArray): String =
        ds.dataApply(
            JSONObject().put("op", "import.apply")
                .put("data", JSONObject().put("ledger", ledger)).toString()
        )

    /** 库内 (id, amount_cents) 列表，按 id 升序（行序在两侧语义不同，不断言）。 */
    private fun dbRows(ds: DataStore): List<Pair<String, Long>> {
        val db = SQLiteDatabase.openDatabase(
            ds.dbFile.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
        try {
            return db.rawQuery("SELECT id, amount_cents FROM ledger ORDER BY id", null).use { c ->
                val out = ArrayList<Pair<String, Long>>()
                while (c.moveToNext()) out.add(c.getString(0) to c.getLong(1))
                out
            }
        } finally {
            db.close()
        }
    }

    /** 评审 B2 验收第 2 条（原生半边）：5 个原型键 id → 库内 5 条。 */
    @Test
    fun protoIdImportKeepsAllFiveRows() {
        val ds = emptyStore()
        val ledger = JSONArray()
        PROTO_IDS.forEachIndexed { i, id -> ledger.put(rec(id, 1767225601000L + i, 11.0 + i)) }
        assertEquals("ok", applyImport(ds, ledger))
        val rows = dbRows(ds)
        assertEquals(5, rows.size)
        assertEquals(PROTO_IDS.sorted(), rows.map { it.first })
        ds.shutdown()
    }

    /** G-2 的原生半边：7 条输入（含重复 n1）→ 库内 6 条，id 集合一致，重复 id 取后者。 */
    @Test
    fun sevenRowsDedupToSixWithLastWins() {
        val ds = emptyStore()
        val ledger = JSONArray()
        PROTO_IDS.forEachIndexed { i, id -> ledger.put(rec(id, 1767225601000L + i, 11.0 + i)) }
        ledger.put(rec("n1", 1767225606000L, 66.0, "first"))
        ledger.put(rec("n1", 1767225606000L, 77.0, "second"))
        assertEquals("ok", applyImport(ds, ledger))
        val rows = dbRows(ds)
        assertEquals(6, rows.size)
        assertEquals((PROTO_IDS + "n1").sorted(), rows.map { it.first })
        /* 重复 id 后者胜：n1 的 amount_cents = 7700 */
        assertEquals(7700L, rows.first { it.first == "n1" }.second)
        ds.shutdown()
    }

    /**
     * 评审 B2 验收第 2 条最后一跳：镜像 → 删库三件 → 冷启动重迁，库仍不得少。
     * 即「库 → 内存 → 镜像 → 重迁」四步都不丢（真实设备数据不动，全在 Robolectric 临时 filesDir 里）。
     */
    @Test
    fun mirrorRebuildKeepsAllRows() {
        val ds = emptyStore()
        val ledger = JSONArray()
        PROTO_IDS.forEachIndexed { i, id -> ledger.put(rec(id, 1767225601000L + i, 11.0 + i)) }
        assertEquals("ok", applyImport(ds, ledger))
        val before = dbRows(ds)
        assertEquals(5, before.size)
        /* 镜像 = 导出快照（与 JS 侧 lilcount.v1 同一形状） */
        val mirror = ds.snapshot()
        assertEquals(5, JSONObject(mirror).getJSONArray("ledger").length())
        ds.shutdown()
        /* 删 db/-wal/-shm，只留镜像，模拟 user_version=0 冷启动重迁 */
        val f = File(ctx.filesDir, "lilcount.db")
        for (s in arrayOf("", "-wal", "-shm")) assertTrue(File(f.path + s).delete() || !File(f.path + s).exists())
        val latch = CountDownLatch(1)
        val ds2 = DataStore(ctx) { latch.countDown() }
        ds2.dataBootstrap(mirror)
        assertTrue("重迁未完成", latch.await(20, TimeUnit.SECONDS))
        try {
            val after = dbRows(ds2)
            assertEquals("重迁后条数不得少", 5, after.size)
            assertEquals(PROTO_IDS.sorted(), after.map { it.first })
            assertEquals(before, after)
        } finally {
            ds2.shutdown()
        }
    }
}
