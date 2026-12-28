package com.orangefish.lilcount

import android.database.sqlite.SQLiteDatabase
import java.io.File
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

@RunWith(RobolectricTestRunner::class) @Config(sdk = [34]) @SQLiteMode(SQLiteMode.Mode.NATIVE)
class MigrationV5Test : S2TestBase() {
    @Before fun setUp() { appCtx = RuntimeEnvironment.getApplication(); wipe() }
    @After fun tearDown() { closeStore(); wipe() }
    private fun tables(db: SQLiteDatabase): Set<String> {
        val out = HashSet<String>()
        db.rawQuery("SELECT name FROM sqlite_master WHERE type='table'", null).use { c -> while (c.moveToNext()) out.add(c.getString(0)) }
        return out
    }
    private fun schema(db: SQLiteDatabase): List<String> {
        val out = ArrayList<String>()
        db.rawQuery("SELECT name, sql FROM sqlite_master WHERE name NOT IN ('agent_session','agent_queue','agent_run','idx_run_session','idx_run_ws_session') ORDER BY name", null)
            .use { c -> while (c.moveToNext()) out.add(c.getString(0) + "|" + (if (c.isNull(1)) "" else c.getString(1))) }
        return out
    }
    private fun runCols(db: SQLiteDatabase): List<String> {
        val out = ArrayList<String>()
        db.rawQuery("PRAGMA table_info(agent_run)", null).use { c -> while (c.moveToNext()) out.add(c.getString(1)) }
        return out
    }
    private fun oldCounts(db: SQLiteDatabase): List<Int> =
        listOf("ledger", "pref", "meta", "agent_run", "agent_msg", "memory", "book_chunk").map { n ->
            db.rawQuery("SELECT COUNT(*) FROM $n", null).use { if (it.moveToFirst()) it.getInt(0) else -1 }
        }
    @Test fun newDbZeroToFiveCreatesBothTablesAndHidesFromWhitelist() {
        openStore(EMPTY)
        rawDb().use { db ->
            assertEquals(7, userVersion(db)); val t = tables(db)
            assertTrue(t.contains("agent_session")); assertTrue(t.contains("agent_queue"))
            assertTrue(runCols(db).contains("session_id"))
            assertFalse(Schema.TABLES.contains("agent_session")); assertFalse(Schema.TABLES.contains("agent_queue"))
        }
    }
    @Test fun v4DbUpgradesInPlaceKeepingOldSchemaAndRows() {
        val file = File(appCtx.filesDir, "lilcount.db")
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.beginTransactionNonExclusive()
            try {
                Migration.migrateInTx(db, EMPTY); Migration.migrateV2InTx(db); Migration.migrateV3InTx(db); Migration.migrateV4InTx(db)
                db.execSQL("INSERT INTO ledger (id, ts, day, month, amount_cents, kind, cat, note) VALUES ('d1',1000,'1970-01-01','1970-01',1234,'expense','food','lunch')")
                db.execSQL("INSERT INTO pref (key, value) VALUES ('theme','\"dark\"')")
                db.execSQL("INSERT INTO meta (key, value) VALUES ('k','v')")
                db.execSQL("INSERT INTO agent_run (id, started_at) VALUES ('r1', 100)")
                db.execSQL("INSERT INTO agent_msg (run_id, role, content, created_at) VALUES ('r1','user','hi',100)")
                db.execSQL("INSERT INTO memory (id, text, state, source_run, source_turn, created_at, updated_at) VALUES ('m1','t','active','r1',1,100,100)")
                db.execSQL("INSERT INTO book_chunk (book_id, chapter, ord, text) VALUES ('b00000001',1,0,'hello')")
                db.execSQL("PRAGMA user_version=4"); db.setTransactionSuccessful()
            } finally { db.endTransaction() }
        }
        val (beforeSchema, beforeCounts) = SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READWRITE).use {
            assertEquals(4, userVersion(it)); val s = schema(it); assertFalse(tables(it).contains("agent_session")); s to oldCounts(it)
        }
        openStore(EMPTY)
        rawDb().use { db ->
            assertEquals(7, userVersion(db)); val t = tables(db)
            assertTrue(t.contains("agent_session")); assertTrue(t.contains("agent_queue"))
            assertTrue(runCols(db).contains("session_id"))
            assertEquals(beforeSchema, schema(db)); assertEquals(beforeCounts, oldCounts(db))
            db.rawQuery("SELECT text FROM memory WHERE id='m1'", null).use { assertTrue(it.moveToFirst()); assertEquals("t", it.getString(0)) }
            db.rawQuery("SELECT content FROM agent_msg WHERE id=1", null).use { assertTrue(it.moveToFirst()); assertEquals("hi", it.getString(0)) }
        }
    }
    @Test fun migrateV5InTxTwiceIsIdempotent() {
        openStore(EMPTY)
        rawDb().use { db ->
            db.execSQL("INSERT OR REPLACE INTO agent_session (id, session_id, profile_id, model, effort, updated_at) VALUES (1,'s1','chat',NULL,NULL,1)")
            db.execSQL("INSERT INTO agent_queue (text, created_at) VALUES ('a',1)")
        }
        val before = rawDb().use { Triple(schema(it), tables(it), oldCounts(it) + count("agent_session") + count("agent_queue")) }
        ds.withDb { db ->
            db.beginTransactionNonExclusive()
            try { Migration.migrateV5InTx(db); Migration.migrateV5InTx(db); db.setTransactionSuccessful() } finally { db.endTransaction() }
        }
        rawDb().use { db ->
            assertEquals(before, Triple(schema(db), tables(db), oldCounts(db) + count("agent_session") + count("agent_queue")))
            assertEquals(1, count("agent_session")); assertEquals(1, count("agent_queue"))
        }
    }
}
