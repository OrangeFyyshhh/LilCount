package com.orangefish.lilcount.ui
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.max
/**
 * nav §3.3 / core §2.9 降级条：贴底、Composer 上方，四态 offline / timeout / keyInvalid / rateLimited。
 * 只渲染检索片段，不生成任何新句子；断网与 key 失效不可关，限流可关。
 */
class DegradeBar(context: Context) : LinearLayout(context) {
    private val main = Handler(Looper.getMainLooper())
    private var countdown: Runnable? = null
    private var state: DegradedState? = null
    private var retry: (() -> Unit)? = null
    init {
        orientation = VERTICAL
        visibility = GONE
    }
    fun currentReason(): DegradeReason? = state?.reason
    fun render(
        s: DegradedState?,
        onRetry: () -> Unit,
        onSettings: () -> Unit,
        onDismiss: () -> Unit
    ) {
        stopCountdown()
        state = s
        retry = onRetry
        removeAllViews()
        if (s == null) {
            visibility = GONE
            return
        }
        visibility = VISIBLE
        setBackground(rounded(context.color(T.color.surface2), context.dp(T.radius.chip).toFloat()))
        val stripe = View(context).apply { setBackgroundColor(context.color(T.color.warn)) }
        val col = LinearLayout(context).apply {
            orientation = VERTICAL
            val p = context.dp(T.space.m)
            setPadding(p, context.dp(T.space.s), p, context.dp(T.space.s))
        }
        val head = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val msg = TextView(context).apply {
            applyFont(T.font.caption, T.color.warn)
            maxLines = 2
            text = when (s.reason) {
                DegradeReason.OFFLINE -> "离线 · 只显示本地检索结果"
                DegradeReason.TIMEOUT -> "模型没响应 · 已保留本地结果"
                DegradeReason.KEY_INVALID -> "密钥失效 · 去设置检查"
                DegradeReason.RATE_LIMITED -> "请求太频繁 · 稍后再试"
            }
            contentDescription = text
        }
        head.addView(msg, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        val action = TextView(context).apply {
            applyFont(T.font.caption, T.color.accent)
            setPadding(context.dp(T.space.m), context.dp(T.space.xs), context.dp(T.space.xs), context.dp(T.space.xs))
            isClickable = true
        }
        when (s.reason) {
            DegradeReason.KEY_INVALID -> {
                action.text = "去设置"
                action.contentDescription = "去设置"
                action.setOnClickListener { onSettings() }
            }
            DegradeReason.RATE_LIMITED -> {
                startCountdown(action, s.retryAt)
            }
            else -> {
                action.text = "重试"
                action.contentDescription = "重试"
                action.setOnClickListener { onRetry() }
            }
        }
        head.addView(action, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        if (s.dismissible) {
            val close = TextView(context).apply {
                applyFont(T.font.caption, T.color.ink3)
                text = "关闭"
                contentDescription = "关闭降级提示"
                setPadding(context.dp(T.space.m), context.dp(T.space.xs), context.dp(T.space.xs), context.dp(T.space.xs))
                isClickable = true
                setOnClickListener { onDismiss() }
            }
            head.addView(close, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        }
        col.addView(head, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        if (s.snippets.isNotEmpty()) renderSnippets(col, s)
        if (!s.error.isNullOrBlank() && s.reason != DegradeReason.KEY_INVALID) {
            val err = TextView(context).apply {
                applyFont(T.font.micro, T.color.ink3)
                text = s.error
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            }
            col.addView(err, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = context.dp(T.space.xs)
            })
        }
        addView(stripe, LayoutParams(context.dp(T.size.meter), LayoutParams.MATCH_PARENT))
        addView(col, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        contentDescription = msg.text
    }
    private fun renderSnippets(parent: LinearLayout, s: DegradedState) {
        val shown = ArrayList<TextView>()
        val all = ArrayList<View>()
        val first = 3
        for ((i, src) in s.snippets.withIndex()) {
            val card = LinearLayout(context).apply {
                orientation = VERTICAL
                setPadding(context.dp(T.space.s), context.dp(T.space.xs), context.dp(T.space.s), context.dp(T.space.xs))
            }
            val label = TextView(context).apply {
                applyFont(T.font.micro, T.color.accent)
                text = src.label
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            val body = TextView(context).apply {
                applyFont(T.font.caption, T.color.ink2)
                text = src.text
                maxLines = T.size.snippetMax
                ellipsize = TextUtils.TruncateAt.END
                setLineSpacing(0f, 1.3f)
            }
            shown.add(body)
            card.addView(label, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            card.addView(body, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            if (src.text.length > T.size.snippetMax * 18) {
                val more = TextView(context).apply {
                    applyFont(T.font.micro, T.color.accent)
                    text = "展开"
                    contentDescription = "展开片段"
                    isClickable = true
                    setOnClickListener {
                        val expanded = body.maxLines != Int.MAX_VALUE
                        body.maxLines = if (expanded) Int.MAX_VALUE else T.size.snippetMax
                        body.ellipsize = if (expanded) null else TextUtils.TruncateAt.END
                        text = if (expanded) "收起" else "展开"
                    }
                }
                card.addView(more, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
            }
            all.add(card)
            if (i < first) parent.addView(card, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }
        if (all.size > first) {
            val rest = LinearLayout(context).apply {
                orientation = VERTICAL
                visibility = GONE
            }
            for (i in first until all.size) rest.addView(all[i], LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            val toggle = TextView(context).apply {
                applyFont(T.font.micro, T.color.accent)
                text = "展开剩余 ${all.size - first} 条"
                contentDescription = text
                isClickable = true
                setPadding(0, context.dp(T.space.xs), 0, 0)
                setOnClickListener {
                    val open = rest.visibility != VISIBLE
                    rest.visibility = if (open) VISIBLE else GONE
                    text = if (open) "收起片段" else "展开剩余 ${all.size - first} 条"
                }
            }
            parent.addView(rest, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            parent.addView(toggle, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        }
        // shown 仅用于保留引用，防止未来回收时被误删
        if (shown.isEmpty()) parent.removeAllViews()
    }
    private fun startCountdown(action: TextView, retryAt: Long) {
        action.isClickable = false
        val end = if (retryAt > 0) retryAt else System.currentTimeMillis() + AgentUiState.RATE_LIMIT_DEFAULT_MS
        val tick = object : Runnable {
            override fun run() {
                val left = max(0L, end - System.currentTimeMillis())
                if (left > 0) {
                    action.text = "${(left + 999) / 1000}s"
                    action.alpha = 0.6f
                    main.postDelayed(this, 500)
                } else {
                    action.text = "重试"
                    action.alpha = 1f
                    action.isClickable = true
                    action.setOnClickListener { retry?.invoke() }
                }
            }
        }
        countdown = tick
        main.post(tick)
    }
    private fun stopCountdown() {
        countdown?.let { main.removeCallbacks(it) }
        countdown = null
    }
    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        stopCountdown()
    }
}
