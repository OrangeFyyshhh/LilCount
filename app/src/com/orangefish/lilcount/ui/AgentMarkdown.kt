@file:Suppress("DEPRECATION")
package com.orangefish.lilcount.ui
import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import android.os.SystemClock
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.TextPaint
import android.text.method.LinkMovementMethod
import android.text.style.*
import android.view.Gravity
import android.view.View
import android.widget.*
import org.commonmark.ext.gfm.strikethrough.Strikethrough
import org.commonmark.ext.gfm.strikethrough.StrikethroughExtension
import org.commonmark.ext.gfm.tables.*
import org.commonmark.node.*
import org.commonmark.parser.Parser
import java.util.Locale
import java.util.WeakHashMap

/** 聊天正文 Markdown 渲染（design/agent-markdown/spec.md）：CommonMark AST → 原生 View，工具结果永不进入。 */
internal object AgentMarkdown {
    const val LIVE_RENDER_INTERVAL_MS: Long = 80L
    const val LIVE_RENDER_MAX_INTERVAL_MS: Long = 400L
    private class LiveState(var renderedOnce: Boolean = false, var lastAt: Long = 0L, var lastCostMs: Long = 0L)
    private val liveStates = WeakHashMap<LinearLayout, LiveState>()
    private val parser: Parser by lazy {
        Parser.builder().extensions(listOf(TablesExtension.create(), StrikethroughExtension.create())).build()
    }
    fun parse(text: String, streaming: Boolean): Node {
        val norm = escapeIntrawordStar(text.replace("\r\n", "\n"))
        return try {
            var work = if (streaming) promoteStreamingTable(dropPartialFenceLastLine(norm)) else norm
            var doc = parser.parse(work) as? Document ?: Document()
            if (streaming && isPendingTableLastLine(doc, work)) {
                work = work.trimEnd('\n').substringBeforeLast('\n', "")
                doc = parser.parse(work) as? Document ?: Document()
            }
            if (streaming) convergeTailInline(doc)
            doc
        } catch (_: RuntimeException) { Document().apply { appendChild(Paragraph().apply { appendChild(Text(norm)) }) } } }
    fun bind(context: Context, container: LinearLayout, text: String, streaming: Boolean, onLinkClick: (String) -> Unit) {
        synchronized(liveStates) { liveStates[container]?.let { it.lastAt = 0L; it.renderedOnce = false; it.lastCostMs = 0L } }
        renderInto(context, container, text, streaming, onLinkClick)
    }
    fun bindLive(context: Context, container: LinearLayout, text: String, finalFrame: Boolean, nowMs: Long, onLinkClick: (String) -> Unit): Boolean {
        val st = synchronized(liveStates) { liveStates.getOrPut(container) { LiveState() } }
        val interval = maxOf(LIVE_RENDER_INTERVAL_MS, minOf(LIVE_RENDER_MAX_INTERVAL_MS, st.lastCostMs * 4))
        if (!finalFrame && st.renderedOnce && nowMs - st.lastAt < interval) return false
        val t0 = SystemClock.uptimeMillis()
        renderInto(context, container, text, streaming = !finalFrame, onLinkClick)
        synchronized(liveStates) {
            st.renderedOnce = true; st.lastAt = nowMs
            st.lastCostMs = (SystemClock.uptimeMillis() - t0).coerceAtLeast(0L)
        }
        return true
    }
    fun isSafeLink(url: String): Boolean = url.trim().let { u -> u.isNotEmpty() && Uri.parse(u).scheme?.lowercase(Locale.US) in listOf("http", "https") }
    private fun renderInto(c: Context, container: LinearLayout, text: String, streaming: Boolean, onLink: (String) -> Unit) {
        try {
            val blocks = visibleBlocks(parse(text, streaming))
            val existing = (0 until container.childCount).map { container.getChildAt(it) }
            val claimed = BooleanArray(existing.size)
            val target = ArrayList<View>(blocks.size)
            for (i in blocks.indices) {
                val node = blocks[i]; val key = blockKey(node, streaming)
                val lo = maxOf(0, i - 16); val hi = minOf(existing.size - 1, i + 16)
                var found = -1
                if (i in lo..hi && !claimed[i] && existing[i].tag == key) found = i else for (j in lo..hi) if (!claimed[j] && existing[j].tag == key) { found = j; break }
                if (found >= 0) { claimed[found] = true; target.add(existing[found]) } else target.add(buildBlock(c, node, T.color.ink, onLink).apply { tag = key })
            }
            for (j in existing.indices.reversed()) if (!claimed[j]) container.removeView(existing[j])
            for (i in target.indices) {
                val v = target[i]
                if (container.indexOfChild(v) != i) { container.removeView(v); container.addView(v, i) }
                val lp = v.layoutParams as? LinearLayout.LayoutParams ?: blockLayoutParams(c, blocks[i], i)
                val top = blockTopMargin(c, blocks[i], i)
                if (lp.topMargin != top) { lp.topMargin = top; v.layoutParams = lp }
            }
        } catch (_: RuntimeException) {
            container.removeAllViews()
            container.addView(plainFallback(c, text), LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
    }
    private fun plainFallback(c: Context, text: String) = TextView(c).apply { applyFont(T.font.body, T.color.ink); setLineSpacing(0f, 1.35f); setTextIsSelectable(true); this.text = text.replace("\r\n", "\n") }

    /* ---------------- 流式预览稳定化（只改渲染副本 AST，不改原文） ---------------- */
    private fun dropPartialFenceLastLine(s: String): String {
        val nl = s.lastIndexOf('\n'); val t = (if (nl < 0) s else s.substring(nl + 1)).trim()
        return if (t.length in 1..2 && (t.all { it == '`' } || t.all { it == '~' })) (if (nl < 0) "" else s.substring(0, nl)) else s }
    private val delimCell = Regex("^:?-+:?$")
    private fun isDelimRow(line: String): Boolean {
        val t = line.trim(); if (!t.contains('-') || !t.contains('|')) return false
        return t.removePrefix("|").removeSuffix("|").split('|').all { delimCell.matches(it.trim()) } }
    private fun promoteStreamingTable(s: String): String {
        val lines = s.split('\n'); val out = ArrayList<String>()
        for ((i, line) in lines.withIndex()) {
            if (i > 0 && out.last().isNotBlank() && !out.last().trimStart().startsWith('|') &&
                line.trimStart().startsWith('|') && unescapedPipes(line) >= 2 && i + 1 < lines.size && isDelimRow(lines[i + 1])
            ) out.add("")
            out.add(line)
        }
        return out.joinToString("\n")
    }
    private fun isPendingTableLastLine(doc: Document, work: String): Boolean {
        var last: Node? = doc.lastChild; while (last != null && last !is Block) last = last.previous
        if (last !is Paragraph) return false
        val line = work.trimEnd('\n').substringAfterLast('\n')
        return line.trimStart().startsWith('|') && unescapedPipes(line) >= 2 }
    private fun unescapedPipes(s: String): Int {
        var n = 0; var i = 0; while (i < s.length) { if (s[i] == '\\') { i += 2; continue }; if (s[i] == '|') n++; i++ }; return n }
    private fun isEscaped(s: String, idx: Int): Boolean {
        var bs = 0; var j = idx - 1; while (j >= 0 && s[j] == '\\') { bs++; j-- }; return bs % 2 == 1 }
    private fun escapeIntrawordStar(s: String): String {
        val out = ArrayList<String>(s.length / 40 + 8); var fenceCh = ' '; var fenceLen = 0; var tick = 0
        for (line in s.split('\n')) {
            val t = line.trimStart(' '); val fc = t.firstOrNull() ?: ' '; val run = t.takeWhile { it == fc }.length
            val isFenceLine = line.length - t.length <= 3 && run >= 3 && (fc == '`' || fc == '~')
            if (fenceLen > 0 || isFenceLine || line.startsWith("    ") || line.startsWith("\t")) {
                if (fenceLen > 0) { if (fc == fenceCh && run >= fenceLen && t.drop(run).isBlank()) fenceLen = 0 }
                else if (isFenceLine) { fenceCh = fc; fenceLen = run; tick = 0 }
                out.add(line); continue
            }
            val b = StringBuilder(line.length); var j = 0
            while (j < line.length) {
                val c = line[j]
                if (c == '`') { var r = 0; while (j + r < line.length && line[j + r] == '`') r++; tick = if (tick == r) 0 else if (tick == 0) r else tick; b.append(line, j, j + r); j += r; continue }
                if (tick == 0 && c == '*' && j > 0 && j + 1 < line.length && line[j - 1] in '0'..'9' && line[j + 1] in '0'..'9' && !isEscaped(line, j)) b.append('\\')
                b.append(c); j++
            }
            if (line.isBlank()) tick = 0; out.add(b.toString())
        }
        return out.joinToString("\n") }
    private fun prevVisibleChar(n: Node): Char? {
        var cur: Node? = n
        while (cur != null) {
            var p = cur.previous
            while (p != null) {
                if (p is SoftLineBreak || p is HardLineBreak) return '\n'
                val t = plainText(p); if (t.isNotEmpty()) return t.last(); p = p.previous }
            val par = cur.parent; if (par == null || par is Block) return null; cur = par }
        return null }
    private fun convergeTailInline(root: Node) {
        var last: Text? = null
        fun walk(n: Node) {
            if (n is Text && n.literal.isNotEmpty() && !insideLinkOrCode(n)) last = n
            var ch = n.firstChild; while (ch != null) { walk(ch); ch = ch.next } }
        walk(root)
        var block: Node? = last ?: return
        while (block != null && block !is Paragraph && block !is Heading) block = block.parent
        val texts = ArrayList<Text>()
        fun collect(n: Node) {
            if (n is Text && n.literal.isNotEmpty() && !insideLinkOrCode(n)) texts.add(n)
            var ch = n.firstChild; while (ch != null) { collect(ch); ch = ch.next } }
        block?.let { collect(it) } ?: return
        fun bestIn(s: String, prevStart: Char?): Triple<Int, Int, String>? { var best: Triple<Int, Int, String>? = null
            for (tok in listOf("**", "__", "~~")) {
                var i = s.lastIndexOf(tok)
                while (i >= 0) {
                    if (i + 2 < s.length && !s[i + 2].isWhitespace() && !isEscaped(s, i)) { if ((best?.first ?: -1) < i) best = Triple(i, 2, tok); break }
                    i = s.lastIndexOf(tok, i - 1)
                }
            }
            if (best == null) {
                var i = s.length - 1
                while (i >= 0 && best == null) {
                    if (s[i] == '`' && !isEscaped(s, i) && (i == 0 || s[i - 1] != '`')) {
                        var j = i; while (j < s.length && s[j] == '`') j++
                        if (j < s.length && !s[j].isWhitespace()) best = Triple(i, j - i, "code") }
                    i-- }
            }
            if (best == null) {
                var i = s.length - 1
                while (i >= 0 && best == null) {
                    val ch = s[i]
                    if ((ch == '*' || ch == '_') && i + 1 < s.length && (i == 0 || s[i - 1] != ch) && s[i + 1] != ch &&
                        (if (i == 0) prevStart == null || prevStart.isWhitespace() else s[i - 1].isWhitespace()) && !s[i + 1].isWhitespace() && !isEscaped(s, i)
                    ) best = Triple(i, 1, ch.toString())
                    i--
                }
            }
            return best }
        for (k in texts.size - 1 downTo 0) {
            val s = texts[k].literal; val b = bestIn(s, prevVisibleChar(texts[k])) ?: continue
            val (pos, dlen, kind) = b; val rest = s.substring(pos + dlen); val tn = texts[k]
            val repl: Node = when (kind) { "**", "__" -> StrongEmphasis(); "~~" -> Strikethrough(); "code" -> Code(rest); else -> Emphasis() }
            if (repl !is Code) repl.appendChild(Text(rest)); tn.literal = s.substring(0, pos)
            var nx = tn.next
            while (nx != null) { val after = nx.next; if (repl is Code) { repl.literal += plainText(nx); nx.unlink() } else repl.appendChild(nx); nx = after }
            if (tn.literal.isEmpty()) { tn.insertBefore(repl); tn.unlink() } else tn.insertAfter(repl)
            break
        }
        // 交叉半截 `**...*...**` 被拆出的孤立 `*` 尾巴仅在流式预览并入相邻强调样式，不改源字符串，终帧仍按 CommonMark
        for (tn in texts) {
            val s = tn.literal; val nx = tn.next
            if (s.endsWith('*') && !isEscaped(s, s.lastIndex) && (nx is Emphasis || nx is StrongEmphasis)) {
                val strong = StrongEmphasis(); nx.insertBefore(strong); nx.unlink(); strong.appendChild(nx)
                tn.literal = s.trimEnd('*'); if (tn.literal.isEmpty()) tn.unlink()
            }
        }
    }
    private fun insideLinkOrCode(n: Node): Boolean {
        var p = n.parent; while (p != null) { if (p is Link || p is Code) return true; p = p.parent }; return false
    }

    /* ---------------- 块级视图构建与指纹复用 ---------------- */
    private fun visibleBlocks(n: Node): List<Node> = buildList {
        var ch = n.firstChild; while (ch != null) { if (!(ch is Paragraph && plainText(ch).isBlank())) add(ch); ch = ch.next } }
    private fun blockTopMargin(c: Context, node: Node, index: Int): Int = if (index == 0) 0 else c.dp(if (node is Heading) T.space.m else T.space.s)
    private fun blockLayoutParams(c: Context, node: Node, index: Int): LinearLayout.LayoutParams = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT, if (node is ThematicBreak) c.hairline() else LinearLayout.LayoutParams.WRAP_CONTENT
    ).apply { topMargin = blockTopMargin(c, node, index) }
    private fun blockKey(n: Node, streaming: Boolean): String {
        val extra = when (n) { is Heading -> "h${n.level}"; is OrderedList -> "ol${n.startNumber}"; is FencedCodeBlock -> "f:${n.info.orEmpty()}"; else -> "" }
        return n.javaClass.simpleName + ":" + extra + ":" + plainText(n) + ":s=$streaming" }
    private fun buildBlock(c: Context, n: Node, bodyColor: Int, onLink: (String) -> Unit): View = when (n) {
        is Paragraph -> textBlock(c, n, T.font.body, bodyColor, false, onLink)
        is Heading -> {
            val (tok, col) = when (n.level) {
                1 -> T.font.num to T.color.ink
                2 -> T.font.title to T.color.ink
                3 -> T.font.body to T.color.ink
                else -> T.font.body to T.color.ink2
            }
            textBlock(c, n, tok, col, true, onLink)
        }
        is BulletList -> listBlock(c, n, 1, false, bodyColor, onLink)
        is OrderedList -> listBlock(c, n, n.startNumber, true, bodyColor, onLink)
        is BlockQuote -> quoteBlock(c, n, onLink)
        is FencedCodeBlock -> codeBlock(c, n, true)
        is IndentedCodeBlock -> codeBlock(c, n, false)
        is TableBlock -> tableBlock(c, n, onLink)
        is ThematicBreak -> View(c).apply { setBackgroundColor(c.color(T.color.sep)) }
        else -> plainFallback(c, plainText(n))
    }
    private fun textBlock(c: Context, n: Node, tok: FontToken, colorRes: Int, boldAll: Boolean, onLink: (String) -> Unit): TextView =
        TextView(c).apply {
            applyFont(tok, colorRes)
            setLineSpacing(0f, 1.35f)
            gravity = Gravity.START
            setTextIsSelectable(true)
            applyLinks(styledText(c, n, InlineStyle(bold = boldAll), onLink))
        }
    private fun styledText(c: Context, n: Node, st: InlineStyle, onLink: (String) -> Unit) = SpannableStringBuilder().apply { appendInline(c, this, n, st, onLink) }
    private fun TextView.applyLinks(sb: SpannableStringBuilder) {
        text = sb; if (sb.getSpans(0, sb.length, ClickableSpan::class.java).isNotEmpty()) movementMethod = LinkMovementMethod.getInstance() }
    private fun listBlock(c: Context, n: Node, start: Int, ordered: Boolean, bodyColor: Int, onLink: (String) -> Unit): LinearLayout =
        LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL; var idx = 0
            var item = n.firstChild
            while (item != null) {
                if (item is ListItem) {
                    val row = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.TOP }
                    val marker = TextView(c).apply {
                        applyFont(T.font.body, T.color.ink2); setLineSpacing(0f, 1.35f); gravity = Gravity.START
                        if (ordered) { text = "${start + idx}."; setSingleLine(true) } else text = "•"
                    }
                    val mw = if (ordered) LinearLayout.LayoutParams.WRAP_CONTENT else c.dp(T.space.l)
                    row.addView(marker, LinearLayout.LayoutParams(mw, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                        if (ordered) marker.minWidth = c.dp(T.space.l)
                        rightMargin = c.dp(T.space.xs)
                    })
                    val content = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
                    addChildBlocks(c, content, item, bodyColor, onLink)
                    row.addView(content, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                    addView(row, blockLp(c, LinearLayout.LayoutParams.WRAP_CONTENT, if (idx == 0) 0 else c.dp(T.space.xs)))
                    idx++
                }
                item = item.next
            }
        }
    private fun blockLp(c: Context, h: Int, top: Int) = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, h).apply { topMargin = top }
    private fun addChildBlocks(c: Context, parent: LinearLayout, n: Node, bodyColor: Int, onLink: (String) -> Unit) {
        for ((i, k) in visibleBlocks(n).withIndex()) parent.addView(buildBlock(c, k, bodyColor, onLink), blockLayoutParams(c, k, i))
    }
    private fun quoteBlock(c: Context, n: BlockQuote, onLink: (String) -> Unit): LinearLayout = LinearLayout(c).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.TOP
        addView(View(c).apply { setBackgroundColor(c.color(T.color.line)) }, LinearLayout.LayoutParams(c.dp(T.space.xs), LinearLayout.LayoutParams.MATCH_PARENT))
        val body = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; setPadding(c.dp(T.space.m), 0, 0, 0) }
        addChildBlocks(c, body, n, T.color.ink2, onLink)
        addView(body, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
    }
    private fun codeLiteral(n: Node): String = when (n) { is FencedCodeBlock -> n.literal; is IndentedCodeBlock -> n.literal; else -> "" }
    private fun codeBlock(c: Context, n: Node, showLang: Boolean): LinearLayout = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL
        setBackground(rounded(c.color(T.color.surface2), c.dp(T.radius.card).toFloat()))
        if (showLang && n is FencedCodeBlock) {
            addView(TextView(c).apply {
                applyFont(T.font.micro, T.color.ink3)
                setSingleLine(true)
                text = n.info?.trim()?.substringBefore(' ')?.take(24).orEmpty().ifEmpty { " " }
                setPadding(c.dp(T.space.m), c.dp(T.space.xs), c.dp(T.space.m), 0)
            })
        }
        val scroll = HorizontalScrollView(c).apply { isHorizontalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER }
        val tv = TextView(c).apply {
            applyFont(T.font.body, T.color.ink); setTextIsSelectable(true); setLineSpacing(0f, 1.3f)
            text = codeLiteral(n).removeSuffix("\n"); setPadding(c.dp(T.space.m), c.dp(T.space.xs), c.dp(T.space.m), c.dp(T.space.s))
        }
        scroll.addView(tv, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        addView(scroll, blockLp(c, LinearLayout.LayoutParams.WRAP_CONTENT, 0))
    }
    private fun tableRows(n: TableBlock): List<org.commonmark.ext.gfm.tables.TableRow> {
        val out = ArrayList<org.commonmark.ext.gfm.tables.TableRow>()
        fun collect(parent: Node) { var ch = parent.firstChild; while (ch != null) { if (ch is org.commonmark.ext.gfm.tables.TableRow) out.add(ch) else if (ch is TableHead || ch is TableBody) collect(ch); ch = ch.next } }
        collect(n); return out
    }
    private fun tableCells(row: Node): List<TableCell> = buildList { var ch = row.firstChild; while (ch != null) { if (ch is TableCell) add(ch); ch = ch.next } }
    private fun tableBlock(c: Context, n: TableBlock, onLink: (String) -> Unit): FrameLayout {
        val table = TableLayout(c).apply { isStretchAllColumns = true; isShrinkAllColumns = false; setBackgroundColor(c.color(T.color.sep)) }
        val hair = c.hairline()
        val maxW = (c.resources.displayMetrics.widthPixels * 0.6f).toInt()
        for (row in tableRows(n)) {
            val tr = android.widget.TableRow(c)
            for (cell in tableCells(row)) {
                val align = when (cell.alignment) { TableCell.Alignment.CENTER -> Gravity.CENTER; TableCell.Alignment.RIGHT -> Gravity.END; else -> Gravity.START }
                val sb = styledText(c, cell, InlineStyle(bold = cell.isHeader), onLink)
                val tv = TextView(c).apply {
                    applyFont(T.font.body, T.color.ink); setBackgroundColor(c.color(if (cell.isHeader) T.color.surface2 else T.color.surface))
                    gravity = align; this.maxWidth = maxW; minWidth = c.dp(T.space.xxl * 2); setTextIsSelectable(true)
                    setPadding(c.dp(T.space.s), c.dp(T.space.xs), c.dp(T.space.s), c.dp(T.space.xs))
                    applyLinks(sb)
                }
                tr.addView(tv, android.widget.TableRow.LayoutParams(android.widget.TableRow.LayoutParams.WRAP_CONTENT,
                    android.widget.TableRow.LayoutParams.WRAP_CONTENT).apply { rightMargin = hair; bottomMargin = hair })
            }
            table.addView(tr)
        }
        val hsv = HorizontalScrollView(c).apply { isFillViewport = true; isHorizontalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER }
        hsv.addView(table, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        return FrameLayout(c).apply {
            setBackgroundColor(c.color(T.color.surface2)); setPadding(hair, hair, hair, hair)
            addView(hsv, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        }
    }

    /* ---------------- 行内样式与纯文本 ---------------- */
    private data class InlineStyle(val bold: Boolean = false, val italic: Boolean = false, val strike: Boolean = false)
    private class SafeLinkSpan(private val url: String, private val fg: Int, private val onClick: (String) -> Unit) : ClickableSpan() {
        override fun onClick(widget: View) = onClick(url)
        override fun updateDrawState(ds: TextPaint) { ds.color = fg; ds.isUnderlineText = true }
    }
    private fun appendInline(c: Context, sb: SpannableStringBuilder, n: Node, st: InlineStyle, onLink: (String) -> Unit) {
        var ch = n.firstChild
        while (ch != null) {
            when (ch) {
                is Text -> appendLeaf(c, sb, ch.literal, st, false)
                is StrongEmphasis -> appendInline(c, sb, ch, st.copy(bold = true), onLink)
                is Emphasis -> appendInline(c, sb, ch, st.copy(italic = true), onLink)
                is Strikethrough -> appendInline(c, sb, ch, st.copy(strike = true), onLink)
                is Code -> appendLeaf(c, sb, ch.literal, st, true)
                is HtmlInline -> appendLeaf(c, sb, ch.literal, st, false)
                is SoftLineBreak, is HardLineBreak -> sb.append('\n')
                is Link -> {
                    val s0 = sb.length
                    appendInline(c, sb, ch, st, onLink)
                    if (sb.length > s0) {
                        val url = ch.destination.orEmpty()
                        val safe = isSafeLink(url)
                        val fg = c.color(if (safe) T.color.accent else T.color.ink2)
                        val f = Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
                        sb.setSpan(ForegroundColorSpan(fg), s0, sb.length, f)
                        sb.setSpan(UnderlineSpan(), s0, sb.length, f)
                        if (safe) sb.setSpan(SafeLinkSpan(url, fg, onLink), s0, sb.length, f)
                    }
                }
                is Image -> { val alt = plainText(ch); if (alt.isNotEmpty()) appendLeaf(c, sb, alt, st, false) }
                is Block -> appendLeaf(c, sb, plainText(ch), st, false)
                else -> appendInline(c, sb, ch, st, onLink)
            }
            ch = ch.next
        }
    }
    private fun appendLeaf(c: Context, sb: SpannableStringBuilder, s: String, st: InlineStyle, code: Boolean) {
        if (s.isEmpty()) return; val s0 = sb.length
        sb.append(s)
        val flags = Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
        if (code) {
            sb.setSpan(TypefaceSpan(T.font.family), s0, sb.length, flags)
            sb.setSpan(BackgroundColorSpan(c.color(T.color.surface2)), s0, sb.length, flags)
            sb.setSpan(ForegroundColorSpan(c.color(T.color.ink)), s0, sb.length, flags)
        }
        val mask = (if (st.bold) Typeface.BOLD else 0) or (if (st.italic) Typeface.ITALIC else 0)
        if (mask != 0) sb.setSpan(StyleSpan(mask), s0, sb.length, flags)
        if (st.strike) sb.setSpan(StrikethroughSpan(), s0, sb.length, flags)
    }
    private fun plainText(n: Node): String = when (n) {
        is Text -> n.literal
        is Code -> n.literal
        is FencedCodeBlock, is IndentedCodeBlock -> codeLiteral(n)
        is HtmlBlock -> n.literal
        is HtmlInline -> n.literal
        is SoftLineBreak, is HardLineBreak -> "\n"
        else -> buildString { var ch = n.firstChild; while (ch != null) { append(plainText(ch)); ch = ch.next } } }
    fun renderCollapsedText(text: String): CharSequence = try {
        visibleBlocks(parse(text, streaming = false)).map { collapsedBlock(it) }.filter { it.isNotEmpty() }.joinToString("\n")
    } catch (_: RuntimeException) { text.replace("\r\n", "\n") }
    private fun collapsedBlock(n: Node): String = when (n) {
        is Paragraph, is Heading -> plainText(n)
        is FencedCodeBlock, is IndentedCodeBlock -> codeLiteral(n).removeSuffix("\n")
        is ThematicBreak -> ""
        is BlockQuote -> visibleBlocks(n).map { collapsedBlock(it) }.filter { it.isNotEmpty() }.joinToString("\n")
        is BulletList, is OrderedList -> {
            val out = ArrayList<String>()
            val start = (n as? OrderedList)?.startNumber ?: 1
            var idx = 0
            var item = n.firstChild
            while (item != null) {
                if (item is ListItem) {
                    val marker = if (n is OrderedList) "${start + idx}. " else "• "
                    val body = visibleBlocks(item).map { collapsedBlock(it) }.filter { it.isNotEmpty() }.joinToString("\n")
                    out.add(marker + body)
                    idx++
                }
                item = item.next
            }
            out.joinToString("\n")
        }
        is TableBlock -> tableRows(n).joinToString("\n") { r -> tableCells(r).joinToString("  ") { plainText(it) } }
        else -> plainText(n)
    }
}