package com.moemoesecretary.overlay

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.AccelerateDecelerateInterpolator
import com.moemoesecretary.core.IconKind
import com.moemoesecretary.core.Layout
import com.moemoesecretary.core.LayoutConstants

/**
 * Cửa sổ nhân vật: tự vẽ ảnh, biểu tượng (quà / nhẫn / chat), nút ⋯ và khung đếm ngược theo [Layout] (dp); nhận chạm và đưa cho
 * [TouchStateMachine]. Cửa sổ BÁM SÁT nội dung (Android chặn chạm trên toàn bộ khung kể cả vùng trong suốt), nên [layout] đã
 * chừa sẵn đệm cho độ lơ lửng.
 */
@SuppressLint("ViewConstructor")
class CharacterView(context: Context, private val density: Float) : View(context) {
    interface Callback {
        fun onTouch(outputs: List<TouchOutput>)
        /** Góc trên-trái hiện tại của cửa sổ (px màn hình). */
        fun windowOrigin(): Pair<Float, Float>
        fun nowMs(): Long
    }

    var callback: Callback? = null
    var layoutSpec: Layout? = null
        set(value) { field = value; invalidate() }
    var sprite: Bitmap? = null
        set(value) { field = value; invalidate() }
    var flipped: Boolean = false
        set(value) { field = value; invalidate() }
    var giftVisible = false
    var ringVisible = false
    var chatVisible = false
    var chatBusy = false
        set(value) { field = value; invalidate() }
    var dotsVisible = false
        set(value) { field = value; invalidate() }
    var countdownText: String? = null
        set(value) { field = value; invalidate() }

    /** Nhẫn đang được cầm / bay về: [FxView] vẽ nó, ở đây ẩn đi. */
    var ringHeldElsewhere = false
        set(value) { field = value; invalidate() }

    private val painter = FxPainter(density)
    private val spritePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val box = RectF()
    private val startMs = SystemClock.uptimeMillis()
    private var flashUntil = 0L
    private var floatAnimator: ObjectAnimator? = null
    private var iconAnimator: ValueAnimator? = null

    private val targets = object : TouchTargets {
        override fun ring(): Bounds? = if (ringVisible && !ringHeldElsewhere) hit(IconKind.RING) else null
        override fun gift(): Bounds? = if (giftVisible) hit(IconKind.GIFT) else null
        override fun chat(): Bounds? = if (chatVisible) hit(IconKind.CHAT) else null
        override fun dots(): Bounds? = if (dotsVisible) dotsBox()?.let { toScreen(it.left, it.top, it.right, it.bottom, 6f) } else null
        override fun sprite(): Bounds? = layoutSpec?.sprite?.let { toScreen((it.x * density).toFloat(), (it.y * density).toFloat(), (it.right * density).toFloat(), (it.bottom * density).toFloat(), 0f) }
    }

    val machine = TouchStateMachine(targets, slopPx = ViewConfiguration.get(context).scaledTouchSlop.toFloat())

    private val holdRunnable = Runnable { deliver(machine.onTick(callback?.nowMs() ?: 0L)) }

    // ------------------------------------------------------------------------------------------ hình học
    private fun toScreen(l: Float, t: Float, r: Float, b: Float, expandDp: Float): Bounds {
        val (ox, oy) = callback?.windowOrigin() ?: (0f to 0f)
        val e = expandDp * density
        return Bounds(ox + l - e, oy + t + translationY - e, ox + r + e, oy + b + translationY + e)
    }

    private fun hit(kind: IconKind): Bounds? {
        val b = layoutSpec?.icons?.get(kind) ?: return null
        return toScreen((b.x * density).toFloat(), (b.y * density).toFloat(), (b.right * density).toFloat(), (b.bottom * density).toFloat(), 4f)
    }

    private fun dotsBox(): RectF? {
        val s = layoutSpec?.sprite ?: return null
        val size = 22f * density
        val right = (s.right * density).toFloat() - 4f * density
        val top = (s.y * density).toFloat() + 4f * density
        return RectF(right - size, top, right, top + size)
    }

    /** Khung nhân vật trên màn hình (tính cả độ lơ lửng): chỗ đặt bong bóng, tâm nghi thức, đích thả nhẫn. */
    fun spriteOnScreen(): Bounds? = targets.sprite()

    /** Tâm ô neo của nhẫn trên màn hình: nơi nhẫn bay về khi thả hụt. */
    fun ringAnchorOnScreen(): Pair<Float, Float>? {
        val b = layoutSpec?.icons?.get(IconKind.RING) ?: return null
        val (ox, oy) = callback?.windowOrigin() ?: return null
        return (ox + ((b.x + b.right) / 2 * density).toFloat()) to (oy + ((b.y + b.bottom) / 2 * density).toFloat() + translationY)
    }

