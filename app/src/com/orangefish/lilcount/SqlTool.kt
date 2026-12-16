package com.orangefish.lilcount

import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.os.CancellationSignal
import android.os.OperationCanceledException
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.ThreadFactory
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import org.json.JSONArray
import org.json.JSONObject

/**
 * 只读 SQL 执行器（spec-s1-data.md §8.1）。
 *
 * 两层防线：
 * 1. 静态表源检查（主门）：字符串/注释感知扫描器，只接受单条 SELECT；表源只允许
 *    白名单裸标识符或 (SELECT …) 子查询；表别名 / CTE / 表值函数 / 系统表
 *    / pragma_* / load_extension / fts3_tokenizer 等全部 E_DENY。
 * 2. EXPLAIN QUERY PLAN 回归层：计划里出现的表名必须仍在白名单（视图会展开为底层表，
 *    这是预期的第二层；实测 sqlite_master 伪装成别名时计划仍显示原名，所以第 1 层是主门）。
 *
 * 资源边界：外层包 SELECT * FROM (…) LIMIT 201（换行防尾部 -- 注释吞右括号）；
 * 单格 8KB 按字符边界截断；整包 256KB；5s 定时 cancel；原始报错不吞。
 */
object SqlTool {

    const val TIMEOUT_MS = 5000L
    const val MAX_ROWS = 200
    const val MAX_CELL_BYTES = 8192
    const val MAX_RESULT_BYTES = 256 * 1024

    const val HINT = "hint: 可用表/视图: ledger, portfolio, pref, v_ledger, v_month, v_cat, v_portfolio"

    private val WHITELIST = Schema.TABLES.toSet()
    private val FORBIDDEN_FUNCS = setOf("load_extension", "fts3_tokenizer", "readfile", "writefile", "edit")
    private val DML_KEYWORDS = setOf(
        "with", "pragma", "attach", "detach", "insert", "update", "delete",
        "drop", "create", "alter", "values", "explain", "indexed", "temporary"
    )
    private val SOURCE_END = setOf(
        "where", "group", "order", "limit", "having", "union", "intersect", "except", "on", "using"
    )
    /* 真正结束该层 FROM 子句的词：这些词之后逗号不再分隔表源。
       on / using 只结束“表源标识符”（sourceDone），不结束 FROM 子句——
       `JOIN b ON <expr>, 'x' alias` 里 ON 之后的逗号仍是表源分隔符。 */
    private val FROM_END = setOf(
        "where", "group", "order", "limit", "having", "union", "intersect", "except"
    )
    private val JOIN_MODIFIERS = setOf("inner", "left", "right", "cross", "full", "natural", "outer")
    private val FORBIDDEN_NAMES = setOf("sqlite_master", "sqlite_schema")

    private val sched: ScheduledThreadPoolExecutor =
        ScheduledThreadPoolExecutor(1, ThreadFactory { r ->
            Thread(r, "lilcount-sqltool-timer").apply { isDaemon = true }
        }).apply { removeOnCancelPolicy = true }

    private val PLAN_NAME = Regex("""(SCAN|SEARCH)\s+(?:TABLE\s+)?([A-Za-z_][\w$]*)""")

