package com.orangefish.lilcount

import com.orangefish.lilcount.agent.QueueAction
import com.orangefish.lilcount.agent.QueueEngine
import com.orangefish.lilcount.agent.QueuedMessage
import org.junit.Assert.assertEquals
import org.junit.Test

class QueueEngineTest {
    private fun msg(id: String, text: String) = QueuedMessage(id, text, 1L)
    @Test fun idleSendsBusyEnqueuesBlankIgnored() {
        val e = QueueEngine()
        assertEquals(QueueAction.None, e.onSendRequested("   ", false)); assertEquals(QueueAction.None, e.onSendRequested("", true))
        assertEquals(QueueAction.Send("hello", null), e.onSendRequested(" hello ", false))
        assertEquals(QueueAction.Enqueue, e.onSendRequested("next", true))
    }
    @Test fun stopBusyPausesAndDoesNotAutoAdvance() {
        val e = QueueEngine()
        assertEquals(QueueAction.None, e.onStopRequested(false)); assertEquals(QueueAction.Cancel, e.onStopRequested(true))
        val items = listOf(msg("q1", "a"), msg("q2", "b"))
        assertEquals(QueueAction.None, e.onRunEnded("cancelled", items))
        assertEquals(QueueAction.Send("a", "q1"), e.onRunEnded("done", items))
    }
    @Test fun naturalEndAutoAdvancesInFifoOrder() {
        for (stop in listOf("done", "truncated", "limit")) {
            assertEquals(QueueAction.Send("a", "q1"), QueueEngine().onRunEnded(stop, listOf(msg("q1", "a"), msg("q2", "b"))))
        }
        for (stop in listOf("cancelled", "degraded", "timeout", "error")) {
            assertEquals(QueueAction.None, QueueEngine().onRunEnded(stop, listOf(msg("q1", "a"))))
        }
        assertEquals(QueueAction.None, QueueEngine().onRunEnded("done", emptyList()))
    }
    @Test fun interruptPriorityIdleDirectAndWithdrawnTarget() {
        val e = QueueEngine(); val a = msg("q1", "a"); val b = msg("q2", "b")
        assertEquals(QueueAction.Send("b", "q2"), e.onInterruptRequested(b, false))
        assertEquals(QueueAction.Cancel, e.onInterruptRequested(b, true))
        assertEquals(QueueAction.Send("b", "q2"), e.onRunEnded("done", listOf(a, b)))
        val e2 = QueueEngine()
        assertEquals(QueueAction.Cancel, e2.onInterruptRequested(b, true))
        assertEquals(QueueAction.None, e2.onRunEnded("done", listOf(a)))
        val e3 = QueueEngine()
        assertEquals(QueueAction.Cancel, e3.onInterruptRequested(b, true)); e3.onSendRejected()
        assertEquals(QueueAction.Send("a", "q1"), e3.onRunEnded("done", listOf(a, b)))
    }
    @Test fun pausedStateDoesNotPersistAcrossRestart() {
        val old = QueueEngine(); old.onStopRequested(true); old.onRunEnded("cancelled", emptyList())
        val fresh = QueueEngine()
        assertEquals(QueueAction.None, fresh.onRunEnded("error", listOf(msg("q1", "a"))))
        assertEquals(QueueAction.Send("a", "q1"), fresh.onRunEnded("done", listOf(msg("q1", "a"))))
    }
}
