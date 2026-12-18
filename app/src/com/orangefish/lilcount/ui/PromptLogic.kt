package com.orangefish.lilcount.ui
import com.orangefish.lilcount.agent.BookCatalog
import com.orangefish.lilcount.agent.CachedModel
import com.orangefish.lilcount.agent.EffortLevel
import com.orangefish.lilcount.agent.UserCmd
import java.util.Locale
/** D5 接缝便捷别名（D3 最终类型为准）。 */
typealias ModelOption = CachedModel
typealias BookRef = BookCatalog.Ref
typealias CmdRef = UserCmd.Item
enum class TriggerKind { AT, SLASH }
/** 光标前最后一个空白分隔 token 的触发信息（起止下标 [start, end)）。 */
data class Trigger(val kind: TriggerKind, val query: String, val start: Int, val end: Int)
/** 发送键四态（spec §3.1）；未配置 / 空输入在非流式下为 DISABLED。 */
fun sendMode(busy: Boolean, configured: Boolean, text: String): SendMode {
    val empty = text.trim().isEmpty()
    return when { busy -> if (empty) SendMode.STOP else SendMode.QUEUE; !configured || empty -> SendMode.DISABLED; else -> SendMode.SEND }
}
/** 识别光标前的 `@` / `/` 触发词；删除触发字符或光标离开 token 返回 null。 */
fun detectTrigger(text: String, cursor: Int): Trigger? {
    val c = cursor.coerceIn(0, text.length)
    if (c == 0) return null
    var start = c
    while (start > 0 && !text[start - 1].isWhitespace()) start--
    if (start >= c) return null
    var end = c
    while (end < text.length && !text[end].isWhitespace()) end++
    val token = text.substring(start, c)
    return when (text[start]) {
        '@' -> if (token.startsWith("@")) Trigger(TriggerKind.AT, token.substring(1), start, end) else null
        '/' -> Trigger(TriggerKind.SLASH, token.substring(1), start, end)
        else -> null
    }
}
/** 用选中项替换触发 token，保证末尾一个空格，光标落到空格之后。 */
fun applyPick(text: String, cursor: Int, trigger: Trigger, replacement: String): Pair<String, Int> {
    val start = trigger.start.coerceIn(0, text.length)
    val end = maxOf(trigger.end, cursor.coerceIn(start, text.length)).coerceAtMost(text.length)
    val rep = if (replacement.endsWith(" ")) replacement else "$replacement "
    val rest = text.substring(end)
    val tail = if (rep.endsWith(" ") && rest.startsWith(" ")) rest.substring(1) else rest // 避免双空格
    return (text.substring(0, start) + rep + tail) to (start + rep.length)
}
fun filterBooks(books: List<BookRef>, query: String): List<BookRef> {
    val q = query.trim()
    return if (q.isEmpty()) books else books.filter { it.title.contains(q, ignoreCase = true) }
}
fun filterCommands(cmds: List<CmdRef>, query: String): List<CmdRef> {
    val q = query.trim().removePrefix("/").lowercase(Locale.ROOT)
    if (q.isEmpty()) return cmds
    return cmds.filter { it.cmd.lowercase(Locale.ROOT).contains(q) || it.label.lowercase(Locale.ROOT).contains(q) }
}
/** 排队卡「编辑」放回输入框：空则直接填，非空则原文本 + 换行 + 该条。 */
fun editIntoInput(existing: String, itemText: String): String = if (existing.isEmpty()) itemText else existing + "\n" + itemText
/** 两位序号（index 从 0 开始）：`排队 01`。 */
fun queueTag(index: Int): String = String.format(Locale.US, "排队 %02d", index + 1)
fun effortLabel(level: EffortLevel?): String = level?.label ?: "中"
fun effortEn(level: EffortLevel?): String = when (level) {
    EffortLevel.LOW -> "LOW"; EffortLevel.MEDIUM -> "MED"; EffortLevel.HIGH -> "HIGH"
    EffortLevel.XHIGH -> "XHIGH"; EffortLevel.MAX -> "MAX"; null -> "MED"
}
