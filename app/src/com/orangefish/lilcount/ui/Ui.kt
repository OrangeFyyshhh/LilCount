@file:Suppress("DEPRECATION")

package com.orangefish.lilcount.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.provider.Settings
import android.util.TypedValue
import android.view.View
import android.view.WindowInsets
import android.view.animation.PathInterpolator
import android.widget.TextView
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

fun Context.color(colorRes: Int): Int = getColor(colorRes)

fun Context.dp(value: Float): Int = (value * resources.displayMetrics.density).roundToInt()

/** nav §2.1 sep 的 1dp 细线：只由密度推导，不在 View 里写 dp 字面量。 */
fun Context.hairline(): Int = max(1, resources.displayMetrics.density.toInt())

fun Context.isNight(): Boolean =
    (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
        android.content.res.Configuration.UI_MODE_NIGHT_YES

fun Context.reducedMotion(): Boolean = try {
    Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
} catch (_: Throwable) {
    false
}

fun Context.spring(): PathInterpolator =
    PathInterpolator(T.motion.spring.x1, T.motion.spring.y1, T.motion.spring.x2, T.motion.spring.y2)

fun Context.motionDuration(ms: Long): Long = if (reducedMotion()) 0L else ms

fun android.view.WindowInsets.bottomPx(): Int = systemWindowInsetBottom
fun android.view.WindowInsets.topPx(): Int = systemWindowInsetTop

fun View.insetBottom(): Int = try {
    rootWindowInsets?.bottomPx() ?: 0
} catch (_: Throwable) {
    0
}

fun View.insetTop(): Int = try {
    rootWindowInsets?.topPx() ?: 0
} catch (_: Throwable) {
    0
}

fun rounded(color: Int, radiusPx: Float, topOnly: Boolean = false, strokePx: Int = 0, strokeColor: Int = 0): GradientDrawable =
    GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        setColor(color)
        if (topOnly) {
            cornerRadii = floatArrayOf(radiusPx, radiusPx, radiusPx, radiusPx, 0f, 0f, 0f, 0f)
        } else {
            cornerRadius = radiusPx
        }
        if (strokePx > 0) setStroke(strokePx, strokeColor)
    }

/** 可点控件的按压反馈：只用 token 色。 */
fun pressable(ctx: Context, normal: Int, pressed: Int, radiusPx: Float, topOnly: Boolean = false): android.graphics.drawable.Drawable {
    val off = rounded(normal, radiusPx, topOnly)
    val on = rounded(pressed, radiusPx, topOnly)
    val states = StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_pressed), on)
        addState(intArrayOf(), off)
    }
    return if (ctx.reducedMotion()) states else try {
        RippleDrawable(ColorStateList.valueOf(pressed), states, null)
    } catch (_: Throwable) {
        states
    }
}

fun TextView.applyFont(token: FontToken, colorRes: Int? = null, numeric: Boolean = false) {
    setTextSize(TypedValue.COMPLEX_UNIT_SP, token.sizeSp)
    typeface = if (android.os.Build.VERSION.SDK_INT >= 28) {
        Typeface.create(Typeface.create(T.font.family, Typeface.NORMAL), token.weight, false)
    } else {
        Typeface.create(T.font.family, if (token.weight >= 600) Typeface.BOLD else Typeface.NORMAL)
    }
    includeFontPadding = false
    if (numeric) fontFeatureSettings = "tnum"
    if (colorRes != null) setTextColor(context.color(colorRes))
}

fun minFont(token: FontToken, other: FontToken): FontToken = if (token.sizeSp <= other.sizeSp) token else other

/**
 * 单行金额自适应：字体放大 / 360 宽时缩到装得下为止，不换行不裁切（nav §5 第 4 条）。
 * 最小字号由 token 推得（不写裸 sp）；小于该值仍装不下才允许省略。
 */
class AutoFitTextView(context: Context, private val minSp: Float) : TextView(context) {
    init {
        maxLines = 1
        ellipsize = android.text.TextUtils.TruncateAt.END
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val avail = MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
        val textNow = text?.toString().orEmpty()
        if (avail > 0 && textNow.isNotEmpty()) {
            val density = resources.displayMetrics.scaledDensity
            val minPx = minSp * density
            var size = textSize
            var guard = 0
            while (guard++ < 48 && size > minPx) {
                paint.textSize = size
                if (paint.measureText(textNow) <= avail) break
                size -= density
            }
            if (size < textSize - 0.5f) setTextSize(TypedValue.COMPLEX_UNIT_PX, maxOf(size, minPx))
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}

fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t
fun clamp(v: Float, lo: Float, hi: Float): Float = min(hi, max(lo, v))
