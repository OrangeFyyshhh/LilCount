package com.orangefish.lilcount.ui
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.max
import kotlin.math.min
/**
 * nav §3.2 / core §2.8 每轮仪表条：单行文本 + 上下文占用细条。
 * 状态：idle（无 lastMeter 不渲染）/ streaming / done / degraded。
 */
class RoundMeter(context: Context) : LinearLayout(context) {
    private val left = TextView(context)
    private val right = TextView(context)
    private val bar = MeterBarView(context)
    init {
        orientation = VERTICAL
        setPadding(0, context.dp(T.space.xs), 0, context.dp(T.space.xs))
        minimumHeight = context.dp(T.space.xl)
        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        left.applyFont(T.font.micro, T.color.ink3, numeric = true)
        right.applyFont(T.font.micro, T.color.ink3, numeric = true)
        right.gravity = Gravity.END
        row.addView(left, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        row.addView(right, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(bar, LayoutParams(LayoutParams.MATCH_PARENT, context.dp(T.size.meter)).apply {
            topMargin = context.dp(T.space.xs)
        })
        visibility = GONE
    }
    fun render(
        meter: MeterState?,
        streaming: Boolean,
        degraded: Boolean,
        elapsedMs: Long = 0L,
        receivedChars: Int = 0,
        keyInvalid: Boolean = false
    ) {
        if (meter == null && !streaming && !degraded) {
            visibility = GONE
            return
        }
        visibility = VISIBLE
        val ctx = meter?.ctx ?: 0
        val win = meter?.ctxWindow ?: 128_000
        val inTok = meter?.inTok ?: 0
        val outTok = meter?.outTok ?: 0
        val ms = if (streaming) max(elapsedMs, meter?.ms ?: 0L) else meter?.ms ?: 0L
        val tools = meter?.tools ?: emptyList()
        left.text = "ctx " + kilo(ctx) + "/" + kilo(win)
        val secs = String.format(java.util.Locale.US, "%.1f", ms / 1000.0)
        right.text = buildString {
            if (streaming) {
                append("已收 ").append(receivedChars).append(" 字")
                if (ms > 0) append(" · ").append(secs).append("s")
            } else if (degraded) {
                append("未生成")
            } else {
                append("in ").append(kilo(inTok)).append(" out ").append(kilo(outTok))
                append(" · ").append(secs).append("s")
                if (tools.isNotEmpty()) append(" · tools ").append(tools.size)
                if (meter?.compacted == true) append(" · 已压缩")
            }
        }
        val warn = !streaming && !degraded && win > 0 && ctx.toFloat() / win >= T.pct.meterDanger
        val mid = !streaming && !degraded && win > 0 && ctx.toFloat() / win >= T.pct.meterWarn
        left.setTextColor(context.color(if (keyInvalid || degraded) T.color.ink3 else T.color.ink3))
        right.setTextColor(
            context.color(
                when {
                    degraded -> T.color.ink3
                    warn -> T.color.danger
                    mid -> T.color.warn
                    else -> T.color.ink3
                }
            )
        )
        bar.set(ctx, win, degraded)
        contentDescription = left.text.toString() + " " + right.text
        if (!streaming && !degraded && meter != null) {
            isClickable = true
            foreground = null
        } else {
            isClickable = false
        }
    }
    fun showIdle() {
        visibility = GONE
    }
    private fun kilo(n: Int): String {
        if (n < 1000) return n.toString()
        val v = n / 1000.0
        return if (v == Math.floor(v)) v.toInt().toString() + "k"
        else String.format(java.util.Locale.US, "%.1fk", v)
    }
    private class MeterBarView(context: Context) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var pct = 0f
        private var grey = false
        private val rect = RectF()
        fun set(ctx: Int, window: Int, degraded: Boolean) {
            pct = if (window <= 0) 0f else min(1f, max(0f, ctx.toFloat() / window))
            grey = degraded
            invalidate()
        }
        override fun onDraw(canvas: Canvas) {
            val h = height.toFloat()
            val r = h / 2f
            rect.set(0f, 0f, width.toFloat(), h)
            paint.color = context.color(T.color.surface3)
            canvas.drawRoundRect(rect, r, r, paint)
            if (pct <= 0f) return
            val color = when {
                grey -> T.color.ink3
                pct >= T.pct.meterDanger -> T.color.danger
                pct >= T.pct.meterWarn -> T.color.warn
                else -> T.color.accent
            }
            rect.set(0f, 0f, width * pct, h)
            paint.color = context.color(color)
            canvas.drawRoundRect(rect, r, r, paint)
        }
    }
}
