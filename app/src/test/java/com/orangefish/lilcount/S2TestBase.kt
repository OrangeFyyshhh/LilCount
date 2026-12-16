package com.orangefish.lilcount

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertTrue

/** S2 数据面测试共用夹具（子类各自带 Robolectric 注解）。 */
abstract class S2TestBase {

    protected lateinit var appCtx: Context
    protected lateinit var ds: DataStore
    private var opened = false

    protected val prefs get() = appCtx.getSharedPreferences("lilcount.data", Context.MODE_PRIVATE)
    protected val EMPTY = """{"ledger":[],"portfolio":[],"prefs":{}}"""

    protected fun wipe() {
        val f = File(appCtx.filesDir, "lilcount.db")
        for (s in arrayOf("", "-wal", "-shm")) File(f.path + s).delete()
        File(appCtx.filesDir, "books").deleteRecursively()
        prefs.edit().clear().commit()
    }

    protected fun openStore(raw: String): DataStore {
        val latch = CountDownLatch(1)
        val d = DataStore(appCtx) { latch.countDown() }
        d.dataBootstrap(raw)
        assertTrue("__dataReady 未回推", latch.await(20, TimeUnit.SECONDS))
        ds = d
        opened = true
        return d
    }

    protected fun closeStore() {
        if (opened) {
            ds.shutdown()
            opened = false
        }
    }

    protected fun rawDb(): SQLiteDatabase =
        SQLiteDatabase.openDatabase(ds.dbFile.absolutePath, null, SQLiteDatabase.OPEN_READWRITE)

    protected fun count(table: String): Int = rawDb().use { db ->
        db.rawQuery("SELECT COUNT(*) FROM $table", null).use { if (it.moveToFirst()) it.getInt(0) else -1 }
    }

    protected fun userVersion(db: SQLiteDatabase): Int =
        db.rawQuery("PRAGMA user_version", null).use { if (it.moveToFirst()) it.getInt(0) else -1 }

    protected fun putPref(key: String, json: String) = rawDb().use {
        it.execSQL("INSERT OR REPLACE INTO pref (key, value) VALUES (?,?)", arrayOf<Any?>(key, json))
    }

    protected fun insertLedger(id: String, ts: Long, cents: Long, cat: String = "food") {
        val c = java.util.Calendar.getInstance()
        c.timeInMillis = ts
        val day = String.format(java.util.Locale.US, "%04d-%02d-%02d",
            c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH) + 1, c.get(java.util.Calendar.DAY_OF_MONTH))
        val month = String.format(java.util.Locale.US, "%04d-%02d",
            c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH) + 1)
        rawDb().use { db ->
            db.execSQL(
                "INSERT OR REPLACE INTO ledger (id, ts, day, month, amount_cents, kind, cat, note) VALUES (?,?,?,?,?,?,?,?)",
                arrayOf<Any?>(id, ts, day, month, cents, "expense", cat, "")
            )
        }
    }
}
