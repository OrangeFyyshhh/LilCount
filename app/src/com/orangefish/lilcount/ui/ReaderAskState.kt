package com.orangefish.lilcount.ui

import org.json.JSONObject

enum class ReaderAskMode { QA, HISTORY }

data class SelectionQuote(val bookId: String, val bookTitle: String, val chapterIndex: Int,
                          val chapterTitle: String, val text: String, val anchorTop: Float) {
    fun contextBlock(question: String): String = buildString {
        append("【阅读选区】\n书名：《").append(bookTitle).append("》\n章节：").append(chapterTitle)
        append("\n选中原文：\n").append(text).append("\n【问题】\n").append(question)
    }
    fun shortSnippet(maxCodePoints: Int = 80): String {
        val s = text.replace(Regex("\\s+"), " ").trim()
        return if (s.codePointCount(0, s.length) > maxCodePoints)
            s.substring(0, s.offsetByCodePoints(0, maxCodePoints)) + "…" else s
    }
}

data class ReaderAskTurn(val runId: String, val question: String, val quoteText: String,
                         val answer: StringBuilder = StringBuilder(),
                         var streaming: Boolean = false, var status: String = "") {
    var error: String? = null
}

class ReaderAskState {
    var mode: ReaderAskMode = ReaderAskMode.QA
    var sessionId: String? = null
    var activeRunId: String? = null
    val turns = ArrayList<ReaderAskTurn>()
    var errorText: String? = null

    fun beginRun(runId: String, question: String, quoteText: String): Boolean {
        if (activeRunId != null) return false
        activeRunId = runId
        turns.add(ReaderAskTurn(runId, question, quoteText, streaming = true, status = "思考中…"))
        mode = ReaderAskMode.QA; errorText = null
        return true
    }

    fun appendDelta(runId: String, delta: String): Boolean {
        if (runId != activeRunId) return false
        val t = turns.lastOrNull { it.runId == runId } ?: return false
        t.answer.append(delta); if (delta.isNotEmpty()) t.status = ""
        return true
    }

    fun onToolStatus(runId: String): Boolean {
        if (runId != activeRunId) return false
        val t = turns.lastOrNull { it.runId == runId } ?: return false
        if (t.answer.isEmpty()) t.status = "正在查书…"
        return true
    }

    fun finish(runId: String, stop: String, error: String?): Boolean {
        if (runId != activeRunId) return false
        activeRunId = null
        val t = turns.lastOrNull { it.runId == runId } ?: return true
        t.streaming = false; t.error = error
        t.status = when (stop) {
            "done" -> ""
            "cancelled" -> "已停止"
            "timeout" -> "这次没等到回答"
            "truncated" -> "回答被截断了"
            "limit" -> "这一轮工具调用太多了"
            else -> error?.takeIf { it.isNotBlank() } ?: "回答没完成"
        }
        if (t.answer.isEmpty() && !error.isNullOrBlank()) errorText = error
        return true
    }

    fun loadPairs(sessionId: String, pairs: List<Pair<String, String>>) {
        if (activeRunId != null) return
        this.sessionId = sessionId; turns.clear()
        for ((q, a) in pairs) turns.add(ReaderAskTurn("", q, "").apply { answer.append(a) })
        mode = ReaderAskMode.QA; errorText = null
    }

    fun resetForNewSession() {
        sessionId = null; turns.clear(); errorText = null; mode = ReaderAskMode.QA
    }
}

internal fun pairHistoryMessages(json: String): List<Pair<String, String>> = try {
    val arr = JSONObject(json).optJSONArray("messages")
    val out = ArrayList<Pair<String, String>>(); var pending: String? = null
    if (arr != null) for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        when (o.optString("role")) {
            "user" -> { pending?.let { out.add(it to "") }; pending = o.optString("content") }
            "assistant" -> if (pending != null) { out.add(pending!! to o.optString("content")); pending = null }
        }
    }
    pending?.let { out.add(it to "") }
    out
} catch (_: Exception) { emptyList() }