    /** 主入口。返回 §8.1 的成功 JSON 或 "ERROR E_SQL/E_DENY: ...\nhint: ..." 文本。 */
    fun run(db: File, sql: String): String {
        var cleaned = sql.trim()
        val staticDeny = staticCheck(cleaned)
        if (staticDeny != null) return "ERROR E_DENY: $staticDeny\n$HINT"
        cleaned = stripTrailingSemicolon(cleaned)

        val conn: SQLiteDatabase = try {
            SQLiteDatabase.openDatabase(
                db.absolutePath, null,
                SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS
            )
        } catch (e: Exception) {
            return "ERROR E_SQL: ${e.message ?: e}\n$HINT"
        }
        var timer: ScheduledFuture<*>? = null
        var cur: Cursor? = null
        val timedOut = AtomicBoolean(false)
        try {
            conn.rawQuery("PRAGMA query_only=1", null).use { it.moveToFirst() }
            conn.rawQuery("PRAGMA busy_timeout=1000", null).use { it.moveToFirst() }
            /* SQLite 解析/列错误（如 no such column）原样抛出到外层，转 E_SQL 原文 */
            val planDeny = planCheck(conn, cleaned)
            if (planDeny != null) return "ERROR E_DENY: $planDeny\n$HINT"

            val wrapped = "SELECT * FROM (\n$cleaned\n) LIMIT ${MAX_ROWS + 1}"
            val signal = CancellationSignal()
            timer = sched.schedule({
                timedOut.set(true)
                signal.cancel()
            }, TIMEOUT_MS, TimeUnit.MILLISECONDS)
            val queryCursor = conn.rawQuery(wrapped, null, signal)
            cur = queryCursor
            queryCursor.use { c ->
                val columns = Array(c.columnCount) { c.getColumnName(it) }
                val rows = JSONArray()
                var truncated = false
                var totalRead = 0
                var resultBytes = 64
                while (c.moveToNext()) {
                    totalRead++
                    if (totalRead > MAX_ROWS) {
                        /* 第 201 行只作探测，不外泄（§7 第 7 条） */
                        truncated = true
                        break
                    }
                    val rowJson = JSONArray()
                    for (i in 0 until c.columnCount) rowJson.put(cell(c, i))
                    val s = rowJson.toString()
                    resultBytes += s.toByteArray(Charsets.UTF_8).size + 2
                    if (resultBytes > MAX_RESULT_BYTES) {
                        truncated = true   // 整包 256KB 上限：截到已读行为止
                        break
                    }
                    rows.put(rowJson)
                }
                val out = JSONObject()
                    .put("ok", true)
                    .put("columns", JSONArray(columns.toList()))
                    .put("rows", rows)
                    .put("rows_returned", rows.length())
                    .put("truncated", truncated)
                return out.toString()
            }
        } catch (e: OperationCanceledException) {
            cur = null
            return "ERROR E_SQL: ${e.message ?: "查询被取消"}\ntimeout $TIMEOUT_MS ms\n$HINT"
        } catch (e: Exception) {
            /* 原始报错原样回传，只加固定前缀与 hint，不改写不翻译（§8.1） */
            val msg = e.message ?: e.toString()
            if (timedOut.get() || msg.contains("cancel", ignoreCase = true)) {
                return "ERROR E_SQL: $msg\ntimeout $TIMEOUT_MS ms\n$HINT"
            }
            return "ERROR E_SQL: $msg\n$HINT"
        } finally {
            timer?.cancel(false)
            try { cur?.close() } catch (_: Exception) {}
            try { conn.close() } catch (_: Exception) {}
        }
    }

    /* ---------------- 静态检查（纯逻辑，可单测） ---------------- */

