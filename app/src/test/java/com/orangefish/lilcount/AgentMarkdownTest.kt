package com.orangefish.lilcount
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Looper
import android.text.Spanned
import android.text.style.*
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import com.orangefish.lilcount.agent.AgentSink
import com.orangefish.lilcount.agent.AgentWiring
import com.orangefish.lilcount.ui.*
import org.commonmark.ext.gfm.tables.TableBlock
import org.commonmark.node.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AgentMarkdownTest {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()
    private val fullSample = """# 一级标题
## 二级标题
### 三级标题
正文含 **加粗**、*斜体*、~~删除线~~、`行内代码` 与 [官网](https://example.com/docs) 链接，以及不合规 [脚本](javascript:alert(1))。
1. 第一项
   - 嵌套子项甲
   - 嵌套子项乙
2. 第二项
   1. 嵌套有序一
> 引用一句话
> **引用重点**
```kotlin
val sum = a + b // 代码原样
```
| 名称 | 数值 |
| :--- | ---: |
| 收入 \| 其他 | **12.5** |
| 支出 | `3.2` |
---"""
    private val noopSink = object : AgentSink {
        override fun delta(json: String) {}; override fun done(json: String) {}
        override fun confirm(json: String) {}; override fun degraded(json: String) {}
    }
    private fun all(v: View): List<View> = buildList {
        fun walk(x: View) { add(x); if (x is ViewGroup) for (i in 0 until x.childCount) walk(x.getChildAt(i)) }; walk(v) }
    private fun visibleText(v: View): String = all(v).filterIsInstance<TextView>().joinToString("") { it.text.toString() }
    private fun tvs(v: View) = all(v).filterIsInstance<TextView>()
    private val lnk: (String) -> Unit = {}
    private fun mustTv(v: View, s: String, exact: Boolean = true): TextView = tvs(v).firstOrNull { if (exact) it.text.toString() == s else it.text.contains(s) }
        ?: throw AssertionError("未找到文本[$s]，全部 TextView=" + tvs(v).map { it.text.toString() })
    private fun <T> spanAt(tv: TextView, textPart: String, cls: Class<T>): List<T> {
        val sp = tv.text as? Spanned ?: return emptyList(); val s = tv.text.toString().indexOf(textPart)
        if (s < 0) return emptyList()
        return sp.getSpans(s, s + textPart.length, cls).toList() }
    private fun screenWith(text: String, streaming: Boolean, mutate: (AgentUiState) -> Unit = {}): Pair<AgentScreen, View> {
        ctx.getSharedPreferences("agent", Context.MODE_PRIVATE).edit().clear().commit()
        BackDispatcher.reset()
        val st = AgentUiState()
        st.beginSend("问题", "r1")
        st.onDelta("""{"runId":"r1","kind":"text","text":${JSONObject.quote(text)}}""")
        st.flushPendingToLive()
        if (!streaming) st.onDone("""{"runId":"r1","ok":true,"stop":"done","usage":{"in":1,"out":1,"ctx":1},"tools":[],"pending":0}""")
        mutate(st)
        AgentScreen::class.java.getDeclaredField("retained").apply { isAccessible = true }.set(null, st)
        val screen = AgentScreen(ctx, AgentWiring(ctx, null, noopSink)); shadowOf(Looper.getMainLooper()).idle()
        val list = all(screen).filterIsInstance<ListView>().first()
        return screen to list.adapter.getView(0, null, list)
    }

    /* A6 三条基线红测（实现前已在未改生产代码基线上失败） */
    @Test fun redHeadingRenderedAsDocumentBlock() {
        val (_, row) = screenWith("# 标题", false)
        val body = row.findViewWithTag<View>("agent_live_body") ?: row
        val texts = tvs(body).map { it.text.toString() }
        assertFalse("标题不应保留原始 # 符号，实际文本: $texts", texts.any { it.contains("# 标题") })
        val titleTv = tvs(body).firstOrNull { it.text.contains("标题") }
        assertNotNull(titleTv); assertEquals(T.font.num.sizeSp, titleTv!!.textSize / titleTv.resources.displayMetrics.scaledDensity, 0.5f)
    }
    @Test fun redTableRenderedAsTableLayoutWithoutPipeLines() {
        val (_, row) = screenWith("| A | B |\n| - | - |\n| 1 | 2 |", false)
        val body = row.findViewWithTag<View>("agent_live_body") ?: row
        val pipeTvs = tvs(body).filter { it.text.contains("|") }.map { it.text.toString() }
        assertTrue("应出现 TableLayout 或不含 | 的 TextView，实际含 | 文本: $pipeTvs", all(body).any { it is TableLayout } || pipeTvs.isEmpty())
    }
    @Test fun redStreamingBoldRenderedWithoutAsterisks() {
        val (_, row) = screenWith("**加粗**", true)
        val body = row.findViewWithTag<View>("agent_live_body")
        assertTrue("流式正文区域存在", body is LinearLayout); assertFalse("流式正文不应含 ** 定界符，实际: ${visibleText(body!!)}", visibleText(body).contains("**"))
        assertTrue(tvs(body).any { spanAt(it, "加粗", StyleSpan::class.java).isNotEmpty() })
    }

    /* A1：FULL_SAMPLE 全语法渲染 */
    @Test fun fullSampleRendersDocumentHierarchyWithoutDelimiters() {
        val root = AgentMarkdown.parse(fullSample, streaming = false) as Document
        val top = mutableListOf<Node>(); var n = root.firstChild; while (n != null) { top.add(n); n = n.next }
        assertEquals(listOf(Heading::class, Heading::class, Heading::class, Paragraph::class, OrderedList::class,
            BlockQuote::class, org.commonmark.node.FencedCodeBlock::class, TableBlock::class, ThematicBreak::class).map { it.simpleName },
            top.map { it.javaClass.simpleName })
        assertEquals(1, (top[0] as Heading).level); assertEquals(2, (top[1] as Heading).level); assertEquals(3, (top[2] as Heading).level)
        val ol = top[4] as OrderedList; assertEquals(1, ol.startNumber)
        val items = mutableListOf<ListItem>(); var it = ol.firstChild; while (it != null) { if (it is ListItem) items.add(it); it = it.next }
        assertEquals(2, items.size)
        fun childOfType(p: Node, cls: Class<*>): Node? { var c = p.firstChild; while (c != null) { if (cls.isInstance(c)) return c; c = c.next }; return null }
        fun countCh(p: Node?, cls: Class<*>): Int { var c = p?.firstChild; var n = 0; while (c != null) { if (cls.isInstance(c)) n++; c = c.next }; return n }
        assertEquals("第1项内嵌套 BulletList 应为 2 项", 2, countCh(childOfType(items[0], BulletList::class.java), ListItem::class.java))
        assertEquals("第2项内嵌套 OrderedList 应为 1 项", 1, countCh(childOfType(items[1], OrderedList::class.java), ListItem::class.java))
        val box = LinearLayout(ctx); AgentMarkdown.bind(ctx, box, fullSample, false) {}; assertEquals(9, box.childCount)
        val nonTableTexts = mutableListOf<TextView>()
        fun collectNoTable(v: View) { if (v is TableLayout) return; if (v is TextView) nonTableTexts.add(v); if (v is ViewGroup) for (i in 0 until v.childCount) collectNoTable(v.getChildAt(i)) }
        collectNoTable(box)
        val allStr = nonTableTexts.joinToString("\n") { it.text.toString() }
        for (bad in listOf("**", "~~", "# ", "##", "```", "---", "> ", "|")) assertFalse("不应含 $bad", allStr.contains(bad))
        val h1 = mustTv(box, "一级标题"); val h2 = mustTv(box, "二级标题"); val h3 = mustTv(box, "三级标题")
        val density = ctx.resources.displayMetrics.scaledDensity
        assertEquals(T.font.num.sizeSp, h1.textSize / density, 0.5f); assertEquals(T.font.title.sizeSp, h2.textSize / density, 0.5f)
        assertEquals(T.font.body.sizeSp, h3.textSize / density, 0.5f); assertTrue(spanAt(h3, "三级标题", StyleSpan::class.java).isNotEmpty())
        assertTrue(tvs(box).any { it.text.toString() == "•" }); assertTrue(tvs(box).any { it.text.toString() == "2." })
        // 嵌套列表位于父 ListItem 的 content 子列内（HORIZONTAL row 的第 2 个子 View）
        val nestedBulletTv = mustTv(box, "嵌套子项甲")
        var p = nestedBulletTv.parent
        var inItemContent = false
        while (p != null) {
            if (p is LinearLayout && p.orientation == LinearLayout.HORIZONTAL && p.getChildAt(0) is TextView && (p.getChildAt(0) as TextView).text == "1.") {
                assertTrue((nestedBulletTv in descendants(p.getChildAt(1)))) ; inItemContent = true; break
            }
            p = p.parent
        }
        assertTrue(inItemContent); val tl = all(box).filterIsInstance<TableLayout>().first()
        val rows = (0 until tl.childCount).map { tl.getChildAt(it) as android.widget.TableRow }
        assertEquals(3, rows.size); rows.forEach { r -> assertEquals(2, r.childCount) }
        val headerCells = (0 until 2).map { rows[0].getChildAt(it) as TextView }
        headerCells.forEach { assertTrue(spanAt(it, it.text.toString(), StyleSpan::class.java).isNotEmpty()) }
        assertEquals(Gravity.LEFT, (rows[1].getChildAt(0) as TextView).gravity and Gravity.HORIZONTAL_GRAVITY_MASK)
        assertEquals(Gravity.RIGHT, (rows[1].getChildAt(1) as TextView).gravity and Gravity.HORIZONTAL_GRAVITY_MASK)
        val boldCell = rows[1].getChildAt(1) as TextView; assertEquals("12.5", boldCell.text.toString())
        assertTrue(spanAt(boldCell, "12.5", StyleSpan::class.java).isNotEmpty())
        assertTrue(spanAt(rows[2].getChildAt(1) as TextView, "3.2", TypefaceSpan::class.java).isNotEmpty())
        assertFalse(tvs(tl).any { it.text.contains("---") }); assertTrue(tvs(tl).any { it.text.toString() == "收入 | 其他" })
        val codeTv = mustTv(box, "val sum = a + b // 代码原样")
        assertEquals("kotlin", ((codeTv.parent as View).parent as ViewGroup).let { (it as LinearLayout).getChildAt(0) as TextView }.text.toString())
        val codeBox = (codeTv.parent as View).parent as LinearLayout
        assertTrue(codeBox.background is GradientDrawable); assertEquals(ctx.color(T.color.surface2), (codeBox.background as GradientDrawable).color?.defaultColor)
        assertLinkSpans(box); assertNoCopy(box)
    }
    private fun descendants(v: View): List<View> = all(v)
    private fun assertLinkSpans(box: View) {
        val linkTv = mustTv(box, "官网", false); assertEquals(1, spanAt(linkTv, "官网", ClickableSpan::class.java).size)
        assertFalse(linkTv.text.contains("https://"))
        val badTv = mustTv(box, "脚本", false)
        assertTrue(spanAt(badTv, "脚本", ClickableSpan::class.java).isEmpty()); assertTrue(spanAt(badTv, "脚本", UnderlineSpan::class.java).isNotEmpty())
    }
    private fun assertNoCopy(box: View) {
        tvs(box).forEach { assertNotEquals("复制", it.text.toString()); assertFalse(it.contentDescription?.contains("复制") == true) }
    }

    /* A2：流式与终帧一致、未闭合按字面量、不吞字、数字两侧单 * 还原、节流与块复用 */
    private fun linksIn(n: Node): List<Link> = buildList {
        fun walk(x: Node) { if (x is Link) add(x); var ch = x.firstChild; while (ch != null) { walk(ch); ch = ch.next } }
        walk(n)
    }
    private fun tvTexts(box: View) = tvs(box).map { it.text.toString() }
    private fun sameStreamAndFinal(box: LinearLayout, src: String): Pair<List<String>, String> {
        AgentMarkdown.bind(ctx, box, src, true, lnk); val texts = tvTexts(box); val visible = visibleText(box); val count = box.childCount
        AgentMarkdown.bind(ctx, box, src, false, lnk)
        assertEquals("流式与终帧逐块一致 <$src>", tvTexts(box), texts); assertEquals("流式与终帧块数一致 <$src>", box.childCount, count)
        return texts to visible
    }
    @Test fun closedSyntaxRendersImmediatelyInStreaming() {
        val box = LinearLayout(ctx)
        for (st in listOf(true, false)) {
            AgentMarkdown.bind(ctx, box, "**加粗**", st, lnk); assertEquals("加粗", visibleText(box)); assertTrue(spanAt(tvs(box).first(), "加粗", StyleSpan::class.java).any { it.style and Typeface.BOLD != 0 })
            AgentMarkdown.bind(ctx, box, "# 标题", st, lnk); val h = mustTv(box, "标题"); assertEquals(T.font.num.sizeSp, h.textSize / h.resources.displayMetrics.scaledDensity, 0.5f); assertFalse(visibleText(box).contains("#"))
            AgentMarkdown.bind(ctx, box, "| A | B |\n| --- | --- |\n| 1 | 2 |", st, lnk); assertTrue(all(box).any { it is TableLayout }); assertFalse(visibleText(box).contains("|"))
        }
        AgentMarkdown.bind(ctx, box, "---", true, lnk); assertEquals("", visibleText(box)); assertEquals(1, box.childCount); assertFalse(box.getChildAt(0) is TextView)
        AgentMarkdown.bind(ctx, box, "3 * 4", true, lnk); assertEquals("3 * 4", visibleText(box))
        AgentMarkdown.bind(ctx, box, "```kotlin\nval a = 1", true, lnk); assertTrue(visibleText(box).contains("val a = 1")); assertTrue(visibleText(box).contains("kotlin")); assertFalse(visibleText(box).contains("```"))
    }
    @Test fun unclosedSyntaxLiteralAndIdenticalAcrossStreamingAndFinal() {
        val box = LinearLayout(ctx)
        for (src in listOf("**加", "__加", "~~未闭合", "`abc", "前文 *", "末尾 **未闭合", "前文\n``", "看 [文字](https://exa")) assertEquals("未闭合按字面量 <$src>", src, sameStreamAndFinal(box, src).second)
        AgentMarkdown.bind(ctx, box, "**加", true, lnk); assertFalse("未闭合 ** 不应带粗体 span", tvs(box).any { spanAt(it, "加", StyleSpan::class.java).any { s -> s.style and Typeface.BOLD != 0 } })
        AgentMarkdown.bind(ctx, box, "`abc", true, lnk); assertFalse("未闭合反引号不应带等宽 span", spanAt(tvs(box).first(), "abc", TypefaceSpan::class.java).isNotEmpty())
        AgentMarkdown.bind(ctx, box, "看 [文字](https://exa", true, lnk); assertTrue(tvs(box).none { spanAt(it, "文字", ClickableSpan::class.java).isNotEmpty() })
        for (src in listOf("前文 **加\n继续输入", "前文 **加\n\n继续输入", "前文 **加\n\n`code`", "前文 **加\n\n---", "前文 **加\n\n```kotlin\nval a = 1\n```", "**加\n\n1. 第一条")) assertTrue("未闭合 ** 字面量保留 <$src>", sameStreamAndFinal(box, src).second.contains("**"))
        for (st in listOf(true, false)) for (prefix in listOf("前文\n", "前文\n\n")) {
            AgentMarkdown.bind(ctx, box, prefix + "| A | B |", st, lnk); assertTrue(visibleText(box).contains("| A | B |")); assertFalse(all(box).any { it is TableLayout })
        }
        sameStreamAndFinal(box, "前文\n| A | B |\n| --- | --- |\n| 1 | 2") // 无空行纯 CommonMark 按段落处理，流式终帧一致
        for (st in listOf(true, false)) {
            AgentMarkdown.bind(ctx, box, "前文\n\n| A | B |\n| --- | --- |\n| 1 | 2", st, lnk)
            assertTrue(all(box).any { it is TableLayout }); assertFalse(visibleText(box).contains("|")); for (s in listOf("A", "B", "1", "2")) assertTrue("表格含 $s", visibleText(box).contains(s))
        }
        assertTrue(AgentMarkdown.bindLive(ctx, box, "**加", false, 5000L, lnk)); assertEquals("**加", visibleText(box)); assertTrue(AgentMarkdown.bindLive(ctx, box, "**加", true, 5000L, lnk)); assertEquals("**加", visibleText(box))
        val state = AgentUiState(); state.beginSend("q", "r1"); state.onDelta("{\"runId\":\"r1\",\"kind\":\"text\",\"text\":\"**加\"}"); state.flushPendingToLive()
        assertEquals("原文不被渲染器改写", "**加", state.messages.last { it.role == AgentRole.ASSISTANT }.text)
    }
    @Test fun escapedDelimitersNotSwallowed() {
        val box = LinearLayout(ctx)
        for (st in listOf(true, false)) for ((src, exp) in listOf("\\*斜体" to "*斜体", "\\`abc" to "`abc", "\\*5*3*4" to "*5*3*4")) {
            AgentMarkdown.bind(ctx, box, src, st, lnk); assertEquals("已转义定界符不被吞 <$src>", exp, visibleText(box))
            assertFalse("不应有斜体 span <$src>", tvs(box).any { spanAt(it, exp, StyleSpan::class.java).any { s -> s.style and Typeface.ITALIC != 0 } })
            assertFalse("不应有等宽 span <$src>", src.contains('`') && tvs(box).any { spanAt(it, exp, TypefaceSpan::class.java).isNotEmpty() })
        }
    }
    @Test fun digitFlankedStarLiteralAndIntrawordItalic() {
        val box = LinearLayout(ctx)
        for (st in listOf(true, false)) {
            AgentMarkdown.bind(ctx, box, "5*3*4", st, lnk); assertEquals("数字两侧单 * 保持字面量", "5*3*4", visibleText(box)); assertFalse(spanAt(tvs(box).first(), "3", StyleSpan::class.java).any { it.style and Typeface.ITALIC != 0 })
            for ((src, word) in listOf("这是*重点*内容" to "重点", "word*em*word" to "em", "a*3*b" to "3", "５*3*４" to "3")) {
                AgentMarkdown.bind(ctx, box, src, st, lnk); assertEquals(src.replace("*", ""), visibleText(box)); assertTrue("$word 应为斜体", spanAt(tvs(box).first(), word, StyleSpan::class.java).any { it.style and Typeface.ITALIC != 0 })
            }
        }
    }
    @Test fun codeAndAutolinkNeverContainBackslash() {
        val box = LinearLayout(ctx); val problems = mutableListOf<String>()
        for (st in listOf(true, false)) {
            val cases = mapOf(
                "```kotlin\n5*3*4\n```" to "5*3*4", "~~~\n5*3*4\n~~~" to "5*3*4", "    5*3*4" to "5*3*4",
                "> ~~~\n> 5*3*4\n> ~~~" to "5*3*4", "> ```\n> 5*3*4\n> ```" to "5*3*4", ">     5*3*4" to "5*3*4",
                "- 项\n  ~~~\n  5*3*4\n  ~~~" to "5*3*4", "- 项\n\n      5*3*4" to "5*3*4", "`5*3*4`" to "5*3*4",
                "```kotlin\na*b*c\n```" to "a*b*c", "`a*b*c`" to "a*b*c", "<div>\n5*3*4\n</div>" to "5*3*4")
            for ((src, exp) in cases) { AgentMarkdown.bind(ctx, box, src, st, lnk); if (!visibleText(box).contains(exp) || visibleText(box).contains('\\')) problems.add("代码/HTML 含反斜杠或丢字 st=$st <$src> 实际: ${visibleText(box).replace("\n", "\\n")}") }
            AgentMarkdown.bind(ctx, box, "<https://example.com/5*3*4>", st, lnk)
            if (visibleText(box).contains('\\')) problems.add("自动链接可见文本含反斜杠 st=$st 实际: ${visibleText(box)}")
            val links = linksIn(AgentMarkdown.parse("<https://example.com/5*3*4>", st))
            if (links.size != 1 || links[0].destination != "https://example.com/5*3*4" || links[0].destination.contains('\\')) problems.add("Link.destination 被写入反斜杠 st=$st 实际: ${links.map { it.destination }}")
        }
        assertTrue(problems.joinToString("\n"), problems.isEmpty())
    }
    @Test fun inlineCodeColorAndStyleCoexist() {
        val box = LinearLayout(ctx); val l = lnk
        AgentMarkdown.bind(ctx, box, "**bold `code` bold**", false, l)
        val tv = mustTv(box, "code", false)
        assertTrue(spanAt(tv, "code", TypefaceSpan::class.java).isNotEmpty()); assertTrue(spanAt(tv, "code", BackgroundColorSpan::class.java).isNotEmpty())
        assertTrue("粗体内的行内代码应叠加粗体 StyleSpan", spanAt(tv, "code", StyleSpan::class.java).any { it.style and Typeface.BOLD != 0 })
        AgentMarkdown.bind(ctx, box, "*it `code` it*", false, l)
        assertTrue(spanAt(mustTv(box, "code", false), "code", StyleSpan::class.java).any { it.style and Typeface.ITALIC != 0 })
        AgentMarkdown.bind(ctx, box, "~~`code`~~", false, l); assertTrue(spanAt(mustTv(box, "code"), "code", StrikethroughSpan::class.java).isNotEmpty())
        AgentMarkdown.bind(ctx, box, "> `code`", false, l); val qt = mustTv(box, "code")
        assertEquals("引用块正文本身为 ink2，需靠 span 覆盖行内代码字色", ctx.color(T.color.ink2), qt.currentTextColor)
        val fgs = spanAt(qt, "code", ForegroundColorSpan::class.java)
        assertTrue("引用块内行内代码必须有字色 span", fgs.isNotEmpty()); assertTrue(fgs.all { it.foregroundColor == ctx.color(T.color.ink) })
    }
    @Test fun dividerMarginsTablePartialAndPositionFreeReuse() {
        val box = LinearLayout(ctx); val l = lnk; val d0 = ctx.dp(T.space.s)
        fun lp(i: Int) = box.getChildAt(i).layoutParams as LinearLayout.LayoutParams
        AgentMarkdown.bind(ctx, box, "段落一\n\n---\n\n段落二", false, l); assertEquals("分割线上方实际间距应为 8dp", d0, lp(0).bottomMargin + lp(1).topMargin)
        assertEquals("分割线下方实际间距应为 8dp 而非叠加的 16dp", d0, lp(1).bottomMargin + lp(2).topMargin)
        AgentMarkdown.bind(ctx, box, "---\n\n段落", false, l); assertEquals(0, lp(0).topMargin)
        AgentMarkdown.bind(ctx, box, "---", false, l); val div = box.getChildAt(0)
        assertFalse("View.tag 指纹不应混入位置 margin: ${div.tag}", div.tag.toString().contains("tm"))
        AgentMarkdown.bind(ctx, box, "---", false, l); assertSame(div, box.getChildAt(0))
        AgentMarkdown.bind(ctx, box, "前文\n\n---", false, l)
        assertSame("分割线 0→1 跨下标移动必须复用原 View", div, box.getChildAt(1))
        assertEquals("分割线移至 index 1 后 topMargin 应为 d0", d0, lp(1).topMargin)
        AgentMarkdown.bind(ctx, box, "---", false, l)
        assertSame("分割线 1→0 跨下标移动必须复用原 View", div, box.getChildAt(0))
        assertEquals("分割线移回 index 0 后 topMargin 应为 0", 0, lp(0).topMargin)
        AgentMarkdown.bind(ctx, box, "| A | B |\n| --- | --- |\n| 1 |", false, l)
        val tl = all(box).filterIsInstance<TableLayout>().first(); val dataRow = tl.getChildAt(1) as android.widget.TableRow
        assertEquals("少列末行应由 CommonMark 补齐空单元格", 2, dataRow.childCount)
        assertEquals("1", (dataRow.getChildAt(0) as TextView).text.toString()); assertEquals("", (dataRow.getChildAt(1) as TextView).text.toString())
        AgentMarkdown.bind(ctx, box, "| A | B |", false, l); assertEquals("无分隔行普通竖线文本终帧应保留字面量", "| A | B |", visibleText(box)); assertFalse(all(box).any { it is TableLayout })
    }
    @Test fun bindLiveThrottleAdaptiveAndBlockReuse() {
        val box = LinearLayout(ctx); val l = lnk
        assertTrue(AgentMarkdown.bindLive(ctx, box, "第一段", false, 1000L, l)); assertFalse(AgentMarkdown.bindLive(ctx, box, "第一段更新", false, 1030L, l))
        assertEquals("第一段", visibleText(box)); assertTrue(AgentMarkdown.bindLive(ctx, box, "第一段更新", false, 1100L, l))
        assertEquals("第一段更新", visibleText(box)); assertTrue(AgentMarkdown.bindLive(ctx, box, "终帧", true, 1010L, l))
        AgentMarkdown.bind(ctx, box, "首块固定\n\n尾块 v1", true, l); val first = box.getChildAt(0)
        AgentMarkdown.bind(ctx, box, "首块固定\n\n尾块 v2", true, l); assertSame(first, box.getChildAt(0)); assertTrue(visibleText(box).contains("尾块 v2"))
    }
    @Test fun emptyAndEscapedPipeAndInlineComboRender() {
        val box = LinearLayout(ctx)
        AgentMarkdown.bind(ctx, box, "", false) {}; assertEquals(0, box.childCount)
        AgentMarkdown.bind(ctx, box, "  \n ", false) {}; assertEquals(0, box.childCount)
        AgentMarkdown.bind(ctx, box, "***粗斜*** ~~删~~", false) {}
        val tv = tvs(box).first(); assertEquals("粗斜删", tv.text.toString().replace(" ", ""))
        val sp = tv.text as Spanned; assertTrue(sp.getSpans(0, tv.text.length, StyleSpan::class.java).any { it.style and Typeface.BOLD != 0 && it.style and Typeface.ITALIC != 0 })
        assertTrue(sp.getSpans(0, tv.text.length, StrikethroughSpan::class.java).isNotEmpty())
    }

    /* A4：折叠、状态行、ThoughtLine 与防注入 */
    @Test fun collapseExpandAndStatusRowsAndToolIsolation() {
        val longText = (1..13).joinToString("\n") { "第 $it 行 **粗 $it**" }
        val (screen, row0) = screenWith(longText, false); var row = row0; var body = row.findViewWithTag<LinearLayout>("agent_body_collapsed"); assertNotNull(body)
        assertEquals(1, body!!.childCount); val preview = body.getChildAt(0) as TextView
        assertEquals(T.size.msgCollapsedMax, preview.maxLines); assertEquals(android.text.TextUtils.TruncateAt.END, preview.ellipsize); assertFalse(preview.text.contains("**"))
        var btn = tvs(row).first { it.text.startsWith("展开全文（约 ") }; assertEquals("展开全文（约 ${longText.length} 字）", btn.text.toString())
        btn.performClick(); shadowOf(Looper.getMainLooper()).idle(); row = adapterRow(screen); body = row.findViewWithTag<LinearLayout>("agent_live_body")
        assertNotNull(body); assertTrue(body!!.childCount >= 1)
        btn = tvs(row).first { it.text == "收起" }; btn.performClick(); shadowOf(Looper.getMainLooper()).idle()
        assertNotNull(adapterRow(screen).findViewWithTag<LinearLayout>("agent_body_collapsed"))
        val (_, r2) = screenWith("字".repeat(6100), false); assertTrue(tvs(r2).any { it.text == "展开全文（约 6.1k 字）" })
        val (_, rStop) = screenWith("答", false, mutate = { st -> st.messages.last { it.role == AgentRole.ASSISTANT }.stopped = true })
        assertTrue(tvs(rStop).any { it.text == "已停止" }); assertTrue(tvs(rStop).any { it.text == "继续" && it.contentDescription == "继续生成" })
        for (flag in listOf("unfinished", "unsaved")) {
            val (_, r) = screenWith("答", false, mutate = { st -> val m = st.messages.last { it.role == AgentRole.ASSISTANT }; if (flag == "unfinished") m.unfinished = true else m.unsaved = true })
            assertTrue(tvs(r).any { it.text == (if (flag == "unfinished") "未完成" else "未保存 · 重试") })
        }
        // 工具结果不进正文
        val st = AgentUiState(); st.beginSend("问", "r1")
        st.onDelta("""{"runId":"r1","kind":"tool","tool":"sql","text":${JSONObject.quote("**工具秘密**")}}""")
        st.onDelta("""{"runId":"r1","kind":"text","text":"正常回答"}""")
        st.onDone("""{"runId":"r1","ok":true,"stop":"done","usage":{"in":1,"out":1,"ctx":1},"tools":[],"pending":0}""")
        AgentScreen::class.java.getDeclaredField("retained").apply { isAccessible = true }.set(null, st); BackDispatcher.reset()
        val screen2 = AgentScreen(ctx, AgentWiring(ctx, null, noopSink)); val list2 = all(screen2).filterIsInstance<ListView>().first()
        val row2 = list2.adapter.getView(0, null, list2); assertTrue(all(row2).any { it is ThoughtLineView })
        val body2 = row2.findViewWithTag<LinearLayout>("agent_live_body")!!
        assertEquals("正常回答", visibleText(body2)); assertFalse(visibleText(body2).contains("工具秘密"))
        assertFalse("AssistantBody 不应出现来自 TOOL_RESULT 的粗体 span", tvs(body2).any { spanAt(it, "正常回答", StyleSpan::class.java).isNotEmpty() })
    }
    private fun adapterRow(screen: View): View = all(screen).filterIsInstance<ListView>().first().let { it.adapter.getView(0, null, it) }

    /* A5：双主题对比度与灰阶 */
    private fun lum(c: Int): Double {
        fun ch(v: Int): Double { val s = v / 255.0; return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4) }
        return 0.2126 * ch(Color.red(c)) + 0.7152 * ch(Color.green(c)) + 0.0722 * ch(Color.blue(c)) }
    private fun ratio(a: Int, b: Int): Double = (max(lum(a), lum(b)) + 0.05) / (min(lum(a), lum(b)) + 0.05)
    private fun checkThemeContrast() {
        val box = LinearLayout(ctx)
        AgentMarkdown.bind(ctx, box, fullSample, false) {}
        val bgDefault = ctx.color(T.color.bg)
        for (tv in tvs(box)) {
            val fg = tv.currentTextColor
            assertTrue("文字非灰阶 #$fg", Color.red(fg) == Color.green(fg) && Color.green(fg) == Color.blue(fg))
            var bg = bgDefault; var p: View? = tv
            while (p != null) { val d = p.background; if (d is ColorDrawable) { bg = d.color; break }; if (d is GradientDrawable) { bg = ctx.color(T.color.surface2); break }; p = p.parent as? View }
            assertTrue("对比度不足 fg=$fg bg=$bg text=${tv.text}", ratio(fg, bg) >= 4.5)
            (tv.text as? Spanned)?.let { sp ->
                for (bs in sp.getSpans(0, tv.text.length, BackgroundColorSpan::class.java)) {
                    val fgs = sp.getSpans(sp.getSpanStart(bs), sp.getSpanEnd(bs), ForegroundColorSpan::class.java).firstOrNull()?.foregroundColor ?: fg
                    assertTrue("行内代码对比度不足", ratio(fgs, bs.backgroundColor) >= 4.5); assertTrue(Color.red(fgs) == Color.green(fgs))
                }
                for (fs in sp.getSpans(0, tv.text.length, ForegroundColorSpan::class.java)) assertTrue("链接色/代码字色非灰阶或对比不足", Color.red(fs.foregroundColor) == Color.green(fs.foregroundColor) && ratio(fs.foregroundColor, bsBg(fs, sp, bg)) >= 4.5)
            }
        }
    }
    private fun bsBg(fs: ForegroundColorSpan, sp: Spanned, fallback: Int): Int = sp.getSpans(sp.getSpanStart(fs), sp.getSpanEnd(fs), BackgroundColorSpan::class.java).firstOrNull()?.backgroundColor ?: fallback
    @Test fun inkThemeContrast() = checkThemeContrast()
    // values-night 对应既有纸白主题映射（values/ 为墨黑）
    @Test @Config(sdk = [34], qualifiers = "night") fun paperThemeContrast() = checkThemeContrast()

    /* 链接 scheme 白名单、确认弹层按钮与返回流程、畸形与注入 */
    @Test fun linkWhitelistAndConfirmSheetFlow() {
        assertTrue(AgentMarkdown.isSafeLink("https://example.com/a"))
        assertTrue(AgentMarkdown.isSafeLink(" HTTP://Example.com "))
        for (bad in listOf("javascript:alert(1)", "file:///sdcard/a", "content://x", "intent://x", "tel:10086", "/rel", "", "  ")) assertFalse(bad, AgentMarkdown.isSafeLink(bad))
        val activity = org.robolectric.Robolectric.buildActivity(android.app.Activity::class.java).create().get(); val st = AgentUiState(); st.beginSend("问", "r1")
        st.onDelta("""{"runId":"r1","kind":"text","text":"看 [官网](https://example.com/docs) 与 [脚本](javascript:alert(1))"}""")
        st.onDone("""{"runId":"r1","ok":true,"stop":"done","usage":{"in":1,"out":1,"ctx":1},"tools":[],"pending":0}""")
        AgentScreen::class.java.getDeclaredField("retained").apply { isAccessible = true }.set(null, st)
        val screen3 = AgentScreen(activity, AgentWiring(activity, null, noopSink)); shadowOf(Looper.getMainLooper()).idle()
        val body3 = adapterRow(screen3).findViewWithTag<LinearLayout>("agent_live_body")!!
        val linkTv = tvs(body3).first { it.text.contains("官网") }
        val span = spanAt(linkTv, "官网", ClickableSpan::class.java).filterIsInstance<ClickableSpan>().first()
        val idle: () -> Unit = { shadowOf(Looper.getMainLooper()).idle() }
        fun setF(name: String, v: Any?) = screen3::class.java.getDeclaredField(name).apply { isAccessible = true }.set(screen3, v)
        fun getF(name: String): Any? = screen3::class.java.getDeclaredField(name).apply { isAccessible = true }.get(screen3)
        val regBack = AgentScreen::class.java.getDeclaredMethod("registerBack").apply { isAccessible = true }
        span.onClick(linkTv); idle()
        assertTrue(all(screen3).any { it.contentDescription == "打开外部链接" }); assertTrue(tvs(screen3).any { it.text == "example.com" })
        assertTrue(tvs(screen3).any { it.text.toString() == "https://example.com/docs" })
        regBack.invoke(screen3); assertTrue(BackDispatcher.dispatch()); idle()
        val ls = getF("linkSheet") as? BottomSheet; assertTrue(ls == null || !ls.isOpen)
        // 再打开并取消，再打开并确认走 ACTION_VIEW
        span.onClick(linkTv); idle(); tvs(screen3).first { it.text.toString() == "取消" }.performClick(); idle()
        span.onClick(linkTv); idle(); tvs(screen3).first { it.text.toString() == "打开链接" }.performClick(); idle()
        val started: Intent? = shadowOf(activity).nextStartedActivity ?: shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity
        assertNotNull(started); assertEquals(Intent.ACTION_VIEW, started!!.action); assertEquals(Uri.parse("https://example.com/docs"), started.data)
        // 弹层返回键优先级：activeConfirm -> historySheet -> meterSheet -> linkSheet
        regBack.invoke(screen3)
        span.onClick(linkTv); idle()
        val ms = BottomSheet(screen3, "这一轮", LinearLayout(activity)) {}.apply { show() }; setF("meterSheet", ms)
        assertTrue(BackDispatcher.dispatch()); assertFalse(ms.isOpen); assertTrue("有 meterSheet 时不应先关 linkSheet", (getF("linkSheet") as BottomSheet).isOpen)
        val hs = BottomSheet(screen3, "历史", LinearLayout(activity)) {}.apply { show() }; setF("historySheet", hs)
        assertTrue(BackDispatcher.dispatch()); assertFalse(hs.isOpen); assertTrue("有 historySheet 时不应先关 linkSheet", (getF("linkSheet") as BottomSheet).isOpen)
        var resolvedBy: String? = null
        val cc = ConfirmCard(screen3, { _, b -> resolvedBy = b }, {})
        cc.show(ConfirmCardData("c1", "tool", "确认", "", "", "", emptyList()), 0); setF("activeConfirm", cc)
        assertTrue(BackDispatcher.dispatch()); assertEquals("cancel", resolvedBy)
        assertTrue("有 activeConfirm 时不应先关 linkSheet", (getF("linkSheet") as BottomSheet).isOpen)
        setF("activeConfirm", null); cc.dismiss(); val openLs = getF("linkSheet") as BottomSheet; assertTrue(openLs.isOpen)
        screen3::class.java.getDeclaredMethod("onDetachedFromWindow").apply { isAccessible = true }.invoke(screen3)
        assertNull(getF("linkSheet")); assertFalse(openLs.isOpen)
        assertFalse("detach 后弹层 View 应立即移除", all(screen3).any { it.contentDescription == "打开外部链接" })
    }
    @Test fun malformedHtmlImageAndLongInputNeverThrowOrLoseText() {
        val box = LinearLayout(ctx)
        for (s in listOf("未闭合 [链接", "**", "<script>alert(1)</script>", "![alt图](https://x/y.png)", "![ ](u)", "\r\n# 标题\r\n文本", "a".repeat(100_000))) {
            assertNotNull(AgentMarkdown.parse(s, false)); assertNotNull(AgentMarkdown.parse(s, true)); AgentMarkdown.bind(ctx, box, s, false) {}
        }
        AgentMarkdown.bind(ctx, box, "<b>html</b>", false) {}; assertTrue(visibleText(box).contains("<b>html</b>") || visibleText(box).contains("html"))
        AgentMarkdown.bind(ctx, box, "![替代文字](https://x/y.png)", false) {}
        assertEquals("替代文字", visibleText(box)); assertFalse(all(box).any { it is android.widget.ImageView })
        val collapsed = AgentMarkdown.renderCollapsedText(fullSample).toString()
        assertFalse(collapsed.contains("**")); assertFalse(collapsed.contains("~~")); assertFalse(collapsed.contains("---")); assertFalse(collapsed.contains("```"))
        assertTrue(collapsed.lines().none { it.trimStart().startsWith("|") })
        assertTrue(collapsed.contains("• ") && collapsed.contains("1. "))
    }
}