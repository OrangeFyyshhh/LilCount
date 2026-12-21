package com.orangefish.lilcount.agent

import org.json.JSONObject

/**
 * 上下文拼装（spec-s2 §5）。
 *
 * - 描述模板是**纯描述、零规则**（§5.1 已批准）：不写"你应该"、不写投资建议口径、不写格式化要求。
 * - 拼接顺序固定：`system(描述 + 档案)` → 历史消息 → `system(仪表一行)`；仪表每轮替换，不累积（§5.2）。
 * - 自动压缩默认关，唯一触发是估算 token > 窗口 85%（§5.2），压完仪表标 `compacted`。
 */
internal class ContextBuilder(private val svc: AgentServices) {

    /** spec §5.1 逐字（159 汉字 + 36 个英文/标识符词）。改一个字都算改合同。 */
    val description: String = DESC

    /** 常驻极小档案（§8.4）：每轮注入、不参与检索，预算 ≤ 80 token。 */
    fun profile(): String = try {
        val o = JSONObject(svc.memoryProfile())
        val t = o.optString("text", "")
        if (t.isBlank()) "" else "\n\n" + t
    } catch (_: Exception) {
        ""
    }

    fun systemText(): String = description + profile()

    /** `@书名` 引用块（spec ascii-core §4.4）：只追加到系统提示，不改 description / systemText。 */
    fun citationBlock(refs: List<BookCatalog.Ref>, hits: List<BookCatalog.Citation>): String {
        if (refs.isEmpty() && hits.isEmpty()) return ""
        val sb = StringBuilder("\n\n## 引用书籍")
        if (refs.isNotEmpty()) sb.append("\n").append(refs.joinToString("、") { "《${it.title}》" })
        for (h in hits) sb.append("\n- 《${h.title}》第 ${h.chapter} 章：${h.snippet}")
        return sb.append("\n回答优先引用这些书并注明章节").toString()
    }

    /** 历史消息（`agent_msg` 最近 limit 条，升序）：只取 user / assistant 的文本轮次；sessionId 非空时按会话过滤。 */
    fun history(limit: Int = 40, sessionId: String? = null): List<Turn> {
        val out = ArrayList<Turn>()
        val raw = try {
            JSONObject(if (sessionId != null) svc.recentMessages(limit, sessionId) else svc.recentMessages(limit))
        } catch (_: Exception) { return out }
        val arr = raw.optJSONArray("messages") ?: return out
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val role = o.optString("role", "")
            val content = o.optString("content", "")
            if (content.isEmpty()) continue
            when (role) {
                "user" -> out.add(Turn("user", content))
                "assistant" -> out.add(Turn("assistant", content))
                /* tool 轮次已经以文本形式写进 assistant 轮的 tool_json，不重复注入 */
            }
        }
        return out
    }

    /** 估算 token（§5.2）：`ceil(cjk × 0.7 + other / 4)`。 */
    fun estimate(text: String): Int = estimateTokens(text)

    /** 整段上下文的估算值（描述 + 档案 + 历史 + 仪表）。 */
    fun estimateAll(turns: List<Turn>): Int {
        var n = estimate(systemText())
        for (t in turns) n += estimate(t.text) + 4
        return n
    }

    /** §5.2：估算超过窗口 85% 才压缩，默认不压。 */
    fun needsCompact(est: Int, window: Int): Boolean =
        window > 0 && est.toLong() * 100L > window.toLong() * 85L

    /** 压缩请求的系统提示（§5.2 固定文案）。 */
    val compactSystem: String =
        "把以下对话压成不超过 300 字的事实摘要，保留数字与日期。"

    /** 压缩用的纯文本输入：把历史轮次平铺成对话记录。 */
    fun compactInput(turns: List<Turn>): String {
        val sb = StringBuilder()
        for (t in turns) {
            if (t.text.isEmpty()) continue
            sb.append(if (t.role == "user") "用户：" else "助手：").append(t.text).append('\n')
        }
        return sb.toString()
    }

    /**
     * 每轮仪表（§5.3）：`ctx 12.4k/128k · in 3.1k out 412 · 2.4s · tools 3 (sql 2, book 1) · compacted?`
     * 不显示金额、不显示成本（§12.2）。
     */
    fun gauge(ctxTok: Int, window: Int, inTok: Int, outTok: Int, ms: Long, tools: List<String>, compacted: Boolean): String {
        val sb = StringBuilder()
        sb.append("ctx ").append(k(ctxTok)).append('/').append(k(window))
        sb.append(" · in ").append(k(inTok)).append(" out ").append(k(outTok))
        sb.append(" · ").append(String.format(java.util.Locale.US, "%.1fs", ms / 1000.0))
        sb.append(" · tools ").append(tools.size)
        if (tools.isNotEmpty()) {
            val grouped = LinkedHashMap<String, Int>()
            for (t in tools) grouped[t] = (grouped[t] ?: 0) + 1
            sb.append(" (").append(grouped.entries.joinToString(", ") { "${it.key} ${it.value}" }).append(")")
        }
        if (compacted) sb.append(" · compacted")
        return sb.toString()
    }

    private fun k(n: Int): String =
        if (n < 1000) n.toString() else String.format(java.util.Locale.US, "%.1fk", n / 1000.0)

    companion object {
        /** 描述模板（spec §5.1，已批准）。 */
        private val DESC = """
你在一台手机上，和一个用它记账的人一起看他的钱。

手机里有一个只读的 SQLite 库。`ledger` 每行一笔：`day`(YYYY-MM-DD)、`month`、`kind`(expense 支出 / income 收入 / save 存钱)、`cat`、`amount_cents`(整数分)。视图 `v_ledger`、`v_month`、`v_cat`、`v_portfolio` 已算好常用聚合，`amount_yuan` 是元。`portfolio` 是基金持仓。时间都是设备本地时区。

`run` 有七组命令：`sql`、`ledger propose`、`book search`、`book read`、`http get`、`memory recall`、`proposal show`；语法写在 `run` 工具的 `description` 里。动到数据时这个人会先看到一张确认卡。

书被切成块，块上有全文索引。开启向量后，书块还能按意思找。

每轮你会看到上一轮的用量：上下文占多少、花多少 token、用多久。对话完整存在手机上，随时能回看。
""".trimIndent()

        /** §5.2 估算：CJK 按 0.7 token/字，其余按 1/4。 */
        fun estimateTokens(text: String): Int {
            var cjk = 0
            var other = 0
            for (ch in text) {
                if (isCjk(ch)) cjk++ else other++
            }
            return Math.ceil(cjk * 0.7 + other / 4.0).toInt()
        }

        private fun isCjk(ch: Char): Boolean {
            val c = ch.code
            return (c in 0x3000..0x303F) || (c in 0x3400..0x4DBF) || (c in 0x4E00..0x9FFF) ||
                (c in 0xF900..0xFAFF) || (c in 0xFF00..0xFFEF)
        }
    }
}
