package com.orangefish.lilcount.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.widget.FrameLayout
import kotlin.math.max
import kotlin.math.roundToInt

/** 全局质感层：顶部单色微光 + 3dp 周期扫描线；不拦截任何触摸。 */
object ThemeOverlay {
    fun install(host: FrameLayout) {
        host.foreground = ThemeOverlayDrawable(host.context)
    }
}

class ThemeOverlayDrawable(context: Context) : Drawable() {
    private val density = context.resources.displayMetrics.density
    private val glowColor = context.color(T.color.glow)
    private val scanlineColor = context.color(T.color.scanline)
    private val periodPx = max(2, (T.size.scanline * density).roundToInt())
    private val linePx = max(1, density.roundToInt()).coerceAtMost(periodPx)
    private val tile: Bitmap = Bitmap.createBitmap(1, periodPx, Bitmap.Config.ARGB_8888).apply {
        for (y in 0 until linePx) setPixel(0, y, scanlineColor)
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val linePaint = Paint().apply { shader = BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT) }
    private var lastW = -1
    private var lastH = -1

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        val w = b.width().toFloat()
        val h = b.height().toFloat()
        if (w.toInt() != lastW || h.toInt() != lastH) {
            lastW = w.toInt()
            lastH = h.toInt()
            glowPaint.shader = RadialGradient(w / 2f, 0f, w * 0.62f, glowColor, glowColor and 0x00FFFFFF, Shader.TileMode.CLAMP)
        }
        canvas.save()
        canvas.translate(b.left.toFloat(), b.top.toFloat())
        canvas.drawRect(0f, 0f, w, h, glowPaint)
        canvas.drawRect(0f, 0f, w, h, linePaint)
        canvas.restore()
    }

    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    override fun setAlpha(alpha: Int) {
        glowPaint.alpha = alpha
        linePaint.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        glowPaint.colorFilter = colorFilter
        linePaint.colorFilter = colorFilter
        invalidateSelf()
    }
}
