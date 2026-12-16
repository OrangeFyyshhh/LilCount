package com.orangefish.lilcount

import android.content.Context
import android.database.sqlite.SQLiteCantOpenDatabaseException
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteDatabaseCorruptException
import android.util.Log
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.ThreadFactory
import java.util.concurrent.TimeUnit
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

/**
 * S1 数据层入口（spec-s1-data.md §3 / split §1）：
 *
 * - 库在 getFilesDir()/lilcount.db，WAL + busy_timeout + foreign_keys。
 * - 启动：JS 首屏只读 localStorage；[dataBootstrap] 复制原文入队立即返回 "queued"，
 *   单线程 worker 做迁移/开库，完成后 postJs("__dataReady", snapshot)（§1 / §3.3）。
 * - 写路径：[dataApply] 迁移中入内存队列（与迁移提交同锁同事务，§3.3），
 *   就绪后同步单笔事务提交；失败写 SharedPreferences("lilcount.data").needsReconcile。
 * - 回滚：[dataRollback] 先持久化 mode=local，停/等 worker，关库并删 db/-wal/-shm；
 *   不碰任何 localStorage 键；此后 sqlQuery 一律 E_DENY，旧 worker 不再建库/回调（§3.4）。
 * - 恢复：[dataEnable] 从 raw 重建迁移，快照再回推。
 */
class DataStore(context: Context, private val onReady: OnDataReady) {

    /** 原生 → JS：__dataReady({"state":"ready","snapshot":{...}})，snapshot 与导出同形。 */
    fun interface OnDataReady { fun onDataReady(json: String) }

    companion object {
        /**
         * S2 钩子（split §5.1 单写者）：当前进程活动的 DataStore，供 `AgentServicesFactory.create`
         * 复用**同一条写连接**（factory 只拿到 Context，拿不到 MainActivity 持有的实例）。
         * 只发布引用，不改 S1 任何行为；测试里最后构造的实例胜出。
         */
        @Volatile private var host: DataStore? = null
        fun agentHost(): DataStore? = host
    }

    init {
        host = this
    }

    /** 测试 / 自检可见：库文件位置（getFilesDir()/lilcount.db，spec §2） */
    val dbFile = File(context.filesDir, "lilcount.db")
    private val prefs = context.getSharedPreferences("lilcount.data", Context.MODE_PRIVATE)
    /** 守护 ready / conn / pending / worker；迁移的长耗时阶段不持这把锁，写操作在 !ready 时立即入队返回。 */
    private val lock = Any()
    private val pending = ArrayDeque<String>()
    @Volatile private var ready = false
    @Volatile private var conn: SQLiteDatabase? = null
    @Volatile private var generation = 0
    private var worker: ExecutorService = newWorker()

    /** 测试钩子：迁移提交前的人为延时（spec §7 第 12 条慢迁移 fixture） */
    @Volatile var slowMigration: (() -> Unit)? = null

    /** 测试辅助：迁移是否完成（写操作可同步提交） */
    val isReady: Boolean get() = synchronized(lock) { ready }

    private class AbortMigration : RuntimeException()

    private fun newWorker(): ExecutorService =
        Executors.newSingleThreadExecutor(ThreadFactory { r -> Thread(r, "lilcount-data").apply { isDaemon = true } })

    /* ---------------- 模式 ---------------- */

    /** "sqlite" / "local"；local 是回滚后的持久态（SharedPreferences）。 */
    fun mode(): String = prefs.getString("mode", "sqlite") ?: "sqlite"

    private fun isLocal(): Boolean = mode() == "local"

    /* ---------------- 启动 / 迁移 ---------------- */

    /** 复制原文入队立即返回；空串 = 空数据。local 模式不再建库（§3.4）。 */
    fun dataBootstrap(raw: String): String {
        if (isLocal()) return "queued"
        val r = raw
        val task = synchronized(lock) {
            if (isLocal()) return "queued"
            val gen = ++generation
            worker to gen
        }
        task.first.execute { doMigrate(r, task.second) }
        return "queued"
    }

