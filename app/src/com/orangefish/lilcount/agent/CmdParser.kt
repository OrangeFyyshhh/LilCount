package com.orangefish.lilcount.agent

/**
 * `run` 命令语言（spec-s2 §6）：空白分隔，含空格的参数用双引号包住，内部 `\"` 与 `\\` 转义；
 * 命令总长 ≤ 4 KB，超出 `E_SYNTAX`。7 组 / 9 个动词。
 */
internal object CmdParser {

    const val MAX_LEN = 4096

    /** 可用子命令一行（`E_SYNTAX` 的 hint）。 */
    const val USAGE = "sql \"<SELECT …>\" | ledger propose \"<JSON>\" | book search \"<词>\" [--semantic|--keyword] | " +
        "book read <书id> <章> <起-止> | http get <url> | memory recall <id> | memory propose \"<内容>\" | " +
        "proposal show | proposal propose \"<JSON>\""

    sealed interface Cmd {
        data class Sql(val query: String) : Cmd
        data class LedgerPropose(val json: String) : Cmd
        data class BookSearch(val query: String, val semantic: Boolean, val keywordOnly: Boolean = false) : Cmd
        data class BookRead(val bookId: String, val chapter: Int, val start: Int, val end: Int) : Cmd
        data class HttpGet(val url: String) : Cmd
        data class MemoryRecall(val id: String) : Cmd
        data class MemoryPropose(val text: String) : Cmd
        data object ProposalShow : Cmd
        data class ProposalPropose(val json: String) : Cmd
    }

    /** 解析失败：code 固定 `E_SYNTAX`，[detail] 是原文，[hint] 给模型一行可执行提示。 */
    class Syntax(val detail: String, val hint: String = USAGE) : Exception(detail)

    /**
     * 分词：空白分隔，双引号包住含空格的参数，内部 `\"` / `\\` 转义。
     * 引号不配对 → [Syntax]。空 token 保留（`""` 是有意义的空串参数）。
     */
    fun split(cmd: String): List<String> {
        val out = ArrayList<String>()
        val cur = StringBuilder()
        var inQuote = false
        var started = false
        var i = 0
        while (i < cmd.length) {
            val c = cmd[i]
            when {
                c == '\\' && inQuote && i + 1 < cmd.length -> {
                    val n = cmd[i + 1]
                    if (n == '"' || n == '\\') { cur.append(n); i += 2; started = true; continue }
                    cur.append(c); i++; started = true; continue
                }
                c == '"' -> { inQuote = !inQuote; started = true; i++; continue }
                !inQuote && c.isWhitespace() -> {
                    if (started) { out.add(cur.toString()); cur.setLength(0); started = false }
                    i++
                }
                else -> { cur.append(c); started = true; i++ }
            }
        }
        if (inQuote) throw Syntax("引号不配对")
        if (started) out.add(cur.toString())
        return out
    }

    fun parse(cmd: String): Cmd {
        if (cmd.length > MAX_LEN) throw Syntax("命令超过 ${MAX_LEN} 字节", "把命令缩短再试")
        val t = split(cmd)
        if (t.isEmpty()) throw Syntax("空命令")
        val head = t[0].lowercase()
        val rest = t.drop(1)
        return when (head) {
            "sql" -> Cmd.Sql(one(rest, "sql"))
            "ledger" -> {
                if (rest.firstOrNull()?.lowercase() != "propose") throw Syntax("ledger 只支持 propose", USAGE)
                Cmd.LedgerPropose(one(rest.drop(1), "ledger propose"))
            }
            "book" -> {
                when (rest.firstOrNull()?.lowercase()) {
                    "search" -> {
                        val args = rest.drop(1)
                        val semantic = args.any { it == "--semantic" }
                        val keywordOnly = args.any { it == "--keyword" }
                        val q = args.filter { !it.startsWith("--") }.joinToString(" ")
                        if (q.isBlank()) throw Syntax("book search 缺关键词", "book search \"<词>\" [--semantic|--keyword]")
                        Cmd.BookSearch(q, semantic, keywordOnly)
                    }
                    "read" -> {
                        val a = rest.drop(1)
                        if (a.size < 3) throw Syntax("book read 缺参数", "book read <书id> <章> <起-止>")
                        val ch = a[1].toIntOrNull() ?: throw Syntax("章不是数字：${a[1]}", "book read <书id> <章> <起-止>")
                        val (s, e) = range(a[2])
                        Cmd.BookRead(a[0], ch, s, e)
                    }
                    else -> throw Syntax("book 只支持 search / read", USAGE)
                }
            }
            "http" -> {
                if (rest.firstOrNull()?.lowercase() != "get") throw Syntax("http 只支持 get", USAGE)
                val u = one(rest.drop(1), "http get")
                val low = u.lowercase()
                if (!low.startsWith("http://") && !low.startsWith("https://")) {
                    throw Syntax("只允许 http/https：$u", "http get https://…")
                }
                Cmd.HttpGet(u)
            }
            "memory" -> {
                when (rest.firstOrNull()?.lowercase()) {
                    "recall" -> Cmd.MemoryRecall(one(rest.drop(1), "memory recall"))
                    "propose" -> Cmd.MemoryPropose(one(rest.drop(1), "memory propose"))
                    else -> throw Syntax("memory 只支持 recall / propose", USAGE)
                }
            }
            "proposal" -> {
                when (rest.firstOrNull()?.lowercase()) {
                    "show" -> {
                        if (rest.size > 1) throw Syntax("proposal show 不接受参数", "proposal show")
                        Cmd.ProposalShow
                    }
                    "propose" -> Cmd.ProposalPropose(one(rest.drop(1), "proposal propose"))
                    else -> throw Syntax("proposal 只支持 show / propose", USAGE)
                }
            }
            else -> throw Syntax("未知子命令：${t[0]}")
        }
    }

    /** 只接受恰好一个参数（多词必须加引号，spec §6「含空格的参数用双引号包住」）。 */
    private fun one(rest: List<String>, name: String): String {
        if (rest.isEmpty()) throw Syntax("$name 缺参数", USAGE)
        if (rest.size > 1) throw Syntax("$name 参数含空格，请用双引号包住", USAGE)
        return rest[0]
    }

    /** `起-止`：1-based 闭区间；负数 / 反序 → [Syntax]。 */
    private fun range(s: String): Pair<Int, Int> {
        val p = s.split('-')
        if (p.size != 2) throw Syntax("起-止格式不对：$s", "book read <书id> <章> <起-止>")
        val a = p[0].toIntOrNull() ?: throw Syntax("起点不是数字：${p[0]}", "book read <书id> <章> <起-止>")
        val b = p[1].toIntOrNull() ?: throw Syntax("终点不是数字：${p[1]}", "book read <书id> <章> <起-止>")
        if (a < 1 || b < a) throw Syntax("区间不合法：$s", "起止都是 1 起的正整数，且起 ≤ 止")
        return a to b
    }
}
