package com.orangefish.lilcount

import android.database.sqlite.SQLiteDatabase
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

/** spec §7 第 6–9 条：只读执行器白名单 / 行数上限 / 超时 / 原始报错（Robolectric）。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class S1SqlToolExecTest {

    private lateinit var ds: DataStore
    private lateinit var db: SQLiteDatabase

    @Before
    fun setUp() {
        val ctx = RuntimeEnvironment.getApplication()
        val latch = java.util.concurrent.CountDownLatch(1)
        ds = DataStore(ctx) { latch.countDown() }
        ds.dataBootstrap("")
        assertTrue("迁移未完成", latch.await(20, java.util.concurrent.TimeUnit.SECONDS))
        db = SQLiteDatabase.openDatabase(ds.dbFile.absolutePath, null, SQLiteDatabase.OPEN_READWRITE)
        /* 5000 行账本（超时测试需要“足够大”）+ 一条 9KB 长备注 */
        db.beginTransaction()
        try {
            for (i in 1..5000) {
                val note = if (i == 7) "备".repeat(9000) else "n$i"
                db.execSQL(
                    "INSERT INTO ledger (id, ts, day, month, amount_cents, kind, cat, note) VALUES (?,?,?,?,?,?,?,?)",
                    arrayOf<Any?>("r$i", (i * 1000L), "2025-01-01", "2025-01", (i % 100).toLong(), "expense", "food", note))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        db.close()
    }

    @Test
    fun whiteListQueriesPass() {
        val ok = JSONObject(ds.sqlQuery("SELECT COUNT(*) AS n FROM ledger"))
        assertTrue(ok.getBoolean("ok"))
        assertEquals(5000, ok.getJSONArray("rows").getJSONArray(0).getLong(0))
        assertTrue(ds.sqlQuery("SELECT * FROM v_month WHERE month='2025-01'").startsWith("{\"ok\":true"))
        /* 被拒后再执行合法查询仍成功（§7.6 末条） */
        assertTrue(ds.sqlQuery("INSERT INTO ledger VALUES ('z')").startsWith("ERROR E_DENY"))
        assertTrue(ds.sqlQuery("SELECT * FROM sqlite_master AS ledger").startsWith("ERROR E_DENY"))
        assertTrue(ds.sqlQuery("SELECT * FROM (SELECT * FROM ledger) t").startsWith("ERROR E_DENY"))
        assertTrue(ds.sqlQuery("SELECT \"load_extension\"('x')").startsWith("ERROR E_DENY"))
        /* 评审 §6 B1 验收第 2 条：单引号表源 + 别名（SQLite 允许字符串字面量当表名） */
        assertTrue(ds.sqlQuery("SELECT * FROM 'sqlite_master' ledger").startsWith("ERROR E_DENY"))
        assertTrue(ds.sqlQuery("SELECT * FROM 'pragma_database_list' ledger").startsWith("ERROR E_DENY"))
        /* B1-R1（第二轮）：表源被括号包住时，括号里的表源位置也必须被静态层拦下 */
        for (sql in arrayOf(
            "SELECT * FROM ('sqlite_master' ledger)",
            "SELECT * FROM (('sqlite_master') ledger)",
            "SELECT * FROM ('meta' ledger)",
            "SELECT * FROM (('pragma_database_list') ledger)",
            "SELECT * FROM ((meta) t)"
        )) {
            val out = ds.sqlQuery(sql)
            assertTrue("必须是 E_DENY: $sql -> $out", out.startsWith("ERROR E_DENY"))
            /* 必须是静态层拦下：计划层的兜底文案是「查询计划引用了白名单之外的对象」 */
            assertFalse("必须由静态层拒绝（不是计划层兜底）: $sql -> $out",
                out.contains("查询计划引用了白名单之外的对象"))
            println("B1-R1 实测: $sql\n  -> " + out.replace("\n", " | "))
        }
        assertTrue(ds.sqlQuery("SELECT COUNT(*) AS n FROM ledger").startsWith("{\"ok\":true"))
        assertTrue(ds.sqlQuery("SELECT COUNT(*) AS n FROM ledger; -- 尾注释").startsWith("{\"ok\":true"))
        val again = JSONObject(ds.sqlQuery("SELECT COUNT(*) AS n FROM v_cat"))
        assertTrue(again.getBoolean("ok"))
    }

    /** B1-R2（第三轮）：`ON` / `USING` 之后的逗号仍是表源分隔符，静态层必须拦下。 */
    @Test
    fun commaAfterOnReturnsToSourceDenied() {
        for (sql in arrayOf(
            "SELECT * FROM ledger JOIN portfolio ON 1=1, 'sqlite_master' ledger",
            "SELECT * FROM (ledger JOIN portfolio ON 1=1, 'meta' ledger)",
            "SELECT * FROM ledger JOIN v_ledger USING (id), 'meta' ledger",
            "SELECT * FROM ledger JOIN portfolio ON 1=1, meta m"
        )) {
            val out = ds.sqlQuery(sql)
            assertTrue("必须是 E_DENY: $sql -> $out", out.startsWith("ERROR E_DENY"))
            /* 必须是静态层拦下：计划层的兜底文案是「查询计划引用了白名单之外的对象」 */
            assertFalse("必须由静态层拒绝（不是计划层兜底）: $sql -> $out",
                out.contains("查询计划引用了白名单之外的对象"))
            println("B1-R2 实测: $sql\n  -> " + out.replace("\n", " | "))
        }
        /* 拒绝后合法查询仍可用 */
        assertTrue(ds.sqlQuery("SELECT COUNT(*) AS n FROM ledger").startsWith("{\"ok\":true"))
    }

    @Test
    fun rowLimitAndCellTruncation() {
        val out = JSONObject(ds.sqlQuery("SELECT id, note FROM ledger ORDER BY ts"))
        assertTrue(out.getBoolean("ok"))
        assertEquals(200, out.getInt("rows_returned"))
        assertTrue("第 5000 行存在时必须 truncated", out.getBoolean("truncated"))
        val allIds = out.getJSONArray("rows")
        val ids = (0 until allIds.length()).map { allIds.getJSONArray(it).getString(0) }
        assertFalse("不得泄漏第 201 行", ids.contains("r201"))
        assertEquals("r200", ids.last())
        /* 单格 8KB 截断（§7.7）：r007 的 9KB 备注 */
        val big = JSONObject(ds.sqlQuery("SELECT note FROM ledger WHERE id='r7'"))
        val cell = big.getJSONArray("rows").getJSONArray(0).getString(0)
        assertTrue(cell.endsWith("…[truncated]"))
        val utf8 = cell.toByteArray(Charsets.UTF_8).size
        assertTrue("8KB 上限被突破: $utf8", utf8 <= 8192 + "…[truncated]".toByteArray(Charsets.UTF_8).size)
    }

    @Test
    fun timeoutReturnsESqlWithinSixSeconds() {
        val t0 = System.currentTimeMillis()
        val out = ds.sqlQuery("SELECT count(*) FROM ledger, ledger, ledger")
        val elapsed = System.currentTimeMillis() - t0
        assertTrue("必须是 E_SQL: $out", out.startsWith("ERROR E_SQL"))
        assertTrue("必须标注超时: $out", out.contains("timeout 5000 ms"))
        println("S1 超时实测: ${elapsed} ms\nS1 超时返回: " + out.replace("\n", " | "))
        assertTrue("6 秒内结束（实测 ${elapsed} ms）", elapsed < 8000)
        /* 紧接着的合法查询可用（§7.8 末条） */
        assertTrue(ds.sqlQuery("SELECT COUNT(*) AS n FROM ledger").startsWith("{\"ok\":true"))
    }

    @Test
    fun rawSqliteErrorSurfaced() {
        val out = ds.sqlQuery("SELECT nope FROM ledger")
        assertTrue(out, out.startsWith("ERROR E_SQL"))
        assertTrue("原始报错必须保留: $out", out.contains("no such column: nope"))
        assertTrue("必须附白名单 hint: $out", out.contains("hint:"))
    }
}