    private fun doMigrate(raw: String, gen: Int) {
        var rebuilt = false
        while (true) {
            try {
                if (isLocal() || gen != generation) return
                val db = synchronized(lock) {
                    if (isLocal() || gen != generation) return
                    var c = conn
                    if (c == null) {
                        c = openDb()
                        conn = c
                    }
                    c
                }
                val uv = db.rawQuery("PRAGMA user_version", null).use {
                    if (it.moveToFirst()) it.getInt(0) else 0
                }
                val reconcile = prefs.getBoolean("needsReconcile", false)
                slowMigration?.invoke()
                if (isLocal() || gen != generation) return
                if (uv == 0 || reconcile) {
                    db.beginTransactionNonExclusive()   /* WAL 下等价 BEGIN IMMEDIATE（spec §3.2.2） */
                    var ended = false
                    try {
                        if (uv == 0) Migration.migrateInTx(db, raw) else Migration.reconcileInTx(db, raw)
                        /* S2 v2 钩子：1 → 2 追加表（幂等）；已到 v2 的 reconcile 不动结构 */
                        if (uv < Schema.USER_VERSION) Migration.migrateV2InTx(db)
                        /* 提交前在同一把锁内取空队列、同一事务应用、写版本并 COMMIT；成功后才 ready（§3.3） */
                        synchronized(lock) {
                            if (isLocal() || gen != generation) throw AbortMigration()
                            val queued = pending.toList()
                            queued.forEach { OpParser.applyOne(db, it) }
                            db.execSQL("PRAGMA user_version=" + Schema.USER_VERSION)
                            db.setTransactionSuccessful()
                            db.endTransaction()
                            ended = true
                            pending.clear()
                            prefs.edit().putBoolean("needsReconcile", false).apply()
                            ready = true
                        }
                        Log.i("LilCount.Data", "migrated uv=$uv")
                    } finally {
                        if (!ended) try { db.endTransaction() } catch (_: Exception) {}
                    }
                } else {
                    /* 重启复用已有库：迁移中入队的写操作仍按顺序落库后再开放写路径 */
                    synchronized(lock) {
                        if (isLocal() || gen != generation) return
                        db.beginTransactionNonExclusive()
                        var ended = false
                        try {
                            /* S2 v2 钩子：已有的 v1 库就地升到 user_version=2（不重建 S1 表，spec-s2 §7.1） */
                            if (uv < Schema.USER_VERSION) {
                                Migration.migrateV2InTx(db)
                                db.execSQL("PRAGMA user_version=" + Schema.USER_VERSION)
                            }
                            val queued = pending.toList()
                            queued.forEach { OpParser.applyOne(db, it) }
                            db.setTransactionSuccessful()
                            db.endTransaction()
                            ended = true
                            pending.clear()
                            ready = true
                        } finally {
                            if (!ended) try { db.endTransaction() } catch (_: Exception) {}
                        }
                    }
                }
                postReady(gen)
                return
            } catch (e: AbortMigration) {
                /* 迁移中途被回滚：不建库 / 不回调，事务已回滚（§3.4） */
                return
            } catch (e: Exception) {
                if (gen != generation || isLocal()) return
                /* §3.2.7：库损坏则删 db/-wal/-shm 后从旧键重建一次；其它异常回滚事务、
                   user_version 保持 0，不删库不删键，下次启动重试 */
                if (e is SQLiteDatabaseCorruptException || e is SQLiteCantOpenDatabaseException ||
                    isCorruptMessage(e.message)) {
                    Log.w("LilCount.Data", "db corrupt, rebuilding once", e)
                    synchronized(lock) { ready = false; closeConn() }
                    deleteDbFiles()
                    if (rebuilt) return
                    rebuilt = true
                    continue
                }
                Log.w("LilCount.Data", "migrate failed, staying on localStorage", e)
                synchronized(lock) { ready = false; closeConn() }
                return
            }
        }
    }

    private fun isCorruptMessage(msg: String?): Boolean {
        val m = msg?.lowercase() ?: return false
        return m.contains("not a database") || m.contains("database disk image is malformed") ||
            m.contains("database corrupt")
    }

    private fun openDb(): SQLiteDatabase {
        dbFile.parentFile?.mkdirs()
        if (!dbFile.exists()) dbFile.createNewFile()
        val db = SQLiteDatabase.openDatabase(
            dbFile.absolutePath, null,
            SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.NO_LOCALIZED_COLLATORS
        )
        db.rawQuery("PRAGMA journal_mode=WAL", null).use { it.moveToFirst() }
        db.rawQuery("PRAGMA busy_timeout=5000", null).use { it.moveToFirst() }
        db.rawQuery("PRAGMA foreign_keys=ON", null).use { it.moveToFirst() }
        return db
    }

    private fun closeConn() {
        try { conn?.close() } catch (_: Exception) {}
        conn = null
    }

    private fun deleteDbFiles() {
        dbFile.delete()
        File(dbFile.path + "-wal").delete()
        File(dbFile.path + "-shm").delete()
    }

    /* ---------------- 写路径 ---------------- */

    /** 一笔写操作；迁移中入队 "queued"，就绪后同步单笔事务提交 "ok"/"error"。 */
    fun dataApply(opJson: String): String {
        synchronized(lock) {
            if (isLocal()) return "error"
            if (!ready) {
                try { OpParser.parse(opJson) } catch (e: Exception) {
                    Log.w("LilCount.Data", "bad op", e)
                    return "error"
                }
                pending.add(opJson)
                return "queued"
            }
            val db = conn ?: return "error"
            return try {
                db.beginTransactionNonExclusive()
                try {
                    OpParser.applyOne(db, opJson)
                    db.setTransactionSuccessful()
                } finally {
                    db.endTransaction()
                }
                "ok"
            } catch (e: Exception) {
                prefs.edit().putBoolean("needsReconcile", true).apply()
                Log.w("LilCount.Data", "apply failed", e)
                "error"
            }
        }
    }

