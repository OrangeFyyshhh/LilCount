package com.orangefish.lilcount.agent

sealed interface QueueAction {
    data object None : QueueAction
    data object Enqueue : QueueAction
    data class Send(val text: String, val dequeueId: String?) : QueueAction
    data object Cancel : QueueAction
}

/** 排队纯逻辑状态机（spec ascii-core §4.5）；无 Android 依赖，状态不跨进程持久化。 */
class QueueEngine {
    private var interruptId: String? = null
    private var paused = false

    fun onSendRequested(text: String, busy: Boolean): QueueAction {
        val t = text.trim()
        return when {
            t.isEmpty() -> QueueAction.None
            busy -> QueueAction.Enqueue
            else -> QueueAction.Send(t, null)
        }
    }
    fun onStopRequested(busy: Boolean): QueueAction {
        if (!busy) return QueueAction.None
        paused = true
        return QueueAction.Cancel
    }
    fun onInterruptRequested(item: QueuedMessage, busy: Boolean): QueueAction {
        if (!busy) return QueueAction.Send(item.text, item.id)
        interruptId = item.id; paused = false
        return QueueAction.Cancel
    }
    fun onRunEnded(stop: String, items: List<QueuedMessage>): QueueAction {
        val iid = interruptId
        val next = when {
            iid != null -> items.firstOrNull { it.id == iid }?.let { QueueAction.Send(it.text, it.id) }
            paused -> null
            stop in AUTO_ADVANCE && items.isNotEmpty() -> QueueAction.Send(items[0].text, items[0].id)
            else -> null
        }
        clearFlags()
        return next ?: QueueAction.None
    }
    fun onSendRejected() = clearFlags()
    private fun clearFlags() { interruptId = null; paused = false }
    companion object { val AUTO_ADVANCE = setOf("done", "truncated", "limit") }
}
