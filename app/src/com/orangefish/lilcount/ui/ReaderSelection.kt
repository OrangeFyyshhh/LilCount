package com.orangefish.lilcount.ui

import android.graphics.Paint

data class SelLine(val rowIndex: Int, val text: String, val srcOff: Int, val top: Int,
                   val height: Int, val left: Float, val isParagraphEnd: Boolean)
data class SelRange(val startRow: Int, val startChar: Int, val endRow: Int, val endChar: Int) {
    fun isEmpty(): Boolean = startRow == endRow && startChar == endChar
}
data class SelRect(val left: Float, val top: Float, val right: Float, val bottom: Float)

object ReaderSelection {
    const val MAX_QUOTE_CHARS: Int = 1200
    const val CJK_WORD_RADIUS: Int = 8

    private fun isCjk(cp: Int): Boolean = cp in 0x3000..0x303F || cp in 0x3400..0x4DBF ||
        cp in 0x4E00..0x9FFF || cp in 0xF900..0xFAFF || cp in 0xFF00..0xFFEF
    private fun isWord(cp: Int): Boolean = Character.isLetterOrDigit(cp) || cp == '_'.code
    private fun noSplit(t: String, idx: Int): Int =
        if (idx > 0 && idx < t.length && Character.isHighSurrogate(t[idx - 1]) && Character.isLowSurrogate(t[idx])) idx - 1 else idx

    fun hitTest(lines: List<SelLine>, x: Float, y: Float, paint: Paint, offsetY: Float = 0f): Pair<Int, Int>? {
        if (lines.isEmpty()) return null
        val vy = y - offsetY
        var li = lines.indexOfFirst { vy < it.top + it.height }
        if (li < 0) li = lines.lastIndex
        val line = lines[li]; val t = line.text
        var idx = when {
            x <= line.left -> 0
            x >= line.left + paint.measureText(t) -> t.length
            else -> {
                val w = FloatArray(t.length); paint.getTextWidths(t, w)
                var acc = 0f; var found = t.length
                for (i in t.indices) {
                    val cw = if (w[i] > 0f) w[i] else paint.measureText(t, i, i + 1)
                    if (x - line.left < acc + cw / 2f) { found = i; break }
                    acc += cw
                }
                found
            }
        }
        idx = noSplit(t, idx.coerceIn(0, t.length))
        return Pair(line.rowIndex, idx)
    }

    fun initialRange(lines: List<SelLine>, row: Int, charIdx: Int): SelRange {
        if (lines.isEmpty()) return SelRange(0, 0, 0, 0)
        if (row !in lines.indices) return SelRange(row, charIdx, row, charIdx)
        val t = lines[row].text
        if (t.isEmpty()) return SelRange(row, 0, row, 0)
        var c = charIdx.coerceIn(0, t.length - 1)
        c = noSplit(t, c)
        val cp = t.codePointAt(c); val cc = Character.charCount(cp)
        if (isCjk(cp)) {
            var s = c; var n = 0
            while (n < CJK_WORD_RADIUS && s > 0) {
                val p = t.offsetByCodePoints(s, -1)
                if (!isCjk(t.codePointAt(p))) break
                s = p; n++
            }
            var e = c + cc; n = 0
            while (n < CJK_WORD_RADIUS && e < t.length) {
                val cp2 = t.codePointAt(e)
                if (!isCjk(cp2)) break
                e += Character.charCount(cp2); n++
            }
            return SelRange(row, s, row, e)
        }
        if (isWord(cp)) {
            var s = c
            while (s > 0) { val p = t.offsetByCodePoints(s, -1); if (!isWord(t.codePointAt(p))) break; s = p }
            var e = c + cc
            while (e < t.length) { val cp2 = t.codePointAt(e); if (!isWord(cp2)) break; e += Character.charCount(cp2) }
            return SelRange(row, s, row, e)
        }
        return SelRange(row, c, row, c + cc)
    }

    fun adjust(range: SelRange, anchorRow: Int, anchorChar: Int, focusRow: Int, focusChar: Int): SelRange {
        val a = anchorChar.coerceAtLeast(0); val f = focusChar.coerceAtLeast(0)
        return if (focusRow < anchorRow || (focusRow == anchorRow && f < a)) SelRange(focusRow, f, anchorRow, a)
            else SelRange(anchorRow, a, focusRow, f)
    }

    fun highlightRects(lines: List<SelLine>, range: SelRange, paint: Paint, offsetY: Float = 0f): List<SelRect> {
        if (lines.isEmpty() || range.startRow > range.endRow) return emptyList()
        val lo = maxOf(0, range.startRow); val hi = minOf(lines.lastIndex, range.endRow)
        if (lo > hi) return emptyList()
        val out = ArrayList<SelRect>()
        for (row in lo..hi) {
            val line = lines[row]; val len = line.text.length
            val s = (if (row == range.startRow) range.startChar else 0).coerceIn(0, len)
            var e = (if (row == range.endRow) range.endChar else len).coerceIn(0, len)
            e = noSplit(line.text, e)
            if (e <= s) continue
            val l = line.left + paint.measureText(line.text, 0, s)
            val r = line.left + paint.measureText(line.text, 0, e)
            if (r - l < 0.5f) continue
            out.add(SelRect(l, line.top.toFloat() + offsetY, r, (line.top + line.height).toFloat() + offsetY))
        }
        return out
    }

    fun extractText(lines: List<SelLine>, range: SelRange, maxCodePoints: Int = MAX_QUOTE_CHARS): String {
        if (lines.isEmpty() || range.startRow > range.endRow) return ""
        val lo = maxOf(0, range.startRow); val hi = minOf(lines.lastIndex, range.endRow)
        val sb = StringBuilder(); var prevEnd = true
        for (row in lo..hi) {
            val line = lines[row]; val len = line.text.length
            val s = (if (row == range.startRow) range.startChar else 0).coerceIn(0, len)
            var e = (if (row == range.endRow) range.endChar else len).coerceIn(0, len)
            e = noSplit(line.text, e)
            if (sb.isNotEmpty()) sb.append(if (prevEnd) "\n" else "")
            if (e > s) sb.append(line.text, s, e)
            prevEnd = line.isParagraphEnd
        }
        val t = sb.toString().trim(); val max = maxCodePoints.coerceAtLeast(0)
        return if (t.codePointCount(0, t.length) > max) t.substring(0, t.offsetByCodePoints(0, max)) else t
    }

    fun isVisible(lines: List<SelLine>, range: SelRange, viewTop: Float, viewBottom: Float, offsetY: Float = 0f): Boolean {
        if (range.isEmpty() || range.startRow !in lines.indices || range.endRow !in lines.indices) return false
        val first = lines[range.startRow]; val last = lines[range.endRow]
        return first.top + offsetY + first.height > viewTop && last.top + offsetY < viewBottom
    }
}