    /* ---------------- 回滚 / 恢复 ---------------- */

    /** 先置 mode=local（持久），停/等 worker，关库删三件；不碰任何 localStorage 键。 */
    fun dataRollback(): String {
        val w = synchronized(lock) {
            prefs.edit().putString("mode", "local").commit()
            generation++
            ready = false
            pending.clear()
            worker
        }
        w.shutdown()
        try {
            if (!w.awaitTermination(5, TimeUnit.SECONDS)) w.shutdownNow()
        } catch (_: InterruptedException) {
            w.shutdownNow()
        }
        synchronized(lock) {
            closeConn()
            deleteDbFiles()
        }
        return "ok"
    }

    /** mode 回 sqlite，从当前 raw 重建迁移（worker）。 */
    fun dataEnable(raw: String): String {
        val task = synchronized(lock) {
            prefs.edit().putString("mode", "sqlite").commit()
            val gen = ++generation
            ready = false
            if (worker.isShutdown) worker = newWorker()
            worker to gen
        }
        task.first.execute { doMigrate(raw, task.second) }
        return "ok"
    }

    /** Activity 销毁：停 worker 关库，文件留着（下次启动重开）。 */
    fun shutdown() {
        val w = synchronized(lock) {
            ready = false
            worker
        }
        w.shutdownNow()
        try { w.awaitTermination(2, TimeUnit.SECONDS) } catch (_: InterruptedException) {}
        synchronized(lock) { closeConn() }
    }

    /**
     * S2 钩子（数据面 + 测试可见）：就绪后在写连接上执行 block；未就绪 / local 返回 null。
     * 与 dataApply 同一把锁、同一条写连接（单写者假设，split §5.1）；不在 block 内开事务的真写者
     * 由调用方自己 begin/setTransactionSuccessful/end。
     */
    fun <T> withDb(block: (SQLiteDatabase) -> T): T? {
        synchronized(lock) {
            if (isLocal() || !ready) return null
            val db = conn ?: return null
            return block(db)
        }
    }

    /* ---------------- 只读 SQL / 快照 ---------------- */

    /** spec §8.1：local 或未就绪直接 E_DENY；否则走 SqlTool 的只读连接。 */
    fun sqlQuery(sql: String): String {
        synchronized(lock) {
            if (isLocal() || !ready || conn == null) {
                return "ERROR E_DENY: 数据层未就绪（local 模式或迁移未完成）\n" + SqlTool.HINT
            }
        }
        return SqlTool.run(dbFile, sql)
    }

    /** 快照与导出同形：{ledger, portfolio, prefs}；ledger 按 ts ASC, id ASC，amount 为元。 */
    fun snapshot(): String {
        synchronized(lock) {
            val db = conn ?: return "{\"ledger\":[],\"portfolio\":[],\"prefs\":{}}"
            val ledgerArr = JSONArray()
            db.rawQuery(
                "SELECT id, ts, amount_cents, kind, cat, note FROM ledger ORDER BY ts ASC, id ASC",
                null
            ).use { c ->
                while (c.moveToNext()) {
                    ledgerArr.put(
                        JSONObject()
                            .put("id", c.getString(0))
                            .put("ts", c.getLong(1))
                            .put("amount", c.getLong(2) / 100.0)
                            .put("kind", c.getString(3))
                            .put("cat", c.getString(4))
                            .put("note", c.getString(5))
                    )
                }
            }
            val portfolioArr = JSONArray()
            db.rawQuery("SELECT raw FROM portfolio ORDER BY code", null).use { c ->
                while (c.moveToNext()) portfolioArr.put(JSONObject(c.getString(0)))
            }
            val prefsObj = JSONObject()
            db.rawQuery("SELECT key, value FROM pref", null).use { c ->
                while (c.moveToNext()) {
                    val k = c.getString(0)
                    val text = c.getString(1)
                    /* pref.value 是 JSON.stringify 文本，导出时 JSON.parse 还原（§3.5） */
                    val v = try { JSONTokener(text).nextValue() } catch (_: Exception) { text }
                    prefsObj.put(k, v)
                }
            }
            return JSONObject()
                .put("ledger", ledgerArr)
                .put("portfolio", portfolioArr)
                .put("prefs", prefsObj)
                .toString()
        }
    }

    private fun postReady(gen: Int) {
        synchronized(lock) {
            if (isLocal() || gen != generation) return   // 迁移中途被回滚：旧 worker 不再回调（§3.4）
            onReady.onDataReady(JSONObject().put("state", "ready").put("snapshot", JSONObject(snapshot())).toString())
        }
    }
}