    // ------------------------------------------------------------------------------------------ chuyển động
    /** Lơ lửng: dịch cả view lên xuống (chạy trên RenderThread, không vẽ lại). [ampPx] = 0 hoặc [enabled] = false -> đứng yên. */
    fun setFloating(enabled: Boolean, ampPx: Float) {
        floatAnimator?.cancel()
        floatAnimator = null
        translationY = 0f
        if (!enabled || ampPx <= 0f) return
        floatAnimator = ObjectAnimator.ofFloat(this, TRANSLATION_Y, -ampPx, ampPx).apply {
            duration = (FxMath.FLOAT_PERIOD_S * 500).toLong() // nửa chu kỳ; REVERSE ghép thành sin đầy đủ
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            interpolator = AccelerateDecelerateInterpolator()
            start()
        }
    }

    /** Biểu tượng nhấp nhô / tia sáng chỉ cần vẽ lại liên tục khi có biểu tượng hoặc khung đếm ngược. */
    fun refreshAnimation(paused: Boolean) {
        val need = !paused && (giftVisible || ringVisible || chatVisible || countdownText != null || dotsVisible)
        if (need && iconAnimator == null) {
            iconAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 1000
                repeatCount = ValueAnimator.INFINITE
                addUpdateListener { postInvalidateOnAnimation() }
                start()
            }
        } else if (!need) {
            iconAnimator?.cancel()
            iconAnimator = null
        }
        invalidate()
    }

    fun flashCountdown() {
        flashUntil = SystemClock.uptimeMillis() + 600
        invalidate()
        postDelayed({ invalidate() }, 650)
    }

    // ------------------------------------------------------------------------------------------ vẽ
    override fun onDraw(canvas: Canvas) {
        val l = layoutSpec ?: return
        val t = (SystemClock.uptimeMillis() - startMs) / 1000.0
        sprite?.let { bmp ->
            box.set((l.sprite.x * density).toFloat(), (l.sprite.y * density).toFloat(), (l.sprite.right * density).toFloat(), (l.sprite.bottom * density).toFloat())
            canvas.save()
            if (flipped) canvas.scale(-1f, 1f, box.centerX(), box.centerY())
            canvas.drawBitmap(bmp, null, box, spritePaint)
            canvas.restore()
        }
        for ((kind, b) in l.icons) {
            val bob = (FxMath.bobOffset(t, LayoutConstants.ICON_BOB, if (kind == IconKind.RING) FxMath.RING_PERIOD_S else FxMath.GIFT_PERIOD_S) * density).toFloat()
            box.set((b.x * density).toFloat(), (b.y * density).toFloat() + bob, (b.right * density).toFloat(), (b.bottom * density).toFloat() + bob)
            when (kind) {
                IconKind.GIFT -> painter.drawGift(canvas, box, t)
                IconKind.RING -> if (!ringHeldElsewhere) painter.drawRing(canvas, box, t)
                IconKind.CHAT -> painter.drawChat(canvas, box, chatBusy)
            }
        }
        val label = countdownText
        val body = l.countdown
        val tip = l.tailTip
        if (label != null && body != null && tip != null) {
            box.set((body.x * density).toFloat(), (body.y * density).toFloat(), (body.right * density).toFloat(), (body.bottom * density).toFloat())
            val flash = ((flashUntil - SystemClock.uptimeMillis()) / 600f).coerceIn(0f, 1f)
            painter.drawCountdown(canvas, box, (tip.first * density).toFloat(), (tip.second * density).toFloat(), label, flash)
        }
        if (dotsVisible) dotsBox()?.let { painter.drawDots(canvas, it) }
    }

    // ------------------------------------------------------------------------------------------ chạm
    private fun deliver(outputs: List<TouchOutput>) {
        removeCallbacks(holdRunnable)
        machine.nextDeadlineMs()?.let { postDelayed(holdRunnable, maxOf(0L, it - (callback?.nowMs() ?: 0L))) }
        if (outputs.isNotEmpty()) callback?.onTouch(outputs)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val cb = callback ?: return false
        val now = cb.nowMs()
        val outputs = when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val (ox, oy) = cb.windowOrigin()
                machine.onDown(event.rawX, event.rawY, now, ox, oy)
            }
            MotionEvent.ACTION_POINTER_DOWN -> machine.onSecondPointer()
            MotionEvent.ACTION_MOVE -> machine.onMove(event.rawX, event.rawY, now)
            MotionEvent.ACTION_UP -> machine.onUp(event.rawX, event.rawY, now)
            MotionEvent.ACTION_CANCEL -> machine.onCancel()
            else -> emptyList()
        }
        deliver(outputs)
        return true
    }

    override fun onDetachedFromWindow() {
        floatAnimator?.cancel()
        iconAnimator?.cancel()
        removeCallbacks(holdRunnable)
        super.onDetachedFromWindow()
    }
}
