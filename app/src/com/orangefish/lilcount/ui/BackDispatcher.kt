package com.orangefish.lilcount.ui

/**
 * nav §1.4 唯一五级返回栈：priority 越小越先处理（1 最上层），同层后注册者先处理（LIFO）。
 * W1 只注册账本页相关层；后续波直接注册自己的层，不新建 dispatcher。
 */
object BackDispatcher {
    /** 1 确认卡 / 底部弹层 / 月份选择 / 记一笔 / 侧边栏展开 */
    const val LEVEL_OVERLAY = 1
    /** 2 阅读器 / 分享卡 / 侧边栏页面 */
    const val LEVEL_PAGE = 2
    /** 3 agent 正在流式生成 */
    const val LEVEL_STREAM = 3
    /** 4 当前 tab = agent */
    const val LEVEL_TAB = 4
    /** 5 当前 tab = 账本 → 返回 false，交系统退出 */

    class Registration internal constructor(internal val seq: Long, internal val level: Int, internal val handler: () -> Boolean) {
        @Volatile var active: Boolean = true
            private set

        fun cancel() {
            if (!active) return
            active = false
            synchronized(lock) { handlers.remove(this) }
        }
    }

    private val lock = Any()
    private val handlers = ArrayList<Registration>()
    private var seq = 0L

    @JvmStatic
    fun register(level: Int, handler: () -> Boolean): Registration {
        synchronized(lock) {
            val r = Registration(++seq, level, handler)
            handlers.add(r)
            return r
        }
    }

    /** true = 已消费；false = 落到第 5 层，由 Activity finish()。 */
    @JvmStatic
    fun dispatch(): Boolean {
        val snapshot = synchronized(lock) {
            handlers.filter { it.active }.sortedWith(compareBy<Registration> { it.level }.thenByDescending { it.seq })
        }
        for (h in snapshot) {
            if (!h.active) continue
            val consumed = try {
                h.handler()
            } catch (_: Throwable) {
                false
            }
            if (consumed) return true
        }
        return false
    }

    @JvmStatic
    fun reset() {
        synchronized(lock) {
            handlers.clear()
            seq = 0L
        }
    }
}
