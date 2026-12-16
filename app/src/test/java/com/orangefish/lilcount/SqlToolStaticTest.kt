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
            "SELECT * FROM ledger -- 尾部注释; DROP TABLE ledger",
            /* 评审 §6 B1 验收第 1 条的放行组：字符串字面量在非表源位置不受影响 */
            "SELECT * FROM ledger WHERE note='x'",
            "SELECT * FROM ledger WHERE cat='ledger'",
            "SELECT * FROM ledger WHERE note='FROM sqlite_master'",
            "SELECT * FROM ledger WHERE cat IN ('food','ride')",
            "SELECT * FROM ledger WHERE note LIKE '%a%'",
            "SELECT * FROM v_month"
        )) {
            assertNull(sql, SqlTool.staticCheck(sql))
        }
    }

    /** C-1：引号字符串出现在表源位置（SQLite 允许字符串字面量当表名）必须一律拒绝。 */
    @Test
    fun quotedStringAtSourcePositionDenied() {
        for (sql in arrayOf(
            /* 评审 §6 B1 验收第 1 条的 6 条形态，逐条对应 */
            "SELECT * FROM 'sqlite_master' ledger",                                     /* 1 */
            "SELECT * FROM 'pragma_database_list' ledger",                               /* 2 */
            "SELECT * FROM 'meta' ledger",                                                /* 3 */
            "SELECT * FROM ledger, 'meta' ledger",                                        /* 4 */
            "SELECT * FROM (SELECT * FROM 'sqlite_master' ledger)",                       /* 5 */
            "SELECT * FROM ledger WHERE id IN (SELECT name FROM 'sqlite_master' ledger)",  /* 6 */
            /* 同类面的超集：表值函数 / 临时库 schema / 无别名 / JOIN / EXISTS */
            "SELECT * FROM 'pragma_table_info'('ledger')",
            "SELECT * FROM 'sqlite_temp_master' ledger",
            "SELECT * FROM 'meta'",
            /* spec §8.1 第 2 层原文「表源只允许裸标识符或 (SELECT …)」：带引号的表源不是裸标识符，
               与 "ledger" / `ledger` / [ledger] 同口径（协调者 2026-12-16 定，评审 §6 把它列进放行组属笔误）。 */
            "SELECT * FROM 'ledger'",
            "SELECT * FROM ledger JOIN 'meta' m",
            "SELECT * FROM ledger WHERE EXISTS (SELECT 1 FROM 'pragma_database_list' ledger)",
            /* 四引法在 FROM 位置都拒绝（" / ` / [ 既有行为不得回退） */
            "SELECT * FROM \"sqlite_master\"",
            "SELECT * FROM `sqlite_master`",
            "SELECT * FROM [sqlite_master]"
        )) {
            assertNotNull("表源位置的引号串必须拒绝: $sql", SqlTool.staticCheck(sql))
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

    /** B1-R1（第二轮）：表源被括号包住时，括号里同样是表源位置，必须逐项检查。 */
    @Test
    fun parenWrappedSourceDenied() {
        for (sql in arrayOf(
            /* 引号串在括号内的表源位置（别名在括号里，计划层只看到别名） */
            "SELECT * FROM ('sqlite_master' ledger)",
            "SELECT * FROM (('sqlite_master') ledger)",
            "SELECT * FROM ('meta' ledger)",
            "SELECT * FROM (('pragma_database_list') ledger)",
            "SELECT * FROM ('pragma_table_info'('ledger') ledger)",
            "SELECT * FROM ('sqlite_master' ledger) WHERE type='table'",
            "SELECT * FROM (('sqlite_master'))",
            /* 非白名单裸表名在括号内（meta 不在白名单） */
            "SELECT * FROM ((meta) t)",
            "SELECT * FROM ((meta))",
            /* 嵌套括号递归生效 */
            "SELECT * FROM (((('sqlite_master')) ledger))",
            /* 子查询 / 表达式里再套一层括号表源 */
            "SELECT * FROM ledger WHERE id IN (SELECT id FROM (('sqlite_master') x))",
            "SELECT * FROM (SELECT * FROM (('sqlite_master') x))",
            /* 括号里带引号的表源一律拒（白名单名也一样，与 FROM 'ledger' 同口径） */
            "SELECT * FROM (('ledger') t)",
            "SELECT * FROM ('ledger' ledger)",
            "SELECT * FROM (\"sqlite_master\")",
            "SELECT * FROM (`sqlite_master`)",
            "SELECT * FROM ([sqlite_master])"
        )) {
            assertNotNull("括号内的表源必须拒绝: $sql", SqlTool.staticCheck(sql))
        }
    }

    /** 括号表源列表里裸标识符仍合法：`FROM (ledger)` / `FROM (a JOIN b …)` 不许误伤。 */
    @Test
    fun parenWrappedBareSourceAllowed() {
        for (sql in arrayOf(
            "SELECT * FROM (ledger)",
            "SELECT * FROM ((ledger))",
            "SELECT * FROM (ledger JOIN portfolio ON 1=1)",
            "SELECT * FROM (SELECT * FROM ledger)",
            "SELECT * FROM ((SELECT * FROM ledger) t)",
            "SELECT * FROM (SELECT * FROM ledger WHERE cat='meta')",
            "SELECT * FROM ledger WHERE cat IN ('food','ride')",
            "SELECT * FROM ledger WHERE note LIKE '%a%'",
            "SELECT * FROM v_month"
        )) {
            assertNull(sql, SqlTool.staticCheck(sql))
        }
    }

    /** B1-R2（第三轮）：FROM 子句内 `ON` / `USING` 之后的逗号仍是表源分隔符。 */
    @Test
    fun commaAfterOnOrUsingReturnsToSource() {
        for (sql in arrayOf(
            "SELECT * FROM (ledger JOIN portfolio ON 1=1, 'sqlite_master' ledger)",
            "SELECT * FROM (ledger JOIN portfolio ON 1=1, ('sqlite_master') ledger)",
            "SELECT * FROM (ledger JOIN portfolio ON 1=1, 'meta' ledger)",
            "SELECT * FROM (ledger JOIN portfolio ON 1=1, (meta) ledger)",
            "SELECT * FROM (ledger JOIN portfolio ON 1=1, ('pragma_database_list') ledger)",
            "SELECT * FROM (SELECT * FROM ledger JOIN portfolio ON 1=1, 'meta' ledger)",
            "SELECT * FROM ledger JOIN portfolio ON 1=1, 'sqlite_master' ledger",
            "SELECT * FROM ledger JOIN portfolio ON 1=1, 'meta' ledger",
            "SELECT * FROM ledger JOIN portfolio ON 1=1, 'pragma_database_list' ledger",
            "SELECT * FROM ledger JOIN portfolio ON 1=1, (meta)",
            "SELECT * FROM ledger JOIN portfolio ON 1=1 AND ledger.id = ledger.id, 'sqlite_master' ledger",
            "SELECT * FROM ledger LEFT JOIN portfolio ON 1=1, meta m",
            "SELECT * FROM ledger JOIN portfolio ON ledger.id = portfolio.code, 'sqlite_master' ledger",
            "SELECT * FROM ledger JOIN v_ledger USING (id), 'meta' ledger",
            /* NATURAL JOIN 现状已拒，回归保持拒绝 */
            "SELECT * FROM ledger NATURAL JOIN portfolio, 'sqlite_master'"
        )) {
            assertNotNull("ON/USING 之后的逗号必须回到表源位置: $sql", SqlTool.staticCheck(sql))
        }
    }

    /** B1-R2 防误伤：`ON` / `USING` 里的字符串在没有后继逗号时必须放行。 */
    @Test
    fun onUsingWithoutTrailingCommaAllowed() {
        for (sql in arrayOf(
            "SELECT * FROM ledger JOIN portfolio ON 1=1",
            "SELECT * FROM ledger JOIN portfolio ON ledger.id = portfolio.code",
            "SELECT * FROM ledger LEFT JOIN portfolio ON ledger.id = portfolio.code",
            "SELECT * FROM ledger JOIN v_ledger ON ledger.id = v_ledger.id",
            "SELECT * FROM ledger JOIN portfolio ON portfolio.name = 'x'",
            "SELECT * FROM ledger JOIN portfolio ON ledger.id = portfolio.code AND portfolio.name = 'x'",
            "SELECT * FROM (ledger JOIN portfolio ON 1=1)",
            "SELECT * FROM (ledger JOIN portfolio ON ledger.id = portfolio.code)",
            "SELECT * FROM ledger JOIN v_ledger USING (id)",
            "SELECT * FROM ledger JOIN v_ledger USING (id) WHERE ledger.cat = 'food'",
            "SELECT * FROM ledger WHERE note = 'x'",
            "SELECT * FROM ledger WHERE note = 'FROM sqlite_master'",
            "SELECT * FROM ledger WHERE cat IN ('food','ride')",
            "SELECT * FROM (SELECT * FROM ledger WHERE cat = 'meta')",
            "SELECT * FROM ((SELECT * FROM ledger) t)",
            "SELECT * FROM ledger WHERE note LIKE '%a%'",
            "SELECT * FROM v_month",
            "SELECT * FROM ledger, portfolio",
            "SELECT * FROM ledger ORDER BY ts DESC, id LIMIT 10",
            "SELECT month, expense_yuan FROM v_month WHERE month = '2025-01' GROUP BY month, expense_yuan"
        )) {
            assertNull(sql, SqlTool.staticCheck(sql))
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
