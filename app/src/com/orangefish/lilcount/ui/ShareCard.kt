package com.orangefish.lilcount.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.orangefish.lilcount.DataStore
import com.orangefish.lilcount.ui.pages.ShareMath
import com.orangefish.lilcount.ui.pages.ShareSummary
import com.orangefish.lilcount.ui.pages.StatRecord
import org.json.JSONArray
import java.util.Calendar
import java.util.Random
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 分享卡全屏预览（spec-s3-ui-sidebar §11）：1080×1350 卡面等比缩放居中、折两折 → 纸飞机 →
 * 按住上滑超过 `T.gesture.fly` 放飞 → 存相册。只用 Canvas / Bitmap / Path。
 * 由 MainActivity 挂到根容器，只在 `flag.share` 打开时可用。
 */
class ShareCardScreen(
    context: Context,
    private val store: DataStore?,
    private val onClosed: () -> Unit
) : FrameLayout(context) {

    private val card = ShareCardView(context)
    private val hint = TextView(context)
    private val saveBtn = TextView(context)
    private val permRow = TextView(context)
    private var back: BackDispatcher.Registration? = null
    private var opened = false

    init {
        setBackgroundColor(context.color(T.color.bg))
        visibility = View.GONE
        val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        addView(column, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        column.addView(buildTopBar(), LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        column.addView(card, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        hint.apply {
            applyFont(T.font.caption, T.color.ink3)
            gravity = Gravity.CENTER
            setPadding(context.dp(T.space.l), context.dp(T.space.s), context.dp(T.space.l), context.dp(T.space.s))
        }
        column.addView(hint, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        permRow.apply {
            applyFont(T.font.caption, T.color.warn)
            gravity = Gravity.CENTER
            visibility = View.GONE
            setOnClickListener {
                try {
                    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + context.packageName)))
                } catch (_: Throwable) {
                }
            }
        }
        column.addView(permRow, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(context.dp(T.space.l), 0, context.dp(T.space.l), context.dp(T.space.l))
        }
        saveBtn.apply {
            text = "存相册"
            applyFont(T.font.body, T.color.onAccent)
            gravity = Gravity.CENTER
            minHeight = context.dp(T.size.touch)
            setBackground(rounded(context.color(T.color.accent), context.dp(T.radius.pill).toFloat()))
            contentDescription = "存相册"
            isClickable = true
            setOnClickListener { saveToAlbum() }
        }
        val redo = TextView(context).apply {
            text = "重来"
            applyFont(T.font.body, T.color.ink)
            gravity = Gravity.CENTER
            minHeight = context.dp(T.size.touch)
            setBackground(rounded(context.color(T.color.surface2), context.dp(T.radius.pill).toFloat()))
            contentDescription = "重来"
            isClickable = true
            setOnClickListener { card.reset() }
        }
        row.addView(saveBtn, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
            .apply { marginEnd = context.dp(T.space.s) })
        row.addView(redo, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        column.addView(row, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        card.reduced = context.reducedMotion()
        card.onPhase = { phase ->
            when (phase) {
                ShareCardView.Phase.PLANE -> {
                    hint.text = "按住卡片上滑，放飞"
                    applySaveEnabled(false)
                }
                ShareCardView.Phase.DONE -> {
                    hint.text = "放飞了，可以存相册"
                    applySaveEnabled(true)
                }
                else -> {
                    hint.text = if (card.reduced) "已跳过动画，可以直接存相册" else "点一下，折成纸飞机"
                    applySaveEnabled(false)
                }
            }
        }
    }

    private fun buildTopBar(): LinearLayout {
        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(context.dp(T.space.l), context.dp(T.space.s), context.dp(T.space.l), context.dp(T.space.s))
        }
        bar.addView(TextView(context).apply {
            text = "‹"
            applyFont(T.font.title, T.color.ink2)
            gravity = Gravity.CENTER
            minWidth = context.dp(T.size.touch)
            contentDescription = "返回"
            isClickable = true
            setOnClickListener { close() }
        }, LinearLayout.LayoutParams(context.dp(T.size.touch), context.dp(T.size.touch)))
        bar.addView(TextView(context).apply {
            text = "分享卡"
            applyFont(T.font.title, T.color.ink)
        }, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        return bar
    }

    private fun applySaveEnabled(on: Boolean) {
        saveBtn.isEnabled = on
        saveBtn.alpha = if (on) 1f else 0.5f
    }

    fun isShareOpen(): Boolean = opened

    fun show() {
        val snap = try {
            store?.snapshot()
        } catch (_: Throwable) {
            null
        }
        if (snap == null) {
            Toast.show(this, "账本读不出来")
            return
        }
        val records = recordsOf(snap)
        val now = Calendar.getInstance()
        card.summary = ShareMath.summary(records, now.get(Calendar.YEAR), now.get(Calendar.MONTH) + 1)
        card.reset()
        if (context.reducedMotion()) card.reduced = true
        permRow.visibility = View.GONE
        opened = true
        visibility = View.VISIBLE
        back = BackDispatcher.register(BackDispatcher.LEVEL_PAGE) {
            if (card.isBusy()) true else {
                close()
                true
            }
        }
    }

    fun close() {
        if (!opened) return
        opened = false
        back?.cancel()
        back = null
        card.reset()
        visibility = View.GONE
        onClosed()
    }

    private fun recordsOf(snap: String): List<StatRecord> {
        val out = ArrayList<StatRecord>()
        try {
            val arr = org.json.JSONObject(snap).optJSONArray("ledger") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val ts = o.optLong("ts", 0L)
                if (ts <= 0L) continue
                out.add(StatRecord(ts, (o.optDouble("amount", 0.0) * 100).roundToInt().toLong(),
                    o.optString("kind", "expense"), o.optString("cat", "")))
            }
        } catch (_: Throwable) {
        }
        return out
    }

    /* ---------------- 存相册 ---------------- */

    private fun saveToAlbum() {
        if (Build.VERSION.SDK_INT < 29 &&
            context.checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED) {
            permRow.text = "需要相册权限 · 点这里去设置"
            permRow.visibility = View.VISIBLE
            Toast.show(this, "需要相册权限")
            return
        }
        saveBtn.text = "保存中…"
        saveBtn.isEnabled = false
        val bmp = card.renderBitmap()
        if (bmp == null) {
            saveBtn.text = "存相册"
            applySaveEnabled(true)
            Toast.show(this, "生成图片失败，再点一次")
            return
        }
        val err = try {
            writeToAlbum(bmp)
            ""
        } catch (t: Throwable) {
            t.message ?: "写入失败"
        } finally {
            bmp.recycle()
        }
        saveBtn.text = "存相册"
        applySaveEnabled(true)
        if (err.isEmpty()) {
            Toast.show(this, "已存到相册")
        } else {
            permRow.text = "没存成：$err · 点这里去设置"
            permRow.visibility = View.VISIBLE
            Toast.show(this, "没存成，检查相册权限")
        }
    }

    private fun writeToAlbum(bmp: Bitmap) {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "LilCount-share-" + System.currentTimeMillis() + ".png")
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            if (Build.VERSION.SDK_INT >= 29) {
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/LilCount")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }
        val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("相册不可写")
        context.contentResolver.openOutputStream(uri)?.use {
            if (!bmp.compress(Bitmap.CompressFormat.PNG, 100, it)) throw IllegalStateException("编码失败")
        } ?: throw IllegalStateException("打开文件失败")
        if (Build.VERSION.SDK_INT >= 29) {
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            context.contentResolver.update(uri, values, null, null)
        }
    }
}

/** 1080×1350 卡面 + 折两折 / 飞机 / 放飞；只用 Canvas / Bitmap / Path，纸纹代码生成。 */
class ShareCardView(context: Context) : View(context) {
    enum class Phase { FLAT, FOLDING, PLANE, FLYING, DONE }

    var onPhase: (Phase) -> Unit = {}
    var reduced = false
    var summary = ShareSummary(0, 0, 0, emptyList())
        set(value) {
            field = value
            invalidate()
        }

    private var phase = Phase.FLAT
    private var fold = 0f
    private var fly = 0f
    private var downY = 0f
    private var dragging = false
    private var animator: ValueAnimator? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG)
    private val texture = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        isClickable = true
        contentDescription = "本月分享卡"
    }

    fun isBusy(): Boolean = phase == Phase.FOLDING || phase == Phase.FLYING

    fun reset() {
        animator?.cancel()
        animator = null
        phase = if (reduced) Phase.DONE else Phase.FLAT
        fold = 0f
        fly = 0f
        dragging = false
        onPhase(phase)
        invalidate()
    }

    private fun setPhase(p: Phase) {
        phase = p
        onPhase(p)
        invalidate()
    }

    private fun startFold() {
        if (phase != Phase.FLAT) return
        if (reduced) {
            fold = 1f
            setPhase(Phase.DONE)
            return
        }
        setPhase(Phase.FOLDING)
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = T.motion.slow * 2
            addUpdateListener {
                fold = it.animatedValue as Float
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    fold = 1f
                    setPhase(Phase.PLANE)
                }
            })
            start()
        }
    }

    private fun startFly() {
        if (phase != Phase.PLANE) return
        if (reduced) {
            fly = 1f
            setPhase(Phase.DONE)
            return
        }
        setPhase(Phase.FLYING)
        animator = ValueAnimator.ofFloat(fly, 1f).apply {
            duration = T.motion.slow
            addUpdateListener {
                fly = it.animatedValue as Float
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    setPhase(Phase.DONE)
                }
            })
            start()
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downY = event.y
                dragging = phase == Phase.PLANE
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (dragging) {
                    fly = ((downY - event.y) / max(1f, height * 0.5f)).coerceIn(0f, 1f)
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (dragging && (downY - event.y) >= context.dp(T.gesture.fly)) {
                    dragging = false
                    startFly()
                } else if (dragging) {
                    dragging = false
                    fly = 0f
                    invalidate()
                } else if (abs(event.y - downY) < context.dp(T.gesture.slop)) {
                    startFold()
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                dragging = false
                fly = 0f
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width == 0 || height == 0) return
        val cardW = min(width.toFloat(), height * 1080f / 1350f)
        val cardH = cardW * 1350f / 1080f
        val left = (width - cardW) / 2f
        val top = (height - cardH) / 2f
        if (reduced) {
            drawCard(canvas, left, top, cardW, cardH)
            return
        }
        when (phase) {
            Phase.FLAT, Phase.FOLDING -> {
                val f1 = min(1f, fold * 2f)
                val f2 = max(0f, fold * 2f - 1f)
                val sx = (1f - 0.5f * f1) * (1f - 0.5f * f2)
                canvas.save()
                canvas.clipRect(left, top, left + cardW, top + cardH)
                canvas.scale(sx, 1f - 0.06f * f1, left + cardW / 2f, top + cardH / 2f)
                drawCard(canvas, left, top, cardW, cardH)
                paint.color = context.color(T.color.sep)
                canvas.drawRect(left + cardW / 2f - 1f, top, left + cardW / 2f + 1f, top + cardH, paint)
                canvas.restore()
            }
            else -> drawPlane(canvas)
        }
    }

    /* ---------------- 卡面（设计坐标 360×450，按卡宽缩放） ---------------- */

    private fun drawCard(canvas: Canvas, left: Float, top: Float, w: Float, h: Float) {
        val u = w / 360f
        canvas.save()
        canvas.translate(left, top)
        canvas.scale(u, u)
        val rect = RectF(0f, 0f, 360f, 450f)
        paint.style = Paint.Style.FILL
        paint.color = context.color(T.color.surface)
        canvas.drawRoundRect(rect, T.radius.card, T.radius.card, paint)
        paperTexture(canvas)
        val pad = T.space.xl
        text.isAntiAlias = true
        text.color = context.color(T.color.ink3)
        text.textSize = T.font.micro.sizeSp
        canvas.drawText("本月收支", pad, 44f, text)

        /* T.font.display（40sp）是最大档，amountLong（32sp）次之：从最大档起逐级降到 num，
           保证超长金额不换行、不越出安全区。 */
        var mainSize = T.font.display.sizeSp
        val minSize = T.font.num.sizeSp
        val mainText = Money.format(summary.mainCents)
        text.textSize = mainSize
        while (mainSize > minSize && text.measureText(mainText) > 360f - pad * 2) {
            mainSize -= 1f
            text.textSize = mainSize
        }
        text.color = context.color(T.color.ink)
        canvas.drawText(mainText, pad, 102f, text)

        text.textSize = T.font.caption.sizeSp
        text.color = context.color(T.color.ink3)
        canvas.drawText("存入 " + Money.format(summary.saveCents), pad, 132f, text)

        var y = 178f
        val cats = summary.categories
        val maxCat = max(1L, cats.maxOfOrNull { it.second } ?: 1L)
        if (cats.isEmpty()) {
            text.textSize = T.font.body.sizeSp
            text.color = context.color(T.color.ink2)
            canvas.drawText("这个月还没花钱", pad, y, text)
        } else {
            for ((name, cents) in cats) {
                text.textSize = T.font.caption.sizeSp
                text.color = context.color(T.color.ink2)
                canvas.drawText(label(name), pad, y, text)
                text.color = context.color(T.color.ink)
                val amount = Money.format(cents)
                canvas.drawText(amount, 360f - pad - text.measureText(amount), y, text)
                paint.color = context.color(T.color.surface2)
                canvas.drawRoundRect(RectF(pad, y + 8f, 360f - pad, y + 8f + T.size.categoryBar),
                    360f, 360f, paint)
                paint.color = context.color(T.color.expense)
                canvas.drawRoundRect(RectF(pad, y + 8f,
                    pad + (360f - pad * 2) * (cents.toFloat() / maxCat), y + 8f + T.size.categoryBar),
                    360f, 360f, paint)
                y += 44f
            }
        }
        val cal = Calendar.getInstance()
        text.textSize = T.font.caption.sizeSp
        text.color = context.color(T.color.ink3)
        canvas.drawText("${cal.get(Calendar.YEAR)} 年 ${cal.get(Calendar.MONTH) + 1} 月", pad, 388f, text)
        text.textSize = T.font.body.sizeSp
        text.color = context.color(T.color.accent)
        canvas.drawText("LilCount", pad, 420f, text)
        canvas.restore()
    }

    /** 纸纹：固定种子，代码生成，不打包图片。 */
    private fun paperTexture(canvas: Canvas) {
        val rnd = Random(20261215L)
        texture.color = context.color(T.color.sep)
        texture.alpha = 40
        for (i in 0 until 160) {
            val x = rnd.nextFloat() * 360f
            val y = rnd.nextFloat() * 450f
            canvas.drawCircle(x, y, 0.6f + rnd.nextFloat() * 0.8f, texture)
        }
        texture.alpha = 18
        for (i in 0 until 40) {
            val y = rnd.nextFloat() * 450f
            val x = rnd.nextFloat() * 300f
            canvas.drawRect(x, y, x + 20f + rnd.nextFloat() * 40f, y + 0.5f, texture)
        }
        texture.alpha = 255
    }

    private fun label(key: String): String = when (key) {
        "food" -> "餐饮"
        "ride" -> "交通"
        "fun" -> "娱乐"
        "daily" -> "日用"
        "home" -> "居住"
        "shield" -> "保险"
        "chart" -> "投资"
        "wallet" -> "工资"
        "receipt" -> "其他"
        else -> if (key.isBlank()) "未分类" else key
    }

    private fun drawPlane(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f - fly * height * 1.2f
        val s = min(width, height) * 0.22f
        val path = Path().apply {
            moveTo(cx - s, cy)
            lineTo(cx + s, cy - s * 0.55f)
            lineTo(cx - s * 0.25f, cy + s * 0.15f)
            lineTo(cx - s * 0.1f, cy + s * 0.6f)
            lineTo(cx + s * 0.05f, cy + s * 0.1f)
            close()
        }
        paint.style = Paint.Style.FILL
        paint.color = context.color(T.color.accent)
        canvas.drawPath(path, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = context.dp(1f).toFloat()
        paint.color = context.color(T.color.surface)
        canvas.drawLine(cx - s * 0.25f, cy + s * 0.15f, cx + s * 0.05f, cy + s * 0.1f, paint)
        paint.style = Paint.Style.FILL
        text.textSize = context.sp(T.font.caption)
        text.color = context.color(T.color.ink3)
        if (phase == Phase.PLANE && !dragging) {
            val tip = "按住上滑"
            canvas.drawText(tip, cx - text.measureText(tip) / 2f, cy + s * 1.2f, text)
        }
    }

    /** 导出固定 1080×1350 平铺卡面（与预览同一套绘制）。 */
    fun renderBitmap(): Bitmap? = try {
        val bmp = Bitmap.createBitmap(1080, 1350, Bitmap.Config.ARGB_8888)
        drawCard(Canvas(bmp), 0f, 0f, 1080f, 1350f)
        bmp
    } catch (_: Throwable) {
        null
    }
}
