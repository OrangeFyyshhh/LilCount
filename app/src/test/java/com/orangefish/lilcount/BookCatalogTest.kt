package com.orangefish.lilcount

import com.orangefish.lilcount.agent.AgentPrefs
import com.orangefish.lilcount.agent.BookCatalog
import com.orangefish.lilcount.agent.ContextBuilder
import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class BookCatalogTest : S2ServicesTestBase() {
    private val bookA = "b0000000a"; private val bookB = "b0000000b"; private val bookC = "b0000000c"
    private fun addBook(id: String, title: String, chapters: Int = 1) {
        val dir = File(File(appCtx.filesDir, "books"), id); dir.mkdirs()
        val arr = JSONArray(); for (i in 1..chapters) arr.put(JSONObject().put("href", "c$i").put("chars", 10))
        File(dir, "book.json").writeText(JSONObject().put("title", title).put("chapters", arr).toString())
    }
    private fun oneSnippet(id: String, chapter: Int, ord: Int, text: String) = rawDb().use { db ->
        db.execSQL("INSERT INTO book_chunk (book_id, chapter, ord, text) VALUES (?,?,?,?)", arrayOf<Any?>(id, chapter, ord, text))
    }
    @Test fun listReadsValidBooksAndBookRefsDelegates() {
        addBook(bookA, "三体", 2); addBook(bookB, "三体", 1); addBook(bookC, "黑暗 森林", 3); addBook("badid", "无效", 1)
        File(File(appCtx.filesDir, "books"), "b0000000d").mkdirs()
        val list = BookCatalog.list(appCtx)
        assertEquals(setOf(bookA, bookB, bookC), list.map { it.id }.toSet())
        assertEquals("三体", list.first { it.id == bookA }.title); assertEquals(2, list.first { it.id == bookA }.chapters)
        assertEquals(list, AgentPrefs(appCtx, ds).bookRefs())
    }
    @Test fun mentionsLongestDuplicateMissAndStrip() {
        val books = listOf(BookCatalog.Ref(bookA, "三体"), BookCatalog.Ref(bookB, "三体"), BookCatalog.Ref(bookC, "黑暗 森林"))
        val text = "@三体 与 @黑暗 森林 还有 @不存在 和 @三体"
        assertEquals(listOf(bookA, bookB, bookC), BookCatalog.mentions(text, books).map { it.id })
        assertTrue(BookCatalog.mentions("@未知 文本", books).isEmpty())
        assertEquals("与 还有 @不存在 和", BookCatalog.stripMentions(text, books))
        assertEquals("原样 @未知", BookCatalog.stripMentions("原样 @未知", books))
        val nested = listOf(BookCatalog.Ref(bookA, "三体"), BookCatalog.Ref(bookB, "三体 全集"))
        assertEquals(listOf(bookB), BookCatalog.mentions("@三体 全集", nested).map { it.id })
    }
    @Test fun filterContainsTitleOrIdAndCapsTwenty() {
        val many = (1..25).map { BookCatalog.Ref("b%08x".format(it), "Book $it") }
        assertEquals(20, BookCatalog.filter("", many).size); assertEquals(listOf(20), BookCatalog.filter("book 20", many).map { many.indexOf(it) + 1 })
        val mixed = listOf(BookCatalog.Ref(bookA, "Alpha"), BookCatalog.Ref(bookB, "beta"))
        assertEquals(listOf(bookA), BookCatalog.filter("ALP", mixed).map { it.id }); assertEquals(listOf(bookB), BookCatalog.filter("b0000000b", mixed).map { it.id })
        assertEquals(listOf(bookA, bookB), BookCatalog.filter("", mixed).map { it.id })
    }
    @Test fun snippetsLimitBookKeywordSortCapAndWindow() {
        addBook(bookA, "书甲", 4); addBook(bookB, "书乙", 2)
        val long = "开头".repeat(30) + "复利" + "结尾".repeat(120)
        oneSnippet(bookA, 1, 0, "复利 是时间的函数"); oneSnippet(bookA, 1, 2, "没有关键词"); oneSnippet(bookA, 2, 1, "基金 与 复利")
        oneSnippet(bookA, 3, 0, long); oneSnippet(bookA, 3, 1, "复利 第四条"); oneSnippet(bookB, 1, 0, "复利 只在另一本")
        val ap = AgentPrefs(appCtx, ds)
        val hits = ap.citationSnippets(listOf(bookA), "复利", 10)
        assertEquals(4, hits.size); assertTrue(hits.all { it.bookId == bookA && it.title == "书甲" && it.snippet.contains("复利") && it.snippet.length <= 160 })
        assertEquals(listOf(1, 2, 3, 3), hits.map { it.chapter }); assertEquals(1, ap.citationSnippets(listOf(bookA), "复利", 1).size)
        val multi = ap.citationSnippets(listOf(bookA), "复利 基金", 4)
        assertEquals(4, multi.size); assertEquals(multi.size, multi.map { it.chapter to it.snippet }.distinct().size)
        assertTrue(multi.any { it.chapter == 2 && it.snippet.contains("基金") })
        assertTrue(ap.citationSnippets(listOf(bookB), "复利", 4).all { it.bookId == bookB && it.title == "书乙" })
        assertTrue(ap.citationSnippets(listOf(bookA), "   ", 4).isEmpty()); assertTrue(ap.citationSnippets(listOf(bookA), "不存在词", 4).isEmpty())
        assertTrue(ap.citationSnippets(listOf("invalid"), "复利", 4).isEmpty())
    }
    @Test fun citationBlockFormat() {
        val refs = listOf(BookCatalog.Ref(bookA, "书甲", 4)); val hits = listOf(BookCatalog.Citation(bookA, "书甲", 2, "基金 与 复利"))
        val block = ContextBuilder(svc).citationBlock(refs, hits)
        assertTrue(block.contains("## 引用书籍")); assertTrue(block.contains("《书甲》"))
        assertTrue(block.contains("- 《书甲》第 2 章：基金 与 复利")); assertTrue(block.contains("回答优先引用这些书并注明章节"))
        assertEquals("", ContextBuilder(svc).citationBlock(emptyList(), emptyList()))
    }
}
