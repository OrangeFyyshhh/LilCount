package com.orangefish.lilcount.ui

import android.annotation.SuppressLint
import android.content.Context
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** 自行隔离手势的嵌套滚动区：弹层拖拽不把它算作「内容可向上回滚」。 */
internal interface SheetIsolatedScroll

/** nav §3.5 底部弹层：遮罩 scrim、surface + 仅上圆角 sheet、grabber、内容可滚；下滑 >30% 高或速度 > fling 关闭。 */
class BottomSheet(
    private val host: FrameLayout,
    titleText: String,
    contentView: View,
    colorOf: (Int) -> Int = { host.context.color(it) },
    private val onClosed: () -> Unit
) {
    private val ctx: Context = host.context
    private val backdrop = View(ctx)
    private val panel = SheetPanel(ctx)
    private val titleView = TextView(ctx)
    private val contentHolder = FrameLayout(ctx)
    private val grabber = View(ctx)
    private var closedFired = false

    var colorOf: (Int) -> Int = colorOf
        set(value) {
            field = value
            applyColors()
        }
    private var closing = false
    private var shown = false

    var isOpen: Boolean = false
        private set
    val isClosing: Boolean get() = closing

    init {
        backdrop.alpha = 0f
        backdrop.contentDescription = "关闭弹层"
        backdrop.setOnClickListener { dismiss() }

        val scroll = ScrollView(ctx).apply {
            isFillViewport = false
            overScrollMode = View.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = false
        }
        val column = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ctx.dp(T.space.l), 0, ctx.dp(T.space.l), ctx.dp(T.space.l))
        }
        column.addView(grabber, LinearLayout.LayoutParams(
            ctx.dp(T.space.xxl + T.space.xs), ctx.dp(T.space.xs)
        ).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            topMargin = ctx.dp(T.space.s)
            bottomMargin = ctx.dp(T.space.s)
        })
        titleView.text = titleText
        titleView.applyFont(T.font.title, null)
        titleView.gravity = Gravity.START
        column.addView(titleView, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            topMargin = ctx.dp(T.space.xs)
            bottomMargin = ctx.dp(T.space.m)
        })
        column.addView(contentHolder, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        addContent(contentView)
        scroll.addView(column, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        panel.addView(scroll, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        panel.contentDescription = titleText
        panel.onDismissRequest = { dismiss() }
        applyColors()
    }

    private fun applyColors() {
        backdrop.setBackgroundColor(colorOf(T.color.scrim))
        grabber.setBackground(rounded(colorOf(T.color.sep), ctx.dp(T.radius.pill).toFloat()))
        titleView.setTextColor(colorOf(T.color.ink))
        panel.setBackground(rounded(colorOf(T.color.surface), ctx.dp(T.radius.sheet).toFloat(), topOnly = true))
    }

    private fun addContent(view: View) {
        (view.parent as? ViewGroup)?.removeView(view)
        contentHolder.removeAllViews()
        contentHolder.addView(view, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
    }

    fun setContent(title: String, view: View) {
        titleView.text = title
        panel.contentDescription = title
        addContent(view)
        panel.requestLayout()
        if (panel.translationY != 0f && !closing) panel.translationY = 0f
    }

    fun show() {
        if (shown) return
        shown = true
        isOpen = true
        closing = false
        closedFired = false
        panel.translationY = ctx.resources.displayMetrics.heightPixels * 0.4f
        backdrop.alpha = 0f
        host.addView(backdrop, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))
        host.addView(panel, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM
        ))
        TabBarOverlay.sheetShown()
        val dur = ctx.motionDuration(T.motion.sheet)
        panel.post {
            if (closing || !shown) return@post
            val h = max(panel.height.toFloat(), 1f)
            panel.translationY = h
            panel.animate().translationY(0f).setDuration(dur).setInterpolator(ctx.spring()).start()
            backdrop.animate().alpha(1f).setDuration(dur).setInterpolator(ctx.spring()).start()
        }
    }

    fun dismiss(immediate: Boolean = false) {
        if (!shown) return
        if (closing && !immediate) return
        closing = true
        isOpen = false
        panel.animate().cancel()
        backdrop.animate().cancel()
        if (immediate || ctx.reducedMotion()) {
            finishClose()
            return
        }
        val dur = ctx.motionDuration(T.motion.sheet)
        val h = max(panel.height.toFloat(), 1f)
        panel.animate().translationY(h).setDuration(dur).setInterpolator(ctx.spring()).start()
        backdrop.animate().alpha(0f).setDuration(dur).setInterpolator(ctx.spring())
            .withEndAction { finishClose() }.start()
    }

    private fun finishClose() {
        if (!shown) return
        shown = false
        isOpen = false
        panel.animate().cancel()
        backdrop.animate().cancel()
        (backdrop.parent as? ViewGroup)?.removeView(backdrop)
        (panel.parent as? ViewGroup)?.removeView(panel)
        TabBarOverlay.sheetDismissed()
        if (!closedFired) {
            closedFired = true
            onClosed()
        }
    }

    private fun resetDrag() {
        panel.translationY = 0f
        backdrop.alpha = 1f
    }

    @SuppressLint("ClickableViewAccessibility")
    private inner class SheetPanel(context: Context) : FrameLayout(context) {
        var onDismissRequest: (() -> Unit)? = null
        private var downY = 0f
        private var downX = 0f
        private var tracking = false
        private var dragging = false
        private var velocity: VelocityTracker? = null

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val maxH = (resources.displayMetrics.heightPixels * 0.92f).toInt()
            val capped = MeasureSpec.makeMeasureSpec(maxH, MeasureSpec.AT_MOST)
            super.onMeasure(widthMeasureSpec, capped)
        }

        private fun canScrollUp(v: View): Boolean {
            if (v is SheetIsolatedScroll) return false
            if (v.canScrollVertically(-1)) return true
            if (v is ViewGroup) {
                for (i in 0 until v.childCount) if (canScrollUp(v.getChildAt(i))) return true
            }
            return false
        }

        override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downY = ev.rawY
                    downX = ev.rawX
                    tracking = true
                    dragging = false
                    velocity?.recycle()
                    velocity = VelocityTracker.obtain()
                    velocity?.addMovement(ev)
                    return false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!tracking) return false
                    velocity?.addMovement(ev)
                    val dy = ev.rawY - downY
                    val dx = ev.rawX - downX
                    val slop = ctx.dp(T.gesture.slop)
                    if (!dragging && dy > slop && abs(dy) > abs(dx) && !canScrollUp(this)) {
                        dragging = true
                        parent?.requestDisallowInterceptTouchEvent(true)
                        return true
                    }
                    if (!dragging && abs(dx) > slop && abs(dx) > abs(dy)) {
                        tracking = false
                        velocity?.recycle()
                        velocity = null
                    }
                    return false
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    tracking = false
                    dragging = false
                    velocity?.recycle()
                    velocity = null
                    return false
                }
            }
            return false
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (!dragging) return super.onTouchEvent(event)
            velocity?.addMovement(event)
            when (event.actionMasked) {
                MotionEvent.ACTION_MOVE -> {
                    val dy = max(0f, event.rawY - downY)
                    translationY = dy
                    val h = max(height.toFloat(), 1f)
                    backdrop.alpha = (1f - min(1f, dy / h) * 0.75f)
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    velocity?.computeCurrentVelocity(1000)
                    val vy = velocity?.yVelocity ?: 0f
                    val dy = max(0f, event.rawY - downY)
                    val flingPx = ctx.dp(T.gesture.fling).toFloat()
                    val h = max(height.toFloat(), 1f)
                    tracking = false
                    dragging = false
                    velocity?.recycle()
                    velocity = null
                    if (dy > h * 0.30f || vy > flingPx) {
                        dismiss()
                    } else {
                        val dur = ctx.motionDuration(T.motion.sheet)
                        animate().translationY(0f).setDuration(dur).setInterpolator(ctx.spring()).start()
                        backdrop.animate().alpha(1f).setDuration(dur).setInterpolator(ctx.spring()).start()
                    }
                    return true
                }
                MotionEvent.ACTION_CANCEL -> {
                    tracking = false
                    dragging = false
                    velocity?.recycle()
                    velocity = null
                    resetDrag()
                    return true
                }
            }
            return true
        }
    }
}
