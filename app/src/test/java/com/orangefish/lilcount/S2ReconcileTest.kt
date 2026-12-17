package com.orangefish.lilcount

import android.database.sqlite.SQLiteDatabase
import java.io.File
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * S1 遗留 1（`PROJECT.md §11`）：`needsReconcile` 端到端 ——
 * 写失败置位 → 重启 → 从 `lilcount.v1` 对齐 → 标志清掉、行数对齐、v2 表还在。
 *
 * 既有 S1 测试只覆盖 `dataApply` 返回 "error"，没走「重启 + reconcile」这条真路径。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class S2ReconcileTest : S2TestBase() {

    private val BASE = """
        {"ledger":[{"id":"keep","ts":1735689600000,"amount":12.34,"kind":"expense","cat":"food","note":"午餐"}],
         "portfolio":[{"code":"000001","name":"华夏成长"}],
         "prefs":{"sound":false,"scheme":"dark"}}
    """.trimIndent()

    @Before
    fun setUp() {
        appCtx = RuntimeEnvironment.getApplication()
        wipe()
    }

    @After
    fun tearDown() {
        closeStore()
        wipe()
    }

    /* 端到端：置位 → 重启 → 以镜像为准整表对齐 */
    @Test
    fun flagSetRestartReconcilesFromMirror() {
        /* ① 首次迁移到 v2 */
        openStore(BASE)
        closeStore()
        rawDb().use { assertEquals(3, userVersion(it)) }

        /* ② 写失败置位（等价于 dataApply 抛异常那条分支） */
        prefs.edit().putBoolean("needsReconcile", true).commit()
        assertTrue("前置：标志必须已置位", prefs.getBoolean("needsReconcile", false))

        /* ③ 镜像多一行、库里多一行（两边不对称，才能验证「以镜像为准」） */
        val mirror = JSONObject(BASE).apply {
            getJSONArray("ledger").put(
                JSONObject().put("id", "mirror-only").put("ts", 1735776000000L)
                    .put("amount", 5.0).put("kind", "expense").put("cat", "other").put("note", "只在镜像里")
            )
        }
        rawDb().use { db ->
            db.execSQL(
                "INSERT INTO ledger (id, ts, day, month, amount_cents, kind, cat, note) " +
                    "VALUES ('db-only', 1735862400000, '2025-01-03', '2025-01', 700, 'expense', 'other', '只在库里')"
            )
            assertEquals(2, count("ledger"))
        }

        /* ④ 重启：走 reconcile 分支 */
        openStore(mirror.toString())
        assertTrue("reconcile 成功后 needsReconcile 必须清掉", !prefs.getBoolean("needsReconcile", false))
        rawDb().use { db ->
            assertEquals("reconcile 不动 user_version", 3, userVersion(db))
            assertEquals("行数必须与镜像一致", 2, count("ledger"))
            assertEquals(1, count("portfolio"))
            db.rawQuery("SELECT id FROM ledger ORDER BY id", null).use { c ->
                val ids = ArrayList<String>()
                while (c.moveToNext()) ids.add(c.getString(0))
                assertEquals("孤儿行被清、镜像行进库", listOf("keep", "mirror-only"), ids)
            }
            db.rawQuery("SELECT value FROM pref WHERE key='scheme'", null).use { c ->
                assertTrue(c.moveToFirst()); assertEquals("\"dark\"", c.getString(0))
            }
            db.rawQuery("SELECT name FROM sqlite_master WHERE name='memory'", null).use {
                assertTrue("v2 表结构没被 reconcile 抹掉", it.moveToFirst())
            }
        }
        assertEquals("快照与镜像同形", 2, JSONObject(ds.snapshot()).getJSONArray("ledger").length())

        /* ⑤ 再重启：标志已清，走普通分支，数据不变（幂等） */
        closeStore()
        openStore(mirror.toString())
        rawDb().use { db -> assertEquals(2, count("ledger")); assertEquals(3, userVersion(db)) }
    }

    /* 未置位时不得 reconcile（不误删 DB-only 行） */
    @Test
    fun noFlagKeepsDbRows() {
        openStore(BASE)
        closeStore()
        rawDb().use { db ->
            db.execSQL(
                "INSERT INTO ledger (id, ts, day, month, amount_cents, kind, cat, note) " +
                    "VALUES ('db-only', 1735862400000, '2025-01-03', '2025-01', 700, 'expense', 'other', '')"
            )
        }
        openStore(BASE)
        assertEquals("未置位时不得抹掉 DB 行", 2, count("ledger"))
    }

    /* 迁移中途提交的写操作与 reconcile 同事务，不被丢 */
    @Test
    fun queuedWriteSurvivesReconcile() {
        openStore(BASE)
        closeStore()
        prefs.edit().putBoolean("needsReconcile", true).commit()
        val latch = CountDownLatch(1)
        ds = DataStore(appCtx) { latch.countDown() }
        ds.slowMigration = { Thread.sleep(300) }
        ds.dataBootstrap(BASE)
        assertEquals(
            "迁移中提交的写操作应入队",
            "queued",
            ds.dataApply(
                """{"op":"ledger.upsert","record":{"id":"queued","ts":1736035200000,"amount":9.9,"kind":"save","cat":"emergency"}}"""
            )
        )
        assertTrue(latch.await(20, TimeUnit.SECONDS))
        assertEquals("reconcile 后再应用队列", 2, count("ledger"))
        rawDb().use { db ->
            db.rawQuery("SELECT COUNT(*) FROM ledger WHERE id='queued'", null).use {
                assertTrue(it.moveToFirst()); assertEquals(1, it.getInt(0))
            }
        }
    }

    /* 未就绪时 sql 一律 E_DENY */
    @Test
    fun sqlDeniedBeforeReady() {
        val d = DataStore(appCtx) { }
        val r = d.sqlQuery("SELECT 1")
        assertTrue("未就绪时必须 E_DENY，实际: $r", r.startsWith("ERROR E_DENY"))
        d.shutdown()
    }
}

