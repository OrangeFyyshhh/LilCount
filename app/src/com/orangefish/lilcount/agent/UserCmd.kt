package com.orangefish.lilcount.agent

/** `/` 用户命令（spec ascii-core §4.3）：解析、校验、展开、补全；不改 CmdParser。 */
object UserCmd {
    enum class Kind(val cmd: String, val hint: String) {
        LEDGER("查账", "查收支、分类、趋势"),
        SEARCH("搜书", "在知识库书里检索并回答"),
        RECORD("记账", "描述一笔账，生成确认卡")
    }
    data class Parsed(val kind: Kind, val args: String, val raw: String)
    data class Item(val cmd: String, val label: String, val hint: String)

    fun parse(text: String): Parsed? {
        val t = text.trim()
        if (!t.startsWith("/")) return null
        var end = 1
        while (end < t.length && !t[end].isWhitespace()) end++
        val kind = Kind.values().firstOrNull { it.cmd == t.substring(1, end) } ?: return null
        return Parsed(kind, t.substring(end).trim(), t)
    }
    fun validate(text: String): String? {
        val p = parse(text) ?: return null
        return when {
            p.kind == Kind.SEARCH && p.args.isEmpty() -> "用法：/搜书 <关键词>"
            p.kind == Kind.RECORD && p.args.isEmpty() -> "用法：/记账 <内容>"
            else -> null
        }
    }
    fun expand(parsed: Parsed): String = when (parsed.kind) {
        Kind.LEDGER ->
            "用户通过 /查账 发起查账请求。请用 run 的 sql 只读查询 ledger（可用 v_ledger / v_month / v_cat）后回答，不要修改数据。\n" +
                "问题：${parsed.args.ifEmpty { "本月收支概览" }}"
        Kind.SEARCH -> buildString {
            append("用户通过 /搜书 发起知识库检索。请用 run 的 book search 检索（必要时 book read 读原文），回答时注明书名与章节。\n")
            append("问题：").append(parsed.args)
            val names = Regex("@([^\\s@]+)").findAll(parsed.args)
                .map { it.groupValues[1] }.filter { it.isNotEmpty() }.distinct().toList()
            for (n in names) append("\n只检索《").append(n).append("》。")
        }
        Kind.RECORD ->
            "用户通过 /记账 记一笔账。请解析下面的描述并调用 run 的 ledger propose 生成确认卡；必须等用户点确认卡才能落库，不要用 sql 直接写。\n" +
                "描述：${parsed.args}"
    }
    fun items(): List<Item> = Kind.values().map { Item(it.cmd, "/${it.cmd}", it.hint) }
    fun match(inputAfterSlash: String): List<Item> {
        val q = inputAfterSlash.trim().lowercase()
        return items().filter { q.isEmpty() || it.cmd.lowercase().contains(q) }
    }
}
