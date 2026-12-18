package com.orangefish.lilcount.agent

import org.json.JSONObject

/**
 * `run` 工具的唯一执行点（spec-s2 §6）：把 [CmdParser] 的命令分发给 [AgentServices]，
 * 唯一例外是 `http get`（网络在 W1 的 [AgentHttp]，不进数据面）。
 *
 * 返回**总是**普通工具结果：成功是 spec §6 的 JSON 文本，失败是 `ERROR <code>: <原文>\nhint: <一行>`。
 * 错误不弹 UI、不中断本轮，模型自行修正。
 */
internal class ToolRunner(
    private val svc: AgentServices,
    private val http: AgentHttp
) {

    /** `run` 工具的 description（spec §5.1：工具语法表放这里，不占那 200 字）。 */
    val description: String = DESC

    /** 本轮第几次调用（`E_LIMIT` 用，spec §15「同一轮 run > 12 次」）。 */
    var calls: Int = 0
        private set

    fun reset() {
        calls = 0
    }

    fun run(cmd: String, runId: String, turn: Int): String {
        if (calls >= MAX_CALLS) return agentError("E_LIMIT", "本轮 run 已调用 $MAX_CALLS 次")
        calls++
        val parsed = try {
            CmdParser.parse(cmd)
        } catch (e: CmdParser.Syntax) {
            return agentError("E_SYNTAX", e.detail, e.hint)
        }
        return when (parsed) {
            is CmdParser.Cmd.Sql -> svc.sql(parsed.query)
            is CmdParser.Cmd.LedgerPropose -> svc.ledgerPropose(parsed.json, runId, turn)
            is CmdParser.Cmd.BookSearch -> svc.bookSearch(parsed.query, !parsed.keywordOnly)
            is CmdParser.Cmd.BookRead -> svc.bookRead(parsed.bookId, parsed.chapter, parsed.start, parsed.end)
            is CmdParser.Cmd.MemoryRecall -> svc.memoryRecall(parsed.id)
            is CmdParser.Cmd.MemoryPropose -> svc.memoryPropose(parsed.text, runId, turn)
            is CmdParser.Cmd.ProposalShow -> svc.proposalShow()
            is CmdParser.Cmd.ProposalPropose -> svc.proposalPropose(parsed.json, runId, turn)
            is CmdParser.Cmd.HttpGet -> httpGet(parsed.url)
        }
    }

    private fun httpGet(url: String): String = try {
        http.getFollow(url)
    } catch (e: AgentHttp.NetFail) {
        agentError(e.kind, e.message ?: "网络失败", if (e.kind == "E_TIMEOUT") "15 秒内没有响应" else "检查网络后重试")
    } catch (e: Exception) {
        agentError("E_NET", e.javaClass.simpleName + ": " + (e.message ?: ""), "检查网络后重试")
    }

    companion object {
        const val MAX_CALLS = 12

        private val DESC = """
`run` 执行一条命令，一次只执行一条。语法：空白分隔，含空格的参数用双引号包住（内部 \" 与 \\ 转义），总长 ≤ 4 KB。
命令与返回：

sql "<SELECT …>"
  → {"rows":[…],"n":k,"truncated":bool}；只读，200 行上限，单格 8 KB 截断，5 秒超时。
  → 表：ledger(id,ts,day,month,amount_cents,kind,cat,note) / portfolio(code,name,raw,updated_at) / pref(key,value)
    / memory / proposal / proposal_rev / book_chunk / book_index
  → 视图：v_ledger / v_month / v_cat / v_portfolio（amount_yuan 是元）

ledger propose "<JSON>"
  → {"card":"<cardId>"}；不写库，用户点确认卡才写。
  → 新增 {"op":"add","day":"YYYY-MM-DD","kind":"expense","cat":"餐饮","amount_yuan":28.5,"note":""}
  → 修改 {"op":"update","id":"<ledger.id>","patch":{…}}
  → 删除 {"op":"delete","id":"<ledger.id>"}
  金额用元；day 必须是真实日期；ts 由 app 按该日 12:00 生成。

book search "<词>" [--semantic|--keyword]
  → {"hits":[{book,title,chapter,chunk,score,snippet}],"n":k,"vec":"on|off"}，最多 8 条；默认混合：关键词命中优先（score 为 null），向量语义补足（score 为相似度）。
  → 向量未开启 / 未配端点 / 失败时自动退回关键词并带 vec:"off"，不报错。
  → --keyword 只用关键词；--semantic 兼容旧写法（同默认）。

book read <书id> <章> <起-止>
  → {"book","chapter","start","end","text"}；纯文本，≤ 8 KB。章从 1 开始，起止是章内字符偏移（1 起闭区间）。

http get <url>
  → {"status":200,"body":"…"}；只允许 http/https，≤ 3 跳重定向，15 秒超时，body ≤ 64 KB。

memory recall <id>
  → {"id","text","created_at","source_run","source_turn"}；只查 active，其余 E_NOTFOUND。

memory propose "<内容>"
  → {"card":"<cardId>"}；不写库，用户点确认卡才写。只记用户自述的事实。

proposal show
  → {"body":{…},"version":n,"revs":[最近 5 版摘要]}

proposal propose "<JSON>"
  → {"card":"<cardId>"}；不写库。JSON 为 {"reason":"…","source":"…","body":{…}}，body 是完整新版本。

错误一律返回纯文本：ERROR <code>: <原文> + 换行 + hint: <一行提示>。
code ∈ E_SYNTAX / E_SQL / E_DENY / E_TIMEOUT / E_NET / E_NOTFOUND / E_TOOMANY / E_LIMIT / E_BUSY。
""".trimIndent()

        /** 工具入参 schema（三协议共用，形状由各 Provider 自己包）。 */
        val SCHEMA = JSONObject(
            """{"type":"object","properties":{"cmd":{"type":"string","description":"一条 run 命令"}},"required":["cmd"]}"""
        )
    }
}
