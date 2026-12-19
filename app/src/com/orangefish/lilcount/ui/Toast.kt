package com.orangefish.lilcount.ui

import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView

/** nav §3.6 Toast：ink 底 + bg 字、pill、tab 栏上方；in 140 → hold 1600 → out 140；同文案 3s 合并。 */
object Toast {
    private const val HOLD_MS = 1600L
    private const val MERGE_MS = 3000L
    private val main = Handler(Looper.getMainLooper())
    private var current: TextView? = null
    private var lastText = ""
    private var lastAt = 0L
    private var holdRunnable: Runnable? = null
    private var outRunnable: Runnable? = null

    @JvmOverloads
    fun show(container: ViewGroup, message: String, bottomOffset: Int = 0) {
        val msg = message.trim()
        if (msg.isEmpty()) return
        val now = android.os.SystemClock.uptimeMillis()
        if (msg == lastText && now - lastAt < MERGE_MS) return
        lastText = msg
        lastAt = now
        clearCurrent()
        val ctx = container.context
        val tv = TextView(ctx).apply {
            text = msg
            applyFont(T.font.caption, T.color.bg)
            gravity = Gravity.CENTER
            maxLines = 2
            setBackground(rounded(ctx.color(T.color.ink), ctx.dp(T.radius.pill).toFloat()))
            val ph = ctx.dp(T.space.l)
            val pv = ctx.dp(T.space.s)
            setPadding(ph, pv, ph, pv)
            alpha = 0f
        }
        val lp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            bottomMargin = ctx.dp(T.space.l) + container.insetBottom() + bottomOffset
            leftMargin = ctx.dp(T.space.l)
            rightMargin = ctx.dp(T.space.l)
        }
        container.addView(tv, lp)
        current = tv
        val inDur = ctx.motionDuration(T.motion.fast)
        val fromY = ctx.dp(T.space.s).toFloat()
        tv.translationY = fromY
        tv.animate().alpha(1f).translationY(0f).setDuration(inDur).setInterpolator(ctx.spring()).start()
        val hold = Runnable {
            val out = Runnable {
                val v = current
                if (v === tv) current = null
                if (v != null && v.parent === container) {
                    val outDur = ctx.motionDuration(T.motion.fast)
                    v.animate().alpha(0f).translationY(fromY)
                        .setDuration(outDur).setInterpolator(ctx.spring())
                        .withEndAction { (v.parent as? ViewGroup)?.removeView(v) }.start()
                }
            }
            outRunnable = out
            main.postDelayed(out, ctx.motionDuration(T.motion.fast))
        }
        holdRunnable = hold
        main.postDelayed(hold, inDur + HOLD_MS)
    }

    private fun clearCurrent() {
        holdRunnable?.let { main.removeCallbacks(it) }
        outRunnable?.let { main.removeCallbacks(it) }
        holdRunnable = null
        outRunnable = null
        val v = current
        current = null
        if (v != null) {
            v.animate().cancel()
            (v.parent as? ViewGroup)?.removeView(v)
        }
    }
}
