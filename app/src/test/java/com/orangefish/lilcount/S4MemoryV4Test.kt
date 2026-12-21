package com.orangefish.lilcount
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import com.orangefish.lilcount.agent.MemoryStore
import com.orangefish.lilcount.ui.pages.MemoryOps
import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
/** S4 记忆表补 updated_at（design/agent/spec-memory-updated-at.md §4）：T1–T8。 */
class S4MemoryV4Test : S2ServicesTestBase() {
    private val OLD_DDL = """CREATE TABLE memory (id TEXT PRIMARY KEY, text TEXT NOT NULL,
        state TEXT NOT NULL CHECK (state IN ('active','pending','archived')),
        source_run TEXT NOT NULL, source_turn INTEGER NOT NULL, created_at INTEGER NOT NULL,
        last_hit INTEGER, hit_count INTEGER NOT NULL DEFAULT 0, archived_at INTEGER)"""
    private val FULL_INSERT = "INSERT INTO memory (id, text, state, source_run, source_turn, " +
        "created_at, last_hit, hit_count, archived_at, updated_at) VALUES (?,?,?,?,?,?,?,?,?,?)"
    private fun <T> rawDbUse(block: (SQLiteDatabase) -> T): T = rawDb().use(block)
    private fun cols(db: SQLiteDatabase): List<String> {
        val out = ArrayList<String>()
        db.rawQuery("PRAGMA table_info(memory)", null).use { c -> while (c.moveToNext()) out.add(c.getString(1)) }
        return out
    }
    private fun rows9(db: SQLiteDatabase): List<List<String?>> {
        val out = ArrayList<List<String?>>()
        db.rawQuery("SELECT id, text, state, source_run, source_turn, created_at, last_hit, hit_count, archived_at " +
            "FROM memory ORDER BY id", null).use { c ->
            while (c.moveToNext()) out.add((0 until 9).map { if (c.isNull(it)) null else c.getString(it) })
        }
        return out
    }
    private fun updated(db: SQLiteDatabase): List<Long> {
        val out = ArrayList<Long>()
        db.rawQuery("SELECT updated_at FROM memory ORDER BY id", null).use { c -> while (c.moveToNext()) out.add(c.getLong(0)) }
        return out
    }
    private fun exec(sql: String, args: Array<Any?>? = null) = rawDb().use { if (args == null) it.execSQL(sql) else it.execSQL(sql, args) }
    private fun <T> cell(sql: String, block: (Cursor) -> T): T = rawDb().use { db ->
        db.rawQuery(sql, null).use { c -> assertTrue(c.moveToFirst()); block(c) } }
    /* T1 新库 DDL：updated_at INTEGER NOT NULL DEFAULT 0，user_version = 4 */
    @Test fun t1NewDbHasUpdatedAtColumn() {
        openStore(EMPTY)
        rawDbUse { db ->
            assertEquals(6, userVersion(db))
            var found = false
            db.rawQuery("PRAGMA table_info(memory)", null).use { c ->
                while (c.moveToNext()) if (c.getString(1) == "updated_at") {
                    found = true; assertEquals(1, c.getInt(3)); assertEquals("0", c.getString(4))
                }
            }
            assertTrue("新库 memory 缺 updated_at 列", found)
        }
        assertEquals(6, Schema.USER_VERSION)
    }
    /* T2 v3 → v4 原地迁移：旧行 updated_at == created_at，其余 9 列与行数不变 */
    @Test fun t2MigratesV3ToV4InPlace() {
        closeStore(); wipe()
        val file = File(appCtx.filesDir, "lilcount.db")
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.beginTransactionNonExclusive()
            try {
                Migration.migrateInTx(db, EMPTY); Migration.migrateV2InTx(db); Migration.migrateV3InTx(db)
                db.execSQL("DROP TABLE memory"); db.execSQL(OLD_DDL)
                val ins9 = "INSERT INTO memory (id, text, state, source_run, source_turn, created_at, last_hit, hit_count, archived_at) VALUES (?,?,?,?,?,?,?,?,?)"
                db.execSQL(ins9, arrayOf<Any?>("m1", "正文一", "active", "run-a", 2, 1000L, 1500L, 2, null))
                db.execSQL(ins9, arrayOf<Any?>("m2", "正文二", "archived", "run-b", 3, 2000L, null, 1, 2500L))
                db.execSQL("DROP INDEX IF EXISTS idx_memory_state"); db.execSQL("PRAGMA user_version=3")
                db.setTransactionSuccessful()
            } finally { db.endTransaction() }
            assertEquals(3, userVersion(db)); assertFalse("前置：v3 旧表无 updated_at", cols(db).contains("updated_at"))
        }
        val before = SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READWRITE).use { rows9(it) }
        openStore(EMPTY)
        rawDbUse { db ->
            assertEquals(6, userVersion(db)); assertTrue("升级后缺 updated_at", cols(db).contains("updated_at"))
            assertEquals("旧字段与行数必须不变", before, rows9(db)); assertEquals(2, before.size)
            assertEquals(listOf(1000L, 2000L), updated(db))
        }
    }
    /* T3 迁移幂等：v4 库事务内再跑 migrateV4InTx + migrateTo(db,3) 不抛错、结构与值不变 */
    @Test fun t3MigrationIsIdempotent() {
        assertTrue(MemoryStore(ds).insert("m1", "正文", "active", "run-1", 1, 1234L))
        val beforeCols = rawDbUse { cols(it) }; val beforeRows = rawDbUse { rows9(it) }; val beforeUpdated = rawDbUse { updated(it) }
        ds.withDb { db ->
            db.beginTransactionNonExclusive()
            try { Migration.migrateV4InTx(db); Migration.migrateTo(db, 3); db.setTransactionSuccessful() }
            finally { db.endTransaction() }
        }
        rawDbUse { db ->
            assertEquals(beforeCols, cols(db)); assertEquals(beforeRows, rows9(db))
            assertEquals(beforeUpdated, updated(db)); assertEquals(listOf(1234L), updated(db))
        }
    }
    /* T4 insert 刷新：created_at == updated_at == now；服务端 accept 落库同值且 > 0 */
    @Test fun t4InsertSetsUpdatedAt() {
        val now = 1700000000000L
        assertTrue(MemoryStore(ds).insert("m1", "正文", "active", "run-1", 2, now))
        rawDbUse { db ->
            db.rawQuery("SELECT created_at, updated_at FROM memory WHERE id='m1'", null).use { c ->
                assertTrue(c.moveToFirst()); assertEquals(now, c.getLong(0)); assertEquals(now, c.getLong(1))
            }
        }
        val id = JSONObject(svc.confirmResolve(JSONObject(svc.memoryPropose("偏好", "run-2", 1)).getString("card"), "accept")).getString("id")
        rawDbUse { db ->
            db.rawQuery("SELECT created_at, updated_at FROM memory WHERE id=?", arrayOf(id)).use { c ->
                assertTrue(c.moveToFirst()); assertTrue(c.getLong(0) > 0L); assertEquals(c.getLong(0), c.getLong(1))
            }
        }
    }
    /* T5 recall 刷新：hit_count == 1、last_hit == updated_at > 1000 */
    @Test fun t5RecallRefreshesUpdatedAt() {
        exec(FULL_INSERT, arrayOf<Any?>("m5", "旧记忆", "active", "r", 1, 1000L, null, 0, null, 1000L))
        assertTrue(svc.memoryRecall("m5").contains("旧记忆"))
        rawDbUse { db ->
            db.rawQuery("SELECT hit_count, last_hit, updated_at FROM memory WHERE id='m5'", null).use { c ->
                assertTrue(c.moveToFirst()); assertEquals(1, c.getInt(0))
                assertEquals(c.getLong(1), c.getLong(2)); assertTrue(c.getLong(2) > 1000L)
            }
        }
    }
    /* T6 编辑 / 状态切换刷新 updated_at；归档写 archived_at，非归档 archived_at IS NULL */
    @Test fun t6SaveTextAndSetStateRefreshUpdatedAt() {
        exec("INSERT INTO memory (id, text, state, source_run, source_turn, created_at, updated_at) " +
            "VALUES ('m6','旧正文','active','r',1,1000,1000)")
        val sql = "SELECT text, state, archived_at, updated_at FROM memory WHERE id='m6'"
        assertTrue(MemoryOps.saveText(ds, "m6", "新正文", 5000L))
        cell(sql) { assertEquals("新正文", it.getString(0)); assertEquals(5000L, it.getLong(3)) }
        assertTrue(MemoryOps.setState(ds, "m6", "archived", 6000L))
        cell(sql) { assertEquals("archived", it.getString(1)); assertEquals(6000L, it.getLong(2)); assertEquals(6000L, it.getLong(3)) }
        assertTrue(MemoryOps.setState(ds, "m6", "active", 7000L))
        cell(sql) { assertEquals("active", it.getString(1)); assertTrue(it.isNull(2)); assertEquals(7000L, it.getLong(3)) }
    }
    /* T7 冲突判定只看 updated_at；updated_at=0 的导入行首次保存不误报，保存后写当前时间 */
    @Test fun t7ConflictUsesUpdatedAtOnly() {
        assertFalse(MemoryOps.conflicts(0L, 0L)); assertTrue(MemoryOps.conflicts(5000L, 0L)); assertFalse(MemoryOps.conflicts(5000L, 5000L))
        exec("INSERT INTO memory (id, text, state, source_run, source_turn, created_at, updated_at) VALUES ('imp','导入正文','active','',0,1,0)")
        assertFalse("0 值导入行首次打开不误报", MemoryOps.conflicts(cell("SELECT updated_at FROM memory WHERE id='imp'") { it.getLong(0) }, 0L))
        val now = 9000L; assertTrue(MemoryOps.saveText(ds, "imp", "改过", now))
        assertEquals(now, cell("SELECT updated_at FROM memory WHERE id='imp'") { it.getLong(0) })
        assertTrue("旧快照 0 再判必须冲突", MemoryOps.conflicts(now, 0L))
    }
    /* T8 decay 归档两条 UPDATE 同时写 updated_at = now；未到期行不变 */
    @Test fun t8DecayRefreshesUpdatedAt() {
        val now = System.currentTimeMillis(); val old = now - 31L * 24 * 60 * 60 * 1000
        exec(FULL_INSERT, arrayOf<Any?>("p-old", "旧", "pending", "r", 1, old, null, 0, null, 111L))
        exec(FULL_INSERT, arrayOf<Any?>("p-new", "新", "pending", "r", 1, now - 10L * 24 * 60 * 60 * 1000, null, 0, null, 111L))
        assertTrue("至少归档 1 行", svc.memoryDecay(now) >= 1)
        rawDbUse { db ->
            db.rawQuery("SELECT state, archived_at, updated_at FROM memory WHERE id='p-old'", null).use { c ->
                assertTrue(c.moveToFirst()); assertEquals("archived", c.getString(0))
                assertEquals(now, c.getLong(1)); assertEquals(now, c.getLong(2))
            }
            db.rawQuery("SELECT state, updated_at FROM memory WHERE id='p-new'", null).use { c ->
                assertTrue(c.moveToFirst()); assertEquals("pending", c.getString(0)); assertEquals(111L, c.getLong(1))
            }
        }
    }
}