    /** 返回 E_DENY 原因；null = 通过。扫描器跳过字符串与注释，不把其中的分号/关键字当语法。 */
    fun staticCheck(sql: String): String? {
        val n = sql.length
        if (sql.isBlank()) return "空 SQL"
        var i = 0
        var depth = 0
        var first = true
        var sawSemi = false
        val expectSource = BooleanArray(256)
        val sourceDone = BooleanArray(256)
        val subqueryParen = BooleanArray(256)
        /* 括号表源列表：SQLite 允许 FROM (tbl) / FROM (tbl alias) / FROM (a JOIN b ON …)，
           所以表源位置的括号里既可能是子查询也可能是表源列表。
           sourceParen[d] = 该层括号是表源列表且未消费第一个 token；
           srcAwait[d]   = 该层还没消费第一个 token（用来区分 select 子查询与表源）；
           parenFromSource[d] = 该层括号直接开在 FROM/JOIN 表源位置（括号外的别名按现有规则拒）。 */
        val sourceParen = BooleanArray(256)
        val srcAwait = BooleanArray(256)
        val parenFromSource = BooleanArray(256)
        /* inFrom[d] = 该括号层当前处于 FROM 子句内（FROM / JOIN 置真，FROM_END 置假）。
           逗号分支据此判定“逗号后回到表源位置”，覆盖 ON / USING 之后仍属 FROM 子句的形态。 */
        val inFrom = BooleanArray(256)

        while (i < n) {
            val ch = sql[i]
            if (ch.isWhitespace()) { i++; continue }
            if (sql.startsWith("--", i)) {
                val nl = sql.indexOf('\n', i + 2)
                i = if (nl < 0) n else nl + 1
                continue
            }
            if (sql.startsWith("/*", i)) {
                val e = sql.indexOf("*/", i + 2)
                if (e < 0) return "未闭合块注释"
                i = e + 2
                continue
            }
            if (ch == '\'') {
                if (first) return "只接受单条 SELECT"
                if (sawSemi) return "多条语句被拒绝（只接受单条 SELECT）"
                /* SQLite 允许字符串字面量出现在 FROM/JOIN 的表名位置（`FROM 'sqlite_master' ledger`），
                   别名会让计划层只看到别名，所以表源位置一律拒绝，与 " ` [ 三种引法同口径。 */
                if (expectSource[depth] || sourceDone[depth] || (sourceParen[depth] && srcAwait[depth])) {
                    return "表源只允许裸标识符或 (SELECT …)"
                }
                first = false
                var j = i + 1
                var closed = false
                while (j < n) {
                    if (sql[j] == '\'') {
                        if (j + 1 < n && sql[j + 1] == '\'') j += 2
                        else { j++; closed = true; break }
                    } else j++
                }
                if (!closed) return "未闭合字符串"
                i = j
                continue
            }
            if (ch == '"' || ch == '`' || ch == '[') {
                if (first) return "只接受单条 SELECT"
                if (sawSemi) return "多条语句被拒绝（只接受单条 SELECT）"
                if (expectSource[depth] || sourceDone[depth] || (sourceParen[depth] && srcAwait[depth])) {
                    return "表源只允许裸标识符或 (SELECT …)"
                }
                first = false
                val close = when (ch) { '"' -> '"'; '`' -> '`'; else -> ']' }
                var j = i + 1
                var closed = false
                val content = StringBuilder()
                while (j < n) {
                    if (sql[j] == close) {
                        if (close != ']' && j + 1 < n && sql[j + 1] == close) {
                            content.append(close); j += 2
                        } else { j++; closed = true; break }
                    } else { content.append(sql[j]); j++ }
                }
                if (!closed) return "未闭合标识符"
                /* 引号标识符也可作函数名（SQLite 允许 "load_extension"(...)）或系统表名，
                   不能因加了引号就绕过禁用名单 */
                val qlower = content.toString().lowercase()
                if (FORBIDDEN_FUNCS.contains(qlower) || FORBIDDEN_NAMES.contains(qlower) || qlower.startsWith("pragma_")) {
                    return "拒绝 $qlower（禁用名/系统表/pragma_* 不能通过引号绕过）"
                }
                i = j
                continue
            }
            if (ch == ';') {
                if (sawSemi) return "多条语句被拒绝（只接受单条 SELECT）"
                sawSemi = true
                i++
                continue
            }
            if (sawSemi) return "多条语句被拒绝（只接受单条 SELECT）"
            if (ch.isLetter() || ch == '_') {
                var j = i + 1
                while (j < n && (sql[j].isLetterOrDigit() || sql[j] == '_' || sql[j] == '$')) j++
                val name = sql.substring(i, j)
                i = j
                val lower = name.lowercase()
                if (first) {
                    first = false
                    if (lower != "select") return "只接受单条 SELECT，收到: $name"
                }
                if (lower.startsWith("pragma_")) return "拒绝 $name（pragma_* 永不在白名单）"
                if (FORBIDDEN_NAMES.contains(lower)) return "拒绝系统表 $name"
                if (FORBIDDEN_FUNCS.contains(lower)) return "拒绝函数 $name"
                if (DML_KEYWORDS.contains(lower)) return "拒绝关键字 $lower（只读单 SELECT）"
                if (sourceParen[depth] && srcAwait[depth]) {
                    /* 括号表源列表的第一个 token：select → 子查询（放行，按既有逻辑继续）；
                       其它标识符 → 表源，必须在白名单内，括号内别名由 sourceDone 分支拒掉。 */
                    srcAwait[depth] = false
                    if (lower == "select") {
                        sourceParen[depth] = false
                        subqueryParen[depth] = true
                        /* 子查询有自己的 FROM 子句：由它自己的 from 重新置真 */
                        inFrom[depth] = false
                    } else {
                        val deny = sourceDeny(name, lower, i, sql)
                        if (deny != null) return deny
                        sourceDone[depth] = true
                    }
                } else if (expectSource[depth]) {
                    val deny = sourceDeny(name, lower, i, sql)
                    if (deny != null) return deny
                    expectSource[depth] = false
                    sourceDone[depth] = true
                } else if (sourceDone[depth]) {
                    when {
                        lower == "as" -> return "表别名不支持（AS）"
                        lower == "from" -> { sourceDone[depth] = false; expectSource[depth] = true; inFrom[depth] = true }
                        lower == "join" -> { sourceDone[depth] = false; expectSource[depth] = true }
                        JOIN_MODIFIERS.contains(lower) -> { sourceDone[depth] = false }
                        FROM_END.contains(lower) -> { sourceDone[depth] = false; inFrom[depth] = false }
                        SOURCE_END.contains(lower) -> { sourceDone[depth] = false }
                        else -> return "表别名不支持: $name"
                    }
                } else {
                    when {
                        lower == "from" -> { expectSource[depth] = true; inFrom[depth] = true }
                        lower == "join" -> expectSource[depth] = true
                        FROM_END.contains(lower) -> inFrom[depth] = false
                        JOIN_MODIFIERS.contains(lower) -> {}
                        else -> {}
                    }
                }
                continue
            }
            if (ch == '(') {
                if (first) return "只接受单条 SELECT"
                first = false
                depth++
                if (depth >= expectSource.size) return "嵌套过深"
                if (expectSource[depth - 1]) {
                    expectSource[depth - 1] = false
                    sourceParen[depth] = true
                    srcAwait[depth] = true
                    parenFromSource[depth] = true
                    inFrom[depth] = true
                } else if (sourceParen[depth - 1] && srcAwait[depth - 1]) {
                    /* 括号表源列表里的嵌套括号：里面同样是表源列表（`((ledger))` / `((meta) t)`） */
                    srcAwait[depth - 1] = false
                    sourceParen[depth] = true
                    srcAwait[depth] = true
                    inFrom[depth] = true
                } else {
                    /* 表达式 / 函数调用 / IN (…) / USING (…) / 选择列表里的子查询：
                       里面的逗号不是表源分隔符 */
                    inFrom[depth] = false
                }
                i++
                continue
            }
            if (ch == ')') {
                if (first) return "只接受单条 SELECT"
                first = false
                if (depth <= 0) return "括号不配对"
                if (sourceParen[depth] && srcAwait[depth]) return "表源只允许裸标识符或 (SELECT …)"
                val wasSub = subqueryParen[depth]
                val wasSrc = sourceParen[depth]
                val fromSrc = parenFromSource[depth]
                subqueryParen[depth] = false
                sourceParen[depth] = false
                srcAwait[depth] = false
                parenFromSource[depth] = false
                inFrom[depth] = false
                depth--
                /* 表源列表关闭 → 括号后的别名按现有规则拒；直接开在 FROM 位置的子查询同理。
                   嵌在表源列表里的子查询（`((SELECT …) t)`）保留别名空间。 */
                if (wasSrc || (wasSub && fromSrc)) sourceDone[depth] = true
                i++
                continue
            }
            if (ch == ',') {
                if (first) return "只接受单条 SELECT"
                first = false
                /* FROM 子句内的逗号总是回到表源位置（含 ON / USING 之后），
                   否则逗号后的表源完全不进状态机（B1-R2）。 */
                if (sourceDone[depth] || inFrom[depth]) {
                    sourceDone[depth] = false
                    expectSource[depth] = true
                }
                i++
                continue
            }
            /* 数字 / 运算符 / 其它标点 */
            if (first) return "只接受单条 SELECT"
            first = false
            if (expectSource[depth] || (sourceParen[depth] && srcAwait[depth])) {
                return "表源只能是裸标识符或 (SELECT …)"
            }
            i++
        }
        return null
    }

