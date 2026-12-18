package com.orangefish.lilcount.ui

import android.animation.ValueAnimator
import android.content.Context
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * D4 ThoughtLine：一次运行 = 一个折叠头 + 可展开步骤列表（spec §2.3 / §5）。
 * 全部颜色、间距、字号、动效取自 T.*，不存展开态（由 AgentScreen 持有）。
 */
class ThoughtLineView(context: Context) : LinearLayout(context) {
    private val c: Context get() = context
    private var header: LinearLayout? = null
    private var glyph: TextView? = null
    private var timer: TextView? = null
    private var glyphAnim: ValueAnimator? = null
    private var thinkAnim: ValueAnimator? = null
    private var boundLine: ThoughtLineData? = null
    private var boundExpanded = false
    private var boundRunning = false
    private var lastElapsedText: String? = null

    init {
        orientation = VERTICAL
        setPadding(0, c.dp(T.space.s), 0, c.dp(T.space.xs))
    }

    fun bind(
        line: ThoughtLineData,
        expanded: Boolean,
        expandedSteps: Set<Long>,
        onToggle: () -> Unit,
        onStepToggle: (Long) -> Unit
    ) {
        cancelAnims()
        removeAllViews()
        boundLine = line
        boundExpanded = expanded
        boundRunning = line.running
        val canExpand = line.canExpand
        val elapsedText = if (line.running || line.elapsedMs >= 0) thoughtTime(line.elapsedMs) else null
        lastElapsedText = elapsedText

        val head = LinearLayout(c).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = c.dp(T.size.touch)
        }
        val g = TextView(c).apply {
            applyFont(T.font.caption, T.color.accent)
            text = "✦"
            gravity = Gravity.CENTER
        }
        head.addView(g, LinearLayout.LayoutParams(c.dp(T.space.l), LayoutParams.WRAP_CONTENT))
        head.addView(
            TextView(c).apply {
                applyFont(T.font.caption, T.color.ink2)
                text = if (line.running) "思考中…" else "已思考"
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            },
            LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                marginStart = c.dp(T.space.s)
            }
        )
        val timerView = TextView(c).apply {
            applyFont(T.font.micro, if (line.running) T.color.accent else T.color.ink3, numeric = true)
            text = elapsedText ?: ""
            visibility = if (elapsedText == null) View.GONE else View.VISIBLE
            maxLines = 1
        }
        head.addView(
            timerView,
            LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                marginStart = c.dp(T.space.s)
            }
        )
        head.addView(View(c), LinearLayout.LayoutParams(0, 1, 1f))
        val chev = TextView(c).apply {
            applyFont(T.font.micro, T.color.ink3)
            text = if (expanded) "⌄" else "›"
            gravity = Gravity.CENTER
            visibility = if (canExpand) View.VISIBLE else View.GONE
        }
        head.addView(chev, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        if (canExpand) {
            head.isClickable = true
            head.setBackground(
                pressable(c, c.color(T.color.bg), c.color(T.color.highlight), c.dp(T.radius.chip).toFloat())
            )
            head.setOnClickListener { onToggle() }
        } else {
            head.isClickable = false
        }
        header = head
        glyph = g
        timer = timerView
        addView(head, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        updateDescription(line, expanded, if (line.running || line.elapsedMs >= 0) line.elapsedMs else -1L)

        val host = LinearLayout(c).apply { orientation = VERTICAL }
        host.visibility = if (expanded && canExpand) View.VISIBLE else View.GONE
        host.setPadding(c.dp(T.space.xs), 0, 0, 0)
        addView(
            host,
            LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = c.dp(T.space.s)
                marginStart = c.dp(T.space.xs)
            }
        )
        val runningMarkers = ArrayList<TextView>()
        if (expanded && canExpand) {
            val steps = line.steps
            for ((i, step) in steps.withIndex()) {
                val row = LinearLayout(c).apply {
                    orientation = HORIZONTAL
                    gravity = Gravity.TOP
                }
                if (step.detail.isNotEmpty()) {
                    row.isClickable = true
                    row.setBackground(
                        pressable(c, c.color(T.color.bg), c.color(T.color.highlight), c.dp(T.radius.chip).toFloat())
                    )
                    row.setOnClickListener { onStepToggle(step.key) }
                }
                row.contentDescription = stepDescription(step)
                row.addView(
                    TextView(c).apply {
                        applyFont(T.font.micro, T.color.line2)
                        text = if (i == steps.lastIndex) T.deco.branchL else T.deco.branchT
                        gravity = Gravity.CENTER_HORIZONTAL
                    },
                    LinearLayout.LayoutParams(c.dp(T.space.m), LayoutParams.WRAP_CONTENT)
                )
                val marker = TextView(c).apply {
                    applyFont(
                        T.font.micro,
                        if (step.status == ThoughtStepStatus.ERROR) T.color.danger else T.color.accent
                    )
                    text = when (step.status) {
                        ThoughtStepStatus.DONE -> "✓"
                        ThoughtStepStatus.RUNNING -> "●"
                        ThoughtStepStatus.ERROR -> "✕"
                    }
                    gravity = Gravity.CENTER_HORIZONTAL
                }
                row.addView(marker, LinearLayout.LayoutParams(c.dp(T.space.m), LayoutParams.WRAP_CONTENT))
                if (step.status == ThoughtStepStatus.RUNNING) runningMarkers.add(marker)
                val col = LinearLayout(c).apply { orientation = VERTICAL }
                val label = step.text + if (step.sub.isNotEmpty()) " · ${step.sub}" else ""
                col.addView(
                    TextView(c).apply {
                        applyFont(
                            T.font.micro,
                            if (step.status == ThoughtStepStatus.DONE) T.color.ink2 else T.color.ink
                        )
                        text = label
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                    },
                    LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
                )
                if (step.detail.isNotEmpty()) {
                    col.addView(
                        detailBox(step, expandedSteps.contains(step.key)),
                        LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                            topMargin = c.dp(T.space.xs)
                        }
                    )
                }
                row.addView(col, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
                host.addView(
                    row,
                    LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                        if (i > 0) topMargin = c.dp(T.space.xs)
                    }
                )
            }
        }
        if (line.running) {
            g.setShadowLayer(c.dp(T.space.s).toFloat(), 0f, 0f, c.color(T.color.glow))
            if (c.reducedMotion()) {
                g.alpha = 1f
            } else {
                glyphAnim = ValueAnimator.ofFloat(0.42f, 1f).apply {
                    duration = T.motion.breathe
                    repeatCount = ValueAnimator.INFINITE
                    repeatMode = ValueAnimator.REVERSE
                    addUpdateListener { g.alpha = it.animatedValue as Float }
                    start()
                }
                if (runningMarkers.isNotEmpty()) {
                    thinkAnim = ValueAnimator.ofFloat(0.42f, 1f).apply {
                        duration = T.motion.thinking
                        repeatCount = ValueAnimator.INFINITE
                        repeatMode = ValueAnimator.REVERSE
                        addUpdateListener { anim ->
                            val v = anim.animatedValue as Float
                            for (m in runningMarkers) m.alpha = v
                        }
                        start()
                    }
                }
            }
        } else {
            g.setShadowLayer(0f, 0f, 0f, c.color(T.color.bg))
            g.alpha = 0.55f
        }
    }

    private fun detailBox(step: ThoughtStep, open: Boolean): View {
        val body = TextView(c).apply {
            applyFont(T.font.mono, T.color.ink2)
            text = step.detail
            setTextIsSelectable(true)
            setHorizontallyScrolling(true)
            setLineSpacing(0f, 1.35f)
        }
        val maxH = (body.textSize * T.size.toolResultMax * 1.35f).toInt()
        val hScroll = HorizontalScrollView(c).apply {
            isHorizontalScrollBarEnabled = true
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            addView(body, FrameLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        }
        return MaxScrollView(c, maxH).apply {
            isVerticalScrollBarEnabled = true
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            setPadding(c.dp(T.space.s), c.dp(T.space.xs), c.dp(T.space.s), c.dp(T.space.xs))
            setBackground(
                rounded(
                    c.color(T.color.surface),
                    c.dp(T.radius.chip).toFloat(),
                    strokePx = c.hairline(),
                    strokeColor = c.color(T.color.line2)
                )
            )
            visibility = if (open) View.VISIBLE else View.GONE
            addView(hScroll, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }
    }

    /** ticker 每帧调用；格式化结果与上次相同则不改文本。 */
    fun setElapsed(ms: Long) {
        if (!boundRunning) return
        val text = thoughtTime(ms)
        if (text == lastElapsedText) return
        lastElapsedText = text
        timer?.text = text
        boundLine?.let { updateDescription(it, boundExpanded, ms) }
    }

    private fun updateDescription(line: ThoughtLineData, expanded: Boolean, ms: Long) {
        val head = header ?: return
        val steps = line.steps.size
        val time = if (ms < 0) "" else " " + timeDesc(ms)
        head.contentDescription = when {
            steps == 0 -> if (line.running) "思考中" else "已思考$time"
            line.running -> "思考中，已用 ${timeDesc(ms)}，共 $steps 步，${if (expanded) "点击收起" else "点击展开"}"
            else -> "已思考$time，共 $steps 步，${if (expanded) "点击收起" else "点击展开"}"
        }
    }

    private fun timeDesc(ms: Long): String {
        val t = thoughtTime(ms)
        return if (t.endsWith("s")) t.dropLast(1) + " 秒" else t
    }

    private fun stepDescription(step: ThoughtStep): String {
        if (step.status == ThoughtStepStatus.ERROR) return ("出错 " + step.sub).trim()
        val base = step.text + if (step.sub.isNotEmpty()) " ${step.sub}" else ""
        val state = if (step.status == ThoughtStepStatus.RUNNING) "进行中" else "已完成"
        return "$base，$state"
    }

    private fun cancelAnims() {
        glyphAnim?.cancel()
        glyphAnim = null
        thinkAnim?.cancel()
        thinkAnim = null
    }

    override fun onDetachedFromWindow() {
        cancelAnims()
        super.onDetachedFromWindow()
    }

    /** 详情块限高：纵向最大 T.size.toolResultMax 行高，超出内部滚动。 */
    private class MaxScrollView(context: Context, private val maxH: Int) : ScrollView(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val spec = if (maxH > 0) MeasureSpec.makeMeasureSpec(maxH, MeasureSpec.AT_MOST) else heightMeasureSpec
            super.onMeasure(widthMeasureSpec, spec)
        }
    }
}
