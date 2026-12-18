package com.orangefish.lilcount.ui
import android.content.Context
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.orangefish.lilcount.agent.QueuedMessage
/** D5 排队卡片：输入框上方，多条可滚动（~192dp 封顶）；序号随列表重排；只渲染并回传三动作。 */
class QueueCardsView(context: Context) : LinearLayout(context) {
    interface Listener { fun onEdit(id: String); fun onWithdraw(id: String); fun onInterruptSend(id: String) }
    var listener: Listener? = null
    private val c: Context get() = context
    private val scroll = ScrollView(context).apply {
        isFillViewport = false; overScrollMode = OVER_SCROLL_NEVER; isVerticalScrollBarEnabled = false
    }
    private val box = LinearLayout(context).apply { orientation = VERTICAL }
    private var lastKey: String? = null
    init {
        orientation = VERTICAL
        scroll.addView(box, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(scroll, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        visibility = GONE
    }
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val maxH = c.dp(192f) // spec §5.2 排队区最大高 ~192dp
        val mode = MeasureSpec.getMode(heightMeasureSpec)
        val avail = if (mode == MeasureSpec.UNSPECIFIED) maxH else minOf(maxH, MeasureSpec.getSize(heightMeasureSpec))
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(avail, MeasureSpec.AT_MOST))
    }
    fun render(items: List<QueuedMessage>, busy: Boolean) {
        val key = buildString { append(if (busy) "1" else "0"); for (it in items) append('|').append(it.id).append(':').append(it.text) }
        if (key == lastKey && (items.isNotEmpty() || visibility == GONE)) return
        lastKey = key
        animate().cancel()
        if (items.isEmpty()) {
            val dur = c.motionDuration(T.motion.listRemove)
            if (visibility == VISIBLE && dur > 0) animate().alpha(0f).setDuration(dur).withEndAction {
                if (box.childCount == 0) { visibility = GONE; alpha = 1f }
            }.start()
            else { visibility = GONE; alpha = 1f }
            box.removeAllViews(); return
        }
        visibility = VISIBLE; alpha = 1f; box.removeAllViews()
        for ((i, item) in items.withIndex()) box.addV(buildCard(i, item, busy), mt = if (i == 0) 0 else c.dp(5f))
    }
    private fun buildCard(index: Int, item: QueuedMessage, busy: Boolean): LinearLayout {
        val card = LinearLayout(c).apply {
            orientation = VERTICAL
            setPadding(c.dp(8f), c.dp(6f), c.dp(8f), c.dp(6f)) // spec §5.2 内边距 6×8
            background = rounded(c.color(T.color.surface), c.dp(5f).toFloat(), // 排队卡圆角 5
                strokePx = c.hairline(), strokeColor = c.color(T.color.line))
        }
        val top = LinearLayout(c).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addV(c.tv(queueTag(index), 9f, 500, T.color.accent).apply {
            setPadding(c.dp(5f), c.dp(1f), c.dp(5f), c.dp(1f))
            background = rounded(android.graphics.Color.TRANSPARENT, c.dp(2f).toFloat(),
                strokePx = c.hairline(), strokeColor = c.color(T.color.line))
        }, LayoutParams.WRAP_CONTENT)
        val preview = c.tv(item.text.trim().substringBefore('\n'), 12f, 400, T.color.ink).apply {
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END
        }
        top.addV(preview, 0, LayoutParams.WRAP_CONTENT, c.dp(6f)); (preview.layoutParams as LayoutParams).weight = 1f
        card.addV(top)
        val acts = LinearLayout(c).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, c.dp(4f), 0, 0) }
        fun act(label: String, action: () -> Unit): TextView = c.tv(label, 10f, 400, T.color.ink3).apply {
            setPadding(c.dp(3f), c.dp(2f), c.dp(3f), c.dp(2f)); isClickable = true; contentDescription = label
            setOnClickListener { action() }
        }
        acts.addV(act("编辑") { listener?.onEdit(item.id) }, LayoutParams.WRAP_CONTENT)
        acts.addV(act("撤回") { listener?.onWithdraw(item.id) }, LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, c.dp(8f))
        acts.addV(View(c), 0, 1, 0, 0).also { (acts.getChildAt(acts.childCount - 1).layoutParams as LayoutParams).weight = 1f }
        val go = c.tv(if (busy) "打断并发送" else "发送", 10f, 500, T.color.accent).apply {
            contentDescription = text; setPadding(c.dp(7f), c.dp(3f), c.dp(7f), c.dp(3f))
            background = rounded(android.graphics.Color.TRANSPARENT, c.dp(3f).toFloat(),
                strokePx = c.hairline(), strokeColor = c.color(T.color.line))
            isClickable = true; setOnClickListener { listener?.onInterruptSend(item.id) }
        }
        acts.addV(go, LayoutParams.WRAP_CONTENT)
        card.addV(acts)
        return card
    }
}
