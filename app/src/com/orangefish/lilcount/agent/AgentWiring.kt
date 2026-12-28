package com.orangefish.lilcount.agent

import android.content.Context
import com.orangefish.lilcount.DataStore
import org.json.JSONObject

interface ReaderAskListener {
    fun onReaderDelta(json: String)
    fun onReaderDone(json: String)
    fun onReaderDegraded(json: String)
}

/**
 * 唯一构造点（split §2「谁写 wiring」）：`AgentServicesFactory.create(...)` 只在这里调一次。
 *
 * 桥方法在这里收口，`MainActivity.Bridge` 只做一行转发；所有回调经 [Sink] 回到网页。
 * 会话表 / 确认卡都在数据面（W2），本类不碰库、不缓存卡。
 */
class AgentWiring(ctx: Context, ds: DataStore?, private val sink: AgentSink) {

    /* 应用级 Context：主题切换 recreate 时运行时可跨 Activity 保留，避免持有已销毁的 Activity。 */
    private val appCtx: Context = ctx.applicationContext ?: ctx
    val prefs = AgentPrefs(appCtx, ds)
    private val http = AgentHttp("LilCount/" + versionName(appCtx))

    /** embedder 走 W1 的 `/embeddings`（split §2：W2 不自己发请求）。 */
    private val svc: AgentServices = AgentServicesFactory.create(appCtx) { texts ->
        val id = prefs.provider()
        val url = prefs.embedUrl()
        val model = prefs.embedModel()
        if (url.isBlank() || model.isBlank()) null
        else http.embed(url, prefs.key(id), model, texts)
    }

    private val loop = AgentLoop(prefs, svc, http, sink)
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val readerListeners = java.util.concurrent.CopyOnWriteArrayList<ReaderAskListener>()
    @Volatile private var readerConfirmHandler: java.util.function.Consumer<String>? = null
    private val readerLoop = AgentLoop(prefs, svc, http, ReaderLoopSink(), SLOT_READER)

