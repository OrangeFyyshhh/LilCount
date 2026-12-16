package com.orangefish.lilcount

import android.database.sqlite.SQLiteDatabase
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode
import org.robolectric.RuntimeEnvironment
import java.io.File
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * S1 数据层 Robolectric 单测（spec §7 第 1–12 条中数据层部分）。
 * localStorage 键保留（第 2 条）由 jsdom 脚本覆盖；这里验证原生侧只创建 lilcount.db* 文件。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class S1DataStoreTest {

    companion object {
        /* 坏行 2 条（ts 非数字、金额负数）；重复 id "a" 后者胜；缺 kind/cat/note 各归默认 */
        val FIX_RAW = """
            {
              "ledger": [
                {"id":"a","ts":1735689600000,"amount":12.34,"kind":"expense","cat":"food","note":"午餐"},
                {"ts":1735776000000,"amount":0},
                {"id":"a","ts":1735862400000,"amount":5,"kind":"income"},
                {"ts":"bad"},
                {"ts":1735948800000,"amount":-3},
                {"id":"b","ts":1736035200000,"amount":7,"kind":"save","cat":"emergency"}
              ],
              "portfolio": [{"code":"000001","name":"华夏成长","updatedAt":123,"extra":"keep"}],
              "prefs": {"scheme":"dark","sound":false}
            }
        """.trimIndent()

        fun localYm(ts: Long): String {
            val c = Calendar.getInstance()
            c.timeInMillis = ts
            return String.format("%04d-%02d", c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1)
        }
    }

    private lateinit var appCtx: android.content.Context

    @Before
    fun setUp() {
        appCtx = RuntimeEnvironment.getApplication()
    }

    private fun openStore(raw: String = FIX_RAW, slow: Boolean = false): Pair<DataStore, CountDownLatch> {
        val latch = CountDownLatch(1)
        val ds = DataStore(appCtx) { latch.countDown() }
        if (slow) ds.slowMigration = { Thread.sleep(400) }
        ds.dataBootstrap(raw)
        return ds to latch
    }

    private fun rawDb(path: String): SQLiteDatabase =
        SQLiteDatabase.openDatabase(path, null, SQLiteDatabase.OPEN_READWRITE)

    private fun dbCount(ds: DataStore): Int {
        val db = rawDb(ds.dbFile.absolutePath)
        val n = db.rawQuery("SELECT COUNT(*) AS n FROM ledger", null).use { if (it.moveToFirst()) it.getInt(0) else 0 }
        db.close()
        return n
    }

    /* ---------------- §7.1 迁移条数 / 金额逐条相等 ---------------- */
    @Test
    fun migrationCountsAndSums() {
        val (ds, latch) = openStore()
        assertTrue("__dataReady 未回推", latch.await(20, TimeUnit.SECONDS))
        val snap = JSONObject(ds.snapshot())
        val ledger = snap.getJSONArray("ledger")
        assertEquals(3, ledger.length())
        var sumCents = 0L
        for (i in 0 until ledger.length()) {
            val r = ledger.getJSONObject(i)
            sumCents += Math.round(r.getDouble("amount") * 100)
        }
        assertEquals(1200, sumCents)   // 500 + 0 + 700（重复 id "a" 后者胜，只留 5）
        val r0 = ledger.getJSONObject(0)
        assertEquals("legacy-1-1735776000000", r0.getString("id"))
        assertEquals("expense", r0.getString("kind"))
        assertEquals("other", r0.getString("cat"))
        assertEquals("", r0.getString("note"))
        val r1 = ledger.getJSONObject(1)
        assertEquals("a", r1.getString("id"))
        assertEquals("income", r1.getString("kind"))
        assertEquals(5.0, r1.getDouble("amount"), 1e-9)   // 重复 id 后者胜
        assertEquals("b", ledger.getJSONObject(2).getString("id"))
        assertEquals("save", ledger.getJSONObject(2).getString("kind"))
        val db = rawDb(ds.dbFile.absolutePath)
        db.rawQuery("SELECT day, month FROM ledger WHERE id='a'", null).use { c ->
            assertTrue(c.moveToFirst())
            val ts = 1735862400000L
            val cal = Calendar.getInstance().apply { timeInMillis = ts }
            assertEquals(
                String.format("%04d-%02d-%02d", cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH)),
                c.getString(0))
            assertEquals(localYm(ts), c.getString(1))
        }
        db.close()
        ds.shutdown()
    }

    /* ---------------- §7.2 原生侧只落 lilcount.db*，不碰 localStorage 键 ---------------- */
    @Test
    fun onlyDbFilesCreated() {
        val (ds, latch) = openStore()
        assertTrue(latch.await(20, TimeUnit.SECONDS))
        val files = appCtx.filesDir.listFiles() ?: throw AssertionError("filesDir 为空")
        for (f in files) {
            assertTrue(f.name, f.name.startsWith("lilcount.db"))
        }
        ds.shutdown()
    }

    /* ---------------- §7.3 幂等重跑：条数 / 金额 / migrate_skipped 不翻倍 ---------------- */
    @Test
    fun idempotentRerun() {
        val (ds, latch) = openStore()
        assertTrue(latch.await(20, TimeUnit.SECONDS))
        val skipped1 = dbSkipped(ds)
        val count1 = dbCount(ds)
        assertEquals(2, skipped1)
        assertEquals(3, count1)
        /* 人为把 user_version 改回 0 重跑 */
        val db = rawDb(ds.dbFile.absolutePath)
        db.execSQL("PRAGMA user_version=0")
        db.close()
        val latch2 = CountDownLatch(1)
        val events = DataStore(appCtx) { latch2.countDown() }
        events.dataBootstrap(FIX_RAW)
        assertTrue(latch2.await(20, TimeUnit.SECONDS))
        assertEquals(count1, dbCount(events))
        assertEquals(skipped1, dbSkipped(events))
        events.shutdown()
        ds.shutdown()
    }

    private fun dbSkipped(ds: DataStore): Int {
        val db = rawDb(ds.dbFile.absolutePath)
        val v = db.rawQuery("SELECT value FROM meta WHERE key=?", arrayOf("migrate_skipped")).use {
            if (it.moveToFirst() && !it.isNull(0)) it.getString(0).toInt() else -1
        }
        db.close()
        return v
    }

    /* ---------------- §7.4 导出 / 导入兼容 ---------------- */
    @Test
    fun exportImportRoundTrip() {
        val (ds, latch) = openStore()
        assertTrue(latch.await(20, TimeUnit.SECONDS))
        val snap = JSONObject(ds.snapshot())
        val before = snap.getJSONArray("ledger").length()
        /* S1 自身导出 → import.apply → 条数一致 */
        assertEquals("ok", ds.dataApply(
            JSONObject().put("op", "import.apply").put("data", snap).toString()))
        assertEquals(before, dbCount(ds))
        /* 0.40 式备份：缺 portfolio、含 foods、缺 kind → 导入成功且 kind 归 expense */
        val legacy = JSONObject()
            .put("ledger", JSONArray()
                .put(JSONObject().put("ts", 1735689600000).put("amount", 3))
                .put(JSONObject().put("ts", 1735776000000).put("amount", 4.5).put("kind", "save"))
            )
            .put("foods", JSONArray().put("x"))
            .put("prefs", JSONObject().put("haptic", false))
        assertEquals("ok", ds.dataApply(
            JSONObject().put("op", "import.apply").put("data", legacy).toString()))
        val db = rawDb(ds.dbFile.absolutePath)
        val kinds = db.rawQuery("SELECT kind FROM ledger WHERE ts=1735689600000", null).use {
            val s = ArrayList<String>()
            while (it.moveToNext()) s.add(it.getString(0))
            s
        }
        assertEquals(listOf("expense"), kinds)
        /* prefs 只合并出现的键：haptic=false，sound 保持迁移时的 false */
        db.rawQuery("SELECT value FROM pref WHERE key='haptic'", null).use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("false", c.getString(0))
        }
        db.close()
        /* 非法账目整包拒绝：负数金额 → error，库不变 */
        val badCount = dbCount(ds)
        val bad = JSONObject()
            .put("op", "import.apply")
            .put("data", JSONObject().put("ledger", JSONArray().put(JSONObject().put("ts", 1).put("amount", -1))))
            .toString()
        assertEquals("error", ds.dataApply(bad))
        assertEquals(badCount, dbCount(ds))
        ds.shutdown()
    }

    /* ---------------- §7.5 视图逐分一致 ---------------- */
    @Test
    fun viewsMatchSource() {
        val (ds, latch) = openStore()
        assertTrue(latch.await(20, TimeUnit.SECONDS))
        /* v_ledger：逐行与源记录一致 */
        val vLedger = JSONObject(ds.sqlQuery("SELECT * FROM v_ledger ORDER BY ts, id"))
        assertTrue(vLedger.getBoolean("ok"))
        val rows = vLedger.getJSONArray("rows")
        assertEquals(3, rows.length())
        /* 按 ts ASC：legacy-1(…7600000) < a(…8624000) < b(…0352000)；重复 id a 后者胜 */
        val r0 = rows.getJSONArray(0)
        assertEquals("legacy-1-1735776000000", r0.getString(0))
        val rA = rows.getJSONArray(1)
        assertEquals("a", rA.getString(0))
        assertEquals(5.0, rA.getDouble(8), 1e-9)   // amount_yuan
        assertEquals(500, rA.getLong(7))      // amount_cents
        /* v_month：与快照按本地月份聚合逐分一致 */
        val snap = JSONObject(ds.snapshot())
        val byMonth = HashMap<String, JSONArray>()
        val byCat = HashMap<String, Pair<Double, Int>>()
        for (i in 0 until snap.getJSONArray("ledger").length()) {
            val r = snap.getJSONArray("ledger").getJSONObject(i)
            val m = localYm(r.getLong("ts"))
            val arr = byMonth.getOrPut(m) { JSONArray() }
            arr.put(r)
            val ck = m + "|" + r.getString("kind") + "|" + r.getString("cat")
            val prev = byCat[ck] ?: Pair(0.0, 0)
            byCat[ck] = Pair(prev.first + r.getDouble("amount"), prev.second + 1)
        }
        val vMonth = JSONObject(ds.sqlQuery("SELECT * FROM v_month ORDER BY month"))
        assertEquals(byMonth.size, vMonth.getJSONArray("rows").length())
        for ((m, arr) in byMonth) {
            var exp = 0.0; var inc = 0.0; var sav = 0.0
            for (i in 0 until arr.length()) {
                val r = arr.getJSONObject(i)
                when (r.getString("kind")) {
                    "expense" -> exp += r.getDouble("amount")
                    "income" -> inc += r.getDouble("amount")
                    "save" -> sav += r.getDouble("amount")
                }
            }
            val vRows = vMonth.getJSONArray("rows")
            var hit: JSONArray? = null
            for (i in 0 until vRows.length()) {
                val rr = vRows.getJSONArray(i)
                if (rr.getString(0) == m) { hit = rr; break }
            }
            assertNotNull(m, hit)
            val row = hit!!
            assertEquals(exp, row.getDouble(1), 1e-9)
            assertEquals(inc, row.getDouble(2), 1e-9)
            assertEquals(sav, row.getDouble(3), 1e-9)
            assertEquals(arr.length().toLong(), row.getLong(4))
        }
        /* v_cat 与分类汇总一致 */
        val vCat = JSONObject(ds.sqlQuery("SELECT * FROM v_cat ORDER BY month, kind, cat"))
        val catRows = vCat.getJSONArray("rows")
        assertEquals(byCat.size, catRows.length())
        for (i in 0 until catRows.length()) {
            val rr = catRows.getJSONArray(i)
            val ck = rr.getString(0) + "|" + rr.getString(1) + "|" + rr.getString(2)
            val exp = byCat[ck]
            assertNotNull(ck, exp)
            assertEquals(exp!!.first, rr.getDouble(3), 1e-9)
            assertEquals(exp.second.toLong(), rr.getLong(4))
        }
        ds.shutdown()
    }

    /* ---------------- §7.5 v_month 抽 3 个月与 0.40 账本逐分相等 ---------------- */
    @Test
    fun viewsThreeMonthsMatch040() {
        fun localTs(y: Int, m: Int, d: Int): Long = Calendar.getInstance().apply {
            set(y, m - 1, d, 12, 0, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val jan = localTs(2025, 1, 15); val feb = localTs(2025, 2, 15); val mar = localTs(2025, 3, 15)
        val raw = JSONObject()
            .put("ledger", JSONArray()
                .put(JSONObject().put("id", "j-exp").put("ts", jan).put("amount", 10.50).put("kind", "expense").put("cat", "food").put("note", "饭"))
                .put(JSONObject().put("id", "j-inc").put("ts", jan + 1000).put("amount", 100.0).put("kind", "income").put("cat", "salary").put("note", "工资"))
                .put(JSONObject().put("id", "j-sav").put("ts", jan + 2000).put("amount", 20.0).put("kind", "save").put("cat", "invest").put("note", "定投"))
                .put(JSONObject().put("id", "f-ride").put("ts", feb).put("amount", 3.33).put("kind", "expense").put("cat", "ride").put("note", ""))
                .put(JSONObject().put("id", "f-food").put("ts", feb + 1000).put("amount", 1.11).put("kind", "expense").put("cat", "food").put("note", ""))
                .put(JSONObject().put("id", "m-sav").put("ts", mar).put("amount", 50.0).put("kind", "save").put("cat", "emergency").put("note", ""))
            ).toString()
        val latch = CountDownLatch(1)
        val ds = DataStore(appCtx) { latch.countDown() }
        ds.dataBootstrap(raw)
        assertTrue(latch.await(20, TimeUnit.SECONDS))

        val vLedger = JSONObject(ds.sqlQuery("SELECT * FROM v_ledger ORDER BY ts, id"))
        val lrows = vLedger.getJSONArray("rows")
        assertEquals(6, lrows.length())
        val expectDay = arrayOf("2025-01-15", "2025-02-15", "2025-03-15")
        for (i in 0 until lrows.length()) {
            val r = lrows.getJSONArray(i)
            val ts = r.getLong(1)
            val cal = Calendar.getInstance().apply { timeInMillis = ts }
            assertEquals(String.format(Locale.US, "%04d-%02d-%02d", cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH)), r.getString(2))
            assertEquals(String.format(Locale.US, "%04d-%02d", cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1), r.getString(3))
            assertEquals(9, r.length())
            assertEquals(Math.round(r.getDouble(8) * 100), r.getLong(7))
            assertTrue(expectDay.contains(r.getString(2)))
        }

        val vMonth = JSONObject(ds.sqlQuery("SELECT * FROM v_month ORDER BY month"))
        val mrows = vMonth.getJSONArray("rows")
        assertEquals(3, mrows.length())
        val janRow = mrows.getJSONArray(0)
        assertEquals("2025-01", janRow.getString(0))
        assertEquals(10.50, janRow.getDouble(1), 1e-9)
        assertEquals(100.0, janRow.getDouble(2), 1e-9)
        assertEquals(20.0, janRow.getDouble(3), 1e-9)
        assertEquals(3, janRow.getLong(4).toInt())
        val febRow = mrows.getJSONArray(1)
        assertEquals("2025-02", febRow.getString(0))
        assertEquals(4.44, febRow.getDouble(1), 1e-9)
        assertEquals(0.0, febRow.getDouble(2), 1e-9)
        assertEquals(0.0, febRow.getDouble(3), 1e-9)
        assertEquals(2, febRow.getLong(4).toInt())
        val marRow = mrows.getJSONArray(2)
        assertEquals("2025-03", marRow.getString(0))
        assertEquals(0.0, marRow.getDouble(1), 1e-9)
        assertEquals(0.0, marRow.getDouble(2), 1e-9)
        assertEquals(50.0, marRow.getDouble(3), 1e-9)
        assertEquals(1, marRow.getLong(4).toInt())

        val vCat = JSONObject(ds.sqlQuery("SELECT * FROM v_cat ORDER BY month, kind, cat"))
        val crows = vCat.getJSONArray("rows")
        assertEquals(6, crows.length())
        val expCat = mapOf(
            "2025-01|expense|food" to Pair(10.50, 1),
            "2025-01|income|salary" to Pair(100.0, 1),
            "2025-01|save|invest" to Pair(20.0, 1),
            "2025-02|expense|food" to Pair(1.11, 1),
            "2025-02|expense|ride" to Pair(3.33, 1),
            "2025-03|save|emergency" to Pair(50.0, 1)
        )
        for (i in 0 until crows.length()) {
            val rr = crows.getJSONArray(i)
            val key = rr.getString(0) + "|" + rr.getString(1) + "|" + rr.getString(2)
            val exp = expCat[key]
            assertNotNull(key, exp)
            assertEquals(exp!!.first, rr.getDouble(3), 1e-9)
            assertEquals(exp.second.toLong(), rr.getLong(4))
        }
        ds.shutdown()
    }

    /* ---------------- §7.10 注入不存在的 tokenizer → bigram 并落库；其它异常不静默切换 ---------------- */
    @Test
    fun ftsUnknownTokenizerFallsBackToBigramAndPersists() {
        val file = File(appCtx.filesDir, "fts_probe_unknown.db")
        for (s in arrayOf("", "-wal", "-shm")) File(file.path + s).delete()
        val db = SQLiteDatabase.openOrCreateDatabase(file, null)
        try {
            db.beginTransactionNonExclusive()
            try {
                Migration.migrateInTx(db, "",
                    "CREATE VIRTUAL TABLE temp.__fts_probe USING fts4(x, tokenize=no_such_tokenizer)")
                db.setTransactionSuccessful()
            } finally { db.endTransaction() }
            val tok = db.rawQuery("SELECT value FROM meta WHERE key='fts_tokenizer'", null).use {
                if (it.moveToFirst() && !it.isNull(0)) it.getString(0) else null
            }
            assertEquals("bigram", tok)
            /* 其它异常（语法错误等）不静默切 bigram */
            assertNull(Migration.probeFts(db, "CREATE VIRTUAL TABLE temp.__fts_probe USING fts4("))
        } finally {
            db.close()
            for (s in arrayOf("", "-wal", "-shm")) File(file.path + s).delete()
        }
    }

    /* ---------------- §8.2 bigram 端到端：持仓命中、单字苹为 0 ---------------- */
    @Test
    fun ftsBigramEndToEnd() {
        val file = File(appCtx.filesDir, "fts_bigram_test.db")
        for (s in arrayOf("", "-wal", "-shm")) File(file.path + s).delete()
        val db = SQLiteDatabase.openOrCreateDatabase(file, null)
        try {
            db.execSQL("CREATE VIRTUAL TABLE t USING fts4(chunk_id UNINDEXED, text)")
            db.execSQL("INSERT INTO t(chunk_id, text) VALUES ('1', ?)",
                arrayOf(FtsTokenizer.prepareText("基金持仓成本")))
            fun hits(q: String): Int = db.rawQuery(
                "SELECT count(*) FROM t WHERE t MATCH ? AND chunk_id='1'",
                arrayOf(FtsTokenizer.bigramQuery(q))).use { if (it.moveToFirst()) it.getInt(0) else 0 }
            assertEquals(1, hits("持仓"))
            assertEquals(1, hits("基金持仓成本"))
            assertEquals(1, hits("基金 成本"))
            assertEquals(0, hits("苹"))
        } finally {
            db.close()
            for (s in arrayOf("", "-wal", "-shm")) File(file.path + s).delete()
        }
    }

    /* ---------------- §3.2.7 库损坏：删 db/-wal/-shm 后从旧键重建一次 ---------------- */
    @Test
    fun corruptDbRebuiltFromRaw() {
        val f = File(appCtx.filesDir, "lilcount.db")
        for (s in arrayOf("", "-wal", "-shm")) File(f.path + s).delete()
        f.writeText("this is not a sqlite database")
        val (ds, latch) = openStore()
        assertTrue("损坏后未重建", latch.await(20, TimeUnit.SECONDS))
        assertEquals(3, dbCount(ds))
        assertEquals(2, dbSkipped(ds))
        ds.shutdown()
    }

    /* ---------------- §3.2.8 迁移性能实测（10k / 50k，记录耗时，不做硬断言） ---------------- */
    @Test
    fun migrationPerformanceMeasured() {
        for (n in intArrayOf(10000, 50000)) {
            val f = File(appCtx.filesDir, "lilcount.db")
            for (s in arrayOf("", "-wal", "-shm")) File(f.path + s).delete()
            val arr = JSONArray()
            for (i in 0 until n) {
                arr.put(JSONObject().put("id", "p$i").put("ts", 1735689600000L + i * 1000L)
                    .put("amount", (i % 10000) / 100.0).put("kind", if (i % 3 == 0) "expense" else if (i % 3 == 1) "income" else "save")
                    .put("cat", "other").put("note", "n$i"))
            }
            val raw = JSONObject().put("ledger", arr).toString()
            val latch = CountDownLatch(1)
            val ds = DataStore(appCtx) { latch.countDown() }
            val t0 = System.currentTimeMillis()
            ds.dataBootstrap(raw)
            assertTrue(latch.await(120, TimeUnit.SECONDS))
            val ms = System.currentTimeMillis() - t0
            println("S1 迁移性能 n=$n: ${ms} ms")
            assertEquals(n, dbCount(ds))
            ds.shutdown()
        }
    }

    /* ---------------- §7.11 回滚与重建 ---------------- */
    @Test
    fun rollbackAndReenable() {
        val (ds, latch) = openStore()
        assertTrue(latch.await(20, TimeUnit.SECONDS))
        val count = dbCount(ds)
        assertEquals(3, count)
        assertEquals("ok", ds.dataRollback())
        assertFalse(ds.dbFile.exists())
        assertFalse(File(ds.dbFile.absolutePath + "-wal").exists())
        assertFalse(File(ds.dbFile.absolutePath + "-shm").exists())
        assertEquals("local", ds.mode())
        /* local 模式：bootstrap 不再建库，sqlQuery 一律 E_DENY */
        assertEquals("queued", ds.dataBootstrap(FIX_RAW))
        Thread.sleep(200)
        assertFalse(ds.dbFile.exists())
        assertTrue(ds.sqlQuery("SELECT * FROM ledger").startsWith("ERROR E_DENY"))
        /* 恢复：从 raw 重建，条数一致 */
        assertEquals("ok", ds.dataEnable(FIX_RAW))
        assertTrue("重建未回推", waitReady(ds, 20000))
        assertEquals(count, dbCount(ds))
        ds.shutdown()
    }

    private fun waitReady(ds: DataStore, ms: Long): Boolean {
        val t0 = System.currentTimeMillis()
        while (!ds.isReady && System.currentTimeMillis() - t0 < ms) Thread.sleep(50)
        return ds.isReady
    }

    /* ---------------- §7.12 慢迁移不阻塞首屏 + 提交前被杀 ---------------- */
    @Test
    fun slowMigrationDoesNotBlockAndKillKeepsMirror() {
        val ds = DataStore(appCtx) {}
        ds.slowMigration = { Thread.sleep(400) }
        val t0 = System.currentTimeMillis()
        assertEquals("queued", ds.dataBootstrap(FIX_RAW))
        assertTrue("bootstrap 必须立即返回", System.currentTimeMillis() - t0 < 500)
        assertEquals("queued", ds.dataApply(
            JSONObject().put("op", "ledger.upsert")
                .put("record", JSONObject().put("id", "k1").put("ts", 1736121600000).put("amount", 9.99))
                .toString()))
        assertTrue("提交前被杀：迁移未完成", !ds.isReady)
        ds.shutdown()   // 模拟进程在提交前被杀：库停在 user_version=0 / 不存在
        Thread.sleep(100)

        /* 重启：从 localStorage 镜像重迁——镜像里那笔仍在（JS 侧已写），库重建后包含它 */
        val mirror = JSONObject(FIX_RAW).put("ledger",
            JSONObject(FIX_RAW).getJSONArray("ledger").put(JSONObject().put("id", "k1")
                .put("ts", 1736121600000).put("amount", 9.99))
        )
        val ds3 = DataStore(appCtx) {}
        ds3.dataBootstrap(mirror.toString())
        assertTrue(ds3.isReady || waitReady(ds3, 20000))
        val snap = JSONObject(ds3.snapshot())
        assertEquals(4, snap.getJSONArray("ledger").length())
        val foundK1 = (0 until snap.getJSONArray("ledger").length())
            .map { snap.getJSONArray("ledger").getJSONObject(it) }
            .any { it.getString("id") == "k1" }
        assertTrue(foundK1)
        ds3.shutdown()

        /* 正常路径：慢迁移完成后入队写操作随快照回推 */
        val (ds4, latch4) = openStore(slow = true)
        assertEquals("queued", ds4.dataApply(
            JSONObject().put("op", "ledger.upsert")
                .put("record", JSONObject().put("id", "k2").put("ts", 1736208000000).put("amount", 1))
                .toString()))
        assertTrue("慢迁移未回推", latch4.await(20, TimeUnit.SECONDS))
        val snap4 = JSONObject(ds4.snapshot())
        val found = (0 until snap4.getJSONArray("ledger").length())
            .map { snap4.getJSONArray("ledger").getJSONObject(it) }
            .any { it.getString("id") == "k2" }
        assertTrue("快照必须包含入队写操作", found)
        ds4.shutdown()
    }

    /* ---------------- §7.10 FTS 探测（API 36 预期 icu；Robolectric 环境按实测记） ---------------- */
    @Test
    fun ftsProbe() {
        val (ds, latch) = openStore()
        assertTrue(latch.await(20, TimeUnit.SECONDS))
        val db = rawDb(ds.dbFile.absolutePath)
        val tok = db.rawQuery("SELECT value FROM meta WHERE key='fts_tokenizer'", null).use {
            if (it.moveToFirst() && !it.isNull(0)) it.getString(0) else ""
        }
        db.close()
        assertTrue("fts_tokenizer 必须落库 icu/bigram，实际='$tok'",
            tok == "icu" || tok == "bigram")
        println("S1 FTS 探测（Robolectric SDK 34）: " + tok)
        if (tok == "bigram") {
            /* bigram 下 持仓 命中、单字 苹 为 0 */
            val db2 = rawDb(ds.dbFile.absolutePath)
            db2.execSQL("CREATE VIRTUAL TABLE book_fts_test USING fts4(chunk_id UNINDEXED, text)")
            db2.execSQL("INSERT INTO book_fts_test(chunk_id, text) VALUES ('1', ?)",
                arrayOf(FtsTokenizer.prepareText("基金持仓成本")))
            val hit = db2.rawQuery(
                "SELECT count(*) AS n FROM book_fts_test WHERE book_fts_test MATCH ? AND chunk_id='1'",
                arrayOf(FtsTokenizer.bigramQuery("持仓"))).use { if (it.moveToFirst()) it.getInt(0) else 0 }
            assertEquals(1, hit)
            val single = db2.rawQuery(
                "SELECT count(*) AS n FROM book_fts_test WHERE book_fts_test MATCH ? AND chunk_id='1'",
                arrayOf(FtsTokenizer.bigramQuery("苹"))).use { if (it.moveToFirst()) it.getInt(0) else 0 }
            assertEquals(0, single)
            db2.close()
        }
        ds.shutdown()
    }

    /* ---------------- §7.8/9 超时与原始报错走 SqlToolExecTest ---------------- */
}
