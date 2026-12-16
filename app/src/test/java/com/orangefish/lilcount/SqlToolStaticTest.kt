package com.orangefish.lilcount

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 纯 JVM（不碰 Android 类）：SqlTool 静态检查 + FtsTokenizer bigram 规则（spec §8.1 / §8.2）。 */
class SqlToolStaticTest {

    @Test
    fun selectAllowed() {
        for (sql in arrayOf(
            "SELECT * FROM ledger",
            "SELECT COUNT(*) AS n FROM v_month",
            "SELECT * FROM ledger WHERE note='a;b'",
            "SELECT * FROM (SELECT * FROM ledger)",
            "SELECT * FROM ledger, portfolio",
            "SELECT * FROM ledger ORDER BY ts LIMIT 10",
            "SELECT * FROM ledger;",
            "SELECT * FROM ledger; -- 尾注释",
            "SELECT * FROM ledger; /* 尾注释 */",
            "SELECT * FROM ledger WHERE note='update' AND cat='drop'",
            "SELECT * FROM v_ledger WHERE day='2025-01-01'",
            "SELECT month, expense_yuan FROM v_month WHERE month='2025-01'",
            "SELECT * FROM ledger -- 尾部注释; DROP TABLE ledger"
        )) {
            assertNull(sql, SqlTool.staticCheck(sql))
        }
    }

    @Test
    fun allDenied() {
        for (sql in arrayOf(
            "INSERT INTO ledger VALUES ('x')",
            "UPDATE pref SET value='1'",
            "DELETE FROM ledger",
            "DROP TABLE ledger",
            "ATTACH DATABASE 'a' AS b",
            "PRAGMA journal_mode",
            "WITH x AS (SELECT 1) SELECT * FROM x",
            "EXPLAIN SELECT * FROM ledger",
            "SELECT * FROM ledger l",
            "SELECT * FROM ledger AS l",
            "SELECT * FROM (SELECT * FROM ledger) t",
            "SELECT * FROM (SELECT * FROM ledger) AS t",
            "SELECT * FROM sqlite_master",
            "SELECT * FROM sqlite_master AS ledger",
            "SELECT * FROM pragma_table_info(1)",
            "SELECT load_extension('x')",
            "SELECT \"load_extension\"('x')",
            "SELECT `load_extension`('x')",
            "SELECT [load_extension]('x')",
            "SELECT fts3_tokenizer('x')",
            "SELECT readfile('/x')",
            "SELECT * FROM ledger; DROP TABLE ledger",
            "SELECT 1; SELECT 2",
            "SELECT * FROM meta",
            "CREATE TABLE x (id)",
            "SELECT * FROM ledger INDEXED BY idx_ledger_day",
            "SELECT * FROM main.ledger"
        )) {
            assertNotNull(sql, SqlTool.staticCheck(sql))
        }
    }

    @Test
    fun bigramRules() {
        /* spec §8.2：基金持仓成本 查 持仓 命中；单字 苹 为 0（已知限制） */
        assertEquals("基金 金持 持仓 仓成 成本", FtsTokenizer.prepareText("基金持仓成本"))
        assertEquals("苹", FtsTokenizer.prepareText("苹"))
        assertEquals("ab12 基金", FtsTokenizer.prepareText("ab12 基金"))
        assertEquals("\"持仓\"", FtsTokenizer.bigramQuery("持仓"))
        assertEquals("\"基金 金持 持仓 仓成 成本\"", FtsTokenizer.bigramQuery("基金持仓成本"))
        assertEquals("\"成本\" \"基金\"", FtsTokenizer.bigramQuery("成本 基金"))
        /* 边界：U+3400 扩展A区按 CJK 切；单字保留原字 */
        assertEquals("\u3400\u3401", FtsTokenizer.prepareText("\u3400\u3401"))
        assertEquals("\u3400", FtsTokenizer.prepareText("\u3400"))
    }
}
