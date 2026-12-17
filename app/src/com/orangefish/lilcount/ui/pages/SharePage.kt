package com.orangefish.lilcount.ui.pages
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.animation.ValueAnimator
import android.widget.LinearLayout
import com.orangefish.lilcount.ui.Money
import com.orangefish.lilcount.ui.T
import com.orangefish.lilcount.ui.color
import com.orangefish.lilcount.ui.dp
import com.orangefish.lilcount.ui.reducedMotion
import org.json.JSONObject
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.roundToLong
/** 本月聚合（sidebar §11）；纯 Kotlin，便于单测。 */
data class ShareSummary(
    val expenseCents: Long,
    val incomeCents: Long,
    val saveCents: Long,
    val categories: List<Pair<String, Long>>
) {
    val mainCents: Long get() = expenseCents + incomeCents
}
object ShareMath {
    fun summary(records: List<StatRecord>, year: Int, month: Int): ShareSummary {
        val cal = Calendar.getInstance()
        val cats = HashMap<String, Long>()
        var expense = 0L
        var income = 0L
        var save = 0L
        for (r in records) {
            cal.timeInMillis = r.ts
            if (cal.get(Calendar.YEAR) != year || cal.get(Calendar.MONTH) + 1 != month) continue
            when (r.kind) {
                "income" -> income += r.cents
                "save" -> save += r.cents
                else -> {
                    expense += r.cents
                    cats[r.cat] = (cats[r.cat] ?: 0L) + r.cents
                }
            }
        }
        return ShareSummary(expense, income, save, cats.entries.sortedByDescending { it.value }.take(4).map { it.key to it.value })
    }
}
/** 分享卡页（sidebar §11）：本月聚合 → 折纸 → 纸飞机放飞 → 存相册。 */
class SharePage(context: Context, deps: SidebarDeps) : SidebarPage(context, deps, "分享卡") {
    private lateinit var card: ShareCardView
    private lateinit var saveBtn: android.widget.TextView
    private lateinit var hint: android.widget.TextView
    private var summary = ShareSummary(0, 0, 0, emptyList())
    override fun load() {
        val snap = snapshot()
        if (snap == null) {
            showError("账本读不出来") { load() }
            return
        }
        val arr = snap.optJSONArray("ledger") ?: org.json.JSONArray()
        val records = ArrayList<StatRecord>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val ts = o.optLong("ts", 0L)
            if (ts <= 0L) continue
            records.add(StatRecord(ts, (o.optDouble("amount", 0.0) * 100).roundToLong(),
                o.optString("kind", "expense"), o.optString("cat", "")))
        }
        val now = Calendar.getInstance()
        summary = ShareMath.summary(records, now.get(Calendar.YEAR), now.get(Calendar.MONTH) + 1)
        content.removeAllViews()
        showContent()
        card = ShareCardView(c).apply {
            onPhase = { phase ->
                when (phase) {
                    ShareCardView.Phase.PLANE -> {
                        hint.text = "按住卡片上滑，放飞"
                        saveBtn.isEnabled = false
                        saveBtn.alpha = 0.5f
                    }
                    ShareCardView.Phase.DONE -> {
                        hint.text = "放飞了，可以存相册"
                        saveBtn.isEnabled = true
                        saveBtn.alpha = 1f
                    }
                    else -> {
                        hint.text = "点一下，折成纸飞机"
                        saveBtn.isEnabled = false
                        saveBtn.alpha = 0.5f
                    }
                }
            }
            setSummary(summary)
            reduced = c.reducedMotion()
        }
        content.addView(card, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, c.dp(T.size.row * 7)))
        hint = tv("点一下，折成纸飞机", T.font.caption, T.color.ink3).apply {
            gravity = Gravity.CENTER
            setPadding(0, c.dp(T.space.s), 0, c.dp(T.space.s))
        }
        content.addView(hint, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        val row = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, c.dp(T.space.s), 0, 0)
        }
        saveBtn = secondaryButton("存相册") { saveToAlbum() }
        saveBtn.isEnabled = false
        saveBtn.alpha = 0.5f
        row.addView(saveBtn, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
            .apply { marginEnd = c.dp(T.space.s) })
        row.addView(secondaryButton("重来") { card.reset() },
            LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        content.addView(row, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }
    private fun saveToAlbum() {
        val bmp = card.renderBitmap()
        if (bmp == null) {
            toast("生成图片失败")
            return
        }
        val ok = try {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "LilCount-share-" + System.currentTimeMillis() + ".png")
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                if (Build.VERSION.SDK_INT >= 29) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/LilCount")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
            }
            val uri = c.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            if (uri == null) false else {
                c.contentResolver.openOutputStream(uri)?.use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                if (Build.VERSION.SDK_INT >= 29) {
                    values.clear()
                    values.put(MediaStore.Images.Media.IS_PENDING, 0)
                    c.contentResolver.update(uri, values, null, null)
                }
                true
            }
        } catch (_: Throwable) {
            false
        }
        bmp.recycle()
        toast(if (ok) "已存到相册" else "没存成，检查相册权限")
    }
}
/** 1080×1350 卡面 + 折纸 / 放飞动画；只用 Canvas / Bitmap / Path。 */
private class ShareCardView(context: Context) : View(context) {
    enum class Phase { FLAT, FOLDING, PLANE, FLYING, DONE }
    var onPhase: (Phase) -> Unit = {}
    var reduced = false
    private var summary = ShareSummary(0, 0, 0, emptyList())
    private var phase = Phase.FLAT
    private var fold = 0f
    private var fly = 0f
    private var downY = 0f
    private var dragging = false
    private var animator: ValueAnimator? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG)
    init {
        isClickable = true
        contentDescription = "本月分享卡"
    }
    fun setSummary(s: ShareSummary) {
        summary = s
        invalidate()
    }
    fun reset() {
        animator?.cancel()
        animator = null
        phase = Phase.FLAT
        fold = 0f
        fly = 0f
        onPhase(Phase.FLAT)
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
            setPhase(Phase.PLANE)
            return
        }
        setPhase(Phase.FOLDING)
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = T.motion.slow * 2
            addUpdateListener {
                fold = it.animatedValue as Float
                invalidate()
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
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
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = T.motion.slow
            addUpdateListener {
                fly = it.animatedValue as Float
                invalidate()
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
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
                    fly = ((downY - event.y) / maxOf(1f, height * 0.5f)).coerceIn(0f, 1f)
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
        val cardW = minOf(width.toFloat(), height * 3f / 4f)
        val cardH = cardW * 4f / 3f
        val left = (width - cardW) / 2f
        val top = (height - cardH) / 2f
        when (phase) {
            Phase.FLAT, Phase.FOLDING -> {
                canvas.save()
                canvas.clipRect(left, top, left + cardW, top + cardH)
                val squash = 1f - fold * 0.55f
                canvas.scale(1f, squash, left + cardW / 2f, top + cardH / 2f)
                drawCard(canvas, left, top, cardW, cardH)
                canvas.restore()
            }
            else -> drawPlane(canvas)
        }
    }
    private fun drawCard(canvas: Canvas, left: Float, top: Float, w: Float, h: Float) {
        paint.style = Paint.Style.FILL
        paint.color = context.color(T.color.surface)
        canvas.drawRect(left, top, left + w, top + h, paint)
        paint.color = context.color(T.color.sep)
        var y = top + h * 0.02f
        while (y < top + h) {
            canvas.drawRect(left, y, left + w, y + 1f, paint)
            y += h * 0.018f
        }
        text.color = context.color(T.color.ink3)
        text.textSize = h * 0.022f
        canvas.drawText("本月收支", left + w * 0.08f, top + h * 0.09f, text)
        var mainSize = h * 0.085f
        val mainText = Money.format(summary.mainCents)
        text.textSize = mainSize
        while (mainSize > h * 0.04f && text.measureText(mainText) > w * 0.84f) {
            mainSize -= h * 0.004f
            text.textSize = mainSize
        }
        text.color = context.color(T.color.ink)
        canvas.drawText(mainText, left + w * 0.08f, top + h * 0.22f, text)
        text.textSize = h * 0.024f
        text.color = context.color(T.color.ink3)
        canvas.drawText("存入 " + Money.format(summary.saveCents), left + w * 0.08f, top + h * 0.27f, text)
        val cats = summary.categories
        val maxCat = maxOf(1L, cats.maxOfOrNull { it.second } ?: 1L)
        var cy = top + h * 0.36f
        if (cats.isEmpty()) {
            text.textSize = h * 0.026f
            text.color = context.color(T.color.ink2)
            canvas.drawText("这个月还没花钱", left + w * 0.08f, cy, text)
        } else {
            for ((name, cents) in cats) {
                text.textSize = h * 0.022f
                text.color = context.color(T.color.ink2)
                canvas.drawText(label(name), left + w * 0.08f, cy, text)
                text.color = context.color(T.color.ink)
                val amount = Money.format(cents)
                canvas.drawText(amount, left + w * 0.92f - text.measureText(amount), cy, text)
                paint.color = context.color(T.color.expense)
                val barW = w * 0.84f * (cents.toFloat() / maxCat)
                canvas.drawRect(left + w * 0.08f, cy + h * 0.008f, left + w * 0.08f + barW, cy + h * 0.018f, paint)
                cy += h * 0.07f
            }
        }
        val cal = Calendar.getInstance()
        text.textSize = h * 0.022f
        text.color = context.color(T.color.ink3)
        canvas.drawText("${cal.get(Calendar.YEAR)} 年 ${cal.get(Calendar.MONTH) + 1} 月",
            left + w * 0.08f, top + h * 0.82f, text)
        text.textSize = h * 0.026f
        text.color = context.color(T.color.accent)
        canvas.drawText("LilCount", left + w * 0.08f, top + h * 0.93f, text)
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
        val s = minOf(width, height) * 0.22f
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
        text.textSize = height * 0.02f
        text.color = context.color(T.color.ink3)
        if (phase == Phase.PLANE && !dragging) {
            val tip = "按住上滑"
            canvas.drawText(tip, cx - text.measureText(tip) / 2f, cy + s * 1.2f, text)
        }
    }
    /** 导出固定 1080×1350 平铺卡面。 */
    fun renderBitmap(): Bitmap? = try {
        val bmp = Bitmap.createBitmap(1080, 1350, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        drawCard(canvas, 0f, 0f, 1080f, 1350f)
        bmp
    } catch (_: Throwable) {
        null
    }
}
