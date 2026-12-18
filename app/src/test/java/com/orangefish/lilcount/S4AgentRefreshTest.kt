package com.orangefish.lilcount

import android.content.Context
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ListView
import android.widget.TextView
import com.orangefish.lilcount.agent.AgentSink
import com.orangefish.lilcount.agent.AgentWiring
import com.orangefish.lilcount.ui.AgentKeyState
import com.orangefish.lilcount.ui.AgentScreen
import com.orangefish.lilcount.ui.AgentUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Shadows.shadowOf

/** W4：返回 agent 页自动刷新（设置 / 导入 / 阅读器关闭→书架）接缝。 */
class S4AgentRefreshTest : S2ServicesTestBase() {
    private val noop = object : AgentSink {
        override fun delta(json: String) {}; override fun done(json: String) {}; override fun confirm(json: String) {}; override fun degraded(json: String) {}
    }
    private fun all(v: View): List<View> = ArrayList<View>().also { out ->
        fun walk(x: View) {
            out.add(x)
            if (x is ViewGroup) for (i in 0 until x.childCount) walk(x.getChildAt(i))
        }
        walk(v)
    }
    private fun waitUntil(cond: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 5000
        while (!cond() && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue("等待条件超时", cond())
    }
    private fun configured() {
        val profiles = """[{"id":"chat","name":"Chat","proto":"chat","baseUrl":"https://example.invalid/v1","key":"test-key","model":"demo-model","ctxWindow":128000}]"""
        appCtx.getSharedPreferences("agent", Context.MODE_PRIVATE).edit()
            .putString("profiles", profiles).putString("active", "chat").commit()
    }
    @Test
    fun refreshStatusUpdatesHintAndSendButtonWithoutResettingInputOrMessages() {
        val screen = AgentScreen(appCtx, AgentWiring(appCtx, ds, noop))
        val send = all(screen).filterIsInstance<TextView>().firstOrNull { it.contentDescription == "发送" }
        val hint = all(screen).filterIsInstance<TextView>().firstOrNull { it.text == "先在设置里填模型 key" }
        assertNotNull(send); assertNotNull(hint)
        assertEquals(View.VISIBLE, hint!!.visibility); assertFalse(send!!.isEnabled)
        val input = all(screen).filterIsInstance<EditText>().first()
        input.setText("草稿内容")
        screen.addSystemMessage("已记下")
        val list = all(screen).filterIsInstance<ListView>().first()
        assertEquals(1, list.adapter.count)
        configured(); screen.refreshStatus()
        waitUntil { send.isEnabled }
        waitUntil { hint.text.toString() == "还没有导入书，问答只用账本数据" }
        rawDb().use { db ->
            db.execSQL(
                "INSERT OR REPLACE INTO book_index (book_id, state, pct, err, updated_at) VALUES (?,?,?,?,?)",
                arrayOf<Any?>("b00000001", "pending", 0, null, System.currentTimeMillis())
            )
        }
        screen.refreshStatus()
        waitUntil { hint.visibility == View.GONE && hint.text.isEmpty() }
        assertEquals("草稿内容", input.text.toString())
        assertEquals(1, list.adapter.count)
    }
    @Test
    fun applySettingsKeepsMessagesAndStreaming() {
        val s = AgentUiState { 1_000L }
        assertEquals(null, s.beginSend("你好", "r1"))
        s.applySettings(true, true, 128_000, false, true, "demo-model")
        assertTrue(s.configured); assertEquals(AgentKeyState.INVALID, s.keyState)
        assertEquals(1, s.messages.size); assertNotNull(s.streaming)
    }
    @Test
    fun shouldRefreshAgentTruthTable() {
        for (was in listOf(false, true)) for (now in listOf(false, true)) for (showing in listOf(false, true)) {
            assertEquals(was && !now && showing, MainActivity.shouldRefreshAgent(was, now, showing))
        }
    }
}
