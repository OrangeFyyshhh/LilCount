package com.orangefish.lilcount.agent

/**
 * W2 提供的数据面；W1 只经这里碰库。全部字符串进 / 字符串出：
 * 成功返回 spec §6 的 JSON 文本，失败返回 "ERROR <code>: <原文>\nhint: <一行>"。
 */
interface AgentServices {
    // 会话（spec §5.4）
    fun sessionStart(runId: String, at: Long)
    fun sessionStart(runId: String, at: Long, sessionId: String?) = sessionStart(runId, at)
    fun sessionEnd(runId: String, stop: String, inTok: Int, outTok: Int, ctxTok: Int, toolsJson: String)
    fun appendMessage(runId: String, role: String, content: String, toolJson: String?, at: Long)
    fun recentMessages(limit: Int): String
    fun recentMessages(limit: Int, sessionId: String?): String = recentMessages(limit)
    fun historySessions(limit: Int, offset: Int): String = "{\"sessions\":[],\"total\":0}"
    fun sessionStart(runId: String, at: Long, sessionId: String?, workspace: String) = sessionStart(runId, at, sessionId)
    fun historySessions(limit: Int, offset: Int, workspace: String = WS_DEFAULT): String = historySessions(limit, offset)
    fun workspaces(): List<String> = emptyList()
    fun workspaceOfSession(sessionId: String): String? = null

    // 工具（spec §6）
    fun sql(query: String): String
    fun ledgerPropose(json: String, runId: String, turn: Int): String
    fun memoryRecall(id: String): String
    fun memoryPropose(text: String, runId: String, turn: Int): String
    fun memoryProfile(): String
    fun memoryDecay(now: Long): Int
    fun bookSearch(query: String, semantic: Boolean): String
    fun bookRead(bookId: String, chapter: Int, start: Int, end: Int): String
    fun bookIndexStatus(): String
    fun enqueueBookIndex(bookId: String)
    fun dropBookIndex(bookId: String)   // 书删除（spec §7.1）：同事务清 chunk/fts/index/vec
    fun proposalShow(): String
    fun proposalPropose(json: String, runId: String, turn: Int): String

    // 确认卡（spec §10）：登记在 W2，渲染在 W1；接受后才落库
    fun pendingCards(): Int
    fun confirmResolve(cardId: String, button: String): String

    // 主动指正（spec §12）：写操作提交后静默跑一次，返回角标文本或 null
    fun proactiveAfterWrite(): String?
}

object AgentServicesFactory {                 // 由 W2 提供实现体
    fun create(ctx: android.content.Context, embedder: (List<String>) -> List<FloatArray>?): AgentServices =
        AgentServicesImpl(ctx, embedder, com.orangefish.lilcount.DataStore.agentHost())
}