    private inner class ReaderLoopSink : AgentSink {
        private fun dispatch(block: () -> Unit) {
            if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) block() else mainHandler.post(block)
        }
        override fun delta(json: String) = dispatch { readerListeners.toTypedArray().forEach { it.onReaderDelta(json) } }
        override fun done(json: String) = dispatch { readerListeners.toTypedArray().forEach { it.onReaderDone(json) } }
        override fun degraded(json: String) = dispatch { readerListeners.toTypedArray().forEach { it.onReaderDegraded(json) } }
        override fun confirm(json: String) { readerConfirmHandler?.accept(json) }
    }

    fun setReaderConfirmHandler(cb: java.util.function.Consumer<String>?) { readerConfirmHandler = cb }
    fun addReaderListener(l: ReaderAskListener) { readerListeners.addIfAbsent(l) }
    fun removeReaderListener(l: ReaderAskListener) { readerListeners.remove(l) }
    fun isReaderRunning(): Boolean = readerLoop.busy()
    fun sendReader(text: String, contextBlock: String, bookId: String? = null): String {
        if (!bookId.isNullOrBlank()) prefs.setWorkspace(bookWorkspace(bookId), SLOT_READER)
        return readerLoop.send(text, contextBlock)
    }
    fun cancelReader(runId: String): String = readerLoop.cancel(runId)
    fun historyFor(sessionId: String, limit: Int): String = try {
        svc.recentMessages(if (limit <= 0) 40 else limit, sessionId)
    } catch (_: Exception) { "{\"messages\":[]}" }
    fun historyWorkspaces(): String = try {
        val arr = org.json.JSONArray().put(WS_DEFAULT)
        svc.workspaces().forEach { val w = normWorkspace(it); if (w != WS_DEFAULT) arr.put(w) }
        JSONObject().put("workspaces", arr).toString()
    } catch (_: Exception) { "{\"workspaces\":[\"default\"]}" }

    /* ---------------- 桥（spec §2 表） ---------------- */

    /** 立即返回 `{"runId":…}`；已有 run 时 `ERROR E_BUSY`。 */
    fun send(text: String): String = loop.send(text)

    fun cancel(runId: String): String = loop.cancel(runId)

    /** `agentConfirmResult(cardId, buttonId)`：`buttonId ∈ cancel/keep/accept`。 */
    fun confirm(cardId: String, button: String): String =
        try {
            svc.confirmResolve(cardId, button)
        } catch (e: Exception) {
            agentError("E_SYNTAX", e.javaClass.simpleName + ": " + (e.message ?: ""))
        }

    fun settings(): String = prefs.settingsJson()

    fun saveSettings(json: String): String = prefs.saveSettingsJson(json)

    /** C1：清空所有数据 → 清掉 CardRegistry 内存里的待确认卡。 */
    fun clearPendingCards() {
        try { (svc as? AgentServicesImpl)?.clearPendingCards() } catch (_: Exception) {}
    }

    /** C2：重建后把 CardRegistry 内存里的待确认卡重新挂到新的全局确认层。 */
    fun pendingCardsJson(): String = try {
        svc.cardsJson()
    } catch (_: Exception) {
        "{\"cards\":[]}"
    }

    /** 进 agent tab：跑一次记忆衰减（§8.3：冷启动 + 每次进 tab，不常驻、不定时器）。 */
    fun onTabOpen() {
        val t = Thread({
            try { svc.memoryDecay(System.currentTimeMillis()) } catch (_: Exception) {}
            try {
                val cards = svc.cardsJson()
                val arr = JSONObject(cards).optJSONArray("cards") ?: return@Thread
                for (i in 0 until arr.length()) {
                    val c = arr.optJSONObject(i) ?: continue
                    sink.confirm(c.toString())
                }
            } catch (_: Exception) {}
        }, "lilcount-agent-tab")
        t.isDaemon = true
        t.start()
    }

    /** 首启外发告知（§14.3）：`consent` 未设置时弹一次，默认允许发送。 */
    fun consent(): String {
        prefs.put(JSONObject().put("agent.consent", true))
        return "ok"
    }

    /** 冷启动一次：记忆衰减 + 主动指正未读数（§8.3 / §12）。 */
    fun onColdStart() {
        val t = Thread({
            try { svc.memoryDecay(System.currentTimeMillis()) } catch (_: Exception) {}
        }, "lilcount-agent-boot")
        t.isDaemon = true
        t.start()
    }

    /** 书籍索引入队（§7.1 后台静默建索引）：导入完成后由桥调一次。 */
    fun enqueueBook(bookId: String) {
        if (bookId.isBlank()) return
        val t = Thread({
            try { svc.enqueueBookIndex(bookId) } catch (_: Exception) {}
        }, "lilcount-agent-index")
        t.isDaemon = true
        t.start()
    }

    /** 删书后清索引（spec §7.1）：由 `MainActivity.deleteBook` 在目录删除成功后调用。 */
    fun dropBookIndex(bookId: String) {
        if (bookId.isBlank()) return
        try { svc.dropBookIndex(bookId) } catch (_: Exception) {}
    }

    fun indexStatus(): String = try { svc.bookIndexStatus() } catch (e: Exception) {
        agentError("E_DENY", e.message ?: "数据层未就绪")
    }

    /** 网页重载后从 `agent_msg` 恢复当前会话对话（spec §15；agent-history D10 按会话过滤）。 */
    fun history(limit: Int): String = try {
        svc.recentMessages(if (limit <= 0) 40 else limit, prefs.currentSessionId())
    } catch (e: Exception) {
        "{\"messages\":[]}"
    }

    /** 会话历史列表（agent-history §2.6）。 */
    fun historySessions(limit: Int, offset: Int, workspace: String = WS_DEFAULT): String = try {
        svc.historySessions(limit, offset, normWorkspace(workspace))
    } catch (e: Exception) {
        "{\"sessions\":[],\"total\":0}"
    }

    /** 书籍删除确认卡（split §8 S2-2）：`app.js` 的删书入口先要一张卡。 */
    fun bookDeleteCard(bookId: String, title: String): String {
        val impl = svc as? AgentServicesImpl ?: return agentError("E_DENY", "数据面未就绪")
        return try {
            val r = impl.bookDeleteCard(bookId, title)
            if (!r.startsWith("ERROR")) {
                val arr = JSONObject(svc.cardsJson()).optJSONArray("cards")
                if (arr != null) for (i in 0 until arr.length()) {
                    val c = arr.optJSONObject(i) ?: continue
                    if (c.optString("cardId") == JSONObject(r).optString("card")) sink.confirm(c.toString())
                }
            }
            r
        } catch (e: Exception) {
            agentError("E_DENY", e.message ?: "数据面未就绪")
        }
    }

    fun proactiveBadge(): String = try {
        svc.proactiveAfterWrite() ?: ""
    } catch (_: Exception) {
        ""
    }

    private fun versionName(ctx: Context): String = try {
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "0"
    } catch (_: Exception) {
        "0"
    }
}