    /** 表源位置的裸标识符：必须在白名单内，且不能是表值函数调用。 */
    private fun sourceDeny(name: String, lower: String, afterName: Int, sql: String): String? {
        if (!WHITELIST.contains(lower)) return "表不在白名单: $name（" + WHITELIST.joinToString(", ") + "）"
        var k = afterName
        while (k < sql.length && sql[k].isWhitespace()) k++
        if (k < sql.length && sql[k] == '(') return "拒绝表值函数 $name(...)"
        return null
    }

    /** 去掉唯一可选的尾部分号（字符串/注释感知；允许分号后只跟空白或注释）。 */
    private fun stripTrailingSemicolon(sql: String): String {
        val n = sql.length
        var i = 0
        var semi = -1
        while (i < n) {
            val ch = sql[i]
            if (ch == '\'') {
                var j = i + 1
                while (j < n) {
                    if (sql[j] == '\'') {
                        if (j + 1 < n && sql[j + 1] == '\'') j += 2 else { j++; break }
                    } else j++
                }
                i = j
                continue
            }
            if (ch == '"' || ch == '`' || ch == '[') {
                val close = when (ch) { '"' -> '"'; '`' -> '`'; else -> ']' }
                var j = i + 1
                while (j < n) {
                    if (sql[j] == close) {
                        if (close != ']' && j + 1 < n && sql[j + 1] == close) j += 2 else { j++; break }
                    } else j++
                }
                i = j
                continue
            }
            if (sql.startsWith("--", i)) {
                val nl = sql.indexOf('\n', i + 2)
                i = if (nl < 0) n else nl + 1
                continue
            }
            if (sql.startsWith("/*", i)) {
                val e = sql.indexOf("*/", i + 2)
                i = if (e < 0) n else e + 2
                continue
            }
            if (ch == ';') { semi = i; i++; continue }
            i++
        }
        if (semi < 0) return sql
        return (sql.substring(0, semi) + sql.substring(semi + 1)).trim()
    }

