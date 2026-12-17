package com.orangefish.lilcount.ui
import android.content.Context
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.orangefish.lilcount.R
import kotlin.math.min
/**
 * nav §3.1 / core §2.7 确认卡：底部弹层，一次一卡，队列最多 3 张。
 * 状态 pending / submitting / failed / done；submitting 时返回与遮罩失效。
 */
class ConfirmCard(
    private val host: FrameLayout,
    private val onResolve: (ConfirmCardData, String) -> Unit,
    private val onClosed: () -> Unit
) {
    private val ctx: Context = host.context
    private var sheet: BottomSheet? = null
    private var card: ConfirmCardData? = null
    private var status: ConfirmStatus = ConfirmStatus.PENDING
    private var error: String? = null
    private var remaining: Int = 0
    private var blocker: View? = null
    val isOpen: Boolean get() = sheet?.isOpen == true
    fun show(c: ConfirmCardData, remainingCards: Int, st: ConfirmStatus = ConfirmStatus.PENDING, err: String? = null) {
        card = c
        remaining = remainingCards
        status = st
        error = err
        var s = sheet
        if (s == null) {
            s = BottomSheet(host, c.title, buildContent()) {
                blocker?.let { (it.parent as? ViewGroup)?.removeView(it) }
                blocker = null
                sheet = null
                card = null
                onClosed()
            }
            sheet = s
        } else {
            s.setContent(c.title, buildContent())
        }
        s.show()
        disableBackdrop()
        if (status == ConfirmStatus.SUBMITTING) addBlocker()
    }
    /** 确认卡只能由按钮 / 返回键关闭：遮罩不可点穿（nav §3.1）。 */
    private fun disableBackdrop() {
        for (i in 0 until host.childCount) {
            val v = host.getChildAt(i)
            if (v.contentDescription?.toString() == "关闭弹层") {
                v.setOnClickListener(null)
                v.isClickable = false
            }
        }
    }
    fun setSubmitting() {
        status = ConfirmStatus.SUBMITTING
        error = null
        refresh()
        addBlocker()
    }
    fun setFailed(message: String) {
        status = ConfirmStatus.FAILED
        error = message
        removeBlocker()
        refresh()
    }
    fun setDone() {
        status = ConfirmStatus.DONE
        removeBlocker()
        sheet?.dismiss()
    }
    fun dismiss() {
        removeBlocker()
        sheet?.dismiss()
    }
    /** 返回键：submitting 时吞掉，其余等同取消。 */
    fun onBack(): Boolean {
        val c = card ?: return false
        if (status == ConfirmStatus.SUBMITTING) return true
        onResolve(c, "cancel")
        return true
    }
    private fun refresh() {
        val c = card ?: return
        sheet?.setContent(c.title, buildContent())
    }
    private fun addBlocker() {
        if (blocker != null) return
        val v = View(ctx).apply {
            isClickable = true
            isFocusable = true
            contentDescription = "处理中"
            setOnTouchListener { _, _ -> true }
        }
        blocker = v
        host.addView(v, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }
    private fun removeBlocker() {
        blocker?.let { (it.parent as? ViewGroup)?.removeView(it) }
        blocker = null
    }
    private fun buildContent(): View {
        val c = card ?: return LinearLayout(ctx)
        val root = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        if (remaining > 0) {
            root.addView(
                TextView(ctx).apply {
                    applyFont(T.font.micro, T.color.ink3)
                    text = "还有 $remaining 项待确认"
                },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = ctx.dp(T.space.s)
                }
            )
        }
        val head = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP
        }
        val icon = ImageView(ctx).apply {
            setImageResource(iconFor(c.kind))
            setColorFilter(ctx.color(T.color.ink2))
            contentDescription = null
        }
        head.addView(icon, LinearLayout.LayoutParams(ctx.dp(T.size.icon), ctx.dp(T.size.icon)).apply {
            topMargin = ctx.dp(T.space.xs)
            marginEnd = ctx.dp(T.space.m)
        })
        val headCol = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        headCol.addView(
            TextView(ctx).apply {
                applyFont(T.font.title, T.color.ink)
                text = c.title
            }
        )
        val sub = listOf(c.reason, c.source).filter { it.isNotBlank() }.joinToString(" · ")
        if (sub.isNotEmpty()) {
            headCol.addView(
                TextView(ctx).apply {
                    applyFont(T.font.caption, T.color.ink3)
                    text = sub
                    setLineSpacing(0f, 1.3f)
                },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = ctx.dp(T.space.xs)
                }
            )
        }
        head.addView(headCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(head, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        if (c.diff.isNotBlank()) {
            val diffBlock = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setBackground(rounded(ctx.color(T.color.surface2), ctx.dp(T.radius.chip).toFloat()))
                val p = ctx.dp(T.space.m)
                setPadding(p, ctx.dp(T.space.s), p, ctx.dp(T.space.s))
            }
            val lines = c.diff.split('\n')
            for (i in 0 until min(lines.size, 40)) {
                val line = lines[i]
                val color = when (line.firstOrNull()) {
                    '+', '＋' -> T.color.income
                    '-', '−' -> T.color.danger
                    '~' -> T.color.accent
                    else -> T.color.ink2
                }
                diffBlock.addView(
                    TextView(ctx).apply {
                        applyFont(T.font.caption, color)
                        typeface = Typeface.MONOSPACE
                        text = line
                        maxLines = 2
                    }
                )
            }
            if (lines.size > 6) {
                diffBlock.addView(
                    TextView(ctx).apply {
                        applyFont(T.font.micro, T.color.ink3)
                        text = "共 ${lines.size} 行，可上下滑动"
                    }
                )
            }
            root.addView(diffBlock, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = ctx.dp(T.space.m)
            })
        }
        if (error != null) {
            root.addView(
                TextView(ctx).apply {
                    applyFont(T.font.caption, T.color.danger)
                    text = error
                },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = ctx.dp(T.space.s)
                }
            )
        }
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val submitting = status == ConfirmStatus.SUBMITTING
        for (b in c.buttons) {
            val primary = b.primary
            val danger = primary && (c.kind == "book_delete" || b.label == "删除")
            val tv = TextView(ctx).apply {
                applyFont(T.font.body, if (primary) T.color.onAccent else T.color.ink)
                text = if (submitting && primary) "处理中…" else b.label
                gravity = Gravity.CENTER
                minimumHeight = ctx.dp(T.size.touch)
                isEnabled = !submitting
                alpha = if (submitting && !primary) 0.5f else 1f
                contentDescription = b.label
                setBackground(
                    rounded(
                        ctx.color(
                            when {
                                primary && danger -> T.color.danger
                                primary -> T.color.accent
                                else -> T.color.surface2
                            }
                        ),
                        ctx.dp(T.radius.pill).toFloat()
                    )
                )
                if (!submitting) {
                    isClickable = true
                    setOnClickListener { onResolve(c, b.id) }
                }
            }
            row.addView(tv, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = ctx.dp(T.space.s)
            })
        }
        root.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = ctx.dp(T.space.l)
        })
        return root
    }
    private fun iconFor(kind: String): Int = when (kind) {
        "memory" -> R.drawable.ic_cat_shield
        "proposal" -> R.drawable.ic_cat_chart
        "book_delete" -> R.drawable.ic_cat_home
        else -> R.drawable.ic_cat_receipt
    }
}
/** sp → px（不写裸 sp 值）。 */
internal fun Context.sp(token: FontToken): Float =
    TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, token.sizeSp, resources.displayMetrics)
