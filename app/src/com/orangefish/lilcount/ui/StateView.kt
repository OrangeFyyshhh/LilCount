package com.orangefish.lilcount.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.orangefish.lilcount.R

/** nav §3.6 空态 / 异常态 / 加载态：三态同高，loading 延迟 400ms 出现。 */
class StateView(context: Context) : LinearLayout(context) {
    private val main = Handler(Looper.getMainLooper())
    private var loadingPending = false
    private var anim: ValueAnimator? = null
    private val loadingDelay = Runnable {
        if (loadingPending) renderLoading()
    }

    var colorOf: (Int) -> Int = { context.color(it) }

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL or Gravity.CENTER_VERTICAL
        minimumHeight = context.dp(T.space.xxl * 7)
        setPadding(context.dp(T.space.l), context.dp(T.space.l), context.dp(T.space.l), context.dp(T.space.l))
    }

    private fun reset() {
        loadingPending = false
        main.removeCallbacks(loadingDelay)
        anim?.cancel()
        anim = null
        removeAllViews()
    }

    fun showEmpty(title: String, desc: String, actionText: String? = null, onAction: (() -> Unit)? = null) {
        reset()
        contentDescription = "$title，$desc"
        addGraphic(R.drawable.ic_state_empty, T.color.ink3)
        addText(title, T.font.body, T.color.ink)
        addText(desc, T.font.caption, T.color.ink3)
        if (actionText != null && onAction != null) {
            val btn = TextView(context).apply {
                text = actionText
                applyFont(T.font.body, null)
                setTextColor(colorOf(T.color.onAccent))
                gravity = Gravity.CENTER
                contentDescription = actionText
                setBackground(rounded(colorOf(T.color.accent), context.dp(T.radius.pill).toFloat()))
                val ph = context.dp(T.space.xl)
                val pv = context.dp(T.space.m)
                setPadding(ph, pv, ph, pv)
                isClickable = true
                setOnClickListener { onAction() }
            }
            val lp = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = context.dp(T.space.l)
            }
            addView(btn, lp)
        }
    }

    fun showError(reason: String, onRetry: () -> Unit) {
        reset()
        contentDescription = "打不开，$reason，重试"
        addGraphic(R.drawable.ic_state_error, T.color.danger)
        addText("打不开", T.font.body, T.color.ink)
        addText(reason, T.font.caption, T.color.ink3)
        val btn = TextView(context).apply {
            text = "重试"
            applyFont(T.font.body, null)
            setTextColor(colorOf(T.color.onAccent))
            gravity = Gravity.CENTER
            contentDescription = "重试"
            setBackground(rounded(colorOf(T.color.accent), context.dp(T.radius.pill).toFloat()))
            val ph = context.dp(T.space.xl)
            val pv = context.dp(T.space.m)
            setPadding(ph, pv, ph, pv)
            isClickable = true
            setOnClickListener { onRetry() }
        }
        val lp = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = context.dp(T.space.l)
        }
        addView(btn, lp)
    }

    fun showLoading() {
        reset()
        loadingPending = true
        contentDescription = "正在加载"
        main.postDelayed(loadingDelay, LOADING_DELAY_MS)
    }

    private fun addGraphic(drawableRes: Int, colorRes: Int) {
        val box = FrameLayout(context)
        val img = ImageView(context).apply {
            setImageResource(drawableRes)
            setColorFilter(PorterDuffColorFilter(colorOf(colorRes), PorterDuff.Mode.SRC_IN))
            contentDescription = null
        }
        box.addView(img, FrameLayout.LayoutParams(context.dp(T.size.icon * 2), context.dp(T.size.icon * 2), Gravity.CENTER))
        addView(box, LayoutParams(LayoutParams.MATCH_PARENT, context.dp(T.space.xxl * 3)))
    }

    private fun addText(text: String, font: FontToken, colorRes: Int) {
        val tv = TextView(context).apply {
            this.text = text
            applyFont(font, null)
            setTextColor(colorOf(colorRes))
            gravity = Gravity.CENTER
            setLineSpacing(0f, 1.5f)
            maxLines = 3
            contentDescription = text
        }
        val lp = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = context.dp(T.space.s)
            leftMargin = context.dp(T.space.l)
            rightMargin = context.dp(T.space.l)
        }
        addView(tv, lp)
    }

    private fun renderLoading() {
        loadingPending = false
        removeAllViews()
        val box = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER
        }
        val widths = floatArrayOf(1f, 0.72f, 0.55f)
        val h = context.dp(T.space.m)
        for (ratio in widths) {
            val row = View(context).apply {
                setBackground(rounded(colorOf(T.color.surface2), h / 2f))
            }
            val lp = LayoutParams(0, h)
            val rowWrap = FrameLayout(context)
            lp.width = (context.resources.displayMetrics.widthPixels * 0.52f * ratio).toInt()
            val rowLp = FrameLayout.LayoutParams(lp.width, h, Gravity.CENTER)
            if (ratio == 0.72f) rowLp.topMargin = context.dp(T.space.s)
            if (ratio == 0.55f) rowLp.topMargin = context.dp(T.space.s)
            rowWrap.addView(row, rowLp)
            box.addView(rowWrap, LayoutParams(LayoutParams.MATCH_PARENT, h + context.dp(T.space.s)))
        }
        addView(box, LayoutParams(LayoutParams.MATCH_PARENT, context.dp(T.space.xxl * 3)))
        if (!context.reducedMotion()) {
            anim = ValueAnimator.ofFloat(1f, 0.45f).apply {
                duration = T.motion.thinking
                repeatCount = ValueAnimator.INFINITE
                repeatMode = ValueAnimator.REVERSE
                addUpdateListener { box.alpha = it.animatedValue as Float }
                start()
            }
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        loadingPending = false
        main.removeCallbacks(loadingDelay)
        anim?.cancel()
        anim = null
    }

    companion object {
        /** nav §3.6：loading 延迟 400ms 出现（行为阈值，非视觉 token）。 */
        const val LOADING_DELAY_MS = 400L
    }
}
