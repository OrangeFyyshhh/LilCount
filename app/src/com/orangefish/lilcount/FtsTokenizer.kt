package com.orangefish.lilcount

import android.database.sqlite.SQLiteDatabase

/**
 * FTS4 + ICU 落地（spec-s1-data.md §8.2）：
 * - Android 系统 SQLite 只含 FTS3/4，没有 FTS5（§8.2 实测表），所以用 FTS4。
 * - icu 分词在 API 36 实测可用；API 24 未验证（C1）：运行时捕获
 *   "unknown tokenizer" 自动切 bigram，不静默吞其它异常。
 * - bigram 规则：连续 CJK（U+3400–4DBF / U+4E00–9FFF / U+F900–FAFF）切成重叠
 *   二元组，单字保留原字；非 CJK 连续字母/数字按小写词输出；词间单空格连接。
 *   bigram 下查询侧把每个空白分隔词交给 [bigramQuery]，调用方不手工切词。
 * S2 的 book_fts 直接复用本对象的探测与预切接口。
 */
object FtsTokenizer {

    /** 探测 SQL（§8.2 原文）：tokenize= 的值不能加双引号，加了会报 unknown tokenizer。 */
    const val PROBE_SQL =
        "CREATE VIRTUAL TABLE temp.__fts_probe USING fts4(x, tokenize=icu)"

    /** bigram 模式建表原文（省略 tokenize=，与 spec-s2-runtime.md §7.1 一致）。 */
    const val BIGRAM_TABLE_SQL = "CREATE VIRTUAL TABLE IF NOT EXISTS book_fts USING fts4(chunk_id UNINDEXED, text)"

    private fun isCjk(c: Char): Boolean =
        (c.code in 0x3400..0x4DBF) || (c.code in 0x4E00..0x9FFF) || (c.code in 0xF900..0xFAFF)

    /**
     * 预切：基金持仓成本 → 基金 金持 持仓 持成 成本；单字保留原字；
     * 非 CJK 连续字母/数字按小写词输出；词间单空格连接。
     */
    fun prepareText(text: String): String {
        if (text.isEmpty()) return ""
        val out = ArrayList<String>()
        var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                isCjk(c) -> {
                    val s = i
                    while (i < text.length && isCjk(text[i])) i++
                    val run = text.substring(s, i)
                    if (run.length == 1) out.add(run)
                    else for (j in 0 until run.length - 1) out.add(run.substring(j, j + 2))
                }
                c.isLetterOrDigit() -> {
                    val s = i
                    while (i < text.length && text[i].isLetterOrDigit()) i++
                    out.add(text.substring(s, i).lowercase())
                }
                else -> i++
            }
        }
        return out.joinToString(" ")
    }

    /**
     * bigram 模式下的查询：每个空白分隔词用 [prepareText] 预切，二元组/单词用双引号
     * 包成 FTS4 phrase，多词按 AND 语义连接。Android 系统 FTS4 未开 enhanced query
     * syntax，显式 `AND` 会被当成普通词元（实测 0 命中）；FTS4 中短语间空格即隐式 AND。
     * 单字查询可能 0 命中，属已知限制，不伪装命中。
     */
    fun bigramQuery(query: String): String {
        val terms = query.trim().split(' ', '\t', '\n', '\r').filter { it.isNotEmpty() }
        if (terms.isEmpty()) return ""
        return terms.map { t ->
            val prepared = prepareText(t).split(' ').filter { it.isNotEmpty() }
            if (prepared.isEmpty()) "" else "\"" + prepared.joinToString(" ") + "\""
        }.filter { it.isNotEmpty() }.joinToString(" ")
    }

    /** 库已有 meta.fts_tokenizer 时直接复用，不再探测。 */
    fun current(db: SQLiteDatabase): String {
        db.rawQuery("SELECT value FROM meta WHERE key=?",
            arrayOf(Schema.META_FTS_TOKENIZER)).use { c ->
            if (c.moveToFirst() && !c.isNull(0)) return c.getString(0)
        }
        return "bigram"   // 未探测过时的保守默认（S2 建 book_fts 前无查询需求）
    }
}