    /* ---------------- 第二层：EXPLAIN QUERY PLAN ---------------- */

    /** 返回白名单违反原因；SQLite 解析/列错误直接抛给外层（按 E_SQL 原文回传）。 */
    private fun planCheck(conn: SQLiteDatabase, sql: String): String? {
        conn.rawQuery("EXPLAIN QUERY PLAN $sql", null).use { c ->
            val detail = c.columnCount - 1
            while (c.moveToNext()) {
                val text = c.getString(detail)
                for (m in PLAN_NAME.findAll(text)) {
                    val name = m.groupValues[2]
                    if (name.equals("SUBQUERY", true) || name.equals("CONSTANT", true)) continue
                    if (!WHITELIST.contains(name.lowercase())) {
                        return "查询计划引用了白名单之外的对象: $name"
                    }
                }
            }
        }
        return null
    }

    /* ---------------- 结果裁剪 ---------------- */

    private fun cell(c: Cursor, i: Int): Any? {
        return when (c.getType(i)) {
            Cursor.FIELD_TYPE_NULL -> null
            Cursor.FIELD_TYPE_INTEGER -> c.getLong(i)
            Cursor.FIELD_TYPE_FLOAT -> c.getDouble(i)
            Cursor.FIELD_TYPE_BLOB -> "<blob " + c.getBlob(i).size + " bytes>"
            else -> capCell(c.getString(i))
        }
    }

    /** 单格 UTF-8 最多 8192 字节，按字符边界截断并加 …[truncated]。 */
    private fun capCell(s: String): String {
        val bytes = s.toByteArray(Charsets.UTF_8)
        if (bytes.size <= MAX_CELL_BYTES) return s
        var p = MAX_CELL_BYTES
        while (p > 0 && (bytes[p].toInt() and 0xC0) == 0x80) p--
        return String(bytes, 0, p, Charsets.UTF_8) + "…[truncated]"
    }
}
