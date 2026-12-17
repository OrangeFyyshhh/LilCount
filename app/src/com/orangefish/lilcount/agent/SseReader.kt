package com.orangefish.lilcount.agent

/**
 * SSE 解析（spec-s2 §4）：按行喂入，空行派发事件。
 *
 * - 只认 `data:` / `event:`；`:` 开头是注释（Anthropic 的 ping），`id:` / `retry:` 忽略。
 * - 多行 `data` 用 `\n` 连接（同一事件内）。
 * - 单事件上限 1 MB：超了置 [overflow] 并清空/丢弃后续 `data:`，调用方按 `truncated` 收尾（spec §4）。
 */
internal class SseReader {

    class Event(val name: String?, val data: String)

    private val buf = StringBuilder()
    private var event: String? = null
    var overflow = false
        private set

    /** 喂一行（已去掉行尾 `\r`）。空行 → 返回事件（data 为空则不派发）。 */
    fun line(raw: String): Event? {
        if (raw.isEmpty()) {
            val d = buf.toString()
            val e = event
            buf.setLength(0)
            event = null
            if (d.isEmpty()) return null
            return Event(e, d)
        }
        when {
            raw.startsWith(":") -> Unit
            raw.startsWith("data:") -> {
                if (overflow) return null
                var v = raw.substring(5)
                if (v.startsWith(" ")) v = v.substring(1)
                if (buf.isNotEmpty()) buf.append('\n')
                buf.append(v)
                if (buf.length > MAX) {
                    overflow = true
                    buf.setLength(0)
                    event = null
                }
            }
            raw.startsWith("event:") -> {
                var v = raw.substring(6)
                if (v.startsWith(" ")) v = v.substring(1)
                event = v
            }
            else -> Unit
        }
        return null
    }

    /** EOF 时把没等到空行的半截事件交出来（代理截断常见形态）。 */
    fun flush(): Event? {
        if (buf.isEmpty()) return null
        val d = buf.toString()
        val e = event
        buf.setLength(0)
        event = null
        return Event(e, d)
    }

    companion object {
        const val MAX = 1 shl 20
    }
}
